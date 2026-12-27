package com.clotube.app.data

import android.accounts.Account
import android.content.Context
import android.util.Log
import com.clotube.app.auth.GoogleAuthRepository
import com.clotube.app.data.ByocConfigManager
import com.clotube.app.data.TokenRepository
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.googleapis.json.GoogleJsonResponseException
import com.google.api.client.http.ByteArrayContent
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.drive.DriveScopes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

enum class SyncPriority(val level: Int) {
    CRITICAL_WATCH_STATE(1),
    TIMESTAMPS_AND_SEEK(2),
    BACKGROUND_SYNC(3)
}

data class CloudHistorySyncOutcome(
    val revision: Long = 0L,
    val succeeded: Boolean = false,
    val confirmedEmpty: Boolean = false,
    val remoteWasNewer: Boolean = false,
    val remoteLatestTs: Long = 0L
)

class DriveWatchHistorySync(private val context: Context) {

    private val appContext: Context = context.applicationContext
    val syncScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val cachedV3FileId = AtomicReference<String?>(null)
    private val cachedActiveFileId = AtomicReference<String?>(null)
    private val cachedArchiveFileId = AtomicReference<String?>(null)
    private val cachedHistoryFolderId = AtomicReference<String?>(null)
    private val uploadMutex = Mutex()
    private val lastUploadTime = AtomicLong(0L)
    private val isPullingFromCloud = AtomicBoolean(false)
    private val lastCloudPullTimeMs = AtomicLong(0L)
    private var debouncedProgressJob: Job? = null

    private val _lastSyncOutcome = MutableStateFlow(CloudHistorySyncOutcome())
    val lastSyncOutcome: StateFlow<CloudHistorySyncOutcome> = _lastSyncOutcome.asStateFlow()

    fun invalidateCache() {
        cachedV3FileId.set(null)
        cachedActiveFileId.set(null)
        cachedArchiveFileId.set(null)
        cachedHistoryFolderId.set(null)
        lastCloudPullTimeMs.set(0L)
    }

    private suspend fun resolveHistoryFolderId(driveService: Drive): String = withContext(Dispatchers.IO) {
        cachedHistoryFolderId.get()?.takeIf { it.isNotBlank() }?.let { return@withContext it }
        val dirs = DriveDirectoryManager.resolveHierarchy(driveService)
        cachedHistoryFolderId.set(dirs.historyFolderId)
        dirs.historyFolderId
    }

    private fun findFileInHistoryFolder(
        driveService: Drive,
        historyFolderId: String,
        fileName: String
    ): String? {
        val scopedRes = driveService.files().list()
            .setQ("'$historyFolderId' in parents and name = '$fileName' and trashed = false")
            .setOrderBy("modifiedTime desc")
            .setFields("files(id, parents, modifiedTime)")
            .setSupportsAllDrives(true)
            .setIncludeItemsFromAllDrives(true)
            .setPageSize(5)
            .execute()

        val scopedId = scopedRes.files?.firstOrNull()?.id
        if (!scopedId.isNullOrBlank()) return scopedId

        val globalRes = driveService.files().list()
            .setQ("name = '$fileName' and trashed = false")
            .setOrderBy("modifiedTime desc")
            .setFields("files(id, parents, modifiedTime)")
            .setSupportsAllDrives(true)
            .setIncludeItemsFromAllDrives(true)
            .setPageSize(5)
            .execute()

        val globalMatch = globalRes.files?.firstOrNull()
        if (globalMatch != null && !globalMatch.id.isNullOrBlank()) {
            globalMatch.parents?.firstOrNull()?.takeIf { it.isNotBlank() }?.let {
                cachedHistoryFolderId.set(it)
            }
            return globalMatch.id
        }
        return null
    }

    private fun findAllFilesInHistoryFolder(
        driveService: Drive,
        historyFolderId: String,
        fileName: String
    ): List<String> {
        val scopedRes = driveService.files().list()
            .setQ("'$historyFolderId' in parents and name = '$fileName' and trashed = false")
            .setOrderBy("modifiedTime desc")
            .setFields("files(id, parents, modifiedTime)")
            .setSupportsAllDrives(true)
            .setIncludeItemsFromAllDrives(true)
            .setPageSize(20)
            .execute()

        val scopedIds = scopedRes.files?.mapNotNull { it.id?.takeIf { id -> id.isNotBlank() } }.orEmpty()
        if (scopedIds.isNotEmpty()) return scopedIds.distinct()

        val globalRes = driveService.files().list()
            .setQ("name = '$fileName' and trashed = false")
            .setOrderBy("modifiedTime desc")
            .setFields("files(id, parents, modifiedTime)")
            .setSupportsAllDrives(true)
            .setIncludeItemsFromAllDrives(true)
            .setPageSize(20)
            .execute()

        val globalFiles = globalRes.files.orEmpty()
        globalFiles.firstOrNull()?.parents?.firstOrNull()?.takeIf { it.isNotBlank() }?.let {
            cachedHistoryFolderId.set(it)
        }
        return globalFiles.mapNotNull { it.id?.takeIf { id -> id.isNotBlank() } }.distinct()
    }

    private fun downloadAndMergeArchiveFiles(
        driveService: Drive,
        historyFolderId: String
    ): ArchivePayloadV2? {
        val discoveredIds = linkedSetOf<String>()
        cachedArchiveFileId.get()?.takeIf { it.isNotBlank() }?.let { discoveredIds.add(it) }
        discoveredIds.addAll(findAllFilesInHistoryFolder(driveService, historyFolderId, ARCHIVE_SYNC_FILE))

        val parsedArchives = mutableListOf<ArchivePayloadV2>()
        var primaryFileId: String? = null
        for (id in discoveredIds) {
            val result = downloadJsonFile(driveService, id)
            if (result.notFound) {
                if (id == cachedArchiveFileId.get()) cachedArchiveFileId.set(null)
                continue
            }
            val raw = result.content ?: continue
            val parsed = runCatching { ArchivePayloadV2.fromJsonString(raw) }.getOrNull() ?: continue
            if (primaryFileId == null) primaryFileId = id
            parsedArchives.add(parsed)
        }
        if (primaryFileId != null) {
            cachedArchiveFileId.set(primaryFileId)
        }
        return if (parsedArchives.isEmpty()) null else mergeArchivePayloads(parsedArchives)
    }

    private data class DownloadResult(
        val content: String?,
        val notFound: Boolean
    )

    private fun downloadJsonFile(driveService: Drive, fileId: String): DownloadResult {
        return try {
            val out = ByteArrayOutputStream()
            driveService.files().get(fileId)
                .setSupportsAllDrives(true)
                .executeMediaAndDownloadTo(out)
            DownloadResult(out.toString("UTF-8").takeIf { it.isNotBlank() }, notFound = false)
        } catch (e: GoogleJsonResponseException) {
            if (e.statusCode == 404) DownloadResult(null, notFound = true) else throw e
        }
    }

    private fun downloadWithStaleIdRetry(
        driveService: Drive,
        historyFolderId: String,
        fileName: String,
        cachedIdRef: AtomicReference<String?>
    ): String? {
        val currentId = cachedIdRef.get()
            ?: findFileInHistoryFolder(driveService, historyFolderId, fileName)?.also { cachedIdRef.set(it) }
            ?: return null

        val firstAttempt = downloadJsonFile(driveService, currentId)
        if (!firstAttempt.notFound) {
            return firstAttempt.content
        }

        // Cached Drive fileId went stale (404); clear and re-discover once
        cachedIdRef.set(null)
        val freshId = findFileInHistoryFolder(driveService, historyFolderId, fileName)
            ?.also { cachedIdRef.set(it) }
            ?: return null
        return downloadJsonFile(driveService, freshId).content
    }

    private data class RawDownloadResult(
        val bytes: ByteArray?,
        val notFound: Boolean
    )

    private fun downloadRawBytes(driveService: Drive, fileId: String): RawDownloadResult {
        return try {
            val out = ByteArrayOutputStream()
            driveService.files().get(fileId)
                .setSupportsAllDrives(true)
                .executeMediaAndDownloadTo(out)
            val data = out.toByteArray()
            RawDownloadResult(data.takeIf { it.isNotEmpty() }, notFound = false)
        } catch (e: GoogleJsonResponseException) {
            if (e.statusCode == 404) RawDownloadResult(null, notFound = true) else throw e
        }
    }

    private data class RemoteV3FetchResult(
        val primaryFileId: String?,
        val fileCount: Int,
        val mergedLedger: HistoryLedgerPayloadV3?
    )

    private fun downloadAndMergeV3Files(
        driveService: Drive,
        historyFolderId: String
    ): RemoteV3FetchResult {
        val discoveredIds = linkedSetOf<String>()
        cachedV3FileId.get()?.takeIf { it.isNotBlank() }?.let { discoveredIds.add(it) }
        discoveredIds.addAll(findAllFilesInHistoryFolder(driveService, historyFolderId, HistoryLedgerV3.CLOUD_FILE_NAME))

        var primaryId: String? = null
        var validCount = 0
        var merged: HistoryLedgerPayloadV3? = null
        for (id in discoveredIds) {
            val result = downloadRawBytes(driveService, id)
            if (result.notFound) {
                if (id == cachedV3FileId.get()) cachedV3FileId.set(null)
                continue
            }
            val bytes = result.bytes ?: continue
            val parsed = runCatching { HistoryLedgerV3.decodeAuto(bytes) }.getOrNull() ?: continue
            if (primaryId == null) primaryId = id
            validCount++
            merged = if (merged == null) parsed else HistoryLedgerV3.mergeLedgers(merged, parsed)
        }
        if (primaryId != null) {
            cachedV3FileId.set(primaryId)
        }
        return RemoteV3FetchResult(primaryId, validCount, merged)
    }

    private fun migrateLegacyV2FromDrive(
        driveService: Drive,
        historyFolderId: String
    ): HistoryLedgerPayloadV3? {
        val activeJson = downloadWithStaleIdRetry(
            driveService = driveService,
            historyFolderId = historyFolderId,
            fileName = ACTIVE_SYNC_FILE,
            cachedIdRef = cachedActiveFileId
        )
        val remoteArchive = downloadAndMergeArchiveFiles(
            driveService = driveService,
            historyFolderId = historyFolderId
        )
        val activePayload = if (activeJson != null) {
            runCatching { WatchHistoryPayloadV2.fromJsonString(activeJson) }.getOrNull()
        } else {
            null
        }
        if (activePayload == null && remoteArchive == null) return null
        return HistoryLedgerV3.fromV2Sources(
            activePayload = activePayload,
            archivePayload = remoteArchive,
            fallbackDeviceId = AndroidWatchHistoryManager.getLocalDeviceId()
        )
    }

    /**
     * Phase 2 V3 conflict-free item-level LWW sync against `clotube/History/clotube_history_v3.json.gz`.
     * Performs a one-time lossless migration from legacy V2 files if V3 does not yet exist on Drive
     * (leaving V2 files intact as backup).
     */
    suspend fun syncFromCloud(force: Boolean = false): Boolean = pullAndMerge(appContext, force)

    suspend fun pullAndMerge(
        context: Context = appContext,
        force: Boolean = true
    ): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastCloudPullTimeMs.get() < CLOUD_PULL_COOLDOWN_MS)) {
            return@withContext true
        }
        if (!isPullingFromCloud.compareAndSet(false, true)) {
            return@withContext false
        }

        try {
            val appCtx = context.applicationContext
            AndroidWatchHistoryManager.ensureArchiveLoaded(appCtx)

            val driveService = getDriveService() ?: return@withContext false
            val historyFolderId = resolveHistoryFolderId(driveService)

            val v3Fetch = downloadAndMergeV3Files(driveService, historyFolderId)
            val remoteV3Exists = v3Fetch.mergedLedger != null
            val remoteLedger = v3Fetch.mergedLedger
                ?: migrateLegacyV2FromDrive(driveService, historyFolderId)
                ?: HistoryLedgerPayloadV3()

            val profileEmail = ContinueWatchingSnapshotStore.resolveActiveProfileEmail(appCtx)
            val localSnapshot = ContinueWatchingSnapshotStore.loadSnapshot(appCtx, profileEmail)
            var localLedger = AndroidWatchHistoryManager.snapshotLedgerV3()
            val localGenBeforeMerge = AndroidWatchHistoryManager.getLedgerGeneration()
            val localWasDirty = AndroidWatchHistoryManager.isLedgerDirty()

            if (localSnapshot.item != null &&
                localSnapshot.updatedAt > maxOf(localLedger.effectiveUpdatedAt(), remoteLedger.clearedAt)
            ) {
                AndroidWatchHistoryManager.seedSnapshotEntryIfNewer(
                    item = localSnapshot.item,
                    updatedAt = localSnapshot.updatedAt
                )
                localLedger = AndroidWatchHistoryManager.snapshotLedgerV3()
            }

            val merged = HistoryLedgerV3.mergeLedgers(localLedger, remoteLedger)
            val remoteWasNewer = merged.effectiveUpdatedAt() > localLedger.effectiveUpdatedAt()
            val shouldUpload = !remoteV3Exists ||
                v3Fetch.fileCount > 1 ||
                localWasDirty ||
                merged.differsFrom(remoteLedger)

            AndroidWatchHistoryManager.applyMergedLedgerV3(
                context = appCtx,
                ledger = merged,
                markDirty = shouldUpload && !remoteV3Exists,
                persistNow = true
            )

            val watchedSet = AndroidWatchHistoryManager.getWatchedEpisodeIds()
            val topPair = ContinueWatchingSnapshotStore.deriveTopInProgressItem(
                context = appCtx,
                entries = AndroidWatchHistoryManager.snapshotEntries(),
                watchedIds = watchedSet,
                archivedIds = AndroidWatchHistoryManager.snapshotArchivedIds(),
                archivedItems = AndroidWatchHistoryManager.snapshotArchivedItems(),
                minPositionMs = 0L
            )
            val resolvedTs = merged.effectiveUpdatedAt()
            if (topPair != null) {
                ContinueWatchingSnapshotStore.saveSnapshot(
                    context = appCtx,
                    profileEmail = profileEmail,
                    item = topPair.first,
                    updatedAt = maxOf(resolvedTs, topPair.second)
                )
                _lastSyncOutcome.value = CloudHistorySyncOutcome(
                    revision = maxOf(_lastSyncOutcome.value.revision + 1L, System.nanoTime()),
                    succeeded = true,
                    confirmedEmpty = false,
                    remoteWasNewer = remoteWasNewer,
                    remoteLatestTs = resolvedTs
                )
            } else {
                ContinueWatchingSnapshotStore.markConfirmedEmpty(
                    context = appCtx,
                    profileEmail = profileEmail,
                    updatedAt = resolvedTs.takeIf { it > 0L } ?: System.currentTimeMillis()
                )
                _lastSyncOutcome.value = CloudHistorySyncOutcome(
                    revision = maxOf(_lastSyncOutcome.value.revision + 1L, System.nanoTime()),
                    succeeded = true,
                    confirmedEmpty = true,
                    remoteWasNewer = remoteWasNewer,
                    remoteLatestTs = resolvedTs
                )
            }

            if (shouldUpload) {
                val uploaded = uploadMutex.withLock {
                    upsertBinaryHistoryFile(
                        driveService = driveService,
                        historyFolderId = historyFolderId,
                        fileName = HistoryLedgerV3.CLOUD_FILE_NAME,
                        cachedIdRef = cachedV3FileId,
                        mimeType = "application/gzip",
                        bytes = HistoryLedgerV3.encodeGzip(merged),
                        priority = SyncPriority.CRITICAL_WATCH_STATE
                    )
                }
                if (uploaded) {
                    AndroidWatchHistoryManager.markLedgerUploaded(appCtx, localGenBeforeMerge)
                }
            } else if (!localWasDirty && !merged.differsFrom(localLedger)) {
                AndroidWatchHistoryManager.markLedgerUploaded(appCtx, localGenBeforeMerge)
            }

            lastCloudPullTimeMs.set(System.currentTimeMillis())
            Log.i(
                TAG,
                "V3 LWW sync ok: items=${merged.items.size}, remoteV3=$remoteV3Exists, uploaded=$shouldUpload, clearedAt=${merged.clearedAt}"
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "V3 Drive sync failed: ${e.message}", e)
            if (e is GoogleJsonResponseException && (e.statusCode == 401 || e.statusCode == 403)) {
                onAuthFailureListener?.invoke()
            }
            false
        } finally {
            isPullingFromCloud.set(false)
        }
    }

    private fun parseActiveSyncPayload(
        payload: WatchHistoryPayloadV2,
        archivedIds: Set<String>
    ): Map<String, AndroidTypedEntry> {
        val result = mutableMapOf<String, AndroidTypedEntry>()
        val updatedAt = WatchHistoryPayloadV2.normalizeTimestampMs(payload.updatedAt)
        if (updatedAt > 0L) {
            result["global_latest_timestamp"] = AndroidTypedEntry("long", updatedAt)
        }

        val activeById = payload.active.associateBy { it.id }
        val watchedSet = payload.watchedIds.filter { it.isNotBlank() }.toSet()

        for (watchedId in watchedSet) {
            result["${watchedId}_is_watched"] = AndroidTypedEntry("boolean", true)
            result["${watchedId}_fraction"] = AndroidTypedEntry("float", 1.0f)
        }

        for (item in payload.active) {
            if (item.id.isBlank()) continue
            val id = item.id
            val itemTs = WatchHistoryPayloadV2.normalizeTimestampMs(item.timestamp)
            val isWatchedEffective = item.isWatched || id in watchedSet || id in archivedIds
            val frac = if (isWatchedEffective) {
                1.0f
            } else if (item.durationMs > 0L) {
                (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                item.progressFraction.coerceIn(0f, 1f)
            }
            val isSeries = !item.seriesId.isNullOrBlank() ||
                (item.seasonNumber != null && item.seasonNumber > 0) ||
                (item.episodeNumber != null && item.episodeNumber > 0)

            result["${id}_title"] = AndroidTypedEntry("string", item.title)
            result["${id}_pos"] = AndroidTypedEntry("long", item.positionMs)
            result["${id}_dur"] = AndroidTypedEntry("long", item.durationMs)
            result["${id}_fraction"] = AndroidTypedEntry("float", frac)
            result["${id}_timestamp"] = AndroidTypedEntry("long", itemTs)
            result["${id}_is_watched"] = AndroidTypedEntry("boolean", isWatchedEffective)
            result["${id}_is_series"] = AndroidTypedEntry("boolean", isSeries)
            if (!item.seriesId.isNullOrBlank()) {
                result["${id}_series_id"] = AndroidTypedEntry("string", item.seriesId)
            }
            if (!item.seriesTitle.isNullOrBlank()) {
                result["${id}_series_title"] = AndroidTypedEntry("string", item.seriesTitle)
            }
            if (item.seasonNumber != null && item.seasonNumber > 0) {
                result["${id}_season_num"] = AndroidTypedEntry("int", item.seasonNumber)
            }
            if (item.episodeNumber != null && item.episodeNumber > 0) {
                result["${id}_episode_num"] = AndroidTypedEntry("int", item.episodeNumber)
            }
            if (!item.thumbnailUrl.isNullOrBlank()) {
                result["${id}_thumb"] = AndroidTypedEntry("string", item.thumbnailUrl)
                result["${id}_thumbnail_url"] = AndroidTypedEntry("string", item.thumbnailUrl)
            }
        }

        // Parse payload.resume (JSON key "resume") and link directly to target episodeId
        for ((seriesId, resume) in payload.resume) {
            if (seriesId.isBlank() || resume.episodeId.isBlank()) continue
            val resTs = WatchHistoryPayloadV2.normalizeTimestampMs(resume.timestamp)
            val frac = if (resume.durationMs > 0L) {
                (resume.positionMs.toFloat() / resume.durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            val linkedActive = activeById[resume.episodeId]
            val epTitle = linkedActive?.title?.takeIf { it.isNotBlank() } ?: ""

            val p = "series_resume_${seriesId}"
            result["${p}_episode_id"] = AndroidTypedEntry("string", resume.episodeId)
            result["${p}_season_num"] = AndroidTypedEntry("int", resume.seasonNumber)
            result["${p}_episode_num"] = AndroidTypedEntry("int", resume.episodeNumber)
            result["${p}_pos_ms"] = AndroidTypedEntry("long", resume.positionMs)
            result["${p}_dur_ms"] = AndroidTypedEntry("long", resume.durationMs)
            result["${p}_fraction"] = AndroidTypedEntry("float", frac)
            result["${p}_timestamp"] = AndroidTypedEntry("long", resTs)
            if (epTitle.isNotBlank()) {
                result["${p}_episode_title"] = AndroidTypedEntry("string", epTitle)
            }

            // Ensure the target episodeId entry reflects the latest resume timestamp & series metadata
            val epId = resume.episodeId
            val existingEpTs = (result["${epId}_timestamp"]?.value as? Number)?.toLong() ?: 0L
            val alreadyWatched = epId in watchedSet || epId in archivedIds || linkedActive?.isWatched == true
            if (resTs >= existingEpTs) {
                result["${epId}_timestamp"] = AndroidTypedEntry("long", resTs)
                result["${epId}_pos"] = AndroidTypedEntry("long", resume.positionMs)
                result["${epId}_dur"] = AndroidTypedEntry("long", resume.durationMs)
                result["${epId}_fraction"] = AndroidTypedEntry("float", if (alreadyWatched) 1.0f else frac)
                val isCompleted = alreadyWatched || (resume.durationMs > 0L && resume.positionMs >= (resume.durationMs * 0.90f))
                result["${epId}_is_watched"] = AndroidTypedEntry("boolean", isCompleted)
            }
            result["${epId}_is_series"] = AndroidTypedEntry("boolean", true)
            result["${epId}_series_id"] = AndroidTypedEntry("string", seriesId)
            if (resume.seasonNumber > 0) result["${epId}_season_num"] = AndroidTypedEntry("int", resume.seasonNumber)
            if (resume.episodeNumber > 0) result["${epId}_episode_num"] = AndroidTypedEntry("int", resume.episodeNumber)
            if (epTitle.isNotBlank() && !result.containsKey("${epId}_title")) {
                result["${epId}_title"] = AndroidTypedEntry("string", epTitle)
            }
        }

        return result
    }

    suspend fun pushClearedLedgerNow(): Boolean {
        val ok = executeDirectUpload(SyncPriority.CRITICAL_WATCH_STATE, updateArchive = true)
        if (ok) {
            runCatching {
                val driveService = getDriveService() ?: return@runCatching
                val historyFolderId = resolveHistoryFolderId(driveService)
                listOf(
                    ACTIVE_SYNC_FILE to cachedActiveFileId,
                    ARCHIVE_SYNC_FILE to cachedArchiveFileId
                ).forEach { (fileName, ref) ->
                    val id = ref.get() ?: findFileInHistoryFolder(driveService, historyFolderId, fileName)
                    if (id != null) {
                        runCatching {
                            driveService.files().delete(id).setSupportsAllDrives(true).execute()
                            Log.i(TAG, "Deleted legacy $fileName after V3 clear ($id)")
                        }
                    }
                }
                cachedActiveFileId.set(null)
                cachedArchiveFileId.set(null)
            }
        }
        return ok
    }

    /**
     * Phase 2 V3 upload: persists local ledger atomically first, pre-pulls & CRDT-merges remote
     * `clotube_history_v3.json.gz` (so Desktop & Android never clobber each other), skips no-op
     * writes, and uploads GZIP-compressed V3 bytes.
     */
    suspend fun executeDirectUpload(
        priority: SyncPriority = SyncPriority.CRITICAL_WATCH_STATE,
        @Suppress("UNUSED_PARAMETER") updateArchive: Boolean = false
    ): Boolean = uploadMutex.withLock {
        withContext(NonCancellable + Dispatchers.IO) {
            try {
                AndroidWatchHistoryManager.ensureArchiveLoaded(appContext)
                AndroidWatchHistoryManager.persistLedgerNow(appContext)

                val driveService = getDriveService() ?: return@withContext false
                val historyFolderId = resolveHistoryFolderId(driveService)

                val genAtSnapshot = AndroidWatchHistoryManager.getLedgerGeneration()
                val localLedger = AndroidWatchHistoryManager.snapshotLedgerV3()

                val v3Fetch = downloadAndMergeV3Files(driveService, historyFolderId)
                val remoteV3Exists = v3Fetch.mergedLedger != null
                val remoteLedger = v3Fetch.mergedLedger
                    ?: migrateLegacyV2FromDrive(driveService, historyFolderId)
                    ?: HistoryLedgerPayloadV3()
                val merged = HistoryLedgerV3.mergeLedgers(localLedger, remoteLedger)

                if (merged.differsFrom(localLedger)) {
                    AndroidWatchHistoryManager.applyMergedLedgerV3(
                        context = appContext,
                        ledger = merged,
                        markDirty = false,
                        persistNow = true
                    )
                }

                if (remoteV3Exists && v3Fetch.fileCount == 1 && !merged.differsFrom(remoteLedger)) {
                    AndroidWatchHistoryManager.markLedgerUploaded(appContext, genAtSnapshot)
                    lastUploadTime.set(System.currentTimeMillis())
                    return@withContext true
                }

                val gzippedBytes = HistoryLedgerV3.encodeGzip(merged)
                val ok = upsertBinaryHistoryFile(
                    driveService = driveService,
                    historyFolderId = historyFolderId,
                    fileName = HistoryLedgerV3.CLOUD_FILE_NAME,
                    cachedIdRef = cachedV3FileId,
                    mimeType = "application/gzip",
                    bytes = gzippedBytes,
                    priority = priority
                )
                if (ok) {
                    AndroidWatchHistoryManager.markLedgerUploaded(appContext, genAtSnapshot)
                    lastUploadTime.set(System.currentTimeMillis())
                    Log.i(TAG, "V3 upload ok (${gzippedBytes.size} bytes gzipped, ${merged.items.size} items)")
                }
                ok
            } catch (e: Exception) {
                Log.e(TAG, "Direct V3 Drive upload failed: ${e.message}", e)
                if (e is GoogleJsonResponseException && (e.statusCode == 401 || e.statusCode == 403)) {
                    onAuthFailureListener?.invoke()
                }
                false
            }
        }
    }

    private fun upsertBinaryHistoryFile(
        driveService: Drive,
        historyFolderId: String,
        fileName: String,
        cachedIdRef: AtomicReference<String?>,
        mimeType: String,
        bytes: ByteArray,
        priority: SyncPriority
    ): Boolean {
        val mediaContent = ByteArrayContent(mimeType, bytes)
        var fileId = cachedIdRef.get() ?: findFileInHistoryFolder(driveService, historyFolderId, fileName)
        if (fileId != null) {
            try {
                driveService.files().update(fileId, null, mediaContent)
                    .setSupportsAllDrives(true)
                    .execute()
                cachedIdRef.set(fileId)
                Log.i(TAG, "SUCCESS! [${priority.name}] Updated $fileName directly on Drive ($fileId)")
                return true
            } catch (e: GoogleJsonResponseException) {
                if (e.statusCode == 404 || e.statusCode == 403) {
                    cachedIdRef.set(null)
                    fileId = null
                } else {
                    throw e
                }
            }
        }

        val metadata = com.google.api.services.drive.model.File().apply {
            name = fileName
            this.mimeType = mimeType
            parents = listOf(historyFolderId)
        }
        val created = driveService.files().create(metadata, mediaContent)
            .setSupportsAllDrives(true)
            .execute()
        cachedIdRef.set(created.id)
        Log.i(TAG, "SUCCESS! [${priority.name}] Created $fileName directly on Drive (${created.id})")
        return true
    }

    private fun upsertHistoryFile(
        driveService: Drive,
        historyFolderId: String,
        fileName: String,
        cachedIdRef: AtomicReference<String?>,
        mediaContent: ByteArrayContent,
        priority: SyncPriority
    ): Boolean {
        var fileId = cachedIdRef.get() ?: findFileInHistoryFolder(driveService, historyFolderId, fileName)
        if (fileId != null) {
            try {
                driveService.files().update(fileId, null, mediaContent)
                    .setSupportsAllDrives(true)
                    .execute()
                cachedIdRef.set(fileId)
                Log.i(TAG, "SUCCESS! [${priority.name}] Updated $fileName directly on Drive ($fileId)")
                return true
            } catch (e: GoogleJsonResponseException) {
                if (e.statusCode == 404 || e.statusCode == 403) {
                    cachedIdRef.set(null)
                    fileId = null
                } else {
                    throw e
                }
            }
        }

        val metadata = com.google.api.services.drive.model.File().apply {
            name = fileName
            mimeType = "application/json"
            parents = listOf(historyFolderId)
        }
        val created = driveService.files().create(metadata, mediaContent)
            .setSupportsAllDrives(true)
            .execute()
        cachedIdRef.set(created.id)
        Log.i(TAG, "SUCCESS! [${priority.name}] Created $fileName directly on Drive (${created.id})")
        return true
    }

    fun enqueueImmediateWatchState(updateArchive: Boolean = false) {
        if (updateArchive) {
            AndroidWatchHistoryManager.markArchiveDirty()
        }
        debouncedProgressJob?.cancel()
        syncScope.launch {
            executeDirectUpload(
                SyncPriority.CRITICAL_WATCH_STATE,
                updateArchive = updateArchive || AndroidWatchHistoryManager.isArchiveDirty()
            )
        }
    }

    fun enqueueProgressUpdate() {
        val now = System.currentTimeMillis()
        if (now - lastUploadTime.get() >= PROGRESS_UPLOAD_INTERVAL_MS) {
            debouncedProgressJob?.cancel()
            syncScope.launch {
                executeDirectUpload(
                    SyncPriority.TIMESTAMPS_AND_SEEK,
                    updateArchive = AndroidWatchHistoryManager.isArchiveDirty()
                )
            }
            return
        }
        if (debouncedProgressJob?.isActive == true) return
        debouncedProgressJob = syncScope.launch {
            delay(PROGRESS_UPLOAD_INTERVAL_MS)
            executeDirectUpload(
                SyncPriority.TIMESTAMPS_AND_SEEK,
                updateArchive = AndroidWatchHistoryManager.isArchiveDirty()
            )
        }
    }

    fun backupImmediately() {
        enqueueImmediateWatchState(updateArchive = AndroidWatchHistoryManager.isArchiveDirty())
    }

    fun pullFromCloudIfNeeded(force: Boolean = false) {
        syncScope.launch {
            syncFromCloud(force = force)
        }
    }

    suspend fun deleteRemoteHistoryFiles(): Boolean = uploadMutex.withLock {
        withContext(NonCancellable + Dispatchers.IO) {
            try {
                val driveService = getDriveService() ?: return@withContext false
                val historyFolderId = resolveHistoryFolderId(driveService)

                listOf(
                    HistoryLedgerV3.CLOUD_FILE_NAME to cachedV3FileId,
                    ACTIVE_SYNC_FILE to cachedActiveFileId,
                    ARCHIVE_SYNC_FILE to cachedArchiveFileId
                ).forEach { (fileName, ref) ->
                    val id = ref.get() ?: findFileInHistoryFolder(driveService, historyFolderId, fileName)
                    if (id != null) {
                        try {
                            driveService.files().delete(id).setSupportsAllDrives(true).execute()
                            Log.i(TAG, "Deleted $fileName from Drive ($id)")
                        } catch (_: Exception) {}
                    }
                }
                invalidateCache()
                true
            } catch (e: Exception) {
                Log.e(TAG, "Failed deleting Drive history files: ${e.message}", e)
                false
            }
        }
    }

    private fun getDriveService(): Drive? {
        if (ByocConfigManager.isByocConfigured(appContext)) {
            val token = runBlocking {
                tokenProviderRef?.invoke()
                    ?: TokenRepository(appContext).getValidAccessToken(forceRefresh = false).takeIf { it.isNotBlank() }
                    ?: GoogleAuthRepository(appContext).getAccessToken().getOrNull()
            }
            if (!token.isNullOrBlank()) {
                return Drive.Builder(NetHttpTransport(), GsonFactory.getDefaultInstance()) { request ->
                    request.headers.authorization = "Bearer $token"
                }.setApplicationName("Clotube").build()
            }
            return null
        }

        val account = GoogleSignIn.getLastSignedInAccount(appContext)
        if (account == null) {
            val token = runBlocking {
                tokenProviderRef?.invoke() ?: GoogleAuthRepository(appContext).getAccessToken().getOrNull()
            }
            if (!token.isNullOrBlank()) {
                return Drive.Builder(NetHttpTransport(), GsonFactory.getDefaultInstance()) { request ->
                    request.headers.authorization = "Bearer $token"
                }.setApplicationName("Clotube").build()
            }
            return null
        }

        val googleAccount: Account? = account.account ?: account.email?.let { Account(it, "com.google") }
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

    companion object {
        private const val TAG = "ClotubeSync"
        private const val ACTIVE_SYNC_FILE = "clotube_active_sync.json"
        private const val ARCHIVE_SYNC_FILE = "clotube_archive.json"
        private const val CLOUD_PULL_COOLDOWN_MS = 3_000L
        private const val PROGRESS_UPLOAD_INTERVAL_MS = 8_000L

        @Volatile
        private var defaultInstance: DriveWatchHistorySync? = null

        @Volatile
        private var tokenProviderRef: (suspend () -> String)? = null

        @Volatile
        private var onAuthFailureListener: (suspend () -> Unit)? = null

        fun getInstance(context: Context): DriveWatchHistorySync {
            return defaultInstance ?: synchronized(this) {
                defaultInstance ?: DriveWatchHistorySync(context.applicationContext).also { defaultInstance = it }
            }
        }

        fun init(context: Context, tokenProvider: (suspend () -> String)? = null) {
            AndroidWatchHistoryManager.purgeAllLocalDiskCaches(context)
            val instance = getInstance(context)
            if (tokenProvider != null) {
                this.tokenProviderRef = tokenProvider
            }
            instance.syncScope.launch {
                instance.syncFromCloud(force = true)
            }
        }

        fun setTokenProvider(provider: suspend () -> String) {
            this.tokenProviderRef = provider
        }

        fun setOnAuthFailureListener(listener: suspend () -> Unit) {
            this.onAuthFailureListener = listener
        }

        internal fun mergeArchivePayloads(archives: List<ArchivePayloadV2>): ArchivePayloadV2 {
            val mergedItems = linkedMapOf<String, HistoryItemEntityV2>()
            val mergedWatched = linkedSetOf<String>()
            var maxRootTs = 0L

            for (archive in archives) {
                maxRootTs = maxOf(maxRootTs, archive.updatedAt)
                archive.watchedIds.filter { it.isNotBlank() }.forEach { mergedWatched.add(it) }
                archive.items.forEach { item ->
                    if (item.id.isBlank()) return@forEach
                    val existing = mergedItems[item.id]
                    if (existing == null || item.timestamp >= existing.timestamp) {
                        mergedItems[item.id] = item
                    }
                }
            }
            mergedItems.values.forEach { item ->
                if (item.isWatched || item.progressFraction >= 0.90f) {
                    mergedWatched.add(item.id)
                } else {
                    mergedWatched.remove(item.id)
                }
            }
            val maxItemTs = mergedItems.values.maxOfOrNull { it.timestamp } ?: 0L
            return ArchivePayloadV2(
                version = 2,
                updatedAt = if (mergedItems.isNotEmpty()) maxItemTs else maxRootTs,
                watchedIds = mergedWatched.toList(),
                items = mergedItems.values.sortedByDescending { it.timestamp },
                latestItemTimestampMs = maxItemTs
            )
        }

        internal fun mergeArchiveForUpload(
            remoteArchive: ArchivePayloadV2?,
            localArchivedItems: Map<String, HistoryItemEntityV2>,
            localArchivedIds: Set<String>,
            activeItems: List<HistoryItemEntityV2>,
            overflowItems: List<HistoryItemEntityV2>,
            pendingDeleted: Set<String>
        ): Pair<Set<String>, Map<String, HistoryItemEntityV2>> {
            val mergedItems = linkedMapOf<String, HistoryItemEntityV2>()

            fun upsert(item: HistoryItemEntityV2) {
                if (item.id.isBlank() || item.id in pendingDeleted) return
                val existing = mergedItems[item.id]
                if (existing == null || item.timestamp >= existing.timestamp) {
                    mergedItems[item.id] = item
                }
            }

            remoteArchive?.items.orEmpty().forEach(::upsert)
            localArchivedItems.values.forEach(::upsert)
            overflowItems.forEach(::upsert)

            val unwatchedOverrides = mutableSetOf<String>()
            for (item in activeItems) {
                if (item.id.isBlank() || item.id in pendingDeleted) continue
                if (item.isWatched || item.progressFraction >= 0.90f) {
                    // Mirror completed active items into archive as a durable backup against active truncations
                    upsert(item)
                } else {
                    val existingTs = mergedItems[item.id]?.timestamp ?: 0L
                    if (item.timestamp >= existingTs) {
                        mergedItems.remove(item.id)
                        unwatchedOverrides.add(item.id)
                    }
                }
            }

            val mergedWatched = linkedSetOf<String>()
            remoteArchive?.watchedIds.orEmpty()
                .filter { it.isNotBlank() && it !in pendingDeleted && it !in unwatchedOverrides }
                .forEach { mergedWatched.add(it) }
            localArchivedIds
                .filter { it.isNotBlank() && it !in pendingDeleted && it !in unwatchedOverrides }
                .forEach { mergedWatched.add(it) }
            overflowItems
                .filter { it.id.isNotBlank() && it.id !in pendingDeleted && (it.isWatched || it.progressFraction >= 0.90f) }
                .forEach { mergedWatched.add(it.id) }
            mergedItems.values.forEach { item ->
                if (item.isWatched || item.progressFraction >= 0.90f) {
                    mergedWatched.add(item.id)
                } else {
                    mergedWatched.remove(item.id)
                }
            }

            return mergedWatched to mergedItems
        }

        fun pushHistoryAsync(
            context: Context,
            force: Boolean = false,
            updateArchive: Boolean = false
        ) {
            if (updateArchive) {
                AndroidWatchHistoryManager.markArchiveDirty()
            }
            val inst = getInstance(context)
            if (force) {
                inst.enqueueImmediateWatchState(updateArchive = updateArchive || AndroidWatchHistoryManager.isArchiveDirty())
            } else {
                inst.enqueueProgressUpdate()
            }
        }

        fun pullFromCloudIfNeeded(context: Context, force: Boolean = false) {
            val inst = getInstance(context)
            inst.syncScope.launch {
                inst.syncFromCloud(force = force)
            }
        }

        fun backupImmediately(context: Context) {
            getInstance(context).enqueueImmediateWatchState(updateArchive = AndroidWatchHistoryManager.isArchiveDirty())
        }
    }
}
