package com.clotube.app.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class AndroidTypedEntry(
    val type: String,
    val value: Any
)

/**
 * Volatile RAM active window (capped at MAX_ACTIVE_WINDOW = 50 with priority protection for
 * in-progress items) paired with a local persistent archive store (`watch_history_archive.json`)
 * and cross-device Google Drive V2 sync.
 */
object AndroidWatchHistoryManager {
    private const val TAG = "ClotubeSync"
    private const val ARCHIVE_DISK_FILE_NAME = "watch_history_archive.json"

    private val volatileEntries = ConcurrentHashMap<String, AndroidTypedEntry>()
    private val archivedWatchedIds = ConcurrentHashMap.newKeySet<String>()
    private val archivedItems = ConcurrentHashMap<String, HistoryItemEntityV2>()
    private val pendingDeletedFromArchiveIds = ConcurrentHashMap<String, Long>()
    private val archiveGeneration = AtomicLong(0L)
    private val lastUploadedArchiveGeneration = AtomicLong(0L)
    private val v3Items = ConcurrentHashMap<String, HistoryRecordV3>()
    private val clearedAtMs = AtomicLong(0L)
    private val lastIssuedTsMs = AtomicLong(0L)
    @Volatile
    private var localDeviceId: String = HistoryLedgerV3.generateDeviceId("a")

    private fun nextMutationTimestampMs(): Long {
        val base = maxOf(System.currentTimeMillis(), clearedAtMs.get() + 1L)
        return lastIssuedTsMs.updateAndGet { prev -> maxOf(base, prev + 1L) }
    }

    fun getLocalDeviceId(): String = localDeviceId

    fun getLedgerGeneration(): Long = getArchiveGeneration()

    fun isLedgerDirty(): Boolean = isArchiveDirty()

    fun markLedgerDirty(): Long = markArchiveDirty()

    fun markLedgerUploaded(context: Context?, uploadedGeneration: Long) {
        markArchiveUploaded(uploadedGeneration)
        if (context != null) {
            persistLedgerNow(context)
        }
    }

    fun snapshotLedgerV3(): HistoryLedgerPayloadV3 = synchronized(entriesLock) {
        val itemsCopy = HashMap<String, HistoryRecordV3>(v3Items)
        val cleared = clearedAtMs.get()
        val maxTs = itemsCopy.values.maxOfOrNull { HistoryLedgerV3.normalizeEpochMs(it.ts) } ?: 0L
        HistoryLedgerPayloadV3(
            v = HistoryLedgerV3.SCHEMA_VERSION,
            schema = HistoryLedgerV3.SCHEMA_NAME,
            updatedAt = maxOf(cleared, maxTs),
            clearedAt = cleared,
            items = itemsCopy
        )
    }

    private fun mirrorV3RecordToLegacyMapsLocked(id: String, record: HistoryRecordV3) {
        if (id.isBlank()) return
        if (record.del) {
            archivedWatchedIds.remove(id)
            archivedItems.remove(id)
            volatileEntries.keys.filter { it.startsWith("${id}_") }.forEach { volatileEntries.remove(it) }
            return
        }
        val ts = HistoryLedgerV3.normalizeEpochMs(record.ts)
        val dur = record.d.coerceAtLeast(0L)
        val pos = record.p.coerceAtLeast(0L)
        val isWatched = record.isWatchedEffective
        val frac = if (isWatched) 1.0f else if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f

        volatileEntries["${id}_title"] = AndroidTypedEntry("string", record.t)
        volatileEntries["${id}_pos"] = AndroidTypedEntry("long", pos)
        volatileEntries["${id}_dur"] = AndroidTypedEntry("long", dur)
        volatileEntries["${id}_fraction"] = AndroidTypedEntry("float", frac)
        volatileEntries["${id}_timestamp"] = AndroidTypedEntry("long", ts)
        volatileEntries["${id}_is_watched"] = AndroidTypedEntry("boolean", isWatched)
        volatileEntries["${id}_is_series"] = AndroidTypedEntry("boolean", record.isSeries)
        if (!record.sid.isNullOrBlank()) {
            volatileEntries["${id}_series_id"] = AndroidTypedEntry("string", record.sid)
        }
        if (record.st.isNotBlank()) {
            volatileEntries["${id}_series_title"] = AndroidTypedEntry("string", record.st)
        }
        if (record.sn > 0) volatileEntries["${id}_season_num"] = AndroidTypedEntry("int", record.sn)
        if (record.en > 0) volatileEntries["${id}_episode_num"] = AndroidTypedEntry("int", record.en)
        if (record.thumb.isNotBlank()) {
            volatileEntries["${id}_thumbnail_url"] = AndroidTypedEntry("string", record.thumb)
            volatileEntries["${id}_thumb"] = AndroidTypedEntry("string", record.thumb)
        }
        if (isWatched) {
            archivedWatchedIds.add(id)
        } else {
            archivedWatchedIds.remove(id)
        }
        archivedItems.remove(id)
    }

    private fun refreshSeriesResumeProjectionLocked(seriesId: String?) {
        if (seriesId.isNullOrBlank()) return
        val prefix = "series_resume_${seriesId}_"
        volatileEntries.keys.filter { it.startsWith(prefix) }.forEach { volatileEntries.remove(it) }
        val resolved = HistoryLedgerV3.resolveSeriesResume(v3Items, seriesId) ?: return
        val (epId, rec) = resolved
        val frac = if (rec.d > 0L) (rec.p.toFloat() / rec.d.toFloat()).coerceIn(0f, 1f) else 0f
        volatileEntries["${prefix}episode_id"] = AndroidTypedEntry("string", epId)
        volatileEntries["${prefix}season_num"] = AndroidTypedEntry("int", rec.sn.coerceAtLeast(1))
        volatileEntries["${prefix}episode_num"] = AndroidTypedEntry("int", rec.en.coerceAtLeast(1))
        volatileEntries["${prefix}pos_ms"] = AndroidTypedEntry("long", rec.p)
        volatileEntries["${prefix}dur_ms"] = AndroidTypedEntry("long", rec.d)
        volatileEntries["${prefix}fraction"] = AndroidTypedEntry("float", frac)
        volatileEntries["${prefix}timestamp"] = AndroidTypedEntry("long", HistoryLedgerV3.normalizeEpochMs(rec.ts))
        if (rec.t.isNotBlank()) volatileEntries["${prefix}episode_title"] = AndroidTypedEntry("string", rec.t)
        if (rec.st.isNotBlank()) volatileEntries["${prefix}series_title"] = AndroidTypedEntry("string", rec.st)
        if (rec.thumb.isNotBlank()) {
            volatileEntries["${prefix}thumbnail_url"] = AndroidTypedEntry("string", rec.thumb)
            volatileEntries["${prefix}thumb"] = AndroidTypedEntry("string", rec.thumb)
        }
    }

    private fun applyLedgerLocked(ledger: HistoryLedgerPayloadV3) {
        clearedAtMs.set(HistoryLedgerV3.normalizeEpochMs(ledger.clearedAt))
        v3Items.clear()
        volatileEntries.clear()
        archivedWatchedIds.clear()
        archivedItems.clear()

        val touchedSeriesIds = LinkedHashSet<String>()
        var maxTs = clearedAtMs.get()
        for ((id, rec) in ledger.items) {
            if (id.isBlank()) continue
            val normTs = HistoryLedgerV3.normalizeEpochMs(rec.ts)
            if (clearedAtMs.get() > 0L && normTs <= clearedAtMs.get()) continue
            val normalized = rec.copy(ts = normTs)
            v3Items[id] = normalized
            if (normTs > maxTs) maxTs = normTs
            mirrorV3RecordToLegacyMapsLocked(id, normalized)
            if (!normalized.del && !normalized.sid.isNullOrBlank()) {
                touchedSeriesIds.add(normalized.sid)
            }
        }
        for (sid in touchedSeriesIds) {
            refreshSeriesResumeProjectionLocked(sid)
        }
        if (maxTs > 0L) {
            volatileEntries["global_latest_timestamp"] = AndroidTypedEntry("long", maxTs)
            lastIssuedTsMs.updateAndGet { prev -> maxOf(prev, maxTs) }
        }
    }

    fun applyMergedLedgerV3(
        context: Context?,
        ledger: HistoryLedgerPayloadV3,
        markDirty: Boolean = false,
        persistNow: Boolean = true
    ) {
        synchronized(entriesLock) {
            applyLedgerLocked(ledger)
            if (markDirty) {
                markArchiveDirty()
            }
        }
        if (persistNow && context != null) {
            persistLedgerNow(context)
        }
        bumpRevision()
    }

    fun persistLedgerNow(context: Context) {
        val appCtx = context.applicationContext
        val currentEmail = resolveEmail(appCtx)
        val snapshot = snapshotLedgerV3()
        HistoryLedgerDiskStore.saveAtomic(
            context = appCtx,
            email = currentEmail,
            deviceId = localDeviceId,
            dirty = isLedgerDirty(),
            ledger = snapshot
        )
    }

    private fun syncTouchedEntriesIntoV3Locked(touchedIds: Set<String>) {
        if (touchedIds.isEmpty()) return
        val touchedSeriesIds = LinkedHashSet<String>()
        for (id in touchedIds) {
            if (id.isBlank() || id.startsWith("series_resume_") || id.startsWith("global_")) continue
            val hasKeys = volatileEntries.containsKey("${id}_timestamp") ||
                volatileEntries.containsKey("${id}_is_watched") ||
                volatileEntries.containsKey("${id}_pos")
            if (!hasKeys) continue

            val existing = v3Items[id]
            val title = (volatileEntries["${id}_title"]?.value as? String)?.ifBlank { null } ?: existing?.t.orEmpty()
            val pos = ((volatileEntries["${id}_pos"]?.value as? Number)?.toLong() ?: existing?.p ?: 0L).coerceAtLeast(0L)
            val dur = ((volatileEntries["${id}_dur"]?.value as? Number)?.toLong() ?: existing?.d ?: 0L).coerceAtLeast(0L)
            val frac = (volatileEntries["${id}_fraction"]?.value as? Number)?.toFloat()
                ?: if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
            val explicitWatched = volatileEntries["${id}_is_watched"]?.value as? Boolean
            val isWatched = explicitWatched ?: (frac >= 0.90f)
            val rawTs = HistoryLedgerV3.normalizeEpochMs(
                (volatileEntries["${id}_timestamp"]?.value as? Number)?.toLong() ?: 0L
            )
            val ts = maxOf(rawTs, nextMutationTimestampMs())
            val sid = (volatileEntries["${id}_series_id"]?.value as? String)?.ifBlank { null } ?: existing?.sid
            val st = (volatileEntries["${id}_series_title"]?.value as? String)?.ifBlank { null } ?: existing?.st.orEmpty()
            val sn = ((volatileEntries["${id}_season_num"]?.value as? Number)?.toInt() ?: existing?.sn ?: 0).coerceAtLeast(0)
            val en = ((volatileEntries["${id}_episode_num"]?.value as? Number)?.toInt() ?: existing?.en ?: 0).coerceAtLeast(0)
            val thumb = (volatileEntries["${id}_thumbnail_url"]?.value as? String)?.ifBlank { null }
                ?: (volatileEntries["${id}_thumb"]?.value as? String)?.ifBlank { null }
                ?: existing?.thumb.orEmpty()
            val pc = if (isWatched && (existing == null || !existing.isWatchedEffective)) {
                (existing?.pc ?: 0) + 1
            } else {
                existing?.pc ?: 0
            }
            val rec = HistoryRecordV3(
                p = pos,
                d = dur,
                w = isWatched,
                ts = ts,
                del = false,
                sid = sid,
                sn = sn,
                en = en,
                t = title,
                st = st,
                thumb = thumb,
                pc = pc,
                dev = localDeviceId
            )
            v3Items[id] = rec
            if (isWatched) {
                archivedWatchedIds.add(id)
            } else {
                archivedWatchedIds.remove(id)
            }
            archivedItems.remove(id)
            existing?.sid?.takeIf { it.isNotBlank() }?.let { touchedSeriesIds.add(it) }
            sid?.takeIf { it.isNotBlank() }?.let { touchedSeriesIds.add(it) }
        }
        for (sid in touchedSeriesIds) {
            refreshSeriesResumeProjectionLocked(sid)
        }
    }

    fun clearAllHistoryWithWatermark(context: Context): Long {
        val now = nextMutationTimestampMs()
        synchronized(entriesLock) {
            v3Items.clear()
            clearedAtMs.set(now)
            volatileEntries.clear()
            archivedWatchedIds.clear()
            archivedItems.clear()
            pendingDeletedFromArchiveIds.clear()
            volatileEntries["global_latest_timestamp"] = AndroidTypedEntry("long", now)
            markArchiveDirty()
        }
        persistLedgerNow(context)
        bumpRevision()
        return now
    }

    private val entriesLock = Any()
    private val archiveDiskLock = Any()
    @Volatile
    private var archiveLoaded = false
    @Volatile
    private var loadedArchiveProfileKey: String? = null

    private val _stateRevision = MutableStateFlow(0L)
    val stateRevision: StateFlow<Long> = _stateRevision.asStateFlow()

    private val _localMutationClearedInProgressRevision = MutableStateFlow(0L)
    val localMutationClearedInProgressRevision: StateFlow<Long> = _localMutationClearedInProgressRevision.asStateFlow()

    private fun bumpRevision() {
        val now = System.currentTimeMillis()
        _stateRevision.value = maxOf(_stateRevision.value + 1L, now)
    }

    fun notifyLocalInProgressCleared() {
        _localMutationClearedInProgressRevision.value = maxOf(_localMutationClearedInProgressRevision.value + 1L, System.nanoTime())
    }

    fun getArchiveGeneration(): Long = archiveGeneration.get()

    fun isArchiveDirty(): Boolean = archiveGeneration.get() > lastUploadedArchiveGeneration.get()

    fun markArchiveDirty(): Long = archiveGeneration.incrementAndGet()

    /**
     * Kept for backwards compatibility — intentionally non-destructive so failed or cancelled
     * uploads never clear the dirty flag before Drive confirms the archive write.
     */
    fun consumePendingArchiveSync(): Boolean = isArchiveDirty()

    fun markPendingArchiveSync() {
        markArchiveDirty()
    }

    fun recordPendingArchiveDelete(mediaId: String) {
        if (mediaId.isBlank()) return
        val gen = markArchiveDirty()
        pendingDeletedFromArchiveIds[mediaId] = gen
    }

    fun clearPendingArchiveDelete(mediaId: String) {
        if (mediaId.isBlank()) return
        pendingDeletedFromArchiveIds.remove(mediaId)
    }

    fun snapshotPendingArchiveDeletes(): Map<String, Long> = HashMap(pendingDeletedFromArchiveIds)

    fun snapshotPendingDeletedFromArchiveIds(): Set<String> = HashSet(pendingDeletedFromArchiveIds.keys)

    fun markArchiveUploaded(uploadedGeneration: Long, acknowledgedDeletes: Map<String, Long> = emptyMap()) {
        lastUploadedArchiveGeneration.updateAndGet { current -> maxOf(current, uploadedGeneration) }
        for ((id, gen) in acknowledgedDeletes) {
            pendingDeletedFromArchiveIds.remove(id, gen)
        }
    }

    fun clearPendingDeletedFromArchiveIds(ids: Collection<String>) {
        if (ids.isNotEmpty()) {
            ids.forEach { pendingDeletedFromArchiveIds.remove(it) }
        }
    }

    private fun resolveEmail(context: Context, email: String? = null): String? {
        if (email != null) return email
        ProfileManager.ensureLoadedSync(context.applicationContext)
        return ProfileManager.activeProfileEmail.value
    }

    private fun migrateLegacyRootArchiveIfNeeded(appCtx: Context, targetFile: File) {
        val legacyFile = File(appCtx.filesDir, ARCHIVE_DISK_FILE_NAME)
        val legacyTmpFile = File(appCtx.filesDir, "$ARCHIVE_DISK_FILE_NAME.tmp")
        if (!legacyFile.exists() && !legacyTmpFile.exists()) return

        synchronized(archiveDiskLock) {
            try {
                if (legacyFile.exists()) {
                    if (legacyFile.length() > 0L && !targetFile.exists()) {
                        targetFile.parentFile?.mkdirs()
                        val tmpTarget = File(targetFile.parentFile, "$ARCHIVE_DISK_FILE_NAME.migrate.tmp")
                        legacyFile.copyTo(tmpTarget, overwrite = true)
                        if (!tmpTarget.renameTo(targetFile)) {
                            tmpTarget.copyTo(targetFile, overwrite = true)
                            tmpTarget.delete()
                        }
                    }
                    legacyFile.delete()
                }
                if (legacyTmpFile.exists()) {
                    legacyTmpFile.delete()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed migrating legacy root watch history archive: ${e.message}")
            }
        }
    }

    fun getArchiveFile(context: Context, email: String? = null): File {
        val appCtx = context.applicationContext
        val resolvedEmail = resolveEmail(appCtx, email)
        val profileKey = ProfileManager.sanitizeEmail(resolvedEmail)
        val targetFile = File(ProfileManager.getProfileDir(appCtx, resolvedEmail), ARCHIVE_DISK_FILE_NAME)
        if (resolvedEmail != null && profileKey != "default") {
            migrateLegacyRootArchiveIfNeeded(appCtx, targetFile)
        }
        return targetFile
    }

    fun ensureArchiveLoaded(context: Context) {
        val appCtx = context.applicationContext
        val initialKey = ProfileManager.sanitizeEmail(resolveEmail(appCtx))
        if (archiveLoaded && loadedArchiveProfileKey == initialKey) return
        synchronized(archiveDiskLock) {
            val currentEmail = resolveEmail(appCtx)
            val currentProfileKey = ProfileManager.sanitizeEmail(currentEmail)
            if (archiveLoaded && loadedArchiveProfileKey == currentProfileKey) return
            if (loadedArchiveProfileKey != currentProfileKey) {
                archivedItems.clear()
                archivedWatchedIds.clear()
                archiveLoaded = false
            }
            try {
                val envelope = HistoryLedgerDiskStore.load(appCtx, currentEmail)
                if (envelope != null) {
                    localDeviceId = envelope.deviceId
                    synchronized(entriesLock) {
                        applyLedgerLocked(envelope.ledger)
                        if (envelope.dirty) {
                            val dirtyGen = archiveGeneration.incrementAndGet()
                            lastUploadedArchiveGeneration.set(dirtyGen - 1L)
                        } else {
                            lastUploadedArchiveGeneration.set(archiveGeneration.get())
                        }
                    }
                    return
                }

                // One-time migration from legacy local watch_history_archive.json into history_v3_ledger.json
                val file = getArchiveFile(appCtx, currentEmail)
                if (file.exists() && file.length() > 0L) {
                    val raw = file.readText(Charsets.UTF_8)
                    val parsed = ArchivePayloadV2.fromJsonString(raw)
                    val migrated = HistoryLedgerV3.fromV2Sources(
                        activePayload = null,
                        archivePayload = parsed,
                        fallbackDeviceId = localDeviceId
                    )
                    synchronized(entriesLock) {
                        applyLedgerLocked(migrated)
                    }
                    persistLedgerNow(appCtx)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed loading local watch history ledger/archive: ${e.message}")
            } finally {
                loadedArchiveProfileKey = currentProfileKey
                archiveLoaded = true
            }
        }
    }

    fun reloadProfileArchive(context: Context) {
        val appCtx = context.applicationContext
        synchronized(entriesLock) {
            volatileEntries.clear()
            pendingDeletedFromArchiveIds.clear()
            archiveGeneration.set(0L)
            lastUploadedArchiveGeneration.set(0L)
            synchronized(archiveDiskLock) {
                archivedWatchedIds.clear()
                archivedItems.clear()
                archiveLoaded = false
                loadedArchiveProfileKey = null
            }
        }
        ensureArchiveLoaded(appCtx)
        bumpRevision()
    }

    fun persistArchiveToDisk(context: Context) {
        val appCtx = context.applicationContext
        synchronized(archiveDiskLock) {
            try {
                val currentEmail = resolveEmail(appCtx)
                val targetFile = getArchiveFile(appCtx, currentEmail)
                val parent = targetFile.parentFile
                if (parent != null && !parent.exists()) {
                    parent.mkdirs()
                }
                val maxItemTs = archivedItems.values.maxOfOrNull { it.timestamp } ?: 0L
                val payload = ArchivePayloadV2(
                    version = 2,
                    updatedAt = maxItemTs,
                    watchedIds = archivedWatchedIds.toList(),
                    items = archivedItems.values.toList(),
                    latestItemTimestampMs = maxItemTs
                ).toJsonString()
                val tempFile = File(parent, "$ARCHIVE_DISK_FILE_NAME.tmp")
                tempFile.writeText(payload, Charsets.UTF_8)
                if (!tempFile.renameTo(targetFile)) {
                    if (targetFile.exists()) targetFile.delete()
                    if (!tempFile.renameTo(targetFile)) {
                        targetFile.writeText(payload, Charsets.UTF_8)
                        tempFile.delete()
                    }
                }
                loadedArchiveProfileKey = ProfileManager.sanitizeEmail(currentEmail)
                archiveLoaded = true
            } catch (e: Exception) {
                Log.e(TAG, "Failed persisting watch history archive to disk: ${e.message}", e)
            }
        }
    }

    fun snapshotArchivedItems(): Map<String, HistoryItemEntityV2> = HashMap(archivedItems)

    fun getArchivedItem(fileId: String): HistoryItemEntityV2? {
        if (fileId.isBlank()) return null
        return archivedItems[fileId]
    }

    fun upsertArchivedItems(
        context: Context?,
        items: Collection<HistoryItemEntityV2>,
        extraWatchedIds: Collection<String> = emptyList()
    ) {
        var changed = false
        for (item in items) {
            if (item.id.isBlank()) continue
            val existing = archivedItems[item.id]
            if (existing == null || item.timestamp >= existing.timestamp) {
                archivedItems[item.id] = item
                changed = true
            }
            if (item.isWatched || item.progressFraction >= 0.90f) {
                if (archivedWatchedIds.add(item.id)) changed = true
                pendingDeletedFromArchiveIds.remove(item.id)
            } else if (item.isInProgressForProtection) {
                if (archivedWatchedIds.remove(item.id)) changed = true
            }
        }
        for (wid in extraWatchedIds) {
            if (wid.isNotBlank() && archivedItems[wid]?.isInProgressForProtection != true) {
                if (archivedWatchedIds.add(wid)) changed = true
                pendingDeletedFromArchiveIds.remove(wid)
            }
        }
        if (changed) {
            markArchiveDirty()
            if (context != null) {
                persistArchiveToDisk(context)
            }
        }
    }

    fun replaceArchiveFromCloud(
        context: Context?,
        items: Collection<HistoryItemEntityV2>,
        watchedIds: Collection<String>
    ) {
        archivedItems.clear()
        archivedWatchedIds.clear()
        items.forEach { entity ->
            if (entity.id.isNotBlank()) {
                val existing = archivedItems[entity.id]
                if (existing == null || entity.timestamp >= existing.timestamp) {
                    archivedItems[entity.id] = entity
                }
                if (entity.isWatched || entity.progressFraction >= 0.90f) {
                    archivedWatchedIds.add(entity.id)
                }
            }
        }
        watchedIds.forEach { wid ->
            if (wid.isNotBlank() && archivedItems[wid]?.isInProgressForProtection != true) {
                archivedWatchedIds.add(wid)
            }
        }
        if (context != null) {
            persistArchiveToDisk(context)
        }
    }

    private fun writeEntityIntoTypedMap(
        target: MutableMap<String, AndroidTypedEntry?>,
        entity: HistoryItemEntityV2
    ) {
        val id = entity.id.trim()
        if (id.isBlank()) return
        val frac = if (entity.isWatched) 1.0f else entity.progressFraction
        target["${id}_title"] = AndroidTypedEntry("string", entity.title)
        target["${id}_pos"] = AndroidTypedEntry("long", entity.positionMs)
        target["${id}_dur"] = AndroidTypedEntry("long", entity.durationMs)
        target["${id}_fraction"] = AndroidTypedEntry("float", frac)
        target["${id}_timestamp"] = AndroidTypedEntry("long", entity.timestamp)
        target["${id}_is_watched"] = AndroidTypedEntry("boolean", entity.isWatched)
        target["${id}_is_series"] = AndroidTypedEntry("boolean", entity.isSeries)
        if (!entity.seriesId.isNullOrBlank()) {
            target["${id}_series_id"] = AndroidTypedEntry("string", entity.seriesId)
        }
        if (!entity.seriesTitle.isNullOrBlank()) {
            target["${id}_series_title"] = AndroidTypedEntry("string", entity.seriesTitle)
        }
        if (entity.seasonNumber != null && entity.seasonNumber > 0) {
            target["${id}_season_num"] = AndroidTypedEntry("int", entity.seasonNumber)
        }
        if (entity.episodeNumber != null && entity.episodeNumber > 0) {
            target["${id}_episode_num"] = AndroidTypedEntry("int", entity.episodeNumber)
        }
        if (!entity.thumbnailUrl.isNullOrBlank()) {
            target["${id}_thumbnail_url"] = AndroidTypedEntry("string", entity.thumbnailUrl)
            target["${id}_thumb"] = AndroidTypedEntry("string", entity.thumbnailUrl)
        }
    }

    private fun removeSeriesResumeKeys(
        target: MutableMap<String, AndroidTypedEntry?>,
        seriesId: String
    ) {
        val prefix = "series_resume_${seriesId}_"
        target.keys.filter { it.startsWith(prefix) }.forEach { target.remove(it) }
    }

    private fun enforceActiveWindowLimitLocked(@Suppress("UNUSED_PARAMETER") context: Context?): Boolean {
        // Phase 2 V3: No 50-item active-window eviction. All items stay permanently in v3Items & RAM.
        return false
    }

    fun enforceActiveWindowLimit(context: Context? = null): Boolean {
        val overflowed = synchronized(entriesLock) {
            enforceActiveWindowLimitLocked(context)
        }
        if (overflowed) {
            bumpRevision()
        }
        return overflowed
    }

    /**
     * Checks if `series_resume_${seriesId}_episode_id` points to [watchedEpisodeId].
     * If so, re-points to the highest-timestamp unwatched in-progress episode in the same series
     * across active & archived entries, or deletes all `series_resume_${seriesId}_*` keys if none remain.
     */
    fun cleanupSeriesResumePointerIfNeeded(
        seriesId: String?,
        watchedEpisodeId: String,
        context: Context? = null
    ): Boolean {
        if (seriesId.isNullOrBlank() || watchedEpisodeId.isBlank()) return false
        var modified = false
        var archiveTouched = false

        synchronized(entriesLock) {
            val p = "series_resume_${seriesId}"
            val currentResumeEpId = (volatileEntries["${p}_episode_id"]?.value as? String)?.trim()
            if (currentResumeEpId != watchedEpisodeId) {
                return@synchronized
            }

            val activeItems = WatchHistoryPayloadV2.fromTypedEntries(volatileEntries).active
            val activeIds = activeItems.map { it.id }.toSet()
            val candidateFromActive = activeItems
                .filter { item ->
                    item.seriesId == seriesId &&
                        item.id != watchedEpisodeId &&
                        !item.isWatched &&
                        item.positionMs >= 2000L &&
                        item.progressFraction < 0.90f &&
                        item.id !in archivedWatchedIds
                }
                .maxByOrNull { it.timestamp }

            val candidateFromArchive = archivedItems.values
                .filter { item ->
                    item.seriesId == seriesId &&
                        item.id != watchedEpisodeId &&
                        item.id !in activeIds &&
                        !item.isWatched &&
                        item.positionMs >= 2000L &&
                        item.progressFraction < 0.90f &&
                        item.id !in archivedWatchedIds
                }
                .maxByOrNull { it.timestamp }

            val bestCandidate = when {
                candidateFromActive != null && candidateFromArchive != null ->
                    if (candidateFromActive.timestamp >= candidateFromArchive.timestamp) candidateFromActive else candidateFromArchive
                else -> candidateFromActive ?: candidateFromArchive
            }

            if (bestCandidate != null) {
                if (bestCandidate.id !in activeIds) {
                    val tempMap = HashMap<String, AndroidTypedEntry?>(volatileEntries)
                    writeEntityIntoTypedMap(tempMap, bestCandidate)
                    tempMap.forEach { (k, v) -> if (v != null) volatileEntries[k] = v }
                    if (archivedItems.remove(bestCandidate.id) != null) {
                        archiveTouched = true
                    }
                    archivedWatchedIds.remove(bestCandidate.id)
                }

                val existingSeriesTitle = (volatileEntries["${p}_series_title"]?.value as? String)?.ifBlank { null }
                    ?: bestCandidate.seriesTitle
                val existingThumb = bestCandidate.thumbnailUrl
                    ?: (volatileEntries["${bestCandidate.id}_thumbnail_url"]?.value as? String)
                    ?: (volatileEntries["${bestCandidate.id}_thumb"]?.value as? String)
                    ?: (volatileEntries["${p}_thumbnail_url"]?.value as? String)
                    ?: (volatileEntries["${p}_thumb"]?.value as? String)

                volatileEntries["${p}_episode_id"] = AndroidTypedEntry("string", bestCandidate.id)
                if (bestCandidate.title.isNotBlank()) {
                    volatileEntries["${p}_episode_title"] = AndroidTypedEntry("string", bestCandidate.title)
                }
                if (bestCandidate.seasonNumber != null && bestCandidate.seasonNumber > 0) {
                    volatileEntries["${p}_season_num"] = AndroidTypedEntry("int", bestCandidate.seasonNumber)
                }
                if (bestCandidate.episodeNumber != null && bestCandidate.episodeNumber > 0) {
                    volatileEntries["${p}_episode_num"] = AndroidTypedEntry("int", bestCandidate.episodeNumber)
                }
                volatileEntries["${p}_pos_ms"] = AndroidTypedEntry("long", bestCandidate.positionMs)
                volatileEntries["${p}_dur_ms"] = AndroidTypedEntry("long", bestCandidate.durationMs)
                volatileEntries["${p}_fraction"] = AndroidTypedEntry("float", bestCandidate.progressFraction)
                volatileEntries["${p}_timestamp"] = AndroidTypedEntry("long", bestCandidate.timestamp)
                if (!existingSeriesTitle.isNullOrBlank()) {
                    volatileEntries["${p}_series_title"] = AndroidTypedEntry("string", existingSeriesTitle)
                }
                if (!existingThumb.isNullOrBlank()) {
                    volatileEntries["${p}_thumbnail_url"] = AndroidTypedEntry("string", existingThumb)
                    volatileEntries["${p}_thumb"] = AndroidTypedEntry("string", existingThumb)
                }
                modified = true
            } else {
                val keysToDelete = volatileEntries.keys.filter { it.startsWith("${p}_") }
                if (keysToDelete.isNotEmpty()) {
                    keysToDelete.forEach { volatileEntries.remove(it) }
                    modified = true
                }
            }
        }

        if (archiveTouched) {
            markArchiveDirty()
            if (context != null) {
                persistArchiveToDisk(context)
            }
        }
        if (modified) {
            bumpRevision()
        }
        return modified
    }

    fun getLatestTimestampMs(): Long {
        var maxTs = WatchHistoryPayloadV2.normalizeTimestampMs(
            (volatileEntries["global_latest_timestamp"]?.value as? Number)?.toLong() ?: 0L
        )
        for ((key, entry) in volatileEntries) {
            if (key.endsWith("_timestamp")) {
                val ts = WatchHistoryPayloadV2.normalizeTimestampMs((entry.value as? Number)?.toLong() ?: 0L)
                if (ts > maxTs) maxTs = ts
            }
        }
        return maxTs
    }

    /**
     * Re-seeds a newer local Continue Watching snapshot into volatile RAM without wiping
     * historical watchedIds or other series entries. Returns true if an archived ID was removed.
     */
    fun seedSnapshotEntryIfNewer(
        item: com.clotube.app.viewmodel.ContinueWatchingDisplayData,
        updatedAt: Long
    ): Boolean {
        val id = item.mediaId.trim()
        if (id.isBlank()) return false
        val normalizedTs = WatchHistoryPayloadV2.normalizeTimestampMs(updatedAt)
        val existingTs = WatchHistoryPayloadV2.normalizeTimestampMs(
            (volatileEntries["${id}_timestamp"]?.value as? Number)?.toLong() ?: 0L
        )
        val existingWatched = volatileEntries["${id}_is_watched"]?.value as? Boolean
        val needsReseed = !volatileEntries.containsKey("${id}_timestamp") ||
            existingTs < normalizedTs ||
            existingWatched == true
        if (!needsReseed) return false

        val wasArchived = archivedWatchedIds.remove(id) || (archivedItems.remove(id) != null)
        if (wasArchived) markArchiveDirty()
        clearPendingArchiveDelete(id)
        val safeTitle = if (item.isSeries) {
            item.episodeTitle.ifBlank { item.displayTitle }
        } else {
            item.displayHeader.ifBlank { item.displayTitle }
        }
        val safeFraction = if (item.durationMs > 0L) {
            (item.currentPositionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            item.progressFraction.coerceIn(0f, 1f)
        }
        val cleanThumb = item.displayThumbnailUrl.trim()
            .takeIf { it.isNotBlank() && !com.clotube.app.data.metadata.OnlineMetadataResolver.isDriveVideoFrameUrl(it) }

        updateEntries {
            this["${id}_title"] = AndroidTypedEntry("string", safeTitle)
            this["${id}_pos"] = AndroidTypedEntry("long", item.currentPositionMs)
            this["${id}_dur"] = AndroidTypedEntry("long", item.durationMs)
            this["${id}_fraction"] = AndroidTypedEntry("float", safeFraction)
            this["${id}_timestamp"] = AndroidTypedEntry("long", normalizedTs)
            this["${id}_is_watched"] = AndroidTypedEntry("boolean", false)
            this["${id}_is_series"] = AndroidTypedEntry("boolean", item.isSeries)

            if (cleanThumb != null) {
                this["${id}_thumbnail_url"] = AndroidTypedEntry("string", cleanThumb)
                this["${id}_thumb"] = AndroidTypedEntry("string", cleanThumb)
            }

            if (item.isSeries) {
                val sId = item.seriesId?.trim()?.ifBlank { null }
                if (sId != null) {
                    this["${id}_series_id"] = AndroidTypedEntry("string", sId)
                }
                val sTitle = item.seriesTitle.ifBlank { item.displayHeader }
                if (sTitle.isNotBlank()) {
                    this["${id}_series_title"] = AndroidTypedEntry("string", sTitle)
                }
                if (item.seasonNumber > 0) {
                    this["${id}_season_num"] = AndroidTypedEntry("int", item.seasonNumber)
                }
                if (item.episodeNumber > 0) {
                    this["${id}_episode_num"] = AndroidTypedEntry("int", item.episodeNumber)
                }
                if (sId != null) {
                    val p = "series_resume_$sId"
                    val existingResumeTs = WatchHistoryPayloadV2.normalizeTimestampMs(
                        (this["${p}_timestamp"]?.value as? Number)?.toLong() ?: 0L
                    )
                    if (normalizedTs >= existingResumeTs) {
                        this["${p}_episode_id"] = AndroidTypedEntry("string", id)
                        this["${p}_episode_title"] = AndroidTypedEntry("string", safeTitle)
                        if (item.seasonNumber > 0) this["${p}_season_num"] = AndroidTypedEntry("int", item.seasonNumber)
                        if (item.episodeNumber > 0) this["${p}_episode_num"] = AndroidTypedEntry("int", item.episodeNumber)
                        this["${p}_pos_ms"] = AndroidTypedEntry("long", item.currentPositionMs)
                        this["${p}_dur_ms"] = AndroidTypedEntry("long", item.durationMs)
                        this["${p}_fraction"] = AndroidTypedEntry("float", safeFraction)
                        this["${p}_timestamp"] = AndroidTypedEntry("long", normalizedTs)
                        if (sTitle.isNotBlank()) this["${p}_series_title"] = AndroidTypedEntry("string", sTitle)
                        if (cleanThumb != null) {
                            this["${p}_thumbnail_url"] = AndroidTypedEntry("string", cleanThumb)
                            this["${p}_thumb"] = AndroidTypedEntry("string", cleanThumb)
                        }
                    }
                }
            }
        }
        return wasArchived
    }

    /**
     * Cleans up profile-scoped watch history archive files, legacy watch history JSON files,
     * and DataStore protobufs so stale cached history can never resurrect or conflict with Google Drive.
     * Intentionally preserves local_recent_searches.json, clotube_watchlist.json,
     * cw_hero_snapshot.json, and cw_shelf_snapshot.json.
     */
    fun purgeAllLocalDiskCaches(context: Context) {
        try {
            val appCtx = context.applicationContext
            val preservedFiles = setOf(
                "local_recent_searches.json",
                "clotube_watchlist.json",
                "cw_hero_snapshot.json",
                "cw_shelf_snapshot.json",
                HistoryLedgerV3.LOCAL_FILE_NAME,
                "${HistoryLedgerV3.LOCAL_FILE_NAME}.tmp"
            )
            val targetDeleteFiles = setOf(
                "clotube_watch_history.json",
                "clotube_active_sync.json",
                "clotube_archive.json",
                "clotube_history.json",
                ARCHIVE_DISK_FILE_NAME,
                "$ARCHIVE_DISK_FILE_NAME.tmp"
            )

            val legacyRootArchive = File(appCtx.filesDir, ARCHIVE_DISK_FILE_NAME)
            if (legacyRootArchive.exists()) legacyRootArchive.delete()
            val legacyRootArchiveTmp = File(appCtx.filesDir, "$ARCHIVE_DISK_FILE_NAME.tmp")
            if (legacyRootArchiveTmp.exists()) legacyRootArchiveTmp.delete()

            val profilesDir = File(appCtx.filesDir, "profiles")
            if (profilesDir.exists() && profilesDir.isDirectory) {
                profilesDir.walkTopDown().forEach { file ->
                    if (file.isFile &&
                        file.name !in preservedFiles &&
                        file.name in targetDeleteFiles
                    ) {
                        file.delete()
                    }
                }
            }

            val datastoreDir = File(appCtx.filesDir, "datastore")
            if (datastoreDir.exists() && datastoreDir.isDirectory) {
                datastoreDir.listFiles()?.forEach { file ->
                    if (file.name.startsWith("clotube_playback_history")) {
                        file.delete()
                    }
                }
            }
            synchronized(archiveDiskLock) {
                archiveLoaded = false
                loadedArchiveProfileKey = null
            }
            Log.i(TAG, "Purged profile-scoped archive & legacy local watch history disk caches (preserved searches, watchlist & snapshots)")
        } catch (e: Exception) {
            Log.w(TAG, "Failed purging legacy local history files: ${e.message}")
        }
    }

    const val KEY_SUFFIX_THUMBNAIL_URL = "_thumbnail_url"
    const val KEY_SUFFIX_THUMB = "_thumb"
    const val KEY_SUFFIX_TITLE = "_title"
    const val KEY_SUFFIX_TIMESTAMP = "_timestamp"

    fun thumbnailKey(fileId: String): String = "${fileId}$KEY_SUFFIX_THUMBNAIL_URL"
    fun legacyThumbKey(fileId: String): String = "${fileId}$KEY_SUFFIX_THUMB"
    fun titleKey(fileId: String): String = "${fileId}$KEY_SUFFIX_TITLE"
    fun timestampKey(fileId: String): String = "${fileId}$KEY_SUFFIX_TIMESTAMP"

    fun getThumbnailUrl(fileId: String): String? {
        if (fileId.isBlank()) return null
        return (volatileEntries["${fileId}_thumbnail_url"]?.value as? String)?.takeIf { it.isNotBlank() }
            ?: (volatileEntries["${fileId}_thumb"]?.value as? String)?.takeIf { it.isNotBlank() }
    }

    fun saveThumbnailUrl(fileId: String, thumbnailUrl: String) {
        if (fileId.isBlank() || thumbnailUrl.isBlank()) return
        val existing = getThumbnailUrl(fileId)
        val isNewDriveUrl = com.clotube.app.data.metadata.OnlineMetadataResolver.isDriveVideoFrameUrl(thumbnailUrl)
        val isExistingDriveUrl = existing != null && com.clotube.app.data.metadata.OnlineMetadataResolver.isDriveVideoFrameUrl(existing)
        if (isNewDriveUrl && existing != null && !isExistingDriveUrl) {
            return
        }
        updateEntries {
            this["${fileId}_thumbnail_url"] = AndroidTypedEntry("string", thumbnailUrl)
            this["${fileId}_thumb"] = AndroidTypedEntry("string", thumbnailUrl)
        }
    }

    fun snapshotEntries(): Map<String, AndroidTypedEntry> = HashMap(volatileEntries)

    fun snapshotArchivedIds(): Set<String> = HashSet(archivedWatchedIds)

    fun replaceAllFromDrive(
        activeEntries: Map<String, AndroidTypedEntry>,
        archiveIds: Set<String>,
        archivedItemList: Collection<HistoryItemEntityV2> = emptyList(),
        context: Context? = null
    ) {
        synchronized(entriesLock) {
            volatileEntries.clear()
            volatileEntries.putAll(activeEntries)

            archivedWatchedIds.clear()
            archivedWatchedIds.addAll(archiveIds)

            archivedItems.clear()
            archivedItemList.forEach { entity ->
                if (entity.id.isNotBlank()) {
                    val existing = archivedItems[entity.id]
                    if (existing == null || entity.timestamp >= existing.timestamp) {
                        archivedItems[entity.id] = entity
                    }
                    if (entity.isWatched || entity.progressFraction >= 0.90f) {
                        archivedWatchedIds.add(entity.id)
                    } else if (entity.isInProgressForProtection) {
                        archivedWatchedIds.remove(entity.id)
                    }
                }
            }
            enforceActiveWindowLimitLocked(context)
        }

        if (context != null) {
            persistArchiveToDisk(context)
        }
        bumpRevision()
    }

    fun updateEntries(
        context: Context? = null,
        mutations: MutableMap<String, AndroidTypedEntry?>.() -> Unit
    ): Boolean {
        synchronized(entriesLock) {
            val working = HashMap<String, AndroidTypedEntry?>(volatileEntries)
            working.mutations()
            val touchedIds = LinkedHashSet<String>()
            val suffixes = listOf(
                "_title", "_pos", "_dur", "_fraction", "_timestamp",
                "_is_watched", "_is_series", "_series_id", "_series_title",
                "_season_num", "_episode_num", "_thumbnail_url", "_thumb"
            )
            for (k in working.keys) {
                if (k.startsWith("series_resume_") || k.startsWith("global_")) continue
                if (working[k] != volatileEntries[k]) {
                    val suffix = suffixes.firstOrNull { k.endsWith(it) } ?: continue
                    touchedIds.add(k.removeSuffix(suffix))
                }
            }
            volatileEntries.clear()
            working.forEach { (k, v) ->
                if (v != null) volatileEntries[k] = v
            }
            if (touchedIds.isNotEmpty()) {
                syncTouchedEntriesIntoV3Locked(touchedIds)
                markArchiveDirty()
            }
        }
        if (context != null) {
            persistLedgerNow(context)
        }
        bumpRevision()
        return false
    }

    fun clearInMemory(context: Context? = null) {
        synchronized(entriesLock) {
            v3Items.clear()
            clearedAtMs.set(0L)
            volatileEntries.clear()
            archivedWatchedIds.clear()
            archivedItems.clear()
            pendingDeletedFromArchiveIds.clear()
            archiveGeneration.set(0L)
            lastUploadedArchiveGeneration.set(0L)
        }
        if (context != null) {
            synchronized(archiveDiskLock) {
                archiveLoaded = false
                loadedArchiveProfileKey = null
            }
        }
        bumpRevision()
    }

    // Backwards-compatible RAM-only overloads for existing callers
    fun loadLocalSync(
        @Suppress("UNUSED_PARAMETER") context: Context? = null,
        @Suppress("UNUSED_PARAMETER") email: String = ""
    ): MutableMap<String, AndroidTypedEntry> = HashMap(volatileEntries)

    fun clearLocal(
        context: Context? = null,
        @Suppress("UNUSED_PARAMETER") email: String = ""
    ) {
        clearInMemory(context)
    }

    fun isEpisodeWatched(fileId: String): Boolean {
        if (fileId.isBlank()) return false
        val explicit = volatileEntries["${fileId}_is_watched"]?.value as? Boolean
        if (explicit != null) return explicit
        val archivedEntity = archivedItems[fileId]
        if (archivedEntity != null) {
            if (archivedEntity.isWatched || archivedEntity.progressFraction >= 0.90f) return true
            if (archivedEntity.isInProgressForProtection) return false
        }
        if (archivedWatchedIds.contains(fileId)) return true
        val fraction = (volatileEntries["${fileId}_fraction"]?.value as? Number)?.toFloat() ?: 0f
        return fraction >= 0.90f
    }

    fun isEpisodeWatched(
        @Suppress("UNUSED_PARAMETER") context: Context,
        @Suppress("UNUSED_PARAMETER") email: String,
        fileId: String
    ): Boolean = isEpisodeWatched(fileId)

    fun getWatchedEpisodeIds(): Set<String> {
        val watched = HashSet(archivedWatchedIds)
        for ((id, item) in archivedItems) {
            if (item.isWatched || item.progressFraction >= 0.90f) {
                watched.add(id)
            } else if (item.isInProgressForProtection) {
                watched.remove(id)
            }
        }
        for ((key, entry) in volatileEntries) {
            if (key.endsWith("_is_watched")) {
                val id = key.removeSuffix("_is_watched")
                if ((entry.value as? Boolean) == true) {
                    watched.add(id)
                } else {
                    watched.remove(id)
                }
            } else if (key.endsWith("_fraction")) {
                val id = key.removeSuffix("_fraction")
                val explicit = volatileEntries["${id}_is_watched"]?.value as? Boolean
                val frac = (entry.value as? Number)?.toFloat() ?: 0f
                if (explicit == null && frac >= 0.90f) {
                    watched.add(id)
                }
            }
        }
        return watched
    }

    fun getWatchedEpisodeIds(
        @Suppress("UNUSED_PARAMETER") context: Context,
        @Suppress("UNUSED_PARAMETER") email: String = ""
    ): Set<String> = getWatchedEpisodeIds()

    fun setEpisodeWatched(
        context: Context,
        fileId: String,
        isWatched: Boolean,
        title: String = "",
        durationMs: Long = 0L,
        isSeries: Boolean = false,
        seriesId: String? = null,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0
    ) {
        if (fileId.isBlank()) return
        val now = System.currentTimeMillis()
        ensureArchiveLoaded(context)
        val removedWatchedId = archivedWatchedIds.remove(fileId)
        val removedArchivedItem = archivedItems.remove(fileId) != null
        val wasArchived = removedWatchedId || removedArchivedItem
        if (!isWatched) {
            recordPendingArchiveDelete(fileId)
            if (wasArchived) {
                persistArchiveToDisk(context)
            }
        } else {
            clearPendingArchiveDelete(fileId)
            markArchiveDirty()
        }

        val overflowFromUpdate = updateEntries(context) {
            this["${fileId}_is_watched"] = AndroidTypedEntry("boolean", isWatched)
            this["${fileId}_timestamp"] = AndroidTypedEntry("long", now)
            if (title.isNotBlank()) {
                this["${fileId}_title"] = AndroidTypedEntry("string", title)
            }
            if (isWatched) {
                if (durationMs > 0L) {
                    this["${fileId}_pos"] = AndroidTypedEntry("long", durationMs)
                    this["${fileId}_dur"] = AndroidTypedEntry("long", durationMs)
                }
                this["${fileId}_fraction"] = AndroidTypedEntry("float", 1.0f)
            } else {
                this["${fileId}_pos"] = AndroidTypedEntry("long", 0L)
                this["${fileId}_fraction"] = AndroidTypedEntry("float", 0.0f)
            }
            if (isSeries && !seriesId.isNullOrBlank()) {
                this["${fileId}_is_series"] = AndroidTypedEntry("boolean", true)
                this["${fileId}_series_id"] = AndroidTypedEntry("string", seriesId)
                if (seasonNumber > 0) this["${fileId}_season_num"] = AndroidTypedEntry("int", seasonNumber)
                if (episodeNumber > 0) this["${fileId}_episode_num"] = AndroidTypedEntry("int", episodeNumber)
            }
        }

        if (isWatched && isSeries && !seriesId.isNullOrBlank()) {
            cleanupSeriesResumePointerIfNeeded(seriesId, fileId, context)
        }

        val overflowed = enforceActiveWindowLimit(context) || overflowFromUpdate

        DriveWatchHistorySync.pushHistoryAsync(
            context = context,
            force = true,
            updateArchive = wasArchived || overflowed || isArchiveDirty()
        )
    }

    fun setEpisodeWatched(
        context: Context,
        @Suppress("UNUSED_PARAMETER") email: String,
        fileId: String,
        isWatched: Boolean,
        title: String = "",
        durationMs: Long = 0L,
        isSeries: Boolean = false,
        seriesId: String? = null,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0
    ) {
        setEpisodeWatched(
            context = context,
            fileId = fileId,
            isWatched = isWatched,
            title = title,
            durationMs = durationMs,
            isSeries = isSeries,
            seriesId = seriesId,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber
        )
    }

    fun removeEntriesForMedia(
        mediaId: String,
        seriesId: String?,
        context: Context? = null
    ): Boolean {
        val ts = nextMutationTimestampMs()
        val removedFromArchive = synchronized(entriesLock) {
            val existing = v3Items[mediaId]
            val removedWatchedId = archivedWatchedIds.remove(mediaId)
            val removedArchivedItem = archivedItems.remove(mediaId) != null
            val effectiveSid = seriesId?.takeIf { it.isNotBlank() } ?: existing?.sid
            v3Items[mediaId] = HistoryRecordV3(
                p = 0L,
                d = 0L,
                w = false,
                ts = ts,
                del = true,
                sid = effectiveSid,
                dev = localDeviceId
            )
            volatileEntries.keys.filter { it.startsWith("${mediaId}_") }.forEach { volatileEntries.remove(it) }
            if (!effectiveSid.isNullOrBlank()) {
                refreshSeriesResumeProjectionLocked(effectiveSid)
            }
            markArchiveDirty()
            removedWatchedId || removedArchivedItem
        }
        recordPendingArchiveDelete(mediaId)
        if (context != null) {
            persistLedgerNow(context)
        }
        bumpRevision()
        return removedFromArchive
    }

    fun removeEntriesForMedia(
        context: Context,
        @Suppress("UNUSED_PARAMETER") email: String,
        mediaId: String,
        seriesId: String?
    ): Boolean = removeEntriesForMedia(mediaId, seriesId, context)

    fun isV2Payload(json: String): Boolean {
        if (json.isBlank()) return false
        return try {
            val root = JSONObject(json)
            root.optInt("v", 0) >= 2 ||
                (!root.has("entries") && (root.has("active") || root.has("watchedIds")))
        } catch (_: Exception) {
            false
        }
    }
}
