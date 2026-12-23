package com.clotube.app.media

import android.net.Uri
import android.os.SystemClock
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
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Session-scoped 1 MiB aligned in-memory LRU multi-range block cache for Google Drive streams.
 * - Keeps 1 MiB block granularity for fast random probes and loosely interleaved MP4s.
 * - Pins block=0 and the EOF block (per mediaKey, max 2 entries) so header/Cues metadata survives seeks.
 * - On random jumps (>2 blocks), increments stream generation, cancels stale prefetch calls
 *   (never cancelling a call awaited by the reader thread), and fetches only the single 1 MiB block.
 * - On sequential forward reads, coalesces up to 2 concurrent 4 MiB (4x1 MiB) prefetch batches
 *   and progressively slices each 1 MiB block into the LRU as bytes arrive.
 */
@Keep
class DriveBlockCache(
    val blockSize: Int = BLOCK_SIZE,
    private val maxCachedBlocks: Int = MAX_CACHED_BLOCKS
) {
    companion object {
        const val BLOCK_SIZE = 1024 * 1024 // 1 MiB aligned blocks
        const val MAX_CACHED_BLOCKS = 64   // 64 MiB LRU RAM cap per active player session
        const val PREFETCH_BATCH_BLOCKS = 4 // 4 MiB coalesced Range request during sequential reads
        const val MAX_CONCURRENT_PREFETCH_BATCHES = 3 // 12 MiB in-flight sequential headroom for 4K HDR
        const val PREFETCH_POOL_THREADS = 3
        const val BLOCK_CALL_TIMEOUT_SECONDS = 25L
        const val STATS_LOG_INTERVAL_MS = 5_000L
        private const val MAX_PINNED_PER_MEDIA = 2
        private const val USER_AGENT = "Clotube/1.0"

        // Process-wide Content-Range learned totals so retries, reloads, and reopens never revert to -1.
        private val globalLearnedTotals = ConcurrentHashMap<String, Long>()

        fun getGlobalLearnedTotalSize(key: String): Long {
            globalLearnedTotals[key]?.takeIf { it > 0L }?.let { return it }
            if (key.startsWith("drive:")) {
                globalLearnedTotals[key.removePrefix("drive:")]?.takeIf { it > 0L }?.let { return it }
            } else {
                globalLearnedTotals["drive:$key"]?.takeIf { it > 0L }?.let { return it }
            }
            return -1L
        }

        fun recordGlobalLearnedTotalSize(mediaKey: String, totalBytes: Long) {
            if (totalBytes > 0L) {
                globalLearnedTotals[mediaKey] = totalBytes
                if (mediaKey.startsWith("drive:")) {
                    globalLearnedTotals[mediaKey.removePrefix("drive:")] = totalBytes
                }
            }
        }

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

    @Keep
    private class PrefetchBatchHandle(
        val generation: Long,
        val startBlock: Long,
        val endBlock: Long
    ) {
        private var readerCount: Int = 0
        private var cancelled: Boolean = false
        private var call: Call? = null

        fun isCancelled(): Boolean = synchronized(this) { cancelled }

        fun attachReader(): Boolean = synchronized(this) {
            if (cancelled) return false
            readerCount++
            true
        }

        fun detachReader() = synchronized(this) {
            if (readerCount > 0) readerCount--
        }

        fun bindCall(newCall: Call): Boolean {
            var cancelNow = false
            synchronized(this) {
                if (cancelled) {
                    cancelNow = true
                } else {
                    call = newCall
                }
            }
            if (cancelNow) {
                runCatching { newCall.cancel() }
                return false
            }
            return true
        }

        fun cancelIfNoReader(): Boolean {
            var callToCancel: Call? = null
            synchronized(this) {
                if (readerCount > 0 || cancelled) return false
                cancelled = true
                callToCancel = call
            }
            if (callToCancel != null) {
                runCatching { callToCancel?.cancel() }
            }
            return true
        }
    }

    @Keep
    private class InFlightEntry(
        val future: CompletableFuture<CachedBlock>,
        val batchHandle: PrefetchBatchHandle? = null
    )

    @Keep
    private class MediaStreamState {
        val generation = AtomicLong(0L)
        @Volatile
        var lastReadBlock: Long = -1L
        @Volatile
        var consecutiveSequentialCount: Int = 0
        val inFlightPrefetchBatches = AtomicInteger(0)
        val activePrefetchBatches = CopyOnWriteArraySet<PrefetchBatchHandle>()
    }

    private val cacheLock = Any()
    private val lruCache = object : LinkedHashMap<BlockKey, CachedBlock>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<BlockKey, CachedBlock>?): Boolean {
            return size > maxCachedBlocks
        }
    }

    // Separate tiny 2-entry pinned map per mediaKey for block=0 and EOF block.
    private val pinnedCache = ConcurrentHashMap<String, ConcurrentHashMap<Long, CachedBlock>>()

    private val inFlightLock = Any()
    private val inFlight = HashMap<BlockKey, InFlightEntry>()
    private val learnedTotals = ConcurrentHashMap<String, Long>()
    private val streamStates = ConcurrentHashMap<String, MediaStreamState>()

    private val cacheHits = AtomicLong(0L)
    private val cacheMisses = AtomicLong(0L)
    private val lastStatsLogElapsedMs = AtomicLong(0L)
    private val _lastProgressElapsedMs = AtomicLong(0L)
    private val _totalBytesFetched = AtomicLong(0L)
    private val _blocksFetched = AtomicLong(0L)
    private val prefetchThreadCounter = AtomicInteger(1)
    private val isReleased = AtomicBoolean(false)
    private val sessionTag = Any()

    val lastProgressElapsedMs: Long
        get() = _lastProgressElapsedMs.get()

    val totalBytesFetched: Long
        get() = _totalBytesFetched.get()

    val blocksFetched: Long
        get() = _blocksFetched.get()

    @Volatile
    private var prefetchExecutor: ExecutorService? = null

    private fun getStreamState(mediaKey: String): MediaStreamState {
        return streamStates.getOrPut(mediaKey) { MediaStreamState() }
    }

    private fun getOrCreatePrefetchExecutor(): ExecutorService? {
        if (isReleased.get()) return null
        val existing = prefetchExecutor
        if (existing != null && !existing.isShutdown) return existing
        synchronized(this) {
            if (isReleased.get()) return null
            val current = prefetchExecutor
            if (current != null && !current.isShutdown) return current
            return Executors.newFixedThreadPool(PREFETCH_POOL_THREADS) { runnable ->
                Thread(runnable, "ClotubeBlockPrefetch-${prefetchThreadCounter.getAndIncrement()}").apply {
                    isDaemon = true
                }
            }.also { prefetchExecutor = it }
        }
    }

    fun getLearnedTotalSize(mediaKey: String): Long {
        learnedTotals[mediaKey]?.takeIf { it > 0L }?.let { return it }
        val global = getGlobalLearnedTotalSize(mediaKey)
        if (global > 0L) {
            learnedTotals[mediaKey] = global
            return global
        }
        return -1L
    }

    fun recordLearnedTotalSize(mediaKey: String, totalBytes: Long) {
        if (totalBytes > 0L) {
            learnedTotals[mediaKey] = totalBytes
            recordGlobalLearnedTotalSize(mediaKey, totalBytes)
        }
    }

    fun cachedBlockCount(): Int {
        val lruCount = synchronized(cacheLock) { lruCache.size }
        var pinnedCount = 0
        for (map in pinnedCache.values) {
            pinnedCount += map.size
        }
        return lruCount + pinnedCount
    }

    fun getHitCount(): Long = cacheHits.get()

    fun getMissCount(): Long = cacheMisses.get()

    fun logStats(reason: String = "interval") {
        val now = SystemClock.elapsedRealtime()
        val prev = lastStatsLogElapsedMs.get()
        if (prev != 0L && now - prev < STATS_LOG_INTERVAL_MS) return
        if (!lastStatsLogElapsedMs.compareAndSet(prev, now)) return

        val hits = cacheHits.get()
        val misses = cacheMisses.get()
        val cached = cachedBlockCount()
        Log.i(
            ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
            "BLOCK_CACHE_STATS reason=$reason hits=$hits misses=$misses cached=$cached bytes=${_totalBytesFetched.get()} blocks=${_blocksFetched.get()}"
        )
    }

    private fun isPinnedBlockIndex(blockIndex: Long, knownTotalBytes: Long): Boolean {
        if (blockIndex == 0L) return true
        if (knownTotalBytes <= 0L) return false
        val lastBlockIndex = (knownTotalBytes - 1L) / blockSize.toLong()
        return blockIndex == lastBlockIndex
    }

    private fun getFromCache(key: BlockKey): CachedBlock? {
        pinnedCache[key.mediaKey]?.get(key.blockIndex)?.let { return it }
        return synchronized(cacheLock) { lruCache[key] }
    }

    private fun putInCache(key: BlockKey, block: CachedBlock, knownTotalBytes: Long) {
        if (isReleased.get() || block.validLength <= 0) return
        if (isPinnedBlockIndex(key.blockIndex, knownTotalBytes)) {
            val mediaPins = pinnedCache.getOrPut(key.mediaKey) { ConcurrentHashMap(MAX_PINNED_PER_MEDIA) }
            if (mediaPins.containsKey(key.blockIndex) || mediaPins.size < MAX_PINNED_PER_MEDIA) {
                mediaPins[key.blockIndex] = block
                return
            }
            // If a learned total size shifted the EOF block index, replace the non-zero pin.
            if (key.blockIndex != 0L) {
                val oldKey = mediaPins.keys.firstOrNull { it != 0L }
                if (oldKey != null) {
                    mediaPins.remove(oldKey)
                }
                mediaPins[key.blockIndex] = block
                return
            }
        }
        synchronized(cacheLock) {
            lruCache[key] = block
        }
    }

    private fun isBlockCachedOrInFlight(mediaKey: String, blockIndex: Long): Boolean {
        val key = BlockKey(mediaKey, blockIndex)
        if (getFromCache(key) != null) return true
        return synchronized(inFlightLock) { inFlight.containsKey(key) }
    }

    private fun cancelStalePrefetches(state: MediaStreamState, currentGen: Long) {
        for (handle in state.activePrefetchBatches) {
            if (handle.generation < currentGen) {
                if (handle.cancelIfNoReader()) {
                    state.activePrefetchBatches.remove(handle)
                }
            }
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
        val state = getStreamState(mediaKey)
        val prev = state.lastReadBlock
        state.lastReadBlock = blockIndex

        // Random jump (>2 blocks): bump generation, cancel stale prefetches, fetch only 1 MiB.
        if (prev >= 0L && abs(blockIndex - prev) > 2L) {
            val newGen = state.generation.incrementAndGet()
            state.consecutiveSequentialCount = 0
            cancelStalePrefetches(state, newGen)
            if (cacheHits.get() > 0L || cacheMisses.get() > 0L) {
                logStats(reason = "seek")
            }
            return
        }

        if (prev < 0L || blockIndex == prev) {
            return
        }

        // Sequential forward step (or tiny +2 interleave hop).
        if (blockIndex == prev + 1L) {
            state.consecutiveSequentialCount = (state.consecutiveSequentialCount + 1).coerceAtMost(1000)
        }

        if (state.consecutiveSequentialCount < 1 || isReleased.get()) return
        if (state.inFlightPrefetchBatches.get() >= MAX_CONCURRENT_PREFETCH_BATCHES) return

        val knownTotal = maxOf(fileSizeHint, getLearnedTotalSize(mediaKey))
        val lastValidBlock = if (knownTotal > 0L) {
            (knownTotal - 1L) / blockSize.toLong()
        } else {
            Long.MAX_VALUE
        }
        val gen = state.generation.get()
        val maxLookaheadBlocks = MAX_CONCURRENT_PREFETCH_BATCHES * PREFETCH_BATCH_BLOCKS
        var cursorBlock = blockIndex + 1L
        val scanEndBlock = if (lastValidBlock == Long.MAX_VALUE) {
            cursorBlock + maxLookaheadBlocks - 1L
        } else {
            minOf(lastValidBlock, cursorBlock + maxLookaheadBlocks - 1L)
        }

        while (cursorBlock <= scanEndBlock &&
            state.inFlightPrefetchBatches.get() < MAX_CONCURRENT_PREFETCH_BATCHES &&
            state.generation.get() == gen &&
            !isReleased.get()
        ) {
            // Skip already-cached or in-flight blocks.
            if (isBlockCachedOrInFlight(mediaKey, cursorBlock)) {
                cursorBlock++
                continue
            }

            val batchStart = cursorBlock
            var batchEnd = batchStart
            val maxBatchEnd = minOf(scanEndBlock, batchStart + PREFETCH_BATCH_BLOCKS - 1L)
            while (batchEnd + 1L <= maxBatchEnd && !isBlockCachedOrInFlight(mediaKey, batchEnd + 1L)) {
                batchEnd++
            }
            cursorBlock = batchEnd + 1L

            schedulePrefetchBatch(
                state = state,
                gen = gen,
                mediaKey = mediaKey,
                uri = uri,
                startBlock = batchStart,
                endBlock = batchEnd,
                okHttpClient = okHttpClient,
                fileSizeHint = knownTotal,
                diagnostics = diagnostics
            )
        }
    }

    private fun schedulePrefetchBatch(
        state: MediaStreamState,
        gen: Long,
        mediaKey: String,
        uri: Uri,
        startBlock: Long,
        endBlock: Long,
        okHttpClient: OkHttpClient,
        fileSizeHint: Long,
        diagnostics: StreamHttpDiagnostics?
    ) {
        val executor = getOrCreatePrefetchExecutor() ?: return
        val handle = PrefetchBatchHandle(gen, startBlock, endBlock)
        val futures = HashMap<Long, CompletableFuture<CachedBlock>>()

        synchronized(inFlightLock) {
            if (isReleased.get() || state.generation.get() != gen) return
            for (idx in startBlock..endBlock) {
                val key = BlockKey(mediaKey, idx)
                if (getFromCache(key) != null || inFlight.containsKey(key)) {
                    // Abort batch registration cleanly if another thread claimed a block in this span.
                    for ((regIdx, regFuture) in futures) {
                        val regKey = BlockKey(mediaKey, regIdx)
                        inFlight.remove(regKey)
                        regFuture.cancel(false)
                    }
                    return
                }
                val f = CompletableFuture<CachedBlock>()
                inFlight[key] = InFlightEntry(f, handle)
                futures[idx] = f
            }
        }

        state.activePrefetchBatches.add(handle)
        state.inFlightPrefetchBatches.incrementAndGet()

        val submitted = runCatching {
            executor.execute {
                try {
                    if (isReleased.get() || state.generation.get() != gen || handle.isCancelled()) {
                        val cancelEx = CancellationException("Stale prefetch batch cancelled ($startBlock..$endBlock)")
                        completeRemainingExceptionally(mediaKey, futures, cancelEx)
                        return@execute
                    }
                    fetchBatchFromNetwork(
                        mediaKey = mediaKey,
                        uri = uri,
                        startBlock = startBlock,
                        endBlock = endBlock,
                        okHttpClient = okHttpClient,
                        fileSizeHint = fileSizeHint,
                        diagnostics = diagnostics,
                        isPrefetch = true,
                        batchHandle = handle,
                        futures = futures
                    )
                } catch (t: Throwable) {
                    completeRemainingExceptionally(mediaKey, futures, t)
                } finally {
                    removeBatchFutures(mediaKey, futures)
                    state.activePrefetchBatches.remove(handle)
                    state.inFlightPrefetchBatches.decrementAndGet()
                }
            }
        }.isSuccess

        if (!submitted) {
            completeRemainingExceptionally(mediaKey, futures, CancellationException("Prefetch executor unavailable"))
            removeBatchFutures(mediaKey, futures)
            state.activePrefetchBatches.remove(handle)
            state.inFlightPrefetchBatches.decrementAndGet()
        }
    }

    private fun completeRemainingExceptionally(
        mediaKey: String,
        futures: Map<Long, CompletableFuture<CachedBlock>>,
        error: Throwable
    ) {
        synchronized(inFlightLock) {
            for ((idx, future) in futures) {
                if (!future.isDone) {
                    future.completeExceptionally(error)
                }
                val key = BlockKey(mediaKey, idx)
                if (inFlight[key]?.future === future) {
                    inFlight.remove(key)
                }
            }
        }
    }

    private fun removeBatchFutures(
        mediaKey: String,
        futures: Map<Long, CompletableFuture<CachedBlock>>
    ) {
        synchronized(inFlightLock) {
            for ((idx, future) in futures) {
                val key = BlockKey(mediaKey, idx)
                if (inFlight[key]?.future === future) {
                    inFlight.remove(key)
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

        var attempt = 0
        while (true) {
            attempt++
            getFromCache(key)?.let { cached ->
                if (!isPrefetch) {
                    cacheHits.incrementAndGet()
                    logStats(reason = "hits")
                }
                return cached
            }

            var joinedEntry: InFlightEntry? = null
            var joinedHandle: PrefetchBatchHandle? = null
            var ownedFuture: CompletableFuture<CachedBlock>? = null

            synchronized(inFlightLock) {
                getFromCache(key)?.let { cached ->
                    if (!isPrefetch) {
                        cacheHits.incrementAndGet()
                        logStats(reason = "hits")
                    }
                    return cached
                }
                val existing = inFlight[key]
                if (existing != null) {
                    val handle = existing.batchHandle
                    if (handle == null || handle.attachReader()) {
                        joinedEntry = existing
                        joinedHandle = handle
                    } else {
                        // Existing prefetch batch was cancelled on a jump; replace with reader fetch.
                        inFlight.remove(key)
                        val created = CompletableFuture<CachedBlock>()
                        inFlight[key] = InFlightEntry(created, null)
                        ownedFuture = created
                    }
                } else {
                    val created = CompletableFuture<CachedBlock>()
                    inFlight[key] = InFlightEntry(created, null)
                    ownedFuture = created
                }
            }

            val futureToOwn = ownedFuture
            if (futureToOwn != null) {
                cacheMisses.incrementAndGet()
                val singleFutures = mapOf(blockIndex to futureToOwn)
                try {
                    fetchBatchFromNetwork(
                        mediaKey = mediaKey,
                        uri = uri,
                        startBlock = blockIndex,
                        endBlock = blockIndex,
                        okHttpClient = okHttpClient,
                        fileSizeHint = fileSizeHint,
                        diagnostics = diagnostics,
                        isPrefetch = isPrefetch,
                        batchHandle = null,
                        futures = singleFutures
                    )
                    return futureToOwn.get()
                } catch (t: Throwable) {
                    if (!futureToOwn.isDone) {
                        futureToOwn.completeExceptionally(t)
                    }
                    when (t) {
                        is IOException -> throw t
                        is RuntimeException -> throw t
                        else -> throw IOException(t.message ?: "Block fetch failed", t)
                    }
                } finally {
                    removeBatchFutures(mediaKey, singleFutures)
                }
            }

            val entry = joinedEntry ?: continue
            val handle = joinedHandle
            return try {
                entry.future.get()
            } catch (ce: CancellationException) {
                if (attempt < 2 && handle != null && handle.isCancelled()) {
                    continue
                }
                throw InterruptedIOException("Cancelled waiting for block $blockIndex")
            } catch (ie: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("Interrupted waiting for in-flight block $blockIndex")
            } catch (ee: ExecutionException) {
                val cause = ee.cause
                if (attempt < 2 && cause is CancellationException && handle != null && handle.isCancelled()) {
                    continue
                }
                when (cause) {
                    is IOException -> throw cause
                    is RuntimeException -> throw cause
                    else -> throw IOException(cause?.message ?: "In-flight block fetch failed", cause)
                }
            } finally {
                handle?.detachReader()
            }
        }
    }

    @Throws(IOException::class)
    private fun fetchBatchFromNetwork(
        mediaKey: String,
        uri: Uri,
        startBlock: Long,
        endBlock: Long,
        okHttpClient: OkHttpClient,
        fileSizeHint: Long,
        diagnostics: StreamHttpDiagnostics?,
        isPrefetch: Boolean,
        batchHandle: PrefetchBatchHandle?,
        futures: Map<Long, CompletableFuture<CachedBlock>>
    ) {
        val knownTotal = maxOf(fileSizeHint, getLearnedTotalSize(mediaKey))
        val blockSizeLong = blockSize.toLong()
        val batchStart = startBlock * blockSizeLong
        if (knownTotal > 0L && batchStart >= knownTotal) {
            val empty = CachedBlock(ByteArray(0), 0)
            for (idx in startBlock..endBlock) {
                futures[idx]?.complete(empty)
            }
            return
        }

        val requestedSpanBytes = (endBlock - startBlock + 1L) * blockSizeLong
        val batchEnd = if (knownTotal > 0L) {
            minOf(batchStart + requestedSpanBytes - 1L, knownTotal - 1L)
        } else {
            batchStart + requestedSpanBytes - 1L
        }

        val rangeHeader = "bytes=$batchStart-$batchEnd"
        val blocksLabel = if (startBlock == endBlock) "$startBlock" else "$startBlock..$endBlock"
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

        if (batchHandle != null && !batchHandle.bindCall(call)) {
            completeRemainingExceptionally(
                mediaKey,
                futures,
                CancellationException("Prefetch batch $blocksLabel cancelled before execute")
            )
            return
        }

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
                val empty = CachedBlock(ByteArray(0), 0)
                for (idx in startBlock..endBlock) {
                    futures[idx]?.complete(empty)
                }
                val elapsed = System.currentTimeMillis() - startMs
                Log.i(
                    ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                    "BLOCK_FETCH fileId=$fileIdForLog blocks=$blocksLabel range=$rangeHeader read=0 total=${getLearnedTotalSize(mediaKey)} ms=$elapsed prefetch=$isPrefetch code=416"
                )
                return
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
                    .setPosition(batchStart)
                    .setLength((batchEnd - batchStart + 1L).coerceAtLeast(1L))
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
                    if (respStart != null && respStart != batchStart) {
                        throw IOException("Unexpected Content-Range start $respStart for requested $batchStart ($contentRange)")
                    }
                }
            } else if (code == 200) {
                if (batchStart != 0L) {
                    throw IOException("Server returned HTTP 200 for non-zero offset $batchStart")
                }
                if (contentLength > 0L) {
                    recordLearnedTotalSize(mediaKey, contentLength)
                }
            }

            val body = resp.body ?: throw IOException("Empty response body for HTTP $code $rangeHeader")
            val stream = body.byteStream()
            val expectedTotalBytes = (batchEnd - batchStart + 1L).coerceAtLeast(1L)
            var totalRead = 0L
            var eofReached = false

            for (idx in startBlock..endBlock) {
                val blockStartOffset = idx * blockSizeLong
                val currentTotal = maxOf(knownTotal, getLearnedTotalSize(mediaKey))
                val remainingInBatch = expectedTotalBytes - totalRead
                if (eofReached || remainingInBatch <= 0L || (currentTotal > 0L && blockStartOffset >= currentTotal)) {
                    futures[idx]?.complete(CachedBlock(ByteArray(0), 0))
                    continue
                }
                val expectedBlockBytes = minOf(blockSizeLong, remainingInBatch).toInt().coerceIn(1, blockSize)
                val buffer = ByteArray(expectedBlockBytes)
                var blockRead = 0
                while (blockRead < expectedBlockBytes) {
                    if (Thread.interrupted()) {
                        runCatching { call.cancel() }
                        throw InterruptedIOException("Interrupted reading block $idx in $blocksLabel")
                    }
                    val n = stream.read(buffer, blockRead, expectedBlockBytes - blockRead)
                    if (n == -1) {
                        eofReached = true
                        break
                    }
                    blockRead += n
                    totalRead += n.toLong()
                    _totalBytesFetched.addAndGet(n.toLong())
                    _lastProgressElapsedMs.set(SystemClock.elapsedRealtime())
                }

                val cachedBlock = if (blockRead == buffer.size) {
                    CachedBlock(buffer, blockRead)
                } else {
                    CachedBlock(buffer.copyOf(blockRead), blockRead)
                }
                if (blockRead > 0) {
                    _blocksFetched.incrementAndGet()
                    putInCache(BlockKey(mediaKey, idx), cachedBlock, maxOf(knownTotal, getLearnedTotalSize(mediaKey)))
                }
                futures[idx]?.complete(cachedBlock)
            }

            // If server sent HTTP 200 for a full file, cancel remaining stream so we never drain gigabytes.
            if (code == 200 && contentLength > expectedTotalBytes) {
                runCatching { call.cancel() }
            }

            val elapsed = System.currentTimeMillis() - startMs
            Log.i(
                ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                "BLOCK_FETCH fileId=$fileIdForLog blocks=$blocksLabel range=$rangeHeader read=$totalRead total=${getLearnedTotalSize(mediaKey)} ms=$elapsed prefetch=$isPrefetch"
            )
        }
    }

    private fun parseUnsatisfiableTotal(contentRange: String): Long? {
        return CONTENT_RANGE_UNSAT_REGEX.find(contentRange)?.groupValues?.getOrNull(1)?.toLongOrNull()
    }

    fun clear() {
        for (state in streamStates.values) {
            val newGen = state.generation.incrementAndGet()
            cancelStalePrefetches(state, newGen)
            state.activePrefetchBatches.clear()
        }
        streamStates.clear()
        synchronized(cacheLock) {
            lruCache.clear()
        }
        pinnedCache.clear()
        synchronized(inFlightLock) {
            inFlight.clear()
        }
        learnedTotals.clear()
        cacheHits.set(0L)
        cacheMisses.set(0L)
        lastStatsLogElapsedMs.set(0L)
        _lastProgressElapsedMs.set(0L)
        _totalBytesFetched.set(0L)
        _blocksFetched.set(0L)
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
        val blockSizeLong = blockCache.blockSize.toLong()
        val blockIndex = cursor / blockSizeLong
        val offsetInBlock = (cursor % blockSizeLong).toInt()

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
        cursor += toCopy.toLong()
        if (bytesRemaining != Media3C.LENGTH_UNSET.toLong()) {
            bytesRemaining -= toCopy.toLong()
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
