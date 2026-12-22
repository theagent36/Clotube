package com.clotube.app.data.metadata

import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import com.clotube.app.ClotubeApp
import com.clotube.app.data.ArtworkProvenance
import com.clotube.app.data.CachedMetadataRecord
import com.clotube.app.data.MediaArtworkResolver
import com.clotube.app.data.MetadataDiskCache
import com.clotube.app.data.MovieIndustryResolver
import com.clotube.app.data.TmdbKeyPreferences
import com.clotube.app.data.WatchlistManager
import com.clotube.app.diagnostics.ClotubeDiagnosticsLogger
import com.clotube.app.model.WatchlistMediaType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

@androidx.annotation.Keep
data class MovieMetadata(
    val officialTitle: String,
    val posterUrl: String = "",
    val releaseYear: String = "",
    val genre: String = "Movie • Cinema",
    val originalLanguage: String = ""
)

@androidx.annotation.Keep
data class SeriesMetadata(
    val tvMazeId: Long,
    val officialTitle: String,
    val posterUrl: String = "",
    val genres: String = "TV Series • Drama"
)

@androidx.annotation.Keep
data class EpisodeMetadata(
    val officialTitle: String,
    val thumbnailUrl: String = "",
    val durationMinutes: Long = 0L
)

@androidx.annotation.Keep
data class EpisodeOnlineMetadata(
    val officialTitle: String,
    val thumbnailUrl: String = "",
    val durationMinutes: Long = 0L
)

object OnlineMetadataResolver {

    private const val TAG = "OnlineMetadataResolver"

    private fun logD(tag: String, msg: String) {
        try {
            Log.d(tag, msg)
        } catch (_: Throwable) {
            println("[$tag] $msg")
        }
    }

    private fun logE(tag: String, msg: String, tr: Throwable? = null) {
        try {
            if (tr != null) Log.e(tag, msg, tr) else Log.e(tag, msg)
        } catch (_: Throwable) {
            System.err.println("[$tag] $msg ${tr?.message.orEmpty()}")
        }
    }

    private val movieCache = ConcurrentHashMap<String, MovieMetadata>()
    private val seriesCache = ConcurrentHashMap<String, SeriesMetadata>()
    private val episodeCache = ConcurrentHashMap<String, EpisodeMetadata>()
    private val showEpisodesCache = ConcurrentHashMap<Long, Map<Pair<Int, Int>, EpisodeMetadata>>()
    private val showMetadataCache = ConcurrentHashMap<String, Map<Pair<Int, Int>, EpisodeOnlineMetadata>>()

    fun clearCache() {
        movieCache.clear()
        seriesCache.clear()
        episodeCache.clear()
        showEpisodesCache.clear()
        showMetadataCache.clear()
    }

    fun isDriveVideoFrameUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase()
        return lower.contains("googleusercontent.com") ||
                lower.contains("drive.google.com") ||
                lower.contains("docs.google.com")
    }

    fun needsRevalidation(title: String, thumbnailUrl: String?): Boolean {
        if (thumbnailUrl.isNullOrBlank()) return true
        if (isDriveVideoFrameUrl(thumbnailUrl)) return true
        val trimmed = title.trim()
        val endsWithYear = Regex("""(?i)(?:[\(\[]\s*|\s+)(?:19\d{2}|20\d{2})(?:\s*[\)\]])?\s*$""").containsMatchIn(trimmed)
        return endsWithYear
    }

    fun getCachedMovieMetadata(context: Context? = null, idOrTitle: String): MovieMetadata? {
        val trimmed = idOrTitle.trim()
        if (trimmed.isBlank()) return null

        // 1. In-memory movieCache check
        movieCache[trimmed]?.let {
            if (it.posterUrl.isNotBlank() && !isDriveVideoFrameUrl(it.posterUrl)) return it
        }
        val norm = WatchlistManager.normalizeTitle(trimmed)
        movieCache[norm]?.let {
            if (it.posterUrl.isNotBlank() && !isDriveVideoFrameUrl(it.posterUrl)) return it
        }
        val (cleanQuery, _) = extractMovieQueryAndYear(trimmed)
        if (cleanQuery.isNotBlank() && cleanQuery != trimmed) {
            movieCache[cleanQuery]?.let {
                if (it.posterUrl.isNotBlank() && !isDriveVideoFrameUrl(it.posterUrl)) return it
            }
            val normClean = WatchlistManager.normalizeTitle(cleanQuery)
            movieCache[normClean]?.let {
                if (it.posterUrl.isNotBlank() && !isDriveVideoFrameUrl(it.posterUrl)) return it
            }
        }

        // 2. Disk cache check
        val diskKeys = listOf(
            trimmed.lowercase(),
            "movie_${trimmed.lowercase()}",
            "movie_$norm",
            "movie_${norm.replace(" ", "_")}",
            if (cleanQuery.isNotBlank()) "movie_${WatchlistManager.normalizeTitle(cleanQuery)}" else ""
        ).filter { it.isNotBlank() }

        for (key in diskKeys) {
            val record = MetadataDiskCache.get(key)
            if (record != null && record.posterUrl.isNotBlank() && !isDriveVideoFrameUrl(record.posterUrl)) {
                val meta = MovieMetadata(
                    officialTitle = record.title,
                    posterUrl = record.posterUrl,
                    releaseYear = record.year,
                    genre = record.genre.ifBlank { "Movie • Cinema" },
                    originalLanguage = record.originalLanguage
                )
                movieCache[trimmed] = meta
                return meta
            }
        }

        return null
    }

    private fun saveValidMovieCache(diskKey: String, meta: MovieMetadata) {
        if (meta.posterUrl.isBlank() || isDriveVideoFrameUrl(meta.posterUrl)) return
        try {
            val app = try { ClotubeApp.instance } catch (_: Throwable) { null }
            if (app != null) {
                CoroutineScope(Dispatchers.IO).launch {
                    MetadataDiskCache.put(
                        app,
                        CachedMetadataRecord(
                            cacheKey = diskKey,
                            title = meta.officialTitle,
                            posterUrl = meta.posterUrl,
                            year = meta.releaseYear,
                            genre = meta.genre,
                            language = meta.originalLanguage,
                            originalLanguage = meta.originalLanguage
                        )
                    )
                }
            }
        } catch (_: Exception) {}
    }

    // ========================================================
    // 1. MOVIE METADATA RESOLUTION
    // ========================================================

    suspend fun resolveMovie(rawFileName: String): MovieMetadata = withContext(Dispatchers.IO) {
        val trimmed = rawFileName.trim()
        movieCache[trimmed]?.let { cachedMeta ->
            if (cachedMeta.posterUrl.isNotBlank() && !isDriveVideoFrameUrl(cachedMeta.posterUrl) && cachedMeta.originalLanguage.isNotBlank()) {
                return@withContext cachedMeta
            }
        }

        val normTitle = WatchlistManager.normalizeTitle(trimmed)
        val diskKey = "movie_$normTitle"
        MetadataDiskCache.get(diskKey)?.let { cached ->
            val cachedLang = cached.language.ifBlank { cached.originalLanguage }
            if (cached.posterUrl.isNotBlank() && !isDriveVideoFrameUrl(cached.posterUrl) && cachedLang.isNotBlank()) {
                val meta = MovieMetadata(
                    officialTitle = cached.title,
                    posterUrl = cached.posterUrl,
                    releaseYear = cached.year,
                    genre = cached.genre.ifBlank { "Movie • Cinema" },
                    originalLanguage = cachedLang
                )
                movieCache[trimmed] = meta
                return@withContext meta
            }
        }

        val (cleanQuery, releaseYear) = extractMovieQueryAndYear(trimmed)
        if (cleanQuery.isBlank()) {
            val fallbackLang = MovieIndustryResolver.extractLanguageFromFileName(trimmed)
                ?: MovieIndustryResolver.deduceLanguageFromScript(trimmed)
            val fallback = MovieMetadata(
                officialTitle = toTitleCase(trimmed.substringBeforeLast('.')),
                originalLanguage = MovieIndustryResolver.toIndustryInfo(fallbackLang).language
            )
            return@withContext fallback
        }

        // Check disk cache with clean query normalized if different from original diskKey
        val cleanNorm = WatchlistManager.normalizeTitle(cleanQuery)
        val cleanDiskKey = "movie_$cleanNorm"
        if (cleanDiskKey != diskKey) {
            MetadataDiskCache.get(cleanDiskKey)?.let { cached ->
                val cachedLang = cached.language.ifBlank { cached.originalLanguage }
                if (cached.posterUrl.isNotBlank() && !isDriveVideoFrameUrl(cached.posterUrl) && cachedLang.isNotBlank()) {
                    val meta = MovieMetadata(
                        officialTitle = cached.title,
                        posterUrl = cached.posterUrl,
                        releaseYear = cached.year,
                        genre = cached.genre.ifBlank { "Movie • Cinema" },
                        originalLanguage = cachedLang
                    )
                    movieCache[trimmed] = meta
                    return@withContext meta
                }
            }
        }

        // Engine 1: IMDb Suggestion API (Universal: Hollywood, Bollywood, Amazon, Netflix)
        val imdbResult = fetchFromImdb(cleanQuery, releaseYear)

        // Engine 2: TMDB Search API (Primary global catalog)
        val tmdbResult = if (imdbResult == null || imdbResult.originalLanguage.isBlank()) {
            fetchFromTmdb(cleanQuery, releaseYear)
        } else null

        if (imdbResult != null && imdbResult.posterUrl.isNotBlank() && !isDriveVideoFrameUrl(imdbResult.posterUrl)) {
            val rawLang = tmdbResult?.originalLanguage?.ifBlank { imdbResult.originalLanguage }
                ?.ifBlank { null }
                ?: MovieIndustryResolver.extractLanguageFromFileName(trimmed)
                ?: MovieIndustryResolver.deduceLanguageFromScript(imdbResult.officialTitle)
            val info = MovieIndustryResolver.toIndustryInfo(rawLang)
            val resolvedImdb = imdbResult.copy(originalLanguage = info.language)
            movieCache[trimmed] = resolvedImdb
            saveValidMovieCache(cleanDiskKey, resolvedImdb)
            return@withContext resolvedImdb
        }

        val activeTmdbResult = tmdbResult ?: fetchFromTmdb(cleanQuery, releaseYear)
        if (activeTmdbResult != null && activeTmdbResult.posterUrl.isNotBlank() && !isDriveVideoFrameUrl(activeTmdbResult.posterUrl)) {
            val rawLang = activeTmdbResult.originalLanguage.ifBlank {
                MovieIndustryResolver.extractLanguageFromFileName(trimmed)
                    ?: MovieIndustryResolver.deduceLanguageFromScript(activeTmdbResult.officialTitle)
            }
            val info = MovieIndustryResolver.toIndustryInfo(rawLang)
            val mergedResult = activeTmdbResult.copy(
                officialTitle = imdbResult?.officialTitle?.ifBlank { activeTmdbResult.officialTitle } ?: activeTmdbResult.officialTitle,
                releaseYear = activeTmdbResult.releaseYear.ifBlank { releaseYear ?: "" },
                originalLanguage = info.language
            )
            movieCache[trimmed] = mergedResult
            saveValidMovieCache(cleanDiskKey, mergedResult)
            return@withContext mergedResult
        }

        // Engine 3: Cinemeta API (Open stream catalog)
        val cinemetaResult = fetchFromCinemeta(cleanQuery, releaseYear)
        if (cinemetaResult != null && cinemetaResult.posterUrl.isNotBlank() && !isDriveVideoFrameUrl(cinemetaResult.posterUrl)) {
            val rawLang = cinemetaResult.originalLanguage.ifBlank {
                MovieIndustryResolver.extractLanguageFromFileName(trimmed)
                    ?: MovieIndustryResolver.deduceLanguageFromScript(cinemetaResult.officialTitle)
            }
            val info = MovieIndustryResolver.toIndustryInfo(rawLang)
            val mergedResult = cinemetaResult.copy(
                officialTitle = imdbResult?.officialTitle?.ifBlank { cinemetaResult.officialTitle } ?: cinemetaResult.officialTitle,
                releaseYear = cinemetaResult.releaseYear.ifBlank { releaseYear ?: "" },
                originalLanguage = info.language
            )
            movieCache[trimmed] = mergedResult
            saveValidMovieCache(cleanDiskKey, mergedResult)
            return@withContext mergedResult
        }

        // Engine 4: iTunes Store API (Secondary)
        val itunesResult = fetchFromItunes(cleanQuery, releaseYear)
        if (itunesResult != null && itunesResult.posterUrl.isNotBlank() && !isDriveVideoFrameUrl(itunesResult.posterUrl)) {
            val rawLang = itunesResult.originalLanguage.ifBlank {
                MovieIndustryResolver.extractLanguageFromFileName(trimmed)
                    ?: MovieIndustryResolver.deduceLanguageFromScript(itunesResult.officialTitle)
            }
            val info = MovieIndustryResolver.toIndustryInfo(rawLang)
            val mergedResult = itunesResult.copy(
                officialTitle = imdbResult?.officialTitle?.ifBlank { itunesResult.officialTitle } ?: itunesResult.officialTitle,
                releaseYear = itunesResult.releaseYear.ifBlank { releaseYear ?: "" },
                originalLanguage = info.language
            )
            movieCache[trimmed] = mergedResult
            saveValidMovieCache(cleanDiskKey, mergedResult)
            return@withContext mergedResult
        }

        // Fallback: Return clean title without blank poster poisoning disk cache
        val scriptLang = MovieIndustryResolver.extractLanguageFromFileName(trimmed)
            ?: MovieIndustryResolver.deduceLanguageFromScript(cleanQuery)
        val info = MovieIndustryResolver.toIndustryInfo(scriptLang)
        val safeFallback = imdbResult ?: activeTmdbResult ?: cinemetaResult ?: itunesResult ?: MovieMetadata(
            officialTitle = toTitleCase(cleanQuery),
            posterUrl = "",
            releaseYear = releaseYear ?: "",
            genre = "Movie • Cinema",
            originalLanguage = info.language
        )
        safeFallback
    }

    // ========================================================
    // ENGINE 1: IMDB SUGGESTION API (Free, Keyless, Universal)
    // ========================================================

    private fun fetchFromImdb(query: String, targetYear: String?): MovieMetadata? {
        var connection: HttpURLConnection? = null
        try {
            // Slugify query: "The Vast of Night" -> "the_vast_of_night"
            val slug = query.lowercase()
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')

            if (slug.isBlank()) return null

            val endpoint = "https://v3.sg.media-imdb.com/suggestion/x/$slug.json"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            }

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val responseText = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(responseText)
                val results = json.optJSONArray("d") ?: return null

                var bestObj: JSONObject? = null

                for (i in 0 until results.length()) {
                    val item = results.getJSONObject(i)
                    val title = item.optString("l", "")
                    val year = item.optInt("y", 0).toString()
                    val type = item.optString("q", "")
                    val qid = item.optString("qid", "")

                    if (isTitleSimilar(query, title)) {
                        val isMovie = type == "feature" || qid == "movie" || type == "TV movie" || type == "video" || item.optString("id", "").startsWith("tt")
                        val hasPoster = item.optJSONObject("i") != null
                        val isFeature = type == "feature" || qid == "movie"

                        // Prefer exact year match for feature films with poster
                        if (!targetYear.isNullOrBlank() && year == targetYear && isFeature && hasPoster) {
                            bestObj = item
                            break
                        }
                        if (bestObj == null) {
                            bestObj = item
                        } else {
                            val bestIsFeature = bestObj.optString("q") == "feature" || bestObj.optString("qid") == "movie"
                            if (!bestIsFeature && isFeature) {
                                bestObj = item
                            } else if (!bestObj.has("i") && hasPoster) {
                                bestObj = item
                            }
                        }
                    }
                }

                if (bestObj != null) {
                    val officialTitle = bestObj.optString("l", query).trim()
                    val year = bestObj.optInt("y", 0).let { if (it > 0) it.toString() else (targetYear ?: "") }
                    val imageObj = bestObj.optJSONObject("i")
                    var posterUrl = imageObj?.optString("imageUrl", "") ?: ""

                    // Upgrade IMDb poster to high resolution by stripping thumbnail scaling specifiers
                    if (posterUrl.contains("._V1_")) {
                        posterUrl = posterUrl.replace(Regex("\\._V1_.*(\\.[a-zA-Z]+)$"), "._V1_$1")
                    }

                    logD(TAG, "IMDb match for '$query' -> '$officialTitle' ($year)")
                    return MovieMetadata(
                        officialTitle = officialTitle,
                        posterUrl = posterUrl,
                        releaseYear = year,
                        genre = "Movie • Cinema"
                    )
                }
            }
        } catch (e: Exception) {
            logE(TAG, "IMDb lookup failed for '$query': ${e.message}")
        } finally {
            connection?.disconnect()
        }
        return null
    }

    // ========================================================
    // ENGINE 2: ITUNES SEARCH API
    // ========================================================

    private fun fetchFromItunes(query: String, targetYear: String?): MovieMetadata? {
        var connection: HttpURLConnection? = null
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val endpoint = "https://itunes.apple.com/search?term=$encoded&entity=movie&limit=8"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "Clotube/1.0 (Android)")
            }

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(response)
                val count = json.optInt("resultCount", 0)

                if (count > 0) {
                    val results = json.getJSONArray("results")
                    var bestMatch: JSONObject? = null

                    for (i in 0 until results.length()) {
                        val item = results.getJSONObject(i)
                        val title = item.optString("trackName", "")
                        val releaseDate = item.optString("releaseDate", "")

                        if (isTitleSimilar(query, title)) {
                            if (!targetYear.isNullOrBlank() && releaseDate.startsWith(targetYear)) {
                                bestMatch = item
                                break
                            }
                            if (bestMatch == null) {
                                bestMatch = item
                            }
                        }
                    }

                    if (bestMatch != null) {
                        val officialTitle = bestMatch.optString("trackName", query).trim()
                        val rawThumb = bestMatch.optString("artworkUrl100", "")
                        val highResPoster = rawThumb.replace("100x100bb.jpg", "600x600bb.jpg")
                        val genre = bestMatch.optString("primaryGenreName", "Cinema")
                        val year = bestMatch.optString("releaseDate", "").take(4)

                        logD(TAG, "iTunes match for '$query' -> '$officialTitle' ($year)")
                        return MovieMetadata(
                            officialTitle = officialTitle,
                            posterUrl = highResPoster,
                            releaseYear = year,
                            genre = "Movie • $genre"
                        )
                    }
                }
            }
        } catch (e: Exception) {
            logE(TAG, "iTunes lookup failed for '$query': ${e.message}")
        } finally {
            connection?.disconnect()
        }
        return null
    }

    // ========================================================
    // ENGINE 3: TMDB SEARCH API (BYOK Keyed, Comprehensive Global)
    // ========================================================

    private fun fetchFromTmdb(query: String, targetYear: String?): MovieMetadata? {
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val yearParam = if (!targetYear.isNullOrBlank()) "&year=$targetYear" else ""
            val pathAndQuery = "/search/movie?query=$encoded$yearParam&include_adult=false&language=en-US&page=1"
            val responseText = executeTmdbGet(pathAndQuery) ?: return null
            val json = JSONObject(responseText)
            val results = json.optJSONArray("results") ?: return null

            for (i in 0 until results.length()) {
                val item = results.getJSONObject(i)
                val title = item.optString("title").ifBlank { item.optString("original_title") }.trim()
                val posterPath = item.optString("poster_path", "")
                val releaseDate = item.optString("release_date", "")
                val year = releaseDate.take(4)
                val origLang = item.optString("original_language", "").trim()
                val canonicalLang = if (origLang.isNotBlank()) MovieIndustryResolver.toIndustryInfo(origLang).language else ""

                if (isTitleSimilar(query, title) && posterPath.isNotBlank()) {
                    val posterUrl = "https://image.tmdb.org/t/p/w500$posterPath"
                    logD(TAG, "TMDB match for '$query' -> '$title' ($year)")
                    return MovieMetadata(
                        officialTitle = title,
                        posterUrl = posterUrl,
                        releaseYear = year.ifBlank { targetYear ?: "" },
                        genre = "Movie • Cinema",
                        originalLanguage = canonicalLang
                    )
                }
            }
        } catch (e: Exception) {
            logE(TAG, "TMDB lookup failed for '$query': ${e.message}")
        }
        return null
    }

    // ========================================================
    // ENGINE 4: CINEMETA API (Keyless Open Stream Catalog)
    // ========================================================

    private fun fetchFromCinemeta(query: String, targetYear: String?): MovieMetadata? {
        var connection: HttpURLConnection? = null
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val endpoint = "https://v3-cinemeta.strem.io/catalog/movie/top/search=$encoded.json"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "Clotube/1.0 (Android OTT)")
            }

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val responseText = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(responseText)
                val metas = json.optJSONArray("metas") ?: return null

                for (i in 0 until metas.length()) {
                    val item = metas.getJSONObject(i)
                    val name = item.optString("name", "").trim()
                    val year = item.optString("year", "")
                    val rawPoster = item.optString("poster", "").takeIf { it.isNotBlank() }

                    if (isTitleSimilar(query, name) && rawPoster != null) {
                        val highResPoster = rawPoster.replace(Regex("""\._V1_.*\.jpg$"""), "._V1_SX800.jpg")
                        val genresArray = item.optJSONArray("genres")
                        val genre = if (genresArray != null && genresArray.length() > 0) {
                            "Movie • " + genresArray.getString(0)
                        } else "Movie • Cinema"

                        logD(TAG, "Cinemeta match for '$query' -> '$name' ($year)")
                        return MovieMetadata(
                            officialTitle = name,
                            posterUrl = highResPoster,
                            releaseYear = year.ifBlank { targetYear ?: "" },
                            genre = genre
                        )
                    }
                }
            }
        } catch (e: Exception) {
            logE(TAG, "Cinemeta lookup failed for '$query': ${e.message}")
        } finally {
            connection?.disconnect()
        }
        return null
    }

    // ========================================================
    // 2. SERIES & EPISODE RESOLUTION (TVMaze API)
    // ========================================================

    suspend fun resolveSeries(rawSeriesName: String): SeriesMetadata = withContext(Dispatchers.IO) {
        val trimmed = rawSeriesName.trim()
        seriesCache[trimmed]?.let { return@withContext it }

        val cleanTitle = cleanSeriesTitle(trimmed)
        val norm = WatchlistManager.normalizeTitle(cleanTitle)
        val diskKey = "series_$norm"
        MetadataDiskCache.get(diskKey)?.let { cached ->
            val meta = SeriesMetadata(
                tvMazeId = cached.tvMazeId,
                officialTitle = cached.title,
                posterUrl = cached.posterUrl,
                genres = cached.genre.ifBlank { "Drama • Mystery" }
            )
            seriesCache[trimmed] = meta
            return@withContext meta
        }

        var connection: HttpURLConnection? = null

        try {
            val encoded = URLEncoder.encode(cleanTitle, "UTF-8")
            val endpoint = "https://api.tvmaze.com/singlesearch/shows?q=$encoded"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 6000
                setRequestProperty("User-Agent", "Clotube/1.0")
            }

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(response)

                val tvMazeId = json.optLong("id", -1L)
                val officialName = json.optString("name", cleanTitle)
                val imageObj = json.optJSONObject("image")
                val posterUrl = imageObj?.optString("original") ?: imageObj?.optString("medium") ?: ""

                val genresArray = json.optJSONArray("genres")
                val genresList = mutableListOf<String>()
                if (genresArray != null) {
                    for (i in 0 until genresArray.length()) {
                        genresList.add(genresArray.getString(i))
                    }
                }
                val genreString = if (genresList.isNotEmpty()) genresList.joinToString(" • ") else "Drama • Mystery"

                val result = SeriesMetadata(
                    tvMazeId = tvMazeId,
                    officialTitle = officialName,
                    posterUrl = posterUrl,
                    genres = genreString
                )
                seriesCache[trimmed] = result
                try {
                    MetadataDiskCache.put(
                        ClotubeApp.instance,
                        CachedMetadataRecord(
                            cacheKey = diskKey,
                            title = result.officialTitle,
                            posterUrl = result.posterUrl,
                            genre = result.genres,
                            tvMazeId = result.tvMazeId
                        )
                    )
                } catch (_: Exception) {}
                return@withContext result
            }
        } catch (e: Exception) {
            logE(TAG, "Series lookup failed for '$cleanTitle': ${e.message}")
        } finally {
            connection?.disconnect()
        }

        val fallback = SeriesMetadata(tvMazeId = -1L, officialTitle = cleanTitle, posterUrl = "", genres = "TV Series")
        seriesCache[trimmed] = fallback
        fallback
    }

    suspend fun resolveEpisode(
        seriesName: String,
        tvMazeSeriesId: Long,
        seasonNumber: Int,
        episodeNumber: Int,
        rawFileName: String
    ): EpisodeMetadata = withContext(Dispatchers.IO) {
        val normSeries = WatchlistManager.normalizeTitle(seriesName)
        val diskKey = "ep_${normSeries}_s${seasonNumber}e${episodeNumber}"
        MetadataDiskCache.get(diskKey)?.let { cached ->
            return@withContext EpisodeMetadata(
                officialTitle = cached.title,
                thumbnailUrl = cached.stillUrl.ifBlank { cached.posterUrl },
                durationMinutes = 0L
            )
        }

        val targetShowId = if (tvMazeSeriesId > 0L) tvMazeSeriesId else resolveSeries(seriesName).tvMazeId

        if (targetShowId > 0L) {
            // 1. Fetch all episodes for this show in one batch if not yet cached
            var episodesMap = showEpisodesCache[targetShowId]
            if (episodesMap == null) {
                episodesMap = fetchAllEpisodesForShow(targetShowId)
                showEpisodesCache[targetShowId] = episodesMap
            }

            // 2. Instant O(1) in-memory lookup
            episodesMap[Pair(seasonNumber, episodeNumber)]?.let { ep ->
                try {
                    MetadataDiskCache.put(
                        ClotubeApp.instance,
                        CachedMetadataRecord(
                            cacheKey = diskKey,
                            title = ep.officialTitle,
                            stillUrl = ep.thumbnailUrl,
                            posterUrl = ep.thumbnailUrl
                        )
                    )
                } catch (_: Exception) {}
                return@withContext ep
            }
        }

        val fallbackTitle = cleanEpisodeTitleFromFileName(rawFileName, seasonNumber, episodeNumber, seriesName)
        EpisodeMetadata(officialTitle = fallbackTitle, thumbnailUrl = "", durationMinutes = 0L)
    }

    private fun fetchAllEpisodesForShow(showId: Long): Map<Pair<Int, Int>, EpisodeMetadata> {
        val map = mutableMapOf<Pair<Int, Int>, EpisodeMetadata>()
        var connection: HttpURLConnection? = null
        try {
            val endpoint = "https://api.tvmaze.com/shows/$showId/episodes"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 6000
                setRequestProperty("User-Agent", "Clotube/1.0 (Android)")
            }

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                val array = JSONArray(response)

                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    val s = item.optInt("season", -1)
                    val e = item.optInt("number", -1)
                    val name = item.optString("name", "").trim()
                    val runtime = item.optLong("runtime", 0L)
                    val imageObj = item.optJSONObject("image")
                    val thumb = imageObj?.optString("original") ?: imageObj?.optString("medium") ?: ""

                    if (s > 0 && e > 0 && name.isNotBlank()) {
                        map[Pair(s, e)] = EpisodeMetadata(
                            officialTitle = name,
                            thumbnailUrl = thumb,
                            durationMinutes = runtime
                        )
                    }
                }
            }
        } catch (e: Exception) {
            logE(TAG, "Batch episodes fetch failed for show $showId: ${e.message}")
        } finally {
            connection?.disconnect()
        }
        return map
    }

    suspend fun resolveEpisodeMetadata(
        seriesName: String,
        seasonNumber: Int,
        episodeNumber: Int
    ): EpisodeOnlineMetadata? = withContext(Dispatchers.IO) {
        val cleanKey = cleanSeriesName(seriesName)
        if (cleanKey.isBlank() || seasonNumber <= 0 || episodeNumber <= 0) return@withContext null

        val cachedMap = showMetadataCache[cleanKey]
        if (cachedMap != null) {
            val cachedEp = cachedMap[Pair(seasonNumber, episodeNumber)]
            if (cachedEp != null) return@withContext cachedEp
        }

        val fetchedMap = fetchEpisodesFromTvMaze(cleanKey, seriesName)
        if (fetchedMap.isNotEmpty()) {
            showMetadataCache[cleanKey] = fetchedMap
            return@withContext fetchedMap[Pair(seasonNumber, episodeNumber)]
        }

        null
    }

    private fun fetchEpisodesFromTvMaze(cleanKey: String, originalName: String): Map<Pair<Int, Int>, EpisodeOnlineMetadata> {
        val result = mutableMapOf<Pair<Int, Int>, EpisodeOnlineMetadata>()
        var connection: HttpURLConnection? = null

        try {
            val encodedQuery = URLEncoder.encode(cleanKey.ifBlank { originalName }, "UTF-8")
            val targetUrl = "https://api.tvmaze.com/singlesearch/shows?q=$encodedQuery&embed=episodes"
            val url = URL(targetUrl)

            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Clotube/1.0 (Android)")
            }

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val jsonString = connection.inputStream.bufferedReader().use { it.readText() }
                val rootObj = JSONObject(jsonString)

                if (rootObj.has("_embedded")) {
                    val embedded = rootObj.getJSONObject("_embedded")
                    if (embedded.has("episodes")) {
                        val episodesArray = embedded.getJSONArray("episodes")
                        for (i in 0 until episodesArray.length()) {
                            val epObj = episodesArray.getJSONObject(i)
                            val season = epObj.optInt("season", -1)
                            val number = epObj.optInt("number", -1)
                            val title = epObj.optString("name", "").trim()
                            val runtime = epObj.optLong("runtime", 0L)

                            val imageObj = epObj.optJSONObject("image")
                            val thumb = imageObj?.optString("original")
                                ?: imageObj?.optString("medium")
                                ?: ""

                            if (season > 0 && number > 0) {
                                result[Pair(season, number)] = EpisodeOnlineMetadata(
                                    officialTitle = title,
                                    thumbnailUrl = thumb,
                                    durationMinutes = runtime
                                )
                            }
                        }
                    }
                }
                logD(TAG, "Cached ${result.size} episodes from TVMaze for '$cleanKey'")
            } else {
                Log.w(TAG, "TVMaze responded with code ${connection.responseCode} for '$cleanKey'")
            }
        } catch (e: Exception) {
            logE(TAG, "Error fetching TVMaze metadata for '$cleanKey': ${e.message}")
        } finally {
            connection?.disconnect()
        }

        return result
    }

    fun cleanSeriesName(rawName: String): String {
        return rawName
            .replace(Regex("(?i)\\b(season|s)\\s*\\d+.*$"), "")
            .replace(Regex("(?i)\\b(complete|completed|1080p|720p|4k|web-dl|bluray|x264|x265|hevc|hdhub4u).*$"), "")
            .replace(Regex("[._-]"), " ")
            .trim()
            .lowercase()
    }

    /**
     * Extracts Season & Episode numbers from raw strings like "S05:E01 • Completed", "S05E01", "5x01", etc.
     */
    fun extractSeasonAndEpisode(text: String): Pair<Int, Int>? {
        if (text.isBlank()) return null

        val p1 = Pattern.compile("(?i)[sS](\\d{1,2})[:\\s._-]*[eE](\\d{1,2})")
        val m1 = p1.matcher(text)
        if (m1.find()) {
            val s = m1.group(1)?.toIntOrNull()
            val e = m1.group(2)?.toIntOrNull()
            if (s != null && e != null && s > 0 && e > 0) return Pair(s, e)
        }

        val p2 = Pattern.compile("(?i)\\b(\\d{1,2})x(\\d{1,2})\\b")
        val m2 = p2.matcher(text)
        if (m2.find()) {
            val s = m2.group(1)?.toIntOrNull()
            val e = m2.group(2)?.toIntOrNull()
            if (s != null && e != null && s > 0 && e > 0) return Pair(s, e)
        }

        return null
    }

    /**
     * Strips "Completed", repeated series names, and season/episode tags from titles.
     */
    fun sanitizeEpisodeTitle(rawTitle: String, seriesName: String, seasonNum: Int, epNum: Int): String {
        var clean = rawTitle.trim()
        clean = clean.replace(Regex("(?i)\\bcompleted\\b"), "")
        clean = clean.replace(Regex("(?i)\\bcomplete\\b"), "")
        clean = clean.replace(Regex("(?i)^.*?S0*${seasonNum}[:\\s._-]*E0*${epNum}[:\\s-]*"), "")
        clean = clean.replace(Regex("(?i)^${Regex.escape(seriesName)}[:\\s-]*"), "")
        clean = clean.replace(Regex("(?i)^S0*${seasonNum}:E0*${epNum}[:\\s-]*"), "")
        clean = clean.replace(Regex("(?i)\\.(mkv|mp4|avi|mov)$"), "")
        clean = clean.replace(Regex("(?i)\\b(1080p|720p|WEB-DL|x264|x265|HDHub4u|ESub).*$"), "")
        clean = clean.trim(' ', '-', '•', ':')

        return if (clean.isBlank()) "Episode $epNum" else clean
    }

    // ========================================================
    // ADVANCED REGEX STRIPPER & SIMILARITY CHECKER
    // ========================================================

    fun extractMovieQueryAndYear(raw: String): Pair<String, String?> {
        var text = raw.substringBeforeLast('.')

        // 1. Strip domain names (e.g. "www.uindex.org", "uindex.net", "Www Uindex Org")
        text = text.replace(Regex("(?i)\\b(https?://)?(www\\.)?[a-z0-9_-]+[.\\s]+(org|com|net|in|top|xyz|me|io|co|info|biz|club|site|online|tv|ru|cc|to)\\b"), " ")

        // 2. Strip uploader & tracker watermarks & standalone domain indicators
        text = text.replace(Regex("(?i)\\b(www\\s*)?(uindex|uindexorg|yts|yify|rarbg|psa|pahe|galaxytv|tgx|qxr|1337x|torrent|extratorrent|eztv|directdl)(\\s*(org|com|net))?\\b"), " ")
        text = text.replace(Regex("(?i)\\b(www|org|com|net)\\b"), " ")

        // Normalize underscores and dots to spaces early so word boundaries \b work on all tags
        text = text.replace('_', ' ').replace('.', ' ')

        // 3. Extract parenthesized or bracketed release year first e.g. (2015), [2015], (2026)
        val parenYearMatcher = Pattern.compile("[\\[\\(]\\s*(19\\d{2}|20\\d{2})\\s*[\\]\\)]").matcher(text)
        var year: String? = null
        if (parenYearMatcher.find()) {
            year = parenYearMatcher.group(1)
            text = text.substring(0, parenYearMatcher.start()) + " " + text.substring(parenYearMatcher.end())
        }

        // 4. Extract bare trailing 4-digit year (e.g. "The Visit 2015", "Crime 101 2026")
        if (year == null) {
            val trailingYearMatcher = Pattern.compile("(?i)(?:^|\\s+)\\b(19\\d{2}|20\\d{2})\\b(?:\\s*$)").matcher(text)
            if (trailingYearMatcher.find()) {
                year = trailingYearMatcher.group(1)
                text = text.substring(0, trailingYearMatcher.start()) + " " + text.substring(trailingYearMatcher.end())
            }
        }

        // 5. Extract any other 4-digit release year (1900-2099)
        if (year == null) {
            val yearMatcher = Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b").matcher(text)
            var lastYearMatch: String? = null
            var lastStart = -1
            var lastEnd = -1
            while (yearMatcher.find()) {
                lastYearMatch = yearMatcher.group(1)
                lastStart = yearMatcher.start()
                lastEnd = yearMatcher.end()
            }
            if (lastYearMatch != null) {
                year = lastYearMatch
                text = text.substring(0, lastStart) + " " + text.substring(lastEnd)
            }
        }

        // 6. Strip technical rip tags, codecs, audio, resolutions, and release tags
        val cleanupTags = listOf(
            "(?i)\\b(2160p|1080p|1080i|720p|480p|FHD|UHD|4K|HDTV|WEB-?DL|WEBRip|BluRay|BRRip|DVDRip|IMAX|Remux|WEB(\\s*Line)?|TeleSync|TS|CAM|HDCAM|HDTS|Line)\\b",
            "(?i)\\b(x264|x265|H\\.?264|H\\.?265|HEVC|AVC|10bit|8bit|HDR10?\\+?|DV|Dolby)\\b",
            "(?i)\\b(AAC(5[.\\s]?1|2[.\\s]?0)?|AC3|EAC3|DTS|DDP5[.\\s]?1|DD5[.\\s]?1|5[.\\s]?1CH|2[.\\s]?0CH|MP3|Dual\\s*Audio|Hindi|D)\\b",
            "(?i)\\b(AMZN|NF|ATVP|DSNP|HMAX|MAX)\\b",
            "(?i)\\b(BONE|GalaxyRG|GalaxyTV|YTS|YIFY|RARBG|PSA|Pahe|WORLD)\\b",
            "(?i)\\b\\d+(MB|GB)\\b",
            "(?i)-[A-Za-z0-9_]+$",
            "(?i)\\[[^\\]]*\\]",
            "(?i)\\([^\\)]*\\)"
        )
        for (tag in cleanupTags) {
            text = text.replace(Regex(tag), " ")
        }
        if (year != null) {
            text = text.replace(Regex("\\b${Regex.escape(year)}\\b"), " ")
        }

        // Strip any remaining bare trailing 4-digit year that might have emerged after tag stripping
        val trailingBareYearMatcher = Pattern.compile("(?i)\\s+\\b(19\\d{2}|20\\d{2})\\b\\s*$").matcher(text)
        if (trailingBareYearMatcher.find()) {
            if (year == null) {
                year = trailingBareYearMatcher.group(1)
            }
            text = text.substring(0, trailingBareYearMatcher.start())
        }

        // 7. Clean remaining punctuation, dangling parentheses, hyphens, and multi-spaces
        text = text.replace(Regex("[()\\[\\]{}]"), " ")
        text = text.replace(Regex("^\\s*-\\s*|\\s*-\\s*$"), " ")
        text = text.replace(Regex("\\s+"), " ").trim()

        return Pair(text, year)
    }

    fun isTitleSimilar(query: String, candidate: String): Boolean {
        val stopWords = setOf("the", "a", "an", "of", "and", "in", "on", "at", "to", "for", "with", "by", "film", "movie")
        val qTokens = query.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() && it !in stopWords }
        val cTokens = candidate.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() && it !in stopWords }

        if (qTokens.isEmpty() || cTokens.isEmpty()) return false

        var qMatches = 0
        for (q in qTokens) {
            if (cTokens.any { c -> c == q || (c.length > 3 && (c.contains(q) || q.contains(c))) }) {
                qMatches++
            }
        }

        var cMatches = 0
        for (c in cTokens) {
            if (qTokens.any { q -> q == c || (q.length > 3 && (q.contains(c) || c.contains(q))) }) {
                cMatches++
            }
        }

        val qOverlap = qMatches.toDouble() / qTokens.size.toDouble()
        val cOverlap = cMatches.toDouble() / cTokens.size.toDouble()
        return qOverlap >= 0.40 || cOverlap >= 0.75
    }

    fun cleanSeriesTitle(raw: String): String {
        var text = raw
        val cleanupTags = listOf(
            "(?i)\\b(Complete|Series|Season|S\\d+|Pack|1080p|720p|480p|BluRay|WEB-?DL|WEBRip|x264|x265|HEVC)\\b",
            "(?i)\\[[^\\]]*\\]",
            "(?i)\\([^\\)]*\\)"
        )
        for (tag in cleanupTags) {
            text = text.replace(Regex(tag), "")
        }
        return text.replace('.', ' ').replace('_', ' ').replace('-', ' ').replace(Regex("\\s+"), " ").trim()
    }

    fun cleanEpisodeTitleFromFileName(
        rawFileName: String,
        seasonNumber: Int,
        episodeNumber: Int,
        seriesName: String = ""
    ): String {
        var text = rawFileName.substringBeforeLast('.')

        // 1. Remove dots and underscores first so words and series titles can match cleanly
        text = text.replace('.', ' ').replace('_', ' ')

        // 2. Strip series name if provided
        if (seriesName.isNotBlank()) {
            val normalizedSeries = seriesName.replace('.', ' ').replace('_', ' ').trim()
            val escapedSeries = Regex.escape(normalizedSeries)
            text = text.replace(Regex(escapedSeries, RegexOption.IGNORE_CASE), " ")
        }

        // 3. Strip season and episode codes
        val sTag = "S" + seasonNumber.toString().padStart(2, '0')
        val eTag = "E" + episodeNumber.toString().padStart(2, '0')
        val epCodePattern = "(?i)($sTag$eTag|${seasonNumber}x${episodeNumber}|Episode\\s*0*$episodeNumber)"
        text = text.replace(Regex(epCodePattern), " ")
        text = text.replace(Regex("(?i)\\bS\\d{1,2}[\\s._-]*E\\d{1,3}\\b"), " ")
        text = text.replace(Regex("(?i)\\b\\d{1,2}x\\d{1,3}\\b"), " ")
        text = text.replace(Regex("(?i)\\b(Episode|Ep|E)[\\s._-]*\\d{1,3}\\b"), " ")

        val cleanupTags = listOf(
            "(?i)\\b(2160p|1080p|1080i|720p|480p|FHD|UHD|4K|HDTV|WEB-?DL|WEBRip|BluRay|BRRip|DVDRip)\\b",
            "(?i)\\b(x264|x265|H\\.?264|H\\.?265|HEVC|AVC|10bit|8bit|HDR10?)\\b",
            "(?i)\\b(AAC|AC3|EAC3|DTS|DDP5\\.1|5\\.1CH|2\\.0CH|MP3)\\b",
            "(?i)\\[[^\\]]*\\]",
            "(?i)\\([^\\)]*\\)"
        )
        for (tag in cleanupTags) {
            text = text.replace(Regex(tag), " ")
        }

        // Clean leading/trailing/standalone hyphens and punctuation
        text = text.replace(Regex("^[\\s\\-:—–]+"), "")
        text = text.replace(Regex("[\\s\\-:—–]+$"), "")
        text = text.replace(Regex("\\s+-\\s+"), " ")
        text = text.replace(Regex("\\s+"), " ").trim()

        return if (text.isBlank() || text.equals("Episode", ignoreCase = true) || (seriesName.isNotBlank() && text.equals(seriesName, ignoreCase = true))) {
            "Episode $episodeNumber"
        } else {
            text
        }
    }

    fun parseSeasonAndEpisodeNumbers(fileName: String): Pair<Int, Int>? {
        val sEpPattern = Pattern.compile("(?i)[sS](\\d{1,2})[eE](\\d{1,2})")
        val matcher = sEpPattern.matcher(fileName)
        if (matcher.find()) {
            return Pair(matcher.group(1)?.toIntOrNull() ?: 1, matcher.group(2)?.toIntOrNull() ?: 1)
        }

        val altPattern = Pattern.compile("(?i)(\\d{1,2})x(\\d{1,2})")
        val altMatcher = altPattern.matcher(fileName)
        if (altMatcher.find()) {
            return Pair(altMatcher.group(1)?.toIntOrNull() ?: 1, altMatcher.group(2)?.toIntOrNull() ?: 1)
        }

        val standalonePattern = Pattern.compile("(?i)Episode\\s*(\\d{1,3})")
        val standaloneMatcher = standalonePattern.matcher(fileName)
        if (standaloneMatcher.find()) {
            return Pair(1, standaloneMatcher.group(1)?.toIntOrNull() ?: 1)
        }

        return null
    }

    // ========================================================
    // BACKWARD COMPATIBILITY HELPERS
    // ========================================================

    suspend fun resolveCleanTitle(
        seriesName: String,
        seasonNum: Int,
        epNum: Int,
        rawFileName: String
    ): String {
        val epMeta = resolveEpisode(seriesName, 0L, seasonNum, epNum, rawFileName)
        return epMeta.officialTitle
    }

    fun cleanOfflineFileName(rawFileName: String, seriesName: String, epNum: Int): String {
        return cleanEpisodeTitleFromFileName(rawFileName, 1, epNum, seriesName)
    }

    private fun toTitleCase(input: String): String {
        val minorWords = setOf("a", "an", "the", "and", "but", "or", "for", "nor", "on", "at", "to", "from", "by", "of", "in")
        return input.split(" ").mapIndexed { index, word ->
            if (word.isBlank()) ""
            else {
                val lower = word.lowercase()
                if (index == 0 || lower !in minorWords) {
                    lower.replaceFirstChar { it.uppercase() }
                } else {
                    lower
                }
            }
        }.joinToString(" ")
    }

    // ========================================================
    // RICH TITLE DETAIL, HTTP TRAILER & WEBVTT CAPTION ENGINE
    // ========================================================

    @Keep
    @Immutable
    data class RichCastMember(
        val id: String,
        val name: String,
        val character: String,
        val profileUrl: String
    ) {
        fun toJsonObject(): JSONObject = JSONObject().apply {
            put("id", id)
            put("name", name)
            put("character", character)
            put("profileUrl", profileUrl)
        }

        companion object {
            fun fromJsonObject(json: JSONObject): RichCastMember? {
                val name = json.optString("name", "").trim()
                if (name.isBlank()) return null
                return RichCastMember(
                    id = json.optString("id", ""),
                    name = name,
                    character = json.optString("character", ""),
                    profileUrl = json.optString("profileUrl", "")
                )
            }
        }
    }

    @Keep
    @Immutable
    data class TrailerStreamOption(
        val qualityLabel: String,
        val url: String,
        val isHls: Boolean = false,
        val userAgent: String? = null,
        val referer: String? = null
    ) {
        fun toJsonObject(): JSONObject = JSONObject().apply {
            put("qualityLabel", qualityLabel)
            put("url", url)
            put("isHls", isHls)
            put("userAgent", userAgent ?: "")
            put("referer", referer ?: "")
        }

        companion object {
            fun fromJsonObject(json: JSONObject): TrailerStreamOption? {
                val url = json.optString("url", "").trim()
                if (url.isBlank()) return null
                return TrailerStreamOption(
                    qualityLabel = json.optString("qualityLabel", "Auto"),
                    url = url,
                    isHls = json.optBoolean("isHls", false),
                    userAgent = json.optString("userAgent", "").takeIf { it.isNotBlank() },
                    referer = json.optString("referer", "").takeIf { it.isNotBlank() }
                )
            }
        }
    }

    @Keep
    @Immutable
    data class RichCrewMember(
        val name: String,
        val job: String,
        val department: String = "",
        val profileUrl: String = ""
    ) {
        fun toJsonObject(): JSONObject = JSONObject().apply {
            put("name", name)
            put("job", job)
            put("department", department)
            put("profileUrl", profileUrl)
        }

        companion object {
            fun fromJsonObject(json: JSONObject): RichCrewMember? {
                val name = json.optString("name", "").trim()
                val job = json.optString("job", "").trim()
                if (name.isBlank()) return null
                return RichCrewMember(
                    name = name,
                    job = job,
                    department = json.optString("department", ""),
                    profileUrl = json.optString("profileUrl", "")
                )
            }
        }
    }

    @Keep
    @Immutable
    data class RichMediaPhoto(
        val url: String,
        val thumbUrl: String = url,
        val aspectRatio: Float = 16f / 9f
    ) {
        fun toJsonObject(): JSONObject = JSONObject().apply {
            put("url", url)
            put("thumbUrl", thumbUrl)
            put("aspectRatio", aspectRatio.toDouble())
        }

        companion object {
            fun fromJsonObject(json: JSONObject): RichMediaPhoto? {
                val url = json.optString("url", "").trim()
                if (url.isBlank() || isDriveVideoFrameUrl(url)) return null
                val thumb = json.optString("thumbUrl", url).trim().ifBlank { url }
                val ar = json.optDouble("aspectRatio", (16.0 / 9.0)).toFloat().takeIf { it > 0.2f } ?: (16f / 9f)
                return RichMediaPhoto(url = url, thumbUrl = thumb, aspectRatio = ar)
            }
        }
    }

    @Keep
    @Immutable
    data class RichUserReview(
        val author: String,
        val content: String,
        val rating: String = "",
        val createdAt: String = "",
        val avatarUrl: String = ""
    ) {
        fun toJsonObject(): JSONObject = JSONObject().apply {
            put("author", author)
            put("content", content)
            put("rating", rating)
            put("createdAt", createdAt)
            put("avatarUrl", avatarUrl)
        }

        companion object {
            fun fromJsonObject(json: JSONObject): RichUserReview? {
                val content = json.optString("content", "").trim()
                if (content.isBlank()) return null
                return RichUserReview(
                    author = json.optString("author", "IMDb User").trim().ifBlank { "IMDb User" },
                    content = content,
                    rating = json.optString("rating", "").trim(),
                    createdAt = json.optString("createdAt", "").trim(),
                    avatarUrl = json.optString("avatarUrl", "").trim()
                )
            }
        }
    }

    @Keep
    @Immutable
    data class TrailerAsset(
        val id: String,
        val title: String,
        val thumbnailUrl: String,
        val durationSeconds: Int = 0,
        val streams: List<TrailerStreamOption> = emptyList(),
        val youtubeVideoId: String? = null,
        val imdbVideoId: String? = null,
        val captionUrl: String? = null,
        val type: String = "Trailer",
        val durationFormatted: String = "",
        val publishedAt: String = "",
        val channelName: String = "",
        val isOfficial: Boolean = false,
        val isVerifiedChannel: Boolean = false
    ) {
        fun toJsonObject(): JSONObject = JSONObject().apply {
            put("id", id)
            put("title", title)
            put("thumbnailUrl", thumbnailUrl)
            put("durationSeconds", durationSeconds)
            put("youtubeVideoId", youtubeVideoId ?: "")
            put("imdbVideoId", imdbVideoId ?: "")
            put("captionUrl", captionUrl ?: "")
            put("type", type)
            put("durationFormatted", durationFormatted)
            put("publishedAt", publishedAt)
            put("channelName", channelName)
            put("isOfficial", isOfficial)
            put("isVerifiedChannel", isVerifiedChannel)
            val arr = JSONArray()
            streams.forEach { arr.put(it.toJsonObject()) }
            put("streams", arr)
        }

        companion object {
            fun fromJsonObject(json: JSONObject): TrailerAsset? {
                val id = json.optString("id", "").trim()
                val title = json.optString("title", "").trim()
                if (id.isBlank() && title.isBlank()) return null
                val streamList = mutableListOf<TrailerStreamOption>()
                val arr = json.optJSONArray("streams")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        TrailerStreamOption.fromJsonObject(obj)?.let { streamList.add(it) }
                    }
                }
                val durSecs = json.optInt("durationSeconds", 0)
                val durFmt = json.optString("durationFormatted", "").trim()
                    .ifBlank { if (durSecs > 0) formatDurationSeconds(durSecs) else "" }
                return TrailerAsset(
                    id = id.ifBlank { title },
                    title = title.ifBlank { "Trailer" },
                    thumbnailUrl = json.optString("thumbnailUrl", ""),
                    durationSeconds = durSecs,
                    streams = streamList,
                    youtubeVideoId = json.optString("youtubeVideoId", "").takeIf { it.isNotBlank() },
                    imdbVideoId = json.optString("imdbVideoId", "").takeIf { it.isNotBlank() },
                    captionUrl = json.optString("captionUrl", "").takeIf { it.isNotBlank() },
                    type = json.optString("type", "Trailer").trim().ifBlank { "Trailer" },
                    durationFormatted = durFmt,
                    publishedAt = json.optString("publishedAt", "").trim(),
                    channelName = json.optString("channelName", "").trim(),
                    isOfficial = json.optBoolean("isOfficial", false),
                    isVerifiedChannel = json.optBoolean("isVerifiedChannel", false)
                )
            }
        }
    }

    @Keep
    @Immutable
    data class RichTitleDetail(
        val canonicalId: String,
        val title: String,
        val schemaVersion: Int = RICH_DETAIL_SCHEMA_VERSION,
        val originalTitle: String = "",
        val mediaType: WatchlistMediaType = WatchlistMediaType.MOVIE,
        val year: String = "",
        val releaseDate: String = "",
        val releaseStatus: String = "",
        val contentRating: String = "",
        val runtimeFormatted: String = "",
        val runtimeMinutes: Int = 0,
        val imdbId: String = "",
        val tmdbId: Int? = null,
        val tmdbCollectionId: Int? = null,
        val tmdbCollectionName: String = "",
        val imdbRating: String = "",
        val imdbVoteCount: String = "",
        val metascore: String = "",
        val tmdbRating: String = "",
        val tmdbVoteCount: String = "",
        val popularityRank: String = "",
        val genres: List<String> = emptyList(),
        val overview: String = "",
        val tagline: String = "",
        val directorOrCreator: String = "",
        val directors: List<String> = emptyList(),
        val writers: List<String> = emptyList(),
        val producers: List<String> = emptyList(),
        val fullCrew: List<RichCrewMember> = emptyList(),
        val originCountries: List<String> = emptyList(),
        val spokenLanguages: List<String> = emptyList(),
        val productionCompanies: List<String> = emptyList(),
        val keywords: List<String> = emptyList(),
        val budgetFormatted: String = "",
        val revenueFormatted: String = "",
        val awardsSummary: String = "",
        val officialHomepage: String = "",
        val posterUrl: String = "",
        val backdropUrl: String = "",
        val cast: List<RichCastMember> = emptyList(),
        val photos: List<RichMediaPhoto> = emptyList(),
        val userReviews: List<RichUserReview> = emptyList(),
        val totalReviewCount: Int = 0,
        val totalSeasonCount: Int = 0,
        val totalEpisodeCount: Int = 0,
        val moreLikeThis: List<GlobalSearchResult> = emptyList(),
        val trailers: List<TrailerAsset> = emptyList(),
        val fetchedAtMs: Long = System.currentTimeMillis()
    ) {
        fun toJsonObject(): JSONObject = JSONObject().apply {
            put("canonicalId", canonicalId)
            put("title", title)
            put("schemaVersion", schemaVersion)
            put("originalTitle", originalTitle)
            put("mediaType", mediaType.name)
            put("year", year)
            put("releaseDate", releaseDate)
            put("releaseStatus", releaseStatus)
            put("contentRating", contentRating)
            put("runtimeFormatted", runtimeFormatted)
            put("runtimeMinutes", runtimeMinutes)
            put("imdbId", imdbId)
            if (tmdbId != null) put("tmdbId", tmdbId) else put("tmdbId", JSONObject.NULL)
            if (tmdbCollectionId != null) put("tmdbCollectionId", tmdbCollectionId) else put("tmdbCollectionId", JSONObject.NULL)
            put("tmdbCollectionName", tmdbCollectionName)
            put("imdbRating", imdbRating)
            put("imdbVoteCount", imdbVoteCount)
            put("metascore", metascore)
            put("tmdbRating", tmdbRating)
            put("tmdbVoteCount", tmdbVoteCount)
            put("popularityRank", popularityRank)
            put("genres", JSONArray(genres))
            put("overview", overview)
            put("tagline", tagline)
            put("directorOrCreator", directorOrCreator)
            put("directors", JSONArray(directors))
            put("writers", JSONArray(writers))
            put("producers", JSONArray(producers))
            put("fullCrew", JSONArray().apply { fullCrew.forEach { put(it.toJsonObject()) } })
            put("originCountries", JSONArray(originCountries))
            put("spokenLanguages", JSONArray(spokenLanguages))
            put("productionCompanies", JSONArray(productionCompanies))
            put("keywords", JSONArray(keywords))
            put("budgetFormatted", budgetFormatted)
            put("revenueFormatted", revenueFormatted)
            put("awardsSummary", awardsSummary)
            put("officialHomepage", officialHomepage)
            put("posterUrl", posterUrl)
            put("backdropUrl", backdropUrl)
            put("cast", JSONArray().apply { cast.forEach { put(it.toJsonObject()) } })
            put("photos", JSONArray().apply { photos.forEach { put(it.toJsonObject()) } })
            put("userReviews", JSONArray().apply { userReviews.forEach { put(it.toJsonObject()) } })
            put("totalReviewCount", totalReviewCount)
            put("totalSeasonCount", totalSeasonCount)
            put("totalEpisodeCount", totalEpisodeCount)
            put("moreLikeThis", JSONArray().apply {
                moreLikeThis.forEach { rec ->
                    put(JSONObject().apply {
                        put("id", rec.id)
                        put("title", rec.title)
                        put("normalizedTitle", rec.normalizedTitle)
                        put("mediaType", rec.mediaType.name)
                        put("year", rec.year)
                        put("genre", rec.genre)
                        put("overview", rec.overview)
                        put("posterUrl", rec.posterUrl)
                        put("backdropUrl", rec.backdropUrl)
                        put("rating", rec.rating)
                    })
                }
            })
            put("trailers", JSONArray().apply { trailers.forEach { put(it.toJsonObject()) } })
            put("fetchedAtMs", fetchedAtMs)
        }

        companion object {
            private fun JSONObject.optStringList(key: String): List<String> {
                val out = mutableListOf<String>()
                optJSONArray(key)?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optString(i, "").trim().takeIf { it.isNotBlank() }?.let { out.add(it) }
                    }
                }
                return out
            }

            fun fromJsonObject(json: JSONObject): RichTitleDetail? {
                val canonicalId = json.optString("canonicalId", "").trim()
                val title = json.optString("title", "").trim()
                if (canonicalId.isBlank() || title.isBlank()) return null

                val mediaType = if (json.optString("mediaType", "MOVIE") == WatchlistMediaType.SERIES.name) {
                    WatchlistMediaType.SERIES
                } else {
                    WatchlistMediaType.MOVIE
                }

                val genres = json.optStringList("genres")
                val directors = json.optStringList("directors")
                val writers = json.optStringList("writers")
                val producers = json.optStringList("producers")
                val originCountries = json.optStringList("originCountries")
                val spokenLanguages = json.optStringList("spokenLanguages")
                val productionCompanies = json.optStringList("productionCompanies")
                val keywords = json.optStringList("keywords")

                val cast = mutableListOf<RichCastMember>()
                json.optJSONArray("cast")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { RichCastMember.fromJsonObject(it) }?.let { cast.add(it) }
                    }
                }

                val crew = mutableListOf<RichCrewMember>()
                json.optJSONArray("fullCrew")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { RichCrewMember.fromJsonObject(it) }?.let { crew.add(it) }
                    }
                }

                val photos = mutableListOf<RichMediaPhoto>()
                json.optJSONArray("photos")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { RichMediaPhoto.fromJsonObject(it) }?.let { photos.add(it) }
                    }
                }

                val reviews = mutableListOf<RichUserReview>()
                json.optJSONArray("userReviews")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { RichUserReview.fromJsonObject(it) }?.let { reviews.add(it) }
                    }
                }

                val recs = mutableListOf<GlobalSearchResult>()
                json.optJSONArray("moreLikeThis")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val recObj = arr.optJSONObject(i) ?: continue
                        val recId = recObj.optString("id", "").trim()
                        val recTitle = recObj.optString("title", "").trim()
                        if (recId.isBlank() || recTitle.isBlank()) continue
                        val recType = if (recObj.optString("mediaType", "MOVIE") == WatchlistMediaType.SERIES.name) {
                            WatchlistMediaType.SERIES
                        } else {
                            WatchlistMediaType.MOVIE
                        }
                        recs.add(
                            GlobalSearchResult(
                                id = recId,
                                title = recTitle,
                                normalizedTitle = recObj.optString("normalizedTitle", WatchlistManager.normalizeTitle(recTitle)),
                                mediaType = recType,
                                year = recObj.optString("year", ""),
                                genre = recObj.optString("genre", ""),
                                overview = recObj.optString("overview", ""),
                                posterUrl = recObj.optString("posterUrl", "").takeUnless { isDriveVideoFrameUrl(it) }.orEmpty(),
                                backdropUrl = recObj.optString("backdropUrl", "").takeUnless { isDriveVideoFrameUrl(it) }.orEmpty(),
                                rating = recObj.optString("rating", ""),
                                isInDrive = false
                            )
                        )
                    }
                }

                val trailers = mutableListOf<TrailerAsset>()
                json.optJSONArray("trailers")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { TrailerAsset.fromJsonObject(it) }?.let { trailers.add(it) }
                    }
                }

                val tmdbIdVal = if (json.isNull("tmdbId")) null else json.optInt("tmdbId", 0).takeIf { it > 0 }
                val colIdVal = if (json.isNull("tmdbCollectionId")) null else json.optInt("tmdbCollectionId", 0).takeIf { it > 0 }

                return RichTitleDetail(
                    canonicalId = canonicalId,
                    title = title,
                    schemaVersion = json.optInt("schemaVersion", 1),
                    originalTitle = json.optString("originalTitle", ""),
                    mediaType = mediaType,
                    year = json.optString("year", ""),
                    releaseDate = json.optString("releaseDate", ""),
                    releaseStatus = json.optString("releaseStatus", ""),
                    contentRating = json.optString("contentRating", ""),
                    runtimeFormatted = json.optString("runtimeFormatted", ""),
                    runtimeMinutes = json.optInt("runtimeMinutes", 0),
                    imdbId = json.optString("imdbId", ""),
                    tmdbId = tmdbIdVal,
                    tmdbCollectionId = colIdVal,
                    tmdbCollectionName = json.optString("tmdbCollectionName", ""),
                    imdbRating = json.optString("imdbRating", ""),
                    imdbVoteCount = json.optString("imdbVoteCount", ""),
                    metascore = json.optString("metascore", ""),
                    tmdbRating = json.optString("tmdbRating", ""),
                    tmdbVoteCount = json.optString("tmdbVoteCount", ""),
                    popularityRank = json.optString("popularityRank", ""),
                    genres = genres,
                    overview = json.optString("overview", ""),
                    tagline = json.optString("tagline", ""),
                    directorOrCreator = json.optString("directorOrCreator", ""),
                    directors = directors,
                    writers = writers,
                    producers = producers,
                    fullCrew = crew,
                    originCountries = originCountries,
                    spokenLanguages = spokenLanguages,
                    productionCompanies = productionCompanies,
                    keywords = keywords,
                    budgetFormatted = json.optString("budgetFormatted", ""),
                    revenueFormatted = json.optString("revenueFormatted", ""),
                    awardsSummary = json.optString("awardsSummary", ""),
                    officialHomepage = json.optString("officialHomepage", ""),
                    posterUrl = json.optString("posterUrl", "").takeUnless { isDriveVideoFrameUrl(it) }.orEmpty(),
                    backdropUrl = json.optString("backdropUrl", "").takeUnless { isDriveVideoFrameUrl(it) }.orEmpty(),
                    cast = cast,
                    photos = photos,
                    userReviews = reviews,
                    totalReviewCount = json.optInt("totalReviewCount", reviews.size),
                    totalSeasonCount = json.optInt("totalSeasonCount", 0),
                    totalEpisodeCount = json.optInt("totalEpisodeCount", 0),
                    moreLikeThis = recs,
                    trailers = trailers,
                    fetchedAtMs = json.optLong("fetchedAtMs", System.currentTimeMillis())
                )
            }
        }
    }

    const val RICH_DETAIL_SCHEMA_VERSION = 5
    private const val RICH_DETAIL_TTL_MS = 7L * 24 * 60 * 60 * 1000L
    private const val RICH_DETAIL_SPARSE_TTL_MS = 6L * 60 * 60 * 1000L
    private const val RICH_DETAIL_EMPTY_TRAILER_TTL_MS = 5L * 60 * 1000L
    private const val RICH_DETAIL_EMPTY_CAST_PHOTOS_TTL_MS = 5L * 60 * 1000L
    private const val RICH_DETAIL_EMPTY_IMDB_RATING_TTL_MS = 2L * 60 * 1000L
    private const val RICH_DETAIL_EMPTY_TMDB_RATING_TTL_MS = 5L * 60 * 1000L
    private const val TMDB_PRIMARY_BASE_URL = "https://api.tmdb.org"
    private const val TMDB_FALLBACK_BASE_URL = "https://api.themoviedb.org"
    private const val OMDB_API_KEY = ""
    private const val WIKIMEDIA_USER_AGENT =
        "ClotubeAndroid/1.0 (https://github.com/clotube; contact@clotube.app)"
    private val IMDB_PERSON_V1_REGEX = Regex("""\._V1_.*(\.\w+)$""")
    private val personPhotoCache = ConcurrentHashMap<String, String>()
    private const val TRAILER_TAG = "ClotubeTrailer"
    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val YOUTUBE_ORIGIN = "https://www.youtube.com"
    private const val YOUTUBE_REFERER = "https://www.youtube.com/"

    private val KNOWN_STUDIO_KEYWORDS = listOf(
        "pictures", "studios", "films", "entertainment", "productions",
        "netflix", "prime video", "hbo", "apple tv", "disney", "warner",
        "universal", "sony", "paramount", "lionsgate", "a24",
        "yash raj", "dharma", "red chillies", "t-series", "saregama",
        "hombale", "maddock", "zee", "eros", "jio", "mythri", "dneg", "prime focus"
    )

    private val TRAILER_REJECTED_TERMS = listOf(
        "fan made", "fan-made", "fan trailer", "concept", "ai generated",
        "reaction", "review", "explained", "breakdown", "ending",
        "full movie", "lyrical", "jukebox", "song", "ost",
        "interview", "making of", "recap", "parody", "spoof", "tribute"
    )

    internal fun logTrailerEvent(message: String, isWarning: Boolean = false) {
        try {
            if (isWarning) Log.w(TRAILER_TAG, message) else Log.d(TRAILER_TAG, message)
        } catch (_: Throwable) {
            println("[$TRAILER_TAG] $message")
        }
        try {
            if (isWarning) {
                ClotubeDiagnosticsLogger.w(TRAILER_TAG, message)
            } else {
                ClotubeDiagnosticsLogger.i(TRAILER_TAG, message)
            }
        } catch (_: Throwable) {
        }
    }

    private val overviewHintCache = ConcurrentHashMap<String, String>()

    fun seedOverviewHint(title: String, mediaType: WatchlistMediaType, overview: String) {
        val cleanOverview = overview.trim()
        val normTitle = WatchlistManager.normalizeTitle(title.trim())
        if (cleanOverview.isBlank() || normTitle.isBlank()) return
        overviewHintCache["${mediaType.name}_$normTitle"] = cleanOverview
    }

    private val richHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val tmdbHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private data class TmdbFetchResult(
        val body: String?,
        val status: String
    )

    private data class HttpStatusResponse(
        val code: Int,
        val body: String?
    )

    private data class RatingFetchResult(
        val imdbRating: String = "",
        val imdbVoteCount: String = "",
        val metascore: String = "",
        val awardsSummary: String = "",
        val runtimeFormatted: String = "",
        val runtimeMinutes: Int = 0,
        val source: String = "",
        val cinLiveStatus: String = "skip",
        val gqlStatus: String = "skip",
        val omdbStatus: String = "skip",
        val debugStatus: String = ""
    )

    private val ratingHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4500, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
    }

    private fun formatTmdbErrorDetail(errorBody: String?): String {
        val (code, msg) = TmdbKeyPreferences.parseTmdbError(errorBody)
        return if (code != null || !msg.isNullOrBlank()) {
            "(code=${code ?: -1}:${msg ?: "error"})"
        } else {
            ""
        }
    }

    private fun executeTmdbGetWithStatus(pathAndQuery: String): TmdbFetchResult {
        val normalizedPath = if (pathAndQuery.startsWith("/")) pathAndQuery else "/$pathAndQuery"
        val v3Path = if (normalizedPath.startsWith("/3/")) normalizedPath else "/3$normalizedPath"

        // Fast fail when the user has not configured a BYOK TMDB key (zero wasted HTTP calls)
        if (TmdbKeyPreferences.buildTmdbRequest(TMDB_PRIMARY_BASE_URL, v3Path) == null) {
            logD(TAG, "TMDB skipped: no API key configured")
            return TmdbFetchResult(body = null, status = "no_key")
        }

        val baseHosts = listOf(TMDB_PRIMARY_BASE_URL, TMDB_FALLBACK_BASE_URL)
        var lastStatus = "none"
        for ((index, baseHost) in baseHosts.withIndex()) {
            val hostLabel = if (index == 0) "api.tmdb.org" else "api.themoviedb.org"
            val built = TmdbKeyPreferences.buildTmdbRequest(baseHost, v3Path)
            if (built == null) {
                logD(TAG, "TMDB skipped: no API key configured")
                return TmdbFetchResult(body = null, status = "no_key")
            }
            val (urlStr, headers) = built
            try {
                val requestBuilder = Request.Builder()
                    .url(urlStr)
                    .get()
                    .header("User-Agent", BROWSER_USER_AGENT)
                headers.forEach { (k, v) -> requestBuilder.header(k, v) }
                tmdbHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                    val code = response.code
                    if (response.isSuccessful) {
                        TmdbKeyPreferences.clearAuthError()
                        val statusTag = "$hostLabel:HTTP_$code"
                        val body = response.body?.string()?.takeIf { it.isNotBlank() }
                        logD(TAG, "TMDB $statusTag for ${v3Path.substringBefore('?')}")
                        return TmdbFetchResult(body = body, status = statusTag)
                    }
                    val errBody = response.body?.string()
                    if (code == 401) {
                        val (tmdbCode, tmdbMsg) = TmdbKeyPreferences.parseTmdbError(errBody)
                        TmdbKeyPreferences.reportAuthError(tmdbCode, tmdbMsg)
                    }
                    val errDetail = if (code in 400..499) formatTmdbErrorDetail(errBody) else ""
                    val statusTag = "$hostLabel:HTTP_$code$errDetail"
                    lastStatus = statusTag
                    logD(TAG, "TMDB $statusTag for ${v3Path.substringBefore('?')}")
                    // Only retry fallback host on 5xx / 429; never retry 400/401/403/404
                    if (code != 429 && code < 500) {
                        return TmdbFetchResult(body = null, status = statusTag)
                    }
                }
            } catch (e: java.io.IOException) {
                lastStatus = "$hostLabel:IO_${e.javaClass.simpleName}"
                logD(TAG, "TMDB IO error on $hostLabel: ${e.message}")
            } catch (e: Exception) {
                lastStatus = "$hostLabel:ERR_${e.javaClass.simpleName}"
                logD(TAG, "TMDB error on $hostLabel: ${e.message}")
                return TmdbFetchResult(body = null, status = lastStatus)
            }
        }
        return TmdbFetchResult(body = null, status = lastStatus)
    }

    internal fun executeTmdbGet(pathAndQuery: String): String? =
        executeTmdbGetWithStatus(pathAndQuery).body

    private fun parseCleanRating(raw: Any?): String {
        val str = raw?.toString()?.trim()?.substringBefore('/')?.trim().orEmpty()
        if (str.isBlank() || str.equals("N/A", true) || str.equals("null", true) || str.equals("none", true)) {
            return ""
        }
        val value = str.toDoubleOrNull() ?: return ""
        if (value <= 0.0 || value > 10.0) return ""
        return String.format(Locale.US, "%.1f", value)
    }

    private fun sanitizeNumericRating(raw: String): String = parseCleanRating(raw)

    private fun executeHttpGetWithStatus(
        url: String,
        headers: Map<String, String> = mapOf("User-Agent" to BROWSER_USER_AGENT),
        client: OkHttpClient = richHttpClient
    ): HttpStatusResponse {
        return try {
            val builder = Request.Builder().url(url).get()
            headers.forEach { (k, v) -> builder.header(k, v) }
            client.newCall(builder.build()).execute().use { response ->
                HttpStatusResponse(
                    code = response.code,
                    body = response.body?.string()
                )
            }
        } catch (_: Exception) {
            HttpStatusResponse(code = -1, body = null)
        }
    }

    private suspend fun resolveImdbRatingChain(
        imdbId: String,
        mediaType: WatchlistMediaType
    ): RatingFetchResult = withContext(Dispatchers.IO) {
        if (!imdbId.startsWith("tt")) {
            return@withContext RatingFetchResult(debugStatus = "no_imdb_id")
        }
        val cType = if (mediaType == WatchlistMediaType.SERIES) "series" else "movie"
        var cinLiveStatus = "skip"
        var gqlStatus = "skip"
        var omdbStatus = "skip"
        var awardsSummary = ""
        var runtimeFormatted = ""
        var runtimeMinutes = 0
        var metascore = ""
        var voteCount = ""

        // Source A — cinemeta-live.strem.io
        val cinLiveResp = executeHttpGetWithStatus(
            url = "https://cinemeta-live.strem.io/meta/$cType/$imdbId.json",
            headers = mapOf(
                "Accept" to "application/json",
                "User-Agent" to BROWSER_USER_AGENT
            ),
            client = ratingHttpClient
        )
        if (cinLiveResp.code in 200..299 && !cinLiveResp.body.isNullOrBlank()) {
            try {
                val meta = JSONObject(cinLiveResp.body).optJSONObject("meta")
                val liveRating = parseCleanRating(meta?.opt("imdbRating"))
                if (meta != null) {
                    awardsSummary = meta.optString("awards", "").trim()
                    val rawRt = meta.optString("runtime", "").trim()
                    if (rawRt.isNotBlank()) {
                        runtimeMinutes = parseRuntimeMinutesFromText(rawRt)
                        runtimeFormatted = if (runtimeMinutes > 0) formatRuntimeMinutes(runtimeMinutes) else rawRt
                    }
                }
                cinLiveStatus = if (liveRating.isNotBlank()) "cinLive:OK_$liveRating" else "cinLive:EMPTY"
                if (liveRating.isNotBlank()) {
                    return@withContext RatingFetchResult(
                        imdbRating = liveRating,
                        awardsSummary = awardsSummary,
                        runtimeFormatted = runtimeFormatted,
                        runtimeMinutes = runtimeMinutes,
                        source = "cinemeta_live",
                        cinLiveStatus = cinLiveStatus,
                        gqlStatus = gqlStatus,
                        omdbStatus = omdbStatus,
                        debugStatus = cinLiveStatus
                    )
                }
            } catch (e: Exception) {
                cinLiveStatus = "cinLive:PARSE_${e.javaClass.simpleName}"
            }
        } else {
            cinLiveStatus = "cinLive:HTTP_${cinLiveResp.code}"
        }

        // Source B — IMDb GraphQL JSON endpoint
        try {
            val gqlPayload = JSONObject().apply {
                put(
                    "query",
                    "query TitleRating(\$id: ID!) { title(id:\$id) { ratingsSummary { aggregateRating voteCount } metacritic { metascore { score } } } }"
                )
                put("variables", JSONObject().apply { put("id", imdbId) })
            }.toString()
            val gqlRequest = Request.Builder()
                .url("https://caching.graphql.imdb.com/")
                .post(gqlPayload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("x-imdb-client-name", "imdb-web-next-localized")
                .header("x-imdb-user-language", "en-US")
                .header("x-imdb-user-country", "US")
                .build()
            val gqlClient = ratingHttpClient.newBuilder()
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(4, TimeUnit.SECONDS)
                .build()
            gqlClient.newCall(gqlRequest).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.isSuccessful && rawBody.isNotBlank()) {
                    val titleObj = JSONObject(rawBody)
                        .optJSONObject("data")
                        ?.optJSONObject("title")
                    val rs = titleObj?.optJSONObject("ratingsSummary")
                    val gqlRating = parseCleanRating(rs?.opt("aggregateRating"))
                    val votes = rs?.optLong("voteCount", 0L) ?: 0L
                    if (votes > 0L) voteCount = formatVoteCount(votes)
                    val metaScoreVal = titleObj
                        ?.optJSONObject("metacritic")
                        ?.optJSONObject("metascore")
                        ?.optInt("score", 0) ?: 0
                    if (metaScoreVal > 0) metascore = metaScoreVal.toString()
                    gqlStatus = if (gqlRating.isNotBlank()) "gql:OK_$gqlRating" else "gql:EMPTY"
                    if (gqlRating.isNotBlank()) {
                        return@withContext RatingFetchResult(
                            imdbRating = gqlRating,
                            imdbVoteCount = voteCount,
                            metascore = metascore,
                            awardsSummary = awardsSummary,
                            runtimeFormatted = runtimeFormatted,
                            runtimeMinutes = runtimeMinutes,
                            source = "imdb_graphql",
                            cinLiveStatus = cinLiveStatus,
                            gqlStatus = gqlStatus,
                            omdbStatus = omdbStatus,
                            debugStatus = "$cinLiveStatus|$gqlStatus"
                        )
                    }
                } else {
                    gqlStatus = "gql:HTTP_${response.code}"
                }
            }
        } catch (e: Exception) {
            gqlStatus = "gql:ERR_${e.javaClass.simpleName}"
        }

        // Source E — Optional OMDb API fallback (only when OMDB_API_KEY is configured)
        if (OMDB_API_KEY.isNotBlank()) {
            val omdbResp = executeHttpGetWithStatus(
                url = "https://www.omdbapi.com/?i=$imdbId&apikey=$OMDB_API_KEY",
                headers = mapOf(
                    "Accept" to "application/json",
                    "User-Agent" to BROWSER_USER_AGENT
                ),
                client = ratingHttpClient
            )
            if (omdbResp.code in 200..299 && !omdbResp.body.isNullOrBlank()) {
                try {
                    val obj = JSONObject(omdbResp.body)
                    val omdbRating = parseCleanRating(obj.opt("imdbRating"))
                    val omdbVotesRaw = obj.optString("imdbVotes", "").replace(",", "").trim().toLongOrNull() ?: 0L
                    if (omdbVotesRaw > 0L && voteCount.isBlank()) voteCount = formatVoteCount(omdbVotesRaw)
                    val omdbMeta = obj.optString("Metascore", "").trim().toIntOrNull()?.takeIf { it > 0 }?.toString().orEmpty()
                    if (omdbMeta.isNotBlank() && metascore.isBlank()) metascore = omdbMeta
                    omdbStatus = if (omdbRating.isNotBlank()) "omdb:OK_$omdbRating" else "omdb:EMPTY"
                    if (omdbRating.isNotBlank()) {
                        return@withContext RatingFetchResult(
                            imdbRating = omdbRating,
                            imdbVoteCount = voteCount,
                            metascore = metascore,
                            awardsSummary = awardsSummary,
                            runtimeFormatted = runtimeFormatted,
                            runtimeMinutes = runtimeMinutes,
                            source = "omdb",
                            cinLiveStatus = cinLiveStatus,
                            gqlStatus = gqlStatus,
                            omdbStatus = omdbStatus,
                            debugStatus = "$cinLiveStatus|$gqlStatus|$omdbStatus"
                        )
                    }
                } catch (e: Exception) {
                    omdbStatus = "omdb:PARSE_${e.javaClass.simpleName}"
                }
            } else {
                omdbStatus = "omdb:HTTP_${omdbResp.code}"
            }
        }

        RatingFetchResult(
            imdbRating = "",
            imdbVoteCount = voteCount,
            metascore = metascore,
            awardsSummary = awardsSummary,
            runtimeFormatted = runtimeFormatted,
            runtimeMinutes = runtimeMinutes,
            source = "none",
            cinLiveStatus = cinLiveStatus,
            gqlStatus = gqlStatus,
            omdbStatus = omdbStatus,
            debugStatus = "$cinLiveStatus|$gqlStatus|$omdbStatus"
        )
    }

    private val youtubeTrailerClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5_000L, TimeUnit.MILLISECONDS)
            .readTimeout(5_000L, TimeUnit.MILLISECONDS)
            .callTimeout(5_000L, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private data class PartialRichDetail(
        val title: String = "",
        val originalTitle: String = "",
        val year: String = "",
        val releaseDate: String = "",
        val releaseStatus: String = "",
        val contentRating: String = "",
        val runtimeFormatted: String = "",
        val runtimeMinutes: Int = 0,
        val imdbId: String = "",
        val tmdbId: Int? = null,
        val tmdbCollectionId: Int? = null,
        val tmdbCollectionName: String = "",
        val imdbRating: String = "",
        val imdbVoteCount: String = "",
        val metascore: String = "",
        val tmdbRating: String = "",
        val tmdbVoteCount: String = "",
        val popularityRank: String = "",
        val genres: List<String> = emptyList(),
        val genreIds: List<Int> = emptyList(),
        val originalLanguageCode: String = "",
        val overview: String = "",
        val tagline: String = "",
        val directorOrCreator: String = "",
        val directors: List<String> = emptyList(),
        val writers: List<String> = emptyList(),
        val producers: List<String> = emptyList(),
        val fullCrew: List<RichCrewMember> = emptyList(),
        val originCountries: List<String> = emptyList(),
        val spokenLanguages: List<String> = emptyList(),
        val productionCompanies: List<String> = emptyList(),
        val keywords: List<String> = emptyList(),
        val budgetFormatted: String = "",
        val revenueFormatted: String = "",
        val awardsSummary: String = "",
        val officialHomepage: String = "",
        val posterUrl: String = "",
        val backdropUrl: String = "",
        val cast: List<RichCastMember> = emptyList(),
        val photos: List<RichMediaPhoto> = emptyList(),
        val userReviews: List<RichUserReview> = emptyList(),
        val totalReviewCount: Int = 0,
        val totalSeasonCount: Int = 0,
        val totalEpisodeCount: Int = 0,
        val moreLikeThis: List<GlobalSearchResult> = emptyList(),
        val trailers: List<TrailerAsset> = emptyList()
    )

    suspend fun resolveRichTitleDetail(
        context: Context,
        title: String,
        mediaType: WatchlistMediaType = WatchlistMediaType.MOVIE,
        imdbIdHint: String = "",
        tmdbIdHint: Int? = null,
        yearHint: String = "",
        fallbackPosterUrl: String = "",
        fallbackBackdropUrl: String = "",
        fallbackOverview: String = "",
        forceRefresh: Boolean = false
    ): RichTitleDetail = withContext(Dispatchers.IO) {
        val (cleanTitleExtracted, yearFromTitle) = extractMovieQueryAndYear(title.trim())
        val searchTitle = cleanTitleExtracted.ifBlank { title.trim() }
        val effectiveYearHint = yearHint.trim().ifBlank { yearFromTitle.orEmpty() }
        val normalizedImdbHint = imdbIdHint.trim().takeIf { Regex("^tt\\d+$").matches(it) }.orEmpty()
        val idHintKey = normalizedImdbHint.ifBlank { tmdbIdHint?.toString().orEmpty() }
        val normTitle = WatchlistManager.normalizeTitle(searchTitle)
        val cacheKey = "detail_${mediaType.name}_${normTitle}_$idHintKey"
        val effectiveFallbackOverview = fallbackOverview.trim()
            .ifBlank { overviewHintCache["${mediaType.name}_$normTitle"].orEmpty() }

        if (forceRefresh) {
            MetadataDiskCache.removeRichTitleDetail(context, cacheKey)
        }
        val previousCached: RichTitleDetail? = if (!forceRefresh) {
            MetadataDiskCache.getRichTitleDetail(context, cacheKey)
        } else null

        if (previousCached != null) {
            val age = System.currentTimeMillis() - previousCached.fetchedAtMs
            val isCacheFresh = previousCached.schemaVersion >= RICH_DETAIL_SCHEMA_VERSION &&
                age < RICH_DETAIL_TTL_MS &&
                previousCached.trailers.isNotEmpty() &&
                (previousCached.imdbRating.isNotBlank() || age < RICH_DETAIL_EMPTY_IMDB_RATING_TTL_MS) &&
                (previousCached.tmdbRating.isNotBlank() || age < RICH_DETAIL_EMPTY_TMDB_RATING_TTL_MS) &&
                (previousCached.cast.isEmpty() || previousCached.cast.any { it.profileUrl.isNotBlank() } || age < RICH_DETAIL_EMPTY_CAST_PHOTOS_TTL_MS)
            if (isCacheFresh) {
                if (previousCached.posterUrl.isNotBlank() && !isDriveVideoFrameUrl(previousCached.posterUrl)) {
                    MediaArtworkResolver.registerCanonicalArtwork(
                        "detail_poster_$normTitle",
                        previousCached.posterUrl,
                        ArtworkProvenance.OFFICIAL_CATALOG
                    )
                }
                if (previousCached.backdropUrl.isNotBlank() && !isDriveVideoFrameUrl(previousCached.backdropUrl)) {
                    MediaArtworkResolver.registerCanonicalArtwork(
                        "detail_backdrop_$normTitle",
                        previousCached.backdropUrl,
                        ArtworkProvenance.OFFICIAL_CATALOG
                    )
                }
                return@withContext if (previousCached.overview.isBlank() && effectiveFallbackOverview.isNotBlank()) {
                    previousCached.copy(overview = effectiveFallbackOverview)
                } else {
                    previousCached
                }
            }
        }

        val imdbHtmlStatusRef = java.util.concurrent.atomic.AtomicReference("skip")
        val tmdbStatusRef = java.util.concurrent.atomic.AtomicReference("skip")

        val resolvedImdbId = normalizedImdbHint.ifBlank {
            withTimeoutOrNull(3000L) {
                resolveImdbIdFromSuggestion(searchTitle, mediaType, effectiveYearHint)
            }.orEmpty()
        }

        val (imdbPartial, tmdbPartial) = coroutineScope {
            val imdbDeferred = async {
                if (resolvedImdbId.isNotBlank()) {
                    withTimeoutOrNull(5000L) {
                        resolveImdbPageDetail(resolvedImdbId, searchTitle, mediaType, imdbHtmlStatusRef)
                    }
                } else null
            }
            val tmdbDeferred = async {
                withTimeoutOrNull(12_000L) {
                    resolveTmdbRichDetail(
                        title = searchTitle,
                        mediaType = mediaType,
                        resolvedImdbId = resolvedImdbId,
                        tmdbIdHint = tmdbIdHint,
                        yearHint = effectiveYearHint,
                        statusRef = tmdbStatusRef
                    )
                }
            }
            imdbDeferred.await() to tmdbDeferred.await()
        }

        val finalImdbId = resolvedImdbId
            .ifBlank { imdbPartial?.imdbId.orEmpty() }
            .ifBlank { tmdbPartial?.imdbId.orEmpty() }

        val noTrailersYet = imdbPartial?.trailers.isNullOrEmpty() && tmdbPartial?.trailers.isNullOrEmpty()
        val needsFallback = noTrailersYet ||
            (imdbPartial?.overview.isNullOrBlank() && tmdbPartial?.overview.isNullOrBlank()) ||
            (imdbPartial?.posterUrl.isNullOrBlank() && tmdbPartial?.posterUrl.isNullOrBlank()) ||
            (imdbPartial?.backdropUrl.isNullOrBlank() && tmdbPartial?.backdropUrl.isNullOrBlank()) ||
            (imdbPartial?.releaseDate.isNullOrBlank() && tmdbPartial?.releaseDate.isNullOrBlank()) ||
            (imdbPartial?.cast.isNullOrEmpty() && tmdbPartial?.cast.isNullOrEmpty()) ||
            (imdbPartial?.directors.isNullOrEmpty() && tmdbPartial?.directors.isNullOrEmpty()) ||
            parseCleanRating(imdbPartial?.imdbRating).isBlank() ||
            imdbPartial?.awardsSummary.isNullOrBlank()

        val cinemetaAndItunesFallback = if (needsFallback) {
            withTimeoutOrNull(4500L) {
                resolveCinemetaAndItunesFallback(
                    imdbId = finalImdbId,
                    title = searchTitle,
                    mediaType = mediaType,
                    yearHint = effectiveYearHint
                )
            }
        } else null

        val preChainImdbRating = listOf(
            parseCleanRating(imdbPartial?.imdbRating),
            parseCleanRating(cinemetaAndItunesFallback?.imdbRating),
            parseCleanRating(previousCached?.imdbRating)
        ).firstOrNull { it.isNotBlank() }.orEmpty()

        val ratingChainResult = if (preChainImdbRating.isBlank() && finalImdbId.startsWith("tt")) {
            withTimeoutOrNull(10_000L) {
                resolveImdbRatingChain(finalImdbId, mediaType)
            } ?: RatingFetchResult(debugStatus = "chain_timeout")
        } else null

        val mergedCast = mergeRichCastLists(
            primary = imdbPartial?.cast.orEmpty(),
            secondary = tmdbPartial?.cast.orEmpty()
        ).ifEmpty { cinemetaAndItunesFallback?.cast.orEmpty() }

        var mergedRecommendations = mergeRecommendationLists(
            primary = imdbPartial?.moreLikeThis.orEmpty(),
            secondary = tmdbPartial?.moreLikeThis.orEmpty()
        )
        if (mergedRecommendations.isEmpty()) {
            val discoverRecs = withTimeoutOrNull(3500L) {
                fetchDiscoverFallbackRecommendations(
                    mediaType = mediaType,
                    genreIds = tmdbPartial?.genreIds.orEmpty(),
                    originalLanguageCode = tmdbPartial?.originalLanguageCode.orEmpty(),
                    excludeTmdbId = tmdbPartial?.tmdbId ?: tmdbIdHint
                )
            }.orEmpty()
            if (discoverRecs.isNotEmpty()) {
                mergedRecommendations = discoverRecs
            }
        }

        val mergedCompanies = (tmdbPartial?.productionCompanies.orEmpty() + imdbPartial?.productionCompanies.orEmpty())
            .map { it.trim() }.filter { it.isNotBlank() }.distinct().take(8)
            .ifEmpty { previousCached?.productionCompanies.orEmpty() }
        val finalResolvedTitle = listOf(
            tmdbPartial?.title.orEmpty(),
            imdbPartial?.title.orEmpty(),
            cinemetaAndItunesFallback?.title.orEmpty(),
            previousCached?.title.orEmpty(),
            searchTitle
        ).firstOrNull { it.isNotBlank() }.orEmpty()
        val finalResolvedYear = listOf(
            imdbPartial?.year.orEmpty(),
            tmdbPartial?.year.orEmpty(),
            cinemetaAndItunesFallback?.year.orEmpty(),
            previousCached?.year.orEmpty(),
            effectiveYearHint
        ).firstOrNull { it.isNotBlank() }.orEmpty()

        val tmdbYoutubeTrailers = tmdbPartial?.trailers.orEmpty()
        val imdbTrailers = imdbPartial?.trailers.orEmpty()
        val fallbackTrailers = cinemetaAndItunesFallback?.trailers.orEmpty()

        val (enrichedTmdbTrailers, ytSearchedTrailers) = coroutineScope {
            val oembedJob = async {
                withTimeoutOrNull(4_500L) {
                    enrichAndFilterTmdbYouTubeTrailers(tmdbYoutubeTrailers)
                } ?: tmdbYoutubeTrailers
            }
            val ytSearchJob = async {
                withTimeoutOrNull(6_000L) {
                    discoverOfficialYouTubeTrailers(
                        title = finalResolvedTitle,
                        yearHint = finalResolvedYear,
                        productionCompanies = mergedCompanies,
                        mediaType = mediaType
                    )
                }.orEmpty()
            }
            oembedJob.await() to ytSearchJob.await()
        }

        val resolvedTrailers = scoreAndRankOfficialTrailers(
            candidates = enrichedTmdbTrailers + ytSearchedTrailers + fallbackTrailers + imdbTrailers,
            title = finalResolvedTitle,
            year = finalResolvedYear,
            productionCompanies = mergedCompanies
        )
        val topTrailer = resolvedTrailers.firstOrNull()
        logTrailerEvent(
            "officialTrailer title=\"$finalResolvedTitle\" prod=\"${mergedCompanies.firstOrNull().orEmpty()}\" " +
                "picked=${topTrailer?.youtubeVideoId ?: topTrailer?.imdbVideoId ?: "search"} " +
                "channel=\"${topTrailer?.channelName.orEmpty()}\" " +
                "official=${topTrailer?.isOfficial ?: false} " +
                "verified=${topTrailer?.isVerifiedChannel ?: false} " +
                "count=${resolvedTrailers.size}"
        )

        val safeFallbackPoster = fallbackPosterUrl.trim().takeUnless { isDriveVideoFrameUrl(it) }.orEmpty()
        val safeFallbackBackdrop = fallbackBackdropUrl.trim().takeUnless { isDriveVideoFrameUrl(it) }.orEmpty()

        val finalPoster = listOf(
            tmdbPartial?.posterUrl.orEmpty(),
            imdbPartial?.posterUrl.orEmpty(),
            cinemetaAndItunesFallback?.posterUrl.orEmpty(),
            safeFallbackPoster
        ).firstOrNull { it.isNotBlank() && !isDriveVideoFrameUrl(it) }.orEmpty()

        val finalBackdrop = listOf(
            tmdbPartial?.backdropUrl.orEmpty(),
            imdbPartial?.backdropUrl.orEmpty(),
            cinemetaAndItunesFallback?.backdropUrl.orEmpty(),
            safeFallbackBackdrop,
            finalPoster
        ).firstOrNull { it.isNotBlank() && !isDriveVideoFrameUrl(it) }.orEmpty()

        if (finalPoster.isNotBlank()) {
            MediaArtworkResolver.registerCanonicalArtwork(
                "detail_poster_$normTitle",
                finalPoster,
                ArtworkProvenance.OFFICIAL_CATALOG
            )
        }
        if (finalBackdrop.isNotBlank()) {
            MediaArtworkResolver.registerCanonicalArtwork(
                "detail_backdrop_$normTitle",
                finalBackdrop,
                ArtworkProvenance.OFFICIAL_CATALOG
            )
        }

        val canonicalId = when {
            finalImdbId.isNotBlank() -> finalImdbId
            tmdbPartial?.tmdbId != null -> "${if (mediaType == WatchlistMediaType.SERIES) "tmdb_tv" else "tmdb_movie"}_${tmdbPartial.tmdbId}"
            else -> "ext_${normTitle.replace(" ", "_")}"
        }

        val mergedFinalPoster = finalPoster
            .ifBlank { previousCached?.posterUrl?.takeUnless { isDriveVideoFrameUrl(it) }.orEmpty() }
        val mergedFinalBackdrop = finalBackdrop
            .ifBlank { previousCached?.backdropUrl?.takeUnless { isDriveVideoFrameUrl(it) }.orEmpty() }
            .ifBlank { mergedFinalPoster }

        val mergedCastBase = mergeRichCastLists(
            primary = mergedCast,
            secondary = previousCached?.cast.orEmpty()
        )
        val mergedCastFinal = if (mergedCastBase.any { it.profileUrl.isBlank() }) {
            backfillMissingCastPhotos(mergedCastBase)
        } else {
            mergedCastBase
        }
        val mergedRecsFinal = mergedRecommendations.ifEmpty { previousCached?.moreLikeThis.orEmpty() }
        val mergedGenresFinal = (
            imdbPartial?.genres.orEmpty() +
                tmdbPartial?.genres.orEmpty() +
                cinemetaAndItunesFallback?.genres.orEmpty()
            )
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .ifEmpty { previousCached?.genres.orEmpty() }

        val mergedDirectors = (imdbPartial?.directors.orEmpty() + tmdbPartial?.directors.orEmpty() + cinemetaAndItunesFallback?.directors.orEmpty())
            .map { it.trim() }.filter { it.isNotBlank() }.distinct()
            .ifEmpty { previousCached?.directors.orEmpty() }
        val mergedWriters = (imdbPartial?.writers.orEmpty() + tmdbPartial?.writers.orEmpty() + cinemetaAndItunesFallback?.writers.orEmpty())
            .map { it.trim() }.filter { it.isNotBlank() }.distinct()
            .ifEmpty { previousCached?.writers.orEmpty() }
        val mergedProducers = (imdbPartial?.producers.orEmpty() + tmdbPartial?.producers.orEmpty())
            .map { it.trim() }.filter { it.isNotBlank() }.distinct()
            .ifEmpty { previousCached?.producers.orEmpty() }
        val mergedCrew = (tmdbPartial?.fullCrew.orEmpty() + imdbPartial?.fullCrew.orEmpty())
            .distinctBy { "${it.name.lowercase(Locale.ROOT)}_${it.job.lowercase(Locale.ROOT)}" }
            .take(24)
            .ifEmpty { previousCached?.fullCrew.orEmpty() }
        val mergedCountries = (imdbPartial?.originCountries.orEmpty() + tmdbPartial?.originCountries.orEmpty() + cinemetaAndItunesFallback?.originCountries.orEmpty())
            .map { it.trim() }.filter { it.isNotBlank() }.distinct()
            .ifEmpty { previousCached?.originCountries.orEmpty() }
        val mergedLanguages = (imdbPartial?.spokenLanguages.orEmpty() + tmdbPartial?.spokenLanguages.orEmpty())
            .map { it.trim() }.filter { it.isNotBlank() }.distinct()
            .ifEmpty { previousCached?.spokenLanguages.orEmpty() }
        val mergedKeywords = (imdbPartial?.keywords.orEmpty() + tmdbPartial?.keywords.orEmpty())
            .map { it.trim() }.filter { it.isNotBlank() }.distinct().take(15)
            .ifEmpty { previousCached?.keywords.orEmpty() }
        val mergedPhotos = (tmdbPartial?.photos.orEmpty() + imdbPartial?.photos.orEmpty() + cinemetaAndItunesFallback?.photos.orEmpty())
            .distinctBy { it.url }
            .take(18)
            .ifEmpty { previousCached?.photos.orEmpty() }
        val mergedReviews = (imdbPartial?.userReviews.orEmpty() + tmdbPartial?.userReviews.orEmpty())
            .distinctBy { "${it.author.lowercase(Locale.ROOT)}_${it.content.take(40)}" }
            .take(5)
            .ifEmpty { previousCached?.userReviews.orEmpty() }
        val mergedRuntimeMinutes = listOf(
            imdbPartial?.runtimeMinutes ?: 0,
            tmdbPartial?.runtimeMinutes ?: 0,
            cinemetaAndItunesFallback?.runtimeMinutes ?: 0,
            previousCached?.runtimeMinutes ?: 0
        ).firstOrNull { it > 0 } ?: 0

        val detail = RichTitleDetail(
            canonicalId = canonicalId,
            title = listOf(
                tmdbPartial?.title.orEmpty(),
                imdbPartial?.title.orEmpty(),
                cinemetaAndItunesFallback?.title.orEmpty(),
                previousCached?.title.orEmpty(),
                searchTitle
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            schemaVersion = RICH_DETAIL_SCHEMA_VERSION,
            originalTitle = listOf(
                imdbPartial?.originalTitle.orEmpty(),
                tmdbPartial?.originalTitle.orEmpty(),
                previousCached?.originalTitle.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            mediaType = mediaType,
            year = listOf(
                imdbPartial?.year.orEmpty(),
                tmdbPartial?.year.orEmpty(),
                cinemetaAndItunesFallback?.year.orEmpty(),
                previousCached?.year.orEmpty(),
                effectiveYearHint
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            releaseDate = listOf(
                tmdbPartial?.releaseDate.orEmpty(),
                imdbPartial?.releaseDate.orEmpty(),
                cinemetaAndItunesFallback?.releaseDate.orEmpty(),
                previousCached?.releaseDate.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            releaseStatus = listOf(
                tmdbPartial?.releaseStatus.orEmpty(),
                imdbPartial?.releaseStatus.orEmpty(),
                previousCached?.releaseStatus.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            contentRating = listOf(
                imdbPartial?.contentRating.orEmpty(),
                tmdbPartial?.contentRating.orEmpty(),
                previousCached?.contentRating.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            runtimeFormatted = listOf(
                imdbPartial?.runtimeFormatted.orEmpty(),
                tmdbPartial?.runtimeFormatted.orEmpty(),
                cinemetaAndItunesFallback?.runtimeFormatted.orEmpty(),
                ratingChainResult?.runtimeFormatted.orEmpty(),
                if (mergedRuntimeMinutes > 0) formatRuntimeMinutes(mergedRuntimeMinutes) else "",
                previousCached?.runtimeFormatted.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            runtimeMinutes = if (mergedRuntimeMinutes > 0) mergedRuntimeMinutes else (ratingChainResult?.runtimeMinutes ?: 0),
            imdbId = finalImdbId.ifBlank { previousCached?.imdbId.orEmpty() },
            tmdbId = tmdbPartial?.tmdbId ?: tmdbIdHint ?: previousCached?.tmdbId,
            tmdbCollectionId = tmdbPartial?.tmdbCollectionId ?: previousCached?.tmdbCollectionId,
            tmdbCollectionName = tmdbPartial?.tmdbCollectionName.orEmpty()
                .ifBlank { previousCached?.tmdbCollectionName.orEmpty() },
            imdbRating = listOf(
                preChainImdbRating,
                parseCleanRating(ratingChainResult?.imdbRating)
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            imdbVoteCount = listOf(
                imdbPartial?.imdbVoteCount.orEmpty(),
                ratingChainResult?.imdbVoteCount.orEmpty(),
                previousCached?.imdbVoteCount.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            metascore = listOf(
                imdbPartial?.metascore.orEmpty(),
                ratingChainResult?.metascore.orEmpty(),
                previousCached?.metascore.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            tmdbRating = listOf(
                parseCleanRating(tmdbPartial?.tmdbRating),
                parseCleanRating(previousCached?.tmdbRating)
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            tmdbVoteCount = tmdbPartial?.tmdbVoteCount.orEmpty()
                .ifBlank { previousCached?.tmdbVoteCount.orEmpty() },
            popularityRank = listOf(
                imdbPartial?.popularityRank.orEmpty(),
                tmdbPartial?.popularityRank.orEmpty(),
                previousCached?.popularityRank.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            genres = mergedGenresFinal,
            overview = listOf(
                tmdbPartial?.overview.orEmpty(),
                imdbPartial?.overview.orEmpty(),
                cinemetaAndItunesFallback?.overview.orEmpty(),
                previousCached?.overview.orEmpty(),
                effectiveFallbackOverview
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            tagline = tmdbPartial?.tagline.orEmpty()
                .ifBlank { previousCached?.tagline.orEmpty() },
            directorOrCreator = listOf(
                imdbPartial?.directorOrCreator.orEmpty(),
                tmdbPartial?.directorOrCreator.orEmpty(),
                cinemetaAndItunesFallback?.directorOrCreator.orEmpty(),
                mergedDirectors.take(3).joinToString(", "),
                previousCached?.directorOrCreator.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            directors = mergedDirectors,
            writers = mergedWriters,
            producers = mergedProducers,
            fullCrew = mergedCrew,
            originCountries = mergedCountries,
            spokenLanguages = mergedLanguages,
            productionCompanies = mergedCompanies,
            keywords = mergedKeywords,
            budgetFormatted = listOf(
                tmdbPartial?.budgetFormatted.orEmpty(),
                imdbPartial?.budgetFormatted.orEmpty(),
                previousCached?.budgetFormatted.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            revenueFormatted = listOf(
                tmdbPartial?.revenueFormatted.orEmpty(),
                imdbPartial?.revenueFormatted.orEmpty(),
                previousCached?.revenueFormatted.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            awardsSummary = listOf(
                imdbPartial?.awardsSummary.orEmpty(),
                cinemetaAndItunesFallback?.awardsSummary.orEmpty(),
                ratingChainResult?.awardsSummary.orEmpty(),
                previousCached?.awardsSummary.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            officialHomepage = listOf(
                tmdbPartial?.officialHomepage.orEmpty(),
                previousCached?.officialHomepage.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            posterUrl = mergedFinalPoster,
            backdropUrl = mergedFinalBackdrop,
            cast = mergedCastFinal,
            photos = mergedPhotos,
            userReviews = mergedReviews,
            totalReviewCount = maxOf(
                tmdbPartial?.totalReviewCount ?: 0,
                imdbPartial?.totalReviewCount ?: 0,
                mergedReviews.size,
                previousCached?.totalReviewCount ?: 0
            ),
            totalSeasonCount = maxOf(tmdbPartial?.totalSeasonCount ?: 0, previousCached?.totalSeasonCount ?: 0),
            totalEpisodeCount = maxOf(tmdbPartial?.totalEpisodeCount ?: 0, previousCached?.totalEpisodeCount ?: 0),
            moreLikeThis = mergedRecsFinal,
            trailers = resolvedTrailers,
            fetchedAtMs = System.currentTimeMillis()
        )

        val finalImdbRating = detail.imdbRating
        val finalImdbVotes = detail.imdbVoteCount
        val finalTmdbRating = detail.tmdbRating
        val finalMetascore = detail.metascore
        val imdbHtmlStatus = imdbHtmlStatusRef.get()
        val gqlStatus = ratingChainResult?.gqlStatus ?: "skip"
        val cinLiveStatus = ratingChainResult?.cinLiveStatus ?: "skip"
        val tmdbStatus = tmdbStatusRef.get()
        logD(
            TAG,
            "RatingDiag[$searchTitle | imdbId=$finalImdbId | tmdbId=${tmdbPartial?.tmdbId}] imdb=$finalImdbRating($finalImdbVotes) tmdb=$finalTmdbRating meta=$finalMetascore | html=$imdbHtmlStatus gql=$gqlStatus cinLive=$cinLiveStatus tmdbHttp=$tmdbStatus"
        )
        logD(
            TAG,
            "RichDetail[$title] -> imdb=${imdbPartial != null} rating=${detail.imdbRating} | tmdb=${tmdbPartial != null} tmdbRating=${detail.tmdbRating} castWithPhotos=${detail.cast.count { it.profileUrl.isNotBlank() }}/${detail.cast.size} videos=${detail.trailers.size} photos=${detail.photos.size}"
        )
        MetadataDiskCache.putRichTitleDetail(context, cacheKey, detail)
        detail
    }

    private suspend fun backfillMissingCastPhotos(cast: List<RichCastMember>): List<RichCastMember> =
        coroutineScope {
            val missingIndices = cast.indices
                .filter { cast[it].profileUrl.isBlank() && cast[it].name.isNotBlank() }
                .take(10)
            if (missingIndices.isEmpty()) return@coroutineScope cast

            val resolvedMap = missingIndices.map { idx ->
                val personName = cast[idx].name.trim()
                async(Dispatchers.IO) {
                    val photoUrl = withTimeoutOrNull(3500L) {
                        resolvePersonPortraitUrl(personName)
                    }.orEmpty()
                    idx to photoUrl
                }
            }.awaitAll().toMap()

            cast.mapIndexed { idx, member ->
                val fetched = resolvedMap[idx].orEmpty()
                if (member.profileUrl.isBlank() && fetched.isNotBlank()) {
                    member.copy(profileUrl = fetched)
                } else {
                    member
                }
            }
        }

    private fun resolvePersonPortraitUrl(name: String): String {
        val cleanName = name.trim()
        if (cleanName.isBlank()) return ""
        val cacheKey = cleanName.lowercase(Locale.US)
        personPhotoCache[cacheKey]?.takeIf { it.isNotBlank() }?.let { return it }

        val fromImdb = fetchPersonPhotoFromImdbSuggestion(cleanName)
        if (fromImdb.isNotBlank()) {
            personPhotoCache[cacheKey] = fromImdb
            return fromImdb
        }

        val fromWiki = fetchPersonPhotoFromWikipedia(cleanName)
        if (fromWiki.isNotBlank()) {
            personPhotoCache[cacheKey] = fromWiki
            return fromWiki
        }

        return ""
    }

    private fun fetchPersonPhotoFromImdbSuggestion(name: String): String {
        return try {
            val rawSlug = name.trim()
                .lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
            if (rawSlug.isBlank()) return ""
            val encodedSlug = URLEncoder.encode(rawSlug, "UTF-8")
            val firstChar = rawSlug.firstOrNull()?.takeIf { it.isLetterOrDigit() } ?: 'x'
            val body = executeHttpGet(
                url = "https://v3.sg.media-imdb.com/suggestion/$firstChar/$encodedSlug.json",
                headers = mapOf("User-Agent" to BROWSER_USER_AGENT)
            ) ?: return ""
            val arr = JSONObject(body).optJSONArray("d") ?: return ""
            val targetLower = name.trim().lowercase(Locale.US)
            var containsMatchUrl = ""
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                if (!id.startsWith("nm")) continue
                val label = obj.optString("l", "").trim()
                val labelLower = label.lowercase(Locale.US)
                val imgUrl = obj.optJSONObject("i")?.optString("imageUrl", "").orEmpty().trim()
                if (imgUrl.isBlank()) continue
                val upgraded = imgUrl
                    .replace(IMDB_PERSON_V1_REGEX, "._V1_SX300$1")
                    .replace("http://", "https://")
                if (!upgraded.startsWith("https://")) continue
                if (labelLower == targetLower) {
                    return upgraded
                }
                if (containsMatchUrl.isBlank() &&
                    (labelLower.contains(targetLower) || targetLower.contains(labelLower))
                ) {
                    containsMatchUrl = upgraded
                }
            }
            containsMatchUrl
        } catch (_: Exception) {
            ""
        }
    }

    private fun fetchPersonPhotoFromWikipedia(name: String): String {
        return try {
            val wikiTitle = URLEncoder.encode(name.trim().replace(' ', '_'), "UTF-8")
                .replace("%2F", "/")
            if (wikiTitle.isBlank()) return ""
            val body = executeHttpGet(
                url = "https://en.wikipedia.org/api/rest_v1/page/summary/$wikiTitle",
                headers = mapOf(
                    "User-Agent" to WIKIMEDIA_USER_AGENT,
                    "Accept" to "application/json"
                )
            ) ?: return ""
            val source = JSONObject(body)
                .optJSONObject("thumbnail")
                ?.optString("source", "")
                .orEmpty()
                .trim()
            if (source.isBlank()) return ""
            val httpsUrl = source.replace("http://", "https://")
            if (httpsUrl.startsWith("https://") && !httpsUrl.substringBefore('?').lowercase(Locale.US).endsWith(".svg")) {
                httpsUrl
            } else {
                ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun resolveImdbIdFromSuggestion(
        title: String,
        mediaType: WatchlistMediaType,
        yearHint: String
    ): String {
        val slug = title.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        if (slug.isBlank()) return ""
        return try {
            val body = executeHttpGet("https://v3.sg.media-imdb.com/suggestion/x/$slug.json") ?: return ""
            val arr = JSONObject(body).optJSONArray("d") ?: return ""
            var bestId = ""
            var bestScore = -1
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                if (!id.startsWith("tt")) continue
                val candTitle = obj.optString("l", "")
                if (!isTitleSimilar(title, candTitle)) continue
                val qid = obj.optString("qid", "").lowercase(Locale.ROOT)
                val q = obj.optString("q", "").lowercase(Locale.ROOT)
                val isSeriesItem = qid.contains("tvseries") || qid.contains("tvminiseries") ||
                    q.contains("tv series") || q.contains("tv mini")
                var score = 10
                if (mediaType == WatchlistMediaType.SERIES && isSeriesItem) score += 20
                if (mediaType == WatchlistMediaType.MOVIE && !isSeriesItem) score += 20
                val y = obj.optInt("y", 0).toString()
                if (yearHint.isNotBlank() && y == yearHint) score += 15
                if (obj.has("i")) score += 5
                if (score > bestScore) {
                    bestScore = score
                    bestId = id
                }
            }
            bestId
        } catch (_: Exception) {
            ""
        }
    }

    private fun resolveImdbPageDetail(
        imdbId: String,
        fallbackTitle: String,
        mediaType: WatchlistMediaType,
        statusRef: java.util.concurrent.atomic.AtomicReference<String>? = null
    ): PartialRichDetail? {
        val resp = executeHttpGetWithStatus(
            url = "https://www.imdb.com/title/$imdbId/",
            headers = mapOf(
                "User-Agent" to BROWSER_USER_AGENT,
                "Accept-Language" to "en-US,en;q=0.9",
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            )
        )
        val rawBody = resp.body.orEmpty()
        if (resp.code == 202 || rawBody.contains("awsWaf", ignoreCase = true) ||
            rawBody.contains("challenge-container", ignoreCase = true) || rawBody.length < 5000
        ) {
            val tag = "imdbHtml:WAF_${resp.code}"
            statusRef?.set(tag)
            logD(TAG, "$tag for $imdbId (len=${rawBody.length})")
            return null
        }
        if (resp.code !in 200..299) {
            statusRef?.set("imdbHtml:HTTP_${resp.code}")
            return null
        }
        statusRef?.set("imdbHtml:OK_${resp.code}")
        val html = rawBody

        var title = ""
        var originalTitle = ""
        var year = ""
        var releaseDate = ""
        var contentRating = ""
        var runtimeFormatted = ""
        var runtimeMinutes = 0
        var releaseStatus = ""
        var metascore = ""
        var popularityRank = ""
        var imdbRating = ""
        var imdbVoteCount = ""
        var awardsSummary = ""
        var budgetFormatted = ""
        var revenueFormatted = ""
        val genres = mutableListOf<String>()
        val directorsList = mutableListOf<String>()
        val writersList = mutableListOf<String>()
        val originCountries = mutableListOf<String>()
        val spokenLanguages = mutableListOf<String>()
        val productionCompanies = mutableListOf<String>()
        val keywordsList = mutableListOf<String>()
        val photosList = mutableListOf<RichMediaPhoto>()
        val reviewsList = mutableListOf<RichUserReview>()
        val crewList = mutableListOf<RichCrewMember>()
        var overview = ""
        var directorOrCreator = ""
        var posterUrl = ""
        var backdropUrl = ""
        val castList = mutableListOf<RichCastMember>()
        val recList = mutableListOf<GlobalSearchResult>()
        val trailerList = mutableListOf<TrailerAsset>()

        // 1. Parse JSON-LD
        val ldMatcher = Pattern.compile(
            "<script[^>]*type=[\"']application/ld\\+json[\"'][^>]*>(.*?)</script>",
            Pattern.DOTALL or Pattern.CASE_INSENSITIVE
        ).matcher(html)
        if (ldMatcher.find()) {
            val ldRaw = ldMatcher.group(1)?.trim().orEmpty()
            try {
                val ld = JSONObject(ldRaw)
                title = decodeHtmlEntities(ld.optString("name", "")).ifBlank { title }
                originalTitle = decodeHtmlEntities(ld.optString("alternateName", "")).ifBlank { originalTitle }
                overview = decodeHtmlEntities(ld.optString("description", "")).ifBlank { overview }
                contentRating = ld.optString("contentRating", "").trim().ifBlank { contentRating }
                releaseDate = ld.optString("datePublished", "").trim().ifBlank { releaseDate }
                if (year.isBlank() && releaseDate.length >= 4) {
                    year = releaseDate.take(4)
                }
                val durIso = ld.optString("duration", "").trim()
                if (durIso.isNotBlank()) {
                    runtimeFormatted = parseIsoDuration(durIso)
                }
                val imgUrl = ld.optString("image", "").trim()
                if (imgUrl.startsWith("http") && !isDriveVideoFrameUrl(imgUrl)) {
                    posterUrl = imgUrl
                }
                ld.optJSONObject("aggregateRating")?.let { agg ->
                    val clean = parseCleanRating(agg.opt("ratingValue"))
                    if (clean.isNotBlank()) imdbRating = clean
                    val rc = agg.optLong("ratingCount", 0L)
                    if (rc > 0L) imdbVoteCount = formatVoteCount(rc)
                }
                val genreAny = ld.opt("genre")
                if (genreAny is JSONArray) {
                    for (i in 0 until genreAny.length()) {
                        genreAny.optString(i, "").trim().takeIf { it.isNotBlank() }?.let { genres.add(it) }
                    }
                } else if (genreAny is String && genreAny.isNotBlank()) {
                    genres.add(genreAny.trim())
                }

                val directorKey = if (mediaType == WatchlistMediaType.SERIES) "creator" else "director"
                val dirNames = extractJsonLdPersonNames(ld.opt(directorKey))
                    .ifEmpty { extractJsonLdPersonNames(ld.opt("director")) }
                if (dirNames.isNotEmpty()) {
                    directorOrCreator = dirNames.take(3).joinToString(", ")
                }
                extractJsonLdPersonNames(ld.opt("actor")).take(15).forEachIndexed { idx, actorName ->
                    castList.add(
                        RichCastMember(
                            id = "imdb_actor_$idx",
                            name = actorName,
                            character = "",
                            profileUrl = ""
                        )
                    )
                }
            } catch (_: Exception) {
            }
        }

        // 2. Parse __NEXT_DATA__
        val nextMatcher = Pattern.compile(
            "<script[^>]*id=[\"']__NEXT_DATA__[\"'][^>]*>(.*?)</script>",
            Pattern.DOTALL or Pattern.CASE_INSENSITIVE
        ).matcher(html)
        if (nextMatcher.find()) {
            val nextRaw = nextMatcher.group(1)?.trim().orEmpty()
            try {
                val root = JSONObject(nextRaw)
                val pageProps = root.optJSONObject("props")?.optJSONObject("pageProps")
                val above = pageProps?.optJSONObject("aboveTheFoldData")
                val main = pageProps?.optJSONObject("mainColumnData")

                above?.optJSONObject("titleText")?.optString("text", "")?.trim()?.takeIf { it.isNotBlank() }?.let {
                    title = decodeHtmlEntities(it)
                }
                above?.optJSONObject("originalTitleText")?.optString("text", "")?.trim()?.takeIf { it.isNotBlank() }?.let {
                    originalTitle = decodeHtmlEntities(it)
                }
                above?.optJSONObject("releaseYear")?.optInt("year", 0)?.takeIf { it > 1880 }?.let {
                    year = it.toString()
                }
                above?.optJSONObject("certificate")?.optString("rating", "")?.trim()?.takeIf { it.isNotBlank() }?.let {
                    contentRating = it
                }
                above?.optJSONObject("runtime")?.optInt("seconds", 0)?.takeIf { it > 0 }?.let { secs ->
                    val mins = secs / 60
                    runtimeMinutes = mins
                    runtimeFormatted = formatRuntimeMinutes(mins)
                }
                above?.optJSONObject("metacritic")?.optJSONObject("metascore")?.optInt("score", 0)?.takeIf { it > 0 }?.let {
                    metascore = it.toString()
                }
                above?.optJSONObject("productionStatus")?.optJSONObject("currentProductionStage")?.optString("text", "")?.trim()
                    ?.takeIf { it.isNotBlank() }?.let { releaseStatus = decodeHtmlEntities(it) }
                above?.optJSONObject("meterRanking")?.optInt("currentRank", 0)?.takeIf { it > 0 }?.let {
                    popularityRank = "#$it"
                }
                main?.let { m ->
                    val wins = m.optJSONObject("wins")?.optInt("total", 0) ?: 0
                    val noms = m.optJSONObject("nominations")?.optInt("total", 0) ?: 0
                    if (wins > 0 || noms > 0) {
                        val parts = mutableListOf<String>()
                        if (wins > 0) parts.add("$wins ${if (wins == 1) "win" else "wins"}")
                        if (noms > 0) parts.add("$noms ${if (noms == 1) "nomination" else "nominations"}")
                        awardsSummary = parts.joinToString(" & ")
                    }
                    m.optJSONObject("countriesOfOrigin")?.optJSONArray("countries")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val txt = arr.optJSONObject(i)?.optString("text", "")?.trim().orEmpty()
                            if (txt.isNotBlank() && txt !in originCountries) originCountries.add(decodeHtmlEntities(txt))
                        }
                    }
                    m.optJSONObject("spokenLanguages")?.optJSONArray("spokenLanguages")?.let { arr ->
                        for (i in 0 until arr.length()) {
                            val txt = arr.optJSONObject(i)?.optString("text", "")?.trim().orEmpty()
                            if (txt.isNotBlank() && txt !in spokenLanguages) spokenLanguages.add(decodeHtmlEntities(txt))
                        }
                    }
                    m.optJSONObject("production")?.optJSONArray("edges")?.let { arr ->
                        for (i in 0 until minOf(arr.length(), 8)) {
                            val comp = arr.optJSONObject(i)?.optJSONObject("node")
                                ?.optJSONObject("company")?.optJSONObject("companyText")
                                ?.optString("text", "")?.trim().orEmpty()
                            if (comp.isNotBlank() && comp !in productionCompanies) {
                                productionCompanies.add(decodeHtmlEntities(comp))
                            }
                        }
                    }
                    m.optJSONObject("keywords")?.optJSONArray("edges")?.let { arr ->
                        for (i in 0 until minOf(arr.length(), 15)) {
                            val kw = arr.optJSONObject(i)?.optJSONObject("node")
                                ?.optString("text", "")?.trim().orEmpty()
                            if (kw.isNotBlank() && kw !in keywordsList) keywordsList.add(decodeHtmlEntities(kw))
                        }
                    }
                    m.optJSONObject("boxOffice")?.let { bo ->
                        bo.optJSONObject("productionBudget")?.optJSONObject("budget")?.let { b ->
                            val amt = b.optLong("amount", 0L)
                            if (amt > 0L) budgetFormatted = formatCompactCurrency(amt)
                        }
                        bo.optJSONObject("worldwideGross")?.optJSONObject("total")?.let { g ->
                            val amt = g.optLong("amount", 0L)
                            if (amt > 0L) revenueFormatted = formatCompactCurrency(amt)
                        }
                    }
                    m.optJSONObject("titleMainImages")?.optJSONArray("edges")?.let { arr ->
                        for (i in 0 until minOf(arr.length(), 16)) {
                            val node = arr.optJSONObject(i)?.optJSONObject("node") ?: continue
                            val url = node.optString("url", "").trim()
                            if (!url.startsWith("http") || isDriveVideoFrameUrl(url)) continue
                            val w = node.optInt("width", 16)
                            val h = node.optInt("height", 9)
                            val ar = if (w > 0 && h > 0) (w.toFloat() / h.toFloat()).coerceIn(0.6f, 2.4f) else (16f / 9f)
                            photosList.add(RichMediaPhoto(url = url, thumbUrl = url, aspectRatio = ar))
                        }
                    }
                    m.optJSONObject("featuredReviews")?.optJSONArray("edges")?.let { arr ->
                        for (i in 0 until minOf(arr.length(), 5)) {
                            val node = arr.optJSONObject(i)?.optJSONObject("node") ?: continue
                            val content = node.optJSONObject("text")?.optJSONObject("originalText")?.optString("plainText", "")?.trim().orEmpty()
                            if (content.isBlank()) continue
                            val author = node.optJSONObject("author")?.optString("nickName", "IMDb User")?.trim().orEmpty().ifBlank { "IMDb User" }
                            val rating = node.optInt("authorRating", 0).takeIf { it > 0 }?.toString().orEmpty()
                            val created = node.optString("submissionDate", "").trim()
                            reviewsList.add(
                                RichUserReview(
                                    author = decodeHtmlEntities(author),
                                    content = decodeHtmlEntities(content),
                                    rating = rating,
                                    createdAt = created
                                )
                            )
                        }
                    }
                }
                above?.optJSONArray("principalCredits")?.let { pcArr ->
                    for (i in 0 until pcArr.length()) {
                        val group = pcArr.optJSONObject(i) ?: continue
                        val cat = group.optJSONObject("category")?.optString("text", "")?.lowercase(Locale.ROOT).orEmpty()
                        val credits = group.optJSONArray("credits") ?: continue
                        for (cIdx in 0 until credits.length()) {
                            val name = credits.optJSONObject(cIdx)?.optJSONObject("name")
                                ?.optJSONObject("nameText")?.optString("text", "")?.trim().orEmpty()
                            if (name.isBlank()) continue
                            val cleanName = decodeHtmlEntities(name)
                            when {
                                cat.contains("director") || cat.contains("creator") -> {
                                    if (cleanName !in directorsList) directorsList.add(cleanName)
                                    crewList.add(RichCrewMember(name = cleanName, job = if (cat.contains("creator")) "Creator" else "Director", department = "Directing"))
                                }
                                cat.contains("writer") -> {
                                    if (cleanName !in writersList) writersList.add(cleanName)
                                    crewList.add(RichCrewMember(name = cleanName, job = "Writer", department = "Writing"))
                                }
                            }
                        }
                    }
                }
                above?.optJSONObject("ratingsSummary")?.let { rs ->
                    val clean = parseCleanRating(rs.opt("aggregateRating"))
                    if (clean.isNotBlank()) imdbRating = clean
                    val votes = rs.optLong("voteCount", 0L)
                    if (votes > 0L) imdbVoteCount = formatVoteCount(votes)
                }
                above?.optJSONObject("genres")?.optJSONArray("genres")?.let { gArr ->
                    for (i in 0 until gArr.length()) {
                        val gText = gArr.optJSONObject(i)?.optString("text", "")?.trim().orEmpty()
                        if (gText.isNotBlank() && gText !in genres) genres.add(gText)
                    }
                }
                above?.optJSONObject("plot")?.optJSONObject("plotText")?.optString("plainText", "")?.trim()
                    ?.takeIf { it.isNotBlank() }?.let { overview = decodeHtmlEntities(it) }

                above?.optJSONObject("primaryImage")?.optString("url", "")?.trim()
                    ?.takeIf { it.startsWith("http") && !isDriveVideoFrameUrl(it) }?.let {
                        posterUrl = it
                    }

                // Cast edges with characters & photos
                val nextCast = mutableListOf<RichCastMember>()
                val castEdges = main?.optJSONObject("cast")?.optJSONArray("edges")
                    ?: above?.optJSONObject("castPageTitle")?.optJSONArray("edges")
                if (castEdges != null) {
                    for (i in 0 until minOf(castEdges.length(), 15)) {
                        val node = castEdges.optJSONObject(i)?.optJSONObject("node") ?: continue
                        val nameObj = node.optJSONObject("name") ?: continue
                        val actorName = nameObj.optString("nameText", "").takeIf { it.isNotBlank() }
                            ?: nameObj.optJSONObject("nameText")?.optString("text", "").orEmpty()
                        if (actorName.isBlank()) continue
                        val charName = node.optJSONArray("characters")
                            ?.optJSONObject(0)
                            ?.optString("name", "")
                            .orEmpty()
                        val photoUrl = nameObj.optJSONObject("primaryImage")
                            ?.optString("url", "")
                            ?.takeIf { it.startsWith("http") && !isDriveVideoFrameUrl(it) }
                            .orEmpty()
                        nextCast.add(
                            RichCastMember(
                                id = nameObj.optString("id", "cast_$i"),
                                name = decodeHtmlEntities(actorName.trim()),
                                character = decodeHtmlEntities(charName.trim()),
                                profileUrl = photoUrl
                            )
                        )
                    }
                }
                if (nextCast.isNotEmpty()) {
                    castList.clear()
                    castList.addAll(nextCast)
                }

                // Directors / creators from mainColumnData
                if (directorOrCreator.isBlank()) {
                    val dirGroup = main?.optJSONArray("directors")?.optJSONObject(0)?.optJSONArray("credits")
                        ?: main?.optJSONArray("creators")?.optJSONObject(0)?.optJSONArray("credits")
                    if (dirGroup != null) {
                        val names = mutableListOf<String>()
                        for (i in 0 until minOf(dirGroup.length(), 3)) {
                            val nm = dirGroup.optJSONObject(i)
                                ?.optJSONObject("name")
                                ?.optJSONObject("nameText")
                                ?.optString("text", "")
                                ?.trim()
                                .orEmpty()
                            if (nm.isNotBlank()) names.add(decodeHtmlEntities(nm))
                        }
                        if (names.isNotEmpty()) directorOrCreator = names.joinToString(", ")
                    }
                }

                // More like this recommendations
                val recEdges = main?.optJSONObject("moreLikeThisTitles")?.optJSONArray("edges")
                if (recEdges != null) {
                    for (i in 0 until minOf(recEdges.length(), 12)) {
                        val node = recEdges.optJSONObject(i)?.optJSONObject("node") ?: continue
                        val recImdb = node.optString("id", "").trim()
                        val recTitle = node.optJSONObject("titleText")?.optString("text", "")?.trim().orEmpty()
                        if (recImdb.isBlank() || recTitle.isBlank()) continue
                        val ttId = node.optJSONObject("titleType")?.optString("id", "").orEmpty().lowercase(Locale.ROOT)
                        val recType = if (ttId.contains("series")) WatchlistMediaType.SERIES else WatchlistMediaType.MOVIE
                        val recYear = node.optJSONObject("releaseYear")?.optInt("year", 0)?.takeIf { it > 1880 }?.toString().orEmpty()
                        val recRatingVal = node.optJSONObject("ratingsSummary")?.optDouble("aggregateRating", 0.0) ?: 0.0
                        val recPoster = node.optJSONObject("primaryImage")?.optString("url", "")
                            ?.takeIf { it.startsWith("http") && !isDriveVideoFrameUrl(it) }.orEmpty()
                        recList.add(
                            GlobalSearchResult(
                                id = "imdb_$recImdb",
                                title = decodeHtmlEntities(recTitle),
                                normalizedTitle = WatchlistManager.normalizeTitle(recTitle),
                                mediaType = recType,
                                year = recYear,
                                posterUrl = recPoster,
                                backdropUrl = recPoster,
                                rating = if (recRatingVal > 0.0) String.format(Locale.US, "%.1f", recRatingVal) else "",
                                isInDrive = false
                            )
                        )
                    }
                }

                // Primary video trailers (preserve vi... video IDs even when playbackURLs is empty)
                val videoEdges = above?.optJSONObject("primaryVideos")?.optJSONArray("edges")
                    ?: main?.optJSONObject("videoStrip")?.optJSONArray("edges")
                if (videoEdges != null) {
                    for (i in 0 until minOf(videoEdges.length(), 4)) {
                        val node = videoEdges.optJSONObject(i)?.optJSONObject("node") ?: continue
                        val vidId = node.optString("id", "imdb_vid_$i").trim()
                        val vidName = node.optJSONObject("name")?.optString("value", "")?.trim()
                            ?.ifBlank { "Official Trailer" } ?: "Official Trailer"
                        val thumb = node.optJSONObject("thumbnail")?.optString("url", "")
                            ?.takeIf { it.startsWith("http") && !isDriveVideoFrameUrl(it) }.orEmpty()
                        val durSecs = node.optJSONObject("runtime")?.optInt("value", 0) ?: 0
                        val vidType = node.optJSONObject("contentType")?.optJSONObject("displayName")?.optString("value", "")?.trim().orEmpty()
                            .ifBlank { "Trailer" }
                        val pubAt = node.optString("createdDate", "").trim()
                        val validImdbVid = vidId.takeIf { it.startsWith("vi") }
                        if (validImdbVid != null) {
                            trailerList.add(
                                TrailerAsset(
                                    id = vidId,
                                    title = decodeHtmlEntities(vidName),
                                    thumbnailUrl = thumb.ifBlank { posterUrl },
                                    durationSeconds = durSecs,
                                    streams = emptyList(),
                                    youtubeVideoId = null,
                                    imdbVideoId = validImdbVid,
                                    captionUrl = null,
                                    type = vidType,
                                    durationFormatted = if (durSecs > 0) formatDurationSeconds(durSecs) else "",
                                    publishedAt = pubAt
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        return PartialRichDetail(
            title = title.ifBlank { fallbackTitle },
            originalTitle = originalTitle,
            year = year,
            releaseDate = releaseDate,
            releaseStatus = releaseStatus,
            contentRating = contentRating,
            runtimeFormatted = runtimeFormatted,
            runtimeMinutes = runtimeMinutes,
            imdbId = imdbId,
            imdbRating = imdbRating,
            imdbVoteCount = imdbVoteCount,
            metascore = metascore,
            popularityRank = popularityRank,
            genres = genres,
            overview = overview,
            directorOrCreator = directorOrCreator.ifBlank { directorsList.take(3).joinToString(", ") },
            directors = directorsList.distinct().take(5),
            writers = writersList.distinct().take(5),
            fullCrew = crewList.distinctBy { "${it.name}_${it.job}" }.take(20),
            originCountries = originCountries,
            spokenLanguages = spokenLanguages,
            productionCompanies = productionCompanies,
            keywords = keywordsList,
            budgetFormatted = budgetFormatted,
            revenueFormatted = revenueFormatted,
            awardsSummary = awardsSummary,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            cast = castList,
            photos = photosList,
            userReviews = reviewsList,
            totalReviewCount = reviewsList.size,
            moreLikeThis = recList,
            trailers = trailerList
        )
    }

    private fun resolveTmdbRichDetail(
        title: String,
        mediaType: WatchlistMediaType,
        resolvedImdbId: String,
        tmdbIdHint: Int?,
        yearHint: String,
        statusRef: java.util.concurrent.atomic.AtomicReference<String>? = null
    ): PartialRichDetail? {
        return try {
            var isSeries = mediaType == WatchlistMediaType.SERIES
            var resolvedTmdbId = tmdbIdHint

            if (resolvedTmdbId == null && resolvedImdbId.startsWith("tt")) {
                val findRes = executeTmdbGetWithStatus(
                    "/find/$resolvedImdbId?external_source=imdb_id"
                )
                statusRef?.set(findRes.status)
                val findBody = findRes.body
                if (!findBody.isNullOrBlank()) {
                    val findJson = JSONObject(findBody)
                    val primaryKey = if (isSeries) "tv_results" else "movie_results"
                    val secondaryKey = if (isSeries) "movie_results" else "tv_results"
                    val primaryArr = findJson.optJSONArray(primaryKey)
                    val secondaryArr = findJson.optJSONArray(secondaryKey)
                    val primaryId = primaryArr?.optJSONObject(0)?.optInt("id", 0)?.takeIf { it > 0 }
                    if (primaryId != null) {
                        resolvedTmdbId = primaryId
                    } else {
                        val secondaryId = secondaryArr?.optJSONObject(0)?.optInt("id", 0)?.takeIf { it > 0 }
                        if (secondaryId != null) {
                            resolvedTmdbId = secondaryId
                            isSeries = (secondaryKey == "tv_results")
                        }
                    }
                }
            }

            if (resolvedTmdbId == null) {
                val encoded = URLEncoder.encode(title, "UTF-8")
                val path = if (isSeries) "tv" else "movie"
                val searchAttempts = if (yearHint.isNotBlank()) {
                    listOf(
                        if (isSeries) "&first_air_date_year=$yearHint" else "&year=$yearHint",
                        ""
                    )
                } else {
                    listOf("")
                }
                for (yearParam in searchAttempts) {
                    if (resolvedTmdbId != null) break
                    val searchBody = executeTmdbGet(
                        "/search/$path?query=$encoded$yearParam&include_adult=false"
                    )
                    if (!searchBody.isNullOrBlank()) {
                        val results = JSONObject(searchBody).optJSONArray("results")
                        if (results != null && results.length() > 0) {
                            var fallbackCandidate: Int? = null
                            for (i in 0 until results.length()) {
                                val cand = results.optJSONObject(i) ?: continue
                                val candId = cand.optInt("id", 0).takeIf { it > 0 } ?: continue
                                val candName = cand.optString(if (isSeries) "name" else "title", "")
                                if (fallbackCandidate == null) fallbackCandidate = candId
                                if (isTitleSimilar(title, candName)) {
                                    resolvedTmdbId = candId
                                    break
                                }
                            }
                            if (resolvedTmdbId == null) resolvedTmdbId = fallbackCandidate
                        }
                    }
                }
            }

            val tmdbId = resolvedTmdbId ?: return null
            val detailPath = if (isSeries) {
                "/tv/$tmdbId?append_to_response=credits,content_ratings,videos,recommendations,similar,keywords,reviews,images,external_ids&include_image_language=en,hi,null&include_video_language=en,hi,null"
            } else {
                "/movie/$tmdbId?append_to_response=credits,release_dates,videos,recommendations,similar,keywords,reviews,images&include_image_language=en,hi,null&include_video_language=en,hi,null"
            }
            val detailRes = executeTmdbGetWithStatus(detailPath)
            statusRef?.set(detailRes.status)
            val detailBody = detailRes.body ?: return null
            val json = JSONObject(detailBody)

            val resolvedTitle = json.optString(if (isSeries) "name" else "title", title).trim()
            val resolvedOriginal = json.optString(if (isSeries) "original_name" else "original_title", "").trim()
            val releaseDate = json.optString(if (isSeries) "first_air_date" else "release_date", "").trim()
            val releaseStatus = json.optString("status", "").trim()
            val year = if (releaseDate.length >= 4) releaseDate.take(4) else yearHint
            val imdbFromTmdb = json.optString("imdb_id", "").trim()
                .ifBlank { json.optJSONObject("external_ids")?.optString("imdb_id", "").orEmpty().trim() }
            val originalLangCode = json.optString("original_language", "").trim()
            val officialHomepage = json.optString("homepage", "").trim().takeIf { it.startsWith("http") }.orEmpty()
            val popularityVal = json.optDouble("popularity", 0.0)
            val popularityRank = if (popularityVal > 0.0) String.format(Locale.US, "%.1f", popularityVal) else ""
            val voteCountVal = json.optLong("vote_count", 0L)
            val tmdbVoteCount = if (voteCountVal > 0L) formatVoteCount(voteCountVal) else ""
            val budgetVal = json.optLong("budget", 0L)
            val revenueVal = json.optLong("revenue", 0L)
            val budgetFormatted = if (budgetVal > 0L) formatCompactCurrency(budgetVal) else ""
            val revenueFormatted = if (revenueVal > 0L) formatCompactCurrency(revenueVal) else ""
            val totalSeasonCount = if (isSeries) json.optInt("number_of_seasons", 0) else 0
            val totalEpisodeCount = if (isSeries) json.optInt("number_of_episodes", 0) else 0

            val colObj = json.optJSONObject("belongs_to_collection")
            val collectionId = colObj?.optInt("id", 0)?.takeIf { it > 0 }
            val collectionName = colObj?.optString("name", "")?.trim().orEmpty()

            val runtimeMins = if (isSeries) {
                json.optJSONArray("episode_run_time")?.optInt(0, 0) ?: 0
            } else {
                json.optInt("runtime", 0)
            }
            val runtimeFormatted = if (runtimeMins > 0) formatRuntimeMinutes(runtimeMins) else ""

            val certification = if (isSeries) {
                extractTmdbSeriesCert(json.optJSONObject("content_ratings"))
            } else {
                extractTmdbMovieCert(json.optJSONObject("release_dates"))
            }

            val genres = mutableListOf<String>()
            val genreIds = mutableListOf<Int>()
            json.optJSONArray("genres")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val gObj = arr.optJSONObject(i) ?: continue
                    gObj.optInt("id", 0).takeIf { it > 0 }?.let { genreIds.add(it) }
                    gObj.optString("name", "").trim().takeIf { it.isNotBlank() }?.let { genres.add(it) }
                }
            }

            val originCountries = mutableListOf<String>()
            json.optJSONArray("production_countries")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name", "").trim()
                        .ifBlank { isoCountryToName(obj.optString("iso_3166_1", "")) }
                    if (name.isNotBlank() && name !in originCountries) originCountries.add(name)
                }
            }
            if (originCountries.isEmpty()) {
                json.optJSONArray("origin_country")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val code = arr.optString(i, "").trim()
                        val display = isoCountryToName(code)
                        if (display.isNotBlank() && display !in originCountries) originCountries.add(display)
                    }
                }
            }

            val spokenLanguages = mutableListOf<String>()
            json.optJSONArray("spoken_languages")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("english_name", "").trim()
                        .ifBlank { obj.optString("name", "").trim() }
                    if (name.isNotBlank() && name !in spokenLanguages) spokenLanguages.add(name)
                }
            }

            val productionCompanies = mutableListOf<String>()
            json.optJSONArray("production_companies")?.let { arr ->
                for (i in 0 until minOf(arr.length(), 6)) {
                    val name = arr.optJSONObject(i)?.optString("name", "")?.trim().orEmpty()
                    if (name.isNotBlank() && name !in productionCompanies) productionCompanies.add(name)
                }
            }

            val keywords = mutableListOf<String>()
            val kwObj = json.optJSONObject("keywords")
            val kwArr = kwObj?.optJSONArray(if (isSeries) "results" else "keywords")
            if (kwArr != null) {
                for (i in 0 until minOf(kwArr.length(), 15)) {
                    val kw = kwArr.optJSONObject(i)?.optString("name", "")?.trim().orEmpty()
                    if (kw.isNotBlank() && kw !in keywords) keywords.add(kw)
                }
            }

            val tmdbRating = parseCleanRating(json.opt("vote_average"))
            val posterPath = json.optString("poster_path", "").trim()
            val backdropPath = json.optString("backdrop_path", "").trim()
            val posterUrl = if (posterPath.startsWith("/")) "https://image.tmdb.org/t/p/w500$posterPath" else ""
            val backdropUrl = if (backdropPath.startsWith("/")) "https://image.tmdb.org/t/p/w1280$backdropPath" else ""

            val castList = mutableListOf<RichCastMember>()
            val credits = json.optJSONObject("credits")
            credits?.optJSONArray("cast")?.let { castArr ->
                for (i in 0 until minOf(castArr.length(), 25)) {
                    val c = castArr.optJSONObject(i) ?: continue
                    val actorName = c.optString("name", "").trim()
                    if (actorName.isBlank()) continue
                    val pPath = c.optString("profile_path", "").trim()
                    castList.add(
                        RichCastMember(
                            id = "tmdb_person_${c.optInt("id", i)}",
                            name = actorName,
                            character = c.optString("character", "").trim(),
                            profileUrl = if (pPath.startsWith("/")) "https://image.tmdb.org/t/p/w300$pPath" else ""
                        )
                    )
                }
            }

            val directorsList = mutableListOf<String>()
            val writersList = mutableListOf<String>()
            val producersList = mutableListOf<String>()
            val fullCrewList = mutableListOf<RichCrewMember>()
            var directorOrCreator = ""
            if (isSeries) {
                json.optJSONArray("created_by")?.let { createdBy ->
                    for (i in 0 until minOf(createdBy.length(), 5)) {
                        val cb = createdBy.optJSONObject(i) ?: continue
                        val nm = cb.optString("name", "").trim()
                        if (nm.isNotBlank()) {
                            if (nm !in directorsList) directorsList.add(nm)
                            val pp = cb.optString("profile_path", "").trim()
                            fullCrewList.add(
                                RichCrewMember(
                                    name = nm,
                                    job = "Creator",
                                    department = "Directing",
                                    profileUrl = if (pp.startsWith("/")) "https://image.tmdb.org/t/p/w185$pp" else ""
                                )
                            )
                        }
                    }
                    directorOrCreator = directorsList.take(3).joinToString(", ")
                }
            }
            credits?.optJSONArray("crew")?.let { crewArr ->
                val writerJobs = setOf("Writer", "Screenplay", "Story", "Dialogue")
                val producerJobs = setOf("Producer", "Executive Producer")
                for (i in 0 until crewArr.length()) {
                    val crew = crewArr.optJSONObject(i) ?: continue
                    val nm = crew.optString("name", "").trim()
                    val job = crew.optString("job", "").trim()
                    val dept = crew.optString("department", "").trim()
                    if (nm.isBlank()) continue
                    val pp = crew.optString("profile_path", "").trim()
                    if (job.equals("Director", ignoreCase = true) && nm !in directorsList) {
                        directorsList.add(nm)
                    }
                    if (writerJobs.any { it.equals(job, ignoreCase = true) } && nm !in writersList) {
                        writersList.add(nm)
                    }
                    if (producerJobs.any { it.equals(job, ignoreCase = true) } && nm !in producersList) {
                        producersList.add(nm)
                    }
                    if (fullCrewList.size < 20 && (
                            job.equals("Director", ignoreCase = true) ||
                                writerJobs.any { it.equals(job, ignoreCase = true) } ||
                                producerJobs.any { it.equals(job, ignoreCase = true) } ||
                                job.contains("Music", ignoreCase = true) ||
                                job.contains("Director of Photography", ignoreCase = true) ||
                                job.equals("Editor", ignoreCase = true)
                            )
                    ) {
                        fullCrewList.add(
                            RichCrewMember(
                                name = nm,
                                job = job,
                                department = dept,
                                profileUrl = if (pp.startsWith("/")) "https://image.tmdb.org/t/p/w185$pp" else ""
                            )
                        )
                    }
                }
                if (directorOrCreator.isBlank()) {
                    directorOrCreator = directorsList.distinct().take(3).joinToString(", ")
                }
            }

            val photosList = mutableListOf<RichMediaPhoto>()
            val imagesObj = json.optJSONObject("images")
            imagesObj?.optJSONArray("backdrops")?.let { bArr ->
                for (i in 0 until minOf(bArr.length(), 16)) {
                    val img = bArr.optJSONObject(i) ?: continue
                    val fp = img.optString("file_path", "").trim()
                    if (!fp.startsWith("/")) continue
                    val ar = img.optDouble("aspect_ratio", 16.0 / 9.0).toFloat().takeIf { it > 0.2f } ?: (16f / 9f)
                    photosList.add(
                        RichMediaPhoto(
                            url = "https://image.tmdb.org/t/p/w780$fp",
                            thumbUrl = "https://image.tmdb.org/t/p/w500$fp",
                            aspectRatio = ar
                        )
                    )
                }
            }
            if (photosList.size < 4) {
                imagesObj?.optJSONArray("posters")?.let { pArr ->
                    for (i in 0 until minOf(pArr.length(), 12)) {
                        val img = pArr.optJSONObject(i) ?: continue
                        val fp = img.optString("file_path", "").trim()
                        if (!fp.startsWith("/")) continue
                        val ar = img.optDouble("aspect_ratio", 2.0 / 3.0).toFloat().takeIf { it > 0.2f } ?: (2f / 3f)
                        photosList.add(
                            RichMediaPhoto(
                                url = "https://image.tmdb.org/t/p/w780$fp",
                                thumbUrl = "https://image.tmdb.org/t/p/w500$fp",
                                aspectRatio = ar
                            )
                        )
                        if (photosList.size >= 16) break
                    }
                }
            }

            val reviewsList = mutableListOf<RichUserReview>()
            val reviewsObj = json.optJSONObject("reviews")
            val totalReviewCount = reviewsObj?.optInt("total_results", 0) ?: 0
            reviewsObj?.optJSONArray("results")?.let { rArr ->
                for (i in 0 until minOf(rArr.length(), 5)) {
                    val r = rArr.optJSONObject(i) ?: continue
                    val content = r.optString("content", "").trim()
                    if (content.isBlank()) continue
                    val authorDetails = r.optJSONObject("author_details")
                    val author = r.optString("author", "").trim()
                        .ifBlank { authorDetails?.optString("username", "").orEmpty().trim() }
                        .ifBlank { "TMDB User" }
                    val rVal = authorDetails?.optDouble("rating", 0.0) ?: 0.0
                    val ratingStr = if (rVal > 0.0) String.format(Locale.US, "%.0f", rVal) else ""
                    val avPath = authorDetails?.optString("avatar_path", "").orEmpty().trim()
                    val avatarUrl = when {
                        avPath.startsWith("/http") -> avPath.removePrefix("/")
                        avPath.startsWith("/") -> "https://image.tmdb.org/t/p/w185$avPath"
                        else -> ""
                    }
                    reviewsList.add(
                        RichUserReview(
                            author = author,
                            content = content,
                            rating = ratingStr,
                            createdAt = r.optString("created_at", "").take(10),
                            avatarUrl = avatarUrl
                        )
                    )
                }
            }

            val recList = mutableListOf<GlobalSearchResult>()
            val seenRecNorms = mutableSetOf<String>()
            for (listKey in listOf("recommendations", "similar")) {
                json.optJSONObject(listKey)?.optJSONArray("results")?.let { recArr ->
                    for (i in 0 until recArr.length()) {
                        if (recList.size >= 16) break
                        val r = recArr.optJSONObject(i) ?: continue
                        val rId = r.optInt("id", 0)
                        val rTitle = r.optString(if (isSeries) "name" else "title", "").trim()
                        if (rId <= 0 || rTitle.isBlank()) continue
                        val normKey = WatchlistManager.normalizeTitle(rTitle)
                        if (!seenRecNorms.add(normKey)) continue
                        val rDate = r.optString(if (isSeries) "first_air_date" else "release_date", "")
                        val rPoster = r.optString("poster_path", "").trim()
                        val rBackdrop = r.optString("backdrop_path", "").trim()
                        val rVote = r.optDouble("vote_average", 0.0)
                        val gNames = mutableListOf<String>()
                        r.optJSONArray("genre_ids")?.let { gArr ->
                            for (gIdx in 0 until gArr.length()) {
                                TMDB_RICH_GENRE_NAMES[gArr.optInt(gIdx)]?.let { gNames.add(it) }
                            }
                        }
                        recList.add(
                            GlobalSearchResult(
                                id = "${if (isSeries) "tmdb_tv" else "tmdb_movie"}_$rId",
                                title = rTitle,
                                normalizedTitle = normKey,
                                mediaType = mediaType,
                                year = if (rDate.length >= 4) rDate.take(4) else "",
                                genre = gNames.take(3).joinToString(", "),
                                overview = r.optString("overview", "").trim(),
                                posterUrl = if (rPoster.startsWith("/")) "https://image.tmdb.org/t/p/w500$rPoster" else "",
                                backdropUrl = if (rBackdrop.startsWith("/")) "https://image.tmdb.org/t/p/w780$rBackdrop" else "",
                                rating = if (rVote > 0.0) String.format(Locale.US, "%.1f", rVote) else "",
                                isInDrive = false
                            )
                        )
                    }
                }
            }

            val trailers = mutableListOf<TrailerAsset>()
            fun collectTmdbVideos(vArr: JSONArray?) {
                if (vArr == null) return
                val rawVideos = mutableListOf<Pair<Int, TrailerAsset>>()
                for (i in 0 until vArr.length()) {
                    val v = vArr.optJSONObject(i) ?: continue
                    if (!v.optString("site", "").equals("YouTube", ignoreCase = true)) continue
                    val key = v.optString("key", "").trim()
                    if (key.isBlank()) continue
                    val vType = v.optString("type", "").trim().ifBlank { "Trailer" }
                    val isOfficial = v.optBoolean("official", false)
                    val displayType = when {
                        vType.equals("Trailer", ignoreCase = true) && isOfficial -> "Official Trailer"
                        vType.equals("Teaser", ignoreCase = true) && isOfficial -> "Official Teaser"
                        else -> vType
                    }
                    val priority = when {
                        vType.equals("Trailer", ignoreCase = true) && isOfficial -> 0
                        vType.equals("Trailer", ignoreCase = true) -> 1
                        vType.equals("Teaser", ignoreCase = true) && isOfficial -> 2
                        vType.equals("Teaser", ignoreCase = true) -> 3
                        else -> 4
                    }
                    val vName = v.optString("name", "").trim().ifBlank { displayType }
                    rawVideos.add(
                        priority to TrailerAsset(
                            id = "yt_$key",
                            title = vName,
                            thumbnailUrl = "https://i.ytimg.com/vi/$key/hqdefault.jpg",
                            youtubeVideoId = key,
                            type = displayType,
                            publishedAt = v.optString("published_at", "").take(10),
                            isOfficial = isOfficial
                        )
                    )
                }
                trailers.addAll(
                    rawVideos.sortedBy { it.first }
                        .map { it.second }
                        .distinctBy { it.youtubeVideoId }
                        .take(8)
                )
            }
            collectTmdbVideos(json.optJSONObject("videos")?.optJSONArray("results"))
            if (trailers.isEmpty()) {
                val mediaPath = if (isSeries) "tv" else "movie"
                val videoLangs = listOf("en", "hi", originalLangCode, "null")
                    .map { it.trim().lowercase(Locale.ROOT) }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(",")
                val allVideosBody = executeTmdbGet(
                    "/$mediaPath/$tmdbId/videos?include_video_language=$videoLangs"
                )
                if (!allVideosBody.isNullOrBlank()) {
                    collectTmdbVideos(JSONObject(allVideosBody).optJSONArray("results"))
                }
            }

            PartialRichDetail(
                title = resolvedTitle,
                originalTitle = resolvedOriginal,
                year = year,
                releaseDate = releaseDate,
                releaseStatus = releaseStatus,
                contentRating = certification,
                runtimeFormatted = runtimeFormatted,
                runtimeMinutes = runtimeMins,
                imdbId = imdbFromTmdb,
                tmdbId = tmdbId,
                tmdbCollectionId = collectionId,
                tmdbCollectionName = collectionName,
                tmdbRating = tmdbRating,
                tmdbVoteCount = tmdbVoteCount,
                popularityRank = popularityRank,
                genres = genres,
                genreIds = genreIds,
                originalLanguageCode = originalLangCode,
                overview = json.optString("overview", "").trim(),
                tagline = json.optString("tagline", "").trim(),
                directorOrCreator = directorOrCreator,
                directors = directorsList.distinct().take(5),
                writers = writersList.distinct().take(5),
                producers = producersList.distinct().take(5),
                fullCrew = fullCrewList.distinctBy { "${it.name}_${it.job}" }.take(20),
                originCountries = originCountries,
                spokenLanguages = spokenLanguages,
                productionCompanies = productionCompanies,
                keywords = keywords,
                budgetFormatted = budgetFormatted,
                revenueFormatted = revenueFormatted,
                officialHomepage = officialHomepage,
                posterUrl = posterUrl,
                backdropUrl = backdropUrl,
                cast = castList,
                photos = photosList,
                userReviews = reviewsList,
                totalReviewCount = maxOf(totalReviewCount, reviewsList.size),
                totalSeasonCount = totalSeasonCount,
                totalEpisodeCount = totalEpisodeCount,
                moreLikeThis = recList,
                trailers = trailers
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchDiscoverFallbackRecommendations(
        mediaType: WatchlistMediaType,
        genreIds: List<Int>,
        originalLanguageCode: String,
        excludeTmdbId: Int?
    ): List<GlobalSearchResult> {
        return try {
            val isSeries = mediaType == WatchlistMediaType.SERIES
            val path = if (isSeries) "tv" else "movie"
            val genreParam = genreIds.take(2).takeIf { it.isNotEmpty() }?.joinToString(",")?.let { "&with_genres=$it" }.orEmpty()
            val langParam = originalLanguageCode.takeIf { it.length == 2 }?.let { "&with_original_language=$it" }.orEmpty()
            val body = executeTmdbGet(
                "/discover/$path?sort_by=popularity.desc&include_adult=false$genreParam$langParam&page=1"
            ) ?: return emptyList()
            val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
            val out = mutableListOf<GlobalSearchResult>()
            val seenNorms = mutableSetOf<String>()
            for (i in 0 until results.length()) {
                val r = results.optJSONObject(i) ?: continue
                val rId = r.optInt("id", 0)
                if (rId <= 0 || (excludeTmdbId != null && rId == excludeTmdbId)) continue
                val rTitle = r.optString(if (isSeries) "name" else "title", "").trim()
                if (rTitle.isBlank()) continue
                val normKey = WatchlistManager.normalizeTitle(rTitle)
                if (!seenNorms.add(normKey)) continue
                val rDate = r.optString(if (isSeries) "first_air_date" else "release_date", "")
                val rPoster = r.optString("poster_path", "").trim()
                val rBackdrop = r.optString("backdrop_path", "").trim()
                val rVote = r.optDouble("vote_average", 0.0)
                val gNames = mutableListOf<String>()
                r.optJSONArray("genre_ids")?.let { gArr ->
                    for (gIdx in 0 until gArr.length()) {
                        TMDB_RICH_GENRE_NAMES[gArr.optInt(gIdx)]?.let { gNames.add(it) }
                    }
                }
                out.add(
                    GlobalSearchResult(
                        id = "${if (isSeries) "tmdb_tv" else "tmdb_movie"}_$rId",
                        title = rTitle,
                        normalizedTitle = normKey,
                        mediaType = mediaType,
                        year = if (rDate.length >= 4) rDate.take(4) else "",
                        genre = gNames.take(3).joinToString(", "),
                        overview = r.optString("overview", "").trim(),
                        posterUrl = if (rPoster.startsWith("/")) "https://image.tmdb.org/t/p/w500$rPoster" else "",
                        backdropUrl = if (rBackdrop.startsWith("/")) "https://image.tmdb.org/t/p/w780$rBackdrop" else "",
                        rating = if (rVote > 0.0) String.format(Locale.US, "%.1f", rVote) else "",
                        isInDrive = false
                    )
                )
                if (out.size >= 16) break
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun resolveCinemetaAndItunesFallback(
        imdbId: String,
        title: String,
        mediaType: WatchlistMediaType,
        yearHint: String
    ): PartialRichDetail? {
        var resolvedTitle = ""
        var overview = ""
        var releaseDate = ""
        var year = yearHint
        var posterUrl = ""
        var backdropUrl = ""
        var imdbRating = ""
        var runtimeFormatted = ""
        var runtimeMinutes = 0
        var awardsSummary = ""
        var directorOrCreator = ""
        val directorsList = mutableListOf<String>()
        val writersList = mutableListOf<String>()
        val originCountries = mutableListOf<String>()
        val castList = mutableListOf<RichCastMember>()
        val photosList = mutableListOf<RichMediaPhoto>()
        val genres = mutableListOf<String>()
        val trailers = mutableListOf<TrailerAsset>()

        if (imdbId.startsWith("tt")) {
            try {
                val cType = if (mediaType == WatchlistMediaType.SERIES) "series" else "movie"
                val body = executeHttpGet("https://v3-cinemeta.strem.io/meta/$cType/$imdbId.json")
                val meta = if (!body.isNullOrBlank()) JSONObject(body).optJSONObject("meta") else null
                if (meta != null) {
                    resolvedTitle = meta.optString("name", "").trim()
                    overview = meta.optString("description", "").trim()
                    releaseDate = meta.optString("released", "").trim().take(10)
                    year = meta.optString("releaseInfo", "").take(4).ifBlank { year }
                    imdbRating = sanitizeNumericRating(meta.optString("imdbRating", ""))
                    awardsSummary = meta.optString("awards", "").trim()
                    val rawRuntime = meta.optString("runtime", "").trim()
                    if (rawRuntime.isNotBlank()) {
                        runtimeMinutes = parseRuntimeMinutesFromText(rawRuntime)
                        runtimeFormatted = if (runtimeMinutes > 0) formatRuntimeMinutes(runtimeMinutes) else rawRuntime
                    }
                    val countryStr = meta.optString("country", "").trim()
                    if (countryStr.isNotBlank()) {
                        countryStr.split(',').map { it.trim() }.filter { it.isNotBlank() }.forEach {
                            if (it !in originCountries) originCountries.add(it)
                        }
                    }
                    meta.optJSONArray("director")?.let { dArr ->
                        for (i in 0 until dArr.length()) {
                            dArr.optString(i, "").trim().takeIf { it.isNotBlank() }?.let { directorsList.add(it) }
                        }
                        if (directorsList.isNotEmpty()) directorOrCreator = directorsList.take(3).joinToString(", ")
                    }
                    meta.optJSONArray("writer")?.let { wArr ->
                        for (i in 0 until wArr.length()) {
                            wArr.optString(i, "").trim().takeIf { it.isNotBlank() }?.let { writersList.add(it) }
                        }
                    }
                    meta.optJSONArray("cast")?.let { cArr ->
                        for (i in 0 until minOf(cArr.length(), 20)) {
                            val name = cArr.optString(i, "").trim()
                            if (name.isNotBlank()) {
                                castList.add(RichCastMember(id = "cinemeta_cast_$i", name = name, character = "", profileUrl = ""))
                            }
                        }
                    }
                    posterUrl = meta.optString("poster", "").trim().takeIf { it.startsWith("http") && !isDriveVideoFrameUrl(it) }.orEmpty()
                    backdropUrl = meta.optString("background", "").trim().takeIf { it.startsWith("http") && !isDriveVideoFrameUrl(it) }.orEmpty()
                    if (backdropUrl.isNotBlank()) {
                        photosList.add(RichMediaPhoto(url = backdropUrl, thumbUrl = backdropUrl, aspectRatio = 16f / 9f))
                    }
                    meta.optJSONArray("genres")?.let { gArr ->
                        for (i in 0 until gArr.length()) {
                            gArr.optString(i, "").trim().takeIf { it.isNotBlank() }?.let { genres.add(it) }
                        }
                    }
                    meta.optJSONArray("trailerStreams")?.let { tsArr ->
                        for (i in 0 until minOf(tsArr.length(), 4)) {
                            val ts = tsArr.optJSONObject(i) ?: continue
                            val ytId = ts.optString("ytId", "").trim()
                            if (ytId.isNotBlank() && trailers.none { it.youtubeVideoId == ytId }) {
                                val tName = ts.optString("title", "").trim().ifBlank { "Trailer" }
                                trailers.add(
                                    TrailerAsset(
                                        id = "yt_$ytId",
                                        title = tName,
                                        thumbnailUrl = "https://i.ytimg.com/vi/$ytId/hqdefault.jpg",
                                        youtubeVideoId = ytId
                                    )
                                )
                            }
                        }
                    }
                    meta.optJSONArray("trailers")?.let { tArr ->
                        for (i in 0 until minOf(tArr.length(), 4)) {
                            val tr = tArr.optJSONObject(i) ?: continue
                            val ytId = tr.optString("source", "").trim()
                            if (ytId.isNotBlank() && trailers.none { it.youtubeVideoId == ytId }) {
                                val tType = tr.optString("type", "").trim().ifBlank { "Trailer" }
                                trailers.add(
                                    TrailerAsset(
                                        id = "yt_$ytId",
                                        title = tType,
                                        thumbnailUrl = "https://i.ytimg.com/vi/$ytId/hqdefault.jpg",
                                        youtubeVideoId = ytId
                                    )
                                )
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        if ((overview.isBlank() || releaseDate.isBlank() || posterUrl.isBlank()) && title.isNotBlank()) {
            try {
                val encoded = URLEncoder.encode(title, "UTF-8")
                val mediaParam = if (mediaType == WatchlistMediaType.SERIES) "tvShow" else "movie"
                val body = executeHttpGet("https://itunes.apple.com/search?term=$encoded&media=$mediaParam&limit=5")
                val results = if (!body.isNullOrBlank()) JSONObject(body).optJSONArray("results") else null
                if (results != null) {
                    for (i in 0 until results.length()) {
                        val item = results.optJSONObject(i) ?: continue
                        val cName = item.optString("trackName", item.optString("collectionName", "")).trim()
                        if (!isTitleSimilar(title, cName)) continue
                        if (resolvedTitle.isBlank()) resolvedTitle = cName
                        if (overview.isBlank()) {
                            overview = item.optString("longDescription", item.optString("shortDescription", "")).trim()
                        }
                        if (releaseDate.isBlank()) {
                            releaseDate = item.optString("releaseDate", "").take(10)
                            if (year.isBlank() && releaseDate.length >= 4) year = releaseDate.take(4)
                        }
                        if (posterUrl.isBlank()) {
                            val art = item.optString("artworkUrl100", "").trim()
                            if (art.startsWith("http")) {
                                posterUrl = art.replace("100x100bb", "600x900bb")
                            }
                        }
                        break
                    }
                }
            } catch (_: Exception) {
            }
        }

        if (resolvedTitle.isBlank() && overview.isBlank() && posterUrl.isBlank() && releaseDate.isBlank() && trailers.isEmpty() && castList.isEmpty()) {
            return null
        }
        return PartialRichDetail(
            title = resolvedTitle,
            year = year,
            releaseDate = releaseDate,
            runtimeFormatted = runtimeFormatted,
            runtimeMinutes = runtimeMinutes,
            imdbRating = imdbRating,
            genres = genres,
            overview = overview,
            directorOrCreator = directorOrCreator,
            directors = directorsList,
            writers = writersList,
            originCountries = originCountries,
            awardsSummary = awardsSummary,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            cast = castList,
            photos = photosList,
            trailers = trailers
        )
    }

    fun buildOfficialTrailerUrl(
        trailer: TrailerAsset?,
        title: String,
        year: String = "",
        productionCompanies: List<String> = emptyList()
    ): String {
        val ytId = trailer?.youtubeVideoId?.trim().orEmpty()
        if (ytId.isNotBlank()) return "https://www.youtube.com/watch?v=$ytId"
        val imdbVid = trailer?.imdbVideoId?.trim().orEmpty()
        if (imdbVid.isNotBlank()) return "https://www.imdb.com/video/$imdbVid/"
        val query = listOf(title.trim(), year.trim().take(4), productionCompanies.firstOrNull().orEmpty().trim(), "official trailer")
            .filter { it.isNotBlank() }
            .joinToString(" ")
        return "https://www.youtube.com/results?search_query=${URLEncoder.encode(query, "UTF-8")}"
    }

    private suspend fun enrichAndFilterTmdbYouTubeTrailers(
        trailers: List<TrailerAsset>
    ): List<TrailerAsset> = withContext(Dispatchers.IO) {
        if (trailers.isEmpty()) return@withContext emptyList()
        coroutineScope {
            trailers.map { asset ->
                async {
                    val vid = asset.youtubeVideoId?.trim().orEmpty()
                    if (vid.isBlank()) return@async asset
                    try {
                        val oembedUrl = "https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$vid&format=json"
                        val req = Request.Builder()
                            .url(oembedUrl)
                            .get()
                            .header("User-Agent", BROWSER_USER_AGENT)
                            .build()
                        youtubeTrailerClient.newCall(req).execute().use { resp ->
                            when (resp.code) {
                                404 -> null // deleted/removed video
                                401 -> asset // keep: often allowEmbed=false on genuine studio uploads
                                in 200..299 -> {
                                    val body = resp.body?.string().orEmpty()
                                    if (body.isBlank()) asset else {
                                        val obj = runCatching { JSONObject(body) }.getOrNull() ?: return@use asset
                                        val author = obj.optString("author_name", "").trim()
                                        val oTitle = obj.optString("title", "").trim()
                                        asset.copy(
                                            channelName = author.ifBlank { asset.channelName },
                                            title = oTitle.ifBlank { asset.title }
                                        )
                                    }
                                }
                                else -> asset
                            }
                        }
                    } catch (_: Exception) {
                        asset
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    private fun extractYouTubeText(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText", "").trim()
        if (simple.isNotBlank()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString {
            for (i in 0 until runs.length()) {
                append(runs.optJSONObject(i)?.optString("text", "").orEmpty())
            }
        }.trim()
    }

    private fun parseDurationTextToSeconds(raw: String): Int {
        val clean = raw.trim()
        if (clean.isBlank() || !clean.contains(':')) return 0
        val parts = clean.split(':').mapNotNull { it.trim().toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    private fun channelMatchesProductionCompany(
        channelName: String,
        productionCompanies: List<String>
    ): Boolean {
        val normChannel = WatchlistManager.normalizeTitle(channelName)
        if (normChannel.isBlank() || productionCompanies.isEmpty()) return false
        val channelTokens = normChannel.split(' ').filter { it.length >= 3 }.toSet()
        for (company in productionCompanies) {
            val normCompany = WatchlistManager.normalizeTitle(company)
            if (normCompany.isBlank()) continue
            if (normChannel.contains(normCompany) || normCompany.contains(normChannel)) return true
            val companyTokens = normCompany.split(' ').filter { it.length >= 3 }
                .filterNot { it in setOf("the", "and", "inc", "ltd", "llc", "pvt", "entertainment", "productions", "pictures", "studios", "films") }
            if (companyTokens.isNotEmpty() && companyTokens.any { it in channelTokens }) return true
        }
        return false
    }

    private fun channelMatchesKnownStudio(channelName: String): Boolean {
        val lower = channelName.lowercase(Locale.ROOT)
        if (lower.isBlank()) return false
        return KNOWN_STUDIO_KEYWORDS.any { lower.contains(it) }
    }

    private suspend fun discoverOfficialYouTubeTrailers(
        title: String,
        yearHint: String,
        productionCompanies: List<String>,
        mediaType: WatchlistMediaType
    ): List<TrailerAsset> = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return@withContext emptyList()
        val year4 = yearHint.trim().take(4).takeIf { Regex("""^\d{4}$""").matches(it) }.orEmpty()
        val primaryProd = productionCompanies.firstOrNull()?.trim().orEmpty()
        val gl = Locale.getDefault().country.uppercase(Locale.US).ifBlank { "US" }
        val primaryQuery = listOf(cleanTitle, year4, "official trailer", primaryProd)
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val fallbackQuery = listOf(cleanTitle, year4, "official trailer")
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val coreTokens = WatchlistManager.normalizeTitle(cleanTitle)
            .split(' ')
            .filter { it.length >= 2 }

        fun runSearchQuery(query: String): List<TrailerAsset> {
            val results = mutableListOf<TrailerAsset>()
            try {
                val payload = JSONObject().apply {
                    put(
                        "context",
                        JSONObject().put(
                            "client",
                            JSONObject()
                                .put("clientName", "WEB")
                                .put("clientVersion", "2.20250214.01.00")
                                .put("hl", "en")
                                .put("gl", gl)
                        )
                    )
                    put("query", query)
                }.toString()
                val req = Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .header("User-Agent", BROWSER_USER_AGENT)
                    .header("Origin", YOUTUBE_ORIGIN)
                    .header("Referer", YOUTUBE_REFERER)
                    .build()
                val body = youtubeTrailerClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
                }
                if (body.isBlank()) return emptyList()

                val seenIds = mutableSetOf<String>()
                fun scanNode(node: Any?) {
                    when (node) {
                        is JSONObject -> {
                            val vr = node.optJSONObject("videoRenderer")
                            if (vr != null) {
                                val vid = vr.optString("videoId", "").trim()
                                if (vid.length >= 6 && seenIds.add(vid)) {
                                    val vidTitle = decodeHtmlEntities(extractYouTubeText(vr.optJSONObject("title")))
                                    val lowerTitle = vidTitle.lowercase(Locale.ROOT)
                                    val hasTrailerOrTeaser = lowerTitle.contains("trailer") || lowerTitle.contains("teaser")
                                    val rejected = TRAILER_REJECTED_TERMS.any { lowerTitle.contains(it) }
                                    val normVidTitle = WatchlistManager.normalizeTitle(vidTitle)
                                    val matchesTitle = coreTokens.isEmpty() ||
                                        coreTokens.all { normVidTitle.contains(it) } ||
                                        isTitleSimilar(cleanTitle, vidTitle)
                                    if (vidTitle.isNotBlank() && hasTrailerOrTeaser && !rejected && matchesTitle) {
                                        val channel = decodeHtmlEntities(
                                            extractYouTubeText(vr.optJSONObject("ownerText"))
                                                .ifBlank { extractYouTubeText(vr.optJSONObject("longBylineText")) }
                                        )
                                        var verified = false
                                        val badges = vr.optJSONArray("ownerBadges")
                                        if (badges != null) {
                                            for (b in 0 until badges.length()) {
                                                val style = badges.optJSONObject(b)
                                                    ?.optJSONObject("metadataBadgeRenderer")
                                                    ?.optString("style", "").orEmpty()
                                                if (style.contains("VERIFIED", ignoreCase = true)) {
                                                    verified = true
                                                    break
                                                }
                                            }
                                        }
                                        val durText = extractYouTubeText(vr.optJSONObject("lengthText"))
                                        val durSecs = parseDurationTextToSeconds(durText)
                                        val pubText = extractYouTubeText(vr.optJSONObject("publishedTimeText"))
                                        val isOfficialMatch = verified && (
                                            channelMatchesProductionCompany(channel, productionCompanies) ||
                                                channelMatchesKnownStudio(channel)
                                            )
                                        val typeLabel = when {
                                            lowerTitle.contains("official trailer") -> "Official Trailer"
                                            lowerTitle.contains("official teaser") -> "Official Teaser"
                                            lowerTitle.contains("teaser") -> "Teaser"
                                            else -> "Trailer"
                                        }
                                        results.add(
                                            TrailerAsset(
                                                id = "yt_$vid",
                                                title = vidTitle,
                                                thumbnailUrl = "https://i.ytimg.com/vi/$vid/hqdefault.jpg",
                                                durationSeconds = durSecs,
                                                streams = emptyList(),
                                                youtubeVideoId = vid,
                                                type = typeLabel,
                                                durationFormatted = durText.ifBlank {
                                                    if (durSecs > 0) formatDurationSeconds(durSecs) else ""
                                                },
                                                publishedAt = pubText,
                                                channelName = channel,
                                                isOfficial = isOfficialMatch,
                                                isVerifiedChannel = verified
                                            )
                                        )
                                    }
                                }
                            }
                            val keys = node.keys()
                            while (keys.hasNext()) {
                                scanNode(node.opt(keys.next()))
                            }
                        }
                        is JSONArray -> {
                            for (i in 0 until node.length()) {
                                scanNode(node.opt(i))
                            }
                        }
                    }
                }
                scanNode(JSONObject(body))
            } catch (e: Exception) {
                logTrailerEvent("ytSearch err=${e.javaClass.simpleName}:${e.message} mediaType=${mediaType.name}", isWarning = true)
            }
            return results
        }

        val primaryHits = runSearchQuery(primaryQuery)
        val strongPrimaryCount = primaryHits.count {
            it.isOfficial || it.isVerifiedChannel ||
                channelMatchesProductionCompany(it.channelName, productionCompanies) ||
                it.title.contains("official trailer", ignoreCase = true)
        }
        val combined = if (strongPrimaryCount < 2 && !fallbackQuery.equals(primaryQuery, ignoreCase = true)) {
            (primaryHits + runSearchQuery(fallbackQuery)).distinctBy { it.youtubeVideoId }
        } else {
            primaryHits
        }
        combined.take(10)
    }

    private fun scoreAndRankOfficialTrailers(
        candidates: List<TrailerAsset>,
        title: String,
        year: String,
        productionCompanies: List<String>
    ): List<TrailerAsset> {
        if (candidates.isEmpty()) return emptyList()
        val year4 = year.trim().take(4).takeIf { Regex("""^\d{4}$""").matches(it) }.orEmpty()

        val mergedMap = LinkedHashMap<String, TrailerAsset>()
        for (raw in candidates) {
            val key = raw.youtubeVideoId?.takeIf { it.isNotBlank() }?.let { "yt_$it" }
                ?: raw.imdbVideoId?.takeIf { it.isNotBlank() }?.let { "imdb_$it" }
                ?: raw.id
            val existing = mergedMap[key]
            if (existing == null) {
                mergedMap[key] = raw
            } else {
                mergedMap[key] = existing.copy(
                    title = if (raw.title.length > existing.title.length) raw.title else existing.title,
                    thumbnailUrl = existing.thumbnailUrl.ifBlank { raw.thumbnailUrl },
                    durationSeconds = if (existing.durationSeconds > 0) existing.durationSeconds else raw.durationSeconds,
                    durationFormatted = existing.durationFormatted.ifBlank { raw.durationFormatted },
                    publishedAt = existing.publishedAt.ifBlank { raw.publishedAt },
                    channelName = existing.channelName.ifBlank { raw.channelName },
                    isOfficial = existing.isOfficial || raw.isOfficial,
                    isVerifiedChannel = existing.isVerifiedChannel || raw.isVerifiedChannel
                )
            }
        }

        val scored = mergedMap.values.map { raw ->
            val hasYt = !raw.youtubeVideoId.isNullOrBlank()
            val lowerTitle = raw.title.lowercase(Locale.ROOT)
            val prodMatch = channelMatchesProductionCompany(raw.channelName, productionCompanies)
            val studioMatch = channelMatchesKnownStudio(raw.channelName)
            val officialResolved = raw.isOfficial || (raw.isVerifiedChannel && (prodMatch || studioMatch))
            var score = 0
            if (prodMatch) score += 100
            if (raw.isVerifiedChannel) score += 60
            if (studioMatch) score += 50
            if (officialResolved) score += 40
            score += when {
                lowerTitle.contains("official trailer") -> 30
                lowerTitle.contains("official teaser") -> 20
                lowerTitle.contains("trailer") -> 10
                lowerTitle.contains("teaser") -> 5
                else -> 0
            }
            if (year4.isNotBlank() && raw.title.contains(year4)) score += 15
            if (listOf("unofficial", "promo", "tv spot", "dialogue", "announcement").any { lowerTitle.contains(it) }) {
                score -= 50
            }
            val updated = raw.copy(isOfficial = officialResolved)
            Triple(if (hasYt) 0 else 1, -score, updated)
        }

        return scored
            .sortedWith(compareBy<Triple<Int, Int, TrailerAsset>> { it.first }.thenBy { it.second })
            .map { it.third }
            .take(6)
    }

    private fun executeHttpGet(
        url: String,
        headers: Map<String, String> = mapOf("User-Agent" to BROWSER_USER_AGENT)
    ): String? {
        return try {
            val builder = Request.Builder().url(url).get()
            headers.forEach { (k, v) -> builder.header(k, v) }
            richHttpClient.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.string()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun mergeRichCastLists(
        primary: List<RichCastMember>,
        secondary: List<RichCastMember>
    ): List<RichCastMember> {
        val merged = mutableListOf<RichCastMember>()
        val seenNames = mutableSetOf<String>()
        val secondaryByNormName = secondary.associateBy { it.name.lowercase(Locale.ROOT).trim() }

        for (member in primary) {
            val norm = member.name.lowercase(Locale.ROOT).trim()
            if (norm.isBlank() || !seenNames.add(norm)) continue
            val tmdbFallback = secondaryByNormName[norm]
            merged.add(
                member.copy(
                    character = member.character.ifBlank { tmdbFallback?.character.orEmpty() },
                    profileUrl = member.profileUrl.ifBlank { tmdbFallback?.profileUrl.orEmpty() }
                )
            )
        }
        for (member in secondary) {
            val norm = member.name.lowercase(Locale.ROOT).trim()
            if (norm.isBlank() || !seenNames.add(norm)) continue
            merged.add(member)
        }
        return merged.take(25)
    }

    private fun mergeRecommendationLists(
        primary: List<GlobalSearchResult>,
        secondary: List<GlobalSearchResult>
    ): List<GlobalSearchResult> {
        val merged = mutableListOf<GlobalSearchResult>()
        val seenKeys = mutableSetOf<String>()
        for (item in (primary + secondary)) {
            val key = "${item.normalizedTitle}_${item.year}"
            if (item.normalizedTitle.isBlank() || !seenKeys.add(key)) continue
            merged.add(item)
            if (merged.size >= 16) break
        }
        return merged
    }

    private fun mapHeightToQualityLabel(height: Int, rawLabel: String): String {
        val lower = rawLabel.lowercase(Locale.ROOT)
        return when {
            height >= 1000 || lower.contains("1080") -> "1080p"
            height >= 700 || lower.contains("720") -> "720p"
            height >= 460 || lower.contains("480") -> "480p"
            height > 0 || lower.contains("360") -> "360p"
            else -> "720p"
        }
    }

    private fun parseIsoDuration(iso: String): String {
        val hours = Regex("(\\d+)H").find(iso)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val mins = Regex("(\\d+)M").find(iso)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val totalMins = (hours * 60) + mins
        return if (totalMins > 0) formatRuntimeMinutes(totalMins) else ""
    }

    private fun formatRuntimeMinutes(totalMins: Int): String {
        if (totalMins <= 0) return ""
        val h = totalMins / 60
        val m = totalMins % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    private fun formatDurationSeconds(totalSecs: Int): String {
        if (totalSecs <= 0) return ""
        val h = totalSecs / 3600
        val m = (totalSecs % 3600) / 60
        val s = totalSecs % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    private fun formatCompactCurrency(amountUsd: Long): String {
        return when {
            amountUsd >= 1_000_000_000L -> String.format(Locale.US, "\$%.2fB", amountUsd / 1_000_000_000.0)
            amountUsd >= 1_000_000L -> String.format(Locale.US, "\$%.0fM", amountUsd / 1_000_000.0)
            amountUsd >= 1_000L -> String.format(Locale.US, "\$%.0fK", amountUsd / 1_000.0)
            else -> "\$$amountUsd"
        }
    }

    private fun parseRuntimeMinutesFromText(raw: String): Int {
        val hours = Regex("(\\d+)\\s*h", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val mins = Regex("(\\d+)\\s*m", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        if (hours > 0 || mins > 0) return hours * 60 + mins
        return Regex("(\\d+)").find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun isoCountryToName(code: String): String {
        val clean = code.trim().uppercase(Locale.ROOT)
        if (clean.length != 2) return clean
        return runCatching {
            Locale("", clean).getDisplayCountry(Locale.ENGLISH).takeIf { it.isNotBlank() } ?: clean
        }.getOrDefault(clean)
    }

    private fun formatVoteCount(count: Long): String = when {
        count >= 1_000_000L -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
        count >= 1_000L -> "${count / 1_000L}K"
        else -> count.toString()
    }

    private fun extractJsonLdPersonNames(any: Any?): List<String> {
        val out = mutableListOf<String>()
        when (any) {
            is JSONObject -> {
                val type = any.optString("@type", "")
                if (type.equals("Person", ignoreCase = true) || type.isBlank()) {
                    any.optString("name", "").trim().takeIf { it.isNotBlank() }?.let {
                        out.add(decodeHtmlEntities(it))
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until any.length()) {
                    out.addAll(extractJsonLdPersonNames(any.opt(i)))
                }
            }
        }
        return out.distinct()
    }

    private fun extractTmdbMovieCert(releaseDatesObj: JSONObject?): String {
        val results = releaseDatesObj?.optJSONArray("results") ?: return ""
        for (preferredCountry in listOf("US", "IN")) {
            for (i in 0 until results.length()) {
                val entry = results.optJSONObject(i) ?: continue
                if (!entry.optString("iso_3166_1", "").equals(preferredCountry, ignoreCase = true)) continue
                val dates = entry.optJSONArray("release_dates") ?: continue
                for (j in 0 until dates.length()) {
                    val cert = dates.optJSONObject(j)?.optString("certification", "")?.trim().orEmpty()
                    if (cert.isNotBlank()) return cert
                }
            }
        }
        return ""
    }

    private fun extractTmdbSeriesCert(contentRatingsObj: JSONObject?): String {
        val results = contentRatingsObj?.optJSONArray("results") ?: return ""
        for (preferredCountry in listOf("US", "IN")) {
            for (i in 0 until results.length()) {
                val entry = results.optJSONObject(i) ?: continue
                if (!entry.optString("iso_3166_1", "").equals(preferredCountry, ignoreCase = true)) continue
                val rating = entry.optString("rating", "").trim()
                if (rating.isNotBlank()) return rating
            }
        }
        return ""
    }

    private fun decodeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        return input
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&#x27;", "'")
    }

    private val TMDB_RICH_GENRE_NAMES = mapOf(
        28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy",
        80 to "Crime", 99 to "Documentary", 18 to "Drama", 10751 to "Family",
        14 to "Fantasy", 36 to "History", 27 to "Horror", 10402 to "Music",
        9648 to "Mystery", 10749 to "Romance", 878 to "Sci-Fi", 10770 to "TV Movie",
        53 to "Thriller", 10752 to "War", 37 to "Western",
        10759 to "Action & Adventure", 10762 to "Kids", 10763 to "News",
        10764 to "Reality", 10765 to "Sci-Fi & Fantasy", 10766 to "Soap",
        10767 to "Talk", 10768 to "War & Politics"
    )
}

typealias RichCastMember = OnlineMetadataResolver.RichCastMember
typealias RichCrewMember = OnlineMetadataResolver.RichCrewMember
typealias RichMediaPhoto = OnlineMetadataResolver.RichMediaPhoto
typealias RichUserReview = OnlineMetadataResolver.RichUserReview
typealias TrailerStreamOption = OnlineMetadataResolver.TrailerStreamOption
typealias TrailerAsset = OnlineMetadataResolver.TrailerAsset
typealias RichTitleDetail = OnlineMetadataResolver.RichTitleDetail
