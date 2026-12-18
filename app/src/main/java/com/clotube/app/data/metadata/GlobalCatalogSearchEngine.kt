package com.clotube.app.data.metadata

import android.util.Log
import androidx.annotation.Keep
import androidx.compose.runtime.Immutable
import com.clotube.app.data.DriveCatalogMatcher
import com.clotube.app.data.MetadataDiskCache
import com.clotube.app.data.WatchlistManager
import com.clotube.app.model.Movie
import com.clotube.app.model.TvSeries
import com.clotube.app.model.WatchlistMediaType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.Serializable
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Unified search result representation spanning local Google Drive media
 * and global online catalogs (TMDB, Cinemeta, IMDb, iTunes, Wikidata, Wikipedia, TVMaze).
 */
@Keep
@Immutable
data class GlobalSearchResult(
    val id: String,                      // Drive ID if in Drive, or "tmdb_movie_<id>" / "tmdb_tv_<id>" / "imdb_tt..." / "ext_<slug>"
    val title: String,
    val normalizedTitle: String,
    val mediaType: WatchlistMediaType,   // MOVIE or SERIES
    val year: String = "",
    val genre: String = "",
    val overview: String = "",
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val rating: String = "",
    val isInDrive: Boolean = false,
    val driveMovie: Movie? = null,
    val driveSeries: TvSeries? = null
) : Serializable

/**
 * NLP-parsed user search intent separating person/title subjects from genre and media-type hints.
 */
@Keep
data class ParsedSearchIntent(
    val rawQuery: String,
    val subjectQuery: String,
    val genreIds: List<Int>,
    val genreLabels: List<String>,
    val mediaTypeHint: WatchlistMediaType?,
    val hasGenreOrTypeIntent: Boolean
)

@Keep
@Immutable
data class DiscoverGenreCapsule(
    val label: String,
    val movieGenreId: Int?,
    val tvGenreId: Int?
)

@Keep
@Immutable
data class DiscoverFeedsBundle(
    val popularMovies: List<GlobalSearchResult> = emptyList(),
    val topRatedMovies: List<GlobalSearchResult> = emptyList(),
    val popularSeries: List<GlobalSearchResult> = emptyList(),
    val topRatedSeries: List<GlobalSearchResult> = emptyList(),
    val fetchedAtMs: Long = 0L
)

/**
 * High-performance hybrid search engine combining the user's private Google Drive catalog
 * with 7 concurrent global entertainment databases (IMDb Suggestions, Stremio Cinemeta,
 * TMDB v3 Multi-Surface, Apple iTunes, Wikidata SPARQL, Wikipedia Wikitable Filmography,
 * and IMDb Person / TVMaze Credits).
 */
object GlobalCatalogSearchEngine {

    private const val TAG = "GlobalSearchEngine"
    private const val TMDB_API_KEY = "84148a68b492c79f33269f8323e0702e"
    private const val PROVIDER_TIMEOUT_MS = 3800L
    private const val QUERY_CACHE_MAX_ENTRIES = 120
    private const val CAST_CACHE_MAX_ENTRIES = 1500
    private const val ITUNES_COOLDOWN_MS = 60_000L
    private const val DISCOVER_CACHE_TTL_MS = 15L * 60L * 1000L

    val DISCOVER_GENRES: List<DiscoverGenreCapsule> = listOf(
        DiscoverGenreCapsule("All", null, null),
        DiscoverGenreCapsule("Action", 28, 10759),
        DiscoverGenreCapsule("Comedy", 35, 35),
        DiscoverGenreCapsule("Thriller", 53, 9648),
        DiscoverGenreCapsule("Sci-Fi", 878, 10765),
        DiscoverGenreCapsule("Horror", 27, 9648),
        DiscoverGenreCapsule("Drama", 18, 18),
        DiscoverGenreCapsule("Romance", 10749, 10749),
        DiscoverGenreCapsule("Crime", 80, 80),
        DiscoverGenreCapsule("Animation", 16, 16),
        DiscoverGenreCapsule("Mystery", 9648, 9648),
        DiscoverGenreCapsule("Fantasy", 14, 10765)
    )

    private val SERIES_HINT_TOKENS = setOf(
        "series", "show", "shows", "tv", "season", "seasons",
        "episode", "episodes", "sitcom", "kdrama", "anime", "miniseries"
    )

    private val MOVIE_HINT_TOKENS = setOf(
        "movie", "movies", "film", "films", "cinema", "feature"
    )

    private val FILLER_TOKENS = setOf(
        "by", "with", "starring", "directed", "in", "of", "from"
    )

    private val TWO_TOKEN_GENRE_MAP: Map<String, Pair<Int, String>> = mapOf(
        "sci fi" to (878 to "Sci-Fi"),
        "science fiction" to (878 to "Sci-Fi"),
        "rom com" to (10749 to "Romance"),
        "martial arts" to (28 to "Action"),
        "stand up" to (35 to "Comedy"),
        "true crime" to (80 to "Crime")
    )

    private val SINGLE_TOKEN_GENRE_MAP: Map<String, Pair<Int, String>> = mapOf(
        "action" to (28 to "Action"),
        "adventure" to (12 to "Adventure"),
        "animation" to (16 to "Animation"),
        "anime" to (16 to "Animation"),
        "comedy" to (35 to "Comedy"),
        "comedies" to (35 to "Comedy"),
        "crime" to (80 to "Crime"),
        "documentary" to (99 to "Documentary"),
        "documentaries" to (99 to "Documentary"),
        "drama" to (18 to "Drama"),
        "dramas" to (18 to "Drama"),
        "family" to (10751 to "Family"),
        "fantasy" to (14 to "Fantasy"),
        "history" to (36 to "History"),
        "historical" to (36 to "History"),
        "horror" to (27 to "Horror"),
        "music" to (10402 to "Music"),
        "musical" to (10402 to "Music"),
        "mystery" to (9648 to "Mystery"),
        "romance" to (10749 to "Romance"),
        "romantic" to (10749 to "Romance"),
        "scifi" to (878 to "Sci-Fi"),
        "thriller" to (53 to "Thriller"),
        "thrillers" to (53 to "Thriller"),
        "war" to (10752 to "War"),
        "western" to (37 to "Western"),
        "superhero" to (28 to "Action"),
        "biography" to (36 to "History"),
        "biopic" to (36 to "History")
    )

    private val TMDB_GENRE_ID_TO_NAME: Map<Int, String> = mapOf(
        28 to "Action",
        12 to "Adventure",
        16 to "Animation",
        35 to "Comedy",
        80 to "Crime",
        99 to "Documentary",
        18 to "Drama",
        10751 to "Family",
        14 to "Fantasy",
        36 to "History",
        27 to "Horror",
        10402 to "Music",
        9648 to "Mystery",
        10749 to "Romance",
        878 to "Sci-Fi",
        53 to "Thriller",
        10752 to "War",
        37 to "Western",
        10759 to "Action & Adventure",
        10765 to "Sci-Fi & Fantasy",
        10768 to "War & Politics"
    )

    private val YEAR_REGEX = Regex("""\b(19\d\d|20\d\d)\b""")
    private val NON_ALNUM_REGEX = Regex("""[^a-z0-9]+""")
    private val TOKEN_SPLIT_REGEX = Regex("""[\s\-_/,:;!?]+""")
    private val STYLE_BLOCK_REGEX = Regex("""(?is)<style\b[^>]*>.*?</style>""")
    private val SCRIPT_BLOCK_REGEX = Regex("""(?is)<script\b[^>]*>.*?</script>""")
    private val SUP_BLOCK_REGEX = Regex("""(?is)<sup\b[^>]*>.*?</sup>""")
    private val WIKITABLE_REGEX = Regex("""(?is)<table\b[^>]*class="[^"]*\bwikitable\b[^"]*"[^>]*>(.*?)</table>""")
    private val TR_REGEX = Regex("""(?is)<tr\b[^>]*>(.*?)</tr>""")
    private val CELL_REGEX = Regex("""(?is)<(t[hd])\b([^>]*)>(.*?)</\1>""")
    private val ROWSPAN_REGEX = Regex("""(?i)\browspan\s*=\s*["']?(\d+)["']?""")
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val IGNORE_WIKI_TABLE_REGEX = Regex("""(?i)\b(stage|theat(re|er)|music\s*videos?|video\s*games?|discography|awards?|nominations?|commercials?)\b""")
    private val IMDB_LD_JSON_REGEX = Regex("""(?is)<script\b[^>]*type=["']application/ld\+json["'][^>]*>(.*?)</script>""")
    private val IMDB_NEXT_DATA_REGEX = Regex("""(?is)<script\b[^>]*id=["']__NEXT_DATA__["'][^>]*>(.*?)</script>""")
    private val IMDB_IMAGE_V1_REGEX = Regex("""\._V1_.*(\.[a-zA-Z]+)$""")
    private val NM_ID_REGEX = Regex("""^nm\d+$""", RegexOption.IGNORE_CASE)
    private val TT_ID_REGEX = Regex("""^tt\d+$""", RegexOption.IGNORE_CASE)

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    // Thread-safe memory cache keyed by normalized query (bounded to QUERY_CACHE_MAX_ENTRIES)
    private val queryCache = ConcurrentHashMap<String, List<GlobalSearchResult>>()

    // Normalized movie/series title -> cast/director names resolved during session searches
    private val cachedCastByNormalizedTitle = ConcurrentHashMap<String, List<String>>()

    @Volatile
    private var itunesRateLimitedUntilMs: Long = 0L

    @Volatile
    private var cachedDiscoverBundle: DiscoverFeedsBundle? = null

    private val discoverPageCache = ConcurrentHashMap<String, Pair<Long, List<GlobalSearchResult>>>()

    private data class ScoredCandidate(
        val result: GlobalSearchResult,
        val popularity: Double = 0.0,
        val providerCount: Int = 1,
        val isPersonFilmographyHit: Boolean = false
    )

    private data class PersonMatch(
        val name: String,
        val imdbPersonId: String? = null,
        val tmdbPersonId: Long? = null
    )

    /**
     * Extracts a 4-digit release year from a title string if present.
     */
    fun extractYear(title: String): String {
        val match = YEAR_REGEX.find(title)
        return match?.value.orEmpty()
    }

    /**
     * Retrieves cached online results for a query if already resolved.
     */
    fun getCachedOnlineResults(query: String): List<GlobalSearchResult> {
        val key = query.trim().lowercase(Locale.US)
        return queryCache[key] ?: emptyList()
    }

    /**
     * Clears all in-memory query and cast caches.
     */
    fun clearCache() {
        queryCache.clear()
        cachedCastByNormalizedTitle.clear()
        cachedDiscoverBundle = null
        discoverPageCache.clear()
    }

    fun invalidateDiscoverCache() {
        cachedDiscoverBundle = null
        discoverPageCache.clear()
    }

    /**
     * Parses natural-language search queries into subject query, genre filters, and media-type hints
     * (e.g., `"Christopher Nolan sci fi movies"` -> subject `"Christopher Nolan"`, genre `[878]`, `MOVIE`).
     */
    fun parseSearchIntent(rawQuery: String): ParsedSearchIntent {
        val trimmed = rawQuery.trim()
        if (trimmed.isBlank()) {
            return ParsedSearchIntent(
                rawQuery = rawQuery,
                subjectQuery = "",
                genreIds = emptyList(),
                genreLabels = emptyList(),
                mediaTypeHint = null,
                hasGenreOrTypeIntent = false
            )
        }

        val rawTokens = trimmed.split(TOKEN_SPLIT_REGEX)
            .map { token -> token.trim { !it.isLetterOrDigit() } }
            .filter { it.isNotBlank() }

        val lowerTokens = rawTokens.map { it.lowercase(Locale.US) }
        val consumed = BooleanArray(lowerTokens.size)
        val genreIds = LinkedHashSet<Int>()
        val genreLabels = LinkedHashSet<String>()
        var seriesVotes = 0
        var movieVotes = 0

        var idx = 0
        while (idx < lowerTokens.size) {
            // Check 2-token compound genre phrases first
            if (idx + 1 < lowerTokens.size) {
                val pairKey = "${lowerTokens[idx]} ${lowerTokens[idx + 1]}"
                val twoTokenGenre = TWO_TOKEN_GENRE_MAP[pairKey]
                if (twoTokenGenre != null) {
                    genreIds.add(twoTokenGenre.first)
                    genreLabels.add(twoTokenGenre.second)
                    consumed[idx] = true
                    consumed[idx + 1] = true
                    idx += 2
                    continue
                }
            }

            val token = lowerTokens[idx]
            var matchedToken = false

            val singleGenre = SINGLE_TOKEN_GENRE_MAP[token]
            if (singleGenre != null) {
                genreIds.add(singleGenre.first)
                genreLabels.add(singleGenre.second)
                matchedToken = true
            }
            if (token in SERIES_HINT_TOKENS) {
                seriesVotes++
                matchedToken = true
            }
            if (token in MOVIE_HINT_TOKENS) {
                movieVotes++
                matchedToken = true
            }

            if (matchedToken) {
                consumed[idx] = true
            }
            idx++
        }

        val mediaTypeHint = when {
            seriesVotes > movieVotes -> WatchlistMediaType.SERIES
            movieVotes > seriesVotes -> WatchlistMediaType.MOVIE
            else -> null
        }

        val remainingTokens = rawTokens.indices
            .filter { !consumed[it] }
            .map { rawTokens[it] }
            .toMutableList()

        // Strip filler prepositions around extracted genres/types (only when intent tokens exist)
        val hasIntent = genreIds.isNotEmpty() || mediaTypeHint != null
        val cleanedSubjectTokens = if (hasIntent) {
            while (remainingTokens.isNotEmpty() && remainingTokens.first().lowercase(Locale.US) in FILLER_TOKENS) {
                remainingTokens.removeAt(0)
            }
            while (remainingTokens.isNotEmpty() && remainingTokens.last().lowercase(Locale.US) in FILLER_TOKENS) {
                remainingTokens.removeAt(remainingTokens.lastIndex)
            }
            remainingTokens.filterIndexed { i, tok ->
                val lower = tok.lowercase(Locale.US)
                !(lower in FILLER_TOKENS && (i == 0 || i == remainingTokens.lastIndex))
            }
        } else {
            remainingTokens
        }

        val subjectQuery = cleanedSubjectTokens.joinToString(" ").trim()
        return ParsedSearchIntent(
            rawQuery = rawQuery,
            subjectQuery = subjectQuery,
            genreIds = genreIds.toList(),
            genreLabels = genreLabels.toList(),
            mediaTypeHint = mediaTypeHint,
            hasGenreOrTypeIntent = hasIntent
        )
    }

    private fun recordCachedCast(normTitle: String, personName: String) {
        if (normTitle.isBlank() || personName.isBlank()) return
        if (cachedCastByNormalizedTitle.size >= CAST_CACHE_MAX_ENTRIES) {
            cachedCastByNormalizedTitle.keys.firstOrNull()?.let { cachedCastByNormalizedTitle.remove(it) }
        }
        val cleanPerson = personName.trim()
        cachedCastByNormalizedTitle.compute(normTitle) { _, existing ->
            when {
                existing == null -> listOf(cleanPerson)
                existing.any { it.equals(cleanPerson, ignoreCase = true) } -> existing
                else -> (existing + cleanPerson).take(12)
            }
        }
    }

    /**
     * Searches only the local Drive catalog using exact, normalized, episode-code, and cached-cast matching.
     */
    fun searchLocalDriveCatalog(
        query: String,
        driveMovies: List<Movie>,
        driveSeries: List<TvSeries>
    ): List<GlobalSearchResult> {
        val cleanQuery = query.trim()
        val intent = parseSearchIntent(cleanQuery)
        val effectiveQuery = intent.subjectQuery.ifBlank { cleanQuery }
        val castMap = buildCombinedCastLookup(driveMovies, driveSeries)

        val driveMatches = mutableListOf<GlobalSearchResult>()
        val matchedMovieIds = HashSet<String>()
        val matchedSeriesIds = HashSet<String>()
        val seenMovieNorms = HashSet<String>()
        val seenSeriesNorms = HashSet<String>()

        if (intent.mediaTypeHint != WatchlistMediaType.SERIES) {
            for (m in driveMovies) {
                val matchesText = cleanQuery.isEmpty() ||
                    DriveCatalogMatcher.matchesSearchQuery(m, cleanQuery, castMap) ||
                    (effectiveQuery != cleanQuery && DriveCatalogMatcher.matchesSearchQuery(m, effectiveQuery, castMap)) ||
                    (intent.hasGenreOrTypeIntent && intent.subjectQuery.isBlank() &&
                        (intent.genreLabels.isEmpty() || intent.genreLabels.any { g -> m.genre.contains(g, ignoreCase = true) }))

                if (matchesText && (intent.genreLabels.isEmpty() || intent.subjectQuery.isBlank() ||
                        DriveCatalogMatcher.matchesSearchQuery(m, effectiveQuery, castMap) ||
                        intent.genreLabels.any { g -> m.genre.contains(g, ignoreCase = true) })
                ) {
                    val normTitle = WatchlistManager.normalizeTitle(m.title)
                    val normKey = normTitle.ifBlank { m.id }
                    if (matchedMovieIds.add(m.id) && (normTitle.isBlank() || seenMovieNorms.add(normKey))) {
                        driveMatches.add(
                            GlobalSearchResult(
                                id = m.id,
                                title = m.title,
                                normalizedTitle = normTitle,
                                mediaType = WatchlistMediaType.MOVIE,
                                year = extractYear(m.title),
                                genre = m.genre,
                                overview = "",
                                posterUrl = m.thumbnailUrl.orEmpty(),
                                backdropUrl = "",
                                rating = "",
                                isInDrive = true,
                                driveMovie = m,
                                driveSeries = null
                            )
                        )
                    }
                }
            }
        }

        if (intent.mediaTypeHint != WatchlistMediaType.MOVIE) {
            for (s in driveSeries) {
                val matchesText = cleanQuery.isEmpty() ||
                    DriveCatalogMatcher.matchesSearchQuery(s, cleanQuery, castMap) ||
                    (effectiveQuery != cleanQuery && DriveCatalogMatcher.matchesSearchQuery(s, effectiveQuery, castMap)) ||
                    (intent.hasGenreOrTypeIntent && intent.subjectQuery.isBlank() &&
                        (intent.genreLabels.isEmpty() || intent.genreLabels.any { g -> s.genre.contains(g, ignoreCase = true) }))

                if (matchesText) {
                    val normTitle = WatchlistManager.normalizeTitle(s.title)
                    val normKey = normTitle.ifBlank { s.id }
                    if (matchedSeriesIds.add(s.id) && (normTitle.isBlank() || seenSeriesNorms.add(normKey))) {
                        val thumb = s.posterUrl?.ifBlank { null }
                            ?: s.backdropUrl?.ifBlank { null }
                            ?: s.thumbnailUrl
                        driveMatches.add(
                            GlobalSearchResult(
                                id = s.id,
                                title = s.title,
                                normalizedTitle = normTitle,
                                mediaType = WatchlistMediaType.SERIES,
                                year = extractYear(s.title),
                                genre = s.genre,
                                overview = s.synopsis,
                                posterUrl = thumb.orEmpty(),
                                backdropUrl = s.backdropUrl.orEmpty(),
                                rating = s.ratingBadge,
                                isInDrive = true,
                                driveMovie = null,
                                driveSeries = s
                            )
                        )
                    }
                }
            }
        }

        return driveMatches
    }

    private fun buildCombinedCastLookup(
        driveMovies: List<Movie>,
        driveSeries: List<TvSeries>
    ): Map<String, List<String>> {
        if (cachedCastByNormalizedTitle.isEmpty() && driveMovies.isEmpty() && driveSeries.isEmpty()) {
            return emptyMap()
        }
        val combined = HashMap<String, List<String>>(cachedCastByNormalizedTitle)
        for (movie in driveMovies) {
            val norm = WatchlistManager.normalizeTitle(movie.title)
            if (norm.isBlank()) continue
            val disk = MetadataDiskCache.get("movie_$norm")
            if (disk != null && disk.overview.isNotBlank() && !combined.containsKey(norm)) {
                // Keep overview tokens searchable alongside cached credits
                combined.putIfAbsent(norm, listOf(disk.overview))
            }
        }
        for (series in driveSeries) {
            val norm = WatchlistManager.normalizeTitle(series.title)
            if (norm.isBlank()) continue
            val disk = MetadataDiskCache.get("series_$norm")
            if (disk != null && disk.overview.isNotBlank() && !combined.containsKey(norm)) {
                combined.putIfAbsent(norm, listOf(disk.overview))
            }
        }
        return combined
    }

    /**
     * Executes concurrent online search across all 7 global catalog & filmography providers
     * bounded by per-provider timeouts (<= 3.8s) and caches deduplicated, ranked results.
     */
    suspend fun searchOnlineCatalog(query: String): List<GlobalSearchResult> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2) return@withContext emptyList()

        val cacheKey = cleanQuery.lowercase(Locale.US)
        queryCache[cacheKey]?.let { return@withContext it }

        val parsedEp = DriveCatalogMatcher.parseEpisodeQuery(cleanQuery)
        val normalizedQueryForIntent = parsedEp?.seriesHint?.ifBlank { cleanQuery } ?: cleanQuery
        val intent = parseSearchIntent(normalizedQueryForIntent)
        val effectiveSubject = intent.subjectQuery.ifBlank { normalizedQueryForIntent }

        val resolvedPersonDeferred = CompletableDeferred<PersonMatch?>()

        val allScoredHits = coroutineScope {
            val imdbDeferred = async {
                withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                    val (hits, personMatch) = searchImdbSuggestions(cleanQuery, intent.subjectQuery)
                    if (personMatch != null && !resolvedPersonDeferred.isCompleted) {
                        resolvedPersonDeferred.complete(personMatch)
                    }
                    hits
                } ?: emptyList()
            }

            val cinemetaDeferred = async {
                withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                    searchCinemeta(effectiveSubject)
                } ?: emptyList()
            }

            val tmdbDeferred = async {
                withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                    val (hits, tmdbPersonName) = searchTmdbMultiSurface(intent, effectiveSubject)
                    if (!tmdbPersonName.isNullOrBlank() && !resolvedPersonDeferred.isCompleted) {
                        resolvedPersonDeferred.complete(PersonMatch(name = tmdbPersonName))
                    }
                    hits
                } ?: emptyList()
            }

            val itunesDeferred = async {
                withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                    searchItunes(intent, effectiveSubject)
                } ?: emptyList()
            }

            val wikidataDeferred = async {
                withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                    if (intent.subjectQuery.isBlank() && intent.hasGenreOrTypeIntent) {
                        return@withTimeoutOrNull emptyList()
                    }
                    val person = withTimeoutOrNull(1800L) { resolvedPersonDeferred.await() }
                    val nmId = person?.imdbPersonId?.takeIf { NM_ID_REGEX.matches(it) }
                    if (nmId != null && effectiveSubject.isNotBlank()) {
                        searchWikidataFilmography(nmId, person.name.ifBlank { effectiveSubject })
                    } else {
                        emptyList()
                    }
                } ?: emptyList()
            }

            val wikipediaDeferred = async {
                withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                    if (effectiveSubject.split(TOKEN_SPLIT_REGEX).count { it.isNotBlank() } >= 2) {
                        searchWikipediaFilmography(effectiveSubject)
                    } else {
                        emptyList()
                    }
                } ?: emptyList()
            }

            val personCreditsDeferred = async {
                withTimeoutOrNull(PROVIDER_TIMEOUT_MS) {
                    if (intent.subjectQuery.isBlank() && intent.hasGenreOrTypeIntent) {
                        return@withTimeoutOrNull emptyList()
                    }
                    searchPersonCredits(effectiveSubject, resolvedPersonDeferred)
                } ?: emptyList()
            }

            val buckets = awaitAll(
                imdbDeferred,
                cinemetaDeferred,
                tmdbDeferred,
                itunesDeferred,
                wikidataDeferred,
                wikipediaDeferred,
                personCreditsDeferred
            )

            // Ensure deferred never hangs if nothing completed it
            if (!resolvedPersonDeferred.isCompleted) {
                resolvedPersonDeferred.complete(null)
            }
            buckets.flatten()
        }

        val merged = mergeAndRankOnlineCandidates(allScoredHits, intent, effectiveSubject)
        if (merged.isNotEmpty()) {
            if (queryCache.size >= QUERY_CACHE_MAX_ENTRIES) {
                queryCache.keys.firstOrNull()?.let { queryCache.remove(it) }
            }
            queryCache[cacheKey] = merged
        }
        return@withContext merged
    }

    // =========================================================================
    // PROVIDER 1: IMDb Suggestion API
    // =========================================================================
    private suspend fun searchImdbSuggestions(
        cleanQuery: String,
        subjectQuery: String
    ): Pair<List<ScoredCandidate>, PersonMatch?> = coroutineScope {
        val queries = linkedSetOf(cleanQuery)
        if (subjectQuery.isNotBlank() && !subjectQuery.equals(cleanQuery, ignoreCase = true)) {
            queries.add(subjectQuery)
        }

        val perQueryDeferreds = queries.map { q ->
            async(Dispatchers.IO) { fetchSingleImdbSuggestion(q) }
        }
        val pairs = perQueryDeferreds.awaitAll()
        val combinedHits = mutableListOf<ScoredCandidate>()
        var foundPerson: PersonMatch? = null
        for ((hits, person) in pairs) {
            combinedHits.addAll(hits)
            if (foundPerson == null && person != null) {
                foundPerson = person
            }
        }
        combinedHits to foundPerson
    }

    private fun fetchSingleImdbSuggestion(query: String): Pair<List<ScoredCandidate>, PersonMatch?> {
        val out = mutableListOf<ScoredCandidate>()
        var personMatch: PersonMatch? = null
        try {
            val slug = query.lowercase(Locale.US).replace(NON_ALNUM_REGEX, "_").trim('_')
            if (slug.isBlank()) return emptyList<ScoredCandidate>() to null

            val url = "https://v3.sg.media-imdb.com/suggestion/x/$slug.json"
            val body = executeGet(
                url = url,
                headers = mapOf("User-Agent" to "Mozilla/5.0 (Linux; Android 14) Clotube/3.7")
            ) ?: return emptyList<ScoredCandidate>() to null

            val json = JSONObject(body)
            val items = json.optJSONArray("d") ?: return emptyList<ScoredCandidate>() to null

            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val rawId = item.optString("id").trim()
                val title = item.optString("l").trim()
                if (title.isBlank()) continue

                if (NM_ID_REGEX.matches(rawId)) {
                    if (personMatch == null) {
                        personMatch = PersonMatch(name = title, imdbPersonId = rawId)
                    }
                    continue
                }

                val q = item.optString("q", "").lowercase(Locale.US)
                val qid = item.optString("qid", "").lowercase(Locale.US)
                if (!TT_ID_REGEX.matches(rawId) && q.isBlank() && qid.isBlank()) continue

                val isSeries = q.contains("series") || q.contains("tv") || qid.contains("series") || qid.contains("tv")
                val mediaType = if (isSeries) WatchlistMediaType.SERIES else WatchlistMediaType.MOVIE
                val norm = WatchlistManager.normalizeTitle(title)
                if (norm.isBlank()) continue

                val year = item.optInt("y", 0).let { if (it > 0) it.toString() else "" }
                var posterUrl = item.optJSONObject("i")?.optString("imageUrl", "").orEmpty().trim()
                if (posterUrl.contains("._V1_")) {
                    posterUrl = posterUrl.replace(IMDB_IMAGE_V1_REGEX, "._V1_SX600$1")
                }

                val rankBonus = (25 - i).coerceAtLeast(1).toDouble() * 4.0
                out.add(
                    ScoredCandidate(
                        result = GlobalSearchResult(
                            id = "imdb_$rawId",
                            title = title,
                            normalizedTitle = norm,
                            mediaType = mediaType,
                            year = year,
                            genre = if (isSeries) "TV Series" else "Movie",
                            posterUrl = posterUrl,
                            isInDrive = false
                        ),
                        popularity = 40.0 + rankBonus
                    )
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "IMDb suggestion error for '$query': ${e.message}")
        }
        return out to personMatch
    }

    // =========================================================================
    // PROVIDER 2: Stremio Cinemeta (Movies & Series Concurrently)
    // =========================================================================
    private suspend fun searchCinemeta(query: String): List<ScoredCandidate> = coroutineScope {
        if (query.isBlank()) return@coroutineScope emptyList()
        val encodedQuery = URLEncoder.encode(query, "UTF-8")

        val movieJob = async(Dispatchers.IO) {
            fetchCinemetaCatalog(
                url = "https://v3-cinemeta.strem.io/catalog/movie/top/search=$encodedQuery.json",
                mediaType = WatchlistMediaType.MOVIE
            )
        }
        val seriesJob = async(Dispatchers.IO) {
            fetchCinemetaCatalog(
                url = "https://v3-cinemeta.strem.io/catalog/series/top/search=$encodedQuery.json",
                mediaType = WatchlistMediaType.SERIES
            )
        }
        awaitAll(movieJob, seriesJob).flatten()
    }

    private fun fetchCinemetaCatalog(url: String, mediaType: WatchlistMediaType): List<ScoredCandidate> {
        val out = mutableListOf<ScoredCandidate>()
        try {
            val body = executeGet(
                url = url,
                headers = mapOf("User-Agent" to "Clotube/3.7")
            ) ?: return emptyList()

            val metas = JSONObject(body).optJSONArray("metas") ?: return emptyList()
            val maxItems = minOf(metas.length(), 20)
            for (i in 0 until maxItems) {
                val meta = metas.optJSONObject(i) ?: continue
                val name = meta.optString("name").trim()
                if (name.isBlank()) continue
                val norm = WatchlistManager.normalizeTitle(name)
                if (norm.isBlank()) continue

                val year = meta.optString("year").take(4).ifBlank { meta.optString("releaseInfo").take(4) }
                val poster = meta.optString("poster", "").trim()
                val background = meta.optString("background", "").trim()
                val overview = meta.optString("description", "").trim()
                val rating = meta.optString("imdbRating", "").trim()
                val extId = meta.optString("id", "ext_$norm").trim()

                val genresArr = meta.optJSONArray("genres")
                val genreStr = buildString {
                    if (genresArr != null && genresArr.length() > 0) {
                        for (gIdx in 0 until minOf(genresArr.length(), 3)) {
                            val g = genresArr.optString(gIdx).trim()
                            if (g.isNotBlank()) {
                                if (isNotEmpty()) append(", ")
                                append(g)
                            }
                        }
                    }
                }.ifBlank { if (mediaType == WatchlistMediaType.SERIES) "TV Series" else "Movie" }

                val castArr = meta.optJSONArray("cast")
                if (castArr != null) {
                    for (cIdx in 0 until minOf(castArr.length(), 8)) {
                        val actor = castArr.optString(cIdx).trim()
                        if (actor.isNotBlank()) recordCachedCast(norm, actor)
                    }
                }

                val numericRating = rating.toDoubleOrNull() ?: 5.0
                out.add(
                    ScoredCandidate(
                        result = GlobalSearchResult(
                            id = extId,
                            title = name,
                            normalizedTitle = norm,
                            mediaType = mediaType,
                            year = year,
                            genre = genreStr,
                            overview = overview,
                            posterUrl = poster,
                            backdropUrl = background,
                            rating = rating,
                            isInDrive = false
                        ),
                        popularity = 35.0 + numericRating * 4.0 + (20 - i).coerceAtLeast(0)
                    )
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Cinemeta lookup error ($url): ${e.message}")
        }
        return out
    }

    // =========================================================================
    // PROVIDER 3: TMDB v3 Multi-Surface
    // =========================================================================
    private suspend fun searchTmdbMultiSurface(
        intent: ParsedSearchIntent,
        effectiveSubject: String
    ): Pair<List<ScoredCandidate>, String?> = coroutineScope {
        val candidates = mutableListOf<ScoredCandidate>()
        var discoveredPersonName: String? = null

        val isPureGenreOrType = intent.hasGenreOrTypeIntent && intent.subjectQuery.isBlank()
        if (isPureGenreOrType) {
            val genreCsv = intent.genreIds.joinToString(",")
            val discoverMovieJob = if (intent.mediaTypeHint != WatchlistMediaType.SERIES) {
                async(Dispatchers.IO) { fetchTmdbDiscover("movie", genreCsv) }
            } else null
            val discoverTvJob = if (intent.mediaTypeHint != WatchlistMediaType.MOVIE) {
                async(Dispatchers.IO) { fetchTmdbDiscover("tv", genreCsv) }
            } else null

            discoverMovieJob?.await()?.let { candidates.addAll(it) }
            discoverTvJob?.await()?.let { candidates.addAll(it) }
            return@coroutineScope candidates to null
        }

        val encoded = URLEncoder.encode(effectiveSubject, "UTF-8")

        val movieP1Job = if (intent.mediaTypeHint != WatchlistMediaType.SERIES) {
            async(Dispatchers.IO) { fetchTmdbSearchEndpoint("movie", encoded, 1, intent.genreIds) }
        } else null
        val movieP2Job = if (intent.mediaTypeHint != WatchlistMediaType.SERIES) {
            async(Dispatchers.IO) { fetchTmdbSearchEndpoint("movie", encoded, 2, intent.genreIds) }
        } else null
        val tvP1Job = if (intent.mediaTypeHint != WatchlistMediaType.MOVIE) {
            async(Dispatchers.IO) { fetchTmdbSearchEndpoint("tv", encoded, 1, intent.genreIds) }
        } else null
        val collectionJob = async(Dispatchers.IO) { fetchTmdbTopCollectionParts(encoded) }
        val personJob = async(Dispatchers.IO) { fetchTmdbPersonCombinedCredits(encoded, intent) }

        movieP1Job?.await()?.let { candidates.addAll(it) }
        movieP2Job?.await()?.let { candidates.addAll(it) }
        tvP1Job?.await()?.let { candidates.addAll(it) }
        candidates.addAll(collectionJob.await())

        val (personHits, personName) = personJob.await()
        candidates.addAll(personHits)
        discoveredPersonName = personName

        candidates to discoveredPersonName
    }

    private fun fetchTmdbSearchEndpoint(
        type: String,
        encodedQuery: String,
        page: Int,
        genreFilter: List<Int>
    ): List<ScoredCandidate> {
        val url = "https://api.themoviedb.org/3/search/$type?api_key=$TMDB_API_KEY&query=$encodedQuery&include_adult=false&language=en-US&page=$page"
        return parseTmdbArrayResponse(url, isTv = (type == "tv"), genreFilter = genreFilter)
    }

    private fun fetchTmdbDiscover(type: String, genreCsv: String): List<ScoredCandidate> {
        val genreParam = if (genreCsv.isNotBlank()) "&with_genres=$genreCsv" else ""
        val url = "https://api.themoviedb.org/3/discover/$type?api_key=$TMDB_API_KEY&language=en-US&sort_by=popularity.desc&include_adult=false&vote_count.gte=50$genreParam&page=1"
        return parseTmdbArrayResponse(url, isTv = (type == "tv"), genreFilter = emptyList())
    }

    private fun fetchTmdbTopCollectionParts(encodedQuery: String): List<ScoredCandidate> {
        val out = mutableListOf<ScoredCandidate>()
        try {
            val searchUrl = "https://api.themoviedb.org/3/search/collection?api_key=$TMDB_API_KEY&query=$encodedQuery&language=en-US&page=1"
            val body = executeGet(searchUrl) ?: return emptyList()
            val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
            if (results.length() == 0) return emptyList()

            val colId = results.optJSONObject(0)?.optLong("id", -1L) ?: -1L
            if (colId <= 0L) return emptyList()

            val detailUrl = "https://api.themoviedb.org/3/collection/$colId?api_key=$TMDB_API_KEY&language=en-US"
            val detailBody = executeGet(detailUrl) ?: return emptyList()
            val parts = JSONObject(detailBody).optJSONArray("parts") ?: return emptyList()
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                parseTmdbItem(part, isTv = false)?.let { out.add(it) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "TMDB collection lookup error: ${e.message}")
        }
        return out
    }

    private fun fetchTmdbPersonCombinedCredits(
        encodedQuery: String,
        intent: ParsedSearchIntent
    ): Pair<List<ScoredCandidate>, String?> {
        val out = mutableListOf<ScoredCandidate>()
        var personName: String? = null
        try {
            val searchUrl = "https://api.themoviedb.org/3/search/person?api_key=$TMDB_API_KEY&query=$encodedQuery&include_adult=false&language=en-US&page=1"
            val body = executeGet(searchUrl) ?: return emptyList<ScoredCandidate>() to null
            val results = JSONObject(body).optJSONArray("results") ?: return emptyList<ScoredCandidate>() to null
            if (results.length() == 0) return emptyList<ScoredCandidate>() to null

            val topPerson = results.optJSONObject(0) ?: return emptyList<ScoredCandidate>() to null
            val personId = topPerson.optLong("id", -1L)
            personName = topPerson.optString("name").trim().ifBlank { null }
            if (personId <= 0L || personName == null) return emptyList<ScoredCandidate>() to personName

            val creditsUrl = "https://api.themoviedb.org/3/person/$personId/combined_credits?api_key=$TMDB_API_KEY&language=en-US"
            val creditsBody = executeGet(creditsUrl) ?: return emptyList<ScoredCandidate>() to personName
            val creditsJson = JSONObject(creditsBody)

            val knownDept = topPerson.optString("known_for_department", "")
            val rawList = mutableListOf<JSONObject>()
            val castArr = creditsJson.optJSONArray("cast")
            val crewArr = creditsJson.optJSONArray("crew")

            val prioritizeCrew = knownDept.equals("Directing", ignoreCase = true) ||
                intent.rawQuery.contains("directed", ignoreCase = true)

            if (prioritizeCrew && crewArr != null) {
                for (i in 0 until crewArr.length()) {
                    val obj = crewArr.optJSONObject(i) ?: continue
                    val job = obj.optString("job", "")
                    if (job.equals("Director", ignoreCase = true) || job.equals("Writer", ignoreCase = true)) {
                        rawList.add(obj)
                    }
                }
            }
            if (castArr != null) {
                for (i in 0 until castArr.length()) {
                    castArr.optJSONObject(i)?.let { rawList.add(it) }
                }
            }
            if (!prioritizeCrew && crewArr != null) {
                for (i in 0 until crewArr.length()) {
                    val obj = crewArr.optJSONObject(i) ?: continue
                    if (obj.optString("job", "").equals("Director", ignoreCase = true)) {
                        rawList.add(obj)
                    }
                }
            }

            val allCredits = rawList
                .filter { obj ->
                    val mediaType = obj.optString("media_type")
                    val typeMatches = when (intent.mediaTypeHint) {
                        WatchlistMediaType.MOVIE -> mediaType == "movie"
                        WatchlistMediaType.SERIES -> mediaType == "tv"
                        null -> mediaType == "movie" || mediaType == "tv"
                    }
                    typeMatches && obj.optInt("vote_count", 0) >= 5
                }
                .sortedByDescending { it.optDouble("popularity", 0.0) }

            val genreFiltered = if (intent.genreIds.isNotEmpty()) {
                allCredits.filter { obj ->
                    val idsArr = obj.optJSONArray("genre_ids") ?: return@filter false
                    val itemGenreIds = (0 until idsArr.length()).map { idsArr.optInt(it) }
                    itemGenreIds.any { it in intent.genreIds }
                }.ifEmpty { allCredits }
            } else {
                allCredits
            }

            val seenCreditIds = HashSet<String>()
            for (item in genreFiltered.take(35)) {
                val isTv = item.optString("media_type") == "tv"
                val parsed = parseTmdbItem(item, isTv = isTv, isPersonFilmographyHit = true) ?: continue
                if (seenCreditIds.add(parsed.result.id)) {
                    recordCachedCast(parsed.result.normalizedTitle, personName)
                    out.add(parsed)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "TMDB person combined credits error: ${e.message}")
        }
        return out to personName
    }

    private fun parseTmdbArrayResponse(
        url: String,
        isTv: Boolean,
        genreFilter: List<Int>
    ): List<ScoredCandidate> {
        val out = mutableListOf<ScoredCandidate>()
        try {
            val body = executeGet(url) ?: return emptyList()
            val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
            val unfiltered = mutableListOf<ScoredCandidate>()
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val candidate = parseTmdbItem(item, isTv = isTv) ?: continue
                unfiltered.add(candidate)
                if (genreFilter.isNotEmpty()) {
                    val idsArr = item.optJSONArray("genre_ids")
                    if (idsArr != null && (0 until idsArr.length()).any { idsArr.optInt(it) in genreFilter }) {
                        out.add(candidate)
                    }
                }
            }
            if (genreFilter.isEmpty()) return unfiltered
            if (out.isNotEmpty()) return out
            return unfiltered
        } catch (e: Exception) {
            Log.w(TAG, "TMDB response parse error: ${e.message}")
        }
        return emptyList()
    }

    private fun parseTmdbItem(
        item: JSONObject,
        isTv: Boolean,
        isPersonFilmographyHit: Boolean = false
    ): ScoredCandidate? {
        val rawId = item.optLong("id", -1L)
        if (rawId <= 0L) return null
        val title = if (isTv) {
            item.optString("name").ifBlank { item.optString("original_name") }
        } else {
            item.optString("title").ifBlank { item.optString("original_title") }
        }.trim()
        if (title.isBlank()) return null

        val norm = WatchlistManager.normalizeTitle(title)
        if (norm.isBlank()) return null

        val releaseDate = if (isTv) item.optString("first_air_date") else item.optString("release_date")
        val year = releaseDate.take(4).filter { it.isDigit() }
        val posterPath = item.optString("poster_path").trim()
        val posterUrl = if (posterPath.isNotBlank() && posterPath != "null") {
            "https://image.tmdb.org/t/p/w500$posterPath"
        } else ""
        val backdropPath = item.optString("backdrop_path").trim()
        val backdropUrl = if (backdropPath.isNotBlank() && backdropPath != "null") {
            "https://image.tmdb.org/t/p/w780$backdropPath"
        } else ""

        val overview = item.optString("overview", "").trim()
        val voteAverage = item.optDouble("vote_average", 0.0)
        val rating = if (voteAverage > 0.0) String.format(Locale.US, "%.1f", voteAverage) else ""
        val popularity = item.optDouble("popularity", 0.0) + voteAverage * 3.0

        val genreIdsArr = item.optJSONArray("genre_ids")
        val genreLabels = mutableListOf<String>()
        if (genreIdsArr != null) {
            for (i in 0 until minOf(genreIdsArr.length(), 3)) {
                TMDB_GENRE_ID_TO_NAME[genreIdsArr.optInt(i)]?.let { genreLabels.add(it) }
            }
        }
        val genre = if (genreLabels.isNotEmpty()) {
            genreLabels.joinToString(", ")
        } else if (isTv) {
            "TV Series"
        } else {
            "Movie"
        }

        val id = if (isTv) "tmdb_tv_$rawId" else "tmdb_movie_$rawId"
        val mediaType = if (isTv) WatchlistMediaType.SERIES else WatchlistMediaType.MOVIE

        return ScoredCandidate(
            result = GlobalSearchResult(
                id = id,
                title = title,
                normalizedTitle = norm,
                mediaType = mediaType,
                year = year,
                genre = genre,
                overview = overview,
                posterUrl = posterUrl,
                backdropUrl = backdropUrl,
                rating = rating,
                isInDrive = false
            ),
            popularity = popularity,
            isPersonFilmographyHit = isPersonFilmographyHit
        )
    }

    // =========================================================================
    // PROVIDER 4: Apple iTunes Search (with 60s HTTP 429 Cooldown)
    // =========================================================================
    private suspend fun searchItunes(
        intent: ParsedSearchIntent,
        effectiveSubject: String
    ): List<ScoredCandidate> = coroutineScope {
        if (intent.mediaTypeHint == WatchlistMediaType.SERIES) return@coroutineScope emptyList()
        if (System.currentTimeMillis() < itunesRateLimitedUntilMs) return@coroutineScope emptyList()
        if (effectiveSubject.isBlank()) return@coroutineScope emptyList()

        val encoded = URLEncoder.encode(effectiveSubject, "UTF-8")
        val generalJob = async(Dispatchers.IO) {
            fetchItunesUrl("https://itunes.apple.com/search?term=$encoded&entity=movie&limit=15", personCredit = null)
        }
        val actorJob = if (intent.subjectQuery.isNotBlank()) {
            async(Dispatchers.IO) {
                fetchItunesUrl(
                    "https://itunes.apple.com/search?term=$encoded&entity=movie&attribute=actorTerm&limit=15",
                    personCredit = intent.subjectQuery
                )
            }
        } else null

        val combined = mutableListOf<ScoredCandidate>()
        combined.addAll(generalJob.await())
        actorJob?.await()?.let { combined.addAll(it) }
        combined
    }

    private fun fetchItunesUrl(url: String, personCredit: String?): List<ScoredCandidate> {
        if (System.currentTimeMillis() < itunesRateLimitedUntilMs) return emptyList()
        val out = mutableListOf<ScoredCandidate>()
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) Clotube/3.7")
                .header("Accept", "application/json")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.code == 429) {
                    itunesRateLimitedUntilMs = System.currentTimeMillis() + ITUNES_COOLDOWN_MS
                    Log.w(TAG, "iTunes HTTP 429 rate-limited; entering 60s cooldown")
                    return emptyList()
                }
                if (!response.isSuccessful) return emptyList()
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return emptyList()

                val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val durationMs = item.optLong("trackTimeMillis", 0L)
                    if (durationMs in 1L until 45L * 60_000L) continue

                    val title = item.optString("trackName").trim()
                    if (title.isBlank()) continue
                    val norm = WatchlistManager.normalizeTitle(title)
                    if (norm.isBlank()) continue

                    val trackId = item.optLong("trackId", 0L)
                    val year = item.optString("releaseDate", "").take(4).filter { it.isDigit() }
                    val genre = item.optString("primaryGenreName", "").ifBlank { "Movie" }
                    val overview = item.optString("longDescription", item.optString("shortDescription", "")).trim()
                    val artwork100 = item.optString("artworkUrl100", "").trim()
                    val posterUrl = if (artwork100.isNotBlank()) {
                        artwork100.replace("100x100bb", "600x900bb")
                            .replace("100x100", "600x900")
                    } else ""

                    if (!personCredit.isNullOrBlank()) {
                        recordCachedCast(norm, personCredit)
                    }

                    out.add(
                        ScoredCandidate(
                            result = GlobalSearchResult(
                                id = if (trackId > 0L) "ext_itunes_$trackId" else "ext_${norm.replace(' ', '_')}",
                                title = title,
                                normalizedTitle = norm,
                                mediaType = WatchlistMediaType.MOVIE,
                                year = year,
                                genre = genre,
                                overview = overview,
                                posterUrl = posterUrl,
                                isInDrive = false
                            ),
                            popularity = 30.0 + (15 - i).coerceAtLeast(0),
                            isPersonFilmographyHit = !personCredit.isNullOrBlank()
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "iTunes search error: ${e.message}")
        }
        return out
    }

    // =========================================================================
    // PROVIDER 5: Wikidata SPARQL Actor / Director Filmography
    // =========================================================================
    private fun searchWikidataFilmography(nmId: String, personName: String): List<ScoredCandidate> {
        val out = mutableListOf<ScoredCandidate>()
        try {
            val safeNmId = nmId.replace("\"", "").trim()
            if (!NM_ID_REGEX.matches(safeNmId)) return emptyList()

            val sparql = """
                SELECT DISTINCT ?filmLabel (YEAR(?pubDate) AS ?yr) ?imdbId WHERE {
                  ?person wdt:P345 "$safeNmId" .
                  ?film (wdt:P161|wdt:P57) ?person .
                  OPTIONAL { ?film wdt:P577 ?pubDate . }
                  OPTIONAL { ?film wdt:P345 ?imdbId . }
                  SERVICE wikibase:label { bd:serviceParam wikibase:language "en" . }
                } LIMIT 40
            """.trimIndent()

            val encodedSparql = URLEncoder.encode(sparql, "UTF-8")
            val url = "https://query.wikidata.org/sparql?query=$encodedSparql&format=json"
            val body = executeGet(
                url = url,
                headers = mapOf(
                    "Accept" to "application/sparql-results+json",
                    "User-Agent" to "Clotube/3.7 (Android; MediaSearch)"
                )
            ) ?: return emptyList()

            val bindings = JSONObject(body)
                .optJSONObject("results")
                ?.optJSONArray("bindings")
                ?: return emptyList()

            for (i in 0 until bindings.length()) {
                val row = bindings.optJSONObject(i) ?: continue
                val title = row.optJSONObject("filmLabel")?.optString("value")?.trim().orEmpty()
                if (title.isBlank() || (title.startsWith("Q") && title.drop(1).all { it.isDigit() })) continue

                val norm = WatchlistManager.normalizeTitle(title)
                if (norm.isBlank()) continue

                val year = row.optJSONObject("yr")?.optString("value")?.take(4)?.filter { it.isDigit() }.orEmpty()
                val imdbId = row.optJSONObject("imdbId")?.optString("value")?.trim().orEmpty()
                val extId = if (TT_ID_REGEX.matches(imdbId)) "imdb_$imdbId" else "ext_wd_${norm.replace(' ', '_')}"

                recordCachedCast(norm, personName)
                out.add(
                    ScoredCandidate(
                        result = GlobalSearchResult(
                            id = extId,
                            title = title,
                            normalizedTitle = norm,
                            mediaType = WatchlistMediaType.MOVIE,
                            year = year,
                            genre = "Movie",
                            isInDrive = false
                        ),
                        popularity = 18.0,
                        isPersonFilmographyHit = true
                    )
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Wikidata SPARQL filmography error for $nmId: ${e.message}")
        }
        return out
    }

    // =========================================================================
    // PROVIDER 6: Wikipedia `action=parse` `wikitable` Filmography Parser
    // =========================================================================
    private fun searchWikipediaFilmography(subjectTitle: String): List<ScoredCandidate> {
        val cleanSubject = subjectTitle.split(TOKEN_SPLIT_REGEX)
            .filter { it.isNotBlank() }
            .joinToString("_") { word ->
                word.replaceFirstChar { ch -> if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString() }
            }
        if (cleanSubject.isBlank()) return emptyList()

        val filmographyResults = fetchWikipediaPageTables("${cleanSubject}_filmography", subjectTitle)
        if (filmographyResults.isNotEmpty()) return filmographyResults
        return fetchWikipediaPageTables(cleanSubject, subjectTitle)
    }

    private fun fetchWikipediaPageTables(pageTitle: String, personName: String): List<ScoredCandidate> {
        val out = mutableListOf<ScoredCandidate>()
        try {
            val encodedPage = URLEncoder.encode(pageTitle, "UTF-8")
            val url = "https://en.wikipedia.org/w/api.php?action=parse&page=$encodedPage&prop=text&redirects=1&format=json"
            val body = executeGet(
                url = url,
                headers = mapOf("User-Agent" to "Clotube/3.7 (Android; Wikipedia Filmography)")
            ) ?: return emptyList()

            val parseObj = JSONObject(body).optJSONObject("parse") ?: return emptyList()
            val htmlRaw = parseObj.optJSONObject("text")?.optString("*").orEmpty()
            if (htmlRaw.isBlank()) return emptyList()

            val html = htmlRaw
                .replace(STYLE_BLOCK_REGEX, " ")
                .replace(SCRIPT_BLOCK_REGEX, " ")
                .replace(SUP_BLOCK_REGEX, "")

            for (tableMatch in WIKITABLE_REGEX.findAll(html)) {
                val tableHtml = tableMatch.groupValues[1]
                val rows = TR_REGEX.findAll(tableHtml).toList()
                if (rows.size < 2) continue

                val headerCells = CELL_REGEX.findAll(rows.first().groupValues[1]).map { cell ->
                    cleanHtmlText(cell.groupValues[3]).lowercase(Locale.US)
                }.toList()

                val headerJoined = headerCells.joinToString(" ")
                if (IGNORE_WIKI_TABLE_REGEX.containsMatchIn(headerJoined)) continue

                val yearCol = headerCells.indexOfFirst { it.contains("year") || it.contains("release") }
                val titleCol = headerCells.indexOfFirst {
                    it.contains("title") || it.contains("film") || it.contains("series") || it.contains("work") || it.contains("show")
                }
                if (titleCol < 0) continue

                val isTvTable = headerJoined.contains("television") || headerJoined.contains("series") || headerJoined.contains("network")

                var carryYear = ""
                var yearRowspanRemaining = 0

                for (rowIdx in 1 until rows.size) {
                    val rowHtml = rows[rowIdx].groupValues[1]
                    val cells = CELL_REGEX.findAll(rowHtml).toList()
                    if (cells.isEmpty()) continue

                    val rowTexts = mutableListOf<String>()
                    var nextYearRowspan = 0
                    for (c in cells) {
                        val attrs = c.groupValues[2]
                        val text = cleanHtmlText(c.groupValues[3])
                        rowTexts.add(text)
                        if (rowTexts.lastIndex == yearCol && yearRowspanRemaining == 0) {
                            val spanVal = ROWSPAN_REGEX.find(attrs)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
                            if (spanVal > 1) nextYearRowspan = spanVal
                        }
                    }

                    // Shift column lookup when Year column is carried via rowspan
                    val offset = if (yearCol in 0 until titleCol && yearRowspanRemaining > 0) -1 else 0
                    if (yearCol >= 0 && yearRowspanRemaining == 0 && yearCol < rowTexts.size) {
                        val parsedYear = extractYear(rowTexts[yearCol])
                        if (parsedYear.isNotBlank()) carryYear = parsedYear
                        yearRowspanRemaining = if (nextYearRowspan > 1) nextYearRowspan - 1 else 0
                    } else if (yearRowspanRemaining > 0) {
                        yearRowspanRemaining--
                    }

                    val effectiveTitleCol = titleCol + offset
                    if (effectiveTitleCol !in rowTexts.indices) continue
                    val candidateTitle = rowTexts[effectiveTitleCol].trim()
                    if (candidateTitle.length < 2 || candidateTitle.equals("TBA", ignoreCase = true) ||
                        candidateTitle.all { it.isDigit() }
                    ) continue

                    val norm = WatchlistManager.normalizeTitle(candidateTitle)
                    if (norm.isBlank()) continue

                    val mediaType = if (isTvTable) WatchlistMediaType.SERIES else WatchlistMediaType.MOVIE
                    recordCachedCast(norm, personName)
                    out.add(
                        ScoredCandidate(
                            result = GlobalSearchResult(
                                id = "ext_wiki_${norm.replace(' ', '_')}",
                                title = candidateTitle,
                                normalizedTitle = norm,
                                mediaType = mediaType,
                                year = carryYear,
                                genre = if (isTvTable) "TV Series" else "Movie",
                                isInDrive = false
                            ),
                            popularity = 16.0,
                            isPersonFilmographyHit = true
                        )
                    )
                    if (out.size >= 40) break
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Wikipedia filmography error for '$pageTitle': ${e.message}")
        }
        return out
    }

    private fun cleanHtmlText(raw: String): String {
        return raw.replace(HTML_TAG_REGEX, " ")
            .replace("&amp;", "&")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&quot;", "\"")
            .replace("&ndash;", "-")
            .replace("&mdash;", "-")
            .replace("&nbsp;", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    // =========================================================================
    // PROVIDER 7: IMDb Person Page (/name/nm.../) + TVMaze Person Cast Credits
    // =========================================================================
    private suspend fun searchPersonCredits(
        subjectQuery: String,
        personDeferred: CompletableDeferred<PersonMatch?>
    ): List<ScoredCandidate> = coroutineScope {
        val tvMazeJob = async(Dispatchers.IO) {
            fetchTvMazePersonCastCredits(subjectQuery)
        }
        val imdbPersonJob = async(Dispatchers.IO) {
            val person = withTimeoutOrNull(1800L) { personDeferred.await() }
            val nmId = person?.imdbPersonId?.takeIf { NM_ID_REGEX.matches(it) }
            if (nmId != null) {
                fetchImdbPersonPageCredits(nmId, person.name.ifBlank { subjectQuery })
            } else {
                emptyList()
            }
        }
        tvMazeJob.await() + imdbPersonJob.await()
    }

    private fun fetchTvMazePersonCastCredits(personQuery: String): List<ScoredCandidate> {
        val out = mutableListOf<ScoredCandidate>()
        try {
            if (personQuery.isBlank()) return emptyList()
            val encoded = URLEncoder.encode(personQuery, "UTF-8")
            val peopleUrl = "https://api.tvmaze.com/search/people?q=$encoded"
            val peopleBody = executeGet(peopleUrl) ?: return emptyList()
            val peopleArray = JSONArray(peopleBody)
            if (peopleArray.length() == 0) return emptyList()

            val personObj = peopleArray.optJSONObject(0)?.optJSONObject("person") ?: return emptyList()
            val personId = personObj.optLong("id", -1L)
            val resolvedPersonName = personObj.optString("name").trim().ifBlank { personQuery }
            if (personId <= 0L) return emptyList()

            val creditsUrl = "https://api.tvmaze.com/people/$personId/castcredits?embed=show"
            val creditsBody = executeGet(creditsUrl) ?: return emptyList()
            val creditsArray = JSONArray(creditsBody)
            val seenShowIds = HashSet<Long>()

            for (i in 0 until minOf(creditsArray.length(), 30)) {
                val show = creditsArray.optJSONObject(i)
                    ?.optJSONObject("_embedded")
                    ?.optJSONObject("show")
                    ?: continue
                val showId = show.optLong("id", -1L)
                if (showId <= 0L || !seenShowIds.add(showId)) continue

                val title = show.optString("name").trim()
                if (title.isBlank()) continue
                val norm = WatchlistManager.normalizeTitle(title)
                if (norm.isBlank()) continue

                val year = show.optString("premiered", "").take(4).filter { it.isDigit() }
                val imageObj = show.optJSONObject("image")
                val poster = imageObj?.optString("original", "").orEmpty()
                    .ifBlank { imageObj?.optString("medium", "").orEmpty() }
                val ratingVal = show.optJSONObject("rating")?.optDouble("average", 0.0) ?: 0.0
                val rating = if (ratingVal > 0.0) String.format(Locale.US, "%.1f", ratingVal) else ""
                val overview = cleanHtmlText(show.optString("summary", ""))
                val genresArr = show.optJSONArray("genres")
                val genre = buildString {
                    if (genresArr != null) {
                        for (gIdx in 0 until minOf(genresArr.length(), 3)) {
                            val g = genresArr.optString(gIdx).trim()
                            if (g.isNotBlank()) {
                                if (isNotEmpty()) append(", ")
                                append(g)
                            }
                        }
                    }
                }.ifBlank { "TV Series" }

                recordCachedCast(norm, resolvedPersonName)
                out.add(
                    ScoredCandidate(
                        result = GlobalSearchResult(
                            id = "ext_tvmaze_$showId",
                            title = title,
                            normalizedTitle = norm,
                            mediaType = WatchlistMediaType.SERIES,
                            year = year,
                            genre = genre,
                            overview = overview,
                            posterUrl = poster,
                            rating = rating,
                            isInDrive = false
                        ),
                        popularity = 26.0 + ratingVal * 3.0,
                        isPersonFilmographyHit = true
                    )
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "TVMaze person credits error: ${e.message}")
        }
        return out
    }

    private fun fetchImdbPersonPageCredits(nmId: String, personName: String): List<ScoredCandidate> {
        val out = mutableListOf<ScoredCandidate>()
        try {
            val url = "https://www.imdb.com/name/$nmId/"
            val html = executeGet(
                url = url,
                headers = mapOf(
                    "User-Agent" to "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36",
                    "Accept-Language" to "en-US,en;q=0.9"
                )
            ) ?: return emptyList()

            val seenTtIds = HashSet<String>()

            // 1. Try __NEXT_DATA__ embedded JSON for structured credits with posters & years
            val nextDataMatch = IMDB_NEXT_DATA_REGEX.find(html)
            if (nextDataMatch != null) {
                val jsonText = nextDataMatch.groupValues[1].trim()
                if (jsonText.startsWith("{")) {
                    extractImdbCreditsFromJsonNode(JSONObject(jsonText), personName, seenTtIds, out, depth = 0)
                }
            }

            // 2. Supplement with schema.org application/ld+json blocks if needed
            if (out.isEmpty()) {
                for (ldMatch in IMDB_LD_JSON_REGEX.findAll(html)) {
                    val jsonText = ldMatch.groupValues[1].trim()
                    if (jsonText.startsWith("{")) {
                        extractImdbLdJsonCredits(JSONObject(jsonText), personName, seenTtIds, out)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "IMDb person page parse error for $nmId: ${e.message}")
        }
        return out
    }

    private fun extractImdbCreditsFromJsonNode(
        node: Any?,
        personName: String,
        seenTtIds: MutableSet<String>,
        out: MutableList<ScoredCandidate>,
        depth: Int
    ) {
        if (node == null || depth > 14 || out.size >= 40) return
        when (node) {
            is JSONObject -> {
                val nodeId = node.optString("id", "").trim()
                val titleTextObj = node.optJSONObject("titleText")
                if (TT_ID_REGEX.matches(nodeId) && titleTextObj != null) {
                    val title = titleTextObj.optString("text").trim()
                    if (title.isNotBlank() && seenTtIds.add(nodeId)) {
                        val norm = WatchlistManager.normalizeTitle(title)
                        if (norm.isNotBlank()) {
                            val titleTypeText = node.optJSONObject("titleType")?.optString("text", "").orEmpty().lowercase(Locale.US)
                            val isSeries = titleTypeText.contains("series") || titleTypeText.contains("tv")
                            val yearInt = node.optJSONObject("releaseYear")?.optInt("year", 0) ?: 0
                            val year = if (yearInt > 0) yearInt.toString() else ""
                            var poster = node.optJSONObject("primaryImage")?.optString("url", "").orEmpty().trim()
                            if (poster.contains("._V1_")) {
                                poster = poster.replace(IMDB_IMAGE_V1_REGEX, "._V1_SX600$1")
                            }
                            val ratingVal = node.optJSONObject("ratingsSummary")?.optDouble("aggregateRating", 0.0) ?: 0.0
                            val rating = if (ratingVal > 0.0) String.format(Locale.US, "%.1f", ratingVal) else ""

                            recordCachedCast(norm, personName)
                            out.add(
                                ScoredCandidate(
                                    result = GlobalSearchResult(
                                        id = "imdb_$nodeId",
                                        title = title,
                                        normalizedTitle = norm,
                                        mediaType = if (isSeries) WatchlistMediaType.SERIES else WatchlistMediaType.MOVIE,
                                        year = year,
                                        genre = if (isSeries) "TV Series" else "Movie",
                                        posterUrl = poster,
                                        rating = rating,
                                        isInDrive = false
                                    ),
                                    popularity = 24.0 + ratingVal * 2.5,
                                    isPersonFilmographyHit = true
                                )
                            )
                        }
                    }
                }
                val keys = node.keys()
                while (keys.hasNext() && out.size < 40) {
                    extractImdbCreditsFromJsonNode(node.opt(keys.next()), personName, seenTtIds, out, depth + 1)
                }
            }
            is JSONArray -> {
                for (i in 0 until minOf(node.length(), 60)) {
                    if (out.size >= 40) break
                    extractImdbCreditsFromJsonNode(node.opt(i), personName, seenTtIds, out, depth + 1)
                }
            }
        }
    }

    private fun extractImdbLdJsonCredits(
        root: JSONObject,
        personName: String,
        seenTtIds: MutableSet<String>,
        out: MutableList<ScoredCandidate>
    ) {
        val works = root.optJSONArray("knownFor") ?: return
        for (i in 0 until works.length()) {
            val work = works.optJSONObject(i) ?: continue
            val url = work.optString("url", "")
            val ttId = Regex("""tt\d+""").find(url)?.value.orEmpty()
            val title = work.optString("name").trim()
            if (title.isBlank() || (ttId.isNotBlank() && !seenTtIds.add(ttId))) continue
            val norm = WatchlistManager.normalizeTitle(title)
            if (norm.isBlank()) continue

            val typeRaw = work.optString("@type", "").lowercase(Locale.US)
            val isSeries = typeRaw.contains("series") || typeRaw.contains("tv")
            var poster = work.optString("image", "").trim()
            if (poster.contains("._V1_")) {
                poster = poster.replace(IMDB_IMAGE_V1_REGEX, "._V1_SX600$1")
            }
            recordCachedCast(norm, personName)
            out.add(
                ScoredCandidate(
                    result = GlobalSearchResult(
                        id = if (ttId.isNotBlank()) "imdb_$ttId" else "ext_${norm.replace(' ', '_')}",
                        title = title,
                        normalizedTitle = norm,
                        mediaType = if (isSeries) WatchlistMediaType.SERIES else WatchlistMediaType.MOVIE,
                        year = work.optString("datePublished", "").take(4).filter { it.isDigit() },
                        genre = if (isSeries) "TV Series" else "Movie",
                        posterUrl = poster,
                        isInDrive = false
                    ),
                    popularity = 22.0,
                    isPersonFilmographyHit = true
                )
            )
        }
    }

    // =========================================================================
    // MERGE, DEDUPLICATION & RANKING ACROSS ALL 7 PROVIDERS
    // =========================================================================
    private fun mergeAndRankOnlineCandidates(
        rawCandidates: List<ScoredCandidate>,
        intent: ParsedSearchIntent,
        effectiveSubject: String
    ): List<GlobalSearchResult> {
        if (rawCandidates.isEmpty()) return emptyList()

        val filteredByType = if (intent.mediaTypeHint != null) {
            rawCandidates.filter { it.result.mediaType == intent.mediaTypeHint }.ifEmpty { rawCandidates }
        } else {
            rawCandidates
        }

        val mergedMap = LinkedHashMap<String, ScoredCandidate>(filteredByType.size)
        for (cand in filteredByType) {
            val item = cand.result
            val normKey = WatchlistManager.normalizeTitle(item.title).ifBlank { item.normalizedTitle }
            if (normKey.isBlank()) continue
            val dedupKey = "${normKey}_${item.mediaType.name}"

            val existing = mergedMap[dedupKey]
            if (existing == null) {
                mergedMap[dedupKey] = cand.copy(result = item.copy(normalizedTitle = normKey))
            } else {
                val base = existing.result
                val winnerId = if (base.id.startsWith("tmdb_")) base.id
                else if (item.id.startsWith("tmdb_")) item.id
                else if (base.id.startsWith("imdb_tt")) base.id
                else if (item.id.startsWith("imdb_tt")) item.id
                else base.id

                val winnerPoster = base.posterUrl.ifBlank { item.posterUrl }
                val winnerBackdrop = base.backdropUrl.ifBlank { item.backdropUrl }
                val winnerOverview = base.overview.ifBlank { item.overview }
                val winnerYear = base.year.ifBlank { item.year }
                val winnerRating = base.rating.ifBlank { item.rating }
                val winnerGenre = if (base.genre != "Movie" && base.genre != "TV Series" && base.genre.isNotBlank()) {
                    base.genre
                } else {
                    item.genre.ifBlank { base.genre }
                }

                mergedMap[dedupKey] = ScoredCandidate(
                    result = base.copy(
                        id = winnerId,
                        normalizedTitle = normKey,
                        posterUrl = winnerPoster,
                        backdropUrl = winnerBackdrop,
                        overview = winnerOverview,
                        year = winnerYear,
                        rating = winnerRating,
                        genre = winnerGenre
                    ),
                    popularity = maxOf(existing.popularity, cand.popularity),
                    providerCount = existing.providerCount + 1,
                    isPersonFilmographyHit = existing.isPersonFilmographyHit || cand.isPersonFilmographyHit
                )
            }
        }

        val normSubject = WatchlistManager.normalizeTitle(effectiveSubject)
        val sorted = mergedMap.values.sortedWith(
            compareByDescending<ScoredCandidate> { sc ->
                val n = sc.result.normalizedTitle
                when {
                    normSubject.isNotBlank() && n == normSubject -> 4
                    normSubject.isNotBlank() && n.startsWith(normSubject) -> 3
                    sc.isPersonFilmographyHit -> 2
                    normSubject.isNotBlank() && n.contains(normSubject) -> 1
                    else -> 0
                }
            }
                .thenByDescending { sc ->
                    if (intent.genreLabels.isNotEmpty() &&
                        intent.genreLabels.any { g -> sc.result.genre.contains(g, ignoreCase = true) }
                    ) 1 else 0
                }
                .thenByDescending { sc -> if (sc.result.posterUrl.isNotBlank()) 1 else 0 }
                .thenByDescending { it.providerCount }
                .thenByDescending { it.popularity }
                .thenByDescending { it.result.rating.toDoubleOrNull() ?: 0.0 }
        )

        return sorted.map { it.result }.take(45)
    }

    /**
     * Merges user's local Google Drive catalog with external online search results,
     * ensuring titles present in Drive are marked as playable, enriched, and non-duplicated.
     */
    fun mergeDriveAndOnlineResults(
        query: String,
        driveMovies: List<Movie>,
        driveSeries: List<TvSeries>,
        onlineResults: List<GlobalSearchResult>
    ): List<GlobalSearchResult> {
        val driveMatches = searchLocalDriveCatalog(query, driveMovies, driveSeries).toMutableList()
        val matchedDriveMovieIds = driveMatches.mapNotNull { it.driveMovie?.id }.toMutableSet()
        val matchedDriveSeriesIds = driveMatches.mapNotNull { it.driveSeries?.id }.toMutableSet()
        val driveNormalizedKeys = driveMatches.mapNotNull {
            it.normalizedTitle.takeIf { n -> n.isNotBlank() }?.let { norm -> "${norm}_${it.mediaType.name}" }
        }.toMutableSet()

        // Deduplicate and merge online results against Drive catalog
        val mergedOnline = mutableListOf<GlobalSearchResult>()
        val seenOnlineNorms = HashSet<String>()

        for (online in onlineResults) {
            val normOnline = WatchlistManager.normalizeTitle(online.title)
            if (normOnline.isBlank()) continue

            // 4-tier matching against local Drive Movies & TV Series
            val matchingMovie = if (online.mediaType != WatchlistMediaType.SERIES) {
                DriveCatalogMatcher.findMatchingDriveMovie(driveMovies, online.id, online.title)
            } else null
            val matchingSeries = if (matchingMovie == null && online.mediaType != WatchlistMediaType.MOVIE) {
                DriveCatalogMatcher.findMatchingDriveSeries(driveSeries, online.id, online.title)
            } else null

            if (matchingMovie != null) {
                val existingDriveIdx = driveMatches.indexOfFirst { it.id == matchingMovie.id }
                if (existingDriveIdx != -1) {
                    val current = driveMatches[existingDriveIdx]
                    driveMatches[existingDriveIdx] = current.copy(
                        posterUrl = if (current.posterUrl.isBlank()) online.posterUrl else current.posterUrl,
                        backdropUrl = if (current.backdropUrl.isBlank()) online.backdropUrl else current.backdropUrl,
                        year = if (current.year.isBlank()) online.year else current.year,
                        overview = if (current.overview.isBlank()) online.overview else current.overview,
                        rating = if (current.rating.isBlank()) online.rating else current.rating,
                        genre = if (current.genre.isBlank()) online.genre else current.genre
                    )
                } else if (matchedDriveMovieIds.add(matchingMovie.id)) {
                    val thumb = matchingMovie.thumbnailUrl?.ifBlank { null } ?: online.posterUrl
                    val normMovie = WatchlistManager.normalizeTitle(matchingMovie.title)
                    driveNormalizedKeys.add("${normMovie}_MOVIE")
                    driveMatches.add(
                        GlobalSearchResult(
                            id = matchingMovie.id,
                            title = matchingMovie.title,
                            normalizedTitle = normMovie,
                            mediaType = WatchlistMediaType.MOVIE,
                            year = online.year.ifBlank { extractYear(matchingMovie.title) },
                            genre = matchingMovie.genre.ifBlank { online.genre },
                            overview = online.overview,
                            posterUrl = thumb.orEmpty(),
                            backdropUrl = online.backdropUrl,
                            rating = online.rating,
                            isInDrive = true,
                            driveMovie = matchingMovie,
                            driveSeries = null
                        )
                    )
                }
                continue
            }

            if (matchingSeries != null) {
                val existingDriveIdx = driveMatches.indexOfFirst { it.id == matchingSeries.id }
                if (existingDriveIdx != -1) {
                    val current = driveMatches[existingDriveIdx]
                    driveMatches[existingDriveIdx] = current.copy(
                        posterUrl = if (current.posterUrl.isBlank()) online.posterUrl else current.posterUrl,
                        backdropUrl = if (current.backdropUrl.isBlank()) online.backdropUrl else current.backdropUrl,
                        year = if (current.year.isBlank()) online.year else current.year,
                        overview = if (current.overview.isBlank()) online.overview else current.overview,
                        rating = if (current.rating.isBlank()) online.rating else current.rating,
                        genre = if (current.genre.isBlank()) online.genre else current.genre
                    )
                } else if (matchedDriveSeriesIds.add(matchingSeries.id)) {
                    val thumb = matchingSeries.posterUrl?.ifBlank { null }
                        ?: matchingSeries.backdropUrl?.ifBlank { null }
                        ?: online.posterUrl.ifBlank { null }
                        ?: matchingSeries.thumbnailUrl
                    val normSeries = WatchlistManager.normalizeTitle(matchingSeries.title)
                    driveNormalizedKeys.add("${normSeries}_SERIES")
                    driveMatches.add(
                        GlobalSearchResult(
                            id = matchingSeries.id,
                            title = matchingSeries.title,
                            normalizedTitle = normSeries,
                            mediaType = WatchlistMediaType.SERIES,
                            year = online.year.ifBlank { extractYear(matchingSeries.title) },
                            genre = matchingSeries.genre.ifBlank { online.genre },
                            overview = online.overview.ifBlank { matchingSeries.synopsis },
                            posterUrl = thumb.orEmpty(),
                            backdropUrl = online.backdropUrl.ifBlank { matchingSeries.backdropUrl.orEmpty() },
                            rating = online.rating.ifBlank { matchingSeries.ratingBadge },
                            isInDrive = true,
                            driveMovie = null,
                            driveSeries = matchingSeries
                        )
                    )
                }
                continue
            }

            // Truly not present in Google Drive: suppress duplicate "Not in Drive" cards for Drive titles
            val key = "${normOnline}_${online.mediaType.name}"
            if (!driveNormalizedKeys.contains(key) && seenOnlineNorms.add(key)) {
                mergedOnline.add(online.copy(isInDrive = false))
            }
        }

        // Combine: Drive matches first, then external online matches with 4-tier canonical deduplication
        val combined = ArrayList<GlobalSearchResult>(driveMatches.size + mergedOnline.size)
        combined.addAll(driveMatches)
        combined.addAll(mergedOnline)

        val dedupedMap = LinkedHashMap<String, GlobalSearchResult>(combined.size)
        for (item in combined) {
            val norm = item.normalizedTitle.ifBlank { WatchlistManager.normalizeTitle(item.title) }
            val key = when {
                item.driveMovie != null -> "drive_movie_${item.driveMovie.id}"
                item.driveSeries != null -> "drive_series_${item.driveSeries.id}"
                else -> "norm_${item.mediaType.name}_${norm.ifBlank { item.id }}"
            }
            val existing = dedupedMap[key]
            if (existing == null) {
                dedupedMap[key] = item
            } else {
                val winner = if (!existing.isInDrive && item.isInDrive) item
                else if (existing.posterUrl.isBlank() && item.posterUrl.isNotBlank()) item
                else existing
                dedupedMap[key] = winner
            }
        }
        return dedupedMap.values.toList()
    }

    // =========================================================================
    // DISCOVER HUB FEEDS (15m TTL CACHE) & PAGINATED SUB-PAGES (1..30)
    // =========================================================================

    /**
     * Fetches the 4 primary Discover shelves concurrently with a 15-minute TTL cache,
     * guarantees Popular vs Top Rated separation, and reconciles against Google Drive media.
     */
    suspend fun fetchDiscoverFeeds(
        driveMovies: List<Movie>,
        driveSeries: List<TvSeries>,
        forceRefresh: Boolean = false
    ): DiscoverFeedsBundle = withContext(Dispatchers.IO) {
        if (forceRefresh) {
            invalidateDiscoverCache()
        } else {
            val now = System.currentTimeMillis()
            val cached = cachedDiscoverBundle
            if (cached != null && (now - cached.fetchedAtMs) < DISCOVER_CACHE_TTL_MS) {
                return@withContext reconcileDiscoverBundle(cached, driveMovies, driveSeries)
            }
        }

        val bundle = coroutineScope {
            val popularMoviesJob = async { fetchDiscoverRawPage("popular_movies", null, 1) }
            val topRatedMoviesJob = async { fetchDiscoverRawPage("top_rated_movies", null, 1) }
            val popularSeriesJob = async { fetchDiscoverRawPage("popular_series", null, 1) }
            val topRatedSeriesJob = async { fetchDiscoverRawPage("top_rated_series", null, 1) }

            val popMovies = popularMoviesJob.await()
            var topMovies = excludeCrossShelfDuplicates(
                primary = popMovies,
                secondary = topRatedMoviesJob.await()
            )
            if (topMovies.size < 12) {
                val page2TopMovies = fetchDiscoverRawPage("top_rated_movies", null, 2)
                topMovies = deduplicateDiscoverResults(
                    topMovies + excludeCrossShelfDuplicates(popMovies, page2TopMovies)
                )
            }

            val popSeries = popularSeriesJob.await()
            var topSeries = excludeCrossShelfDuplicates(
                primary = popSeries,
                secondary = topRatedSeriesJob.await()
            )
            if (topSeries.size < 12) {
                val page2TopSeries = fetchDiscoverRawPage("top_rated_series", null, 2)
                topSeries = deduplicateDiscoverResults(
                    topSeries + excludeCrossShelfDuplicates(popSeries, page2TopSeries)
                )
            }

            DiscoverFeedsBundle(
                popularMovies = popMovies,
                topRatedMovies = topMovies,
                popularSeries = popSeries,
                topRatedSeries = topSeries,
                fetchedAtMs = System.currentTimeMillis()
            )
        }

        val hasAnyResults = bundle.popularMovies.isNotEmpty() ||
            bundle.topRatedMovies.isNotEmpty() ||
            bundle.popularSeries.isNotEmpty() ||
            bundle.topRatedSeries.isNotEmpty()

        if (hasAnyResults) {
            cachedDiscoverBundle = bundle
        }

        return@withContext reconcileDiscoverBundle(bundle, driveMovies, driveSeries)
    }

    private fun excludeCrossShelfDuplicates(
        primary: List<GlobalSearchResult>,
        secondary: List<GlobalSearchResult>
    ): List<GlobalSearchResult> {
        if (primary.isEmpty() || secondary.isEmpty()) return secondary
        val primaryIds = HashSet<String>(primary.size)
        val primaryNorms = HashSet<String>(primary.size)
        for (item in primary) {
            val cleanId = item.id.trim()
            if (cleanId.isNotBlank()) primaryIds.add(cleanId)
            val norm = item.normalizedTitle.ifBlank { WatchlistManager.normalizeTitle(item.title) }
            if (norm.isNotBlank()) primaryNorms.add(norm)
        }
        return secondary.filterNot { candidate ->
            val cid = candidate.id.trim()
            val cnorm = candidate.normalizedTitle.ifBlank { WatchlistManager.normalizeTitle(candidate.title) }
            (cid.isNotBlank() && cid in primaryIds) || (cnorm.isNotBlank() && cnorm in primaryNorms)
        }
    }

    /**
     * Fetches a single paginated Discover page (`1..30`) for a given [feedKey] and optional
     * [genreId], falling back cleanly to Cinemeta / TVMaze and reconciling against Drive media.
     */
    suspend fun fetchDiscoverPage(
        feedKey: String,
        genreId: Int? = null,
        page: Int = 1,
        driveMovies: List<Movie>,
        driveSeries: List<TvSeries>
    ): List<GlobalSearchResult> = withContext(Dispatchers.IO) {
        val safePage = page.coerceIn(1, 30)
        val raw = fetchDiscoverRawPage(feedKey, genreId, safePage)
        reconcileDiscoverList(raw, driveMovies, driveSeries)
    }

    private suspend fun fetchDiscoverRawPage(
        feedKey: String,
        genreId: Int?,
        safePage: Int
    ): List<GlobalSearchResult> = withTimeoutOrNull(7500L) {
        val effectiveFeedKey = if (feedKey == "trending_movies") "popular_movies" else feedKey
        val cacheKey = "$effectiveFeedKey:${genreId ?: -1}:$safePage"
        val now = System.currentTimeMillis()
        discoverPageCache[cacheKey]?.let { (cachedAt, cachedItems) ->
            if ((now - cachedAt) < DISCOVER_CACHE_TTL_MS && cachedItems.isNotEmpty()) {
                return@withTimeoutOrNull cachedItems
            }
        }

        val isTv = effectiveFeedKey == "popular_series" ||
            effectiveFeedKey == "top_rated_series" ||
            effectiveFeedKey == "genre_series"

        val tmdbUrl = when (effectiveFeedKey) {
            "popular_movies" ->
                "https://api.themoviedb.org/3/movie/popular?api_key=$TMDB_API_KEY&language=en-US&page=$safePage"
            "top_rated_movies" ->
                "https://api.themoviedb.org/3/movie/top_rated?api_key=$TMDB_API_KEY&language=en-US&page=$safePage"
            "popular_series" ->
                "https://api.themoviedb.org/3/tv/popular?api_key=$TMDB_API_KEY&language=en-US&page=$safePage"
            "top_rated_series" ->
                "https://api.themoviedb.org/3/tv/top_rated?api_key=$TMDB_API_KEY&language=en-US&page=$safePage"
            "genre_movies" -> {
                val gParam = genreId?.let { "&with_genres=$it" }.orEmpty()
                "https://api.themoviedb.org/3/discover/movie?api_key=$TMDB_API_KEY&language=en-US&sort_by=popularity.desc&include_adult=false&vote_count.gte=40$gParam&page=$safePage"
            }
            "genre_series" -> {
                val gParam = genreId?.let { "&with_genres=$it" }.orEmpty()
                "https://api.themoviedb.org/3/discover/tv?api_key=$TMDB_API_KEY&language=en-US&sort_by=popularity.desc&include_adult=false&vote_count.gte=30$gParam&page=$safePage"
            }
            else ->
                "https://api.themoviedb.org/3/movie/popular?api_key=$TMDB_API_KEY&language=en-US&page=$safePage"
        }

        var providerUsed = "tmdb"
        val tmdbHits = withTimeoutOrNull(2800L) {
            parseTmdbArrayResponse(tmdbUrl, isTv = isTv, genreFilter = emptyList())
                .map { it.result }
        }.orEmpty()

        val resolved = if (tmdbHits.isNotEmpty()) {
            deduplicateDiscoverResults(tmdbHits)
        } else {
            val cinSkip = (safePage - 1) * 20
            val fallbackHits = when (effectiveFeedKey) {
                "popular_movies" -> {
                    providerUsed = "cinemeta_top"
                    val cinUrl = if (safePage == 1) {
                        "https://v3-cinemeta.strem.io/catalog/movie/top.json"
                    } else {
                        "https://v3-cinemeta.strem.io/catalog/movie/top/skip=$cinSkip.json"
                    }
                    fetchCinemetaCatalog(
                        url = cinUrl,
                        mediaType = WatchlistMediaType.MOVIE
                    ).map { it.result }
                }
                "top_rated_movies" -> {
                    providerUsed = "cinemeta_imdbRating"
                    val cinUrl = if (safePage == 1) {
                        "https://v3-cinemeta.strem.io/catalog/movie/imdbRating.json"
                    } else {
                        "https://v3-cinemeta.strem.io/catalog/movie/imdbRating/skip=$cinSkip.json"
                    }
                    val rawRated = fetchCinemetaCatalog(
                        url = cinUrl,
                        mediaType = WatchlistMediaType.MOVIE
                    ).map { it.result }
                    val sortedRated = sortByImdbRatingDescending(rawRated)
                    if (sortedRated.isNotEmpty()) {
                        sortedRated
                    } else {
                        providerUsed = "tmdb_discover_top_rated"
                        val discoverTopUrl =
                            "https://api.themoviedb.org/3/discover/movie?api_key=$TMDB_API_KEY&language=en-US&sort_by=vote_average.desc&vote_count.gte=500&page=$safePage"
                        parseTmdbArrayResponse(discoverTopUrl, isTv = false, genreFilter = emptyList())
                            .map { it.result }
                    }
                }
                "popular_series" -> {
                    providerUsed = "cinemeta_series_top"
                    val cinUrl = if (safePage == 1) {
                        "https://v3-cinemeta.strem.io/catalog/series/top.json"
                    } else {
                        "https://v3-cinemeta.strem.io/catalog/series/top/skip=$cinSkip.json"
                    }
                    val cinHits = fetchCinemetaCatalog(
                        url = cinUrl,
                        mediaType = WatchlistMediaType.SERIES
                    ).map { it.result }
                    if (cinHits.isNotEmpty()) {
                        cinHits
                    } else {
                        providerUsed = "tvmaze"
                        fetchTvMazeShowsPage(
                            pageOneIndexed = safePage,
                            genreFilterLabel = null
                        )
                    }
                }
                "top_rated_series" -> {
                    providerUsed = "cinemeta_series_imdbRating"
                    val cinUrl = if (safePage == 1) {
                        "https://v3-cinemeta.strem.io/catalog/series/imdbRating.json"
                    } else {
                        "https://v3-cinemeta.strem.io/catalog/series/imdbRating/skip=$cinSkip.json"
                    }
                    val rawRated = fetchCinemetaCatalog(
                        url = cinUrl,
                        mediaType = WatchlistMediaType.SERIES
                    ).map { it.result }
                    sortByImdbRatingDescending(rawRated)
                }
                "genre_movies" -> {
                    providerUsed = "cinemeta_genre_movie"
                    val label = genreId?.let { TMDB_GENRE_ID_TO_NAME[it] }
                    if (!label.isNullOrBlank()) {
                        val encodedGenre = java.net.URLEncoder.encode(label, "UTF-8").replace("+", "%20")
                        val cinUrl = if (safePage == 1) {
                            "https://v3-cinemeta.strem.io/catalog/movie/top/genre=$encodedGenre.json"
                        } else {
                            "https://v3-cinemeta.strem.io/catalog/movie/top/genre=$encodedGenre&skip=$cinSkip.json"
                        }
                        fetchCinemetaCatalog(
                            url = cinUrl,
                            mediaType = WatchlistMediaType.MOVIE
                        ).map { it.result }
                    } else {
                        val cinUrl = if (safePage == 1) {
                            "https://v3-cinemeta.strem.io/catalog/movie/top.json"
                        } else {
                            "https://v3-cinemeta.strem.io/catalog/movie/top/skip=$cinSkip.json"
                        }
                        fetchCinemetaCatalog(
                            url = cinUrl,
                            mediaType = WatchlistMediaType.MOVIE
                        ).map { it.result }
                    }
                }
                "genre_series" -> {
                    providerUsed = "cinemeta_genre_series"
                    val label = genreId?.let { TMDB_GENRE_ID_TO_NAME[it] }
                    val cinHits = if (!label.isNullOrBlank()) {
                        val encodedGenre = java.net.URLEncoder.encode(label, "UTF-8").replace("+", "%20")
                        val cinUrl = if (safePage == 1) {
                            "https://v3-cinemeta.strem.io/catalog/series/top/genre=$encodedGenre.json"
                        } else {
                            "https://v3-cinemeta.strem.io/catalog/series/top/genre=$encodedGenre&skip=$cinSkip.json"
                        }
                        fetchCinemetaCatalog(
                            url = cinUrl,
                            mediaType = WatchlistMediaType.SERIES
                        ).map { it.result }
                    } else emptyList()
                    if (cinHits.isNotEmpty()) {
                        cinHits
                    } else {
                        providerUsed = "tvmaze_genre"
                        fetchTvMazeShowsPage(
                            pageOneIndexed = safePage,
                            genreFilterLabel = label
                        )
                    }
                }
                else -> emptyList()
            }
            if (fallbackHits.isEmpty() && effectiveFeedKey.startsWith("top_rated")) {
                Log.w(TAG, "Discover top_rated feed=$effectiveFeedKey page=$safePage returned empty across TMDB and Cinemeta imdbRating")
            }
            deduplicateDiscoverResults(fallbackHits)
        }

        Log.d("DiscoverFeed", "feed=$effectiveFeedKey page=$safePage provider=$providerUsed count=${resolved.size}")
        if (resolved.isNotEmpty()) {
            discoverPageCache[cacheKey] = System.currentTimeMillis() to resolved
        }
        resolved
    } ?: emptyList()

    private fun sortByImdbRatingDescending(items: List<GlobalSearchResult>): List<GlobalSearchResult> {
        if (items.isEmpty()) return emptyList()
        val ratedOnly = items.filter { (it.rating.trim().toDoubleOrNull() ?: 0.0) > 0.0 }
        val base = if (ratedOnly.size >= 10) ratedOnly else items
        return base.sortedWith(
            compareByDescending<GlobalSearchResult> { it.rating.trim().toDoubleOrNull() ?: 0.0 }
                .thenByDescending { it.year.toIntOrNull() ?: 0 }
                .thenBy { it.title }
        )
    }

    private fun fetchTvMazeShowsPage(
        pageOneIndexed: Int,
        genreFilterLabel: String?
    ): List<GlobalSearchResult> {
        val out = mutableListOf<GlobalSearchResult>()
        try {
            val safeOneBased = pageOneIndexed.coerceAtLeast(1)
            val tvMazePage = if (genreFilterLabel.isNullOrBlank()) {
                (safeOneBased - 1) / 5
            } else {
                safeOneBased - 1
            }
            val url = "https://api.tvmaze.com/shows?page=$tvMazePage"
            val body = executeGet(url) ?: return emptyList()
            val array = JSONArray(body)
            val startIndex = if (genreFilterLabel.isNullOrBlank()) ((safeOneBased - 1) % 5) * 40 else 0
            val endIndex = if (genreFilterLabel.isNullOrBlank()) {
                minOf(array.length(), startIndex + 40)
            } else {
                array.length()
            }
            for (i in startIndex until endIndex) {
                val show = array.optJSONObject(i) ?: continue
                val showId = show.optLong("id", -1L)
                val title = show.optString("name").trim()
                if (showId <= 0L || title.isBlank()) continue
                val norm = WatchlistManager.normalizeTitle(title)
                if (norm.isBlank()) continue

                val genresArr = show.optJSONArray("genres")
                val genresList = mutableListOf<String>()
                if (genresArr != null) {
                    for (g in 0 until genresArr.length()) {
                        val valStr = genresArr.optString(g).trim()
                        if (valStr.isNotBlank()) genresList.add(valStr)
                    }
                }
                if (!genreFilterLabel.isNullOrBlank() &&
                    genresList.none { it.contains(genreFilterLabel, ignoreCase = true) || genreFilterLabel.contains(it, ignoreCase = true) }
                ) {
                    continue
                }

                val imageObj = show.optJSONObject("image")
                val poster = imageObj?.optString("original", "").orEmpty()
                    .ifBlank { imageObj?.optString("medium", "").orEmpty() }
                val ratingVal = show.optJSONObject("rating")?.optDouble("average", 0.0) ?: 0.0
                val rating = if (ratingVal > 0.0) String.format(Locale.US, "%.1f", ratingVal) else ""
                val year = show.optString("premiered", "").take(4).filter { it.isDigit() }
                val overview = cleanHtmlText(show.optString("summary", ""))

                out.add(
                    GlobalSearchResult(
                        id = "ext_tvmaze_$showId",
                        title = title,
                        normalizedTitle = norm,
                        mediaType = WatchlistMediaType.SERIES,
                        year = year,
                        genre = genresList.take(3).joinToString(", ").ifBlank { "TV Series" },
                        overview = overview,
                        posterUrl = poster,
                        rating = rating,
                        isInDrive = false
                    )
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "TVMaze shows page=$pageOneIndexed error: ${e.message}")
        }
        return out
    }

    private fun deduplicateDiscoverResults(items: List<GlobalSearchResult>): List<GlobalSearchResult> {
        if (items.isEmpty()) return emptyList()
        val deduped = LinkedHashMap<String, GlobalSearchResult>(items.size)
        for (item in items) {
            val norm = item.normalizedTitle.ifBlank { WatchlistManager.normalizeTitle(item.title) }.ifBlank { item.id }
            val key = "${norm}_${item.mediaType.name}"
            if (!deduped.containsKey(key)) {
                deduped[key] = item.copy(normalizedTitle = norm)
            }
        }
        return deduped.values.toList()
    }

    private fun reconcileDiscoverBundle(
        bundle: DiscoverFeedsBundle,
        driveMovies: List<Movie>,
        driveSeries: List<TvSeries>
    ): DiscoverFeedsBundle {
        return bundle.copy(
            popularMovies = reconcileDiscoverList(bundle.popularMovies, driveMovies, driveSeries),
            topRatedMovies = reconcileDiscoverList(bundle.topRatedMovies, driveMovies, driveSeries),
            popularSeries = reconcileDiscoverList(bundle.popularSeries, driveMovies, driveSeries),
            topRatedSeries = reconcileDiscoverList(bundle.topRatedSeries, driveMovies, driveSeries)
        )
    }

    private fun reconcileDiscoverList(
        items: List<GlobalSearchResult>,
        driveMovies: List<Movie>,
        driveSeries: List<TvSeries>
    ): List<GlobalSearchResult> {
        if (items.isEmpty()) return emptyList()
        if (driveMovies.isEmpty() && driveSeries.isEmpty()) return items

        val movieByNorm = HashMap<String, Movie>(driveMovies.size)
        for (m in driveMovies) {
            val norm = WatchlistManager.normalizeTitle(m.title)
            if (norm.isNotBlank()) movieByNorm.putIfAbsent(norm, m)
        }
        val seriesByNorm = HashMap<String, TvSeries>(driveSeries.size)
        for (s in driveSeries) {
            val norm = WatchlistManager.normalizeTitle(s.title)
            if (norm.isNotBlank()) seriesByNorm.putIfAbsent(norm, s)
        }

        return items.map { item ->
            val norm = item.normalizedTitle.ifBlank { WatchlistManager.normalizeTitle(item.title) }
            if (item.mediaType == WatchlistMediaType.SERIES) {
                val matchedSeries = seriesByNorm[norm]
                    ?: DriveCatalogMatcher.findMatchingDriveSeries(driveSeries, item.id, item.title)
                if (matchedSeries != null) {
                    val bestPoster = item.posterUrl.ifBlank {
                        matchedSeries.posterUrl?.ifBlank { null }
                            ?: matchedSeries.backdropUrl?.ifBlank { null }
                            ?: matchedSeries.thumbnailUrl.orEmpty()
                    }
                    item.copy(
                        id = matchedSeries.id,
                        isInDrive = true,
                        driveSeries = matchedSeries,
                        driveMovie = null,
                        posterUrl = bestPoster,
                        backdropUrl = item.backdropUrl.ifBlank { matchedSeries.backdropUrl.orEmpty() },
                        overview = item.overview.ifBlank { matchedSeries.synopsis },
                        rating = item.rating.ifBlank { matchedSeries.ratingBadge }
                    )
                } else item
            } else {
                val matchedMovie = movieByNorm[norm]
                    ?: DriveCatalogMatcher.findMatchingDriveMovie(driveMovies, item.id, item.title)
                if (matchedMovie != null) {
                    val bestPoster = item.posterUrl.ifBlank { matchedMovie.thumbnailUrl.orEmpty() }
                    item.copy(
                        id = matchedMovie.id,
                        isInDrive = true,
                        driveMovie = matchedMovie,
                        driveSeries = null,
                        posterUrl = bestPoster
                    )
                } else item
            }
        }
    }

    private fun executeGet(
        url: String,
        headers: Map<String, String> = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 14) Clotube/3.7",
            "Accept" to "application/json"
        )
    ): String? {
        return try {
            val builder = Request.Builder().url(url)
            for ((k, v) in headers) {
                builder.header(k, v)
            }
            httpClient.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.string()?.takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }
}
