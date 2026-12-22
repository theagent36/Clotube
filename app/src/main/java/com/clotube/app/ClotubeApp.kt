package com.clotube.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import coil.request.CachePolicy
import com.clotube.app.data.DriveWatchHistorySync
import com.clotube.app.data.MetadataDiskCache
import com.clotube.app.data.TmdbKeyPreferences
import com.clotube.app.data.TokenRepository
import com.clotube.app.diagnostics.ClotubeDiagnosticsLogger
import com.clotube.app.network.ClotubeNetworkMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class ClotubeApp : Application(), ImageLoaderFactory {

    companion object {
        lateinit var instance: ClotubeApp
            private set

        @Volatile
        var cachedBearerToken: String? = null

        @Volatile
        var cachedBearerTokenTimestampMs: Long = 0L

        @Volatile
        var cachedBearerTokenSource: String = "NONE"

        private val tokenEpochCounter = AtomicLong(0L)

        fun currentTokenEpoch(): Long = tokenEpochCounter.get()

        fun updateCachedBearerToken(
            token: String?,
            source: String = "UNKNOWN",
            timestampMs: Long = System.currentTimeMillis()
        ) {
            val trimmed = token?.trim().orEmpty()
            if (trimmed.isEmpty()) return
            cachedBearerToken = trimmed
            cachedBearerTokenTimestampMs = timestampMs
            cachedBearerTokenSource = source
            tokenEpochCounter.incrementAndGet()
        }

        fun updateCachedBearerTokenIfEpochMatches(
            expectedEpoch: Long,
            token: String?,
            source: String = "UNKNOWN",
            timestampMs: Long = System.currentTimeMillis()
        ): Boolean {
            val trimmed = token?.trim().orEmpty()
            if (trimmed.isEmpty()) return false
            if (tokenEpochCounter.get() != expectedEpoch) return false
            cachedBearerToken = trimmed
            cachedBearerTokenTimestampMs = timestampMs
            cachedBearerTokenSource = source
            tokenEpochCounter.incrementAndGet()
            return true
        }

        fun clearCachedBearerToken() {
            cachedBearerToken = null
            cachedBearerTokenTimestampMs = 0L
            cachedBearerTokenSource = "NONE"
            tokenEpochCounter.incrementAndGet()
        }

        fun getCachedBearerTokenAgeSec(nowMs: Long = System.currentTimeMillis()): Long {
            val ts = cachedBearerTokenTimestampMs
            if (cachedBearerToken.isNullOrBlank() || ts <= 0L) return -1L
            return ((nowMs - ts).coerceAtLeast(0L)) / 1000L
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        ClotubeDiagnosticsLogger.installCrashHandler(this)
        ClotubeDiagnosticsLogger.i(
            "ClotubeApp",
            "App boot: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
        )
        DriveWatchHistorySync.init(this)
        TmdbKeyPreferences.init(this)
        ClotubeNetworkMonitor.startMonitoring(this)
    }

    override fun newImageLoader(): ImageLoader {
        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor { chain ->
                val request = chain.request()
                val url = request.url.toString()
                val isDriveUrl = url.contains("lh3.googleusercontent.com") ||
                        url.contains("googleapis.com/drive/v3/files") ||
                        url.contains("drive.google.com")

                if (isDriveUrl && request.header("Authorization") == null) {
                    val fastToken = cachedBearerToken
                    val fastAgeMs = if (cachedBearerTokenTimestampMs > 0L) {
                        System.currentTimeMillis() - cachedBearerTokenTimestampMs
                    } else {
                        Long.MAX_VALUE
                    }
                    val token = if (!fastToken.isNullOrBlank() && fastAgeMs < 45 * 60_000L) {
                        fastToken
                    } else {
                        val forceRefresh = !fastToken.isNullOrBlank() && fastAgeMs >= 45 * 60_000L
                        runCatching {
                            runBlocking(Dispatchers.IO) {
                                TokenRepository(this@ClotubeApp).getValidAccessToken(forceRefresh = forceRefresh)
                            }
                        }.getOrNull()?.takeIf { it.isNotBlank() }?.also {
                            val ts = if (cachedBearerToken == it && cachedBearerTokenTimestampMs > 0L) {
                                cachedBearerTokenTimestampMs
                            } else {
                                System.currentTimeMillis()
                            }
                            updateCachedBearerToken(it, cachedBearerTokenSource.takeIf { s -> s != "NONE" } ?: "GMS", ts)
                        }
                    }

                    if (!token.isNullOrBlank()) {
                        val authRequest = request.newBuilder()
                            .header("Authorization", "Bearer $token")
                            .build()
                        chain.proceed(authRequest)
                    } else {
                        chain.proceed(request)
                    }
                } else {
                    chain.proceed(request)
                }
            }
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(okHttpClient)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCachePolicy(CachePolicy.ENABLED)
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("clotube_image_cache"))
                    .maxSizeBytes(150L * 1024 * 1024) // 150 MB persistent poster cache
                    .build()
            }
            .allowHardware(true)
            .crossfade(false)
            .respectCacheHeaders(false)
            .build()
    }
}
