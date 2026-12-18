package com.clotube.app.data

import android.accounts.Account
import android.content.Context
import android.util.Log
import com.clotube.app.model.WatchlistEntry
import com.clotube.app.model.WatchlistMediaType
import com.clotube.app.model.WatchlistStatus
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
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Two-way Google Drive synchronization client for Clotube Watchlist (clotube/History/clotube_watchlist.json).
 * - Uses canonical clotube/History/clotube_watchlist.json (ordered by modifiedTime desc)
 * - Merges and cleans up any legacy root clotube_watchlist.json duplicates
 * - Hashes strictly over the deterministic items array (excluding volatile root updatedAt)
 * - Coalesces rapid UI bookmark taps with 350ms debouncing inside NonCancellable IO scope
 * - Enqueues WorkManager DriveSyncWorker safety net on transient IOException failures
 */
class DriveWatchlistSync(private val context: Context) {

    private val appContext: Context = context.applicationContext
    private val TAG = "DriveWatchlistSync"
    private val syncScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val cachedFileId = AtomicReference<String?>(null)
    private val cachedHistoryFolderId = AtomicReference<String?>(null)
    private val lastUploadedHash = AtomicReference<String>("")
    private val syncMutex = Mutex()
    private val lastUploadTime = AtomicLong(0L)
    private val lastCloudPullTimeMs = AtomicLong(0L)
    private val isSyncingFromCloud = AtomicBoolean(false)

    private var pushDebounceJob: Job? = null

    private data class DesktopExtraFields(
        val imdbId: String = "",
        val tmdbId: String = "",
        val deletedAt: Long = 0L
    )

    private val desktopExtraFieldsByKey = ConcurrentHashMap<String, DesktopExtraFields>()

    private data class TargetFileResult(
        val canonicalFileId: String?,
        val parentFolderId: String,
        val legacyRootFileIds: List<String> = emptyList()
    )

    fun invalidateCache() {
        cachedFileId.set(null)
        cachedHistoryFolderId.set(null)
        lastUploadedHash.set("")
        lastCloudPullTimeMs.set(0L)
        desktopExtraFieldsByKey.clear()
    }

    private suspend fun resolveHistoryFolderId(driveService: Drive): String = withContext(Dispatchers.IO) {
        cachedHistoryFolderId.get()?.takeIf { it.isNotBlank() }?.let { return@withContext it }
        val dirs = DriveDirectoryManager.resolveHierarchy(driveService)
        cachedHistoryFolderId.set(dirs.historyFolderId)
        dirs.historyFolderId
    }

    private suspend fun resolveTarget(
        driveService: Drive,
        bypassCache: Boolean = false
    ): TargetFileResult = withContext(Dispatchers.IO) {
        val historyFolderId = resolveHistoryFolderId(driveService)

        if (!bypassCache) {
            cachedFileId.get()?.takeIf { it.isNotBlank() }?.let { cachedId ->
                return@withContext TargetFileResult(
                    canonicalFileId = cachedId,
                    parentFolderId = historyFolderId,
                    legacyRootFileIds = emptyList()
                )
            }
        }

        // 1. Query canonical clotube/History/clotube_watchlist.json ordered by modifiedTime desc
        val scopedRes = driveService.files().list()
            .setQ("'$historyFolderId' in parents and name = '$WATCHLIST_FILE' and trashed = false")
            .setOrderBy("modifiedTime desc")
            .setFields("files(id, modifiedTime)")
            .setSupportsAllDrives(true)
            .setIncludeItemsFromAllDrives(true)
            .setPageSize(10)
            .execute()

        val canonicalId = scopedRes.files?.firstOrNull()?.id
        if (canonicalId != null) {
            cachedFileId.set(canonicalId)
        }

        // 2. Inspect any legacy clotube_watchlist.json outside clotube/History/ (e.g., Drive root)
        val allMatchesRes = driveService.files().list()
            .setQ("name = '$WATCHLIST_FILE' and trashed = false")
            .setOrderBy("modifiedTime desc")
            .setFields("files(id, parents, modifiedTime)")
            .setSupportsAllDrives(true)
            .setIncludeItemsFromAllDrives(true)
            .setPageSize(10)
            .execute()

        val legacyOutsideIds = allMatchesRes.files.orEmpty()
            .filter { file ->
                val id = file.id
                !id.isNullOrBlank() &&
                    id != canonicalId &&
                    (file.parents == null || !file.parents.contains(historyFolderId))
            }
            .map { it.id }

        TargetFileResult(
            canonicalFileId = canonicalId,
            parentFolderId = historyFolderId,
            legacyRootFileIds = legacyOutsideIds
        )
    }

    private fun normalizeEpochMillis(rawTimestamp: Long): Long {
        if (rawTimestamp <= 0L) return 0L
        return if (rawTimestamp < 10_000_000_000L) rawTimestamp * 1000L else rawTimestamp
    }

    private fun parseRemoteEntryObject(obj: JSONObject, fallbackId: String = ""): WatchlistEntry? {
        val rawId = obj.optString("id", fallbackId).trim()
        val rawTitle = obj.optString("title", "").trim()
        if (rawId.isBlank() && rawTitle.isBlank()) return null

        val effectiveTitle = rawTitle.ifBlank { rawId }
        val effectiveId = rawId.ifBlank { effectiveTitle }
        val recomputedNorm = WatchlistManager.normalizeTitle(effectiveTitle).ifBlank { effectiveId }

        val mediaTypeRaw = obj.optString("mediaType", "MOVIE").trim().uppercase(Locale.ROOT)
        val mediaType = when (mediaTypeRaw) {
            "SERIES", "TV", "SHOW" -> WatchlistMediaType.SERIES
            else -> WatchlistMediaType.MOVIE
        }

        val isDeleted = obj.optBoolean("isDeleted", false)
        val statusRaw = obj.optString("status", "").trim().uppercase(Locale.ROOT)
        val status = if (isDeleted) {
            WatchlistStatus.UNWATCHED
        } else {
            when (statusRaw) {
                "WATCHED" -> WatchlistStatus.WATCHED
                "REWATCH" -> WatchlistStatus.REWATCH
                "UNWATCHED" -> WatchlistStatus.UNWATCHED
                else -> WatchlistStatus.WATCH_LATER
            }
        }

        val addedAt = normalizeEpochMillis(obj.optLong("addedAt", 0L))
        val updatedAtRaw = normalizeEpochMillis(obj.optLong("updatedAt", 0L))
        val deletedAt = normalizeEpochMillis(obj.optLong("deletedAt", 0L))
        val effectiveUpdatedAt = if (isDeleted) maxOf(updatedAtRaw, deletedAt) else updatedAtRaw

        val imdbId = obj.optString("imdbId", "").trim()
        val tmdbId = obj.optString("tmdbId", "").trim()
        if (imdbId.isNotBlank() || tmdbId.isNotBlank() || deletedAt > 0L) {
            val extra = DesktopExtraFields(imdbId = imdbId, tmdbId = tmdbId, deletedAt = deletedAt)
            desktopExtraFieldsByKey[effectiveId] = extra
            desktopExtraFieldsByKey[recomputedNorm] = extra
        }

        return WatchlistEntry(
            id = effectiveId,
            normalizedTitle = recomputedNorm,
            title = effectiveTitle,
            mediaType = mediaType,
            status = status,
            posterUrl = obj.optString("posterUrl", "").trim(),
            backdropUrl = obj.optString("backdropUrl", "").trim(),
            year = obj.optString("year", "").trim(),
            genre = obj.optString("genre", "").trim(),
            addedAt = addedAt,
            updatedAt = effectiveUpdatedAt,
            isDeleted = isDeleted
        )
    }

    private fun parseRemoteEntries(remoteJson: String): List<WatchlistEntry> {
        val root = JSONObject(remoteJson)
        val parsed = LinkedHashMap<String, WatchlistEntry>()

        fun collect(entry: WatchlistEntry?) {
            if (entry == null) return
            val key = WatchlistManager.canonicalKey(entry.id, entry.title)
            val existing = parsed[key]
            if (existing == null) {
                parsed[key] = entry
            } else if (entry.updatedAt > existing.updatedAt ||
                (entry.updatedAt == existing.updatedAt && entry.isDeleted && !existing.isDeleted)
            ) {
                parsed[key] = entry
            }
        }

        // Accept "entries" as JSONArray or JSONObject map
        val entriesRaw = root.opt("entries")
        when (entriesRaw) {
            is JSONArray -> {
                for (i in 0 until entriesRaw.length()) {
                    entriesRaw.optJSONObject(i)?.let { collect(parseRemoteEntryObject(it)) }
                }
            }
            is JSONObject -> {
                val keys = entriesRaw.keys()
                while (keys.hasNext()) {
                    val mapKey = keys.next()
                    entriesRaw.optJSONObject(mapKey)?.let { collect(parseRemoteEntryObject(it, mapKey)) }
                }
            }
        }

        // Accept "items" as JSONArray
        val itemsArray = root.optJSONArray("items")
        if (itemsArray != null) {
            for (i in 0 until itemsArray.length()) {
                itemsArray.optJSONObject(i)?.let { collect(parseRemoteEntryObject(it)) }
            }
        }

        return parsed.values.toList()
    }

    private fun buildV2PayloadSnapshot(): Pair<String, String> {
        val sortedEntries = WatchlistManager.snapshotAllEntries()
            .sortedWith(compareBy({ it.normalizedTitle.ifBlank { it.id } }, { it.id }))

        val entriesArray = JSONArray()
        val itemsArray = JSONArray()

        for (entry in sortedEntries) {
            val normTitle = WatchlistManager.normalizeTitle(entry.title)
                .ifBlank { entry.normalizedTitle.ifBlank { entry.id } }
            val extra = desktopExtraFieldsByKey[entry.id] ?: desktopExtraFieldsByKey[normTitle]
            val effectiveDeletedAt = if (entry.isDeleted) {
                maxOf(entry.updatedAt, extra?.deletedAt ?: 0L)
            } else {
                0L
            }

            fun buildEntryJson(): JSONObject = JSONObject().apply {
                put("id", entry.id)
                put("title", entry.title)
                put("normalizedTitle", normTitle)
                put("mediaType", entry.mediaType.name)
                put("status", entry.status.name)
                put("posterUrl", entry.posterUrl)
                put("backdropUrl", entry.backdropUrl)
                put("year", entry.year)
                put("genre", entry.genre)
                put("imdbId", extra?.imdbId.orEmpty())
                put("tmdbId", extra?.tmdbId.orEmpty())
                put("addedAt", entry.addedAt)
                put("updatedAt", entry.updatedAt)
                put("isDeleted", entry.isDeleted)
                put("deletedAt", effectiveDeletedAt)
            }

            entriesArray.put(buildEntryJson())
            itemsArray.put(buildEntryJson())
        }

        val itemsHash = try {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.digest(itemsArray.toString().toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            itemsArray.toString().hashCode().toString()
        }

        val root = JSONObject().apply {
            put("version", 2)
            put("updatedAt", System.currentTimeMillis())
            put("entries", entriesArray)
            put("items", itemsArray)
        }
        return root.toString() to itemsHash
    }

    private fun downloadAndMergeFile(driveService: Drive, fileId: String): Boolean {
        val outputStream = ByteArrayOutputStream()
        driveService.files().get(fileId)
            .setSupportsAllDrives(true)
            .executeMediaAndDownloadTo(outputStream)

        val remoteJson = outputStream.toString("UTF-8")
        if (remoteJson.isBlank()) return false

        val remoteItems = parseRemoteEntries(remoteJson)
        if (remoteItems.isEmpty()) return false

        return WatchlistManager.mergeRemoteEntries(appContext, remoteItems)
    }

    /**
     * Enqueues a fast debounced (350ms) bidirectional push to Google Drive inside NonCancellable IO scope.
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
     * Immediately triggers a forced bidirectional push to Google Drive without debouncing.
     */
    fun pushNow() {
        synchronized(this) {
            pushDebounceJob?.cancel()
            pushDebounceJob = syncScope.launch(NonCancellable) {
                syncBidirectional(force = true)
            }
        }
    }

    /**
     * Non-blocking foreground pull with a 5-second cooldown when [force] == false.
     */
    fun triggerForegroundPull(force: Boolean = false) {
        val now = System.currentTimeMillis()
        val lastPull = lastCloudPullTimeMs.get()
        if (!force && (now - lastPull < CLOUD_PULL_COOLDOWN_MS)) {
            Log.d(TAG, "Skipping triggerForegroundPull (cooldown active: ${now - lastPull}ms)")
            return
        }
        syncScope.launch(Dispatchers.IO) {
            pullFromCloud(force = force)
        }
    }

    /**
     * Core two-way bidirectional sync:
     * 1. Pulls and merges canonical clotube/History/clotube_watchlist.json AND any legacy root files.
     * 2. Computes deterministic items-only hash (excluding volatile root updatedAt).
     * 3. Uploads merged payload to clotube/History/clotube_watchlist.json when changed or forced.
     * 4. Cleans up any migrated legacy root duplicates.
     * 5. Enqueues WorkManager DriveSyncWorker safety net on transient IOException.
     */
    suspend fun syncBidirectional(force: Boolean = false): Boolean = syncMutex.withLock {
        withContext(NonCancellable + Dispatchers.IO) {
            try {
                WatchlistManager.ensureLoaded(appContext)
                val driveService = getDriveService()
                if (driveService == null) {
                    Log.w(TAG, "Watchlist sync skipped: Drive service unavailable")
                    return@withContext false
                }

                var target = resolveTarget(driveService, bypassCache = force)

                // 1a. Download and merge canonical clotube/History/clotube_watchlist.json if present
                if (target.canonicalFileId != null) {
                    try {
                        downloadAndMergeFile(driveService, target.canonicalFileId!!)
                    } catch (e: GoogleJsonResponseException) {
                        if (e.statusCode == 404) {
                            Log.w(TAG, "Canonical watchlist file (${target.canonicalFileId}) returned 404; re-querying Drive")
                            invalidateCache()
                            target = resolveTarget(driveService, bypassCache = true)
                            target.canonicalFileId?.let { refreshedId ->
                                runCatching { downloadAndMergeFile(driveService, refreshedId) }
                            }
                        } else {
                            throw e
                        }
                    }
                }

                // 1b. Merge any legacy root clotube_watchlist.json duplicates before uploading
                var mergedLegacyRoot = false
                for (legacyId in target.legacyRootFileIds) {
                    try {
                        downloadAndMergeFile(driveService, legacyId)
                        mergedLegacyRoot = true
                        Log.i(TAG, "Merged legacy root $WATCHLIST_FILE ($legacyId) into local WatchlistManager")
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not read legacy root $WATCHLIST_FILE ($legacyId): ${e.message}")
                    }
                }

                // 2. Prepare deterministic merged local V2 payload & items-only hash
                val (payloadJson, payloadHash) = buildV2PayloadSnapshot()
                val needsLegacyMigration = target.legacyRootFileIds.isNotEmpty() || mergedLegacyRoot

                if (!force &&
                    !needsLegacyMigration &&
                    target.canonicalFileId != null &&
                    payloadHash == lastUploadedHash.get()
                ) {
                    Log.d(TAG, "Watchlist upload skipped: deterministic items hash unchanged ($payloadHash)")
                    return@withContext true
                }

                val mediaContent = ByteArrayContent.fromString("application/json", payloadJson)
                Log.d(TAG, "Uploading watchlist payload (${mediaContent.length} bytes, hash=$payloadHash) to clotube/History/$WATCHLIST_FILE...")

                // 3. Update canonical file inside clotube/History/ if present
                var uploadSucceeded = false
                if (target.canonicalFileId != null) {
                    try {
                        driveService.files().update(target.canonicalFileId, null, mediaContent)
                            .setSupportsAllDrives(true)
                            .execute()

                        cachedFileId.set(target.canonicalFileId)
                        lastUploadedHash.set(payloadHash)
                        lastUploadTime.set(System.currentTimeMillis())
                        uploadSucceeded = true
                        Log.i(TAG, "SUCCESS! Updated $WATCHLIST_FILE in clotube/History/ (${target.canonicalFileId})")
                    } catch (e: GoogleJsonResponseException) {
                        if (e.statusCode == 404) {
                            invalidateCache()
                            target = resolveTarget(driveService, bypassCache = true)
                        } else {
                            throw e
                        }
                    }
                }

                // 4. Create canonical file inside clotube/History/ if it does not yet exist
                if (!uploadSucceeded) {
                    val metadata = com.google.api.services.drive.model.File().apply {
                        name = WATCHLIST_FILE
                        mimeType = "application/json"
                        parents = listOf(target.parentFolderId)
                    }

                    val created = driveService.files().create(metadata, mediaContent)
                        .setSupportsAllDrives(true)
                        .execute()

                    cachedFileId.set(created.id)
                    lastUploadedHash.set(payloadHash)
                    lastUploadTime.set(System.currentTimeMillis())
                    Log.i(TAG, "SUCCESS! Created $WATCHLIST_FILE in clotube/History/ (fileId: ${created.id})")
                }

                // 5. Clean up any legacy root duplicates now that unified payload lives in clotube/History/
                for (legacyId in target.legacyRootFileIds) {
                    try {
                        driveService.files().delete(legacyId)
                            .setSupportsAllDrives(true)
                            .execute()
                        Log.i(TAG, "Cleaned up duplicate legacy root $WATCHLIST_FILE ($legacyId)")
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not delete legacy root watchlist file ($legacyId): ${e.message}")
                    }
                }

                true
            } catch (e: IOException) {
                Log.w(TAG, "Transient network IOException during watchlist sync; enqueuing DriveSyncWorker safety net: ${e.message}")
                try {
                    com.clotube.app.sync.DriveSyncWorker.enqueueImmediateSync(appContext)
                } catch (workerErr: Exception) {
                    Log.w(TAG, "Failed to enqueue DriveSyncWorker safety net: ${workerErr.message}")
                }
                false
            } catch (e: Exception) {
                Log.e(TAG, "Watchlist cloud sync failed: ${e.message}", e)
                false
            }
        }
    }

    /**
     * Pulls latest watchlist from Google Drive without forcing an immediate upload
     * (unless legacy root duplicates require migration into clotube/History/).
     * Enforces a 5-second cooldown when [force] == false.
     */
    suspend fun pullFromCloud(force: Boolean = false): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val lastPull = lastCloudPullTimeMs.get()
        if (!force && (now - lastPull < CLOUD_PULL_COOLDOWN_MS)) {
            Log.d(TAG, "Skipping duplicate pullFromCloud (cooldown active: ${now - lastPull}ms)")
            return@withContext false
        }

        if (!isSyncingFromCloud.compareAndSet(false, true)) {
            Log.d(TAG, "Skipping concurrent pullFromCloud (already in flight)")
            return@withContext false
        }

        try {
            WatchlistManager.ensureLoaded(appContext)
            val driveService = getDriveService() ?: return@withContext false
            var target = resolveTarget(driveService, bypassCache = force)

            if (target.canonicalFileId == null && target.legacyRootFileIds.isEmpty()) {
                lastCloudPullTimeMs.set(System.currentTimeMillis())
                Log.d(TAG, "No remote watchlist file found in clotube/History/ or root to pull")
                return@withContext false
            }

            var mergedAny = false

            if (target.canonicalFileId != null) {
                try {
                    if (downloadAndMergeFile(driveService, target.canonicalFileId!!)) {
                        mergedAny = true
                    }
                } catch (e: GoogleJsonResponseException) {
                    if (e.statusCode == 404) {
                        invalidateCache()
                        target = resolveTarget(driveService, bypassCache = true)
                        val refreshedId = target.canonicalFileId
                        if (refreshedId != null && downloadAndMergeFile(driveService, refreshedId)) {
                            mergedAny = true
                        }
                    } else {
                        throw e
                    }
                }
            }

            // Merge any legacy root files and trigger migration push to clotube/History/
            if (target.legacyRootFileIds.isNotEmpty()) {
                for (legacyId in target.legacyRootFileIds) {
                    try {
                        if (downloadAndMergeFile(driveService, legacyId)) {
                            mergedAny = true
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed pulling legacy root watchlist file ($legacyId): ${e.message}")
                    }
                }
                enqueuePush()
            }

            lastCloudPullTimeMs.set(System.currentTimeMillis())
            mergedAny
        } catch (e: Exception) {
            Log.e(TAG, "Error pulling watchlist from cloud: ${e.message}", e)
            false
        } finally {
            isSyncingFromCloud.set(false)
        }
    }

    private fun getDriveService(): Drive? {
        val byocConfig = ByocConfigManager.configFlow.value
        val byocActive = byocConfig.isEnabled && byocConfig.clientId.isNotBlank()

        // 1. Prefer registered Bearer token provider / TokenRepository / GoogleAuthRepository when BYOC is active
        //    or when a fresh OAuth access token is already available.
        val bearerToken = runBlocking {
            runCatching { tokenProviderRef?.invoke()?.takeIf { it.isNotBlank() } }.getOrNull()
                ?: runCatching { TokenRepository(appContext).getValidAccessToken(forceRefresh = false)?.takeIf { it.isNotBlank() } }.getOrNull()
                ?: runCatching { com.clotube.app.auth.GoogleAuthRepository(appContext).getAccessToken().getOrNull()?.takeIf { it.isNotBlank() } }.getOrNull()
        }

        if (!bearerToken.isNullOrBlank()) {
            Log.d(TAG, "Using OAuth Bearer token for DriveWatchlistSync (byocActive=$byocActive)")
            return Drive.Builder(NetHttpTransport(), GsonFactory.getDefaultInstance()) { request ->
                request.headers.authorization = "Bearer $bearerToken"
            }.setApplicationName("Clotube").build()
        }

        if (byocActive) {
            Log.e(TAG, "Cannot sync watchlist: BYOC is active but no valid OAuth access token could be acquired")
            return null
        }

        // 2. Fallback to GoogleSignIn last signed-in account / GoogleAccountCredential
        val account = GoogleSignIn.getLastSignedInAccount(appContext)
        val activeEmail = ProfileManager.activeProfileEmail.value?.takeIf { it.isNotBlank() }
            ?: account?.email

        if (account != null || !activeEmail.isNullOrBlank()) {
            val googleAccount: Account? = account?.account ?: activeEmail?.let { Account(it, "com.google") }
            if (googleAccount != null) {
                Log.d(TAG, "Using GoogleAccountCredential for DriveWatchlistSync (email=${googleAccount.name}, byocActive=$byocActive)")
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

        Log.e(TAG, "Cannot sync watchlist: no Bearer token, GoogleSignIn account, or active BYOC session available (byocActive=$byocActive)")
        return null
    }

    companion object {
        private const val WATCHLIST_FILE = "clotube_watchlist.json"
        private const val CLOUD_PULL_COOLDOWN_MS = 5_000L
        private const val DEBOUNCE_DELAY_MS = 350L

        @Volatile
        private var instance: DriveWatchlistSync? = null

        @Volatile
        private var tokenProviderRef: (suspend () -> String)? = null

        fun getInstance(context: Context): DriveWatchlistSync {
            return instance ?: synchronized(this) {
                instance ?: DriveWatchlistSync(context.applicationContext).also { instance = it }
            }
        }

        fun setTokenProvider(provider: suspend () -> String) {
            this.tokenProviderRef = provider
        }
    }
}
