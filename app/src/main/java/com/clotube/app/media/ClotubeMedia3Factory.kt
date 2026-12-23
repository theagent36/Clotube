package com.clotube.app.media

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.Keep
import androidx.annotation.OptIn
import androidx.media3.common.C as Media3C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegMediaSourceFactory
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@Keep
class StreamHttpDiagnostics {
    @Volatile
    var lastHttpCode: Int = 0
        private set

    @Volatile
    var lastHttpErrorSummary: String = ""
        private set

    @Volatile
    var lastHttpTimestampMs: Long = 0L
        private set

    @Volatile
    var lastContentType: String = ""
        private set

    fun recordResponse(code: Int, contentType: String, errorSummary: String = "") {
        lastHttpCode = code
        lastContentType = contentType
        if (errorSummary.isNotBlank() || code >= 400) {
            lastHttpErrorSummary = errorSummary.ifBlank { "HTTP $code" }
        } else if (code in 200..299) {
            lastHttpErrorSummary = ""
        }
        lastHttpTimestampMs = System.currentTimeMillis()
    }

    fun recordIoFailure(summary: String) {
        lastHttpCode = 0
        lastHttpErrorSummary = summary
        lastHttpTimestampMs = System.currentTimeMillis()
    }

    fun reset() {
        lastHttpCode = 0
        lastHttpErrorSummary = ""
        lastHttpTimestampMs = 0L
        lastContentType = ""
    }
}

@OptIn(UnstableApi::class)
object ClotubeMedia3Factory {

    const val MEDIA3_STREAM_TAG = "ClotubeMedia3"
    private const val USER_AGENT = "Clotube/1.0"

    private val DRIVE_HOST_SUFFIXES = arrayOf(
        "googleapis.com",
        "googleusercontent.com",
        "google.com"
    )

    private val WHITESPACE_REGEX = Regex("\\s+")

    fun buildStreamOkHttpClient(
        tokenProvider: () -> String?,
        onTokenExpired: () -> String?,
        diagnostics: StreamHttpDiagnostics? = null
    ): OkHttpClient {
        val lastLoggedRangeRef = AtomicReference("")

        val authAndUserAgentInterceptor = Interceptor { chain ->
            val original = chain.request()
            val builder = original.newBuilder()
                .header("User-Agent", USER_AGENT)

            if (isDriveHost(original.url.host)) {
                if (original.header("Authorization") == null) {
                    val token = tokenProvider()?.trim()
                    if (!token.isNullOrEmpty()) {
                        builder.header("Authorization", "Bearer $token")
                    }
                }
                if (original.header("Accept-Encoding") == null) {
                    builder.header("Accept-Encoding", "identity")
                }
            }

            val request = builder.build()
            val response = try {
                chain.proceed(request)
            } catch (ioe: IOException) {
                val summary = "${ioe.javaClass.simpleName}: ${ioe.message.orEmpty().take(96)}"
                diagnostics?.recordIoFailure(summary)
                Log.w(
                    MEDIA3_STREAM_TAG,
                    "HTTP_IO_FAIL url=${sanitizeUrlString(request.url.toString())} reqRange=${request.header("Range").orEmpty()} err=$summary"
                )
                throw ioe
            }

            val ct = response.header("Content-Type").orEmpty()
            val cl = response.header("Content-Length")?.toLongOrNull() ?: -1L
            val cr = response.header("Content-Range").orEmpty()
            val ce = response.header("Content-Encoding").orEmpty()
            val rangeHdr = request.header("Range").orEmpty()
            val isTextOrJson = ct.contains("json", ignoreCase = true) ||
                ct.contains("html", ignoreCase = true) ||
                ct.contains("text", ignoreCase = true)
            val isRangeStartZero = rangeHdr.startsWith("bytes=0-", ignoreCase = true)
            val isAuthOrQuotaCode = response.code == 401 || response.code == 403 || response.code == 429
            val rangeKey = "${original.url.encodedPath}|$rangeHdr"
            val isNewSeekRange = rangeHdr.isNotEmpty() && lastLoggedRangeRef.getAndSet(rangeKey) != rangeKey

            val shouldPeekBody = isAuthOrQuotaCode || !response.isSuccessful || isTextOrJson || cl in 1L..4096L
            val preview = if (shouldPeekBody) {
                runCatching {
                    response.peekBody(256).string()
                        .replace('\n', ' ')
                        .replace('\r', ' ')
                        .replace(WHITESPACE_REGEX, " ")
                        .trim()
                }.getOrNull().orEmpty()
            } else {
                ""
            }

            val errorSummary = if (!response.isSuccessful || isAuthOrQuotaCode) {
                extractDriveErrorSummary(response.code, preview)
            } else {
                ""
            }
            diagnostics?.recordResponse(response.code, ct, errorSummary)

            if (!response.isSuccessful || isAuthOrQuotaCode || isTextOrJson || isRangeStartZero || rangeHdr.isEmpty() || isNewSeekRange) {
                val safeUrl = sanitizeUrlString(response.request.url.toString())
                Log.i(
                    MEDIA3_STREAM_TAG,
                    "HTTP ${response.code} url=$safeUrl finalHost=${response.request.url.host} reqRange=$rangeHdr contentType=$ct contentLength=$cl contentRange=$cr contentEncoding=$ce"
                )
            }
            if (shouldPeekBody && preview.isNotEmpty()) {
                Log.w(MEDIA3_STREAM_TAG, "HTTP ${response.code} bodyPreview=$preview")
            }
            response
        }

        val tokenAuthenticator = Authenticator { _, response ->
            if (response.code != 401) return@Authenticator null
            if (!isDriveHost(response.request.url.host)) return@Authenticator null
            val attempt = responseCount(response)
            if (attempt >= 2) {
                Log.w(MEDIA3_STREAM_TAG, "Authenticator stopping retry after $attempt attempts for HTTP 401")
                return@Authenticator null
            }

            val refreshedToken = onTokenExpired()?.trim()
            if (refreshedToken.isNullOrEmpty()) {
                Log.w(MEDIA3_STREAM_TAG, "Authenticator refresh returned empty token; giving up on HTTP 401")
                return@Authenticator null
            }

            val previousToken = response.request.header("Authorization")
                ?.removePrefix("Bearer ")
                ?.trim()
            if (refreshedToken == previousToken) {
                Log.w(MEDIA3_STREAM_TAG, "Authenticator refresh returned identical token; stopping retry loop")
                return@Authenticator null
            }

            Log.i(MEDIA3_STREAM_TAG, "Authenticator retrying HTTP 401 with refreshed token (attempt=$attempt)")
            response.request.newBuilder()
                .header("Authorization", "Bearer $refreshedToken")
                .build()
        }

        return OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addInterceptor(authAndUserAgentInterceptor)
            .authenticator(tokenAuthenticator)
            .build()
    }

    /**
     * Evicts idle/stale pooled sockets strictly on Dispatchers.IO.
     */
    suspend fun evictStaleConnections(client: OkHttpClient, reason: String = "unspecified") = withContext(Dispatchers.IO) {
        runCatching {
            client.connectionPool.evictAll()
            Log.i(MEDIA3_STREAM_TAG, "Evicted stale OkHttp connections reason=$reason")
        }.onFailure { err ->
            Log.w(MEDIA3_STREAM_TAG, "Failed to evict stale OkHttp connections reason=$reason: ${err.message}")
        }
    }

    /**
     * Cancels all queued and running OkHttp calls tagged with [tag].
     */
    fun cancelTaggedCalls(client: OkHttpClient, tag: Any) {
        runCatching {
            for (call in client.dispatcher.queuedCalls()) {
                if (call.request().tag() == tag) call.cancel()
            }
            for (call in client.dispatcher.runningCalls()) {
                if (call.request().tag() == tag) call.cancel()
            }
        }
    }

    /**
     * Cancels all queued and running OkHttp calls for a player-scoped [client].
     */
    fun cancelAllCalls(client: OkHttpClient) {
        runCatching {
            client.dispatcher.cancelAll()
        }
    }

    fun buildDriveDataSourceFactory(
        context: Context,
        okHttpClient: OkHttpClient,
        fileSizeLookup: (fileId: String) -> Long?,
        simpleCache: SimpleCache? = null,
        bypassCache: Boolean = false,
        overrideFileSizeLength: () -> Boolean = { true },
        blockCache: DriveBlockCache? = null,
        bypassBlockCache: Boolean = false,
        diagnostics: StreamHttpDiagnostics? = null
    ): DataSource.Factory {
        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent(USER_AGENT)

        val upstreamHttpFactory: DataSource.Factory = if (blockCache != null && !bypassBlockCache) {
            DriveBlockCacheDataSource.Factory(
                okHttpClient = okHttpClient,
                blockCache = blockCache,
                fallbackFactory = httpFactory,
                fileSizeLookup = fileSizeLookup,
                diagnostics = diagnostics
            )
        } else {
            httpFactory
        }

        val defaultFactory = DefaultDataSource.Factory(context.applicationContext, upstreamHttpFactory)

        val baseFactory: DataSource.Factory = if (simpleCache != null && !bypassCache) {
            val cacheKeyFactory = CacheKeyFactory { dataSpec ->
                extractDriveFileId(dataSpec.uri)?.let { "drive:$it" } ?: dataSpec.uri.toString()
            }
            CacheDataSource.Factory()
                .setCache(simpleCache)
                .setUpstreamDataSourceFactory(defaultFactory)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .setCacheKeyFactory(cacheKeyFactory)
        } else {
            defaultFactory
        }

        return ResolvingDataSource.Factory(baseFactory) { dataSpec ->
            val fileId = extractDriveFileId(dataSpec.uri) ?: return@Factory dataSpec
            val totalBytes = fileSizeLookup(fileId)
                ?: DriveBlockCache.getGlobalLearnedTotalSize("drive:$fileId").takeIf { it > 0L }
            val allowLengthOverride = overrideFileSizeLength()
            if (dataSpec.position == 0L && totalBytes != null) {
                Log.i(
                    MEDIA3_STREAM_TAG,
                    "ResolvingDataSource fileId=$fileId fileSize=$totalBytes dataSpecLen=${dataSpec.length} overrideLen=$allowLengthOverride bypassCache=$bypassCache"
                )
            }
            if (!allowLengthOverride || dataSpec.length != Media3C.LENGTH_UNSET.toLong() || totalBytes == null) {
                return@Factory dataSpec
            }
            if (totalBytes >= 65_536L && totalBytes > dataSpec.position) {
                dataSpec.buildUpon()
                    .setLength(totalBytes - dataSpec.position)
                    .build()
            } else {
                dataSpec
            }
        }
    }

    fun buildLoadControl(): DefaultLoadControl {
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 60_000,
                /* bufferForPlaybackMs = */ 2_000,
                /* bufferForPlaybackAfterRebufferMs = */ 4_000
            )
            .setTargetBufferBytes(64 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
    }

    fun buildPlayer(
        context: Context,
        renderersFactory: NextRenderersFactory = NextRenderersFactory(context).apply {
            setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        }
    ): ExoPlayer {
        return ExoPlayer.Builder(context.applicationContext, renderersFactory)
            .setLoadControl(buildLoadControl())
            .setSeekParameters(SeekParameters.CLOSEST_SYNC)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    fun createProgressiveMediaSource(
        item: MediaItem,
        dataSourceFactory: DataSource.Factory,
        useFfmpegExtractor: Boolean = true,
        fileSizeLookup: ((String) -> Long?)? = null
    ): MediaSource {
        return if (useFfmpegExtractor) {
            FfmpegMediaSourceFactory(dataSourceFactory).createMediaSource(item)
        } else {
            val extractorsFactory = SeekableMatroskaExtractorsFactory(
                dataSourceFactory = dataSourceFactory,
                streamUri = item.localConfiguration?.uri,
                fileSizeLookup = fileSizeLookup
            )
            DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory).createMediaSource(item)
        }
    }

    private fun extractDriveErrorSummary(code: Int, preview: String): String {
        return when {
            preview.contains("downloadQuotaExceeded", ignoreCase = true) -> "HTTP $code downloadQuotaExceeded"
            preview.contains("rateLimitExceeded", ignoreCase = true) -> "HTTP $code rateLimitExceeded"
            preview.contains("userRateLimitExceeded", ignoreCase = true) -> "HTTP $code userRateLimitExceeded"
            preview.contains("invalidCredentials", ignoreCase = true) -> "HTTP $code invalidCredentials"
            preview.contains("authError", ignoreCase = true) -> "HTTP $code authError"
            preview.contains("quotaExceeded", ignoreCase = true) -> "HTTP $code quotaExceeded"
            preview.contains("insufficientFilePermissions", ignoreCase = true) -> "HTTP $code insufficientPermissions"
            code == 401 -> "HTTP 401 auth failed"
            code == 403 -> "HTTP 403 quota / auth failed"
            code == 429 -> "HTTP 429 rate limit exceeded"
            else -> "HTTP $code"
        }
    }

    private fun isDriveHost(host: String): Boolean {
        return DRIVE_HOST_SUFFIXES.any { suffix ->
            host.equals(suffix, ignoreCase = true) || host.endsWith(".$suffix", ignoreCase = true)
        }
    }

    private fun responseCount(response: Response): Int {
        var result = 1
        var prior = response.priorResponse
        while (prior != null) {
            result++
            prior = prior.priorResponse
        }
        return result
    }

    private fun sanitizeUrlString(rawUrl: String): String {
        val uri = runCatching { Uri.parse(rawUrl) }.getOrNull() ?: return rawUrl
        val names = uri.queryParameterNames
        if (names.isEmpty()) return rawUrl
        val sensitive = setOf("access_token", "key", "signature", "token")
        val builder = uri.buildUpon().clearQuery()
        for (name in names) {
            val value = if (name.lowercase() in sensitive) "REDACTED" else uri.getQueryParameter(name)
            builder.appendQueryParameter(name, value)
        }
        return builder.build().toString()
    }

    private fun extractDriveFileId(uri: Uri): String? {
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
}
