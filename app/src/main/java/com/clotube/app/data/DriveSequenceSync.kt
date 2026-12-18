package com.clotube.app.data

import android.accounts.Account
import android.content.Context
import android.util.Log
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.googleapis.json.GoogleJsonResponseException
import com.google.api.client.http.ByteArrayContent
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.drive.DriveScopes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Two-way Google Drive synchronization client for Clotube Sequences (`clotube/History/clotube_sequences.json`).
 * Mirrors `DriveWatchlistSync` with BYOC/GoogleSignIn credential fallback, deterministic items-only
 * hashing, 350ms debounced NonCancellable pushes, and 5s foreground pull cooldown.
 */
class DriveSequenceSync private constructor(private val context: Context) {

    private val appContext: Context = context.applicationContext
    private val TAG = "DriveSequenceSync"
    private val syncScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val cachedFileId = AtomicReference<String?>(null)
    private val cachedHistoryFolderId = AtomicReference<String?>(null)
    private val lastUploadedHash = AtomicReference<String>("")
    private val syncMutex = Mutex()
    private val lastCloudPullTimeMs = AtomicLong(0L)
    private val isSyncingFromCloud = AtomicBoolean(false)

    private var pushDebounceJob: Job? = null

    fun invalidateCache() {
        cachedFileId.set(null)
        cachedHistoryFolderId.set(null)
        lastUploadedHash.set("")
        lastCloudPullTimeMs.set(0L)
    }

    private suspend fun resolveHistoryFolderId(driveService: Drive): String = withContext(Dispatchers.IO) {
        cachedHistoryFolderId.get()?.takeIf { it.isNotBlank() }?.let { return@withContext it }
        val dirs = DriveDirectoryManager.resolveHierarchy(driveService)
        cachedHistoryFolderId.set(dirs.historyFolderId)
        dirs.historyFolderId
    }

    private suspend fun resolveTargetFileId(
        driveService: Drive,
        historyFolderId: String,
        bypassCache: Boolean = false
    ): String? = withContext(Dispatchers.IO) {
        if (!bypassCache) {
            cachedFileId.get()?.takeIf { it.isNotBlank() }?.let { return@withContext it }
        }
        val res = driveService.files().list()
            .setQ("'$historyFolderId' in parents and name = '$SEQUENCES_FILE' and trashed = false")
            .setOrderBy("modifiedTime desc")
            .setFields("files(id, modifiedTime)")
            .setSupportsAllDrives(true)
            .setIncludeItemsFromAllDrives(true)
            .setPageSize(10)
            .execute()

        val id = res.files?.firstOrNull()?.id
        if (id != null) {
            cachedFileId.set(id)
        }
        id
    }

    private suspend fun downloadAndMergeFile(driveService: Drive, fileId: String): Boolean {
        val outputStream = ByteArrayOutputStream()
        driveService.files().get(fileId)
            .setSupportsAllDrives(true)
            .executeMediaAndDownloadTo(outputStream)

        val remoteJson = outputStream.toString("UTF-8")
        if (remoteJson.isBlank()) return false

        val remoteSequences = SequenceManager.parseSequencesPayload(remoteJson)
        if (remoteSequences.isEmpty()) return false

        return SequenceManager.mergeRemoteSequences(appContext, remoteSequences)
    }

    /**
     * Enqueues a debounced (350ms) bidirectional push inside `NonCancellable + Dispatchers.IO`.
     */
    fun enqueuePush() {
        synchronized(this) {
            pushDebounceJob?.cancel()
            pushDebounceJob = syncScope.launch(NonCancellable) {
                delay(DEBOUNCE_DELAY_MS)
                syncBidirectional(force = false)
            }
        }
    }

    /**
     * Immediately executes a forced bidirectional push to Google Drive.
     */
    suspend fun pushNow(): Boolean {
        synchronized(this) {
            pushDebounceJob?.cancel()
            pushDebounceJob = null
        }
        return syncBidirectional(force = true)
    }

    /**
     * Non-blocking foreground pull with a 5-second cooldown when [force] == false.
     */
    fun triggerForegroundPull(force: Boolean = false) {
        val now = System.currentTimeMillis()
        val lastPull = lastCloudPullTimeMs.get()
        if (!force && (now - lastPull < CLOUD_PULL_COOLDOWN_MS)) {
            return
        }
        syncScope.launch(Dispatchers.IO) {
            pullFromCloud(force = force)
        }
    }

    suspend fun syncBidirectional(force: Boolean = false): Boolean = syncMutex.withLock {
        withContext(NonCancellable + Dispatchers.IO) {
            try {
                SequenceManager.ensureLoaded(appContext)
                val driveService = getDriveService() ?: return@withContext false

                val historyFolderId = resolveHistoryFolderId(driveService)
                var targetFileId = resolveTargetFileId(driveService, historyFolderId, bypassCache = force)

                if (targetFileId != null) {
                    try {
                        downloadAndMergeFile(driveService, targetFileId)
                    } catch (e: GoogleJsonResponseException) {
                        if (e.statusCode == 404) {
                            invalidateCache()
                            targetFileId = resolveTargetFileId(driveService, historyFolderId, bypassCache = true)
                            targetFileId?.let { refreshedId ->
                                runCatching { downloadAndMergeFile(driveService, refreshedId) }
                            }
                        } else {
                            throw e
                        }
                    }
                }

                val (payloadJson, payloadHash) = SequenceManager.buildSyncPayloadSnapshot()
                if (!force && targetFileId != null && payloadHash == lastUploadedHash.get()) {
                    return@withContext true
                }

                val mediaContent = ByteArrayContent.fromString("application/json", payloadJson)
                var uploadSucceeded = false
                if (targetFileId != null) {
                    try {
                        driveService.files().update(targetFileId, null, mediaContent)
                            .setSupportsAllDrives(true)
                            .execute()
                        cachedFileId.set(targetFileId)
                        lastUploadedHash.set(payloadHash)
                        uploadSucceeded = true
                    } catch (e: GoogleJsonResponseException) {
                        if (e.statusCode == 404) {
                            invalidateCache()
                        } else {
                            throw e
                        }
                    }
                }

                if (!uploadSucceeded) {
                    val metadata = com.google.api.services.drive.model.File().apply {
                        name = SEQUENCES_FILE
                        mimeType = "application/json"
                        parents = listOf(historyFolderId)
                    }
                    val created = driveService.files().create(metadata, mediaContent)
                        .setSupportsAllDrives(true)
                        .execute()
                    cachedFileId.set(created.id)
                    lastUploadedHash.set(payloadHash)
                }

                true
            } catch (e: IOException) {
                Log.w(TAG, "Transient IOException during sequence sync: ${e.message}")
                false
            } catch (e: Exception) {
                Log.e(TAG, "Sequence cloud sync failed: ${e.message}", e)
                false
            }
        }
    }

    suspend fun pullFromCloud(force: Boolean = false): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val lastPull = lastCloudPullTimeMs.get()
        if (!force && (now - lastPull < CLOUD_PULL_COOLDOWN_MS)) {
            return@withContext false
        }
        if (!isSyncingFromCloud.compareAndSet(false, true)) {
            return@withContext false
        }

        try {
            SequenceManager.ensureLoaded(appContext)
            val driveService = getDriveService() ?: return@withContext false
            val historyFolderId = resolveHistoryFolderId(driveService)
            var targetFileId = resolveTargetFileId(driveService, historyFolderId, bypassCache = force)

            if (targetFileId == null) {
                lastCloudPullTimeMs.set(System.currentTimeMillis())
                return@withContext false
            }

            val merged = try {
                downloadAndMergeFile(driveService, targetFileId)
            } catch (e: GoogleJsonResponseException) {
                if (e.statusCode == 404) {
                    invalidateCache()
                    targetFileId = resolveTargetFileId(driveService, historyFolderId, bypassCache = true)
                    targetFileId != null && downloadAndMergeFile(driveService, targetFileId)
                } else {
                    throw e
                }
            }

            lastCloudPullTimeMs.set(System.currentTimeMillis())
            merged
        } catch (e: Exception) {
            Log.e(TAG, "Error pulling sequences from cloud: ${e.message}", e)
            false
        } finally {
            isSyncingFromCloud.set(false)
        }
    }

    private fun getDriveService(): Drive? {
        val byocConfig = ByocConfigManager.configFlow.value
        val byocActive = byocConfig.isEnabled && byocConfig.clientId.isNotBlank()

        val bearerToken = runBlocking {
            runCatching { tokenProviderRef?.invoke()?.takeIf { it.isNotBlank() } }.getOrNull()
                ?: runCatching { TokenRepository(appContext).getValidAccessToken(forceRefresh = false)?.takeIf { it.isNotBlank() } }.getOrNull()
                ?: runCatching { com.clotube.app.auth.GoogleAuthRepository(appContext).getAccessToken().getOrNull()?.takeIf { it.isNotBlank() } }.getOrNull()
        }

        if (!bearerToken.isNullOrBlank()) {
            return Drive.Builder(NetHttpTransport(), GsonFactory.getDefaultInstance()) { request ->
                request.headers.authorization = "Bearer $bearerToken"
            }.setApplicationName("Clotube").build()
        }

        if (byocActive) {
            Log.e(TAG, "Cannot sync sequences: BYOC active without valid OAuth token")
            return null
        }

        val account = GoogleSignIn.getLastSignedInAccount(appContext)
        val activeEmail = ProfileManager.activeProfileEmail.value?.takeIf { it.isNotBlank() }
            ?: account?.email

        if (account != null || !activeEmail.isNullOrBlank()) {
            val googleAccount: Account? = account?.account ?: activeEmail?.let { Account(it, "com.google") }
            if (googleAccount != null) {
                val credential = GoogleAccountCredential.usingOAuth2(
                    appContext,
                    listOf(DriveScopes.DRIVE_FILE, DriveScopes.DRIVE)
                ).setSelectedAccount(googleAccount)

                return Drive.Builder(
                    NetHttpTransport(),
                    GsonFactory.getDefaultInstance(),
                    credential
                ).setApplicationName("Clotube").build()
            }
        }

        return null
    }

    companion object {
        private const val SEQUENCES_FILE = "clotube_sequences.json"
        private const val CLOUD_PULL_COOLDOWN_MS = 5_000L
        private const val DEBOUNCE_DELAY_MS = 350L

        @Volatile
        private var instance: DriveSequenceSync? = null

        @Volatile
        private var tokenProviderRef: (suspend () -> String)? = null

        fun getInstance(context: Context): DriveSequenceSync {
            return instance ?: synchronized(this) {
                instance ?: DriveSequenceSync(context.applicationContext).also { instance = it }
            }
        }

        fun setTokenProvider(provider: suspend () -> String) {
            this.tokenProviderRef = provider
        }
    }
}
