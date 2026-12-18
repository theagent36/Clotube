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
import com.clotube.app.data.WatchlistManager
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
    // ENGINE 3: TMDB SEARCH API (Keyed, Comprehensive Global)
    // ========================================================

    private const val TMDB_API_KEY = "84148a68b492c79f33269f8323e0702e"

    private fun fetchFromTmdb(query: String, targetYear: String?): MovieMetadata? {
        var connection: HttpURLConnection? = null
        try {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val yearParam = if (!targetYear.isNullOrBlank()) "&year=$targetYear" else ""
            val endpoint = "https://api.themoviedb.org/3/search/movie?api_key=$TMDB_API_KEY&query=$encoded$yearParam&include_adult=false&language=en-US&page=1"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) Clotube/3.7")
            }

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val responseText = connection.inputStream.bufferedReader().use { it.readText() }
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
            }
        } catch (e: Exception) {
            logE(TAG, "TMDB lookup failed for '$query': ${e.message}")
        } finally {
            connection?.disconnect()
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
        val userAgent: String? = null
    ) {
        fun toJsonObject(): JSONObject = JSONObject().apply {
            put("qualityLabel", qualityLabel)
            put("url", url)
            put("isHls", isHls)
            put("userAgent", userAgent ?: "")
        }

        companion object {
            fun fromJsonObject(json: JSONObject): TrailerStreamOption? {
                val url = json.optString("url", "").trim()
                if (url.isBlank()) return null
                return TrailerStreamOption(
                    qualityLabel = json.optString("qualityLabel", "Auto"),
                    url = url,
                    isHls = json.optBoolean("isHls", false),
                    userAgent = json.optString("userAgent", "").takeIf { it.isNotBlank() }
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
        val captionUrl: String? = null
    ) {
        fun toJsonObject(): JSONObject = JSONObject().apply {
            put("id", id)
            put("title", title)
            put("thumbnailUrl", thumbnailUrl)
            put("durationSeconds", durationSeconds)
            put("youtubeVideoId", youtubeVideoId ?: "")
            put("imdbVideoId", imdbVideoId ?: "")
            put("captionUrl", captionUrl ?: "")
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
                return TrailerAsset(
                    id = id.ifBlank { title },
                    title = title.ifBlank { "Trailer" },
                    thumbnailUrl = json.optString("thumbnailUrl", ""),
                    durationSeconds = json.optInt("durationSeconds", 0),
                    streams = streamList,
                    youtubeVideoId = json.optString("youtubeVideoId", "").takeIf { it.isNotBlank() },
                    imdbVideoId = json.optString("imdbVideoId", "").takeIf { it.isNotBlank() },
                    captionUrl = json.optString("captionUrl", "").takeIf { it.isNotBlank() }
                )
            }
        }
    }

    @Keep
    @Immutable
    data class WebVttCue(
        val startMs: Long,
        val endMs: Long,
        val text: String
    )

    @Keep
    @Immutable
    data class RichTitleDetail(
        val canonicalId: String,
        val title: String,
        val originalTitle: String = "",
        val mediaType: WatchlistMediaType = WatchlistMediaType.MOVIE,
        val year: String = "",
        val releaseDate: String = "",
        val contentRating: String = "",
        val runtimeFormatted: String = "",
        val imdbId: String = "",
        val tmdbId: Int? = null,
        val tmdbCollectionId: Int? = null,
        val tmdbCollectionName: String = "",
        val imdbRating: String = "",
        val imdbVoteCount: String = "",
        val tmdbRating: String = "",
        val genres: List<String> = emptyList(),
        val overview: String = "",
        val tagline: String = "",
        val directorOrCreator: String = "",
        val posterUrl: String = "",
        val backdropUrl: String = "",
        val cast: List<RichCastMember> = emptyList(),
        val moreLikeThis: List<GlobalSearchResult> = emptyList(),
        val trailers: List<TrailerAsset> = emptyList(),
        val fetchedAtMs: Long = System.currentTimeMillis()
    ) {
        fun toJsonObject(): JSONObject = JSONObject().apply {
            put("canonicalId", canonicalId)
            put("title", title)
            put("originalTitle", originalTitle)
            put("mediaType", mediaType.name)
            put("year", year)
            put("releaseDate", releaseDate)
            put("contentRating", contentRating)
            put("runtimeFormatted", runtimeFormatted)
            put("imdbId", imdbId)
            if (tmdbId != null) put("tmdbId", tmdbId) else put("tmdbId", JSONObject.NULL)
            if (tmdbCollectionId != null) put("tmdbCollectionId", tmdbCollectionId) else put("tmdbCollectionId", JSONObject.NULL)
            put("tmdbCollectionName", tmdbCollectionName)
            put("imdbRating", imdbRating)
            put("imdbVoteCount", imdbVoteCount)
            put("tmdbRating", tmdbRating)
            put("genres", JSONArray(genres))
            put("overview", overview)
            put("tagline", tagline)
            put("directorOrCreator", directorOrCreator)
            put("posterUrl", posterUrl)
            put("backdropUrl", backdropUrl)
            put("cast", JSONArray().apply { cast.forEach { put(it.toJsonObject()) } })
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
            fun fromJsonObject(json: JSONObject): RichTitleDetail? {
                val canonicalId = json.optString("canonicalId", "").trim()
                val title = json.optString("title", "").trim()
                if (canonicalId.isBlank() || title.isBlank()) return null

                val mediaType = if (json.optString("mediaType", "MOVIE") == WatchlistMediaType.SERIES.name) {
                    WatchlistMediaType.SERIES
                } else {
                    WatchlistMediaType.MOVIE
                }

                val genres = mutableListOf<String>()
                json.optJSONArray("genres")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optString(i, "").trim().takeIf { it.isNotBlank() }?.let { genres.add(it) }
                    }
                }

                val cast = mutableListOf<RichCastMember>()
                json.optJSONArray("cast")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { RichCastMember.fromJsonObject(it) }?.let { cast.add(it) }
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
                    originalTitle = json.optString("originalTitle", ""),
                    mediaType = mediaType,
                    year = json.optString("year", ""),
                    releaseDate = json.optString("releaseDate", ""),
                    contentRating = json.optString("contentRating", ""),
                    runtimeFormatted = json.optString("runtimeFormatted", ""),
                    imdbId = json.optString("imdbId", ""),
                    tmdbId = tmdbIdVal,
                    tmdbCollectionId = colIdVal,
                    tmdbCollectionName = json.optString("tmdbCollectionName", ""),
                    imdbRating = json.optString("imdbRating", ""),
                    imdbVoteCount = json.optString("imdbVoteCount", ""),
                    tmdbRating = json.optString("tmdbRating", ""),
                    genres = genres,
                    overview = json.optString("overview", ""),
                    tagline = json.optString("tagline", ""),
                    directorOrCreator = json.optString("directorOrCreator", ""),
                    posterUrl = json.optString("posterUrl", "").takeUnless { isDriveVideoFrameUrl(it) }.orEmpty(),
                    backdropUrl = json.optString("backdropUrl", "").takeUnless { isDriveVideoFrameUrl(it) }.orEmpty(),
                    cast = cast,
                    moreLikeThis = recs,
                    trailers = trailers,
                    fetchedAtMs = json.optLong("fetchedAtMs", System.currentTimeMillis())
                )
            }
        }
    }

    private const val RICH_DETAIL_TTL_MS = 7L * 24 * 60 * 60 * 1000L
    private const val VISITOR_DATA_TTL_MS = 30L * 60 * 1000L
    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    @Volatile
    private var cachedVisitorData: String = ""

    @Volatile
    private var cachedVisitorFetchedAtMs: Long = 0L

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

    private val streamProbeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(2500, TimeUnit.MILLISECONDS)
            .readTimeout(2500, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .build()
    }

    private data class PartialRichDetail(
        val title: String = "",
        val originalTitle: String = "",
        val year: String = "",
        val releaseDate: String = "",
        val contentRating: String = "",
        val runtimeFormatted: String = "",
        val imdbId: String = "",
        val tmdbId: Int? = null,
        val tmdbCollectionId: Int? = null,
        val tmdbCollectionName: String = "",
        val imdbRating: String = "",
        val imdbVoteCount: String = "",
        val tmdbRating: String = "",
        val genres: List<String> = emptyList(),
        val overview: String = "",
        val tagline: String = "",
        val directorOrCreator: String = "",
        val posterUrl: String = "",
        val backdropUrl: String = "",
        val cast: List<RichCastMember> = emptyList(),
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

        val previousCached: RichTitleDetail? = if (!forceRefresh) {
            MetadataDiskCache.getRichTitleDetail(context, cacheKey)
        } else null

        if (previousCached != null) {
            val age = System.currentTimeMillis() - previousCached.fetchedAtMs
            if (previousCached.trailers.isNotEmpty() && age < RICH_DETAIL_TTL_MS) {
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

        val resolvedImdbId = normalizedImdbHint.ifBlank {
            withTimeoutOrNull(3000L) {
                resolveImdbIdFromSuggestion(searchTitle, mediaType, effectiveYearHint)
            }.orEmpty()
        }

        val (imdbPartial, tmdbPartial) = coroutineScope {
            val imdbDeferred = async {
                if (resolvedImdbId.isNotBlank()) {
                    withTimeoutOrNull(4500L) {
                        resolveImdbPageDetail(resolvedImdbId, searchTitle, mediaType)
                    }
                } else null
            }
            val tmdbDeferred = async {
                withTimeoutOrNull(4500L) {
                    resolveTmdbRichDetail(
                        title = searchTitle,
                        mediaType = mediaType,
                        resolvedImdbId = resolvedImdbId,
                        tmdbIdHint = tmdbIdHint,
                        yearHint = effectiveYearHint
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
            (imdbPartial?.releaseDate.isNullOrBlank() && tmdbPartial?.releaseDate.isNullOrBlank())

        val cinemetaAndItunesFallback = if (needsFallback) {
            withTimeoutOrNull(3500L) {
                resolveCinemetaAndItunesFallback(
                    imdbId = finalImdbId,
                    title = searchTitle,
                    mediaType = mediaType,
                    yearHint = effectiveYearHint
                )
            }
        } else null

        val mergedCast = mergeRichCastLists(
            primary = imdbPartial?.cast.orEmpty(),
            secondary = tmdbPartial?.cast.orEmpty()
        )
        val mergedRecommendations = mergeRecommendationLists(
            primary = imdbPartial?.moreLikeThis.orEmpty(),
            secondary = tmdbPartial?.moreLikeThis.orEmpty()
        )

        var rawTrailers = (
            tmdbPartial?.trailers.orEmpty() +
                imdbPartial?.trailers.orEmpty() +
                cinemetaAndItunesFallback?.trailers.orEmpty()
            )
            .distinctBy { it.youtubeVideoId ?: it.imdbVideoId ?: it.id }
            .take(4)

        if (rawTrailers.isEmpty()) {
            val ytDiscovered = withTimeoutOrNull(3500L) {
                discoverYouTubeTrailerFallback(
                    title = searchTitle,
                    yearHint = effectiveYearHint,
                    mediaType = mediaType
                )
            }.orEmpty()
            if (ytDiscovered.isNotEmpty()) {
                rawTrailers = ytDiscovered.take(4)
            }
        }

        val resolvedTrailers = if (rawTrailers.isNotEmpty()) {
            val lead = rawTrailers.first()
            val resolvedLead = if (lead.streams.isNotEmpty() || lead.youtubeVideoId.isNullOrBlank()) {
                lead
            } else {
                withTimeoutOrNull(5500L) {
                    resolveTrailerPlayableStreams(lead)
                } ?: lead
            }
            listOf(resolvedLead) + rawTrailers.drop(1)
        } else {
            emptyList()
        }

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

        val mergedCastFinal = mergedCast.ifEmpty { previousCached?.cast.orEmpty() }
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

        val detail = RichTitleDetail(
            canonicalId = canonicalId,
            title = listOf(
                tmdbPartial?.title.orEmpty(),
                imdbPartial?.title.orEmpty(),
                cinemetaAndItunesFallback?.title.orEmpty(),
                previousCached?.title.orEmpty(),
                searchTitle
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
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
            contentRating = listOf(
                imdbPartial?.contentRating.orEmpty(),
                tmdbPartial?.contentRating.orEmpty(),
                previousCached?.contentRating.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            runtimeFormatted = listOf(
                imdbPartial?.runtimeFormatted.orEmpty(),
                tmdbPartial?.runtimeFormatted.orEmpty(),
                previousCached?.runtimeFormatted.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            imdbId = finalImdbId.ifBlank { previousCached?.imdbId.orEmpty() },
            tmdbId = tmdbPartial?.tmdbId ?: tmdbIdHint ?: previousCached?.tmdbId,
            tmdbCollectionId = tmdbPartial?.tmdbCollectionId ?: previousCached?.tmdbCollectionId,
            tmdbCollectionName = tmdbPartial?.tmdbCollectionName.orEmpty()
                .ifBlank { previousCached?.tmdbCollectionName.orEmpty() },
            imdbRating = listOf(
                imdbPartial?.imdbRating.orEmpty(),
                cinemetaAndItunesFallback?.imdbRating.orEmpty(),
                previousCached?.imdbRating.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            imdbVoteCount = imdbPartial?.imdbVoteCount.orEmpty()
                .ifBlank { previousCached?.imdbVoteCount.orEmpty() },
            tmdbRating = tmdbPartial?.tmdbRating.orEmpty()
                .ifBlank { previousCached?.tmdbRating.orEmpty() },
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
                previousCached?.directorOrCreator.orEmpty()
            ).firstOrNull { it.isNotBlank() }.orEmpty(),
            posterUrl = mergedFinalPoster,
            backdropUrl = mergedFinalBackdrop,
            cast = mergedCastFinal,
            moreLikeThis = mergedRecsFinal,
            trailers = resolvedTrailers,
            fetchedAtMs = System.currentTimeMillis()
        )

        MetadataDiskCache.putRichTitleDetail(context, cacheKey, detail)
        detail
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
        mediaType: WatchlistMediaType
    ): PartialRichDetail? {
        val html = executeHttpGet(
            url = "https://www.imdb.com/title/$imdbId/",
            headers = mapOf(
                "User-Agent" to BROWSER_USER_AGENT,
                "Accept-Language" to "en-US,en;q=0.9",
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
            )
        ) ?: return null

        var title = ""
        var originalTitle = ""
        var year = ""
        var releaseDate = ""
        var contentRating = ""
        var runtimeFormatted = ""
        var imdbRating = ""
        var imdbVoteCount = ""
        val genres = mutableListOf<String>()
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
                    val rv = agg.optDouble("ratingValue", 0.0)
                    if (rv > 0.0) imdbRating = String.format(Locale.US, "%.1f", rv)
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
                    runtimeFormatted = formatRuntimeMinutes(mins)
                }
                above?.optJSONObject("ratingsSummary")?.let { rs ->
                    val rating = rs.optDouble("aggregateRating", 0.0)
                    if (rating > 0.0) imdbRating = String.format(Locale.US, "%.1f", rating)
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
                        val playbackArr = node.optJSONArray("playbackURLs")
                        val streams = mutableListOf<TrailerStreamOption>()
                        if (playbackArr != null) {
                            for (p in 0 until playbackArr.length()) {
                                val pObj = playbackArr.optJSONObject(p) ?: continue
                                val pUrl = pObj.optString("url", "").trim()
                                if (!pUrl.startsWith("http")) continue
                                val mime = pObj.optString("videoMimeType", "").uppercase(Locale.ROOT)
                                val display = pObj.optJSONObject("displayName")?.optString("value", "").orEmpty()
                                val isHls = mime.contains("M3U8") || pUrl.contains(".m3u8", ignoreCase = true)
                                val label = when {
                                    display.contains("1080") -> "1080p"
                                    display.contains("720") -> "720p"
                                    display.contains("480") -> "480p"
                                    display.contains("360") -> "360p"
                                    display.contains("HD", ignoreCase = true) -> "720p"
                                    display.contains("SD", ignoreCase = true) -> "480p"
                                    isHls -> "Auto"
                                    else -> "720p"
                                }
                                if (streams.none { it.url == pUrl }) {
                                    streams.add(TrailerStreamOption(qualityLabel = label, url = pUrl, isHls = isHls))
                                }
                            }
                        }
                        var captionUrl: String? = null
                        val timedTexts = node.optJSONArray("timedTextTracks")
                        if (timedTexts != null) {
                            for (t in 0 until timedTexts.length()) {
                                val tObj = timedTexts.optJSONObject(t) ?: continue
                                val cUrl = tObj.optString("url", "").trim()
                                if (cUrl.startsWith("http")) {
                                    captionUrl = cUrl
                                    break
                                }
                            }
                        }
                        val validImdbVid = vidId.takeIf { it.startsWith("vi") }
                        if (streams.isNotEmpty() || validImdbVid != null) {
                            trailerList.add(
                                TrailerAsset(
                                    id = vidId,
                                    title = decodeHtmlEntities(vidName),
                                    thumbnailUrl = thumb.ifBlank { posterUrl },
                                    durationSeconds = durSecs,
                                    streams = sortTrailerStreams(streams),
                                    youtubeVideoId = null,
                                    imdbVideoId = validImdbVid,
                                    captionUrl = captionUrl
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
            contentRating = contentRating,
            runtimeFormatted = runtimeFormatted,
            imdbId = imdbId,
            imdbRating = imdbRating,
            imdbVoteCount = imdbVoteCount,
            genres = genres,
            overview = overview,
            directorOrCreator = directorOrCreator,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            cast = castList,
            moreLikeThis = recList,
            trailers = trailerList
        )
    }

    private fun resolveTmdbRichDetail(
        title: String,
        mediaType: WatchlistMediaType,
        resolvedImdbId: String,
        tmdbIdHint: Int?,
        yearHint: String
    ): PartialRichDetail? {
        return try {
            val isSeries = mediaType == WatchlistMediaType.SERIES
            var resolvedTmdbId = tmdbIdHint

            if (resolvedTmdbId == null && resolvedImdbId.startsWith("tt")) {
                val findBody = executeHttpGet(
                    "https://api.themoviedb.org/3/find/$resolvedImdbId?api_key=$TMDB_API_KEY&external_source=imdb_id"
                )
                if (!findBody.isNullOrBlank()) {
                    val findJson = JSONObject(findBody)
                    val arr = findJson.optJSONArray(if (isSeries) "tv_results" else "movie_results")
                    if (arr != null && arr.length() > 0) {
                        resolvedTmdbId = arr.optJSONObject(0)?.optInt("id", 0)?.takeIf { it > 0 }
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
                    val searchBody = executeHttpGet(
                        "https://api.themoviedb.org/3/search/$path?api_key=$TMDB_API_KEY&query=$encoded$yearParam&include_adult=false"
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
            val detailUrl = if (isSeries) {
                "https://api.themoviedb.org/3/tv/$tmdbId?api_key=$TMDB_API_KEY&append_to_response=credits,content_ratings,videos,recommendations,external_ids"
            } else {
                "https://api.themoviedb.org/3/movie/$tmdbId?api_key=$TMDB_API_KEY&append_to_response=credits,release_dates,videos,recommendations"
            }
            val detailBody = executeHttpGet(detailUrl) ?: return null
            val json = JSONObject(detailBody)

            val resolvedTitle = json.optString(if (isSeries) "name" else "title", title).trim()
            val resolvedOriginal = json.optString(if (isSeries) "original_name" else "original_title", "").trim()
            val releaseDate = json.optString(if (isSeries) "first_air_date" else "release_date", "").trim()
            val year = if (releaseDate.length >= 4) releaseDate.take(4) else yearHint
            val imdbFromTmdb = json.optString("imdb_id", "").trim()
                .ifBlank { json.optJSONObject("external_ids")?.optString("imdb_id", "").orEmpty().trim() }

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
            json.optJSONArray("genres")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.optString("name", "")?.trim()?.takeIf { it.isNotBlank() }?.let { genres.add(it) }
                }
            }

            val voteAvg = json.optDouble("vote_average", 0.0)
            val tmdbRating = if (voteAvg > 0.0) String.format(Locale.US, "%.1f", voteAvg) else ""
            val posterPath = json.optString("poster_path", "").trim()
            val backdropPath = json.optString("backdrop_path", "").trim()
            val posterUrl = if (posterPath.startsWith("/")) "https://image.tmdb.org/t/p/w500$posterPath" else ""
            val backdropUrl = if (backdropPath.startsWith("/")) "https://image.tmdb.org/t/p/w1280$backdropPath" else ""

            val castList = mutableListOf<RichCastMember>()
            val credits = json.optJSONObject("credits")
            credits?.optJSONArray("cast")?.let { castArr ->
                for (i in 0 until minOf(castArr.length(), 15)) {
                    val c = castArr.optJSONObject(i) ?: continue
                    val actorName = c.optString("name", "").trim()
                    if (actorName.isBlank()) continue
                    val pPath = c.optString("profile_path", "").trim()
                    castList.add(
                        RichCastMember(
                            id = "tmdb_person_${c.optInt("id", i)}",
                            name = actorName,
                            character = c.optString("character", "").trim(),
                            profileUrl = if (pPath.startsWith("/")) "https://image.tmdb.org/t/p/w185$pPath" else ""
                        )
                    )
                }
            }

            var directorOrCreator = ""
            if (isSeries) {
                json.optJSONArray("created_by")?.let { createdBy ->
                    val names = mutableListOf<String>()
                    for (i in 0 until minOf(createdBy.length(), 3)) {
                        createdBy.optJSONObject(i)?.optString("name", "")?.trim()?.takeIf { it.isNotBlank() }?.let { names.add(it) }
                    }
                    directorOrCreator = names.joinToString(", ")
                }
            } else {
                credits?.optJSONArray("crew")?.let { crewArr ->
                    val dirs = mutableListOf<String>()
                    for (i in 0 until crewArr.length()) {
                        val crew = crewArr.optJSONObject(i) ?: continue
                        if (crew.optString("job", "").equals("Director", ignoreCase = true)) {
                            crew.optString("name", "").trim().takeIf { it.isNotBlank() }?.let { dirs.add(it) }
                        }
                    }
                    directorOrCreator = dirs.distinct().take(3).joinToString(", ")
                }
            }

            val recList = mutableListOf<GlobalSearchResult>()
            json.optJSONObject("recommendations")?.optJSONArray("results")?.let { recArr ->
                for (i in 0 until minOf(recArr.length(), 12)) {
                    val r = recArr.optJSONObject(i) ?: continue
                    val rId = r.optInt("id", 0)
                    val rTitle = r.optString(if (isSeries) "name" else "title", "").trim()
                    if (rId <= 0 || rTitle.isBlank()) continue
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
                            normalizedTitle = WatchlistManager.normalizeTitle(rTitle),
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

            val trailers = mutableListOf<TrailerAsset>()
            json.optJSONObject("videos")?.optJSONArray("results")?.let { vArr ->
                val rawVideos = mutableListOf<Pair<Int, TrailerAsset>>()
                for (i in 0 until vArr.length()) {
                    val v = vArr.optJSONObject(i) ?: continue
                    if (!v.optString("site", "").equals("YouTube", ignoreCase = true)) continue
                    val key = v.optString("key", "").trim()
                    if (key.isBlank()) continue
                    val vType = v.optString("type", "")
                    val priority = when {
                        vType.equals("Trailer", ignoreCase = true) -> 0
                        vType.equals("Teaser", ignoreCase = true) -> 1
                        else -> 2
                    }
                    val vName = v.optString("name", "").trim().ifBlank { "Trailer" }
                    rawVideos.add(
                        priority to TrailerAsset(
                            id = "yt_$key",
                            title = vName,
                            thumbnailUrl = "https://i.ytimg.com/vi/$key/hqdefault.jpg",
                            youtubeVideoId = key
                        )
                    )
                }
                trailers.addAll(
                    rawVideos.sortedBy { it.first }
                        .map { it.second }
                        .distinctBy { it.youtubeVideoId }
                        .take(4)
                )
            }

            PartialRichDetail(
                title = resolvedTitle,
                originalTitle = resolvedOriginal,
                year = year,
                releaseDate = releaseDate,
                contentRating = certification,
                runtimeFormatted = runtimeFormatted,
                imdbId = imdbFromTmdb,
                tmdbId = tmdbId,
                tmdbCollectionId = collectionId,
                tmdbCollectionName = collectionName,
                tmdbRating = tmdbRating,
                genres = genres,
                overview = json.optString("overview", "").trim(),
                tagline = json.optString("tagline", "").trim(),
                directorOrCreator = directorOrCreator,
                posterUrl = posterUrl,
                backdropUrl = backdropUrl,
                cast = castList,
                moreLikeThis = recList,
                trailers = trailers
            )
        } catch (_: Exception) {
            null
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
                    imdbRating = meta.optString("imdbRating", "").trim()
                    posterUrl = meta.optString("poster", "").trim().takeIf { it.startsWith("http") && !isDriveVideoFrameUrl(it) }.orEmpty()
                    backdropUrl = meta.optString("background", "").trim().takeIf { it.startsWith("http") && !isDriveVideoFrameUrl(it) }.orEmpty()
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

        if (resolvedTitle.isBlank() && overview.isBlank() && posterUrl.isBlank() && releaseDate.isBlank() && trailers.isEmpty()) {
            return null
        }
        return PartialRichDetail(
            title = resolvedTitle,
            year = year,
            releaseDate = releaseDate,
            imdbRating = imdbRating,
            genres = genres,
            overview = overview,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            trailers = trailers
        )
    }

    private fun discoverYouTubeTrailerFallback(
        title: String,
        yearHint: String,
        mediaType: WatchlistMediaType
    ): List<TrailerAsset> {
        val clean = title.trim()
        if (clean.isBlank()) return emptyList()
        val typeHint = if (mediaType == WatchlistMediaType.SERIES) "series" else "movie"
        val queryStr = listOf(clean, yearHint.trim(), typeHint, "official trailer")
            .filter { it.isNotBlank() }
            .joinToString(" ")
        return try {
            val encoded = URLEncoder.encode(queryStr, "UTF-8")
            val html = executeHttpGet(
                url = "https://www.youtube.com/results?search_query=$encoded",
                headers = mapOf(
                    "User-Agent" to BROWSER_USER_AGENT,
                    "Accept-Language" to "en-US,en;q=0.9"
                )
            ) ?: return emptyList()

            val titleTokens = WatchlistManager.normalizeTitle(clean)
                .split(" ")
                .filter { it.length >= 2 }
                .toSet()

            val pattern = Regex(""""videoRenderer":\{"videoId":"([a-zA-Z0-9_-]{11})".*?"title":\{"runs":\[\{"text":"([^"]{1,160})"""")
            val found = mutableListOf<TrailerAsset>()
            val seenIds = mutableSetOf<String>()

            for (match in pattern.findAll(html)) {
                val vidId = match.groupValues[1]
                val rawTitle = decodeHtmlEntities(match.groupValues[2].replace("\\\"", "\"")).trim()
                if (!seenIds.add(vidId)) continue
                val normCand = WatchlistManager.normalizeTitle(rawTitle)
                val matchesTitle = titleTokens.isEmpty() || titleTokens.any { normCand.contains(it) }
                val lowerCand = rawTitle.lowercase(Locale.ROOT)
                val looksLikeTrailer = lowerCand.contains("trailer") ||
                    lowerCand.contains("teaser") ||
                    lowerCand.contains("glimpse") ||
                    lowerCand.contains("preview")
                if (matchesTitle && (looksLikeTrailer || found.isEmpty())) {
                    found.add(
                        TrailerAsset(
                            id = "yt_$vidId",
                            title = rawTitle,
                            thumbnailUrl = "https://i.ytimg.com/vi/$vidId/hqdefault.jpg",
                            youtubeVideoId = vidId
                        )
                    )
                    if (found.size >= 3) break
                }
            }
            found
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun getOrFetchYouTubeVisitorData(videoId: String): String {
        val now = System.currentTimeMillis()
        if (cachedVisitorData.isNotBlank() && (now - cachedVisitorFetchedAtMs) < VISITOR_DATA_TTL_MS) {
            return cachedVisitorData
        }
        val visitorRegex = Regex(""""visitorData"\s*:\s*"([^"]+)"""")
        val endpoints = listOf(
            "https://www.youtube.com/sw.js_data",
            "https://www.youtube.com/embed/$videoId"
        )
        for (endpoint in endpoints) {
            try {
                val rawBody = executeHttpGet(
                    url = endpoint,
                    headers = mapOf(
                        "User-Agent" to BROWSER_USER_AGENT,
                        "Accept-Language" to "en-US,en;q=0.9"
                    )
                ) ?: continue
                val body = rawBody.trimStart().let { trimmed ->
                    if (trimmed.startsWith(")]}'")) {
                        trimmed.removePrefix(")]}'").trimStart('\r', '\n', ' ')
                    } else trimmed
                }
                val found = visitorRegex.find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                if (found.isNotBlank()) {
                    cachedVisitorData = found
                    cachedVisitorFetchedAtMs = System.currentTimeMillis()
                    return found
                }
            } catch (_: Exception) {
            }
        }
        return cachedVisitorData
    }

    suspend fun resolveStreamsForTrailer(trailer: TrailerAsset): TrailerAsset =
        resolveTrailerPlayableStreams(trailer)

    /**
     * Resolves playable HTTP direct MP4/HLS streams & WebVTT caption URLs for a YouTube trailer
     * strictly via HTTP/HTTPS APIs (InnerTube mobile/VR clients first + Piped + Invidious mirrors).
     * Never discards the [TrailerAsset] when streams are empty so callers can fall back cleanly.
     */
    suspend fun resolveTrailerPlayableStreams(trailer: TrailerAsset): TrailerAsset = withContext(Dispatchers.IO) {
        val videoId = trailer.youtubeVideoId?.trim().orEmpty()
        if (videoId.isBlank()) return@withContext trailer

        val candidateStreams = mutableListOf<TrailerStreamOption>()
        var captionUrl = trailer.captionUrl
        val visitorData = getOrFetchYouTubeVisitorData(videoId)

        // Client A: YouTube InnerTube /youtubei/v1/player using mobile app clients first (IOS + ANDROID_VR)
        data class InnerTubeClientSpec(
            val clientName: String,
            val clientHeaderId: String,
            val clientVersion: String,
            val userAgent: String,
            val ctxJson: String
        )

        val visitorField = if (visitorData.isNotBlank()) ""","visitorData":"$visitorData"""" else ""
        val innerTubeClients = listOf(
            InnerTubeClientSpec(
                clientName = "IOS",
                clientHeaderId = "5",
                clientVersion = "20.10.4",
                userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3 like Mac OS X)",
                ctxJson = """{"clientName":"IOS","clientVersion":"20.10.4","deviceMake":"Apple","deviceModel":"iPhone16,2","osName":"iPhone","osVersion":"18.3","hl":"en","gl":"US"$visitorField}"""
            ),
            InnerTubeClientSpec(
                clientName = "ANDROID_VR",
                clientHeaderId = "28",
                clientVersion = "1.60.19",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; Quest 3 Build/SQ3A.220605.009.A1)",
                ctxJson = """{"clientName":"ANDROID_VR","clientVersion":"1.60.19","deviceMake":"Oculus","deviceModel":"Quest 3","osName":"Android","osVersion":"12L","hl":"en","gl":"US"$visitorField}"""
            )
        )

        for (spec in innerTubeClients) {
            if (candidateStreams.any { !it.isHls }) break
            try {
                val payload = """{"context":{"client":${spec.ctxJson}},"videoId":"$videoId","racyCheckOk":true,"contentCheckOk":true}"""
                val reqBuilder = Request.Builder()
                    .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .header("User-Agent", spec.userAgent)
                    .header("X-YouTube-Client-Name", spec.clientHeaderId)
                    .header("X-YouTube-Client-Version", spec.clientVersion)
                    .header("Origin", "https://www.youtube.com")
                    .header("Referer", "https://www.youtube.com/")
                if (visitorData.isNotBlank()) {
                    reqBuilder.header("X-Goog-Visitor-Id", visitorData)
                }
                richHttpClient.newCall(reqBuilder.build()).execute().use { response ->
                    if (response.isSuccessful) {
                        val bodyStr = response.body?.string().orEmpty()
                        if (bodyStr.isNotBlank()) {
                            val json = JSONObject(bodyStr)
                            val streaming = json.optJSONObject("streamingData")
                            if (streaming != null) {
                                val hlsUrl = streaming.optString("hlsManifestUrl", "").trim()
                                if (hlsUrl.startsWith("http") && candidateStreams.none { it.url == hlsUrl }) {
                                    candidateStreams.add(
                                        TrailerStreamOption(
                                            qualityLabel = "Auto",
                                            url = hlsUrl,
                                            isHls = true,
                                            userAgent = spec.userAgent
                                        )
                                    )
                                }
                                streaming.optJSONArray("formats")?.let { formats ->
                                    for (i in 0 until formats.length()) {
                                        val fmt = formats.optJSONObject(i) ?: continue
                                        if (fmt.has("signatureCipher") || fmt.has("cipher")) continue
                                        val directUrl = fmt.optString("url", "").trim()
                                        if (!directUrl.startsWith("http")) continue
                                        val mime = fmt.optString("mimeType", "").lowercase(Locale.ROOT)
                                        if (!mime.startsWith("video/mp4")) continue
                                        val qLabel = mapHeightToQualityLabel(
                                            height = fmt.optInt("height", 0),
                                            rawLabel = fmt.optString("qualityLabel", "")
                                        )
                                        if (candidateStreams.none { it.url == directUrl }) {
                                            candidateStreams.add(
                                                TrailerStreamOption(
                                                    qualityLabel = qLabel,
                                                    url = directUrl,
                                                    isHls = false,
                                                    userAgent = spec.userAgent
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                            if (captionUrl.isNullOrBlank()) {
                                val tracks = json.optJSONObject("captions")
                                    ?.optJSONObject("playerCaptionsTracklistRenderer")
                                    ?.optJSONArray("captionTracks")
                                if (tracks != null && tracks.length() > 0) {
                                    var selectedTrack = tracks.optJSONObject(0)
                                    for (t in 0 until tracks.length()) {
                                        val tr = tracks.optJSONObject(t) ?: continue
                                        if (tr.optString("languageCode", "").startsWith("en", ignoreCase = true)) {
                                            selectedTrack = tr
                                            break
                                        }
                                    }
                                    val base = selectedTrack?.optString("baseUrl", "")?.trim().orEmpty()
                                    if (base.startsWith("http")) {
                                        captionUrl = if (base.contains("fmt=")) base else "$base&fmt=vtt"
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        // Client B: Concurrent multi-mirror Piped & Invidious HTTP Fallback
        if (candidateStreams.isEmpty()) {
            val pipedMirrors = listOf(
                "https://api.piped.private.coffee/streams/$videoId",
                "https://pipedapi.adminforge.de/streams/$videoId",
                "https://pipedapi.kavin.rocks/streams/$videoId"
            )
            val invidiousMirrors = listOf(
                "https://inv.nadeko.net",
                "https://invidious.nerdvpn.de"
            )

            coroutineScope {
                val pipedJobs = pipedMirrors.map { mirrorUrl ->
                    async {
                        val foundStreams = mutableListOf<TrailerStreamOption>()
                        var foundCaption: String? = null
                        try {
                            val pipedBody = executeHttpGet(mirrorUrl)
                            if (!pipedBody.isNullOrBlank()) {
                                val pJson = JSONObject(pipedBody)
                                val hls = pJson.optString("hls", "").trim()
                                if (hls.startsWith("http")) {
                                    foundStreams.add(TrailerStreamOption(qualityLabel = "Auto", url = hls, isHls = true))
                                }
                                pJson.optJSONArray("videoStreams")?.let { vArr ->
                                    for (i in 0 until vArr.length()) {
                                        val vs = vArr.optJSONObject(i) ?: continue
                                        if (vs.optBoolean("videoOnly", false)) continue
                                        val sUrl = vs.optString("url", "").trim()
                                        if (!sUrl.startsWith("http")) continue
                                        val qLabel = mapHeightToQualityLabel(
                                            height = vs.optInt("height", 0),
                                            rawLabel = vs.optString("quality", "")
                                        )
                                        foundStreams.add(TrailerStreamOption(qualityLabel = qLabel, url = sUrl, isHls = false))
                                    }
                                }
                                pJson.optJSONArray("subtitles")?.let { sArr ->
                                    for (i in 0 until sArr.length()) {
                                        val sub = sArr.optJSONObject(i) ?: continue
                                        val subUrl = sub.optString("url", "").trim()
                                        val code = sub.optString("code", "")
                                        if (subUrl.startsWith("http") && (code.startsWith("en", ignoreCase = true) || foundCaption.isNullOrBlank())) {
                                            foundCaption = subUrl
                                            if (code.startsWith("en", ignoreCase = true)) break
                                        }
                                    }
                                }
                            }
                        } catch (_: Exception) {
                        }
                        foundStreams to foundCaption
                    }
                }

                val invidiousJobs = invidiousMirrors.map { baseUrl ->
                    async {
                        val foundStreams = mutableListOf<TrailerStreamOption>()
                        var foundCaption: String? = null
                        try {
                            val invBody = executeHttpGet("$baseUrl/api/v1/videos/$videoId?local=true")
                            if (!invBody.isNullOrBlank()) {
                                val iJson = JSONObject(invBody)
                                val hls = iJson.optString("hlsUrl", "").trim()
                                if (hls.startsWith("http")) {
                                    foundStreams.add(TrailerStreamOption(qualityLabel = "Auto", url = hls, isHls = true))
                                }
                                iJson.optJSONArray("formatStreams")?.let { fArr ->
                                    for (i in 0 until fArr.length()) {
                                        val fs = fArr.optJSONObject(i) ?: continue
                                        val sUrl = fs.optString("url", "").trim()
                                        if (!sUrl.startsWith("http")) continue
                                        val qLabel = mapHeightToQualityLabel(
                                            height = 0,
                                            rawLabel = fs.optString("qualityLabel", fs.optString("resolution", ""))
                                        )
                                        foundStreams.add(TrailerStreamOption(qualityLabel = qLabel, url = sUrl, isHls = false))
                                    }
                                }
                                iJson.optJSONArray("captions")?.let { cArr ->
                                    for (i in 0 until cArr.length()) {
                                        val cObj = cArr.optJSONObject(i) ?: continue
                                        val relOrAbs = cObj.optString("url", "").trim()
                                        val absUrl = when {
                                            relOrAbs.startsWith("http") -> relOrAbs
                                            relOrAbs.startsWith("/") -> "$baseUrl$relOrAbs"
                                            else -> ""
                                        }
                                        if (absUrl.isNotBlank()) {
                                            foundCaption = absUrl
                                            if (cObj.optString("language_code", "").startsWith("en", ignoreCase = true)) break
                                        }
                                    }
                                }
                            }
                        } catch (_: Exception) {
                        }
                        foundStreams to foundCaption
                    }
                }

                (pipedJobs + invidiousJobs).awaitAll().forEach { (list, cap) ->
                    list.forEach { opt ->
                        if (candidateStreams.none { it.url == opt.url }) {
                            candidateStreams.add(opt)
                        }
                    }
                    if (captionUrl.isNullOrBlank() && !cap.isNullOrBlank()) {
                        captionUrl = cap
                    }
                }
            }
        }

        // Probe playability concurrently so broken/403 streams are dropped before playback
        val verifiedStreams = if (candidateStreams.isNotEmpty()) {
            val probed = coroutineScope {
                candidateStreams.distinctBy { it.url }.take(8).map { option ->
                    async {
                        if (isStreamUrlPlayable(option.url, option.userAgent)) option else null
                    }
                }.awaitAll().filterNotNull()
            }
            sortTrailerStreams(
                probed.groupBy { it.qualityLabel }.map { (_, list) -> list.first() }
            )
        } else {
            emptyList()
        }

        trailer.copy(
            streams = verifiedStreams,
            captionUrl = captionUrl
        )
    }

    suspend fun isStreamUrlPlayable(url: String, userAgent: String? = null): Boolean = withContext(Dispatchers.IO) {
        if (!url.startsWith("http")) return@withContext false
        try {
            val isHls = url.contains(".m3u8", ignoreCase = true)
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent?.takeIf { it.isNotBlank() } ?: "Mozilla/5.0")
                .get()
            if (!isHls) {
                reqBuilder.header("Range", "bytes=0-1")
            }
            streamProbeClient.newCall(reqBuilder.build()).execute().use { resp ->
                resp.code == 200 || resp.code == 206
            }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun resolveTrailerWebVttCaptions(trailer: TrailerAsset): List<WebVttCue> = withContext(Dispatchers.IO) {
        val rawUrl = trailer.captionUrl?.trim().orEmpty()
        if (!rawUrl.startsWith("http")) return@withContext emptyList()
        val body = executeHttpGet(rawUrl) ?: return@withContext emptyList()
        parseWebVttText(body)
    }

    private fun parseWebVttText(rawVtt: String): List<WebVttCue> {
        val lines = rawVtt.replace("\r\n", "\n").replace('\r', '\n').lines()
        val cues = mutableListOf<WebVttCue>()
        val timeRegex = Regex(
            """^\s*((?:\d{1,2}:)?\d{2}:\d{2}[.,]\d{3})\s*-->\s*((?:\d{1,2}:)?\d{2}:\d{2}[.,]\d{3})"""
        )
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.isBlank() ||
                line.startsWith("WEBVTT", ignoreCase = true) ||
                line.startsWith("Kind:", ignoreCase = true) ||
                line.startsWith("Language:", ignoreCase = true) ||
                line.startsWith("NOTE", ignoreCase = true) ||
                line.startsWith("STYLE", ignoreCase = true)
            ) {
                i++
                continue
            }
            val match = timeRegex.find(line)
            if (match != null) {
                val startMs = parseVttTimestampMs(match.groupValues[1])
                val endMs = parseVttTimestampMs(match.groupValues[2])
                i++
                val textLines = mutableListOf<String>()
                while (i < lines.size && lines[i].isNotBlank()) {
                    val cleaned = decodeHtmlEntities(
                        lines[i].replace(Regex("<[^>]+>"), "")
                    ).trim()
                    if (cleaned.isNotBlank()) textLines.add(cleaned)
                    i++
                }
                val cueText = textLines.joinToString("\n").trim()
                if (endMs > startMs && cueText.isNotBlank()) {
                    cues.add(WebVttCue(startMs = startMs, endMs = endMs, text = cueText))
                }
            } else {
                i++
            }
        }
        return cues.sortedBy { it.startMs }
    }

    private fun parseVttTimestampMs(raw: String): Long {
        val normalized = raw.trim().replace(',', '.')
        val parts = normalized.split(':')
        return try {
            when (parts.size) {
                3 -> {
                    val h = parts[0].toLong()
                    val m = parts[1].toLong()
                    val secParts = parts[2].split('.')
                    val s = secParts[0].toLong()
                    val ms = secParts.getOrElse(1) { "0" }.padEnd(3, '0').take(3).toLong()
                    ((h * 3600L) + (m * 60L) + s) * 1000L + ms
                }
                2 -> {
                    val m = parts[0].toLong()
                    val secParts = parts[1].split('.')
                    val s = secParts[0].toLong()
                    val ms = secParts.getOrElse(1) { "0" }.padEnd(3, '0').take(3).toLong()
                    ((m * 60L) + s) * 1000L + ms
                }
                else -> 0L
            }
        } catch (_: Exception) {
            0L
        }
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
        return merged.take(15)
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
            if (merged.size >= 12) break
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

    private fun sortTrailerStreams(streams: List<TrailerStreamOption>): List<TrailerStreamOption> {
        val order = mapOf("1080p" to 0, "720p" to 1, "480p" to 2, "360p" to 3, "Auto" to 4)
        return streams.sortedBy { order[it.qualityLabel] ?: 5 }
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
typealias TrailerStreamOption = OnlineMetadataResolver.TrailerStreamOption
typealias TrailerAsset = OnlineMetadataResolver.TrailerAsset
typealias WebVttCue = OnlineMetadataResolver.WebVttCue
typealias RichTitleDetail = OnlineMetadataResolver.RichTitleDetail
