package com.clotube.app.update

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import androidx.annotation.Keep
import androidx.core.content.FileProvider
import com.clotube.app.BuildConfig
import com.clotube.app.diagnostics.ClotubeDiagnosticsLogger
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.Serializable
import java.util.concurrent.TimeUnit

/**
 * Data structure holding parsed release details from GitHub.
 */
@Keep
data class AppUpdateInfo(
    val tagName: String,
    val releaseName: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val apkSize: Long,
    val fileName: String,
    val currentVersion: String,
    val releaseUrl: String
) : Serializable

/**
 * Observable UI state machine for update checks, downloads, and installation.
 */
sealed class AppUpdateState {
    object Idle : AppUpdateState()
    object Checking : AppUpdateState()
    data class UpdateAvailable(val info: AppUpdateInfo) : AppUpdateState()
    data class UpToDate(val currentVersion: String) : AppUpdateState()
    data class Downloading(val progress: Float, val bytesDownloaded: Long, val totalBytes: Long) : AppUpdateState()
    data class Downloaded(val info: AppUpdateInfo, val apkFile: File) : AppUpdateState()
    data class Error(val message: String) : AppUpdateState()
}

/**
 * Manages in-app GitHub releases checking, resumable APK downloading,
 * release notes viewing ("What's New"), and FileProvider-based APK package installer launch.
 */
object AppUpdateManager {

    private const val TAG = "AppUpdateManager"
    private const val GITHUB_REPO_API = "https://api.github.com/repos/theagent36/Clotube/releases/latest"
    private const val GITHUB_RELEASES_BASE_API = "https://api.github.com/repos/theagent36/Clotube/releases/tags/"

    private const val PREFS_NAME = "clotube_updater_prefs"
    private const val KEY_SKIPPED_VERSION_TAG = "skipped_version_tag"
    private const val KEY_SNOOZE_UNTIL_MS = "snooze_until_ms"
    private const val KEY_LAST_AUTO_CHECK_MS = "last_auto_check_ms"
    private const val KEY_LAST_SEEN_VERSION_CODE = "last_seen_version_code"
    private const val KEY_LAST_SEEN_VERSION_NAME = "last_seen_version_name"
    private const val KEY_PARTIAL_APK_TAG = "partial_apk_tag"

    private const val SNOOZE_DURATION_MS = 24L * 60L * 60L * 1000L
    private const val AUTO_CHECK_COOLDOWN_MS = 12L * 60L * 60L * 1000L
    private const val PROGRESS_EMIT_INTERVAL_MS = 100L
    private const val MIN_VALID_APK_BYTES = 1_000_000L

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _updateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val updateState: StateFlow<AppUpdateState> = _updateState.asStateFlow()

    @Volatile
    private var cachedReleaseNotes: String? = null

    @Volatile
    private var lastAttemptedUpdateInfo: AppUpdateInfo? = null

    private fun getPrefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun getUpdatesDir(context: Context): File {
        return File(context.applicationContext.cacheDir, "updates").apply {
            if (!exists()) mkdirs()
        }
    }

    fun getLastAttemptedUpdateInfo(): AppUpdateInfo? = lastAttemptedUpdateInfo

    /**
     * Resets state back to Idle.
     */
    fun resetState() {
        _updateState.value = AppUpdateState.Idle
    }

    fun skipVersion(context: Context, tagName: String) {
        val cleanTag = tagName.trim()
        getPrefs(context).edit()
            .putString(KEY_SKIPPED_VERSION_TAG, cleanTag)
            .remove(KEY_SNOOZE_UNTIL_MS)
            .apply()
        _updateState.value = AppUpdateState.Idle
        ClotubeDiagnosticsLogger.i(TAG, "Skipped update version $cleanTag")
    }

    fun remindLater(context: Context) {
        val untilMs = System.currentTimeMillis() + SNOOZE_DURATION_MS
        getPrefs(context).edit()
            .putLong(KEY_SNOOZE_UNTIL_MS, untilMs)
            .apply()
        _updateState.value = AppUpdateState.Idle
        ClotubeDiagnosticsLogger.i(TAG, "Snoozed update reminder for 24h")
    }

    fun getPartialDownloadBytes(context: Context, info: AppUpdateInfo): Long {
        val prefs = getPrefs(context)
        if (prefs.getString(KEY_PARTIAL_APK_TAG, null) != info.tagName) return 0L
        val partFile = File(getUpdatesDir(context), "${info.fileName}.part")
        return if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
    }

    fun hasPartialDownloadFor(context: Context, info: AppUpdateInfo): Boolean {
        return getPartialDownloadBytes(context, info) > 0L
    }

    /**
     * Detects app upgrades across launches and triggers one-shot post-update release notes.
     */
    fun consumePostUpdateReleaseNotesTrigger(context: Context): Boolean {
        val prefs = getPrefs(context)
        val lastSeenCode = prefs.getInt(KEY_LAST_SEEN_VERSION_CODE, -1)
        val currentCode = BuildConfig.VERSION_CODE
        val currentName = BuildConfig.VERSION_NAME

        if (lastSeenCode != currentCode) {
            val editor = prefs.edit()
                .putInt(KEY_LAST_SEEN_VERSION_CODE, currentCode)
                .putString(KEY_LAST_SEEN_VERSION_NAME, currentName)

            if (lastSeenCode != -1 && currentCode > lastSeenCode) {
                cachedReleaseNotes = null
                val skipped = prefs.getString(KEY_SKIPPED_VERSION_TAG, null).orEmpty()
                val normalizedSkipped = skipped.trim().removePrefix("v").removePrefix("V")
                val normalizedCurrent = currentName.trim().removePrefix("v").removePrefix("V")
                if (normalizedSkipped.equals(normalizedCurrent, ignoreCase = true) ||
                    isNewerVersion(skipped, currentName)
                ) {
                    editor.remove(KEY_SKIPPED_VERSION_TAG)
                }
                editor.remove(KEY_SNOOZE_UNTIL_MS)
                editor.apply()
                ClotubeDiagnosticsLogger.i(TAG, "Detected post-update launch: $lastSeenCode -> $currentCode (v$currentName)")
                return true
            }
            editor.apply()
        }
        return false
    }

    /**
     * Compares two semantic version strings (e.g. "3.7" vs "v3.8.0").
     * Returns true if candidateVersion is strictly higher than currentVersion.
     */
    fun isNewerVersion(currentVersion: String, candidateVersion: String): Boolean {
        try {
            val cleanCurrent = currentVersion.trim().removePrefix("v").removePrefix("V").split("-")[0]
            val cleanCandidate = candidateVersion.trim().removePrefix("v").removePrefix("V").split("-")[0]

            val currentParts = cleanCurrent.split(".").map { it.toIntOrNull() ?: 0 }
            val candidateParts = cleanCandidate.split(".").map { it.toIntOrNull() ?: 0 }

            val maxLen = maxOf(currentParts.size, candidateParts.size)
            for (i in 0 until maxLen) {
                val cur = currentParts.getOrElse(i) { 0 }
                val can = candidateParts.getOrElse(i) { 0 }
                if (can > cur) return true
                if (can < cur) return false
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to compare versions '$currentVersion' vs '$candidateVersion': ${e.message}")
        }
        return false
    }

    private sealed class ReleaseFetchOutcome {
        data class Success(val info: AppUpdateInfo) : ReleaseFetchOutcome()
        data class Failure(val message: String, val code: Int = -1) : ReleaseFetchOutcome()
    }

    private fun fetchReleaseFromUrl(url: String, currentVersion: String): ReleaseFetchOutcome {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github.v3+json")
            .header("User-Agent", "Clotube-Android/$currentVersion")
            .get()
            .build()

        return try {
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val code = response.code
                    val err = if (code == 404) "No releases found on repository" else "GitHub API error: $code"
                    return ReleaseFetchOutcome.Failure(err, code)
                }

                val body = response.body?.string()
                if (body.isNullOrBlank()) {
                    return ReleaseFetchOutcome.Failure("Empty response from GitHub API")
                }

                val json = JsonParser.parseString(body).asJsonObject
                val tagName = json.get("tag_name")?.asString ?: ""
                val releaseName = json.get("name")?.asString ?: tagName
                val releaseNotes = json.get("body")?.asString ?: "No release notes provided."
                val htmlUrl = json.get("html_url")?.asString ?: "https://github.com/theagent36/Clotube/releases"

                val assets = json.getAsJsonArray("assets")
                var downloadUrl = ""
                var apkSize = 0L
                var apkName = "Clotube-$tagName.apk"

                if (assets != null) {
                    for (elem in assets) {
                        val asset = elem.asJsonObject
                        val name = asset.get("name")?.asString.orEmpty()
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            downloadUrl = asset.get("browser_download_url")?.asString.orEmpty()
                            apkSize = asset.get("size")?.asLong ?: 0L
                            apkName = name
                            break
                        }
                    }
                }

                ReleaseFetchOutcome.Success(
                    AppUpdateInfo(
                        tagName = tagName,
                        releaseName = releaseName,
                        releaseNotes = releaseNotes,
                        downloadUrl = downloadUrl,
                        apkSize = apkSize,
                        fileName = apkName,
                        currentVersion = currentVersion,
                        releaseUrl = htmlUrl
                    )
                )
            }
        } catch (e: Exception) {
            ReleaseFetchOutcome.Failure(e.localizedMessage ?: "Network connection error")
        }
    }

    /**
     * Checks GitHub repository releases for a newer version than current [BuildConfig.VERSION_NAME].
     */
    suspend fun checkForUpdates(context: Context, force: Boolean = false): AppUpdateState = withContext(Dispatchers.IO) {
        if (!force && _updateState.value is AppUpdateState.Downloading) {
            return@withContext _updateState.value
        }

        _updateState.value = AppUpdateState.Checking
        val currentVersion = BuildConfig.VERSION_NAME

        when (val outcome = fetchReleaseFromUrl(GITHUB_REPO_API, currentVersion)) {
            is ReleaseFetchOutcome.Failure -> {
                Log.w(TAG, outcome.message)
                ClotubeDiagnosticsLogger.w(TAG, "Manual update check failed: ${outcome.message}")
                val state = AppUpdateState.Error(outcome.message)
                _updateState.value = state
                state
            }
            is ReleaseFetchOutcome.Success -> {
                val info = outcome.info
                cachedReleaseNotes = info.releaseNotes
                val isNewer = isNewerVersion(currentVersion, info.tagName)
                if (isNewer && info.downloadUrl.isNotBlank()) {
                    lastAttemptedUpdateInfo = info
                    val state = AppUpdateState.UpdateAvailable(info)
                    _updateState.value = state
                    state
                } else {
                    val state = AppUpdateState.UpToDate(currentVersion)
                    _updateState.value = state
                    state
                }
            }
        }
    }

    /**
     * Silent throttled background startup check. Never overwrites Idle with Checking/UpToDate/Error.
     */
    suspend fun checkForUpdatesOnStartup(context: Context): AppUpdateInfo? = withContext(Dispatchers.IO) {
        val currentState = _updateState.value
        if (currentState is AppUpdateState.UpdateAvailable) {
            return@withContext currentState.info
        }
        if (currentState is AppUpdateState.Downloading || currentState is AppUpdateState.Downloaded) {
            return@withContext null
        }

        val prefs = getPrefs(context)
        val now = System.currentTimeMillis()
        val lastAutoCheckMs = prefs.getLong(KEY_LAST_AUTO_CHECK_MS, 0L)
        if (now - lastAutoCheckMs < AUTO_CHECK_COOLDOWN_MS) {
            return@withContext null
        }

        val currentVersion = BuildConfig.VERSION_NAME
        when (val outcome = fetchReleaseFromUrl(GITHUB_REPO_API, currentVersion)) {
            is ReleaseFetchOutcome.Failure -> {
                ClotubeDiagnosticsLogger.w(TAG, "Startup update check skipped: ${outcome.message}")
                null
            }
            is ReleaseFetchOutcome.Success -> {
                prefs.edit().putLong(KEY_LAST_AUTO_CHECK_MS, now).apply()
                val info = outcome.info
                if (!isNewerVersion(currentVersion, info.tagName) || info.downloadUrl.isBlank()) {
                    return@withContext null
                }

                val skippedTag = prefs.getString(KEY_SKIPPED_VERSION_TAG, null)?.trim()
                val snoozeUntilMs = prefs.getLong(KEY_SNOOZE_UNTIL_MS, 0L)
                if (skippedTag == info.tagName) {
                    ClotubeDiagnosticsLogger.i(TAG, "Startup update ${info.tagName} suppressed (skipped by user)")
                    return@withContext null
                }
                if (now < snoozeUntilMs) {
                    ClotubeDiagnosticsLogger.i(TAG, "Startup update ${info.tagName} suppressed (24h snooze active)")
                    return@withContext null
                }

                lastAttemptedUpdateInfo = info
                _updateState.value = AppUpdateState.UpdateAvailable(info)
                ClotubeDiagnosticsLogger.i(TAG, "Startup update available: ${info.tagName}")
                info
            }
        }
    }

    /**
     * Downloads the APK file into `context.cacheDir/updates/` with HTTP Range resumable `.part` support.
     */
    suspend fun downloadUpdate(
        context: Context,
        info: AppUpdateInfo
    ): Result<File> = withContext(Dispatchers.IO) {
        lastAttemptedUpdateInfo = info
        val updatesDir = getUpdatesDir(context)
        val finalFile = File(updatesDir, info.fileName)
        val partFile = File(updatesDir, "${info.fileName}.part")

        if (finalFile.exists() && info.apkSize > 0L && finalFile.length() == info.apkSize) {
            _updateState.value = AppUpdateState.Downloaded(info, finalFile)
            return@withContext Result.success(finalFile)
        }

        val prefs = getPrefs(context)
        if (prefs.getString(KEY_PARTIAL_APK_TAG, null) != info.tagName) {
            if (partFile.exists()) partFile.delete()
            prefs.edit().putString(KEY_PARTIAL_APK_TAG, info.tagName).apply()
        }

        suspend fun executeResumableTransfer(allow416Retry: Boolean): Result<File> {
            var existingBytes = if (partFile.exists()) partFile.length().coerceAtLeast(0L) else 0L
            val initialProgress = if (info.apkSize > 0L && existingBytes > 0L) {
                (existingBytes.toFloat() / info.apkSize.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            _updateState.value = AppUpdateState.Downloading(
                progress = initialProgress,
                bytesDownloaded = existingBytes,
                totalBytes = info.apkSize
            )

            val requestBuilder = Request.Builder()
                .url(info.downloadUrl)
                .header("User-Agent", "Clotube-Android/${info.currentVersion}")
                .get()

            if (existingBytes > 0L) {
                requestBuilder.header("Range", "bytes=$existingBytes-")
            }

            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                val code = response.code

                if (code == 416) {
                    if (info.apkSize > 0L && existingBytes == info.apkSize && existingBytes > MIN_VALID_APK_BYTES) {
                        if (finalFile.exists()) finalFile.delete()
                        if (partFile.renameTo(finalFile)) {
                            prefs.edit().remove(KEY_PARTIAL_APK_TAG).apply()
                            _updateState.value = AppUpdateState.Downloaded(info, finalFile)
                            ClotubeDiagnosticsLogger.i(TAG, "Finalized update APK from complete .part: ${finalFile.name}")
                            return Result.success(finalFile)
                        }
                    }
                    partFile.delete()
                    if (allow416Retry) {
                        ClotubeDiagnosticsLogger.w(TAG, "HTTP 416 on Range=$existingBytes; restarting update download")
                        return executeResumableTransfer(allow416Retry = false)
                    }
                    val err = "HTTP 416 range error while downloading update"
                    _updateState.value = AppUpdateState.Error(err)
                    return Result.failure(Exception(err))
                }

                if (code != 200 && code != 206) {
                    val err = "HTTP $code while downloading update"
                    ClotubeDiagnosticsLogger.w(TAG, err)
                    _updateState.value = AppUpdateState.Error(err)
                    return Result.failure(Exception(err))
                }

                val responseBody = response.body ?: run {
                    val err = "Empty download body"
                    _updateState.value = AppUpdateState.Error(err)
                    return Result.failure(Exception(err))
                }

                val isPartialAppend = code == 206 && existingBytes > 0L
                if (!isPartialAppend) {
                    existingBytes = 0L
                }

                val totalBytes = when {
                    isPartialAppend -> {
                        val rangeTotal = response.header("Content-Range")
                            ?.substringAfter('/')
                            ?.trim()
                            ?.toLongOrNull()
                        when {
                            rangeTotal != null && rangeTotal > 0L -> rangeTotal
                            responseBody.contentLength() > 0L -> existingBytes + responseBody.contentLength()
                            else -> info.apkSize
                        }
                    }
                    responseBody.contentLength() > 0L -> responseBody.contentLength()
                    else -> info.apkSize
                }

                var bytesCopied = existingBytes
                var lastEmitTimeMs = 0L

                responseBody.byteStream().use { input: InputStream ->
                    FileOutputStream(partFile, isPartialAppend).use { output: FileOutputStream ->
                        val buffer = ByteArray(8 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            bytesCopied += read

                            val nowMs = SystemClock.elapsedRealtime()
                            val isDone = totalBytes > 0L && bytesCopied >= totalBytes
                            if (nowMs - lastEmitTimeMs >= PROGRESS_EMIT_INTERVAL_MS || isDone) {
                                lastEmitTimeMs = nowMs
                                val progress = if (totalBytes > 0L) {
                                    (bytesCopied.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                _updateState.value = AppUpdateState.Downloading(
                                    progress = progress,
                                    bytesDownloaded = bytesCopied,
                                    totalBytes = totalBytes
                                )
                            }
                        }
                        output.flush()
                    }
                }

                val actualSize = partFile.length()
                val sizeMismatch = info.apkSize > 0L && actualSize != info.apkSize
                if (actualSize <= MIN_VALID_APK_BYTES || sizeMismatch) {
                    val err = "Downloaded APK verification failed (${actualSize} bytes)"
                    ClotubeDiagnosticsLogger.e(TAG, err)
                    _updateState.value = AppUpdateState.Error(err)
                    return Result.failure(Exception(err))
                }

                if (finalFile.exists()) {
                    finalFile.delete()
                }
                if (!partFile.renameTo(finalFile)) {
                    val err = "Failed to finalize update APK file"
                    _updateState.value = AppUpdateState.Error(err)
                    return Result.failure(Exception(err))
                }

                prefs.edit().remove(KEY_PARTIAL_APK_TAG).apply()
                _updateState.value = AppUpdateState.Downloaded(info, finalFile)
                ClotubeDiagnosticsLogger.i(TAG, "Downloaded update APK ${finalFile.name} (${finalFile.length()} bytes)")
                return Result.success(finalFile)
            }
        }

        return@withContext try {
            executeResumableTransfer(allow416Retry = true)
        } catch (e: Exception) {
            Log.e(TAG, "Download failed: ${e.message}", e)
            ClotubeDiagnosticsLogger.w(TAG, "Update download interrupted (keeping .part for resume)", e)
            val state = AppUpdateState.Error("Download failed: ${e.localizedMessage ?: "Unknown error"}")
            _updateState.value = state
            Result.failure(e)
        }
    }

    /**
     * Launches the system package installer for the given downloaded APK via FileProvider.
     */
    fun installApk(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists() || apkFile.length() <= 0) {
            Log.e(TAG, "Cannot install non-existent or empty APK: ${apkFile.absolutePath}")
            return false
        }

        return try {
            val authority = "${context.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(context, authority, apkFile)

            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
            context.startActivity(installIntent)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to launch package installer: ${e.message}", e)
            ClotubeDiagnosticsLogger.e(TAG, "Failed to launch package installer", e)
            false
        }
    }

    /**
     * Returns single latest-version release notes for the current app tag or latest release.
     */
    suspend fun getOrFetchReleaseNotes(context: Context): String = withContext(Dispatchers.IO) {
        cachedReleaseNotes?.takeIf { it.isNotBlank() }?.let { return@withContext it }

        val currentVersion = BuildConfig.VERSION_NAME
        val candidateUrls = listOf(
            "${GITHUB_RELEASES_BASE_API}v$currentVersion",
            "${GITHUB_RELEASES_BASE_API}$currentVersion",
            GITHUB_REPO_API
        )
        for (url in candidateUrls) {
            val outcome = fetchReleaseFromUrl(url, currentVersion)
            if (outcome is ReleaseFetchOutcome.Success && outcome.info.releaseNotes.isNotBlank()) {
                cachedReleaseNotes = outcome.info.releaseNotes
                return@withContext outcome.info.releaseNotes
            }
        }

        "Clotube v$currentVersion\n\n" +
            "• Player preferences, audio/subtitle defaults, Cinema Color, and Ambient Halo\n" +
            "• Watchlist Sequences Up Next playback overlay & progress synchronization\n" +
            "• Resumable GitHub releases auto-updater with automatic release notes\n" +
            "• Privacy-safe redacted crash & runtime diagnostics export"
    }
}
