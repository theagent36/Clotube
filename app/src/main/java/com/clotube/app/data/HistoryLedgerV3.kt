package com.clotube.app.data

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Shared cross-platform V3 per-item watch history record (`lww_v3`).
 * Wire-compatible byte-for-byte with Clotube Desktop inside `clotube_history_v3.json.gz`.
 */
data class HistoryRecordV3(
    val p: Long = 0L,
    val d: Long = 0L,
    val w: Boolean = false,
    val ts: Long = 0L,
    val del: Boolean = false,
    val sid: String? = null,
    val sn: Int = 0,
    val en: Int = 0,
    val t: String = "",
    val st: String = "",
    val thumb: String = "",
    val pc: Int = 0,
    val dev: String = ""
) {
    val progressFraction: Float
        get() = if (d > 0L) (p.toFloat() / d.toFloat()).coerceIn(0f, 1f) else 0f

    val isSeries: Boolean
        get() = !sid.isNullOrBlank() || sn > 0 || en > 0

    val isWatchedEffective: Boolean
        get() = !del && (w || progressFraction >= 0.90f)

    val isInProgress: Boolean
        get() = !del && !isWatchedEffective && p >= 2000L && progressFraction < 0.90f

    fun toJsonObject(): JSONObject = JSONObject().apply {
        if (p > 0L) put("p", p)
        if (d > 0L) put("d", d)
        if (w) put("w", true)
        put("ts", HistoryLedgerV3.normalizeEpochMs(ts))
        if (del) put("del", true)
        if (!sid.isNullOrBlank()) put("sid", sid)
        if (sn > 0) put("sn", sn)
        if (en > 0) put("en", en)
        if (t.isNotBlank()) put("t", t)
        if (st.isNotBlank()) put("st", st)
        if (thumb.isNotBlank()) put("thumb", thumb)
        if (pc > 0) put("pc", pc)
        if (dev.isNotBlank()) put("dev", dev)
    }

    fun toHistoryItemEntityV2(id: String): HistoryItemEntityV2 = HistoryItemEntityV2(
        id = id,
        title = t,
        positionMs = p,
        durationMs = d,
        timestamp = HistoryLedgerV3.normalizeEpochMs(ts),
        isWatched = isWatchedEffective,
        seriesId = sid,
        seasonNumber = sn.takeIf { it > 0 },
        episodeNumber = en.takeIf { it > 0 },
        seriesTitle = st.ifBlank { null },
        thumbnailUrl = thumb.ifBlank { null }
    )

    fun semanticallyEquals(other: HistoryRecordV3): Boolean {
        return p == other.p &&
            d == other.d &&
            w == other.w &&
            HistoryLedgerV3.normalizeEpochMs(ts) == HistoryLedgerV3.normalizeEpochMs(other.ts) &&
            del == other.del &&
            sid.orEmpty() == other.sid.orEmpty() &&
            sn == other.sn &&
            en == other.en &&
            t == other.t &&
            st == other.st &&
            thumb == other.thumb &&
            pc == other.pc
    }

    companion object {
        private fun optStringMulti(obj: JSONObject, vararg keys: String): String {
            for (k in keys) {
                if (obj.has(k) && !obj.isNull(k)) {
                    val v = obj.optString(k, "")
                    if (v.isNotBlank()) return v
                }
            }
            return ""
        }

        private fun optLongMulti(obj: JSONObject, vararg keys: String): Long {
            for (k in keys) {
                if (obj.has(k) && !obj.isNull(k)) {
                    return obj.optLong(k, 0L)
                }
            }
            return 0L
        }

        private fun optIntMulti(obj: JSONObject, vararg keys: String): Int {
            for (k in keys) {
                if (obj.has(k) && !obj.isNull(k)) {
                    return obj.optInt(k, 0)
                }
            }
            return 0
        }

        private fun optBooleanMulti(obj: JSONObject, vararg keys: String): Boolean {
            for (k in keys) {
                if (obj.has(k) && !obj.isNull(k)) {
                    return obj.optBoolean(k, false)
                }
            }
            return false
        }

        fun fromJsonObject(obj: JSONObject): HistoryRecordV3 {
            return HistoryRecordV3(
                p = optLongMulti(obj, "p", "positionMs").coerceAtLeast(0L),
                d = optLongMulti(obj, "d", "durationMs").coerceAtLeast(0L),
                w = optBooleanMulti(obj, "w", "isWatched"),
                ts = HistoryLedgerV3.normalizeEpochMs(optLongMulti(obj, "ts", "timestamp", "timestampMs")),
                del = optBooleanMulti(obj, "del", "isDeleted"),
                sid = optStringMulti(obj, "sid", "seriesId").trim().ifBlank { null },
                sn = optIntMulti(obj, "sn", "s", "seasonNumber").coerceAtLeast(0),
                en = optIntMulti(obj, "en", "e", "episodeNumber").coerceAtLeast(0),
                t = optStringMulti(obj, "t", "title"),
                st = optStringMulti(obj, "st", "seriesTitle"),
                thumb = optStringMulti(obj, "thumb", "thumbnailUrl"),
                pc = optIntMulti(obj, "pc", "playCount").coerceAtLeast(0),
                dev = optStringMulti(obj, "dev", "deviceId")
            )
        }
    }
}

data class HistoryLedgerPayloadV3(
    val v: Int = HistoryLedgerV3.SCHEMA_VERSION,
    val schema: String = HistoryLedgerV3.SCHEMA_NAME,
    val updatedAt: Long = 0L,
    val clearedAt: Long = 0L,
    val items: Map<String, HistoryRecordV3> = emptyMap()
) {
    fun effectiveUpdatedAt(): Long {
        val maxItemTs = items.values.maxOfOrNull { HistoryLedgerV3.normalizeEpochMs(it.ts) } ?: 0L
        return maxOf(
            HistoryLedgerV3.normalizeEpochMs(clearedAt),
            HistoryLedgerV3.normalizeEpochMs(updatedAt),
            maxItemTs
        )
    }

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("v", HistoryLedgerV3.SCHEMA_VERSION)
        put("schema", HistoryLedgerV3.SCHEMA_NAME)
        put("updatedAt", effectiveUpdatedAt())
        if (clearedAt > 0L) {
            put("clearedAt", HistoryLedgerV3.normalizeEpochMs(clearedAt))
        }
        val itemsObj = JSONObject()
        items.entries.sortedBy { it.key }.forEach { (id, record) ->
            if (id.isNotBlank()) {
                itemsObj.put(id, record.toJsonObject())
            }
        }
        put("items", itemsObj)
    }

    fun toJsonString(): String = toJsonObject().toString()

    fun differsFrom(other: HistoryLedgerPayloadV3?): Boolean {
        if (other == null) return true
        if (HistoryLedgerV3.normalizeEpochMs(clearedAt) != HistoryLedgerV3.normalizeEpochMs(other.clearedAt)) {
            return true
        }
        if (items.size != other.items.size) return true
        for ((id, rec) in items) {
            val otherRec = other.items[id] ?: return true
            if (!rec.semanticallyEquals(otherRec)) return true
        }
        return false
    }
}

data class LocalHistoryLedgerEnvelopeV3(
    val deviceId: String,
    val dirty: Boolean,
    val ledger: HistoryLedgerPayloadV3
)

object HistoryLedgerV3 {
    const val SCHEMA_VERSION = 3
    const val SCHEMA_NAME = "lww_v3"
    const val CLOUD_FILE_NAME = "clotube_history_v3.json.gz"
    const val LOCAL_FILE_NAME = "history_v3_ledger.json"

    fun normalizeEpochMs(raw: Long): Long {
        if (raw <= 0L) return 0L
        return if (raw in 1L until 10_000_000_000L) raw * 1000L else raw
    }

    fun generateDeviceId(prefix: String = "a"): String {
        return "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(8)}"
    }

    fun fromJsonString(json: String): HistoryLedgerPayloadV3 {
        if (json.isBlank()) return HistoryLedgerPayloadV3()
        val root = JSONObject(json)
        val v = root.optInt("v", SCHEMA_VERSION)
        val schema = root.optString("schema", SCHEMA_NAME).ifBlank { SCHEMA_NAME }
        val clearedAt = normalizeEpochMs(root.optLong("clearedAt", 0L))
        val rootUpdatedAt = normalizeEpochMs(root.optLong("updatedAt", 0L))

        val itemsMap = LinkedHashMap<String, HistoryRecordV3>()
        val itemsObj = root.optJSONObject("items")
        if (itemsObj != null) {
            val keys = itemsObj.keys()
            while (keys.hasNext()) {
                val id = keys.next().trim()
                val obj = itemsObj.optJSONObject(id) ?: continue
                if (id.isNotBlank()) {
                    val rec = HistoryRecordV3.fromJsonObject(obj)
                    if (clearedAt <= 0L || rec.ts > clearedAt) {
                        itemsMap[id] = rec
                    }
                }
            }
        }
        val maxItemTs = itemsMap.values.maxOfOrNull { it.ts } ?: 0L
        return HistoryLedgerPayloadV3(
            v = v,
            schema = schema,
            updatedAt = maxOf(clearedAt, maxItemTs, if (itemsMap.isEmpty()) rootUpdatedAt else 0L),
            clearedAt = clearedAt,
            items = itemsMap
        )
    }

    fun encodeGzip(payload: HistoryLedgerPayloadV3): ByteArray {
        val raw = payload.toJsonString().toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { gz ->
            gz.write(raw)
        }
        return out.toByteArray()
    }

    fun isGzip(bytes: ByteArray): Boolean {
        return bytes.size >= 2 && bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()
    }

    fun decodeAuto(bytes: ByteArray): HistoryLedgerPayloadV3 {
        if (bytes.isEmpty()) return HistoryLedgerPayloadV3()
        val json = if (isGzip(bytes)) {
            GZIPInputStream(ByteArrayInputStream(bytes)).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } else {
            bytes.toString(Charsets.UTF_8)
        }
        return fromJsonString(json)
    }

    /**
     * Commutative, associative, idempotent CRDT LWW-register merge for two V3 records.
     */
    fun mergeRecords(a: HistoryRecordV3, b: HistoryRecordV3): HistoryRecordV3 {
        val aTs = normalizeEpochMs(a.ts)
        val bTs = normalizeEpochMs(b.ts)
        val winner: HistoryRecordV3
        val loser: HistoryRecordV3

        when {
            aTs > bTs -> {
                winner = a.copy(ts = aTs)
                loser = b.copy(ts = bTs)
            }
            bTs > aTs -> {
                winner = b.copy(ts = bTs)
                loser = a.copy(ts = aTs)
            }
            a.del != b.del -> {
                if (a.del) {
                    winner = a.copy(ts = aTs)
                    loser = b.copy(ts = bTs)
                } else {
                    winner = b.copy(ts = bTs)
                    loser = a.copy(ts = aTs)
                }
            }
            else -> {
                if (a.dev >= b.dev) {
                    winner = a.copy(ts = aTs)
                    loser = b.copy(ts = bTs)
                } else {
                    winner = b.copy(ts = bTs)
                    loser = a.copy(ts = aTs)
                }
            }
        }

        if (winner.del || loser.del) {
            return winner
        }

        return winner.copy(
            d = if (winner.d > 0L) winner.d else loser.d,
            sid = winner.sid?.takeIf { it.isNotBlank() } ?: loser.sid?.takeIf { it.isNotBlank() },
            sn = if (winner.sn > 0) winner.sn else loser.sn,
            en = if (winner.en > 0) winner.en else loser.en,
            t = winner.t.ifBlank { loser.t },
            st = winner.st.ifBlank { loser.st },
            thumb = winner.thumb.ifBlank { loser.thumb },
            pc = maxOf(winner.pc, loser.pc)
        )
    }

    fun mergeLedgers(local: HistoryLedgerPayloadV3, remote: HistoryLedgerPayloadV3): HistoryLedgerPayloadV3 {
        val mergedClearedAt = maxOf(normalizeEpochMs(local.clearedAt), normalizeEpochMs(remote.clearedAt))
        val mergedItems = LinkedHashMap<String, HistoryRecordV3>()
        val allIds = LinkedHashSet<String>()
        allIds.addAll(local.items.keys)
        allIds.addAll(remote.items.keys)

        for (id in allIds) {
            if (id.isBlank()) continue
            val l = local.items[id]
            val r = remote.items[id]
            val resolved = when {
                l != null && r != null -> mergeRecords(l, r)
                l != null -> l.copy(ts = normalizeEpochMs(l.ts))
                r != null -> r.copy(ts = normalizeEpochMs(r.ts))
                else -> continue
            }
            if (mergedClearedAt > 0L && resolved.ts <= mergedClearedAt) {
                continue
            }
            mergedItems[id] = resolved
        }

        val maxItemTs = mergedItems.values.maxOfOrNull { it.ts } ?: 0L
        return HistoryLedgerPayloadV3(
            v = SCHEMA_VERSION,
            schema = SCHEMA_NAME,
            updatedAt = maxOf(mergedClearedAt, maxItemTs),
            clearedAt = mergedClearedAt,
            items = mergedItems
        )
    }

    fun fromV2Sources(
        activePayload: WatchHistoryPayloadV2?,
        archivePayload: ArchivePayloadV2?,
        fallbackDeviceId: String = "",
        clearedAt: Long = 0L
    ): HistoryLedgerPayloadV3 {
        val collected = LinkedHashMap<String, HistoryRecordV3>()
        val normClearedAt = normalizeEpochMs(clearedAt)

        fun putMerged(id: String, record: HistoryRecordV3) {
            if (id.isBlank()) return
            if (normClearedAt > 0L && record.ts > 0L && record.ts <= normClearedAt) return
            val existing = collected[id]
            collected[id] = if (existing == null) record else mergeRecords(existing, record)
        }

        val archiveWatchedSet = archivePayload?.watchedIds?.filter { it.isNotBlank() }?.toSet().orEmpty()
        archivePayload?.items.orEmpty().forEach { item ->
            val ts = normalizeEpochMs(item.timestamp)
            val isWatched = item.isWatched || item.progressFraction >= 0.90f || item.id in archiveWatchedSet
            putMerged(
                item.id,
                HistoryRecordV3(
                    p = item.positionMs.coerceAtLeast(0L),
                    d = item.durationMs.coerceAtLeast(0L),
                    w = isWatched,
                    ts = if (ts > 0L) ts else 1L,
                    del = false,
                    sid = item.seriesId?.trim()?.ifBlank { null },
                    sn = (item.seasonNumber ?: 0).coerceAtLeast(0),
                    en = (item.episodeNumber ?: 0).coerceAtLeast(0),
                    t = item.title,
                    st = item.seriesTitle.orEmpty(),
                    thumb = item.thumbnailUrl.orEmpty(),
                    pc = if (isWatched) 1 else 0,
                    dev = fallbackDeviceId
                )
            )
        }

        archiveWatchedSet.forEach { wid ->
            if (!collected.containsKey(wid)) {
                putMerged(
                    wid,
                    HistoryRecordV3(w = true, ts = 1L, del = false, pc = 1, dev = fallbackDeviceId)
                )
            }
        }

        val activeWatchedSet = activePayload?.watchedIds?.filter { it.isNotBlank() }?.toSet().orEmpty()
        activePayload?.active.orEmpty().forEach { item ->
            val ts = normalizeEpochMs(item.timestamp)
            val isWatched = item.isWatched || item.progressFraction >= 0.90f || item.id in activeWatchedSet
            putMerged(
                item.id,
                HistoryRecordV3(
                    p = item.positionMs.coerceAtLeast(0L),
                    d = item.durationMs.coerceAtLeast(0L),
                    w = isWatched,
                    ts = if (ts > 0L) ts else 1L,
                    del = false,
                    sid = item.seriesId?.trim()?.ifBlank { null },
                    sn = (item.seasonNumber ?: 0).coerceAtLeast(0),
                    en = (item.episodeNumber ?: 0).coerceAtLeast(0),
                    t = item.title,
                    st = item.seriesTitle.orEmpty(),
                    thumb = item.thumbnailUrl.orEmpty(),
                    pc = if (isWatched) 1 else 0,
                    dev = fallbackDeviceId
                )
            )
        }

        activeWatchedSet.forEach { wid ->
            if (!collected.containsKey(wid)) {
                putMerged(
                    wid,
                    HistoryRecordV3(w = true, ts = 1L, del = false, pc = 1, dev = fallbackDeviceId)
                )
            }
        }

        val maxItemTs = collected.values.maxOfOrNull { it.ts } ?: 0L
        return HistoryLedgerPayloadV3(
            v = SCHEMA_VERSION,
            schema = SCHEMA_NAME,
            updatedAt = maxOf(normClearedAt, maxItemTs),
            clearedAt = normClearedAt,
            items = collected
        )
    }

    fun resolveSeriesResume(
        items: Map<String, HistoryRecordV3>,
        seriesId: String
    ): Pair<String, HistoryRecordV3>? {
        if (seriesId.isBlank()) return null
        val inProgress = items.entries
            .filter { (_, rec) -> rec.sid == seriesId && rec.isInProgress }
            .maxByOrNull { (_, rec) -> normalizeEpochMs(rec.ts) }
        if (inProgress != null) return inProgress.key to inProgress.value

        val queuedNext = items.entries
            .filter { (_, rec) ->
                rec.sid == seriesId && !rec.del && !rec.isWatchedEffective && rec.p == 0L && rec.ts > 0L
            }
            .maxByOrNull { (_, rec) -> normalizeEpochMs(rec.ts) }
        return queuedNext?.let { it.key to it.value }
    }
}

object HistoryLedgerDiskStore {
    private const val TAG = "ClotubeSync"
    private val fileLock = Any()

    fun getLedgerFile(context: Context, email: String? = null): File {
        val appCtx = context.applicationContext
        val dir = ProfileManager.getProfileDir(appCtx, email)
        return File(dir, HistoryLedgerV3.LOCAL_FILE_NAME)
    }

    fun load(context: Context, email: String? = null): LocalHistoryLedgerEnvelopeV3? {
        return synchronized(fileLock) {
            try {
                val file = getLedgerFile(context, email)
                if (!file.exists() || file.length() <= 0L) return@synchronized null
                val raw = file.readText(Charsets.UTF_8)
                val root = JSONObject(raw)
                val deviceId = root.optString("deviceId", "").ifBlank { HistoryLedgerV3.generateDeviceId("a") }
                val dirty = root.optBoolean("dirty", false)
                val ledgerObj = root.optJSONObject("ledger")
                val ledger = if (ledgerObj != null) {
                    HistoryLedgerV3.fromJsonString(ledgerObj.toString())
                } else {
                    HistoryLedgerV3.fromJsonString(raw)
                }
                LocalHistoryLedgerEnvelopeV3(deviceId = deviceId, dirty = dirty, ledger = ledger)
            } catch (e: Exception) {
                Log.w(TAG, "Failed reading local V3 ledger: ${e.message}")
                null
            }
        }
    }

    fun saveAtomic(
        context: Context,
        email: String? = null,
        deviceId: String,
        dirty: Boolean,
        ledger: HistoryLedgerPayloadV3
    ) {
        synchronized(fileLock) {
            try {
                val target = getLedgerFile(context, email)
                target.parentFile?.mkdirs()
                val tmp = File(target.parentFile, "${HistoryLedgerV3.LOCAL_FILE_NAME}.tmp")
                val wrapper = JSONObject().apply {
                    put("deviceId", deviceId.ifBlank { HistoryLedgerV3.generateDeviceId("a") })
                    put("dirty", dirty)
                    put("ledger", ledger.toJsonObject())
                }
                tmp.writeText(wrapper.toString(), Charsets.UTF_8)
                if (!tmp.renameTo(target)) {
                    if (target.exists()) target.delete()
                    if (!tmp.renameTo(target)) {
                        target.writeText(wrapper.toString(), Charsets.UTF_8)
                        tmp.delete()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed writing local V3 ledger: ${e.message}", e)
            }
        }
    }

    fun delete(context: Context, email: String? = null) {
        synchronized(fileLock) {
            try {
                val target = getLedgerFile(context, email)
                val tmp = File(target.parentFile, "${HistoryLedgerV3.LOCAL_FILE_NAME}.tmp")
                if (tmp.exists()) tmp.delete()
                if (target.exists()) target.delete()
            } catch (_: Exception) {}
        }
    }
}
