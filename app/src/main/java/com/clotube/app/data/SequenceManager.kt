package com.clotube.app.data

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import com.clotube.app.model.Movie
import com.clotube.app.model.TvSeries
import com.clotube.app.model.WatchlistMediaType
import com.clotube.app.model.WatchlistStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

data class SequenceStep(
    val id: String,
    val title: String,
    val normalizedTitle: String = WatchlistManager.normalizeTitle(title),
    val year: Int? = null,
    val releaseDate: String = "",
    val mediaType: String = "movie",
    val posterUrl: String = "",
    val imdbId: String = "",
    val tmdbId: String = "",
    val driveFileId: String = "",
    val orderIndex: Int = 0,
    val isWatched: Boolean = false
)

data class WatchSequence(
    val id: String,
    val name: String,
    val presetId: String? = null,
    val items: List<SequenceStep>,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val isDeleted: Boolean = false,
    val deletedAt: Long = 0L
)

data class StudioPresetSlate(
    val presetId: String,
    val name: String,
    val studio: String,
    val keywords: List<String>,
    val entries: List<SequenceStep>
)

data class SequenceNextMatch(
    val sequenceId: String,
    val sequenceName: String,
    val currentStepIndex: Int,
    val totalSteps: Int,
    val nextStep: SequenceStep
)

/**
 * Profile-scoped Watchlist Sequences Engine with 7 built-in studio release-order slates,
 * 3-tier franchise auto-discovery (Studio Presets -> TMDB Collections -> Cinemeta/IMDb),
 * Drive/WatchHistory reconciliation, and LWW tombstone synchronization.
 */
@Keep
@Immutable
data class NextSequenceStepMatch(
    val sequenceId: String,
    val sequenceName: String,
    val nextStepIndex: Int,
    val totalSteps: Int,
    val nextStep: SequenceStep
)

object SequenceManager {

    private const val TAG = "SequenceManager"
    private const val FILE_NAME = "clotube_sequences.json"
    private const val TMDB_API_KEY = "84148a68b492c79f33269f8323e0702e"

    private val ioMutex = Mutex()
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val _sequences = MutableStateFlow<List<WatchSequence>>(emptyList())
    val sequences: StateFlow<List<WatchSequence>> = _sequences.asStateFlow()

    @Volatile
    private var loadedProfileKey: String? = null

    @Volatile
    private var cachedDriveMovies: List<Movie> = emptyList()

    @Volatile
    private var cachedDriveSeries: List<TvSeries> = emptyList()

    private fun step(
        id: String,
        title: String,
        year: Int,
        releaseDate: String,
        orderIndex: Int,
        mediaType: String = "movie"
    ): SequenceStep = SequenceStep(
        id = id,
        title = title,
        normalizedTitle = WatchlistManager.normalizeTitle(title),
        year = year,
        releaseDate = releaseDate,
        mediaType = mediaType,
        orderIndex = orderIndex
    )

    val STUDIO_PRESETS: List<StudioPresetSlate> = listOf(
        StudioPresetSlate(
            presetId = "mcu_release",
            name = "Marvel Cinematic Universe",
            studio = "Marvel Studios",
            keywords = listOf("mcu", "marvel", "avengers", "iron man", "captain america", "thor", "guardians of the galaxy", "spider-man", "black panther", "doctor strange", "ant-man"),
            entries = listOf(
                step("mcu_01", "Iron Man", 2008, "2008-05-02", 0),
                step("mcu_02", "The Incredible Hulk", 2008, "2008-06-13", 1),
                step("mcu_03", "Iron Man 2", 2010, "2010-05-07", 2),
                step("mcu_04", "Thor", 2011, "2011-05-06", 3),
                step("mcu_05", "Captain America: The First Avenger", 2011, "2011-07-22", 4),
                step("mcu_06", "The Avengers", 2012, "2012-05-04", 5),
                step("mcu_07", "Iron Man 3", 2013, "2013-05-03", 6),
                step("mcu_08", "Thor: The Dark World", 2013, "2013-11-08", 7),
                step("mcu_09", "Captain America: The Winter Soldier", 2014, "2014-04-04", 8),
                step("mcu_10", "Guardians of the Galaxy", 2014, "2014-08-01", 9),
                step("mcu_11", "Avengers: Age of Ultron", 2015, "2015-05-01", 10),
                step("mcu_12", "Ant-Man", 2015, "2015-07-17", 11),
                step("mcu_13", "Captain America: Civil War", 2016, "2016-05-06", 12),
                step("mcu_14", "Doctor Strange", 2016, "2016-11-04", 13),
                step("mcu_15", "Guardians of the Galaxy Vol. 2", 2017, "2017-05-05", 14),
                step("mcu_16", "Spider-Man: Homecoming", 2017, "2017-07-07", 15),
                step("mcu_17", "Thor: Ragnarok", 2017, "2017-11-03", 16),
                step("mcu_18", "Black Panther", 2018, "2018-02-16", 17),
                step("mcu_19", "Avengers: Infinity War", 2018, "2018-04-27", 18),
                step("mcu_20", "Ant-Man and the Wasp", 2018, "2018-07-06", 19),
                step("mcu_21", "Captain Marvel", 2019, "2019-03-08", 20),
                step("mcu_22", "Avengers: Endgame", 2019, "2019-04-26", 21),
                step("mcu_23", "Spider-Man: Far From Home", 2019, "2019-07-02", 22),
                step("mcu_24", "Black Widow", 2021, "2021-07-09", 23),
                step("mcu_25", "Shang-Chi and the Legend of the Ten Rings", 2021, "2021-09-03", 24),
                step("mcu_26", "Eternals", 2021, "2021-11-05", 25),
                step("mcu_27", "Spider-Man: No Way Home", 2021, "2021-12-17", 26),
                step("mcu_28", "Doctor Strange in the Multiverse of Madness", 2022, "2022-05-06", 27),
                step("mcu_29", "Thor: Love and Thunder", 2022, "2022-07-08", 28),
                step("mcu_30", "Werewolf by Night", 2022, "2022-10-07", 29),
                step("mcu_31", "Black Panther: Wakanda Forever", 2022, "2022-11-11", 30),
                step("mcu_32", "The Guardians of the Galaxy Holiday Special", 2022, "2022-11-25", 31),
                step("mcu_33", "Ant-Man and the Wasp: Quantumania", 2023, "2023-02-17", 32),
                step("mcu_34", "Guardians of the Galaxy Vol. 3", 2023, "2023-05-05", 33),
                step("mcu_35", "The Marvels", 2023, "2023-11-10", 34),
                step("mcu_36", "Deadpool & Wolverine", 2024, "2024-07-26", 35),
                step("mcu_37", "Captain America: Brave New World", 2025, "2025-02-14", 36),
                step("mcu_38", "Thunderbolts*", 2025, "2025-05-02", 37),
                step("mcu_39", "The Fantastic Four: First Steps", 2025, "2025-07-25", 38)
            )
        ),
        StudioPresetSlate(
            presetId = "star_wars_release",
            name = "Star Wars (Release Order)",
            studio = "Lucasfilm",
            keywords = listOf("star wars", "skywalker", "lucasfilm", "rogue one", "jedi", "sith", "empire strikes back"),
            entries = listOf(
                step("sw_01", "Star Wars: Episode IV - A New Hope", 1977, "1977-05-25", 0),
                step("sw_02", "Star Wars: Episode V - The Empire Strikes Back", 1980, "1980-05-21", 1),
                step("sw_03", "Star Wars: Episode VI - Return of the Jedi", 1983, "1983-05-25", 2),
                step("sw_04", "Star Wars: Episode I - The Phantom Menace", 1999, "1999-05-19", 3),
                step("sw_05", "Star Wars: Episode II - Attack of the Clones", 2002, "2002-05-16", 4),
                step("sw_06", "Star Wars: Episode III - Revenge of the Sith", 2005, "2005-05-19", 5),
                step("sw_07", "Star Wars: The Force Awakens", 2015, "2015-12-18", 6),
                step("sw_08", "Rogue One: A Star Wars Story", 2016, "2016-12-16", 7),
                step("sw_09", "Star Wars: The Last Jedi", 2017, "2017-12-15", 8),
                step("sw_10", "Solo: A Star Wars Story", 2018, "2018-05-25", 9),
                step("sw_11", "Star Wars: Episode IX - The Rise of Skywalker", 2019, "2019-12-20", 10)
            )
        ),
        StudioPresetSlate(
            presetId = "wizarding_world_release",
            name = "Wizarding World",
            studio = "Warner Bros.",
            keywords = listOf("wizarding world", "harry potter", "fantastic beasts", "hogwarts", "dumbledore"),
            entries = listOf(
                step("ww_01", "Harry Potter and the Sorcerer's Stone", 2001, "2001-11-16", 0),
                step("ww_02", "Harry Potter and the Chamber of Secrets", 2002, "2002-11-15", 1),
                step("ww_03", "Harry Potter and the Prisoner of Azkaban", 2004, "2004-06-04", 2),
                step("ww_04", "Harry Potter and the Goblet of Fire", 2005, "2005-11-18", 3),
                step("ww_05", "Harry Potter and the Order of the Phoenix", 2007, "2007-07-11", 4),
                step("ww_06", "Harry Potter and the Half-Blood Prince", 2009, "2009-07-15", 5),
                step("ww_07", "Harry Potter and the Deathly Hallows: Part 1", 2010, "2010-11-19", 6),
                step("ww_08", "Harry Potter and the Deathly Hallows: Part 2", 2011, "2011-07-15", 7),
                step("ww_09", "Fantastic Beasts and Where to Find Them", 2016, "2016-11-18", 8),
                step("ww_10", "Fantastic Beasts: The Crimes of Grindelwald", 2018, "2018-11-16", 9),
                step("ww_11", "Fantastic Beasts: The Secrets of Dumbledore", 2022, "2022-04-15", 10)
            )
        ),
        StudioPresetSlate(
            presetId = "john_wick_release",
            name = "John Wick",
            studio = "Lionsgate",
            keywords = listOf("john wick", "parabellum", "ballerina"),
            entries = listOf(
                step("jw_01", "John Wick", 2014, "2014-10-24", 0),
                step("jw_02", "John Wick: Chapter 2", 2017, "2017-02-10", 1),
                step("jw_03", "John Wick: Chapter 3 - Parabellum", 2019, "2019-05-17", 2),
                step("jw_04", "John Wick: Chapter 4", 2023, "2023-03-24", 3),
                step("jw_05", "Ballerina", 2025, "2025-06-06", 4)
            )
        ),
        StudioPresetSlate(
            presetId = "mission_impossible_release",
            name = "Mission: Impossible",
            studio = "Paramount Pictures",
            keywords = listOf("mission impossible", "mission: impossible", "ethan hunt", "ghost protocol", "rogue nation", "dead reckoning", "final reckoning"),
            entries = listOf(
                step("mi_01", "Mission: Impossible", 1996, "1996-05-22", 0),
                step("mi_02", "Mission: Impossible 2", 2000, "2000-05-24", 1),
                step("mi_03", "Mission: Impossible III", 2006, "2006-05-05", 2),
                step("mi_04", "Mission: Impossible - Ghost Protocol", 2011, "2011-12-21", 3),
                step("mi_05", "Mission: Impossible - Rogue Nation", 2015, "2015-07-31", 4),
                step("mi_06", "Mission: Impossible - Fallout", 2018, "2018-07-27", 5),
                step("mi_07", "Mission: Impossible - Dead Reckoning Part One", 2023, "2023-07-12", 6),
                step("mi_08", "Mission: Impossible - The Final Reckoning", 2025, "2025-05-23", 7)
            )
        ),
        StudioPresetSlate(
            presetId = "dark_knight_release",
            name = "The Dark Knight Trilogy",
            studio = "DC / Warner Bros.",
            keywords = listOf("dark knight", "batman begins", "dark knight rises", "nolan batman"),
            entries = listOf(
                step("tdk_01", "Batman Begins", 2005, "2005-06-15", 0),
                step("tdk_02", "The Dark Knight", 2008, "2008-07-18", 1),
                step("tdk_03", "The Dark Knight Rises", 2012, "2012-07-20", 2)
            )
        ),
        StudioPresetSlate(
            presetId = "lotr_release",
            name = "The Lord of the Rings",
            studio = "New Line Cinema",
            keywords = listOf("lord of the rings", "lotr", "fellowship of the ring", "two towers", "return of the king", "middle earth"),
            entries = listOf(
                step("lotr_01", "The Lord of the Rings: The Fellowship of the Ring", 2001, "2001-12-19", 0),
                step("lotr_02", "The Lord of the Rings: The Two Towers", 2002, "2002-12-18", 1),
                step("lotr_03", "The Lord of the Rings: The Return of the King", 2003, "2003-12-17", 2)
            )
        )
    )

    private fun resolveProfileEmail(context: Context): String? {
        val appCtx = context.applicationContext
        ProfileManager.ensureLoadedSync(appCtx)
        return ProfileManager.activeProfileEmail.value
    }

    private fun getSequencesFile(context: Context, email: String? = null): File {
        val appCtx = context.applicationContext
        val resolvedEmail = email ?: resolveProfileEmail(appCtx)
        val dir = ProfileManager.getProfileDir(appCtx, resolvedEmail)
        return File(dir, FILE_NAME)
    }

    fun normalizeEpochMillis(rawTimestamp: Long): Long {
        if (rawTimestamp <= 0L) return 0L
        return if (rawTimestamp < 10_000_000_000L) rawTimestamp * 1000L else rawTimestamp
    }

    fun parseStepJson(obj: JSONObject, fallbackIndex: Int = 0): SequenceStep? {
        val title = obj.optString("title", "").trim()
        val rawId = obj.optString("id", "").trim()
        if (title.isBlank() && rawId.isBlank()) return null

        val effectiveTitle = title.ifBlank { rawId }
        val effectiveId = rawId.ifBlank { UUID.randomUUID().toString() }
        val yearVal = obj.optInt("year", 0).takeIf { it > 0 }
        val releaseDate = obj.optString("releaseDate", obj.optString("release_date", "")).trim()
        val derivedYear = yearVal ?: releaseDate.take(4).toIntOrNull()

        return SequenceStep(
            id = effectiveId,
            title = effectiveTitle,
            normalizedTitle = WatchlistManager.normalizeTitle(effectiveTitle).ifBlank { effectiveId },
            year = derivedYear,
            releaseDate = releaseDate,
            mediaType = obj.optString("mediaType", "movie").trim().ifBlank { "movie" },
            posterUrl = obj.optString("posterUrl", "").trim(),
            imdbId = obj.optString("imdbId", "").trim(),
            tmdbId = obj.optString("tmdbId", "").trim(),
            driveFileId = obj.optString("driveFileId", "").trim(),
            orderIndex = obj.optInt("orderIndex", fallbackIndex),
            isWatched = obj.optBoolean("isWatched", false)
        )
    }

    fun stepToJson(step: SequenceStep): JSONObject = JSONObject().apply {
        put("id", step.id)
        put("title", step.title)
        put("normalizedTitle", step.normalizedTitle.ifBlank { WatchlistManager.normalizeTitle(step.title) })
        if (step.year != null && step.year > 0) {
            put("year", step.year)
        }
        put("releaseDate", step.releaseDate)
        put("mediaType", step.mediaType)
        put("posterUrl", step.posterUrl)
        put("imdbId", step.imdbId)
        put("tmdbId", step.tmdbId)
        put("driveFileId", step.driveFileId)
        put("orderIndex", step.orderIndex)
        put("isWatched", step.isWatched)
    }

    fun parseSequenceJson(obj: JSONObject): WatchSequence? {
        val id = obj.optString("id", "").trim()
        val name = obj.optString("name", "").trim()
        if (id.isBlank() && name.isBlank()) return null

        val effectiveId = id.ifBlank { UUID.randomUUID().toString() }
        val effectiveName = name.ifBlank { "Untitled Sequence" }
        val presetId = obj.optString("presetId", "").trim().ifBlank { null }

        val stepsArray = obj.optJSONArray("items") ?: obj.optJSONArray("steps") ?: JSONArray()
        val parsedSteps = ArrayList<SequenceStep>(stepsArray.length())
        for (i in 0 until stepsArray.length()) {
            stepsArray.optJSONObject(i)?.let { stepObj ->
                parseStepJson(stepObj, i)?.let { parsedSteps.add(it) }
            }
        }
        val indexedSteps = parsedSteps
            .sortedBy { it.orderIndex }
            .mapIndexed { idx, s -> s.copy(orderIndex = idx) }

        val isDeleted = obj.optBoolean("isDeleted", false)
        val createdAt = normalizeEpochMillis(obj.optLong("createdAt", 0L))
        val rawUpdatedAt = normalizeEpochMillis(obj.optLong("updatedAt", 0L))
        val deletedAt = normalizeEpochMillis(obj.optLong("deletedAt", 0L))
        val effectiveUpdatedAt = if (isDeleted) maxOf(rawUpdatedAt, deletedAt) else rawUpdatedAt

        return WatchSequence(
            id = effectiveId,
            name = effectiveName,
            presetId = presetId,
            items = indexedSteps,
            createdAt = if (createdAt > 0L) createdAt else System.currentTimeMillis(),
            updatedAt = if (effectiveUpdatedAt > 0L) effectiveUpdatedAt else System.currentTimeMillis(),
            isDeleted = isDeleted,
            deletedAt = if (isDeleted) maxOf(deletedAt, effectiveUpdatedAt) else 0L
        )
    }

    fun sequenceToJson(seq: WatchSequence): JSONObject {
        val itemsArray = JSONArray()
        val stepsArray = JSONArray()
        seq.items.forEachIndexed { idx, s ->
            val normalizedStep = s.copy(orderIndex = idx)
            itemsArray.put(stepToJson(normalizedStep))
            stepsArray.put(stepToJson(normalizedStep))
        }
        return JSONObject().apply {
            put("id", seq.id)
            put("name", seq.name)
            put("presetId", seq.presetId ?: "")
            put("items", itemsArray)
            put("steps", stepsArray)
            put("createdAt", seq.createdAt)
            put("updatedAt", seq.updatedAt)
            put("isDeleted", seq.isDeleted)
            put("deletedAt", if (seq.isDeleted) maxOf(seq.deletedAt, seq.updatedAt) else 0L)
        }
    }

    fun parseSequencesPayload(rawJson: String): List<WatchSequence> {
        if (rawJson.isBlank()) return emptyList()
        return try {
            val root = JSONObject(rawJson)
            val seqArray = root.optJSONArray("sequences") ?: JSONArray()
            val list = ArrayList<WatchSequence>(seqArray.length())
            for (i in 0 until seqArray.length()) {
                seqArray.optJSONObject(i)?.let { obj ->
                    parseSequenceJson(obj)?.let { list.add(it) }
                }
            }
            list
        } catch (e: Exception) {
            Log.w(TAG, "Failed parsing sequences JSON: ${e.message}")
            emptyList()
        }
    }

    fun buildSyncPayloadSnapshot(): Pair<String, String> {
        val sorted = _sequences.value.sortedBy { it.id }
        val seqArray = JSONArray()
        for (seq in sorted) {
            seqArray.put(sequenceToJson(seq))
        }
        val hash = try {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.digest(seqArray.toString().toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            seqArray.toString().hashCode().toString()
        }
        val root = JSONObject().apply {
            put("v", 2)
            put("updatedAt", System.currentTimeMillis())
            put("sequences", seqArray)
        }
        return root.toString() to hash
    }

    private fun persistLocked(context: Context, list: List<WatchSequence>) {
        try {
            val file = getSequencesFile(context)
            val parent = file.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val seqArray = JSONArray()
            for (seq in list.sortedBy { it.id }) {
                seqArray.put(sequenceToJson(seq))
            }
            val payload = JSONObject().apply {
                put("v", 2)
                put("updatedAt", System.currentTimeMillis())
                put("sequences", seqArray)
            }.toString()

            val tmpFile = File(parent, "$FILE_NAME.tmp")
            tmpFile.writeText(payload, Charsets.UTF_8)
            if (!tmpFile.renameTo(file)) {
                if (file.exists()) file.delete()
                if (!tmpFile.renameTo(file)) {
                    file.writeText(payload, Charsets.UTF_8)
                    tmpFile.delete()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed persisting sequences to disk: ${e.message}", e)
        }
    }

    suspend fun ensureLoaded(context: Context) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val currentKey = ProfileManager.sanitizeEmail(resolveProfileEmail(appCtx))
        if (loadedProfileKey == currentKey) return@withContext

        ioMutex.withLock {
            val recheckedKey = ProfileManager.sanitizeEmail(resolveProfileEmail(appCtx))
            if (loadedProfileKey == recheckedKey) return@withLock

            val file = getSequencesFile(appCtx)
            val loaded = if (file.exists() && file.length() > 0L) {
                parseSequencesPayload(file.readText(Charsets.UTF_8))
            } else {
                emptyList()
            }
            _sequences.value = loaded
            loadedProfileKey = recheckedKey
            Log.d(TAG, "Loaded ${loaded.size} sequences for profile=$recheckedKey")
        }
    }

    suspend fun reloadForActiveProfile(context: Context) {
        ioMutex.withLock {
            loadedProfileKey = null
            _sequences.value = emptyList()
        }
        ensureLoaded(context)
    }

    fun getActiveSequences(): List<WatchSequence> = _sequences.value.filter { !it.isDeleted }

    private fun reconcileStep(
        step: SequenceStep,
        driveMovies: List<Movie>,
        driveSeries: List<TvSeries>
    ): SequenceStep {
        val normTitle = step.normalizedTitle.ifBlank { WatchlistManager.normalizeTitle(step.title) }
        var resolvedDriveId = step.driveFileId
        var resolvedPoster = step.posterUrl

        if (step.mediaType.equals("series", ignoreCase = true) || step.mediaType.equals("tv", ignoreCase = true)) {
            val matchedSeries = DriveCatalogMatcher.findMatchingDriveSeries(
                driveSeries = driveSeries,
                targetId = resolvedDriveId.ifBlank { step.id },
                targetTitle = step.title
            )
            if (matchedSeries != null) {
                if (resolvedDriveId.isBlank()) resolvedDriveId = matchedSeries.id
                val seriesPoster = matchedSeries.posterUrl?.trim().orEmpty()
                if (resolvedPoster.isBlank() && seriesPoster.isNotBlank()) {
                    resolvedPoster = seriesPoster
                }
            }
        } else {
            val matchedMovie = DriveCatalogMatcher.findMatchingDriveMovie(
                driveMovies = driveMovies,
                targetId = resolvedDriveId.ifBlank { step.id },
                targetTitle = step.title
            )
            if (matchedMovie != null) {
                if (resolvedDriveId.isBlank()) resolvedDriveId = matchedMovie.id
                val movieThumb = matchedMovie.thumbnailUrl?.trim().orEmpty()
                if (resolvedPoster.isBlank() && movieThumb.isNotBlank()) {
                    resolvedPoster = movieThumb
                }
            }
        }

        val watchedInHistory = resolvedDriveId.isNotBlank() &&
            AndroidWatchHistoryManager.isEpisodeWatched(resolvedDriveId)
        val watchedInWatchlist = WatchlistManager.getStatus(
            id = resolvedDriveId.ifBlank { step.id },
            title = step.title
        ) == WatchlistStatus.WATCHED

        return step.copy(
            normalizedTitle = normTitle,
            driveFileId = resolvedDriveId,
            posterUrl = resolvedPoster,
            isWatched = step.isWatched || watchedInHistory || watchedInWatchlist
        )
    }

    fun reconcileWithDriveAndHistory(
        driveMovies: List<Movie>,
        driveSeries: List<TvSeries>
    ) {
        cachedDriveMovies = driveMovies
        cachedDriveSeries = driveSeries

        val current = _sequences.value
        if (current.isEmpty()) return

        var changed = false
        val updated = current.map { seq ->
            if (seq.isDeleted) {
                seq
            } else {
                val reconciledItems = seq.items.mapIndexed { idx, step ->
                    val next = reconcileStep(step, driveMovies, driveSeries).copy(orderIndex = idx)
                    if (next != step) changed = true
                    next
                }
                seq.copy(items = reconciledItems)
            }
        }
        if (changed) {
            _sequences.value = updated
        }
    }

    suspend fun createFromPreset(
        context: Context,
        presetId: String,
        driveMovies: List<Movie> = cachedDriveMovies,
        driveSeries: List<TvSeries> = cachedDriveSeries
    ): WatchSequence? = withContext(Dispatchers.IO) {
        val preset = STUDIO_PRESETS.firstOrNull { it.presetId == presetId } ?: return@withContext null
        ensureLoaded(context)

        val now = System.currentTimeMillis()
        val reconciledSteps = preset.entries.mapIndexed { idx, s ->
            reconcileStep(s.copy(orderIndex = idx), driveMovies, driveSeries)
        }

        val created = ioMutex.withLock {
            val current = _sequences.value.toMutableList()
            val existingIdx = current.indexOfFirst { !it.isDeleted && it.presetId == preset.presetId }
            val result = if (existingIdx >= 0) {
                current[existingIdx].copy(
                    items = reconciledSteps,
                    updatedAt = now
                ).also { current[existingIdx] = it }
            } else {
                WatchSequence(
                    id = UUID.randomUUID().toString(),
                    name = preset.name,
                    presetId = preset.presetId,
                    items = reconciledSteps,
                    createdAt = now,
                    updatedAt = now
                ).also { current.add(0, it) }
            }
            _sequences.value = current
            persistLocked(context, current)
            result
        }

        runCatching { DriveSequenceSync.getInstance(context).enqueuePush() }
        created
    }

    suspend fun createCustomSequence(
        context: Context,
        name: String,
        steps: List<SequenceStep>
    ): WatchSequence = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        val cleanName = name.trim().ifBlank { "Custom Sequence" }
        val indexedSteps = steps.mapIndexed { idx, s ->
            reconcileStep(
                s.copy(
                    id = s.id.ifBlank { UUID.randomUUID().toString() },
                    normalizedTitle = WatchlistManager.normalizeTitle(s.title),
                    orderIndex = idx
                ),
                cachedDriveMovies,
                cachedDriveSeries
            )
        }

        val seq = WatchSequence(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            presetId = null,
            items = indexedSteps,
            createdAt = now,
            updatedAt = now
        )

        ioMutex.withLock {
            val updated = listOf(seq) + _sequences.value
            _sequences.value = updated
            persistLocked(context, updated)
        }
        runCatching { DriveSequenceSync.getInstance(context).enqueuePush() }
        seq
    }

    /**
     * 3-Tier Franchise Auto-Discovery:
     * 1. Official Studio Presets (MCU, Star Wars, Wizarding World, John Wick, M:I, TDK, LOTR)
     * 2. TMDB Collections API (`/3/collection/{id}` or `/3/search/collection`)
     * 3. Stremio Cinemeta + IMDb Suggestion API fuzzy franchise fallback
     */
    suspend fun resolveAndCreateFranchiseSequence(
        context: Context,
        queryTitle: String,
        tmdbCollectionId: Int? = null,
        driveMovies: List<Movie> = cachedDriveMovies,
        driveSeries: List<TvSeries> = cachedDriveSeries
    ): WatchSequence? = withContext(Dispatchers.IO) {
        val cleanQuery = queryTitle.trim()
        if (cleanQuery.isBlank() && tmdbCollectionId == null) return@withContext null

        // Tier 1: Match against built-in STUDIO_PRESETS
        if (cleanQuery.isNotBlank()) {
            val normQuery = WatchlistManager.normalizeTitle(cleanQuery)
            val matchedPreset = STUDIO_PRESETS.firstOrNull { preset ->
                val normName = WatchlistManager.normalizeTitle(preset.name)
                normQuery == normName ||
                    preset.keywords.any { kw -> normQuery.contains(kw) || kw.contains(normQuery) } ||
                    preset.entries.any { it.normalizedTitle == normQuery }
            }
            if (matchedPreset != null) {
                return@withContext createFromPreset(context, matchedPreset.presetId, driveMovies, driveSeries)
            }
        }

        // Tier 2: TMDB Collections API
        val tmdbSequence = fetchTmdbCollectionSequence(cleanQuery, tmdbCollectionId)
        if (tmdbSequence != null && tmdbSequence.second.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val reconciledSteps = tmdbSequence.second.mapIndexed { idx, s ->
                reconcileStep(s.copy(orderIndex = idx), driveMovies, driveSeries)
            }
            val seq = WatchSequence(
                id = UUID.randomUUID().toString(),
                name = tmdbSequence.first,
                presetId = null,
                items = reconciledSteps,
                createdAt = now,
                updatedAt = now
            )
            ensureLoaded(context)
            ioMutex.withLock {
                val updated = listOf(seq) + _sequences.value
                _sequences.value = updated
                persistLocked(context, updated)
            }
            runCatching { DriveSequenceSync.getInstance(context).enqueuePush() }
            return@withContext seq
        }

        // Tier 3: Cinemeta + IMDb Suggestion API fallback
        val fallbackSteps = fetchCinemetaAndImdbFranchise(cleanQuery)
        if (fallbackSteps.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val reconciledSteps = fallbackSteps.mapIndexed { idx, s ->
                reconcileStep(s.copy(orderIndex = idx), driveMovies, driveSeries)
            }
            val seq = WatchSequence(
                id = UUID.randomUUID().toString(),
                name = cleanQuery,
                presetId = null,
                items = reconciledSteps,
                createdAt = now,
                updatedAt = now
            )
            ensureLoaded(context)
            ioMutex.withLock {
                val updated = listOf(seq) + _sequences.value
                _sequences.value = updated
                persistLocked(context, updated)
            }
            runCatching { DriveSequenceSync.getInstance(context).enqueuePush() }
            return@withContext seq
        }

        null
    }

    private fun fetchTmdbCollectionSequence(
        queryTitle: String,
        explicitCollectionId: Int?
    ): Pair<String, List<SequenceStep>>? {
        return try {
            var collectionId = explicitCollectionId
            if (collectionId == null && queryTitle.isNotBlank()) {
                val encoded = Uri.encode(queryTitle)
                val searchUrl = "https://api.themoviedb.org/3/search/collection?api_key=$TMDB_API_KEY&query=$encoded&include_adult=false&language=en-US&page=1"
                val searchReq = Request.Builder().url(searchUrl).get().build()
                httpClient.newCall(searchReq).execute().use { res ->
                    if (res.isSuccessful) {
                        val results = JSONObject(res.body?.string().orEmpty()).optJSONArray("results")
                        if (results != null && results.length() > 0) {
                            collectionId = results.getJSONObject(0).optInt("id", -1).takeIf { it > 0 }
                        }
                    }
                }
            }

            val targetId = collectionId ?: return null
            val colUrl = "https://api.themoviedb.org/3/collection/$targetId?api_key=$TMDB_API_KEY&language=en-US"
            val colReq = Request.Builder().url(colUrl).get().build()
            httpClient.newCall(colReq).execute().use { res ->
                if (!res.isSuccessful) return null
                val json = JSONObject(res.body?.string().orEmpty())
                val colName = json.optString("name", queryTitle).trim().ifBlank { queryTitle }
                val parts = json.optJSONArray("parts") ?: return null
                val steps = ArrayList<SequenceStep>(parts.length())
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val title = part.optString("title", "").trim()
                    if (title.isBlank()) continue
                    val releaseDate = part.optString("release_date", "").trim()
                    val year = releaseDate.take(4).toIntOrNull()
                    val posterPath = part.optString("poster_path", "").trim()
                    val posterUrl = if (posterPath.startsWith("/")) "https://image.tmdb.org/t/p/w500$posterPath" else ""
                    val tmdbId = part.optInt("id", 0).takeIf { it > 0 }?.toString().orEmpty()
                    steps.add(
                        SequenceStep(
                            id = if (tmdbId.isNotBlank()) "tmdb_movie_$tmdbId" else UUID.randomUUID().toString(),
                            title = title,
                            normalizedTitle = WatchlistManager.normalizeTitle(title),
                            year = year,
                            releaseDate = releaseDate,
                            mediaType = "movie",
                            posterUrl = posterUrl,
                            tmdbId = tmdbId,
                            orderIndex = i
                        )
                    )
                }
                val sorted = steps.sortedWith(
                    compareBy(
                        { it.releaseDate.ifBlank { "9999-99-99" } },
                        { it.year ?: Int.MAX_VALUE },
                        { it.title }
                    )
                ).mapIndexed { idx, s -> s.copy(orderIndex = idx) }
                colName to sorted
            }
        } catch (e: Exception) {
            Log.w(TAG, "TMDB collection lookup failed for '$queryTitle': ${e.message}")
            null
        }
    }

    private fun fetchCinemetaAndImdbFranchise(queryTitle: String): List<SequenceStep> {
        val normQuery = WatchlistManager.normalizeTitle(queryTitle)
        if (normQuery.isBlank()) return emptyList()
        val collected = LinkedHashMap<String, SequenceStep>()

        // Cinemeta movie search
        try {
            val encoded = Uri.encode(queryTitle)
            val url = "https://v3-cinemeta.strem.io/catalog/movie/top/search=$encoded.json"
            val req = Request.Builder().url(url).header("User-Agent", "Clotube/1.0 (Android)").get().build()
            httpClient.newCall(req).execute().use { res ->
                if (res.isSuccessful) {
                    val metas = JSONObject(res.body?.string().orEmpty()).optJSONArray("metas")
                    if (metas != null) {
                        for (i in 0 until metas.length()) {
                            val obj = metas.optJSONObject(i) ?: continue
                            val title = obj.optString("name", "").trim()
                            if (title.isBlank()) continue
                            val normTitle = WatchlistManager.normalizeTitle(title)
                            if (!normTitle.contains(normQuery) && !normQuery.contains(normTitle)) continue
                            val year = obj.optString("releaseInfo", "").take(4).toIntOrNull()
                            val imdbId = obj.optString("imdb_id", obj.optString("id", "")).trim()
                            val poster = obj.optString("poster", "").trim()
                            collected.putIfAbsent(
                                normTitle,
                                SequenceStep(
                                    id = imdbId.ifBlank { UUID.randomUUID().toString() },
                                    title = title,
                                    normalizedTitle = normTitle,
                                    year = year,
                                    releaseDate = year?.let { "$it-01-01" }.orEmpty(),
                                    mediaType = "movie",
                                    posterUrl = poster,
                                    imdbId = imdbId
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Cinemeta franchise fallback failed: ${e.message}")
        }

        // IMDb suggestion fallback
        try {
            val cleanLower = queryTitle.lowercase(Locale.ROOT).trim()
            val firstChar = cleanLower.firstOrNull { it.isLetterOrDigit() } ?: 'a'
            val encoded = Uri.encode(cleanLower.replace(' ', '_'))
            val imdbUrl = "https://v3.sg.media-imdb.com/suggestion/$firstChar/$encoded.json"
            val req = Request.Builder().url(imdbUrl).header("User-Agent", "Mozilla/5.0").get().build()
            httpClient.newCall(req).execute().use { res ->
                if (res.isSuccessful) {
                    val suggestions = JSONObject(res.body?.string().orEmpty()).optJSONArray("d")
                    if (suggestions != null) {
                        for (i in 0 until suggestions.length()) {
                            val item = suggestions.optJSONObject(i) ?: continue
                            val qType = item.optString("qid", item.optString("q", "")).lowercase(Locale.ROOT)
                            if (qType.isNotBlank() && qType != "movie" && qType != "feature") continue
                            val title = item.optString("l", "").trim()
                            if (title.isBlank()) continue
                            val normTitle = WatchlistManager.normalizeTitle(title)
                            if (!normTitle.contains(normQuery) && !normQuery.contains(normTitle)) continue
                            val year = item.optInt("y", 0).takeIf { it > 0 }
                            val imdbId = item.optString("id", "").trim()
                            val poster = item.optJSONObject("i")?.optString("imageUrl", "").orEmpty().trim()
                            collected.putIfAbsent(
                                normTitle,
                                SequenceStep(
                                    id = imdbId.ifBlank { UUID.randomUUID().toString() },
                                    title = title,
                                    normalizedTitle = normTitle,
                                    year = year,
                                    releaseDate = year?.let { "$it-01-01" }.orEmpty(),
                                    mediaType = "movie",
                                    posterUrl = poster,
                                    imdbId = imdbId
                                )
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "IMDb franchise fallback failed: ${e.message}")
        }

        return collected.values
            .sortedWith(compareBy({ it.year ?: Int.MAX_VALUE }, { it.releaseDate.ifBlank { "9999-99-99" } }, { it.title }))
            .mapIndexed { idx, s -> s.copy(orderIndex = idx) }
    }

    suspend fun autoArrangeInReleaseOrder(context: Context, sequenceId: String) = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        var modified = false
        ioMutex.withLock {
            val updated = _sequences.value.map { seq ->
                if (seq.id != sequenceId || seq.isDeleted) {
                    seq
                } else {
                    modified = true
                    val sorted = seq.items.sortedWith(
                        compareBy(
                            { it.releaseDate.ifBlank { it.year?.let { y -> "$y-01-01" } ?: "9999-99-99" } },
                            { it.year ?: Int.MAX_VALUE },
                            { it.title }
                        )
                    ).mapIndexed { idx, s -> s.copy(orderIndex = idx) }
                    seq.copy(items = sorted, updatedAt = now)
                }
            }
            if (modified) {
                _sequences.value = updated
                persistLocked(context, updated)
            }
        }
        if (modified) {
            runCatching { DriveSequenceSync.getInstance(context).enqueuePush() }
        }
    }

    suspend fun markAllUpToStepWatched(
        context: Context,
        sequenceId: String,
        stepIndex: Int
    ) = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        val stepsToMark = mutableListOf<SequenceStep>()

        ioMutex.withLock {
            val updated = _sequences.value.map { seq ->
                if (seq.id != sequenceId || seq.isDeleted) {
                    seq
                } else {
                    val clampedEnd = stepIndex.coerceIn(0, (seq.items.size - 1).coerceAtLeast(0))
                    val newItems = seq.items.mapIndexed { idx, s ->
                        if (idx <= clampedEnd) {
                            stepsToMark.add(s)
                            s.copy(isWatched = true, orderIndex = idx)
                        } else {
                            s.copy(orderIndex = idx)
                        }
                    }
                    seq.copy(items = newItems, updatedAt = now)
                }
            }
            if (stepsToMark.isNotEmpty()) {
                _sequences.value = updated
                persistLocked(context, updated)
            }
        }

        for (s in stepsToMark) {
            val mediaType = if (s.mediaType.equals("series", ignoreCase = true)) {
                WatchlistMediaType.SERIES
            } else {
                WatchlistMediaType.MOVIE
            }
            val targetId = s.driveFileId.ifBlank { s.id }
            WatchlistManager.setStatus(
                context = context,
                id = targetId,
                title = s.title,
                mediaType = mediaType,
                status = WatchlistStatus.WATCHED,
                posterUrl = s.posterUrl,
                year = s.year?.toString().orEmpty()
            )
            if (s.driveFileId.isNotBlank() && mediaType == WatchlistMediaType.MOVIE) {
                AndroidWatchHistoryManager.setEpisodeWatched(
                    context = context,
                    fileId = s.driveFileId,
                    isWatched = true,
                    title = s.title,
                    isSeries = false
                )
            }
        }

        if (stepsToMark.isNotEmpty()) {
            runCatching { DriveSequenceSync.getInstance(context).enqueuePush() }
        }
    }

    suspend fun toggleStepWatched(
        context: Context,
        sequenceId: String,
        stepIndex: Int,
        watched: Boolean
    ) = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        var targetStep: SequenceStep? = null

        ioMutex.withLock {
            val updated = _sequences.value.map { seq ->
                if (seq.id != sequenceId || seq.isDeleted || stepIndex !in seq.items.indices) {
                    seq
                } else {
                    val newItems = seq.items.mapIndexed { idx, s ->
                        if (idx == stepIndex) {
                            targetStep = s
                            s.copy(isWatched = watched, orderIndex = idx)
                        } else {
                            s.copy(orderIndex = idx)
                        }
                    }
                    seq.copy(items = newItems, updatedAt = now)
                }
            }
            if (targetStep != null) {
                _sequences.value = updated
                persistLocked(context, updated)
            }
        }

        targetStep?.let { s ->
            if (s.driveFileId.isNotBlank() && !s.mediaType.equals("series", ignoreCase = true)) {
                AndroidWatchHistoryManager.setEpisodeWatched(
                    context = context,
                    fileId = s.driveFileId,
                    isWatched = watched,
                    title = s.title,
                    isSeries = false
                )
            }
            runCatching { DriveSequenceSync.getInstance(context).enqueuePush() }
        }
    }

    suspend fun reorderStep(
        context: Context,
        sequenceId: String,
        fromIndex: Int,
        toIndex: Int
    ) = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        var modified = false
        ioMutex.withLock {
            val updated = _sequences.value.map { seq ->
                if (seq.id != sequenceId || seq.isDeleted ||
                    fromIndex !in seq.items.indices || toIndex !in seq.items.indices || fromIndex == toIndex
                ) {
                    seq
                } else {
                    modified = true
                    val mutable = seq.items.toMutableList()
                    val moved = mutable.removeAt(fromIndex)
                    mutable.add(toIndex, moved)
                    seq.copy(
                        items = mutable.mapIndexed { idx, s -> s.copy(orderIndex = idx) },
                        updatedAt = now
                    )
                }
            }
            if (modified) {
                _sequences.value = updated
                persistLocked(context, updated)
            }
        }
        if (modified) {
            runCatching { DriveSequenceSync.getInstance(context).enqueuePush() }
        }
    }

    suspend fun addStepToSequence(
        context: Context,
        sequenceId: String,
        step: SequenceStep
    ) = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        var modified = false
        ioMutex.withLock {
            val updated = _sequences.value.map { seq ->
                if (seq.id != sequenceId || seq.isDeleted) {
                    seq
                } else {
                    modified = true
                    val reconciled = reconcileStep(
                        step.copy(
                            id = step.id.ifBlank { UUID.randomUUID().toString() },
                            normalizedTitle = WatchlistManager.normalizeTitle(step.title),
                            orderIndex = seq.items.size
                        ),
                        cachedDriveMovies,
                        cachedDriveSeries
                    )
                    val newItems = (seq.items + reconciled).mapIndexed { idx, s -> s.copy(orderIndex = idx) }
                    seq.copy(items = newItems, updatedAt = now)
                }
            }
            if (modified) {
                _sequences.value = updated
                persistLocked(context, updated)
            }
        }
        if (modified) {
            runCatching { DriveSequenceSync.getInstance(context).enqueuePush() }
        }
    }

    suspend fun removeStepFromSequence(
        context: Context,
        sequenceId: String,
        stepIndex: Int
    ) = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        var modified = false
        ioMutex.withLock {
            val updated = _sequences.value.map { seq ->
                if (seq.id != sequenceId || seq.isDeleted || stepIndex !in seq.items.indices) {
                    seq
                } else {
                    modified = true
                    val newItems = seq.items.toMutableList().apply { removeAt(stepIndex) }
                        .mapIndexed { idx, s -> s.copy(orderIndex = idx) }
                    seq.copy(items = newItems, updatedAt = now)
                }
            }
            if (modified) {
                _sequences.value = updated
                persistLocked(context, updated)
            }
        }
        if (modified) {
            runCatching { DriveSequenceSync.getInstance(context).enqueuePush() }
        }
    }

    suspend fun deleteSequence(
        context: Context,
        sequenceId: String
    ) = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        var modified = false
        ioMutex.withLock {
            val updated = _sequences.value.map { seq ->
                if (seq.id == sequenceId && !seq.isDeleted) {
                    modified = true
                    seq.copy(
                        isDeleted = true,
                        deletedAt = now,
                        updatedAt = now
                    )
                } else {
                    seq
                }
            }
            if (modified) {
                _sequences.value = updated
                persistLocked(context, updated)
            }
        }
        if (modified) {
            runCatching { DriveSequenceSync.getInstance(context).enqueuePush() }
        }
    }

    fun findNextInAnySequence(
        context: Context,
        currentMediaId: String,
        currentTitle: String
    ): NextSequenceStepMatch? {
        if (loadedProfileKey == null) {
            runBlocking(Dispatchers.IO) { ensureLoaded(context) }
        }
        val cleanId = currentMediaId.trim()
        val normTitle = WatchlistManager.normalizeTitle(currentTitle)
        if (cleanId.isBlank() && normTitle.isBlank()) return null

        var fallbackMatch: NextSequenceStepMatch? = null
        for (seq in getActiveSequences()) {
            val matchedIndex = seq.items.indexOfFirst { step ->
                (cleanId.isNotBlank() && step.driveFileId == cleanId) ||
                    (normTitle.isNotBlank() && step.normalizedTitle == normTitle)
            }
            if (matchedIndex < 0) continue

            for (idx in (matchedIndex + 1) until seq.items.size) {
                val candidate = seq.items[idx]
                if (candidate.isWatched) continue
                val match = NextSequenceStepMatch(
                    sequenceId = seq.id,
                    sequenceName = seq.name,
                    nextStepIndex = idx,
                    totalSteps = seq.items.size,
                    nextStep = candidate
                )
                if (candidate.driveFileId.isNotBlank()) {
                    return match
                }
                if (fallbackMatch == null) {
                    fallbackMatch = match
                }
                break
            }
        }
        return fallbackMatch
    }

    fun findNextInAnySequence(mediaId: String?, title: String): SequenceNextMatch? {
        val cleanId = mediaId?.trim().orEmpty()
        val normTitle = WatchlistManager.normalizeTitle(title)
        if (cleanId.isBlank() && normTitle.isBlank()) return null

        for (seq in getActiveSequences()) {
            val idx = seq.items.indexOfFirst { step ->
                (cleanId.isNotBlank() && (step.driveFileId == cleanId || step.id == cleanId)) ||
                    (normTitle.isNotBlank() && step.normalizedTitle == normTitle)
            }
            if (idx >= 0 && idx + 1 < seq.items.size) {
                val nextStep = seq.items.drop(idx + 1).firstOrNull { !it.isWatched }
                    ?: seq.items[idx + 1]
                return SequenceNextMatch(
                    sequenceId = seq.id,
                    sequenceName = seq.name,
                    currentStepIndex = idx,
                    totalSteps = seq.items.size,
                    nextStep = nextStep
                )
            }
        }
        return null
    }

    suspend fun mergeRemoteSequences(
        context: Context,
        remoteSequences: List<WatchSequence>
    ): Boolean = withContext(Dispatchers.IO) {
        ensureLoaded(context)
        if (remoteSequences.isEmpty()) return@withContext false

        var modified = false
        ioMutex.withLock {
            val mergedMap = LinkedHashMap<String, WatchSequence>()
            for (local in _sequences.value) {
                mergedMap[local.id] = local
            }
            for (remote in remoteSequences) {
                val existing = mergedMap[remote.id]
                if (existing == null) {
                    mergedMap[remote.id] = remote
                    modified = true
                } else if (remote.updatedAt > existing.updatedAt ||
                    (remote.updatedAt == existing.updatedAt && remote.isDeleted && !existing.isDeleted)
                ) {
                    mergedMap[remote.id] = remote
                    modified = true
                }
            }
            if (modified) {
                val mergedList = mergedMap.values.sortedByDescending { it.updatedAt }
                _sequences.value = mergedList
                persistLocked(context, mergedList)
            }
        }

        if (modified && (cachedDriveMovies.isNotEmpty() || cachedDriveSeries.isNotEmpty())) {
            reconcileWithDriveAndHistory(cachedDriveMovies, cachedDriveSeries)
        }
        modified
    }
}
