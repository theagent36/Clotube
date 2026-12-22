package com.clotube.app.data

import android.content.Context
import android.content.Intent
import android.util.Log
import com.clotube.app.ClotubeApp
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.UserRecoverableAuthException
import com.google.android.gms.auth.api.signin.GoogleSignIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TokenRepository(private val context: Context) {
    companion object {
        private const val TAG = "TokenRepo"
        const val FULL_DRIVE_SCOPE = "oauth2:https://www.googleapis.com/auth/drive"
        const val COMBINED_SCOPES = "oauth2:https://www.googleapis.com/auth/drive.readonly https://www.googleapis.com/auth/drive.file"
        const val READ_ONLY_SCOPE = "oauth2:https://www.googleapis.com/auth/drive.readonly"
    }

    @Volatile
    private var lastKnownToken: String = ""
    @Volatile
    private var lastTokenFetchTimeMs: Long = 0L

    @Volatile
    var recoveryIntentLauncher: ((Intent) -> Unit)? = null

    fun syncCachedToken(
        token: String,
        source: String = "GMS",
        timestampMs: Long = System.currentTimeMillis()
    ) {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return
        lastKnownToken = trimmed
        lastTokenFetchTimeMs = timestampMs
        ClotubeApp.updateCachedBearerToken(trimmed, source, timestampMs)
    }

    fun clearLocalCache() {
        lastKnownToken = ""
        lastTokenFetchTimeMs = 0L
        ClotubeApp.clearCachedBearerToken()
    }

    suspend fun forceRefreshToken(): String = getValidAccessToken(forceRefresh = true)

    suspend fun getValidAccessToken(forceRefresh: Boolean = false): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()

        // 0. BYOC Custom OAuth Delegation (Never invoke Google Play Services when BYOC is active)
        if (ByocConfigManager.isByocConfigured(context)) {
            val byocToken = com.clotube.app.auth.ByocOAuthManager.getValidByocAccessToken(context, forceRefresh)
            if (byocToken.isNotBlank()) {
                val ts = if (!forceRefresh && ClotubeApp.cachedBearerToken == byocToken && ClotubeApp.cachedBearerTokenTimestampMs > 0L) {
                    ClotubeApp.cachedBearerTokenTimestampMs
                } else {
                    System.currentTimeMillis()
                }
                syncCachedToken(byocToken, "BYOC", ts)
                val ageSec = ((System.currentTimeMillis() - ts).coerceAtLeast(0L)) / 1000L
                Log.d(TAG, "getValidAccessToken: source=BYOC result=success ageSec=$ageSec forced=$forceRefresh")
                return@withContext byocToken
            }
            clearLocalCache()
            Log.w(TAG, "getValidAccessToken: source=BYOC result=failed forced=$forceRefresh")
            return@withContext ""
        }

        if (!forceRefresh && lastKnownToken.isNotBlank() && lastTokenFetchTimeMs > 0L && (now - lastTokenFetchTimeMs < 45 * 60 * 1000L)) {
            val ageSec = ((now - lastTokenFetchTimeMs).coerceAtLeast(0L)) / 1000L
            ClotubeApp.updateCachedBearerToken(lastKnownToken, "GMS", lastTokenFetchTimeMs)
            Log.d(TAG, "getValidAccessToken: source=GMS result=cache_hit ageSec=$ageSec")
            return@withContext lastKnownToken
        }

        val account = GoogleSignIn.getLastSignedInAccount(context)?.account
        if (account == null) {
            clearLocalCache()
            Log.w(TAG, "getValidAccessToken: source=GMS result=failed reason=no_account")
            return@withContext ""
        }

        if (forceRefresh) {
            val tokenToEvict = lastKnownToken.ifBlank { ClotubeApp.cachedBearerToken.orEmpty() }
            if (tokenToEvict.isNotBlank()) {
                try {
                    GoogleAuthUtil.clearToken(context, tokenToEvict)
                } catch (_: Exception) {}
            }
            clearLocalCache()
        }

        // 1. Try full Drive scope
        try {
            val token = GoogleAuthUtil.getToken(context, account, FULL_DRIVE_SCOPE)
            if (token.isNotBlank()) {
                syncCachedToken(token, "GMS", System.currentTimeMillis())
                Log.i(TAG, "getValidAccessToken: source=GMS result=success scope=full ageSec=0")
                return@withContext token
            }
        } catch (e: UserRecoverableAuthException) {
            clearLocalCache()
            Log.w(TAG, "getValidAccessToken: source=GMS result=recoverable_consent scope=full")
            e.intent?.let { intent ->
                withContext(Dispatchers.Main) {
                    recoveryIntentLauncher?.invoke(intent)
                }
            }
            return@withContext ""
        } catch (e: Exception) {
            Log.d(TAG, "getValidAccessToken: source=GMS scope=full error=${e.javaClass.simpleName}: ${e.message}")
        }

        // 2. Try combined scopes
        try {
            val token = GoogleAuthUtil.getToken(context, account, COMBINED_SCOPES)
            if (token.isNotBlank()) {
                syncCachedToken(token, "GMS", System.currentTimeMillis())
                Log.i(TAG, "getValidAccessToken: source=GMS result=success scope=combined ageSec=0")
                return@withContext token
            }
            ""
        } catch (e: UserRecoverableAuthException) {
            clearLocalCache()
            Log.w(TAG, "getValidAccessToken: source=GMS result=recoverable_consent scope=combined")
            e.intent?.let { intent ->
                withContext(Dispatchers.Main) {
                    recoveryIntentLauncher?.invoke(intent)
                }
            }
            ""
        } catch (e: Exception) {
            Log.e(TAG, "getValidAccessToken: source=GMS scope=combined error=${e.javaClass.simpleName}: ${e.message}")
            try {
                val readToken = GoogleAuthUtil.getToken(context, account, READ_ONLY_SCOPE)
                if (readToken.isNotBlank()) {
                    syncCachedToken(readToken, "GMS", System.currentTimeMillis())
                    Log.i(TAG, "getValidAccessToken: source=GMS result=success scope=readonly ageSec=0")
                    readToken
                } else {
                    clearLocalCache()
                    ""
                }
            } catch (e2: Exception) {
                clearLocalCache()
                Log.e(TAG, "getValidAccessToken: source=GMS result=failed scope=readonly error=${e2.javaClass.simpleName}: ${e2.message}")
                ""
            }
        }
    }

    /**
     * Purges the dead/revoked token from Google Play Services local device cache
     * and forces an interactive consent prompt.
     */
    suspend fun invalidateAndForceConsent() = withContext(Dispatchers.IO) {
        val account = GoogleSignIn.getLastSignedInAccount(context)?.account ?: run {
            clearLocalCache()
            return@withContext
        }
        val tokenToEvict = lastKnownToken.ifBlank { ClotubeApp.cachedBearerToken.orEmpty() }
        if (tokenToEvict.isNotBlank()) {
            try {
                GoogleAuthUtil.clearToken(context, tokenToEvict)
                Log.i(TAG, "Cleared stale token from Google Play Services cache (source=GMS)")
            } catch (e: Exception) {
                Log.e(TAG, "clearToken error: ${e.message}")
            }
        }
        clearLocalCache()

        // Calling getToken right after clearToken forces Play Services to contact Google servers,
        // which throws UserRecoverableAuthException and launches the consent checkboxes.
        try {
            val freshToken = GoogleAuthUtil.getToken(context, account, FULL_DRIVE_SCOPE)
            if (freshToken.isNotBlank()) {
                syncCachedToken(freshToken, "GMS", System.currentTimeMillis())
            }
        } catch (e: UserRecoverableAuthException) {
            Log.i(TAG, "Launching consent dialog for freshly cleared token...")
            e.intent?.let { intent ->
                withContext(Dispatchers.Main) {
                    recoveryIntentLauncher?.invoke(intent)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to re-fetch token after invalidation: ${e.message}")
        }
    }

    suspend fun invalidateToken(token: String) = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext
        try {
            GoogleAuthUtil.clearToken(context, token)
            Log.i(TAG, "Cleared invalid/stale token from Google Play Services (source=GMS)")
            if (lastKnownToken == token || ClotubeApp.cachedBearerToken == token) {
                clearLocalCache()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear token: ${e.message}")
        }
    }
}
