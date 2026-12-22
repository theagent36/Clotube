package com.clotube.app.data

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.atomic.AtomicBoolean

private val Context.tmdbKeyDataStore by preferencesDataStore(name = "clotube_tmdb_prefs")

/**
 * Result returned by [TmdbKeyPreferences.testCredential].
 */
data class TmdbTestResult(
    val isSuccess: Boolean,
    val authMode: String,
    val message: String,
    val statusCode: Int? = null
)

/**
 * Local-only BYOK TMDB credential store backed by Jetpack DataStore Preferences.
 *
 * Security & privacy contract:
 * - Never synced to Google Drive (`clotube_watchlist.json`, `clotube_active_sync.json`, etc.).
 * - No hardcoded personal/default API key is bundled.
 * - Exposes non-blocking volatile/StateFlow caches so networking helpers can check auth state
 *   without touching disk I/O on the request path.
 */
object TmdbKeyPreferences {

    private const val TAG = "TmdbKeyPreferences"
    private const val PRIMARY_HOST = "https://api.tmdb.org"
    private const val FALLBACK_HOST = "https://api.themoviedb.org"
    private const val TEST_PATH = "/3/configuration"
    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 6_000

    private val KEY_TMDB_CREDENTIAL = stringPreferencesKey("tmdb_credential")
    private val KEY_DONT_ASK_POPUP = booleanPreferencesKey("tmdb_popup_dont_ask")

    private val API_KEY_PARAM_REGEX = Regex("""([?&])api_key=[^&]*&?""")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initialized = AtomicBoolean(false)

    @Volatile
    var activeCredential: String = ""
        private set

    @Volatile
    var lastAuthErrorCode: Int? = null
        private set

    private val _credentialState = MutableStateFlow("")
    val credentialState: StateFlow<String> = _credentialState.asStateFlow()

    private val _dontAskState = MutableStateFlow(false)
    val dontAskState: StateFlow<Boolean> = _dontAskState.asStateFlow()

    private val _authErrorState = MutableStateFlow<String?>(null)
    val authErrorState: StateFlow<String?> = _authErrorState.asStateFlow()

    fun hasValidConfiguredKey(): Boolean =
        activeCredential.isNotBlank() && lastAuthErrorCode == null

    fun hasAnyKey(): Boolean = activeCredential.isNotBlank()

    fun isBearerToken(credential: String = activeCredential): Boolean {
        val clean = sanitizeCredential(credential)
        return clean.contains('.') || clean.length > 40
    }

    fun sanitizeCredential(raw: String): String =
        raw.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()

    /**
     * Loads the persisted credential and popup preference into memory and keeps observing
     * DataStore updates asynchronously on [Dispatchers.IO]. Safe to call multiple times.
     */
    fun init(context: Context) {
        if (!initialized.compareAndSet(false, true)) return
        val appContext = context.applicationContext
        scope.launch {
            appContext.tmdbKeyDataStore.data
                .catch { e ->
                    if (e is IOException) {
                        Log.w(TAG, "DataStore read error; emitting empty prefs: ${e.message}")
                        emit(emptyPreferences())
                    } else {
                        throw e
                    }
                }
                .collect { prefs ->
                    val savedCred = sanitizeCredential(prefs[KEY_TMDB_CREDENTIAL].orEmpty())
                    val dontAsk = prefs[KEY_DONT_ASK_POPUP] ?: false
                    activeCredential = savedCred
                    _credentialState.value = savedCred
                    _dontAskState.value = dontAsk
                    if (savedCred.isBlank()) {
                        clearAuthError()
                    }
                }
        }
    }

    /**
     * Forces a one-shot suspension hydration if a caller needs persisted state immediately.
     */
    suspend fun ensureLoaded(context: Context) {
        init(context)
        withContext(Dispatchers.IO) {
            val prefs = context.applicationContext.tmdbKeyDataStore.data
                .catch { e ->
                    if (e is IOException) emit(emptyPreferences()) else throw e
                }
                .first()
            val savedCred = sanitizeCredential(prefs[KEY_TMDB_CREDENTIAL].orEmpty())
            val dontAsk = prefs[KEY_DONT_ASK_POPUP] ?: false
            activeCredential = savedCred
            _credentialState.value = savedCred
            _dontAskState.value = dontAsk
        }
    }

    suspend fun saveCredential(context: Context, raw: String) {
        val cleaned = sanitizeCredential(raw)
        val appContext = context.applicationContext
        withContext(Dispatchers.IO) {
            appContext.tmdbKeyDataStore.edit { prefs ->
                if (cleaned.isBlank()) {
                    prefs.remove(KEY_TMDB_CREDENTIAL)
                } else {
                    prefs[KEY_TMDB_CREDENTIAL] = cleaned
                    prefs[KEY_DONT_ASK_POPUP] = false
                }
            }
        }
        activeCredential = cleaned
        _credentialState.value = cleaned
        if (cleaned.isNotBlank()) {
            _dontAskState.value = false
        }
        clearAuthError()
    }

    suspend fun clearCredential(context: Context) {
        val appContext = context.applicationContext
        withContext(Dispatchers.IO) {
            appContext.tmdbKeyDataStore.edit { prefs ->
                prefs.remove(KEY_TMDB_CREDENTIAL)
            }
        }
        activeCredential = ""
        _credentialState.value = ""
        clearAuthError()
    }

    suspend fun setDontAskAgain(context: Context, dontAsk: Boolean) {
        val appContext = context.applicationContext
        withContext(Dispatchers.IO) {
            appContext.tmdbKeyDataStore.edit { prefs ->
                prefs[KEY_DONT_ASK_POPUP] = dontAsk
            }
        }
        _dontAskState.value = dontAsk
    }

    fun reportAuthError(code: Int?, message: String?) {
        val effectiveCode = code ?: 401
        lastAuthErrorCode = effectiveCode
        _authErrorState.value = message?.trim()?.ifBlank { "HTTP 401 Unauthorized" }
            ?: "HTTP 401 Unauthorized"
    }

    fun clearAuthError() {
        lastAuthErrorCode = null
        _authErrorState.value = null
    }

    /**
     * Builds the authenticated URL and headers for a TMDB HTTP request.
     *
     * Strips any existing `api_key=...` query parameter defensively before applying the
     * active (or overridden) credential using v4 Bearer headers or v3 query param auth.
     * Returns `null` immediately when no credential is configured.
     */
    fun buildTmdbRequest(
        baseHost: String,
        pathAndQuery: String,
        overrideCredential: String? = null
    ): Pair<String, Map<String, String>>? {
        val cred = sanitizeCredential(overrideCredential ?: activeCredential)
        if (cred.isBlank()) return null

        val trimmedHost = baseHost.trimEnd('/')
        val normalizedPath = if (pathAndQuery.startsWith("/")) pathAndQuery else "/$pathAndQuery"

        val cleanedPathAndQuery = stripApiKeyParam(normalizedPath)

        return if (isBearerToken(cred)) {
            val headers = mapOf(
                "Authorization" to "Bearer $cred",
                "Accept" to "application/json"
            )
            "$trimmedHost$cleanedPathAndQuery" to headers
        } else {
            val encodedKey = URLEncoder.encode(cred, "UTF-8")
            val sep = if (cleanedPathAndQuery.contains('?')) "&" else "?"
            val headers = mapOf("Accept" to "application/json")
            "$trimmedHost$cleanedPathAndQuery${sep}api_key=$encodedKey" to headers
        }
    }

    private fun stripApiKeyParam(pathAndQuery: String): String {
        val stripped = pathAndQuery.replace(API_KEY_PARAM_REGEX) { match ->
            if (match.groupValues[1] == "?" && match.value.endsWith("&")) "?" else ""
        }
        return stripped
            .replace("?&", "?")
            .removeSuffix("?")
            .removeSuffix("&")
    }

    /**
     * Parses TMDB JSON error payload (`status_code`, `status_message`).
     */
    fun parseTmdbError(errorBody: String?): Pair<Int?, String?> {
        if (errorBody.isNullOrBlank()) return null to null
        return try {
            val json = JSONObject(errorBody)
            val code = if (json.has("status_code")) json.optInt("status_code", -1).takeIf { it >= 0 } else null
            val msg = json.optString("status_message", "").trim().ifBlank { null }
            code to msg
        } catch (_: Exception) {
            null to null
        }
    }

    /**
     * Tests a candidate TMDB v3 API Key or v4 Read Access Token live against `/3/configuration`.
     * Tries `https://api.tmdb.org` first and falls back to `https://api.themoviedb.org` ONLY on
     * `IOException`/timeout, HTTP `5xx`, or HTTP `429`. Never retries `400`/`401`/`403`/`404`.
     */
    suspend fun testCredential(raw: String): TmdbTestResult = withContext(Dispatchers.IO) {
        val cred = sanitizeCredential(raw)
        if (cred.isBlank()) {
            return@withContext TmdbTestResult(
                isSuccess = false,
                authMode = "none",
                message = "Enter a TMDB v3 API Key or v4 Read Access Token first."
            )
        }

        val bearer = isBearerToken(cred)
        val authMode = if (bearer) "v4" else "v3"
        val hosts = listOf(PRIMARY_HOST, FALLBACK_HOST)
        var lastNetworkError: String? = null

        for (host in hosts) {
            val built = buildTmdbRequest(host, TEST_PATH, overrideCredential = cred)
                ?: return@withContext TmdbTestResult(
                    isSuccess = false,
                    authMode = authMode,
                    message = "Enter a valid TMDB credential."
                )
            val (urlStr, headers) = built
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = READ_TIMEOUT_MS
                    instanceFollowRedirects = true
                    headers.forEach { (k, v) -> setRequestProperty(k, v) }
                }
                val httpCode = conn.responseCode
                when {
                    httpCode == HttpURLConnection.HTTP_OK -> {
                        val successMsg = if (bearer) {
                            "Connected via TMDB v4 Bearer Token"
                        } else {
                            "Connected via TMDB v3 API Key"
                        }
                        return@withContext TmdbTestResult(
                            isSuccess = true,
                            authMode = authMode,
                            message = successMsg,
                            statusCode = httpCode
                        )
                    }
                    httpCode == HttpURLConnection.HTTP_UNAUTHORIZED -> {
                        val errText = conn.errorStream?.bufferedReader()?.use { it.readText() }
                        val (tmdbCode, tmdbMsg) = parseTmdbError(errText)
                        val friendlyMsg = when (tmdbCode) {
                            7 -> "Invalid API key — check for typos or extra spaces."
                            32 -> "TMDB email not verified yet. Confirm your TMDB email first."
                            else -> tmdbMsg ?: "Unauthorized (HTTP 401). Verify your TMDB key."
                        }
                        return@withContext TmdbTestResult(
                            isSuccess = false,
                            authMode = authMode,
                            message = friendlyMsg,
                            statusCode = tmdbCode ?: httpCode
                        )
                    }
                    httpCode in setOf(400, 403, 404) -> {
                        val errText = conn.errorStream?.bufferedReader()?.use { it.readText() }
                        val (tmdbCode, tmdbMsg) = parseTmdbError(errText)
                        return@withContext TmdbTestResult(
                            isSuccess = false,
                            authMode = authMode,
                            message = tmdbMsg ?: "TMDB returned HTTP $httpCode.",
                            statusCode = tmdbCode ?: httpCode
                        )
                    }
                    httpCode == 429 || httpCode in 500..599 -> {
                        lastNetworkError = "TMDB temporarily unavailable (HTTP $httpCode)"
                        Log.w(TAG, "TMDB test got HTTP $httpCode on $host; trying fallback if available")
                        continue
                    }
                    else -> {
                        return@withContext TmdbTestResult(
                            isSuccess = false,
                            authMode = authMode,
                            message = "Unexpected response from TMDB (HTTP $httpCode).",
                            statusCode = httpCode
                        )
                    }
                }
            } catch (e: IOException) {
                lastNetworkError = "Could not reach TMDB (check internet/ISP)"
                Log.w(TAG, "TMDB test IO error on $host: ${e.message}")
            } catch (e: Exception) {
                lastNetworkError = "TMDB check failed: ${e.message ?: "unknown error"}"
                Log.w(TAG, "TMDB test error on $host: ${e.message}")
            } finally {
                conn?.disconnect()
            }
        }

        TmdbTestResult(
            isSuccess = false,
            authMode = authMode,
            message = lastNetworkError ?: "Could not reach TMDB (check internet/ISP)"
        )
    }
}
