package com.clotube.app.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.clotube.app.model.WatchlistEntry
import com.clotube.app.model.WatchlistMediaType
import com.clotube.app.model.WatchlistPayload
import com.clotube.app.model.WatchlistStatus
import com.google.android.gms.auth.api.signin.GoogleSignIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Thread-safe singleton managing Watchlist local persistence, in-memory state,
 * title normalization deduplication, tombstones, and reactive Compose updates.
 */
object WatchlistManager {

    private const val TAG = "WatchlistManager"
    private const val FILE_NAME = "clotube_watchlist.json"

    /**
     * Reactive Compose state trigger. Composable functions reading this revision
     * will automatically and immediately recompose upon any local mutation or cloud merge.
     */
    var watchlistRevision by mutableIntStateOf(0)
        private set

    /**
     * In-memory cache mapping canonical keys (normalizedTitle.ifBlank { id }) to WatchlistEntry.
     */
    private val memoryCache = ConcurrentHashMap<String, WatchlistEntry>()

    @Volatile
    private var currentlyLoadedEmail: String? = null

    @Volatile
    private var volatileLoadedEmail: String? = null

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val diskPersistMutex = Mutex()
    private val writeLock = Any()

    @Volatile
    private var coalescedPersistJob: Job? = null

    private val normalizedTitleMemo = ConcurrentHashMap<String, String>()

    private val WORD_ALNUM_REGEX = Regex("""\b[A-Za-z0-9]+\b""")
    private val VIDEO_EXT_REGEX = Regex("""\.(mkv|mp4|avi|mov|webm|flv|wmv|m4v|ts)$""", RegexOption.IGNORE_CASE)
    private val BRACKET_TAG_REGEX = Regex("""\[.*?\]|\(.*?\)|<.*?>|\{.*?\}""", RegexOption.IGNORE_CASE)
    private val NORMALIZE_NOISE_REGEX = Regex(
        """(?i)\b(2160p|1080p|720p|480p|360p|4k|uhd|fhd|hd|sd|hdr|hdr10|hdr10\+|dv|dolby|vision|imax|web-?dl|web-?rip|blu-?ray|brrip|bdrip|hdrip|dvdrip|hdcam|camrip|predvd|remux|repack|proper|x264|x265|h264|h265|hevc|avc|av1|10bit|8bit|aac|ac3|eac3|ddp?5\s*1|dd5\s*1|dts|truehd|atmos|5\s*1|7\s*1|2\s*0|esub|esubs|hc|hardcoded|subbed|dubbed|hindi|english|tamil|telugu|malayalam|kannada|bengali|punjabi|dual\s*audio|multi\s*audio|full\s*movie|movies?|bollywood|hollywood|unrated|extended|remastered|directors?\s*cut|(?:special|theatrical|extended|ultimate|collector'?s?|anniversary|complete|remastered)\s*(?:edition|cut|version)|edition|theatrical)\b"""
    )
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val TRAILING_YEAR_REGEX = Regex("""(?<=\S)\s+(?:19[2-9]\d|20[0-3]\d)$""")
    private val ROMAN_VI_REGEX = Regex("""\bvi\b""", RegexOption.IGNORE_CASE)
    private val ROMAN_V_REGEX = Regex("""\bv\b""", RegexOption.IGNORE_CASE)
    private val ROMAN_IV_REGEX = Regex("""\biv\b""", RegexOption.IGNORE_CASE)
    private val ROMAN_III_REGEX = Regex("""\biii\b""", RegexOption.IGNORE_CASE)
    private val ROMAN_II_REGEX = Regex("""\bii\b""", RegexOption.IGNORE_CASE)
    private val IMDB_ID_REGEX = Regex("^tt\\d+$")

    private fun notifyRevisionChanged() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            watchlistRevision++
        } else {
            mainHandler.post {
                watchlistRevision++
            }
        }
    }

    /**
     * Converts embedded alphanumeric leetspeak inside words (e.g., `se7en` -> `seven`,
     * `m3gan` -> `megan`, `fant4stic` -> `fantastic`) while preserving standalone numbers
     * (`2`, `1917`, `2049`).
     */
    fun normalizeLeetspeak(input: String): String {
        if (input.isBlank()) return input
        return WORD_ALNUM_REGEX.replace(input) { match ->
            val token = match.value
            if (token.equals("se7en", ignoreCase = true)) {
                return@replace if (token[0].isUpperCase()) "Seven" else "seven"
            }
            if (token.none { it.isLetter() }) {
                return@replace token
            }
            val sb = StringBuilder(token.length)
            for (i in token.indices) {
                val ch = token[i]
                val prevIsLetter = i > 0 && (token[i - 1].isLetter() || sb[i - 1].isLetter())
                val nextIsLetter = i + 1 < token.length && token[i + 1].isLetter()
                val mapped = if (prevIsLetter || nextIsLetter) {
                    when (ch) {
                        '0' -> 'o'
                        '1' -> 'i'
                        '3' -> 'e'
                        '4' -> 'a'
                        '5' -> 's'
                        '7' -> 't'
                        else -> ch
                    }
                } else {
                    ch
                }
                sb.append(mapped)
            }
            sb.toString()
        }
    }

    /**
     * Normalizes video and series titles by removing file extensions, bracketed tags,
     * resolutions, video codecs, and release suffixes, and normalizing leetspeak and
     * Roman numerals (`ii..vi -> 2..6`) so cross-device catalog matching succeeds.
     */
    fun normalizeTitle(rawTitle: String): String {
        if (rawTitle.isBlank()) return ""
        normalizedTitleMemo[rawTitle]?.let { return it }

        var title = rawTitle.trim()

        // 1. Strip common video extensions
        title = title.replace(VIDEO_EXT_REGEX, "")

        // 2. Strip bracketed or parenthesized tags (e.g. [1080p], (2022), [BluRay], <...>, {...}, etc.)
        title = title.replace(BRACKET_TAG_REGEX, " ")

        // 3. Replace punctuation, quotes, and separator characters with spaces
        title = title.replace('.', ' ')
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(':', ' ')
            .replace('\'', ' ')
            .replace('’', ' ')
            .replace('`', ' ')
            .replace('&', ' ')
            .replace(',', ' ')
            .replace(';', ' ')
            .replace('!', ' ')
            .replace('?', ' ')
            .replace('/', ' ')
            .replace('\\', ' ')

        // 4. Strip noise tokens (resolutions, formats, sources, codecs, audio, languages, tags)
        title = title.replace(NORMALIZE_NOISE_REGEX, " ")

        // 5. Collapse whitespace and strip trailing standalone release years (preserving standalone titles like "1917" or "2049")
        title = title.replace(WHITESPACE_REGEX, " ").trim()
        title = title.replace(TRAILING_YEAR_REGEX, "")

        // 6. Convert embedded alphanumeric leetspeak inside words
        title = normalizeLeetspeak(title)

        // 7. Convert word-boundary Roman numerals (ii..vi -> 2..6)
        title = title
            .replace(ROMAN_VI_REGEX, "6")
            .replace(ROMAN_V_REGEX, "5")
            .replace(ROMAN_IV_REGEX, "4")
            .replace(ROMAN_III_REGEX, "3")
            .replace(ROMAN_II_REGEX, "2")

        // 8. Lowercase, normalize vowel doubling (excluding "ii" so Roman numerals are never corrupted), and collapse whitespace
        title = title.lowercase()
            .replace("aa", "a")
            .replace("ee", "i")
            .replace("oo", "u")

        val normalized = title.replace(WHITESPACE_REGEX, " ").trim()
        if (normalizedTitleMemo.size > 4096) {
            normalizedTitleMemo.clear()
        }
        normalizedTitleMemo[rawTitle] = normalized
        return normalized
    }

    /**
     * Noise tokens for determining cleaner display titles.
     */
    private val TITLE_NOISE_REGEX = Regex(
        """(?i)\b(19[2-9]\d|20[0-3]\d|2160p|1080p|720p|480p|4k|uhd|fhd|hd|sd|hdr|hdr10|bluray|blu-?ray|bdrip|brrip|web-?dl|web-?rip|dvdrip|remux|x264|x265|hevc|aac|esub|esubs|hc|subbed|dubbed|hindi|english|tamil|telugu|dual\s*audio|multi\s*audio|full\s*movie|movies?|bollywood|hollywood|mkv|mp4|avi)\b"""
    )

    /**
     * Determines whether [titleA] is a cleaner display title than [titleB].
     * Prefers titles with fewer noise words, or shorter non-blank titles.
     */
    fun pickCleanerTitle(titleA: String, titleB: String): String {
        val a = titleA.trim()
        val b = titleB.trim()
        if (a.isBlank()) return b
        if (b.isBlank()) return a

        val noiseCountA = TITLE_NOISE_REGEX.findAll(a).count()
        val noiseCountB = TITLE_NOISE_REGEX.findAll(b).count()

        return when {
            noiseCountA < noiseCountB -> a
            noiseCountB < noiseCountA -> b
            a.length <= b.length -> a
            else -> b
        }
    }

    /**
     * Computes the canonical dictionary key for an entry using title normalization.
     */
    fun canonicalKey(id: String, title: String): String {
        val norm = normalizeTitle(title)
        return norm.ifBlank { id.trim() }
    }

    private val UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    /**
     * Returns true when [id] is a temporary external catalog identifier (TMDB/IMDb/Cinemeta/custom/UUID)
     * rather than a canonical Google Drive fileId/folderId.
     */
    fun isTemporaryExternalId(id: String): Boolean {
        val trimmed = id.trim()
        if (trimmed.isBlank()) return true
        val lower = trimmed.lowercase()
        return lower.startsWith("tmdb_") ||
            lower.startsWith("imdb_") ||
            lower.startsWith("cinemeta_") ||
            lower.startsWith("ext_") ||
            lower.startsWith("custom_") ||
            lower.matches(IMDB_ID_REGEX) ||
            UUID_REGEX.matches(trimmed)
    }

    /**
     * Resolves the winning ID when merging two entries: always prefers a real Google Drive
     * fileId over a temporary external ID (e.g., tmdb_movie_*).
     */
    private fun pickPreferredId(primaryId: String, secondaryId: String): String {
        val p = primaryId.trim()
        val s = secondaryId.trim()
        if (p.isBlank()) return s
        if (s.isBlank()) return p
        val pExt = isTemporaryExternalId(p)
        val sExt = isTemporaryExternalId(s)
        return when {
            !pExt && sExt -> p
            pExt && !sExt -> s
            else -> p
        }
    }

    /**
     * Merges two duplicate entries collapsing to the same canonical identity.
     * Prioritizes real Drive fileIds, cleaner display titles, valid non-blank artwork,
     * newest status, and earliest addedAt.
     */
    fun mergeDuplicateEntries(existing: WatchlistEntry, incoming: WatchlistEntry): WatchlistEntry {
        val newest = if (incoming.updatedAt >= existing.updatedAt) incoming else existing
        val older = if (newest === incoming) existing else incoming
        val preferredId = pickPreferredId(newest.id, older.id)
        val cleanTitle = pickCleanerTitle(existing.title, incoming.title)
        val canonicalNorm = normalizeTitle(cleanTitle)

        val bestPoster = existing.posterUrl.takeIf { it.isNotBlank() }
            ?: incoming.posterUrl.takeIf { it.isNotBlank() }
            ?: ""
        val bestBackdrop = existing.backdropUrl.takeIf { it.isNotBlank() }
            ?: incoming.backdropUrl.takeIf { it.isNotBlank() }
            ?: ""
        val bestYear = existing.year.takeIf { it.isNotBlank() }
            ?: incoming.year.takeIf { it.isNotBlank() }
            ?: ""
        val bestGenre = existing.genre.takeIf { it.isNotBlank() }
            ?: incoming.genre.takeIf { it.isNotBlank() }
            ?: ""

        val effectiveAddedAt = when {
            existing.addedAt > 0L && incoming.addedAt > 0L -> minOf(existing.addedAt, incoming.addedAt)
            existing.addedAt > 0L -> existing.addedAt
            incoming.addedAt > 0L -> incoming.addedAt
            else -> newest.addedAt
        }

        val effectiveIsDeleted = existing.isDeleted && incoming.isDeleted
        val effectiveStatus = if (!effectiveIsDeleted) {
            if (newest.status != WatchlistStatus.UNWATCHED) newest.status
            else if (existing.status != WatchlistStatus.UNWATCHED) existing.status
            else incoming.status
        } else {
            WatchlistStatus.UNWATCHED
        }

        return newest.copy(
            id = preferredId,
            title = cleanTitle,
            normalizedTitle = canonicalNorm,
            mediaType = newest.mediaType,
            status = effectiveStatus,
            posterUrl = bestPoster,
            backdropUrl = bestBackdrop,
            year = bestYear,
            genre = bestGenre,
            addedAt = effectiveAddedAt,
            updatedAt = maxOf(existing.updatedAt, incoming.updatedAt),
            isDeleted = effectiveIsDeleted
        )
    }

    /**
     * Resolves the profile-specific file path on disk.
     */
    private fun getFile(context: Context, email: String?): File {
        val dir = ProfileManager.getProfileDir(context, email)
        val file = File(dir, FILE_NAME)
        if (!file.exists()) {
            val legacyEmail = email?.takeIf { it.isNotBlank() } ?: "default"
            val legacySanitized = legacyEmail.replace("[^a-zA-Z0-9._-]".toRegex(), "_")
            val legacyDirFile = File(context.filesDir, "profiles/$legacySanitized/$FILE_NAME")
            val legacyRootFile = File(context.filesDir, FILE_NAME)
            if (legacyDirFile.exists()) {
                try {
                    legacyDirFile.copyTo(file, overwrite = true)
                } catch (_: Exception) {}
            } else if (legacyRootFile.exists()) {
                try {
                    legacyRootFile.copyTo(file, overwrite = true)
                } catch (_: Exception) {}
            }
        }
        return file
    }

    /**
     * Reloads watchlist for the target profile email into memory.
     */
    @Synchronized
    fun reloadProfile(context: Context, email: String? = null) {
        volatileLoadedEmail = null
        currentlyLoadedEmail = null
        memoryCache.clear()
        ensureLoaded(context, email)
    }

    /**
     * Clears in-memory cache when signing out or switching profiles.
     */
    @Synchronized
    fun clearInMemoryCache() {
        volatileLoadedEmail = null
        memoryCache.clear()
        currentlyLoadedEmail = null
        notifyRevisionChanged()
    }

    private fun resolveActiveEmail(context: Context, email: String? = null): String {
        return email?.takeIf { it.isNotBlank() }
            ?: ProfileManager.activeProfileEmail.value?.takeIf { it.isNotBlank() }
            ?: GoogleSignIn.getLastSignedInAccount(context)?.email.orEmpty()
    }

    /**
     * Ensures that the local profile JSON has been loaded into [memoryCache].
     */
    fun ensureLoaded(context: Context, email: String? = null) {
        val resolvedEmail = resolveActiveEmail(context, email)
        if (volatileLoadedEmail == resolvedEmail && currentlyLoadedEmail == resolvedEmail) {
            return
        }
        synchronized(this) {
            if (volatileLoadedEmail == resolvedEmail && currentlyLoadedEmail == resolvedEmail) {
                return
            }

            memoryCache.clear()
            currentlyLoadedEmail = resolvedEmail

            var didDeduplicate = false
            val file = getFile(context, resolvedEmail)
            if (file.exists() && file.length() > 0) {
                try {
                    val rawJson = file.readText(Charsets.UTF_8)
                    val payload = WatchlistPayload.fromJsonString(rawJson)
                    for (item in payload.items) {
                        val key = canonicalKey(item.id, item.title)
                        val existing = memoryCache[key]
                        if (existing == null) {
                            // Check if any existing item has the same normalized title under a different key
                            val altEntry = memoryCache.entries.firstOrNull { (_, v) ->
                                canonicalKey(v.id, v.title) == key
                            }
                            if (altEntry != null) {
                                val merged = mergeDuplicateEntries(altEntry.value, item)
                                memoryCache.remove(altEntry.key)
                                memoryCache[key] = merged
                                didDeduplicate = true
                            } else {
                                if (item.normalizedTitle != key) {
                                    didDeduplicate = true
                                }
                                memoryCache[key] = item.copy(normalizedTitle = key)
                            }
                        } else {
                            // Both exist for this canonical key
                            if (!existing.isDeleted && !item.isDeleted) {
                                memoryCache[key] = mergeDuplicateEntries(existing, item)
                                didDeduplicate = true
                            } else {
                                // Keep newer updatedAt
                                if (item.updatedAt > existing.updatedAt) {
                                    memoryCache[key] = item.copy(normalizedTitle = key)
                                }
                                didDeduplicate = true
                            }
                        }
                    }
                    Log.d(TAG, "Loaded ${memoryCache.size} watchlist entries for profile '$resolvedEmail' (deduplicated=$didDeduplicate)")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to load watchlist from disk: ${e.message}", e)
                }
            }

            volatileLoadedEmail = resolvedEmail

            if (didDeduplicate) {
                persistToDisk(context)
                try {
                    DriveWatchlistSync.getInstance(context).enqueuePush()
                } catch (_: Exception) {}
            }

            notifyRevisionChanged()
        }
    }

    /**
     * Persists current [memoryCache] atomically to local profile storage.
     * On the Main Thread, coalesces rapid writes onto [Dispatchers.IO] (150ms) so UI frames never block.
     */
    private fun persistToDisk(context: Context) {
        val appCtx = context.applicationContext
        if (Looper.myLooper() == Looper.getMainLooper()) {
            synchronized(writeLock) {
                coalescedPersistJob?.cancel()
                coalescedPersistJob = ioScope.launch {
                    delay(150L)
                    persistToDiskInternal(appCtx)
                }
            }
        } else {
            synchronized(writeLock) {
                coalescedPersistJob?.cancel()
                coalescedPersistJob = null
            }
            runBlocking {
                persistToDiskInternal(appCtx)
            }
        }
    }

    private suspend fun persistToDiskInternal(context: Context) {
        diskPersistMutex.withLock {
            writeMemoryCacheToDiskLocked(context)
        }
    }

    private fun writeMemoryCacheToDiskLocked(context: Context) {
        try {
            val email = currentlyLoadedEmail?.takeIf { it.isNotBlank() } ?: resolveActiveEmail(context)
            val file = getFile(context, email)
            val parent = file.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val payload = WatchlistPayload(
                version = 1,
                updatedAt = System.currentTimeMillis(),
                items = memoryCache.values.toList()
            ).toJsonString()
            val tmp = File(parent, "$FILE_NAME.tmp")
            tmp.writeText(payload, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                if (file.exists()) file.delete()
                if (!tmp.renameTo(file)) {
                    file.writeText(payload, Charsets.UTF_8)
                    tmp.delete()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save watchlist to disk: ${e.message}", e)
        }
    }

    /**
     * Atomically populates blank [WatchlistEntry.posterUrl] values in [memoryCache] for a batch
     * of keys, writing `clotube_watchlist.json` once and incrementing [watchlistRevision] at most once.
     */
    suspend fun batchUpdatePosters(
        context: Context,
        posterUpdatesByNormalizedTitle: Map<String, String>
    ): Int = withContext(Dispatchers.IO) {
        if (posterUpdatesByNormalizedTitle.isEmpty()) return@withContext 0
        val appCtx = context.applicationContext
        var updatedCount = 0
        diskPersistMutex.withLock {
            // Build O(1) lookup index once across active cache keys, IDs, and normalized titles
            val keysByAlias = HashMap<String, MutableList<String>>(memoryCache.size * 2)
            for ((k, v) in memoryCache) {
                if (v.isDeleted) continue
                keysByAlias.getOrPut(k) { ArrayList(1) }.add(k)
                val norm = normalizeTitle(v.title)
                if (norm.isNotBlank() && norm != k) {
                    keysByAlias.getOrPut(norm) { ArrayList(1) }.add(k)
                }
                if (v.id.isNotBlank()) {
                    keysByAlias.getOrPut(v.id.trim()) { ArrayList(1) }.add(k)
                }
            }

            for ((rawKey, rawPosterUrl) in posterUpdatesByNormalizedTitle) {
                val cleanPoster = rawPosterUrl.trim()
                if (cleanPoster.isBlank()) continue

                val key = rawKey.trim()
                val targetKeys = keysByAlias[key]
                    ?: keysByAlias[normalizeTitle(key)]
                    ?: continue

                for (cacheKey in targetKeys) {
                    val current = memoryCache[cacheKey]
                    if (current != null && !current.isDeleted && current.posterUrl.isBlank()) {
                        memoryCache[cacheKey] = current.copy(posterUrl = cleanPoster)
                        updatedCount++
                    }
                }
            }

            if (updatedCount > 0) {
                writeMemoryCacheToDiskLocked(appCtx)
            }
        }
        if (updatedCount > 0) {
            notifyRevisionChanged()
        }
        updatedCount
    }

    /**
     * Retrieves an active entry by ID or normalized title.
     * Returns null if missing or marked as deleted.
     */
    fun getEntry(id: String, title: String): WatchlistEntry? {
        val safeId = id.trim()
        val normTitle = normalizeTitle(title)
        val key = canonicalKey(id, title)

        // 1. Direct match by canonical key
        memoryCache[key]?.let { if (!it.isDeleted) return it }

        // 2. Direct match by id
        for (entry in memoryCache.values) {
            if (entry.id == safeId && !entry.isDeleted) {
                return entry
            }
        }

        // 3. Fallback match by normalized title
        if (normTitle.isNotBlank()) {
            for (entry in memoryCache.values) {
                if (canonicalKey(entry.id, entry.title) == normTitle && !entry.isDeleted) {
                    return entry
                }
            }
        }

        return null
    }

    /**
     * Retrieves the current WatchlistStatus for the given media item.
     */
    fun getStatus(id: String, title: String): WatchlistStatus {
        return getEntry(id, title)?.status ?: WatchlistStatus.UNWATCHED
    }

    /**
     * Updates or sets the status of a watchlist item.
     * If status == UNWATCHED, writes a deletion tombstone so remote devices delete it deterministically.
     */
    @Synchronized
    fun setStatus(
        context: Context,
        id: String,
        title: String,
        mediaType: WatchlistMediaType,
        status: WatchlistStatus,
        posterUrl: String = "",
        backdropUrl: String = "",
        year: String = "",
        genre: String = ""
    ) {
        ensureLoaded(context)

        val safeId = id.trim().ifBlank { title.trim() }
        val safeTitle = title.trim().ifBlank { id.trim() }
        val normTitle = normalizeTitle(safeTitle)
        val key = canonicalKey(safeId, safeTitle)

        // Find existing or any duplicates matching safeId or normTitle
        val matchingEntries = memoryCache.entries.filter { (k, v) ->
            k == key || v.id == safeId || (normTitle.isNotBlank() && canonicalKey(v.id, v.title) == key)
        }

        val existing = matchingEntries.maxByOrNull { it.value.updatedAt }?.value

        // Remove any stale duplicate keys from memoryCache
        for (entry in matchingEntries) {
            if (entry.key != key) {
                memoryCache.remove(entry.key)
            }
        }

        val now = System.currentTimeMillis()
        val effectiveAddedAt = existing?.addedAt?.takeIf { it > 0L } ?: now
        val effectiveId = if (existing != null) pickPreferredId(safeId, existing.id) else safeId

        val effectivePoster = posterUrl.ifBlank { existing?.posterUrl.orEmpty() }
        val effectiveBackdrop = backdropUrl.ifBlank { existing?.backdropUrl.orEmpty() }
        val effectiveYear = year.ifBlank { existing?.year.orEmpty() }
        val effectiveGenre = genre.ifBlank { existing?.genre.orEmpty() }
        val effectiveTitle = if (existing != null) pickCleanerTitle(existing.title, safeTitle) else safeTitle

        val updatedEntry = if (status == WatchlistStatus.UNWATCHED) {
            // Tombstone deletion entry
            WatchlistEntry(
                id = effectiveId,
                normalizedTitle = normTitle.ifBlank { key },
                title = effectiveTitle,
                mediaType = mediaType,
                status = WatchlistStatus.UNWATCHED,
                posterUrl = effectivePoster,
                backdropUrl = effectiveBackdrop,
                year = effectiveYear,
                genre = effectiveGenre,
                addedAt = effectiveAddedAt,
                updatedAt = now,
                isDeleted = true
            )
        } else {
            // Active entry
            WatchlistEntry(
                id = effectiveId,
                normalizedTitle = normTitle.ifBlank { key },
                title = effectiveTitle,
                mediaType = mediaType,
                status = status,
                posterUrl = effectivePoster,
                backdropUrl = effectiveBackdrop,
                year = effectiveYear,
                genre = effectiveGenre,
                addedAt = effectiveAddedAt,
                updatedAt = now,
                isDeleted = false
            )
        }

        memoryCache[key] = updatedEntry
        persistToDisk(context)
        notifyRevisionChanged()

        // Trigger debounced cloud synchronization
        try {
            DriveWatchlistSync.getInstance(context).enqueuePush()
        } catch (e: Exception) {
            Log.w(TAG, "Could not enqueue DriveWatchlistSync push: ${e.message}")
        }
    }

    /**
     * Adds an off-Drive custom title to the watchlist (or updates an existing active entry
     * sharing the same normalized title and media type).
     */
    suspend fun addCustomTitle(
        context: Context,
        title: String,
        mediaType: WatchlistMediaType,
        status: WatchlistStatus = WatchlistStatus.WATCH_LATER,
        year: String = "",
        genre: String = ""
    ): WatchlistEntry = withContext(Dispatchers.IO) {
        addCustomTitleSync(context, title, mediaType, status, year, genre)
    }

    @Synchronized
    private fun addCustomTitleSync(
        context: Context,
        title: String,
        mediaType: WatchlistMediaType,
        status: WatchlistStatus,
        year: String,
        genre: String
    ): WatchlistEntry {
        ensureLoaded(context)
        val cleanTitle = title.trim().ifBlank { "Untitled" }
        val normTitle = normalizeTitle(cleanTitle)
        val now = System.currentTimeMillis()

        val existingEntry = memoryCache.entries.firstOrNull { (_, v) ->
            !v.isDeleted &&
                v.mediaType == mediaType &&
                ((normTitle.isNotBlank() && (v.normalizedTitle == normTitle || normalizeTitle(v.title) == normTitle)) ||
                    v.title.equals(cleanTitle, ignoreCase = true))
        }

        val resultEntry = if (existingEntry != null) {
            val existing = existingEntry.value
            val effectiveKey = normTitle.ifBlank { existingEntry.key }
            val updated = existing.copy(
                normalizedTitle = effectiveKey,
                status = status,
                year = year.trim().ifBlank { existing.year },
                genre = genre.trim().ifBlank { existing.genre },
                updatedAt = now,
                isDeleted = false
            )
            if (existingEntry.key != effectiveKey) {
                memoryCache.remove(existingEntry.key)
            }
            memoryCache[effectiveKey] = updated
            updated
        } else {
            val customId = "custom_${UUID.randomUUID()}"
            val effectiveKey = normTitle.ifBlank { customId }
            val created = WatchlistEntry(
                id = customId,
                normalizedTitle = effectiveKey,
                title = cleanTitle,
                mediaType = mediaType,
                status = status,
                posterUrl = "",
                backdropUrl = "",
                year = year.trim(),
                genre = genre.trim(),
                addedAt = now,
                updatedAt = now,
                isDeleted = false
            )
            memoryCache[effectiveKey] = created
            created
        }

        persistToDisk(context)
        notifyRevisionChanged()
        try {
            DriveWatchlistSync.getInstance(context).enqueuePush()
        } catch (e: Exception) {
            Log.w(TAG, "Could not enqueue DriveWatchlistSync push after addCustomTitle: ${e.message}")
        }
        return resultEntry
    }

    /**
     * Updates an existing active watchlist entry's title, media type, or status by [entryId].
     */
    suspend fun updateEntryById(
        context: Context,
        entryId: String,
        newTitle: String? = null,
        newMediaType: WatchlistMediaType? = null,
        newStatus: WatchlistStatus? = null
    ): WatchlistEntry? = withContext(Dispatchers.IO) {
        updateEntryByIdSync(context, entryId, newTitle, newMediaType, newStatus)
    }

    @Synchronized
    private fun updateEntryByIdSync(
        context: Context,
        entryId: String,
        newTitle: String?,
        newMediaType: WatchlistMediaType?,
        newStatus: WatchlistStatus?
    ): WatchlistEntry? {
        ensureLoaded(context)
        val safeId = entryId.trim()
        if (safeId.isBlank()) return null

        val normTarget = normalizeTitle(safeId)
        val matched = memoryCache.entries.firstOrNull { (k, v) ->
            !v.isDeleted && (
                v.id == safeId ||
                    k == safeId ||
                    (normTarget.isNotBlank() && (v.normalizedTitle == normTarget || normalizeTitle(v.title) == normTarget))
                )
        } ?: return null

        val existing = matched.value
        val updatedTitle = newTitle?.trim()?.takeIf { it.isNotBlank() } ?: existing.title
        val updatedNorm = normalizeTitle(updatedTitle).ifBlank { existing.id }
        val updatedEntry = existing.copy(
            title = updatedTitle,
            normalizedTitle = updatedNorm,
            mediaType = newMediaType ?: existing.mediaType,
            status = newStatus ?: existing.status,
            updatedAt = System.currentTimeMillis()
        )

        if (matched.key != updatedNorm) {
            memoryCache.remove(matched.key)
        }
        memoryCache[updatedNorm] = updatedEntry
        persistToDisk(context)
        notifyRevisionChanged()
        try {
            DriveWatchlistSync.getInstance(context).enqueuePush()
        } catch (e: Exception) {
            Log.w(TAG, "Could not enqueue DriveWatchlistSync push after updateEntryById: ${e.message}")
        }
        return updatedEntry
    }

    /**
     * Quick toggle helper: switches between WATCH_LATER and UNWATCHED.
     */
    fun toggleWatchLater(
        context: Context,
        id: String,
        title: String,
        mediaType: WatchlistMediaType,
        posterUrl: String = "",
        backdropUrl: String = "",
        year: String = "",
        genre: String = ""
    ) {
        val currentStatus = getStatus(id, title)
        val newStatus = if (currentStatus == WatchlistStatus.WATCH_LATER) {
            WatchlistStatus.UNWATCHED
        } else {
            WatchlistStatus.WATCH_LATER
        }
        setStatus(
            context = context,
            id = id,
            title = title,
            mediaType = mediaType,
            status = newStatus,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            year = year,
            genre = genre
        )
    }

    /**
     * Removes an item from the watchlist by setting it to UNWATCHED (writing a tombstone).
     */
    fun removeFromWatchlist(
        context: Context,
        id: String,
        title: String,
        mediaType: WatchlistMediaType
    ) {
        setStatus(
            context = context,
            id = id,
            title = title,
            mediaType = mediaType,
            status = WatchlistStatus.UNWATCHED
        )
    }

    /**
     * Returns all active watchlist items, optionally filtered by status, deduplicated by
     * canonical title identity, and sorted descending by updatedAt.
     */
    fun getActiveItems(filter: WatchlistStatus? = null): List<WatchlistEntry> {
        val activeList = memoryCache.values.asSequence()
            .filter { !it.isDeleted && it.status != WatchlistStatus.UNWATCHED }
            .filter { filter == null || it.status == filter }
            .toList()

        // Group by canonical key to guarantee no duplicates in active items
        val dedupedMap = LinkedHashMap<String, WatchlistEntry>()
        for (item in activeList) {
            val key = canonicalKey(item.id, item.title)
            val existing = dedupedMap[key]
            if (existing == null) {
                dedupedMap[key] = item
            } else {
                dedupedMap[key] = mergeDuplicateEntries(existing, item)
            }
        }

        return dedupedMap.values.sortedByDescending { it.updatedAt }
    }

    /**
     * Deterministic Last-Write-Wins (LWW) merge of remote entries into local state,
     * ensuring duplicate entries collapsing to the same canonical key are merged.
     */
    @Synchronized
    fun mergeRemoteEntries(context: Context, remoteItems: List<WatchlistEntry>): Boolean {
        ensureLoaded(context)
        var modified = false

        for (remote in remoteItems) {
            val key = canonicalKey(remote.id, remote.title)

            // Look up existing local entry by canonical key or matching normalized title/id
            val existingEntry = memoryCache.entries.firstOrNull { (k, v) ->
                k == key || v.id == remote.id || canonicalKey(v.id, v.title) == key
            }

            if (existingEntry == null) {
                // Adopt remote entry unconditionally (including tombstones)
                memoryCache[key] = remote.copy(normalizedTitle = key)
                modified = true
            } else {
                val existingKey = existingEntry.key
                val local = existingEntry.value

                if (!local.isDeleted && !remote.isDeleted) {
                    val merged = mergeDuplicateEntries(local, remote)
                    if (existingKey != key) {
                        memoryCache.remove(existingKey)
                        modified = true
                    }
                    if (merged != local) {
                        modified = true
                    }
                    memoryCache[key] = merged
                } else {
                    // Last-Write-Wins: newer timestamp wins unconditionally (or tombstone on tie)
                    if (remote.updatedAt > local.updatedAt ||
                        (remote.updatedAt == local.updatedAt && remote.isDeleted && !local.isDeleted)
                    ) {
                        val preferredId = pickPreferredId(remote.id, local.id)
                        if (existingKey != key) {
                            memoryCache.remove(existingKey)
                        }
                        memoryCache[key] = remote.copy(
                            id = preferredId,
                            normalizedTitle = key
                        )
                        modified = true
                    }
                }
            }
        }

        if (modified) {
            persistToDisk(context)
            notifyRevisionChanged()
            Log.i(TAG, "Merged remote watchlist payload: ${remoteItems.size} items processed, local cache updated")
        }

        return modified
    }

    /**
     * Returns a snapshot of all cached watchlist entries (including deletion tombstones).
     */
    fun snapshotAllEntries(): List<WatchlistEntry> = memoryCache.values.toList()

    /**
     * Serializes current memory state into a full WatchlistPayload JSON string.
     */
    fun buildPayloadJson(): String {
        return buildPayloadSnapshot().first
    }

    /**
     * Returns a pair of (serializedJson, deterministicItemsHash) where the hash is computed
     * exclusively over the sorted items array (excluding volatile root updatedAt).
     */
    fun buildPayloadSnapshot(): Pair<String, String> {
        val payload = WatchlistPayload(
            version = 1,
            updatedAt = System.currentTimeMillis(),
            items = memoryCache.values.toList()
        )
        return payload.toJsonString() to payload.computeItemsHash()
    }

    /**
     * Automatically promotes a completed movie to [WatchlistStatus.WATCHED] unless the user
     * explicitly removed it or marked it [WatchlistStatus.REWATCH] at or after [completionTimestampMs].
     * Also upgrades temporary external/UUID IDs to canonical Google Drive [driveId]s.
     *
     * @return true if the watchlist cache was created or updated, false otherwise.
     */
    @Synchronized
    fun autoMarkMovieWatched(
        context: Context,
        driveId: String,
        title: String,
        posterUrl: String = "",
        backdropUrl: String = "",
        year: String = "",
        genre: String = "",
        completionTimestampMs: Long = System.currentTimeMillis()
    ): Boolean {
        ensureLoaded(context)

        val safeDriveId = driveId.trim()
        val safeTitle = title.trim().ifBlank { safeDriveId }
        if (safeDriveId.isBlank() && safeTitle.isBlank()) return false

        val normTitle = normalizeTitle(safeTitle)
        val key = canonicalKey(safeDriveId, safeTitle)

        val matchingEntries = memoryCache.entries.filter { (k, v) ->
            k == key ||
                (safeDriveId.isNotBlank() && v.id == safeDriveId) ||
                (normTitle.isNotBlank() && (v.normalizedTitle == normTitle || canonicalKey(v.id, v.title) == normTitle))
        }

        val existing = matchingEntries.maxByOrNull { it.value.updatedAt }?.value

        // Timestamp-fenced safety guards: preserve manual user decisions made at or after completion
        if (existing != null && existing.isDeleted && existing.updatedAt >= completionTimestampMs) {
            return false
        }
        if (existing != null && !existing.isDeleted && existing.status == WatchlistStatus.REWATCH && existing.updatedAt >= completionTimestampMs) {
            return false
        }
        if (existing != null && !existing.isDeleted && existing.status == WatchlistStatus.WATCHED &&
            (safeDriveId.isBlank() || existing.id == safeDriveId || !isTemporaryExternalId(existing.id))
        ) {
            return false
        }

        for (entry in matchingEntries) {
            if (entry.key != key) {
                memoryCache.remove(entry.key)
            }
        }

        val effectiveId = pickPreferredId(safeDriveId, existing?.id.orEmpty()).ifBlank { safeDriveId }
        val effectiveTitle = if (existing != null) pickCleanerTitle(existing.title, safeTitle) else safeTitle
        val effectiveNormTitle = normalizeTitle(effectiveTitle).ifBlank { key }
        val effectivePoster = existing?.posterUrl?.takeIf { it.isNotBlank() } ?: posterUrl.trim()
        val effectiveBackdrop = existing?.backdropUrl?.takeIf { it.isNotBlank() } ?: backdropUrl.trim()
        val effectiveYear = existing?.year?.takeIf { it.isNotBlank() } ?: year.trim()
        val effectiveGenre = existing?.genre?.takeIf { it.isNotBlank() } ?: genre.trim()
        val effectiveAddedAt = matchingEntries
            .mapNotNull { it.value.addedAt.takeIf { ts -> ts > 0L } }
            .minOrNull()
            ?: completionTimestampMs
        val effectiveUpdatedAt = maxOf(completionTimestampMs, (existing?.updatedAt ?: 0L) + 1L)

        memoryCache[key] = WatchlistEntry(
            id = effectiveId,
            normalizedTitle = effectiveNormTitle,
            title = effectiveTitle,
            mediaType = WatchlistMediaType.MOVIE,
            status = WatchlistStatus.WATCHED,
            posterUrl = effectivePoster,
            backdropUrl = effectiveBackdrop,
            year = effectiveYear,
            genre = effectiveGenre,
            addedAt = effectiveAddedAt,
            updatedAt = effectiveUpdatedAt,
            isDeleted = false
        )

        persistToDisk(context)
        notifyRevisionChanged()
        return true
    }

    /**
     * Scans watch history (both active RAM entries and archive) for completed non-series movies
     * and promotes them to [WatchlistStatus.WATCHED] in WatchlistManager.
     *
     * @return true if any watchlist entry was promoted or updated.
     */
    fun reconcileCompletedMoviesFromHistory(
        context: Context,
        movies: List<com.clotube.app.model.Movie> = emptyList()
    ): Boolean {
        ensureLoaded(context)
        val moviesById = movies.associateBy { it.id }

        val completedMovies = LinkedHashMap<String, Pair<Long, String>>()

        val entries = AndroidWatchHistoryManager.snapshotEntries()
        for ((keyName, entry) in entries) {
            if (keyName.endsWith("_timestamp") && !keyName.startsWith("series_resume_") && !keyName.startsWith("global_")) {
                val fileId = keyName.removeSuffix("_timestamp")
                if (fileId.isBlank()) continue
                val ts = (entry.value as? Number)?.toLong() ?: 0L
                if (ts <= 0L) continue

                val isSeries = (entries["${fileId}_is_series"]?.value as? Boolean) == true ||
                    !(entries["${fileId}_series_id"]?.value as? String).isNullOrBlank() ||
                    ((entries["${fileId}_season_num"]?.value as? Number)?.toInt() ?: 0) > 0 ||
                    ((entries["${fileId}_episode_num"]?.value as? Number)?.toInt() ?: 0) > 0
                if (isSeries) continue

                val explicitWatched = entries["${fileId}_is_watched"]?.value as? Boolean
                val pos = (entries["${fileId}_pos"]?.value as? Number)?.toLong() ?: 0L
                val dur = (entries["${fileId}_dur"]?.value as? Number)?.toLong() ?: 0L
                val frac = (entries["${fileId}_fraction"]?.value as? Number)?.toFloat()
                    ?: if (dur > 0L) (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f) else 0f
                val isWatched = explicitWatched ?: (frac >= 0.90f)
                if (!isWatched) continue

                val rawTitle = (entries["${fileId}_title"]?.value as? String).orEmpty()
                val existing = completedMovies[fileId]
                if (existing == null || ts >= existing.first) {
                    completedMovies[fileId] = ts to rawTitle.ifBlank { existing?.second.orEmpty() }
                }
            }
        }

        val archivedItems = AndroidWatchHistoryManager.snapshotArchivedItems()
        for (entity in archivedItems.values) {
            if (entity.id.isBlank() || entity.isSeries || entity.timestamp <= 0L) continue
            val isWatched = entity.isWatched || entity.progressFraction >= 0.90f
            if (!isWatched) continue

            val existing = completedMovies[entity.id]
            if (existing == null || entity.timestamp >= existing.first) {
                completedMovies[entity.id] = entity.timestamp to entity.title.ifBlank { existing?.second.orEmpty() }
            }
        }

        var anyPromoted = false
        for ((fileId, tsAndTitle) in completedMovies) {
            val (ts, rawTitle) = tsAndTitle
            val matchedMovie = moviesById[fileId]
            val resolvedTitle = matchedMovie?.title?.takeIf { it.isNotBlank() } ?: rawTitle.trim()
            if (resolvedTitle.isBlank()) continue

            val resolvedPoster = matchedMovie?.thumbnailUrl?.takeIf {
                it.isNotBlank() && !com.clotube.app.data.metadata.OnlineMetadataResolver.isDriveVideoFrameUrl(it)
            }.orEmpty()
            val resolvedYear = matchedMovie?.let {
                com.clotube.app.data.metadata.GlobalCatalogSearchEngine.extractYear(it.title)
                    .ifBlank { com.clotube.app.data.metadata.GlobalCatalogSearchEngine.extractYear(it.fileName) }
            }.orEmpty()
            val resolvedGenre = matchedMovie?.genre.orEmpty()

            if (autoMarkMovieWatched(
                    context = context,
                    driveId = fileId,
                    title = resolvedTitle,
                    posterUrl = resolvedPoster,
                    year = resolvedYear,
                    genre = resolvedGenre,
                    completionTimestampMs = ts
                )
            ) {
                anyPromoted = true
            }
        }

        return anyPromoted
    }

    /**
     * Clears all local profile data and resets cache.
     */
    @Synchronized
    fun clearAll(context: Context) {
        volatileLoadedEmail = null
        memoryCache.clear()
        try {
            val email = currentlyLoadedEmail?.takeIf { it.isNotBlank() } ?: resolveActiveEmail(context)
            getFile(context, email).delete()
        } catch (_: Exception) {}
        currentlyLoadedEmail = null
        notifyRevisionChanged()
    }
}
