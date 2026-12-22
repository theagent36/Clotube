package com.clotube.app.media

import android.net.Uri
import android.util.Log
import androidx.annotation.Keep
import androidx.annotation.OptIn
import androidx.media3.common.C as Media3C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Session-scoped 1 MB aligned in-memory LRU multi-range block cache for Google Drive streams.
 * Eliminates HTTP 206 Range ping-pong storms on loosely interleaved MP4/MKV files (e.g. Track A and
 * Track B stored ~500 KB apart) by coalescing concurrent reads into single-flight 1 MB blocks
 * with optional 1-block sequential lookahead prefetch.
 */
@Keep
class DriveBlockCache(
    val blockSize: Int = BLOCK_SIZE,
    private val maxCachedBlocks: Int = MAX_CACHED_BLOCKS
) {
    companion object {
        const val BLOCK_SIZE = 1024 * 1024 // 1 MB aligned blocks
        const val MAX_CACHED_BLOCKS = 24   // 24 MB RAM cap per active player session
        const val BLOCK_CALL_TIMEOUT_SECONDS = 25L
        private const val USER_AGENT = "Clotube/1.0"
        private const val STATS_LOG_INTERVAL_HITS = 100L

        private val CONTENT_RANGE_REGEX = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)
        private val CONTENT_RANGE_UNSAT_REGEX = Regex("""bytes\s+\*/(\d+)""", RegexOption.IGNORE_CASE)
        private val WHITESPACE_REGEX = Regex("\\s+")
        private val DRIVE_HOST_SUFFIXES = arrayOf(
            "googleapis.com",
            "googleusercontent.com",
            "google.com"
        )

        fun isDriveHost(host: String): Boolean {
            return DRIVE_HOST_SUFFIXES.any { suffix ->
                host.equals(suffix, ignoreCase = true) || host.endsWith(".$suffix", ignoreCase = true)
            }
        }

        fun extractDriveFileId(uri: Uri): String? {
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null
            val host = uri.host ?: return null
            if (!isDriveHost(host)) return null

            uri.getQueryParameter("fileId")?.takeIf { it.isNotBlank() }?.let { return it }
            uri.getQueryParameter("id")?.takeIf { it.isNotBlank() }?.let { return it }

            val segments = uri.pathSegments
            val filesIndex = segments.indexOf("files")
            if (filesIndex >= 0 && filesIndex + 1 < segments.size) {
                return segments[filesIndex + 1].takeIf { it.isNotBlank() }
            }
            return null
        }

        fun buildMediaKey(uri: Uri): String {
            extractDriveFileId(uri)?.let { return "drive:$it" }
            val names = uri.queryParameterNames
            if (names.isEmpty()) return uri.toString()
            val sensitive = setOf("access_token", "key", "signature", "token")
            val b = uri.buildUpon().clearQuery()
            for (name in names) {
                if (name.lowercase() !in sensitive) {
                    b.appendQueryParameter(name, uri.getQueryParameter(name))
                }
            }
            return b.build().toString()
        }
    }

    @Keep
    private data class BlockKey(val mediaKey: String, val blockIndex: Long)

    @Keep
    internal class CachedBlock(val data: ByteArray, val validLength: Int)

    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<BlockKey, CachedBlock>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<BlockKey, CachedBlock>?): Boolean {
            return size > maxCachedBlocks
        }
    }

    private val inFlightLock = Any()
    private val inFlight = HashMap<BlockKey, CompletableFuture<CachedBlock>>()
    private val learnedTotals = ConcurrentHashMap<String, Long>()
    private val lastRequestedBlockByMedia = ConcurrentHashMap<String, Long>()

    private val cacheHits = AtomicLong(0L)
    private val cacheMisses = AtomicLong(0L)
    private val isReleased = AtomicBoolean(false)
    private val sessionTag = Any()

    @Volatile
    private var prefetchExecutor: ExecutorService? = null

    private fun getOrCreatePrefetchExecutor(): ExecutorService? {
        if (isReleased.get()) return null
        val existing = prefetchExecutor
        if (existing != null && !existing.isShutdown) return existing
        synchronized(this) {
            if (isReleased.get()) return null
            val current = prefetchExecutor
            if (current != null && !current.isShutdown) return current
            return Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "ClotubeBlockPrefetch").apply { isDaemon = true }
            }.also { prefetchExecutor = it }
        }
    }

    fun getLearnedTotalSize(mediaKey: String): Long = learnedTotals[mediaKey] ?: -1L

    fun recordLearnedTotalSize(mediaKey: String, totalBytes: Long) {
        if (totalBytes > 0L) {
            learnedTotals[mediaKey] = totalBytes
        }
    }

    fun cachedBlockCount(): Int = synchronized(cacheLock) { lruCache.size }

    fun getHitCount(): Long = cacheHits.get()

    fun getMissCount(): Long = cacheMisses.get()

    fun logStats(reason: String = "interval") {
        val hits = cacheHits.get()
        val misses = cacheMisses.get()
        val cached = cachedBlockCount()
        Log.i(
            ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
            "BLOCK_CACHE_STATS reason=$reason hits=$hits misses=$misses cached=$cached"
        )
    }

    private fun getFromCache(key: BlockKey): CachedBlock? {
        return synchronized(cacheLock) { lruCache[key] }
    }

    private fun putInCache(key: BlockKey, block: CachedBlock) {
        if (isReleased.get() || block.validLength <= 0) return
        synchronized(cacheLock) {
            lruCache[key] = block
        }
    }

    internal fun onReaderBlockRequested(
        mediaKey: String,
        uri: Uri,
        blockIndex: Long,
        okHttpClient: OkHttpClient,
        fileSizeHint: Long,
        diagnostics: StreamHttpDiagnostics?
    ) {
        val prev = lastRequestedBlockByMedia.put(mediaKey, blockIndex)
        if (prev != null && blockIndex != prev && blockIndex != prev + 1L) {
            // Non-sequential jump / seek: log summary stats once.
            if (cacheHits.get() > 0L || cacheMisses.get() > 0L) {
                logStats(reason = "seek")
            }
            return
        }
        // Only prefetch 1 block ahead when reading sequentially.
        if (prev != null && blockIndex == prev + 1L && !isReleased.get()) {
            val knownTotal = maxOf(fileSizeHint, getLearnedTotalSize(mediaKey))
            val nextBlockStart = (blockIndex + 1L) * blockSize
            if (knownTotal > 0L && nextBlockStart >= knownTotal) return
            val nextKey = BlockKey(mediaKey, blockIndex + 1L)
            if (getFromCache(nextKey) != null) return
            val executor = getOrCreatePrefetchExecutor() ?: return
            runCatching {
                executor.execute {
                    if (isReleased.get()) return@execute
                    if (getFromCache(nextKey) != null) return@execute
                    runCatching {
                        getOrFetchBlock(
                            mediaKey = mediaKey,
                            uri = uri,
                            blockIndex = blockIndex + 1L,
                            okHttpClient = okHttpClient,
                            fileSizeHint = knownTotal,
                            diagnostics = diagnostics,
                            isPrefetch = true
                        )
                    }
                }
            }
        }
    }

    @Throws(IOException::class)
    internal fun getOrFetchBlock(
        mediaKey: String,
        uri: Uri,
        blockIndex: Long,
        okHttpClient: OkHttpClient,
        fileSizeHint: Long,
        diagnostics: StreamHttpDiagnostics?,
        isPrefetch: Boolean = false
    ): CachedBlock {
        if (Thread.interrupted()) {
            throw InterruptedIOException("Interrupted before block fetch")
        }
        val key = BlockKey(mediaKey, blockIndex)
        getFromCache(key)?.let { cached ->
            if (!isPrefetch) {
                val hits = cacheHits.incrementAndGet()
                if (hits % STATS_LOG_INTERVAL_HITS == 0L) {
                    logStats(reason = "hits")
                }
            }
            return cached
        }

        val future: CompletableFuture<CachedBlock>
        val isOwner: Boolean
        synchronized(inFlightLock) {
            getFromCache(key)?.let { cached ->
                if (!isPrefetch) {
                    val hits = cacheHits.incrementAndGet()
                    if (hits % STATS_LOG_INTERVAL_HITS == 0L) {
                        logStats(reason = "hits")
                    }
                }
                return cached
            }
            val existing = inFlight[key]
            if (existing != null) {
                future = existing
                isOwner = false
            } else {
                val created = CompletableFuture<CachedBlock>()
                inFlight[key] = created
                future = created
                isOwner = true
            }
        }

        if (isOwner) {
            cacheMisses.incrementAndGet()
            try {
                val fetched = fetchBlockFromNetwork(
                    mediaKey = mediaKey,
                    uri = uri,
                    blockIndex = blockIndex,
                    okHttpClient = okHttpClient,
                    fileSizeHint = fileSizeHint,
                    diagnostics = diagnostics,
                    isPrefetch = isPrefetch
                )
                if (fetched.validLength > 0) {
                    putInCache(key, fetched)
                }
                future.complete(fetched)
                return fetched
            } catch (t: Throwable) {
                future.completeExceptionally(t)
                when (t) {
                    is IOException -> throw t
                    is RuntimeException -> throw t
                    else -> throw IOException(t.message ?: "Block fetch failed", t)
                }
            } finally {
                synchronized(inFlightLock) {
                    inFlight.remove(key, future)
                }
            }
        }

        // Wait on shared in-flight request without cancelling a prefetch needed by subsequent reads.
        return try {
            future.get()
        } catch (ie: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Interrupted waiting for in-flight block $blockIndex")
        } catch (ee: ExecutionException) {
            val cause = ee.cause
            when (cause) {
                is IOException -> throw cause
                is RuntimeException -> throw cause
                else -> throw IOException(cause?.message ?: "In-flight block fetch failed", cause)
            }
        }
    }

    @Throws(IOException::class)
    private fun fetchBlockFromNetwork(
        mediaKey: String,
        uri: Uri,
        blockIndex: Long,
        okHttpClient: OkHttpClient,
        fileSizeHint: Long,
        diagnostics: StreamHttpDiagnostics?,
        isPrefetch: Boolean
    ): CachedBlock {
        val knownTotal = maxOf(fileSizeHint, getLearnedTotalSize(mediaKey))
        val blockStart = blockIndex * blockSize
        if (knownTotal > 0L && blockStart >= knownTotal) {
            return CachedBlock(ByteArray(0), 0)
        }
        val blockEnd = if (knownTotal > 0L) {
            minOf(blockStart + blockSize - 1L, knownTotal - 1L)
        } else {
            blockStart + blockSize - 1L
        }

        val rangeHeader = "bytes=$blockStart-$blockEnd"
        val request = Request.Builder()
            .url(uri.toString())
            .header("Range", rangeHeader)
            .header("User-Agent", USER_AGENT)
            .header("Accept-Encoding", "identity")
            .tag(sessionTag)
            .build()

        val startMs = System.currentTimeMillis()
        val call: Call = okHttpClient.newCall(request)
        call.timeout().timeout(BLOCK_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)

        val response: Response = call.execute()
        response.use { resp ->
            val code = resp.code
            val contentRange = resp.header("Content-Range").orEmpty()
            val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
            val fileIdForLog = extractDriveFileId(uri) ?: mediaKey.take(24)

            if (code == 416) {
                parseUnsatisfiableTotal(contentRange)?.let { total ->
                    recordLearnedTotalSize(mediaKey, total)
                }
                val elapsed = System.currentTimeMillis() - startMs
                Log.i(
                    ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                    "BLOCK_FETCH fileId=$fileIdForLog block=$blockIndex range=$rangeHeader read=0 total=${getLearnedTotalSize(mediaKey)} ms=$elapsed prefetch=$isPrefetch code=416"
                )
                return CachedBlock(ByteArray(0), 0)
            }

            if (code !in 200..299) {
                val preview = runCatching {
                    resp.peekBody(256).string()
                        .replace('\n', ' ')
                        .replace('\r', ' ')
                        .replace(WHITESPACE_REGEX, " ")
                        .trim()
                }.getOrNull().orEmpty()
                diagnostics?.recordResponse(code, resp.header("Content-Type").orEmpty(), "HTTP $code $preview".trim())
                val dataSpec = DataSpec.Builder()
                    .setUri(uri)
                    .setPosition(blockStart)
                    .setLength((blockEnd - blockStart + 1L).coerceAtLeast(1L))
                    .build()
                throw HttpDataSource.InvalidResponseCodeException(
                    code,
                    resp.message,
                    IOException("HTTP $code for $rangeHeader: $preview"),
                    resp.headers.toMultimap(),
                    dataSpec,
                    ByteArray(0)
                )
            }

            if (code == 206) {
                val match = CONTENT_RANGE_REGEX.find(contentRange)
                if (match != null) {
                    val respStart = match.groupValues[1].toLongOrNull()
                    val totalToken = match.groupValues[3]
                    if (totalToken != "*") {
                        totalToken.toLongOrNull()?.let { recordLearnedTotalSize(mediaKey, it) }
                    }
                    if (respStart != null && respStart != blockStart) {
                        throw IOException("Unexpected Content-Range start $respStart for requested $blockStart ($contentRange)")
                    }
                }
            } else if (code == 200) {
                if (blockStart != 0L) {
                    throw IOException("Server returned HTTP 200 for non-zero offset $blockStart")
                }
                if (contentLength > 0L) {
                    recordLearnedTotalSize(mediaKey, contentLength)
                }
            }

            val body = resp.body ?: throw IOException("Empty response body for HTTP $code $rangeHeader")
            val expectedBytes = (blockEnd - blockStart + 1L).toInt().coerceIn(1, blockSize)
            val buffer = ByteArray(expectedBytes)
            var totalRead = 0
            val stream = body.byteStream()
            while (totalRead < expectedBytes) {
                if (Thread.interrupted()) {
                    runCatching { call.cancel() }
                    throw InterruptedIOException("Interrupted reading block $blockIndex")
                }
                val n = stream.read(buffer, totalRead, expectedBytes - totalRead)
                if (n == -1) break
                totalRead += n
            }

            // If server sent HTTP 200 for a full file, cancel remaining stream so we never drain gigabytes.
            if (code == 200 && contentLength > expectedBytes) {
                runCatching { call.cancel() }
            }

            val elapsed = System.currentTimeMillis() - startMs
            Log.i(
                ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                "BLOCK_FETCH fileId=$fileIdForLog block=$blockIndex range=$rangeHeader read=$totalRead total=${getLearnedTotalSize(mediaKey)} ms=$elapsed prefetch=$isPrefetch"
            )
            return if (totalRead == buffer.size) {
                CachedBlock(buffer, totalRead)
            } else {
                CachedBlock(buffer.copyOf(totalRead), totalRead)
            }
        }
    }

    private fun parseUnsatisfiableTotal(contentRange: String): Long? {
        return CONTENT_RANGE_UNSAT_REGEX.find(contentRange)?.groupValues?.getOrNull(1)?.toLongOrNull()
    }

    fun clear() {
        synchronized(cacheLock) {
            lruCache.clear()
        }
        synchronized(inFlightLock) {
            inFlight.clear()
        }
        learnedTotals.clear()
        lastRequestedBlockByMedia.clear()
        cacheHits.set(0L)
        cacheMisses.set(0L)
    }

    fun release() {
        if (isReleased.compareAndSet(false, true)) {
            clear()
            runCatching { prefetchExecutor?.shutdownNow() }
            prefetchExecutor = null
        }
    }
}

/**
 * Media3 [DataSource] backed by [DriveBlockCache] for Google Drive http/https streams.
 * Non-Drive URIs delegate directly to [fallbackDataSource].
 */
@OptIn(UnstableApi::class)
class DriveBlockCacheDataSource(
    private val okHttpClient: OkHttpClient,
    private val blockCache: DriveBlockCache,
    private val fallbackDataSource: DataSource,
    private val fileSizeLookup: (fileId: String) -> Long?,
    private val diagnostics: StreamHttpDiagnostics? = null
) : DataSource {

    class Factory(
        private val okHttpClient: OkHttpClient,
        private val blockCache: DriveBlockCache,
        private val fallbackFactory: DataSource.Factory,
        private val fileSizeLookup: (fileId: String) -> Long?,
        private val diagnostics: StreamHttpDiagnostics? = null
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource {
            return DriveBlockCacheDataSource(
                okHttpClient = okHttpClient,
                blockCache = blockCache,
                fallbackDataSource = fallbackFactory.createDataSource(),
                fileSizeLookup = fileSizeLookup,
                diagnostics = diagnostics
            )
        }
    }

    private val transferListeners = ArrayList<TransferListener>()
    private var activeDataSpec: DataSpec? = null
    private var currentUri: Uri? = null
    private var currentMediaKey: String? = null
    private var currentFileSizeHint: Long = -1L
    private var cursor: Long = 0L
    private var bytesRemaining: Long = 0L
    private var usingFallback: Boolean = false
    private var opened: Boolean = false

    override fun addTransferListener(transferListener: TransferListener) {
        transferListeners.add(transferListener)
        fallbackDataSource.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val uri = dataSpec.uri
        val scheme = uri.scheme?.lowercase()
        val host = uri.host.orEmpty()
        val isDriveHttp = (scheme == "http" || scheme == "https") && DriveBlockCache.isDriveHost(host)

        if (!isDriveHttp) {
            usingFallback = true
            opened = true
            return fallbackDataSource.open(dataSpec)
        }

        usingFallback = false
        activeDataSpec = dataSpec
        currentUri = uri
        val mediaKey = DriveBlockCache.buildMediaKey(uri)
        currentMediaKey = mediaKey
        cursor = dataSpec.position

        val fileId = DriveBlockCache.extractDriveFileId(uri)
        val lookupSize = fileId?.let { fileSizeLookup(it) }?.takeIf { it >= 65_536L } ?: -1L
        val learnedSize = blockCache.getLearnedTotalSize(mediaKey)
        val specImpliedSize = if (dataSpec.length != Media3C.LENGTH_UNSET.toLong() && dataSpec.length > 0L) {
            dataSpec.position + dataSpec.length
        } else {
            -1L
        }

        val totalFileSize = when {
            lookupSize > 0L -> lookupSize
            learnedSize > 0L -> learnedSize
            specImpliedSize > 0L -> specImpliedSize
            else -> -1L
        }
        currentFileSizeHint = totalFileSize
        if (totalFileSize > 0L) {
            blockCache.recordLearnedTotalSize(mediaKey, totalFileSize)
        }

        for (listener in transferListeners) {
            listener.onTransferInitializing(this, dataSpec, true)
        }

        if (totalFileSize > 0L && dataSpec.position >= totalFileSize) {
            bytesRemaining = 0L
            opened = true
            for (listener in transferListeners) {
                listener.onTransferStart(this, dataSpec, true)
            }
            return 0L
        }

        bytesRemaining = when {
            dataSpec.length != Media3C.LENGTH_UNSET.toLong() -> dataSpec.length
            totalFileSize > 0L -> (totalFileSize - dataSpec.position).coerceAtLeast(0L)
            else -> Media3C.LENGTH_UNSET.toLong()
        }

        opened = true
        for (listener in transferListeners) {
            listener.onTransferStart(this, dataSpec, true)
        }
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (usingFallback) {
            return fallbackDataSource.read(buffer, offset, length)
        }
        if (length == 0) return 0
        if (bytesRemaining == 0L) return Media3C.RESULT_END_OF_INPUT

        val uri = currentUri ?: return Media3C.RESULT_END_OF_INPUT
        val mediaKey = currentMediaKey ?: return Media3C.RESULT_END_OF_INPUT
        val blockSize = blockCache.blockSize
        val blockIndex = cursor / blockSize
        val offsetInBlock = (cursor % blockSize).toInt()

        blockCache.onReaderBlockRequested(
            mediaKey = mediaKey,
            uri = uri,
            blockIndex = blockIndex,
            okHttpClient = okHttpClient,
            fileSizeHint = currentFileSizeHint,
            diagnostics = diagnostics
        )

        val block = blockCache.getOrFetchBlock(
            mediaKey = mediaKey,
            uri = uri,
            blockIndex = blockIndex,
            okHttpClient = okHttpClient,
            fileSizeHint = currentFileSizeHint,
            diagnostics = diagnostics,
            isPrefetch = false
        )

        val availableInBlock = block.validLength - offsetInBlock
        if (availableInBlock <= 0) {
            bytesRemaining = 0L
            return Media3C.RESULT_END_OF_INPUT
        }

        val cappedByRemaining = if (bytesRemaining != Media3C.LENGTH_UNSET.toLong()) {
            minOf(length.toLong(), bytesRemaining).toInt()
        } else {
            length
        }
        val toCopy = minOf(availableInBlock, cappedByRemaining)
        if (toCopy <= 0) return Media3C.RESULT_END_OF_INPUT

        System.arraycopy(block.data, offsetInBlock, buffer, offset, toCopy)
        cursor += toCopy
        if (bytesRemaining != Media3C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= toCopy
        }

        val spec = activeDataSpec
        if (spec != null) {
            for (listener in transferListeners) {
                listener.onBytesTransferred(this, spec, true, toCopy)
            }
        }
        return toCopy
    }

    override fun getUri(): Uri? {
        return if (usingFallback) fallbackDataSource.uri else currentUri
    }

    override fun close() {
        if (usingFallback) {
            usingFallback = false
            opened = false
            fallbackDataSource.close()
            return
        }
        val spec = activeDataSpec
        if (opened && spec != null) {
            for (listener in transferListeners) {
                listener.onTransferEnd(this, spec, true)
            }
        }
        opened = false
        activeDataSpec = null
        currentUri = null
        currentMediaKey = null
        bytesRemaining = 0L
    }
}
