package com.clotube.app.diagnostics

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import androidx.annotation.Keep
import androidx.core.content.FileProvider
import com.clotube.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Privacy-safe runtime and crash diagnostics logger for Clotube Android.
 * Maintains an in-memory 500-entry ring buffer, rotates disk logs under 512 KB,
 * captures uncaught crashes, and redacts OAuth tokens, emails, API keys, and Drive signatures.
 */
@Keep
object ClotubeDiagnosticsLogger {

    private const val TAG = "ClotubeDiagnostics"
    private const val MAX_RING_ENTRIES = 500
    private const val MAX_LOG_FILE_BYTES = 512L * 1024L
    private const val ROTATED_KEEP_BYTES = 256L * 1024L
    private const val DIAGNOSTICS_DIR = "diagnostics"
    private const val LOG_FILE_NAME = "clotube_diagnostics.log"
    private const val LAST_CRASH_FILE_NAME = "last_crash.log"
    private const val EXPORT_FILE_NAME = "clotube_diagnostics_export.txt"

    private val lock = Any()
    private val diskIoLock = Any()
    private val ringBuffer = ArrayDeque<String>(MAX_RING_ENTRIES)
    private val crashHandlerInstalled = AtomicBoolean(false)
    private val diskExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "ClotubeDiagnosticsIO").apply { isDaemon = true }
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var previousUncaughtHandler: Thread.UncaughtExceptionHandler? = null

    private val timestampFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat {
            return SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        }
    }

    private val OAUTH_TOKEN_REGEX = Regex("""ya29\.[A-Za-z0-9._-]+""")
    private val BEARER_TOKEN_REGEX = Regex("""(?i)(Bearer\s+)[A-Za-z0-9._~+/=-]+""")
    private val CLIENT_SECRET_REGEX = Regex("""GOCSPX-[A-Za-z0-9_-]+""")
    private val GOOGLE_API_KEY_REGEX = Regex("""AIza[A-Za-z0-9_-]+""")
    private val SENSITIVE_KV_REGEX = Regex(
        """(?i)(client_secret|refresh_token|access_token|id_token|api_key|password|authorization)(\s*[:=]\s*"?)[^\s,"&}]+"""
    )
    private val QUERY_SECRET_PARAM_REGEX = Regex("""(?i)([?&](?:signature|sig|key|token|access_token)=)[^&\s]+""")
    private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")

    /**
     * Scrubs tokens, secrets, query signatures, API keys, and email addresses from any log line.
     */
    fun redact(raw: String): String {
        if (raw.isEmpty()) return raw
        var sanitized = raw
        sanitized = OAUTH_TOKEN_REGEX.replace(sanitized, "[REDACTED_OAUTH_TOKEN]")
        sanitized = BEARER_TOKEN_REGEX.replace(sanitized) { mr -> "${mr.groupValues[1]}[REDACTED_TOKEN]" }
        sanitized = CLIENT_SECRET_REGEX.replace(sanitized, "[REDACTED_SECRET]")
        sanitized = GOOGLE_API_KEY_REGEX.replace(sanitized, "[REDACTED_API_KEY]")
        sanitized = SENSITIVE_KV_REGEX.replace(sanitized) { mr ->
            "${mr.groupValues[1]}${mr.groupValues[2]}[REDACTED]"
        }
        sanitized = QUERY_SECRET_PARAM_REGEX.replace(sanitized) { mr -> "${mr.groupValues[1]}[REDACTED]" }
        sanitized = EMAIL_REGEX.replace(sanitized, "[REDACTED_EMAIL]")
        return sanitized
    }

    /**
     * Installs a chained uncaught-exception handler once and caches [appContext] for disk logging.
     */
    fun installCrashHandler(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (!crashHandlerInstalled.compareAndSet(false, true)) return

        previousUncaughtHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val ts = formatTimestamp(System.currentTimeMillis())
                val rawTrace = Log.getStackTraceString(throwable)
                val safeThread = redact(thread.name)
                val safeTrace = redact(rawTrace)
                val crashReport = buildString {
                    appendLine("=== CRASH $ts | Thread: $safeThread ===")
                    appendLine(safeTrace.trimEnd())
                }

                synchronized(lock) {
                    appendRingLocked("$ts E/CRASH [$safeThread]: ${redact(throwable.message ?: throwable.javaClass.simpleName)}")
                }
                synchronized(diskIoLock) {
                    val dir = getDiagnosticsDir(ctx)
                    File(dir, LAST_CRASH_FILE_NAME).writeText(crashReport, Charsets.UTF_8)
                    appendLineToDiskLocked(ctx, crashReport.trimEnd())
                }
            } catch (_: Throwable) {
                // Never swallow or crash inside the crash handler itself.
            } finally {
                previousUncaughtHandler?.uncaughtException(thread, throwable)
            }
        }
    }

    fun i(tag: String, message: String) {
        record(level = 'I', tag = tag, message = message, throwable = null, flushAsync = false)
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        record(level = 'W', tag = tag, message = message, throwable = throwable, flushAsync = true)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        record(level = 'E', tag = tag, message = message, throwable = throwable, flushAsync = true)
    }

    fun getRecentEntries(limit: Int = 200): List<String> {
        val clamped = limit.coerceIn(1, MAX_RING_ENTRIES)
        return synchronized(lock) {
            if (ringBuffer.size <= clamped) {
                ringBuffer.toList()
            } else {
                ringBuffer.drop(ringBuffer.size - clamped)
            }
        }
    }

    fun getLogSizeBytes(context: Context): Long {
        val ctx = context.applicationContext
        appContext = ctx
        return synchronized(diskIoLock) {
            val dir = getDiagnosticsDir(ctx)
            listOf(
                File(dir, LOG_FILE_NAME),
                File(dir, LAST_CRASH_FILE_NAME),
                File(dir, EXPORT_FILE_NAME)
            ).sumOf { file -> if (file.exists()) file.length() else 0L }
        }
    }

    fun clearLogs(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        synchronized(lock) {
            ringBuffer.clear()
        }
        synchronized(diskIoLock) {
            val dir = getDiagnosticsDir(ctx)
            listOf(
                File(dir, LOG_FILE_NAME),
                File(dir, LAST_CRASH_FILE_NAME),
                File(dir, EXPORT_FILE_NAME)
            ).forEach { file ->
                if (file.exists()) {
                    file.delete()
                }
            }
        }
    }

    /**
     * Generates a redacted diagnostic bundle under `cacheDir/diagnostics/clotube_diagnostics_export.txt`.
     */
    suspend fun exportRedactedLogFile(context: Context): File = withContext(Dispatchers.IO) {
        val ctx = context.applicationContext
        appContext = ctx
        val dir = getDiagnosticsDir(ctx)
        val exportFile = File(dir, EXPORT_FILE_NAME)

        val memInfo = ActivityManager.MemoryInfo()
        val activityManager = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        activityManager?.getMemoryInfo(memInfo)
        val availRamMb = memInfo.availMem / (1024L * 1024L)
        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val transport = resolveTransportLabel(ctx)

        val ringLines = getRecentEntries(MAX_RING_ENTRIES)
        val payload = synchronized(diskIoLock) {
            val crashFile = File(dir, LAST_CRASH_FILE_NAME)
            val diskLogFile = File(dir, LOG_FILE_NAME)
            val diskLines = if (diskLogFile.exists()) {
                runCatching { diskLogFile.readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
            } else {
                emptyList()
            }

            val mergedSet = LinkedHashSet<String>(diskLines.size + ringLines.size)
            diskLines.forEach { line ->
                val cleaned = redact(line)
                if (cleaned.isNotBlank()) mergedSet.add(cleaned)
            }
            ringLines.forEach { line ->
                val cleaned = redact(line)
                if (cleaned.isNotBlank()) mergedSet.add(cleaned)
            }

            buildString {
                appendLine("============================================================")
                appendLine("Clotube Android Redacted Diagnostics")
                appendLine("Generated: ${formatTimestamp(System.currentTimeMillis())}")
                appendLine("App Version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) [${BuildConfig.BUILD_TYPE}]")
                appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine("Android OS: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                appendLine("Supported ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
                appendLine("Memory: ${availRamMb} MB free / ${totalRamMb} MB total")
                appendLine("Network Transport: $transport")
                appendLine("============================================================")
                appendLine()

                if (crashFile.exists() && crashFile.length() > 0L) {
                    appendLine("--- Last Uncaught Crash ---")
                    val crashText = runCatching { crashFile.readText(Charsets.UTF_8) }.getOrDefault("")
                    appendLine(redact(crashText).trimEnd())
                    appendLine()
                }

                appendLine("--- Runtime Log (${mergedSet.size} entries) ---")
                if (mergedSet.isEmpty()) {
                    appendLine("(No diagnostic entries recorded yet)")
                } else {
                    mergedSet.forEach { appendLine(it) }
                }
            }
        }

        exportFile.writeText(payload, Charsets.UTF_8)
        exportFile
    }

    /**
     * Launches the Android system share chooser for the exported redacted diagnostic log via [FileProvider].
     */
    fun shareDiagnostics(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Clotube v${BuildConfig.VERSION_NAME} Diagnostics")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, "Export Clotube Diagnostics").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(chooser)
    }

    private fun record(
        level: Char,
        tag: String,
        message: String,
        throwable: Throwable?,
        flushAsync: Boolean
    ) {
        val ts = formatTimestamp(System.currentTimeMillis())
        val safeTag = redact(tag)
        val safeMsg = redact(message)
        val traceSuffix = throwable?.let { "\n${redact(Log.getStackTraceString(it)).trimEnd()}" }.orEmpty()
        val entry = "$ts $level/$safeTag: $safeMsg$traceSuffix"

        synchronized(lock) {
            appendRingLocked(entry)
        }

        val ctx = appContext ?: return
        if (flushAsync) {
            runCatching {
                diskExecutor.execute {
                    synchronized(diskIoLock) {
                        appendLineToDiskLocked(ctx, entry)
                    }
                }
            }
        } else if (ringBuffer.size % 10 == 0) {
            val snapshot = getRecentEntries(25)
            runCatching {
                diskExecutor.execute {
                    synchronized(diskIoLock) {
                        snapshot.forEach { line -> appendLineToDiskLocked(ctx, line) }
                    }
                }
            }
        }
    }

    private fun appendRingLocked(entry: String) {
        if (ringBuffer.size >= MAX_RING_ENTRIES) {
            ringBuffer.removeFirst()
        }
        ringBuffer.addLast(entry)
    }

    private fun getDiagnosticsDir(context: Context): File {
        return File(context.applicationContext.cacheDir, DIAGNOSTICS_DIR).apply {
            if (!exists()) mkdirs()
        }
    }

    private fun appendLineToDiskLocked(context: Context, line: String) {
        val dir = getDiagnosticsDir(context)
        val logFile = File(dir, LOG_FILE_NAME)
        runCatching {
            logFile.appendText("$line\n", Charsets.UTF_8)
            if (logFile.length() > MAX_LOG_FILE_BYTES) {
                rotateLogFileLocked(logFile)
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed writing diagnostic line: ${err.message}")
        }
    }

    private fun rotateLogFileLocked(logFile: File) {
        val length = logFile.length()
        if (length <= ROTATED_KEEP_BYTES) return
        val startOffset = (length - ROTATED_KEEP_BYTES).coerceAtLeast(0L)
        val tailBytes = ByteArray((length - startOffset).toInt())
        RandomAccessFile(logFile, "r").use { raf ->
            raf.seek(startOffset)
            raf.readFully(tailBytes)
        }
        val tailText = String(tailBytes, Charsets.UTF_8)
        val firstNewline = tailText.indexOf('\n')
        val cleanTail = if (firstNewline >= 0 && firstNewline + 1 < tailText.length) {
            tailText.substring(firstNewline + 1)
        } else {
            tailText
        }
        logFile.writeText(cleanTail, Charsets.UTF_8)
    }

    private fun formatTimestamp(timeMs: Long): String {
        val formatter = timestampFormat.get() ?: SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        return formatter.format(Date(timeMs))
    }

    private fun resolveTransportLabel(context: Context): String {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "Unknown"
            val network = cm.activeNetwork ?: return "Offline"
            val caps = cm.getNetworkCapabilities(network) ?: return "Offline"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                else -> "Connected"
            }
        } catch (_: Throwable) {
            "Unknown"
        }
    }
}
