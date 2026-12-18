package com.clotube.app.media

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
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
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
object ClotubeMedia3Factory {

    const val MEDIA3_STREAM_TAG = "ClotubeMedia3"
    private const val USER_AGENT = "Clotube/1.0"

    private val DRIVE_HOST_SUFFIXES = arrayOf(
        "googleapis.com",
        "googleusercontent.com",
        "google.com"
    )

    fun buildStreamOkHttpClient(
        tokenProvider: () -> String?,
        onTokenExpired: () -> String?
    ): OkHttpClient {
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
                // Retry once on transient socket resets before errors reach libavformat
                if (request.method.equals("GET", ignoreCase = true) ||
                    request.method.equals("HEAD", ignoreCase = true)
                ) {
                    chain.proceed(request)
                } else {
                    throw ioe
                }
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

            if (!response.isSuccessful || isTextOrJson || isRangeStartZero || rangeHdr.isEmpty()) {
                val safeUrl = sanitizeUrlString(response.request.url.toString())
                Log.i(
                    MEDIA3_STREAM_TAG,
                    "HTTP ${response.code} url=$safeUrl finalHost=${response.request.url.host} reqRange=$rangeHdr contentType=$ct contentLength=$cl contentRange=$cr contentEncoding=$ce"
                )
            }
            if (!response.isSuccessful || isTextOrJson || cl in 1L..4096L) {
                val preview = runCatching {
                    response.peekBody(128).string().replace('\n', ' ').replace('\r', ' ').trim()
                }.getOrNull()
                if (!preview.isNullOrEmpty()) {
                    Log.w(MEDIA3_STREAM_TAG, "HTTP ${response.code} bodyPreview=$preview")
                }
            }
            response
        }

        val tokenAuthenticator = Authenticator { _, response ->
            if (!isDriveHost(response.request.url.host)) return@Authenticator null
            if (responseCount(response) >= 2) return@Authenticator null

            val refreshedToken = onTokenExpired()?.trim()
            if (refreshedToken.isNullOrEmpty()) return@Authenticator null

            val previousToken = response.request.header("Authorization")
                ?.removePrefix("Bearer ")
                ?.trim()
            if (refreshedToken == previousToken) return@Authenticator null

            response.request.newBuilder()
                .header("Authorization", "Bearer $refreshedToken")
                .build()
        }

        return OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addInterceptor(authAndUserAgentInterceptor)
            .authenticator(tokenAuthenticator)
            .build()
    }

    fun buildDriveDataSourceFactory(
        context: Context,
        okHttpClient: OkHttpClient,
        fileSizeLookup: (fileId: String) -> Long?,
        simpleCache: SimpleCache? = null
    ): DataSource.Factory {
        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent(USER_AGENT)

        val defaultFactory = DefaultDataSource.Factory(context.applicationContext, httpFactory)

        val baseFactory: DataSource.Factory = if (simpleCache != null) {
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
            if (dataSpec.position == 0L && totalBytes != null) {
                Log.i(MEDIA3_STREAM_TAG, "ResolvingDataSource fileId=$fileId fileSize=$totalBytes dataSpecLen=${dataSpec.length}")
            }
            // C.LENGTH_UNSET (-1L); literal avoids shadowing by local androidx.media3.common.C stub
            if (dataSpec.length != -1L || totalBytes == null) {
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
        useFfmpegExtractor: Boolean = true
    ): MediaSource {
        return if (useFfmpegExtractor) {
            FfmpegMediaSourceFactory(dataSourceFactory).createMediaSource(item)
        } else {
            DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(item)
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
