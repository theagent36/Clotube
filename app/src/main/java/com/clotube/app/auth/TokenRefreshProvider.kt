package com.clotube.app.auth

import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import com.clotube.app.ClotubeApp
import com.clotube.app.data.ByocConfigManager
import com.clotube.app.data.LocalStreamProxy
import com.clotube.app.data.TokenRepository
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.signin.GoogleSignIn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coroutine-safe Google Drive OAuth 2.0 access token refresh provider.
 * Supports proactive 45-minute background rotation and reactive recovery for Media3 video playback,
 * with non-reentrant locking, strict 12s refresh timeouts, and unified cache synchronization across
 * TokenRefreshProvider, TokenRepository, and ClotubeApp.
 */
@Keep
class TokenRefreshProvider(
    private val context: Context,
    private val tokenRepository: TokenRepository? = null,
    private val authRepository: GoogleAuthRepository? = null
) {
    companion object {
        private const val TAG = "TokenRefreshProvider"
        private const val REFRESH_TIMEOUT_MS = 12_000L
        private const val TOKEN_MAX_CACHE_AGE_MS = 45 * 60_000L
        const val DRIVE_BASE_STREAM_URL = "https://www.googleapis.com/drive/v3/files/"
        const val DRIVE_STREAM_PARAMS = "?alt=media&supportsAllDrives=true&acknowledgeAbuse=true"

        // Single daemon executor prevents hanging GMS binder IPC calls from piling up or blocking Dispatchers.IO.
        private val gmsAuthExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "ClotubeGmsAuth").apply { isDaemon = true }
        }
        private val gmsRefreshInFlight = AtomicBoolean(false)
    }

    private val refreshMutex = Mutex()

    @Volatile
    private var lastKnownToken: String? = null

    @Volatile
    private var lastKnownTokenTimestampMs: Long = 0L

    private fun currentSource(): String =
        if (ByocConfigManager.isByocConfigured(context.applicationContext)) "BYOC" else "GMS"

    fun getTokenAgeSec(nowMs: Long = System.currentTimeMillis()): Long {
        val ts = when {
            lastKnownTokenTimestampMs > 0L && !lastKnownToken.isNullOrBlank() -> lastKnownTokenTimestampMs
            ClotubeApp.cachedBearerTokenTimestampMs > 0L && !ClotubeApp.cachedBearerToken.isNullOrBlank() -> ClotubeApp.cachedBearerTokenTimestampMs
            else -> 0L
        }
        return if (ts > 0L) ((nowMs - ts).coerceAtLeast(0L)) / 1000L else -1L
    }

    private fun syncAllCaches(
        token: String,
        source: String,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return
        lastKnownToken = trimmed
        lastKnownTokenTimestampMs = timestampMs
        tokenRepository?.syncCachedToken(trimmed, source, timestampMs)
        ClotubeApp.updateCachedBearerToken(trimmed, source, timestampMs)
    }

    fun clearToken() {
        lastKnownToken = null
        lastKnownTokenTimestampMs = 0L
        tokenRepository?.clearLocalCache()
        ClotubeApp.clearCachedBearerToken()
    }

    private suspend fun runGmsWorkBounded(
        work: () -> String?
    ): String? {
        if (!gmsRefreshInFlight.compareAndSet(false, true)) {
            Log.w(TAG, "GMS auth IPC already in flight; skipping overlapping request (source=GMS)")
            return null
        }
        val deferred = CompletableDeferred<String?>()
        try {
            gmsAuthExecutor.execute {
                val result = try {
                    work()
                } catch (e: Exception) {
                    Log.e(TAG, "GMS auth worker error: source=GMS type=${e.javaClass.simpleName} msg=${e.message}")
                    null
                } finally {
                    gmsRefreshInFlight.set(false)
                }
                deferred.complete(result)
            }
        } catch (e: Exception) {
            gmsRefreshInFlight.set(false)
            Log.e(TAG, "Failed to dispatch GMS auth worker: source=GMS msg=${e.message}")
            return null
        }
        return withTimeoutOrNull(REFRESH_TIMEOUT_MS) {
            deferred.await()
        }
    }

    /**
     * Clears cached/expired tokens from local caches and Google Play Services on Dispatchers.IO,
     * then requests a fresh OAuth token under a strict 12s timeout guard.
     * Never calls getValidAccessToken() while holding refreshMutex.
     */
    suspend fun refreshAccessToken(): String? = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            val appContext = context.applicationContext
            val isByoc = ByocConfigManager.isByocConfigured(appContext)
            val source = if (isByoc) "BYOC" else "GMS"
            val prevAgeSec = getTokenAgeSec()
            val tokenToEvict = lastKnownToken ?: ClotubeApp.cachedBearerToken

            // Clear stale cached tokens before attempting refresh so failures never leave expired strings behind.
            LocalStreamProxy.invalidateTokenCache()
            clearToken()
            val refreshEpoch = ClotubeApp.currentTokenEpoch()

            val refreshedToken = withTimeoutOrNull(REFRESH_TIMEOUT_MS) {
                if (isByoc) {
                    val byocToken = ByocOAuthManager.getValidByocAccessToken(appContext, forceRefresh = true)
                    byocToken.takeIf { it.isNotBlank() }
                } else {
                    val tokenRepo = tokenRepository ?: TokenRepository(appContext)
                    val authRepo = authRepository ?: GoogleAuthRepository(appContext)
                    runGmsWorkBounded {
                        // 1. Clear stale token in Google Play Services on-device cache if present
                        if (!tokenToEvict.isNullOrBlank()) {
                            try {
                                GoogleAuthUtil.clearToken(appContext, tokenToEvict)
                            } catch (e: Exception) {
                                Log.w(TAG, "GoogleAuthUtil.clearToken error (non-fatal): source=GMS msg=${e.message}")
                            }
                        }

                        // 2. Request fresh token via TokenRepository (forceRefresh = true)
                        val freshRepoToken = runCatching {
                            runBlocking(Dispatchers.IO) {
                                tokenRepo.getValidAccessToken(forceRefresh = true)
                            }
                        }.getOrNull()?.takeIf { it.isNotBlank() }
                        if (freshRepoToken != null) return@runGmsWorkBounded freshRepoToken

                        // 3. Request fresh token via GoogleAuthRepository
                        val freshAuthToken = runCatching {
                            runBlocking(Dispatchers.IO) {
                                authRepo.refreshAccessToken().getOrNull()
                            }
                        }.getOrNull()?.takeIf { it.isNotBlank() }
                        if (freshAuthToken != null) return@runGmsWorkBounded freshAuthToken

                        // 4. Fallback: Direct GoogleAuthUtil token fetch
                        val account = GoogleSignIn.getLastSignedInAccount(appContext)?.account
                        if (account != null) {
                            val directToken = GoogleAuthUtil.getToken(
                                appContext,
                                account,
                                TokenRepository.FULL_DRIVE_SCOPE
                            )
                            if (directToken.isNotBlank()) return@runGmsWorkBounded directToken
                        }
                        null
                    }
                }
            }

            if (!refreshedToken.isNullOrBlank()) {
                val now = System.currentTimeMillis()
                if (ClotubeApp.updateCachedBearerTokenIfEpochMatches(refreshEpoch, refreshedToken, source, now)) {
                    lastKnownToken = refreshedToken
                    lastKnownTokenTimestampMs = now
                    tokenRepository?.syncCachedToken(refreshedToken, source, now)
                    Log.i(TAG, "refreshAccessToken succeeded: source=$source prevAgeSec=$prevAgeSec ageSec=0")
                    return@withLock refreshedToken
                }
                Log.w(TAG, "refreshAccessToken discarded stale result after epoch change: source=$source")
                return@withLock ClotubeApp.cachedBearerToken?.takeIf { it.isNotBlank() }
            }

            clearToken()
            Log.w(TAG, "refreshAccessToken failed/timed_out: source=$source prevAgeSec=$prevAgeSec timeoutMs=$REFRESH_TIMEOUT_MS")
            null
        }
    }

    /**
     * Retrieves a valid access token. Reuses an unexpired in-memory cached token (< 45 min old)
     * without clearing or making a network call unless forceRefresh is true or token is missing/stale.
     * Does NOT acquire refreshMutex before calling refreshAccessToken(), preventing re-entrant deadlocks.
     */
    suspend fun getValidAccessToken(forceRefresh: Boolean = false): String? = withContext(Dispatchers.IO) {
        if (forceRefresh) {
            return@withContext refreshAccessToken()
        }

        val appContext = context.applicationContext
        val now = System.currentTimeMillis()
        val isByoc = ByocConfigManager.isByocConfigured(appContext)
        val source = if (isByoc) "BYOC" else "GMS"

        if (isByoc) {
            val byocToken = withTimeoutOrNull(REFRESH_TIMEOUT_MS) {
                ByocOAuthManager.getValidByocAccessToken(appContext, forceRefresh = false)
            }?.takeIf { it.isNotBlank() }
            if (byocToken != null) {
                val ts = if (ClotubeApp.cachedBearerToken == byocToken && ClotubeApp.cachedBearerTokenTimestampMs > 0L) {
                    ClotubeApp.cachedBearerTokenTimestampMs
                } else {
                    System.currentTimeMillis()
                }
                syncAllCaches(byocToken, "BYOC", ts)
                val ageSec = ((System.currentTimeMillis() - ts).coerceAtLeast(0L)) / 1000L
                Log.d(TAG, "getValidAccessToken: source=BYOC result=success ageSec=$ageSec")
                return@withContext byocToken
            }
            clearToken()
            Log.w(TAG, "getValidAccessToken: source=BYOC result=failed")
            return@withContext null
        }

        // Reuse fresh in-memory cache (strictly checking 45-minute age cap)
        val localCached = lastKnownToken
        if (!localCached.isNullOrBlank() && lastKnownTokenTimestampMs > 0L && (now - lastKnownTokenTimestampMs < TOKEN_MAX_CACHE_AGE_MS)) {
            ClotubeApp.updateCachedBearerToken(localCached, "GMS", lastKnownTokenTimestampMs)
            return@withContext localCached
        }

        val globalCached = ClotubeApp.cachedBearerToken
        val globalTs = ClotubeApp.cachedBearerTokenTimestampMs
        if (!globalCached.isNullOrBlank() && globalTs > 0L && (now - globalTs < TOKEN_MAX_CACHE_AGE_MS)) {
            syncAllCaches(globalCached, ClotubeApp.cachedBearerTokenSource.takeIf { it != "NONE" } ?: "GMS", globalTs)
            return@withContext globalCached
        }

        val tokenRepo = tokenRepository ?: TokenRepository(appContext)
        val repoToken = withTimeoutOrNull(REFRESH_TIMEOUT_MS) {
            runGmsWorkBounded {
                runCatching {
                    runBlocking(Dispatchers.IO) {
                        tokenRepo.getValidAccessToken(forceRefresh = false)
                    }
                }.getOrNull()?.takeIf { it.isNotBlank() }
            }
        }
        if (!repoToken.isNullOrBlank()) {
            val ts = if (ClotubeApp.cachedBearerToken == repoToken && ClotubeApp.cachedBearerTokenTimestampMs > 0L) {
                ClotubeApp.cachedBearerTokenTimestampMs
            } else {
                System.currentTimeMillis()
            }
            syncAllCaches(repoToken, source, ts)
            val ageSec = ((System.currentTimeMillis() - ts).coerceAtLeast(0L)) / 1000L
            Log.d(TAG, "getValidAccessToken: source=$source result=success ageSec=$ageSec")
            return@withContext repoToken
        }

        refreshAccessToken()
    }

    /**
     * Binds the fresh access token to the active file ID.
     */
    fun buildAuthenticatedStreamUrl(fileId: String, accessToken: String): String {
        if (fileId.isBlank()) return ""
        val token = accessToken.trim()
        return if (token.isNotBlank()) {
            "$DRIVE_BASE_STREAM_URL$fileId$DRIVE_STREAM_PARAMS"
        } else {
            "http://127.0.0.1:${LocalStreamProxy.PORT}/stream?fileId=$fileId"
        }
    }

    /**
     * Returns LibVLC HTTP header option for passing Bearer token directly.
     */
    fun buildBearerHeaderOption(accessToken: String): String {
        val token = accessToken.trim()
        return if (token.isNotBlank()) {
            ":http-header=Authorization: Bearer $token"
        } else ""
    }
}
