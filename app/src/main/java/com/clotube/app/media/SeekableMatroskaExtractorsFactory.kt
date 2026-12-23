package com.clotube.app.media

import android.net.Uri
import android.util.Log
import androidx.annotation.Keep
import androidx.annotation.OptIn
import androidx.media3.common.C as Media3C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.IndexSeekMap
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.SubtitleParser
import java.io.IOException

/**
 * [ExtractorsFactory] wrapping [DefaultExtractorsFactory] so non-MKV extractors pass through
 * untouched while every [MatroskaExtractor] is wrapped in [SeekableMatroskaExtractor].
 *
 * When Media3's [MatroskaExtractor] reports an unseekable [SeekMap] (e.g. chained/recursive
 * SeekHead per androidx/media#1143 or missing Cues on large 4K HDR MKVs), this wrapper:
 *  1. Opens a short-lived side-channel [DataSource] to recursively follow SeekHead -> Cues
 *     (up to depth 4, cycle-guarded) and emits an exact [IndexSeekMap].
 *  2. Falls back to an interpolated [LinearClusterSeekMap] with bounded Cluster-header sync
 *     (max 16 MiB) if zero valid Cues are found.
 */
@Keep
@OptIn(UnstableApi::class)
class SeekableMatroskaExtractorsFactory(
    private val dataSourceFactory: DataSource.Factory,
    private val streamUri: Uri? = null,
    private val fileSizeLookup: ((String) -> Long?)? = null,
    private val delegateFactory: DefaultExtractorsFactory = DefaultExtractorsFactory()
) : ExtractorsFactory {

    override fun createExtractors(): Array<Extractor> {
        return wrapExtractors(delegateFactory.createExtractors(), streamUri)
    }

    override fun createExtractors(
        uri: Uri,
        responseHeaders: Map<String, List<String>>
    ): Array<Extractor> {
        return wrapExtractors(delegateFactory.createExtractors(uri, responseHeaders), uri)
    }

    @Deprecated("Deprecated in Media3 ExtractorsFactory")
    override fun experimentalSetTextTrackTranscodingEnabled(enabled: Boolean): ExtractorsFactory {
        delegateFactory.experimentalSetTextTrackTranscodingEnabled(enabled)
        return this
    }

    override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory {
        delegateFactory.setSubtitleParserFactory(subtitleParserFactory)
        return this
    }

    override fun experimentalSetCodecsToParseWithinGopSampleDependencies(
        codecsToParseWithinGopSampleDependencies: Int
    ): ExtractorsFactory {
        delegateFactory.experimentalSetCodecsToParseWithinGopSampleDependencies(
            codecsToParseWithinGopSampleDependencies
        )
        return this
    }

    override fun setParseHagcMetadata(parseHagcMetadata: Boolean): ExtractorsFactory {
        delegateFactory.setParseHagcMetadata(parseHagcMetadata)
        return this
    }

    private fun wrapExtractors(extractors: Array<Extractor>, resolvedUri: Uri?): Array<Extractor> {
        for (i in extractors.indices) {
            val candidate = extractors[i]
            if (candidate is MatroskaExtractor || candidate.underlyingImplementation is MatroskaExtractor) {
                extractors[i] = SeekableMatroskaExtractor(
                    delegate = candidate,
                    dataSourceFactory = dataSourceFactory,
                    streamUriProvider = { resolvedUri ?: streamUri },
                    fileSizeLookup = fileSizeLookup
                )
            }
        }
        return extractors
    }
}

@Keep
@OptIn(UnstableApi::class)
class SeekableMatroskaExtractor(
    private val delegate: Extractor,
    private val dataSourceFactory: DataSource.Factory,
    private val streamUriProvider: () -> Uri?,
    private val fileSizeLookup: ((String) -> Long?)? = null
) : Extractor {

    @Keep
    private data class CueEntry(val timeUs: Long, val position: Long)

    @Keep
    private data class HeaderScanResult(
        val segmentContentStart: Long,
        val timestampScaleNs: Long,
        val foundTimestampScale: Boolean,
        val firstClusterOffset: Long,
        val infoOffset: Long,
        val seekHeadsFollowed: Int,
        val cuesOffsets: List<Long>
    )

    @Keep
    private class LinearClusterSeekMap(
        private val dataStart: Long,
        private val totalLength: Long,
        private val durationUs: Long
    ) : SeekMap {
        override fun isSeekable(): Boolean = true

        override fun getDurationUs(): Long = durationUs

        override fun isEstimated(): Boolean = true

        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val clampedTime = timeUs.coerceIn(0L, durationUs)
            val span = (totalLength - 1L - dataStart).coerceAtLeast(0L)
            val bytePos = if (clampedTime == 0L || durationUs <= 0L || span == 0L) {
                dataStart
            } else {
                val ratio = clampedTime.toDouble() / durationUs.toDouble()
                (dataStart + (ratio * span.toDouble()).toLong()).coerceIn(dataStart, totalLength - 1L)
            }
            return SeekMap.SeekPoints(SeekPoint(clampedTime, bytePos))
        }
    }

    @Volatile
    private var lastKnownLength: Long = -1L

    @Volatile
    private var installedCustomSeekMap: Boolean = false

    @Volatile
    private var useClusterSyncFallback: Boolean = false

    @Volatile
    private var pendingClusterSync: Boolean = false

    @Volatile
    private var dataStartOffset: Long = 0L

    @Volatile
    private var segmentContentStartOffset: Long = 0L

    @Volatile
    private var pendingSeekLandLog: Boolean = false

    @Volatile
    private var seekLandTimeUs: Long = 0L

    @Volatile
    private var lastSeekPosition: Long = 0L

    @Volatile
    private var lastSeekTimeUs: Long = 0L

    @Volatile
    private var clusterSyncScannedBytes: Long = 0L

    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun init(output: ExtractorOutput) {
        val wrappedOutput = object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput = output.track(id, type)

            override fun endTracks() = output.endTracks()

            override fun seekMap(seekMap: SeekMap) {
                handleSeekMap(seekMap, output)
            }
        }
        delegate.init(wrappedOutput)
    }

    override fun seek(position: Long, timeUs: Long) {
        lastSeekPosition = position
        lastSeekTimeUs = timeUs
        clusterSyncScannedBytes = 0L
        if (useClusterSyncFallback && position > dataStartOffset) {
            pendingClusterSync = true
        } else {
            pendingClusterSync = false
        }
        if (segmentContentStartOffset > 0L && position > segmentContentStartOffset) {
            pendingSeekLandLog = true
            seekLandTimeUs = timeUs
        } else {
            pendingSeekLandLog = false
        }
        delegate.seek(position, timeUs)
    }

    override fun release() {
        pendingClusterSync = false
        pendingSeekLandLog = false
        delegate.release()
    }

    override fun getUnderlyingImplementation(): Extractor = delegate

    @Throws(IOException::class)
    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val len = input.length
        if (len > 0L && len != lastKnownLength) {
            lastKnownLength = len
        }

        if (pendingClusterSync) {
            val syncResult = syncToNextCluster(input, seekPosition)
            if (syncResult != SYNC_READY_CONTINUE) {
                return syncResult
            }
        }

        if (pendingSeekLandLog) {
            pendingSeekLandLog = false
            logSeekLandIfPossible(input, seekLandTimeUs)
        }

        return delegate.read(input, seekPosition)
    }

    private fun logSeekLandIfPossible(input: ExtractorInput, expectedTimeUs: Long) {
        val inputLen = input.length
        if (inputLen != -1L && input.position + 8L > inputLen) return
        val buf = ByteArray(8)
        val ok = try {
            input.peekFully(buf, 0, 8)
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { input.resetPeekPosition() }
        }
        if (!ok) return
        val isCluster = buf[0] == 0x1F.toByte() &&
            buf[1] == 0x43.toByte() &&
            buf[2] == 0xB6.toByte() &&
            buf[3] == 0x75.toByte()
        val hex8 = buildString(16) {
            for (b in buf) {
                val v = b.toInt() and 0xFF
                append(HEX_CHARS[v ushr 4])
                append(HEX_CHARS[v and 0x0F])
            }
        }
        val msg = "SEEK_LAND pos=${input.position} timeUs=$expectedTimeUs firstBytes=$hex8 isCluster=$isCluster"
        if (isCluster) {
            Log.i(ClotubeMedia3Factory.MEDIA3_STREAM_TAG, msg)
        } else {
            Log.w(ClotubeMedia3Factory.MEDIA3_STREAM_TAG, msg)
        }
    }

    private fun handleSeekMap(original: SeekMap, downstream: ExtractorOutput) {
        if (original.isSeekable) {
            useClusterSyncFallback = false
            pendingClusterSync = false
            installedCustomSeekMap = true
            downstream.seekMap(original)
            return
        }

        if (installedCustomSeekMap) {
            return
        }

        val durationUs = original.durationUs
        val totalLength = resolveTotalLength()
        if (durationUs <= 0L || durationUs == Media3C.TIME_UNSET || totalLength <= 0L) {
            downstream.seekMap(original)
            return
        }

        val resolved = try {
            resolveSeekMap(durationUs, totalLength)
        } catch (t: Throwable) {
            Log.w(
                ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                "SEEK_INDEX resolve failed (${t.javaClass.simpleName}: ${t.message}); keeping original seekMap"
            )
            null
        }

        if (resolved != null) {
            installedCustomSeekMap = true
            downstream.seekMap(resolved)
        } else {
            downstream.seekMap(original)
        }
    }

    private fun resolveTotalLength(): Long {
        val uri = streamUriProvider()
        val mediaKey = uri?.let { DriveBlockCache.buildMediaKey(it) }

        if (lastKnownLength > 0L) {
            if (mediaKey != null) DriveBlockCache.recordGlobalLearnedTotalSize(mediaKey, lastKnownLength)
            return lastKnownLength
        }

        if (mediaKey != null) {
            val learned = DriveBlockCache.getGlobalLearnedTotalSize(mediaKey)
            if (learned > 0L) {
                lastKnownLength = learned
                return learned
            }
        }

        val fileId = uri?.let { DriveBlockCache.extractDriveFileId(it) }
        if (fileId != null) {
            val lookup = fileSizeLookup?.invoke(fileId)?.takeIf { it > 0L }
            if (lookup != null) {
                lastKnownLength = lookup
                if (mediaKey != null) DriveBlockCache.recordGlobalLearnedTotalSize(mediaKey, lookup)
                return lookup
            }
        }

        // Fallback: probe bytes=0-0 (or warm block=0) to learn total length from Content-Range.
        if (uri != null && mediaKey != null) {
            val probed = probeTotalLength(uri, mediaKey)
            if (probed > 0L) {
                lastKnownLength = probed
                DriveBlockCache.recordGlobalLearnedTotalSize(mediaKey, probed)
                return probed
            }
        }
        return -1L
    }

    private fun probeTotalLength(uri: Uri, mediaKey: String): Long {
        val dataSource = dataSourceFactory.createDataSource()
        return try {
            val spec = DataSpec.Builder()
                .setUri(uri)
                .setPosition(0L)
                .setLength(1L)
                .build()
            dataSource.open(spec)
            val oneByte = ByteArray(1)
            dataSource.read(oneByte, 0, 1)
            DriveBlockCache.getGlobalLearnedTotalSize(mediaKey)
        } catch (_: Throwable) {
            -1L
        } finally {
            runCatching { dataSource.close() }
        }
    }

    private fun resolveSeekMap(durationUs: Long, totalLength: Long): SeekMap? {
        val uri = streamUriProvider() ?: return null
        val cacheKey = "${DriveBlockCache.buildMediaKey(uri)}:$totalLength"

        synchronized(seekMapCacheLock) {
            seekMapCache[cacheKey]
        }?.let { cached ->
            segmentContentStartOffset = cached.segmentContentStart
            useClusterSyncFallback = false
            pendingClusterSync = false
            Log.i(
                ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                "SEEK_INDEX mode=CUES_CACHE durationMs=${durationUs / 1000L} totalBytes=$totalLength"
            )
            return cached.seekMap
        }

        val header = scanHeaderAndSeekHeads(uri, totalLength) ?: return null
        segmentContentStartOffset = header.segmentContentStart

        // Layer 1: exact EBML Cues index resolved from chained SeekHead entries.
        for (cuesOffset in header.cuesOffsets) {
            val indexSeekMap = parseCuesAt(
                uri = uri,
                cuesOffset = cuesOffset,
                segmentContentStart = header.segmentContentStart,
                timestampScaleNs = header.timestampScaleNs,
                totalLength = totalLength,
                durationUs = durationUs,
                seekHeadsFollowed = header.seekHeadsFollowed
            )
            if (indexSeekMap != null) {
                synchronized(seekMapCacheLock) {
                    seekMapCache[cacheKey] = CachedSeekMap(
                        seekMap = indexSeekMap,
                        segmentContentStart = header.segmentContentStart
                    )
                }
                useClusterSyncFallback = false
                pendingClusterSync = false
                return indexSeekMap
            }
        }

        // Layer 2: bounded Cluster-sync linear interpolation fallback.
        val dataStart = when {
            header.firstClusterOffset > header.segmentContentStart && header.firstClusterOffset < totalLength ->
                header.firstClusterOffset
            header.segmentContentStart > 0L && header.segmentContentStart < totalLength ->
                header.segmentContentStart
            else -> 0L
        }
        if (dataStart >= totalLength - 1L) return null

        dataStartOffset = dataStart
        useClusterSyncFallback = true
        Log.i(
            ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
            "SEEK_INDEX mode=CLUSTER_INTERP dataStart=$dataStart durationMs=${durationUs / 1000L} totalBytes=$totalLength"
        )
        return LinearClusterSeekMap(
            dataStart = dataStart,
            totalLength = totalLength,
            durationUs = durationUs
        )
    }

    private fun scanHeaderAndSeekHeads(uri: Uri, totalLength: Long): HeaderScanResult? {
        val headerBuf = readRange(uri, 0L, HEADER_SCAN_BYTES, totalLength) ?: return null
        if (headerBuf.size < 8) return null

        var pos = 0
        val firstId = readElementId(headerBuf, pos, headerBuf.size) ?: return null
        var segmentHeaderOffset = -1
        if (firstId.value == ID_EBML) {
            val ebmlSize = readElementSize(headerBuf, firstId.nextPos, headerBuf.size) ?: return null
            if (ebmlSize.value == UNKNOWN_SIZE) return null
            val afterEbml = ebmlSize.nextPos.toLong() + ebmlSize.value
            if (afterEbml <= 0L || afterEbml >= headerBuf.size.toLong()) return null
            pos = afterEbml.toInt()
            val segId = readElementId(headerBuf, pos, headerBuf.size) ?: return null
            if (segId.value != ID_SEGMENT) return null
            segmentHeaderOffset = pos
        } else if (firstId.value == ID_SEGMENT) {
            segmentHeaderOffset = pos
        } else {
            return null
        }

        val segId = readElementId(headerBuf, segmentHeaderOffset, headerBuf.size) ?: return null
        val segSize = readElementSize(headerBuf, segId.nextPos, headerBuf.size) ?: return null
        val segmentContentStart = segSize.nextPos.toLong()
        val segmentEnd = if (segSize.value == UNKNOWN_SIZE) {
            totalLength
        } else {
            minOf(totalLength, segmentContentStart + segSize.value)
        }

        var timestampScaleNs = DEFAULT_TIMESTAMP_SCALE_NS
        var foundTimestampScale = false
        var firstClusterOffset = -1L
        var infoOffset = -1L
        var seekHeadsFollowed = 0

        val visitedSeekHeads = HashSet<Long>()
        val seekHeadQueue = ArrayDeque<Pair<Long, Int>>()
        val cuesOffsets = LinkedHashSet<Long>()

        var walkPos = segSize.nextPos
        while (walkPos < headerBuf.size && walkPos.toLong() < segmentEnd) {
            val elemStart = walkPos.toLong()
            val id = readElementId(headerBuf, walkPos, headerBuf.size) ?: break
            val size = readElementSize(headerBuf, id.nextPos, headerBuf.size) ?: break
            val contentStart = size.nextPos
            val contentEndLong = if (size.value == UNKNOWN_SIZE) {
                segmentEnd
            } else {
                minOf(segmentEnd, contentStart.toLong() + size.value)
            }
            val availableEnd = minOf(contentEndLong, headerBuf.size.toLong()).toInt()

            when (id.value) {
                ID_INFO -> {
                    if (infoOffset < 0L) infoOffset = elemStart
                    val parsedScale = parseTimestampScale(headerBuf, contentStart, availableEnd)
                    if (parsedScale != null) {
                        timestampScaleNs = parsedScale
                        foundTimestampScale = true
                    }
                }
                ID_SEEK_HEAD -> {
                    if (visitedSeekHeads.add(elemStart)) {
                        seekHeadsFollowed++
                        val partialEnd = availableEnd
                        if (size.value != UNKNOWN_SIZE && contentEndLong > headerBuf.size.toLong()) {
                            val fullSize = minOf(MAX_SEEK_HEAD_BYTES.toLong(), contentEndLong - elemStart).toInt()
                            val fullBuf = readRange(uri, elemStart, fullSize, totalLength)
                            if (fullBuf != null) {
                                parseSeekHeadBuffer(
                                    buf = fullBuf,
                                    start = 0,
                                    end = fullBuf.size,
                                    depth = 0,
                                    segmentContentStart = segmentContentStart,
                                    totalLength = totalLength,
                                    visitedSeekHeads = visitedSeekHeads,
                                    seekHeadQueue = seekHeadQueue,
                                    cuesOffsets = cuesOffsets,
                                    onInfoOffset = { if (infoOffset < 0L) infoOffset = it },
                                    onClusterOffset = { if (firstClusterOffset < 0L) firstClusterOffset = it }
                                )
                            }
                        } else {
                            parseSeekEntries(
                                buf = headerBuf,
                                start = contentStart,
                                end = partialEnd,
                                depth = 0,
                                segmentContentStart = segmentContentStart,
                                totalLength = totalLength,
                                visitedSeekHeads = visitedSeekHeads,
                                seekHeadQueue = seekHeadQueue,
                                cuesOffsets = cuesOffsets,
                                onInfoOffset = { if (infoOffset < 0L) infoOffset = it },
                                onClusterOffset = { if (firstClusterOffset < 0L) firstClusterOffset = it }
                            )
                        }
                    }
                }
                ID_CUES -> {
                    cuesOffsets.add(elemStart)
                }
                ID_CLUSTER -> {
                    if (firstClusterOffset < 0L) {
                        firstClusterOffset = elemStart
                    }
                    break
                }
            }

            if (size.value == UNKNOWN_SIZE || contentEndLong > headerBuf.size.toLong()) {
                break
            }
            if (contentEndLong <= elemStart) {
                break
            }
            walkPos = contentEndLong.toInt()
        }

        // Recursively follow chained SeekHead entries up to depth 4.
        while (seekHeadQueue.isNotEmpty()) {
            val (absOffset, depth) = seekHeadQueue.removeFirst()
            if (depth > MAX_SEEK_HEAD_DEPTH) continue
            if (absOffset < segmentContentStart || absOffset >= totalLength) continue
            if (!visitedSeekHeads.add(absOffset)) continue

            seekHeadsFollowed++
            val buf = readRange(uri, absOffset, MAX_SEEK_HEAD_BYTES, totalLength) ?: continue
            parseSeekHeadBuffer(
                buf = buf,
                start = 0,
                end = buf.size,
                depth = depth,
                segmentContentStart = segmentContentStart,
                totalLength = totalLength,
                visitedSeekHeads = visitedSeekHeads,
                seekHeadQueue = seekHeadQueue,
                cuesOffsets = cuesOffsets,
                onInfoOffset = { if (infoOffset < 0L) infoOffset = it },
                onClusterOffset = { if (firstClusterOffset < 0L) firstClusterOffset = it }
            )
        }

        // If Info wasn't inside the first 1 MiB, fetch it via SeekHead offset to get exact TimestampScale.
        if (!foundTimestampScale && infoOffset >= segmentContentStart && infoOffset < totalLength) {
            val infoBuf = readRange(uri, infoOffset, INFO_FETCH_BYTES, totalLength)
            if (infoBuf != null) {
                val id = readElementId(infoBuf, 0, infoBuf.size)
                if (id != null && id.value == ID_INFO) {
                    val size = readElementSize(infoBuf, id.nextPos, infoBuf.size)
                    if (size != null) {
                        val end = if (size.value == UNKNOWN_SIZE) {
                            infoBuf.size
                        } else {
                            minOf(infoBuf.size.toLong(), size.nextPos.toLong() + size.value).toInt()
                        }
                        parseTimestampScale(infoBuf, size.nextPos, end)?.let {
                            timestampScaleNs = it
                            foundTimestampScale = true
                        }
                    }
                }
            }
        }

        return HeaderScanResult(
            segmentContentStart = segmentContentStart,
            timestampScaleNs = timestampScaleNs,
            foundTimestampScale = foundTimestampScale,
            firstClusterOffset = firstClusterOffset,
            infoOffset = infoOffset,
            seekHeadsFollowed = seekHeadsFollowed,
            cuesOffsets = cuesOffsets.toList()
        )
    }

    private fun parseSeekHeadBuffer(
        buf: ByteArray,
        start: Int,
        end: Int,
        depth: Int,
        segmentContentStart: Long,
        totalLength: Long,
        visitedSeekHeads: MutableSet<Long>,
        seekHeadQueue: ArrayDeque<Pair<Long, Int>>,
        cuesOffsets: MutableSet<Long>,
        onInfoOffset: (Long) -> Unit,
        onClusterOffset: (Long) -> Unit
    ) {
        val id = readElementId(buf, start, end) ?: return
        if (id.value != ID_SEEK_HEAD) return
        val size = readElementSize(buf, id.nextPos, end) ?: return
        val contentEnd = if (size.value == UNKNOWN_SIZE) {
            end
        } else {
            minOf(end.toLong(), size.nextPos.toLong() + size.value).toInt()
        }
        parseSeekEntries(
            buf = buf,
            start = size.nextPos,
            end = contentEnd,
            depth = depth,
            segmentContentStart = segmentContentStart,
            totalLength = totalLength,
            visitedSeekHeads = visitedSeekHeads,
            seekHeadQueue = seekHeadQueue,
            cuesOffsets = cuesOffsets,
            onInfoOffset = onInfoOffset,
            onClusterOffset = onClusterOffset
        )
    }

    private fun parseSeekEntries(
        buf: ByteArray,
        start: Int,
        end: Int,
        depth: Int,
        segmentContentStart: Long,
        totalLength: Long,
        visitedSeekHeads: MutableSet<Long>,
        seekHeadQueue: ArrayDeque<Pair<Long, Int>>,
        cuesOffsets: MutableSet<Long>,
        onInfoOffset: (Long) -> Unit,
        onClusterOffset: (Long) -> Unit
    ) {
        var pos = start
        while (pos < end) {
            val id = readElementId(buf, pos, end) ?: break
            val size = readElementSize(buf, id.nextPos, end) ?: break
            val contentStart = size.nextPos
            val contentEndLong = if (size.value == UNKNOWN_SIZE) {
                end.toLong()
            } else {
                minOf(end.toLong(), contentStart.toLong() + size.value)
            }
            val contentEnd = contentEndLong.toInt()
            if (id.value == ID_SEEK) {
                var seekId = -1L
                var seekPos = -1L
                var sp = contentStart
                while (sp < contentEnd) {
                    val childId = readElementId(buf, sp, contentEnd) ?: break
                    val childSize = readElementSize(buf, childId.nextPos, contentEnd) ?: break
                    if (childSize.value == UNKNOWN_SIZE) break
                    val childEndLong = childSize.nextPos.toLong() + childSize.value
                    if (childEndLong > contentEnd.toLong()) break
                    val childEnd = childEndLong.toInt()
                    val len = childSize.value.toInt()
                    when (childId.value) {
                        ID_SEEK_ID -> {
                            if (len in 1..4) {
                                seekId = readUnsignedInt(buf, childSize.nextPos, len)
                            }
                        }
                        ID_SEEK_POSITION -> {
                            if (len in 0..8) {
                                seekPos = readUnsignedInt(buf, childSize.nextPos, len)
                            }
                        }
                    }
                    sp = childEnd
                }

                if (seekId > 0L && seekPos >= 0L && seekPos < totalLength - segmentContentStart) {
                    val absTarget = segmentContentStart + seekPos
                    when (seekId) {
                        ID_CUES -> cuesOffsets.add(absTarget)
                        ID_SEEK_HEAD -> {
                            if (depth < MAX_SEEK_HEAD_DEPTH && absTarget !in visitedSeekHeads) {
                                seekHeadQueue.addLast(absTarget to (depth + 1))
                            }
                        }
                        ID_INFO -> onInfoOffset(absTarget)
                        ID_CLUSTER -> onClusterOffset(absTarget)
                    }
                }
            }
            if (size.value == UNKNOWN_SIZE || contentEnd <= pos) break
            pos = contentEnd
        }
    }

    private fun parseTimestampScale(buf: ByteArray, start: Int, end: Int): Long? {
        var pos = start
        while (pos < end) {
            val id = readElementId(buf, pos, end) ?: break
            val size = readElementSize(buf, id.nextPos, end) ?: break
            if (size.value == UNKNOWN_SIZE) break
            val contentEndLong = size.nextPos.toLong() + size.value
            if (contentEndLong > end.toLong()) break
            val contentEnd = contentEndLong.toInt()
            if (id.value == ID_TIMESTAMP_SCALE && size.value in 1L..8L) {
                val scale = readUnsignedInt(buf, size.nextPos, size.value.toInt())
                if (scale > 0L) return scale
            }
            if (contentEnd <= pos) break
            pos = contentEnd
        }
        return null
    }

    private fun parseCuesAt(
        uri: Uri,
        cuesOffset: Long,
        segmentContentStart: Long,
        timestampScaleNs: Long,
        totalLength: Long,
        durationUs: Long,
        seekHeadsFollowed: Int
    ): IndexSeekMap? {
        if (cuesOffset < segmentContentStart || cuesOffset >= totalLength) return null
        val initialBytes = minOf(CUES_INITIAL_FETCH_BYTES.toLong(), totalLength - cuesOffset).toInt()
        val firstBuf = readRange(uri, cuesOffset, initialBytes, totalLength) ?: return null
        val id = readElementId(firstBuf, 0, firstBuf.size) ?: return null
        if (id.value != ID_CUES) return null
        val size = readElementSize(firstBuf, id.nextPos, firstBuf.size) ?: return null
        val headerLen = size.nextPos
        val maxRead = minOf(MAX_CUES_READ_BYTES.toLong(), totalLength - cuesOffset).toInt()
        val targetTotal = if (size.value == UNKNOWN_SIZE) {
            maxRead
        } else {
            val neededLong = headerLen.toLong() + size.value
            minOf(maxRead.toLong(), neededLong).toInt()
        }

        val cuesBuf = if (firstBuf.size >= targetTotal) {
            firstBuf
        } else {
            val tailOffset = cuesOffset + firstBuf.size.toLong()
            val tailNeed = targetTotal - firstBuf.size
            val tail = readRange(uri, tailOffset, tailNeed, totalLength)
            if (tail != null && tail.isNotEmpty()) {
                val combined = ByteArray(firstBuf.size + tail.size)
                System.arraycopy(firstBuf, 0, combined, 0, firstBuf.size)
                System.arraycopy(tail, 0, combined, firstBuf.size, tail.size)
                combined
            } else {
                firstBuf
            }
        }

        val parseEnd = if (size.value == UNKNOWN_SIZE) {
            cuesBuf.size
        } else {
            minOf(cuesBuf.size.toLong(), headerLen.toLong() + size.value).toInt()
        }

        val entries = ArrayList<CueEntry>(256)
        var pos = headerLen
        while (pos < parseEnd) {
            val elemId = readElementId(cuesBuf, pos, parseEnd) ?: break
            val elemSize = readElementSize(cuesBuf, elemSizeStart = elemId.nextPos, end = parseEnd) ?: break
            val elemContentStart = elemSize.nextPos
            val elemContentEndLong = if (elemSize.value == UNKNOWN_SIZE) {
                parseEnd.toLong()
            } else {
                elemContentStart.toLong() + elemSize.value
            }
            if (elemContentEndLong > parseEnd.toLong()) break
            val elemContentEnd = elemContentEndLong.toInt()

            if (elemId.value == ID_CUE_POINT) {
                var cueTime = -1L
                var bestAbsPos = -1L
                var cp = elemContentStart
                while (cp < elemContentEnd) {
                    val childId = readElementId(cuesBuf, cp, elemContentEnd) ?: break
                    val childSize = readElementSize(cuesBuf, childId.nextPos, elemContentEnd) ?: break
                    if (childSize.value == UNKNOWN_SIZE) break
                    val childEndLong = childSize.nextPos.toLong() + childSize.value
                    if (childEndLong > elemContentEnd.toLong()) break
                    val childEnd = childEndLong.toInt()

                    when (childId.value) {
                        ID_CUE_TIME -> {
                            if (childSize.value in 0L..8L) {
                                cueTime = readUnsignedInt(cuesBuf, childSize.nextPos, childSize.value.toInt())
                            }
                        }
                        ID_CUE_TRACK_POSITIONS -> {
                            var tp = childSize.nextPos
                            while (tp < childEnd) {
                                val tpId = readElementId(cuesBuf, tp, childEnd) ?: break
                                val tpSize = readElementSize(cuesBuf, tpId.nextPos, childEnd) ?: break
                                if (tpSize.value == UNKNOWN_SIZE) break
                                val tpEndLong = tpSize.nextPos.toLong() + tpSize.value
                                if (tpEndLong > childEnd.toLong()) break
                                val tpEnd = tpEndLong.toInt()

                                if (tpId.value == ID_CUE_CLUSTER_POSITION && tpSize.value in 0L..8L) {
                                    val relPos = readUnsignedInt(cuesBuf, tpSize.nextPos, tpSize.value.toInt())
                                    if (relPos >= 0L && relPos < totalLength - segmentContentStart) {
                                        val absPos = segmentContentStart + relPos
                                        if (absPos > segmentContentStart && absPos < totalLength) {
                                            if (bestAbsPos < 0L || absPos < bestAbsPos) {
                                                bestAbsPos = absPos
                                            }
                                        }
                                    }
                                }
                                if (tpEnd <= tp) break
                                tp = tpEnd
                            }
                        }
                    }

                    if (childEnd <= cp) break
                    cp = childEnd
                }

                if (cueTime >= 0L && bestAbsPos > segmentContentStart && bestAbsPos < totalLength) {
                    val timeUs = if (timestampScaleNs > 0L && cueTime <= Long.MAX_VALUE / timestampScaleNs) {
                        (cueTime * timestampScaleNs) / 1_000L
                    } else {
                        ((cueTime.toDouble() * timestampScaleNs.toDouble()) / 1_000.0).toLong()
                    }
                    if (timeUs >= 0L) {
                        entries.add(CueEntry(timeUs = timeUs, position = bestAbsPos))
                    }
                }
            }

            if (elemSize.value == UNKNOWN_SIZE || elemContentEnd <= pos) break
            pos = elemContentEnd
        }

        if (entries.isEmpty()) return null

        entries.sortWith(compareBy<CueEntry>({ it.timeUs }, { it.position }))
        val positions = LongArray(entries.size)
        val timesUs = LongArray(entries.size)
        var count = 0
        var lastTime = -1L
        for (entry in entries) {
            if (entry.timeUs > lastTime) {
                timesUs[count] = entry.timeUs
                positions[count] = entry.position
                lastTime = entry.timeUs
                count++
            }
        }

        if (count < 2 && !(count == 1 && timesUs[0] > 0L)) {
            return null
        }

        val finalPositions = if (count == positions.size) positions else positions.copyOf(count)
        val finalTimesUs = if (count == timesUs.size) timesUs else timesUs.copyOf(count)

        Log.i(
            ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
            "SEEK_INDEX mode=CUES cuesCount=$count seekHeadsFollowed=$seekHeadsFollowed durationMs=${durationUs / 1000L} totalBytes=$totalLength"
        )
        return IndexSeekMap(finalPositions, finalTimesUs, durationUs)
    }

    @Throws(IOException::class)
    private fun syncToNextCluster(input: ExtractorInput, seekPosition: PositionHolder): Int {
        val buf = ByteArray(CLUSTER_SYNC_CHUNK_BYTES + CLUSTER_SYNC_OVERLAP_BYTES)
        var bufferBasePos = input.position
        var validLen = 0
        val fileLen = lastKnownLength

        while (clusterSyncScannedBytes < MAX_CLUSTER_SYNC_BYTES) {
            val remainingBudget = (MAX_CLUSTER_SYNC_BYTES - clusterSyncScannedBytes)
                .coerceAtMost((buf.size - validLen).toLong())
                .toInt()
            if (remainingBudget <= 0) break

            val n = input.read(buf, validLen, remainingBudget)
            if (n == Media3C.RESULT_END_OF_INPUT) {
                pendingClusterSync = false
                return Extractor.RESULT_END_OF_INPUT
            }
            if (n <= 0) continue

            clusterSyncScannedBytes += n.toLong()
            validLen += n

            val scanLimit = (validLen - CLUSTER_SYNC_OVERLAP_BYTES).coerceAtLeast(0)
            var i = 0
            while (i < scanLimit) {
                if (buf[i] == 0x1F.toByte() &&
                    buf[i + 1] == 0x43.toByte() &&
                    buf[i + 2] == 0xB6.toByte() &&
                    buf[i + 3] == 0x75.toByte()
                ) {
                    val alignedPos = bufferBasePos + i.toLong()
                    val remainingInFile = if (fileLen > 0L) fileLen - alignedPos else -1L
                    if (isValidClusterStart(buf, i, validLen, remainingInFile)) {
                        pendingClusterSync = false
                        delegate.seek(alignedPos, lastSeekTimeUs)
                        if (alignedPos == input.position) {
                            return SYNC_READY_CONTINUE
                        }
                        seekPosition.position = alignedPos
                        return Extractor.RESULT_SEEK
                    }
                }
                i++
            }

            if (validLen > CLUSTER_SYNC_OVERLAP_BYTES) {
                val shift = validLen - CLUSTER_SYNC_OVERLAP_BYTES
                System.arraycopy(buf, shift, buf, 0, CLUSTER_SYNC_OVERLAP_BYTES)
                bufferBasePos += shift.toLong()
                validLen = CLUSTER_SYNC_OVERLAP_BYTES
            }
        }

        // Bounded scan exhausted; stop scanning and reset cleanly to the requested offset.
        pendingClusterSync = false
        Log.w(
            ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
            "SEEK_INDEX cluster sync exhausted after $clusterSyncScannedBytes bytes from $lastSeekPosition"
        )
        delegate.seek(lastSeekPosition, lastSeekTimeUs)
        seekPosition.position = lastSeekPosition
        return Extractor.RESULT_SEEK
    }

    private fun isValidClusterStart(
        buf: ByteArray,
        offset: Int,
        end: Int,
        remainingInFile: Long
    ): Boolean {
        val size = readElementSize(buf, offset + 4, end) ?: return false
        if (size.value != UNKNOWN_SIZE) {
            if (size.value <= 0L) return false
            if (remainingInFile > 0L && size.value > remainingInFile + 16L) return false
        }

        val contentStart = size.nextPos
        val searchEnd = minOf(end, contentStart + CLUSTER_TIMESTAMP_SEARCH_BYTES)
        var pos = contentStart
        while (pos < searchEnd) {
            val childId = readElementId(buf, pos, searchEnd) ?: return false
            val childSize = readElementSize(buf, childId.nextPos, searchEnd) ?: return false
            if (childId.value == ID_CLUSTER_TIMESTAMP) {
                return childSize.value in 1L..8L && childSize.nextPos + childSize.value <= end.toLong()
            }
            if (childSize.value == UNKNOWN_SIZE) return false
            val nextLong = childSize.nextPos.toLong() + childSize.value
            if (nextLong > searchEnd.toLong() || nextLong <= pos.toLong()) return false
            pos = nextLong.toInt()
        }
        return false
    }

    private fun readRange(uri: Uri, offset: Long, maxBytes: Int, totalLength: Long): ByteArray? {
        if (offset < 0L || offset >= totalLength || maxBytes <= 0) return null
        val len = minOf(maxBytes.toLong(), totalLength - offset).toInt()
        if (len <= 0) return null

        val dataSource = dataSourceFactory.createDataSource()
        return try {
            val spec = DataSpec.Builder()
                .setUri(uri)
                .setPosition(offset)
                .setLength(len.toLong())
                .build()
            dataSource.open(spec)
            val buffer = ByteArray(len)
            var totalRead = 0
            while (totalRead < len) {
                val n = dataSource.read(buffer, totalRead, len - totalRead)
                if (n == Media3C.RESULT_END_OF_INPUT) break
                if (n <= 0) break
                totalRead += n
            }
            if (totalRead <= 0) null
            else if (totalRead == buffer.size) buffer
            else buffer.copyOf(totalRead)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { dataSource.close() }
        }
    }

    @Keep
    private data class VintResult(val value: Long, val nextPos: Int)

    private fun readElementId(buf: ByteArray, start: Int, end: Int): VintResult? {
        if (start < 0 || start >= end) return null
        val first = buf[start].toInt() and 0xFF
        val length = when {
            (first and 0x80) != 0 -> 1
            (first and 0x40) != 0 -> 2
            (first and 0x20) != 0 -> 3
            (first and 0x10) != 0 -> 4
            else -> return null
        }
        if (start + length > end) return null
        var value = first.toLong()
        for (i in 1 until length) {
            value = (value shl 8) or (buf[start + i].toLong() and 0xFFL)
        }
        return VintResult(value = value, nextPos = start + length)
    }

    private fun readElementSize(buf: ByteArray, elemSizeStart: Int, end: Int): VintResult? {
        if (elemSizeStart < 0 || elemSizeStart >= end) return null
        val first = buf[elemSizeStart].toInt() and 0xFF
        if (first == 0) return null
        var mask = 0x80
        var length = 1
        while (length <= 8 && (first and mask) == 0) {
            mask = mask ushr 1
            length++
        }
        if (length > 8 || elemSizeStart + length > end) return null
        var value = (first and (mask - 1)).toLong()
        for (i in 1 until length) {
            value = (value shl 8) or (buf[elemSizeStart + i].toLong() and 0xFFL)
        }
        val allOnes = (1L shl (7 * length)) - 1L
        val finalValue = if (value == allOnes) UNKNOWN_SIZE else value
        return VintResult(value = finalValue, nextPos = elemSizeStart + length)
    }

    private fun readUnsignedInt(buf: ByteArray, start: Int, length: Int): Long {
        var value = 0L
        for (i in 0 until length) {
            value = (value shl 8) or (buf[start + i].toLong() and 0xFFL)
        }
        return value
    }

    companion object {
        private const val SYNC_READY_CONTINUE = -1000
        private const val UNKNOWN_SIZE = -1L
        private const val DEFAULT_TIMESTAMP_SCALE_NS = 1_000_000L
        private const val MAX_CACHED_SEEK_MAPS = 4
        private val HEX_CHARS = "0123456789abcdef".toCharArray()

        @Keep
        private data class CachedSeekMap(
            val seekMap: IndexSeekMap,
            val segmentContentStart: Long
        )

        private val seekMapCacheLock = Any()
        private val seekMapCache = object : LinkedHashMap<String, CachedSeekMap>(8, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedSeekMap>?): Boolean {
                return size > MAX_CACHED_SEEK_MAPS
            }
        }

        private const val HEADER_SCAN_BYTES = 1024 * 1024          // 1 MiB
        private const val INFO_FETCH_BYTES = 64 * 1024             // 64 KiB
        private const val MAX_SEEK_HEAD_BYTES = 256 * 1024         // 256 KiB
        private const val CUES_INITIAL_FETCH_BYTES = 256 * 1024    // 256 KiB
        private const val MAX_CUES_READ_BYTES = 8 * 1024 * 1024    // 8 MiB
        private const val MAX_SEEK_HEAD_DEPTH = 4

        private const val CLUSTER_SYNC_CHUNK_BYTES = 64 * 1024
        private const val CLUSTER_SYNC_OVERLAP_BYTES = 48
        private const val CLUSTER_TIMESTAMP_SEARCH_BYTES = 32
        private const val MAX_CLUSTER_SYNC_BYTES = 16L * 1024L * 1024L

        // EBML / Matroska Element IDs (marker bit preserved)
        private const val ID_EBML = 0x1A45DFA3L
        private const val ID_SEGMENT = 0x18538067L
        private const val ID_SEEK_HEAD = 0x114D9B74L
        private const val ID_SEEK = 0x4DBBL
        private const val ID_SEEK_ID = 0x53ABL
        private const val ID_SEEK_POSITION = 0x53ACL
        private const val ID_INFO = 0x1549A966L
        private const val ID_TIMESTAMP_SCALE = 0x2AD7B1L
        private const val ID_CLUSTER = 0x1F43B675L
        private const val ID_CLUSTER_TIMESTAMP = 0xE7L
        private const val ID_CUES = 0x1C53BB6BL
        private const val ID_CUE_POINT = 0xBBL
        private const val ID_CUE_TIME = 0xB3L
        private const val ID_CUE_TRACK_POSITIONS = 0xB7L
        private const val ID_CUE_CLUSTER_POSITION = 0xF1L
    }
}
