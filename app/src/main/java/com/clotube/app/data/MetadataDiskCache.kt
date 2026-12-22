package com.clotube.app.data

import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import com.clotube.app.data.metadata.OnlineMetadataResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.Serializable
import java.util.concurrent.ConcurrentHashMap

/**
 * Snapshot record for resolved movie, TV series, or episode metadata.
 */
@Keep
@Immutable
data class CachedMetadataRecord(
    val cacheKey: String,
    val title: String,
    val overview: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val stillUrl: String = "",
    val year: String = "",
    val rating: String = "",
    val genre: String = "",
    val language: String = "",
    val originalLanguage: String = "",
    val tvMazeId: Long = -1L,
    val cachedAt: Long = System.currentTimeMillis()
) : Serializable {

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("cacheKey", cacheKey)
        put("title", title)
        put("overview", overview)
        put("posterUrl", posterUrl)
        put("backdropUrl", backdropUrl)
        put("stillUrl", stillUrl)
        put("year", year)
        put("rating", rating)
        put("genre", genre)
        val resolvedLang = language.ifBlank { originalLanguage }
        put("language", resolvedLang)
        put("originalLanguage", resolvedLang)
        put("tvMazeId", tvMazeId)
        put("cachedAt", cachedAt)
    }

    companion object {
        fun fromJsonObject(json: JSONObject): CachedMetadataRecord? {
            val key = json.optString("cacheKey", "").trim()
            val title = json.optString("title", "").trim()
            if (key.isBlank() || title.isBlank()) return null
            val parsedLang = json.optString("language", json.optString("originalLanguage", "")).trim()
            return CachedMetadataRecord(
                cacheKey = key,
                title = title,
                overview = json.optString("overview", ""),
                posterUrl = json.optString("posterUrl", ""),
                backdropUrl = json.optString("backdropUrl", ""),
                stillUrl = json.optString("stillUrl", ""),
                year = json.optString("year", ""),
                rating = json.optString("rating", ""),
                genre = json.optString("genre", ""),
                language = parsedLang,
                originalLanguage = parsedLang,
                tvMazeId = json.optLong("tvMazeId", -1L),
                cachedAt = json.optLong("cachedAt", System.currentTimeMillis())
            )
        }
    }
}

/**
 * Thread-safe persistent disk cache for resolved media artwork and metadata.
 * Serializes snapshots per profile to `files/profiles/<sanitized_email>/cache/clotube_metadata_cache.json`
 * using atomic file writes and a 7-day TTL so cold boots never re-query external APIs.
 */
object MetadataDiskCache {

    private const val TAG = "MetadataDiskCache"
    private const val FILE_NAME = "clotube_metadata_cache.json"
    private const val LEGACY_MOVIE_FILE_NAME = "movie_metadata_cache.json"
    private const val TTL_MILLIS = 7L * 24 * 60 * 60 * 1000L // 7 days
    private const val SPARSE_DETAIL_TTL_MILLIS = 6L * 60 * 60 * 1000L // 6 hours for sparse details
    private const val EMPTY_TRAILER_TTL_MILLIS = 5L * 60 * 1000L // 5 minutes for trailer-less entries
    private const val EMPTY_CAST_PHOTOS_TTL_MILLIS = 5L * 60 * 1000L // 5 minutes when cast has zero photos
    private const val EMPTY_IMDB_RATING_TTL_MILLIS = 2L * 60 * 1000L // 2 minutes when IMDb rating is blank
    private const val EMPTY_TMDB_RATING_TTL_MILLIS = 5L * 60 * 1000L // 5 minutes when TMDB rating is blank

    private fun isRichDetailFresh(
        detail: OnlineMetadataResolver.RichTitleDetail,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        if (detail.schemaVersion < OnlineMetadataResolver.RICH_DETAIL_SCHEMA_VERSION) return false
        val age = now - detail.fetchedAtMs
        if (age >= TTL_MILLIS) return false
        if (detail.trailers.isEmpty() && age >= EMPTY_TRAILER_TTL_MILLIS) return false
        if (detail.imdbRating.isBlank() && age >= EMPTY_IMDB_RATING_TTL_MILLIS) return false
        if (detail.tmdbRating.isBlank() && age >= EMPTY_TMDB_RATING_TTL_MILLIS) return false
        val missingCastPhotos = detail.cast.isNotEmpty() && detail.cast.none { it.profileUrl.isNotBlank() }
        if (missingCastPhotos && age >= EMPTY_CAST_PHOTOS_TTL_MILLIS) return false
        val isSparse = detail.cast.isEmpty() && detail.productionCompanies.isEmpty() && detail.photos.isEmpty()
        if (isSparse && age >= SPARSE_DETAIL_TTL_MILLIS) return false
        return true
    }

    private val mutex = Mutex()
    private val memoryMap = ConcurrentHashMap<String, CachedMetadataRecord>()
    private val richDetailMap = ConcurrentHashMap<String, OnlineMetadataResolver.RichTitleDetail>()
    private val diskScope = CoroutineScope(Dispatchers.IO)
    private var pendingFlushJob: Job? = null

    @Volatile
    private var isLoaded = false

    @Volatile
    private var loadedProfileKey: String? = null

    private fun resolveActiveProfile(context: Context): Pair<String?, String> {
        val appCtx = context.applicationContext
        ProfileManager.ensureLoadedSync(appCtx)
        val email = ProfileManager.activeProfileEmail.value
        return email to ProfileManager.sanitizeEmail(email)
    }

    private fun getCacheFile(context: Context, email: String? = null): File {
        val appCtx = context.applicationContext
        val resolvedEmail = if (email != null) {
            email
        } else {
            ProfileManager.ensureLoadedSync(appCtx)
            ProfileManager.activeProfileEmail.value
        }
        val cacheDir = File(ProfileManager.getProfileDir(appCtx, resolvedEmail), "cache")
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }
        return File(cacheDir, FILE_NAME)
    }

    private fun migrateLegacyGlobalCacheIfNeeded(
        appCtx: Context,
        profileKey: String,
        targetFile: File
    ) {
        if (profileKey == "default") return
        val legacyMain = File(appCtx.cacheDir, FILE_NAME)
        val legacyMainTmp = File(appCtx.cacheDir, "$FILE_NAME.tmp")
        val legacyMovie = File(appCtx.cacheDir, LEGACY_MOVIE_FILE_NAME)
        if (!legacyMain.exists() && !legacyMainTmp.exists() && !legacyMovie.exists()) return

        try {
            if (!targetFile.exists()) {
                targetFile.parentFile?.mkdirs()
                val source = when {
                    legacyMain.exists() && legacyMain.length() > 0L -> legacyMain
                    legacyMovie.exists() && legacyMovie.length() > 0L -> legacyMovie
                    else -> null
                }
                if (source != null) {
                    val tmpTarget = File(targetFile.parentFile, "$FILE_NAME.migrate.tmp")
                    source.copyTo(tmpTarget, overwrite = true)
                    if (!tmpTarget.renameTo(targetFile)) {
                        tmpTarget.copyTo(targetFile, overwrite = true)
                        tmpTarget.delete()
                    }
                    Log.d(TAG, "Migrated legacy global metadata cache (${source.name}) to profile $profileKey")
                }
            }
            if (legacyMain.exists()) legacyMain.delete()
            if (legacyMainTmp.exists()) legacyMainTmp.delete()
            if (legacyMovie.exists()) legacyMovie.delete()
        } catch (e: Exception) {
            Log.w(TAG, "Failed migrating legacy metadata cache: ${e.message}")
        }
    }

    /**
     * Loads persisted records from disk into memory for the active profile.
     */
    suspend fun ensureLoaded(context: Context) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val (_, initialKey) = resolveActiveProfile(appCtx)
        if (isLoaded && loadedProfileKey == initialKey) return@withContext

        mutex.withLock {
            val (currentEmail, currentProfileKey) = resolveActiveProfile(appCtx)
            if (isLoaded && loadedProfileKey == currentProfileKey) return@withLock

            if (loadedProfileKey != currentProfileKey) {
                isLoaded = false
                memoryMap.clear()
                richDetailMap.clear()
            }

            val targetFile = getCacheFile(appCtx, currentEmail)
            migrateLegacyGlobalCacheIfNeeded(appCtx, currentProfileKey, targetFile)

            if (targetFile.exists() && targetFile.length() > 0L) {
                try {
                    val raw = targetFile.readText(Charsets.UTF_8)
                    val json = JSONObject(raw)
                    val now = System.currentTimeMillis()
                    val entriesObj = json.optJSONObject("entries")
                    if (entriesObj != null) {
                        val keys = entriesObj.keys()
                        var count = 0
                        while (keys.hasNext()) {
                            val key = keys.next()
                            val itemObj = entriesObj.optJSONObject(key) ?: continue
                            val record = CachedMetadataRecord.fromJsonObject(itemObj) ?: continue
                            if (record.cacheKey.startsWith("movie") && record.posterUrl.isBlank()) continue
                            // Exclude expired records
                            if (now - record.cachedAt < TTL_MILLIS) {
                                memoryMap[record.cacheKey] = record
                                count++
                            }
                        }
                        Log.d(TAG, "Loaded $count valid metadata records for profile=$currentProfileKey")
                    }
                    val richObj = json.optJSONObject("richDetails")
                    if (richObj != null) {
                        val rKeys = richObj.keys()
                        var richCount = 0
                        while (rKeys.hasNext()) {
                            val rKey = rKeys.next()
                            val detailObj = richObj.optJSONObject(rKey) ?: continue
                            val detail = OnlineMetadataResolver.RichTitleDetail.fromJsonObject(detailObj) ?: continue
                            if (isRichDetailFresh(detail, now)) {
                                richDetailMap[rKey.trim().lowercase()] = detail
                                richCount++
                            }
                        }
                        Log.d(TAG, "Loaded $richCount rich title details for profile=$currentProfileKey")
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed reading metadata cache from ${targetFile.name}: ${e.message}")
                }
            }
            loadedProfileKey = currentProfileKey
            isLoaded = true
        }
    }

    /**
     * Cancels any pending flush, clears in-memory records, resets load state,
     * and reloads metadata cache from the newly active profile's partition.
     */
    suspend fun reloadForActiveProfile(context: Context) {
        synchronized(this@MetadataDiskCache) {
            pendingFlushJob?.cancel()
            pendingFlushJob = null
        }
        mutex.withLock {
            memoryMap.clear()
            richDetailMap.clear()
            loadedProfileKey = null
            isLoaded = false
        }
        ensureLoaded(context)
    }

    /**
     * Retrieves a cached metadata record by key if present and not expired.
     */
    fun get(key: String): CachedMetadataRecord? {
        val cleanKey = key.trim().lowercase()
        val record = memoryMap[cleanKey] ?: return null
        if (record.cacheKey.startsWith("movie") && record.posterUrl.isBlank()) {
            memoryMap.remove(cleanKey)
            return null
        }
        if (System.currentTimeMillis() - record.cachedAt >= TTL_MILLIS) {
            memoryMap.remove(cleanKey)
            return null
        }
        return record
    }

    /**
     * Stores a record in memory and schedules a debounced write to disk.
     */
    suspend fun put(context: Context, record: CachedMetadataRecord) {
        // Never persist a movie metadata record with an empty posterUrl as a permanent hit
        if (record.cacheKey.startsWith("movie") && record.posterUrl.isBlank()) {
            return
        }
        val cleanKey = record.cacheKey.trim().lowercase()
        memoryMap[cleanKey] = record.copy(cacheKey = cleanKey)

        scheduleDebouncedFlush(context)
    }

    /**
     * Retrieves a cached RichTitleDetail snapshot if present and within the 7-day TTL.
     */
    suspend fun getRichTitleDetail(
        context: Context,
        key: String
    ): OnlineMetadataResolver.RichTitleDetail? {
        ensureLoaded(context)
        val cleanKey = key.trim().lowercase()
        if (cleanKey.isBlank()) return null
        val detail = richDetailMap[cleanKey] ?: return null
        if (!isRichDetailFresh(detail)) {
            richDetailMap.remove(cleanKey)
            return null
        }
        return detail
    }

    /**
     * Persists a sanitized RichTitleDetail snapshot for the active profile and schedules disk flush.
     */
    suspend fun putRichTitleDetail(
        context: Context,
        key: String,
        detail: OnlineMetadataResolver.RichTitleDetail
    ) {
        ensureLoaded(context)
        val cleanKey = key.trim().lowercase()
        if (cleanKey.isBlank()) return
        val safePoster = detail.posterUrl.takeUnless { OnlineMetadataResolver.isDriveVideoFrameUrl(it) }.orEmpty()
        val safeBackdrop = detail.backdropUrl.takeUnless { OnlineMetadataResolver.isDriveVideoFrameUrl(it) }.orEmpty()
        val sanitized = detail.copy(
            posterUrl = safePoster,
            backdropUrl = safeBackdrop
        )
        richDetailMap[cleanKey] = sanitized
        scheduleDebouncedFlush(context)
    }

    /**
     * Removes a single cached RichTitleDetail snapshot (used by manual force-refresh).
     */
    suspend fun removeRichTitleDetail(
        context: Context,
        key: String
    ) {
        ensureLoaded(context)
        val cleanKey = key.trim().lowercase()
        if (cleanKey.isBlank()) return
        if (richDetailMap.remove(cleanKey) != null) {
            scheduleDebouncedFlush(context)
        }
    }

    /**
     * Returns a non-blocking snapshot map of normalizedTitle -> actor/director names
     * from cached RichTitleDetail entries already in memory so search queries match cast in O(1).
     */
    fun getCachedCastMap(context: Context): Map<String, List<String>> {
        val now = System.currentTimeMillis()
        val result = HashMap<String, List<String>>(richDetailMap.size * 2)
        for ((_, detail) in richDetailMap) {
            if (now - detail.fetchedAtMs >= TTL_MILLIS) continue
            val names = LinkedHashSet<String>()
            for (member in detail.cast) {
                val n = member.name.trim()
                if (n.isNotBlank()) names.add(n)
            }
            for (dir in detail.directors) {
                val n = dir.trim()
                if (n.isNotBlank()) names.add(n)
            }
            for (wr in detail.writers) {
                val n = wr.trim()
                if (n.isNotBlank()) names.add(n)
            }
            if (detail.directorOrCreator.isNotBlank()) {
                detail.directorOrCreator
                    .split(',', '&', '/')
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .forEach { names.add(it) }
            }
            if (names.isEmpty()) continue
            val nameList = names.toList()
            val normPrimary = WatchlistManager.normalizeTitle(detail.title)
            if (normPrimary.isNotBlank()) {
                result[normPrimary] = nameList
            }
            val normOriginal = WatchlistManager.normalizeTitle(detail.originalTitle)
            if (normOriginal.isNotBlank() && normOriginal != normPrimary) {
                result[normOriginal] = nameList
            }
        }
        return result
    }

    private fun scheduleDebouncedFlush(context: Context) {
        synchronized(this) {
            pendingFlushJob?.cancel()
            pendingFlushJob = diskScope.launch {
                delay(1500L) // 1.5s debounce to batch scan flushes
                flushToDisk(context)
            }
        }
    }

    /**
     * Immediately flushes in-memory cache to disk via atomic temp file write.
     */
    suspend fun flushNow(context: Context) = withContext(Dispatchers.IO) {
        synchronized(this@MetadataDiskCache) {
            pendingFlushJob?.cancel()
            pendingFlushJob = null
        }
        flushToDisk(context)
    }

    private suspend fun flushToDisk(context: Context) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        mutex.withLock {
            try {
                val (currentEmail, currentProfileKey) = resolveActiveProfile(appCtx)
                val targetFile = getCacheFile(appCtx, currentEmail)
                val parent = targetFile.parentFile
                if (parent != null && !parent.exists()) {
                    parent.mkdirs()
                }

                val root = JSONObject()
                root.put("version", 2)
                val entriesObj = JSONObject()
                for ((k, v) in memoryMap) {
                    entriesObj.put(k, v.toJsonObject())
                }
                root.put("entries", entriesObj)
                val richObj = JSONObject()
                for ((k, v) in richDetailMap) {
                    richObj.put(k, v.toJsonObject())
                }
                root.put("richDetails", richObj)

                val tempFile = File(parent, "$FILE_NAME.tmp")
                tempFile.writeText(root.toString(), Charsets.UTF_8)
                if (tempFile.exists()) {
                    if (!tempFile.renameTo(targetFile)) {
                        if (targetFile.exists()) targetFile.delete()
                        if (!tempFile.renameTo(targetFile)) {
                            targetFile.writeText(root.toString(), Charsets.UTF_8)
                            tempFile.delete()
                        }
                    }
                }
                loadedProfileKey = currentProfileKey
                isLoaded = true
                Log.d(TAG, "Flushed ${memoryMap.size} metadata records to disk for profile=$currentProfileKey (${targetFile.length()} bytes)")
            } catch (e: Exception) {
                Log.e(TAG, "Error flushing metadata cache: ${e.message}", e)
            }
        }
    }

    /**
     * Wipes all cached records from memory and deletes the active profile's disk cache file
     * as well as any leftover legacy global cache files.
     */
    suspend fun clearAll(context: Context) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        synchronized(this@MetadataDiskCache) {
            pendingFlushJob?.cancel()
            pendingFlushJob = null
        }
        mutex.withLock {
            memoryMap.clear()
            richDetailMap.clear()
            loadedProfileKey = null
            isLoaded = false
            val file = getCacheFile(appCtx)
            if (file.exists()) file.delete()
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            if (tmp.exists()) tmp.delete()

            val legacyMain = File(appCtx.cacheDir, FILE_NAME)
            if (legacyMain.exists()) legacyMain.delete()
            val legacyMainTmp = File(appCtx.cacheDir, "$FILE_NAME.tmp")
            if (legacyMainTmp.exists()) legacyMainTmp.delete()
            val legacyMovie = File(appCtx.cacheDir, LEGACY_MOVIE_FILE_NAME)
            if (legacyMovie.exists()) legacyMovie.delete()
            Log.d(TAG, "Cleared all metadata cache entries")
        }
    }

    /**
     * Returns total disk usage in bytes for the active profile's metadata cache file.
     */
    fun getCacheSizeBytes(context: Context): Long {
        val file = getCacheFile(context.applicationContext)
        return if (file.exists()) file.length() else 0L
    }
}
