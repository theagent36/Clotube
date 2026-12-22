package com.clotube.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.clotube.app.data.TmdbKeyPreferences
import com.clotube.app.data.WatchlistManager
import com.clotube.app.data.metadata.DiscoverFeedsBundle
import com.clotube.app.data.metadata.DiscoverGenreCapsule
import com.clotube.app.data.metadata.GlobalCatalogSearchEngine
import com.clotube.app.data.metadata.GlobalSearchResult
import com.clotube.app.data.metadata.OnlineMetadataResolver
import com.clotube.app.model.WatchlistMediaType
import com.clotube.app.model.WatchlistStatus
import com.clotube.app.ui.components.WatchlistBookmarkButton
import com.clotube.app.ui.components.WatchlistStatusBottomSheet
import com.clotube.app.ui.components.WatchlistStatusPill
import com.clotube.app.ui.theme.AccentBlue
import com.clotube.app.ui.theme.AccentPrimary
import com.clotube.app.ui.theme.CanvasDeep
import com.clotube.app.ui.theme.SurfaceBorder
import com.clotube.app.ui.theme.SurfaceElevated
import com.clotube.app.ui.theme.TextPrimary
import com.clotube.app.ui.theme.TextSecondary
import com.clotube.app.ui.theme.TextTertiary
import com.clotube.app.viewmodel.VideoViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private data class WatchlistExclusionKeys(
    val excludedIds: Set<String>,
    val excludedNormTitles: Set<String>
)

private fun buildWatchlistExclusionKeys(): WatchlistExclusionKeys {
    val activeEntries = WatchlistManager.getActiveItems(null)
    val ids = HashSet<String>(activeEntries.size * 2)
    val norms = HashSet<String>(activeEntries.size)
    for (entry in activeEntries) {
        val rawId = entry.id.trim()
        if (rawId.isNotBlank()) {
            ids.add(rawId)
            val unprefixed = rawId.removePrefix("drive_").trim()
            if (unprefixed.isNotBlank()) ids.add(unprefixed)
        }
        val norm = WatchlistManager.normalizeTitle(entry.title)
        if (norm.isNotBlank()) norms.add(norm)
    }
    return WatchlistExclusionKeys(excludedIds = ids, excludedNormTitles = norms)
}

private fun GlobalSearchResult.isExcludedByWatchlist(
    excludedIds: Set<String>,
    excludedNormTitles: Set<String>
): Boolean {
    if (excludedIds.isEmpty() && excludedNormTitles.isEmpty()) return false
    val rawId = id.trim()
    if (rawId.isNotBlank() && (rawId in excludedIds || rawId.removePrefix("drive_") in excludedIds)) return true
    driveMovie?.let { dm ->
        if (dm.id in excludedIds) return true
        val dmNorm = WatchlistManager.normalizeTitle(dm.title)
        if (dmNorm.isNotBlank() && dmNorm in excludedNormTitles) return true
    }
    driveSeries?.let { ds ->
        if (ds.id in excludedIds) return true
        val dsNorm = WatchlistManager.normalizeTitle(ds.title)
        if (dsNorm.isNotBlank() && dsNorm in excludedNormTitles) return true
    }
    val norm = WatchlistManager.normalizeTitle(title)
    return norm.isNotBlank() && norm in excludedNormTitles
}

/**
 * Compact, dismissible Obsidian Cinema reminder banner prompting the user to add or fix
 * their personal BYOK TMDB API key in Settings. Non-blocking replacement for modal popups.
 */
@Composable
fun TmdbKeyHintBanner(
    isAuthError: Boolean,
    authErrorMessage: String?,
    compactContextText: String,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = if (isAuthError) Color(0x66F59E0B) else AccentBlue.copy(alpha = 0.45f)
    val iconTint = if (isAuthError) Color(0xFFF59E0B) else AccentBlue
    val messageText = if (isAuthError) {
        "TMDB key rejected (${authErrorMessage?.ifBlank { "401" } ?: "401"})"
    } else {
        compactContextText
    }
    val actionLabel = if (isAuthError) "Fix Key →" else "Add Key →"

    Surface(
        onClick = onOpenSettings,
        shape = RoundedCornerShape(10.dp),
        color = SurfaceElevated,
        border = BorderStroke(0.5.dp, borderColor),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Key,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = messageText,
                color = if (isAuthError) TextPrimary else TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = actionLabel,
                color = AccentBlue,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(24.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss TMDB reminder",
                    tint = TextSecondary,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

/**
 * Global OTT Discover hub featuring top Search bar pill, Genre Filter Capsules,
 * 4 distinct curated horizontal carousels (Popular Movies, Top Rated Movies, Popular Series,
 * Top Rated Series), Drive availability badges, reactive Watchlist exclusion, and paginated drill-downs.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverScreen(
    viewModel: VideoViewModel,
    onPlayMovie: (String) -> Unit,
    onNavigateToSeriesDetail: (String) -> Unit,
    onOpenViewAll: (feedKey: String, title: String, genreId: Int?) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSearch: () -> Unit = {},
    onOpenTitleDetail: ((GlobalSearchResult) -> Unit)? = null,
    onOpenTmdbSettings: () -> Unit = {}
) {
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val driveMovies by viewModel.moviesList.collectAsState()
    val driveSeries by viewModel.seriesList.collectAsState()
    val savedCred by TmdbKeyPreferences.credentialState.collectAsState()
    val authError by TmdbKeyPreferences.authErrorState.collectAsState()
    val needsTmdbKey = savedCred.isBlank() || authError != null
    var isBannerDismissed by rememberSaveable(authError) { mutableStateOf(false) }
    val revision = WatchlistManager.watchlistRevision
    val exclusionKeys = remember(revision) { buildWatchlistExclusionKeys() }

    var selectedGenreLabel by rememberSaveable { mutableStateOf("All") }
    val selectedGenre = remember(selectedGenreLabel) {
        GlobalCatalogSearchEngine.DISCOVER_GENRES.firstOrNull { it.label == selectedGenreLabel }
            ?: GlobalCatalogSearchEngine.DISCOVER_GENRES.first()
    }

    var feedsBundle by remember { mutableStateOf<DiscoverFeedsBundle?>(null) }
    var extraShelfItems by remember { mutableStateOf<Map<String, List<GlobalSearchResult>>>(emptyMap()) }
    var genreMovies by remember(selectedGenreLabel) { mutableStateOf<List<GlobalSearchResult>>(emptyList()) }
    var genreSeries by remember(selectedGenreLabel) { mutableStateOf<List<GlobalSearchResult>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var isRefreshing by remember { mutableStateOf(false) }

    var targetForBookmarkSheet by remember { mutableStateOf<GlobalSearchResult?>(null) }

    suspend fun loadDiscoverContent(forceRefresh: Boolean) {
        if (selectedGenre.label == "All") {
            if (feedsBundle == null) isLoading = true
            val bundle = GlobalCatalogSearchEngine.fetchDiscoverFeeds(
                driveMovies = driveMovies,
                driveSeries = driveSeries,
                forceRefresh = forceRefresh
            )
            feedsBundle = bundle
            if (forceRefresh) extraShelfItems = emptyMap()
            isLoading = false
        } else {
            isLoading = true
            coroutineScope {
                val moviesJob = async {
                    GlobalCatalogSearchEngine.fetchDiscoverPage(
                        feedKey = "genre_movies",
                        genreId = selectedGenre.movieGenreId,
                        page = 1,
                        driveMovies = driveMovies,
                        driveSeries = driveSeries
                    )
                }
                val seriesJob = async {
                    GlobalCatalogSearchEngine.fetchDiscoverPage(
                        feedKey = "genre_series",
                        genreId = selectedGenre.tvGenreId,
                        page = 1,
                        driveMovies = driveMovies,
                        driveSeries = driveSeries
                    )
                }
                genreMovies = moviesJob.await()
                genreSeries = seriesJob.await()
            }
            isLoading = false
        }
    }

    LaunchedEffect(selectedGenreLabel, driveMovies.size, driveSeries.size) {
        loadDiscoverContent(forceRefresh = false)
    }

    // Top up shelves silently (page 2..3) if Watchlist filtering drops any shelf below 10 visible items
    LaunchedEffect(selectedGenreLabel, feedsBundle, revision) {
        if (selectedGenre.label != "All") return@LaunchedEffect
        val bundle = feedsBundle ?: return@LaunchedEffect
        val baseShelves = mapOf(
            "popular_movies" to bundle.popularMovies,
            "top_rated_movies" to bundle.topRatedMovies,
            "popular_series" to bundle.popularSeries,
            "top_rated_series" to bundle.topRatedSeries
        )
        val keysNow = buildWatchlistExclusionKeys()
        baseShelves.forEach { (feedKey, baseList) ->
            val currentCombined = (baseList + extraShelfItems[feedKey].orEmpty())
                .filterNot { it.isExcludedByWatchlist(keysNow.excludedIds, keysNow.excludedNormTitles) }
            if (currentCombined.size < 10 && baseList.isNotEmpty()) {
                launch {
                    val extras = extraShelfItems[feedKey].orEmpty().toMutableList()
                    val seenKeys = (baseList + extras).mapTo(HashSet()) {
                        "${it.mediaType.name}_${WatchlistManager.normalizeTitle(it.title)}"
                    }
                    var visibleCount = currentCombined.size
                    for (page in 2..3) {
                        if (visibleCount >= 10) break
                        val pageItems = GlobalCatalogSearchEngine.fetchDiscoverPage(
                            feedKey = feedKey,
                            genreId = null,
                            page = page,
                            driveMovies = driveMovies,
                            driveSeries = driveSeries
                        )
                        if (pageItems.isEmpty()) break
                        for (candidate in pageItems) {
                            val normKey = "${candidate.mediaType.name}_${WatchlistManager.normalizeTitle(candidate.title)}"
                            if (seenKeys.add(normKey)) {
                                extras.add(candidate)
                                if (!candidate.isExcludedByWatchlist(keysNow.excludedIds, keysNow.excludedNormTitles)) {
                                    visibleCount++
                                }
                            }
                        }
                    }
                    extraShelfItems = extraShelfItems + (feedKey to extras.toList())
                }
            }
        }
    }

    fun handleCardTap(item: GlobalSearchResult) {
        if (item.overview.isNotBlank()) {
            OnlineMetadataResolver.seedOverviewHint(item.title, item.mediaType, item.overview)
        }
        if (onOpenTitleDetail != null) {
            onOpenTitleDetail(item)
            return
        }
        if (item.isInDrive) {
            if (item.mediaType == WatchlistMediaType.SERIES || item.driveSeries != null) {
                onNavigateToSeriesDetail(item.driveSeries?.id ?: item.id)
            } else {
                onPlayMovie(item.driveMovie?.id ?: item.id)
            }
        } else {
            targetForBookmarkSheet = item
        }
    }

    val pullRefreshState = rememberPullToRefreshState()
    LaunchedEffect(pullRefreshState) {
        var triggered = false
        snapshotFlow { pullRefreshState.distanceFraction }
            .map { it >= 1.0f }
            .distinctUntilChanged()
            .collect { past ->
                if (past && !triggered) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    triggered = true
                } else if (!past) {
                    triggered = false
                }
            }
    }

    val bundle = feedsBundle ?: DiscoverFeedsBundle()
    val filteredPopularMovies = remember(bundle.popularMovies, extraShelfItems["popular_movies"], exclusionKeys) {
        (bundle.popularMovies + extraShelfItems["popular_movies"].orEmpty())
            .filterNot { it.isExcludedByWatchlist(exclusionKeys.excludedIds, exclusionKeys.excludedNormTitles) }
    }
    val filteredTopRatedMovies = remember(bundle.topRatedMovies, extraShelfItems["top_rated_movies"], exclusionKeys) {
        (bundle.topRatedMovies + extraShelfItems["top_rated_movies"].orEmpty())
            .filterNot { it.isExcludedByWatchlist(exclusionKeys.excludedIds, exclusionKeys.excludedNormTitles) }
    }
    val filteredPopularSeries = remember(bundle.popularSeries, extraShelfItems["popular_series"], exclusionKeys) {
        (bundle.popularSeries + extraShelfItems["popular_series"].orEmpty())
            .filterNot { it.isExcludedByWatchlist(exclusionKeys.excludedIds, exclusionKeys.excludedNormTitles) }
    }
    val filteredTopRatedSeries = remember(bundle.topRatedSeries, extraShelfItems["top_rated_series"], exclusionKeys) {
        (bundle.topRatedSeries + extraShelfItems["top_rated_series"].orEmpty())
            .filterNot { it.isExcludedByWatchlist(exclusionKeys.excludedIds, exclusionKeys.excludedNormTitles) }
    }
    val filteredGenreMovies = remember(genreMovies, exclusionKeys) {
        genreMovies.filterNot {
            it.isExcludedByWatchlist(exclusionKeys.excludedIds, exclusionKeys.excludedNormTitles)
        }
    }
    val filteredGenreSeries = remember(genreSeries, exclusionKeys) {
        genreSeries.filterNot {
            it.isExcludedByWatchlist(exclusionKeys.excludedIds, exclusionKeys.excludedNormTitles)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CanvasDeep)
            .statusBarsPadding()
    ) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            state = pullRefreshState,
            onRefresh = {
                coroutineScope.launch {
                    isRefreshing = true
                    loadDiscoverContent(forceRefresh = true)
                    isRefreshing = false
                }
            },
            indicator = {
                if (isRefreshing || pullRefreshState.distanceFraction > 0.05f) {
                    PullToRefreshDefaults.Indicator(
                        state = pullRefreshState,
                        isRefreshing = isRefreshing,
                        color = AccentBlue,
                        containerColor = SurfaceElevated,
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            },
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 10.dp, bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Top Search Bar Pill -> Launches full Global SearchScreen
                item(key = "discover_search_bar") {
                    Surface(
                        onClick = onOpenSearch,
                        shape = RoundedCornerShape(14.dp),
                        color = SurfaceElevated,
                        border = BorderStroke(1.dp, SurfaceBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(48.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search",
                                tint = AccentBlue,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Search movies, series, actors...",
                                color = TextTertiary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Genre Filter Capsules Row
                item(key = "discover_genre_capsules") {
                    DiscoverGenreCapsulesRow(
                        genres = GlobalCatalogSearchEngine.DISCOVER_GENRES,
                        selectedGenre = selectedGenre,
                        onSelectGenre = { capsule ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedGenreLabel = capsule.label
                        }
                    )
                }

                // Non-blocking BYOK TMDB reminder banner
                if (needsTmdbKey && !isBannerDismissed) {
                    item(key = "discover_tmdb_key_banner") {
                        TmdbKeyHintBanner(
                            isAuthError = authError != null,
                            authErrorMessage = authError,
                            compactContextText = "Add a free TMDB key for full catalog & genre feeds",
                            onOpenSettings = onOpenTmdbSettings,
                            onDismiss = { isBannerDismissed = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    }
                }

                if (isLoading && ((selectedGenre.label == "All" && feedsBundle == null) ||
                            (selectedGenre.label != "All" && genreMovies.isEmpty() && genreSeries.isEmpty()))
                ) {
                    item(key = "discover_loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(300.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(34.dp),
                                    color = AccentBlue,
                                    strokeWidth = 2.5.dp
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Loading Discover catalog...",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                } else if (selectedGenre.label == "All") {
                    val shelves = listOf(
                        Triple("popular_movies", "Popular Movies", filteredPopularMovies),
                        Triple("top_rated_movies", "Top Rated Movies", filteredTopRatedMovies),
                        Triple("popular_series", "Popular Series", filteredPopularSeries),
                        Triple("top_rated_series", "Top Rated Series", filteredTopRatedSeries)
                    )
                    shelves.forEach { (feedKey, sectionTitle, itemsList) ->
                        if (itemsList.isNotEmpty()) {
                            item(key = "shelf_$feedKey") {
                                DiscoverShelfSection(
                                    title = sectionTitle,
                                    items = itemsList,
                                    watchlistRevision = revision,
                                    onViewAllClick = { onOpenViewAll(feedKey, sectionTitle, null) },
                                    onItemClick = { handleCardTap(it) },
                                    onBookmarkClick = { targetForBookmarkSheet = it }
                                )
                            }
                        }
                    }
                } else {
                    if (filteredGenreMovies.isNotEmpty()) {
                        val moviesTitle = "${selectedGenre.label} Movies"
                        item(key = "genre_movies_${selectedGenre.label}") {
                            DiscoverShelfSection(
                                title = moviesTitle,
                                items = filteredGenreMovies,
                                watchlistRevision = revision,
                                onViewAllClick = {
                                    onOpenViewAll("genre_movies", moviesTitle, selectedGenre.movieGenreId)
                                },
                                onItemClick = { handleCardTap(it) },
                                onBookmarkClick = { targetForBookmarkSheet = it }
                            )
                        }
                    }
                    if (filteredGenreSeries.isNotEmpty()) {
                        val seriesTitle = "${selectedGenre.label} Series"
                        item(key = "genre_series_${selectedGenre.label}") {
                            DiscoverShelfSection(
                                title = seriesTitle,
                                items = filteredGenreSeries,
                                watchlistRevision = revision,
                                onViewAllClick = {
                                    onOpenViewAll("genre_series", seriesTitle, selectedGenre.tvGenreId)
                                },
                                onItemClick = { handleCardTap(it) },
                                onBookmarkClick = { targetForBookmarkSheet = it }
                            )
                        }
                    }
                }
            }
        }

        targetForBookmarkSheet?.let { target ->
            val currentStatus = WatchlistManager.getStatus(target.id, target.title)
            WatchlistStatusBottomSheet(
                title = target.title,
                currentStatus = currentStatus,
                onSelectStatus = { newStatus ->
                    viewModel.updateWatchlistStatus(target, newStatus)
                },
                onDismiss = { targetForBookmarkSheet = null }
            )
        }
    }
}

/**
 * Full-screen paginated "View All" sub-page displaying a 3-column grid across pages 1..30
 * with reactive Watchlist exclusion and uncancellable page accumulation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverExpandedSubPageScreen(
    feedKey: String,
    title: String,
    genreId: Int?,
    viewModel: VideoViewModel,
    onNavigateBack: () -> Unit,
    onPlayMovie: (String) -> Unit,
    onNavigateToSeriesDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenTitleDetail: ((GlobalSearchResult) -> Unit)? = null
) {
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val driveMovies by viewModel.moviesList.collectAsState()
    val driveSeries by viewModel.seriesList.collectAsState()
    val revision = WatchlistManager.watchlistRevision
    val exclusionKeys = remember(revision) { buildWatchlistExclusionKeys() }

    val gridState = rememberLazyGridState()
    var allFetchedItems by remember(feedKey, genreId) { mutableStateOf<List<GlobalSearchResult>>(emptyList()) }
    var currentPage by remember(feedKey, genreId) { mutableIntStateOf(0) }
    var isInitialLoading by remember(feedKey, genreId) { mutableStateOf(true) }
    var isLoadingMore by remember(feedKey, genreId) { mutableStateOf(false) }
    var isRefreshing by remember(feedKey, genreId) { mutableStateOf(false) }
    var hasMorePages by remember(feedKey, genreId) { mutableStateOf(true) }
    var loadError by remember(feedKey, genreId) { mutableStateOf<String?>(null) }
    var paginationJob by remember { mutableStateOf<Job?>(null) }
    var targetForBookmarkSheet by remember { mutableStateOf<GlobalSearchResult?>(null) }

    val displayedItems = remember(allFetchedItems, exclusionKeys) {
        allFetchedItems.filterNot {
            it.isExcludedByWatchlist(exclusionKeys.excludedIds, exclusionKeys.excludedNormTitles)
        }
    }

    fun loadNextPages(minNewVisibleTarget: Int) {
        if (isLoadingMore || !hasMorePages || currentPage >= 30 || paginationJob?.isActive == true) return
        paginationJob = coroutineScope.launch {
            isLoadingMore = true
            loadError = null
            try {
                var pagesAttempted = 0
                var newVisibleAdded = 0
                var consecutiveDuplicatePages = 0
                val seen = allFetchedItems.mapTo(HashSet()) {
                    "${it.mediaType}_${it.id.ifBlank { it.normalizedTitle }}"
                }
                val seenNorms = allFetchedItems.mapTo(HashSet()) {
                    "${it.mediaType}_${WatchlistManager.normalizeTitle(it.title)}"
                }
                val accumulated = allFetchedItems.toMutableList()

                while (currentPage < 30 && pagesAttempted < 4 && newVisibleAdded < minNewVisibleTarget) {
                    val nextPage = currentPage + 1
                    pagesAttempted++
                    val fetchedRaw = withTimeoutOrNull(12_000L) {
                        GlobalCatalogSearchEngine.fetchDiscoverPage(
                            feedKey = feedKey,
                            genreId = genreId,
                            page = nextPage,
                            driveMovies = driveMovies,
                            driveSeries = driveSeries
                        )
                    }

                    if (fetchedRaw == null) {
                        loadError = "Timed out loading page $nextPage"
                        break
                    }

                    if (fetchedRaw.isEmpty()) {
                        hasMorePages = false
                        break
                    }

                    var addedFromThisPage = 0
                    val activeExclusions = buildWatchlistExclusionKeys()
                    for (item in fetchedRaw) {
                        val key = "${item.mediaType}_${item.id.ifBlank { item.normalizedTitle }}"
                        val normKey = "${item.mediaType}_${WatchlistManager.normalizeTitle(item.title)}"
                        if (seen.add(key) && seenNorms.add(normKey)) {
                            accumulated.add(item)
                            addedFromThisPage++
                            if (!item.isExcludedByWatchlist(activeExclusions.excludedIds, activeExclusions.excludedNormTitles)) {
                                newVisibleAdded++
                            }
                        }
                    }

                    currentPage = nextPage
                    allFetchedItems = accumulated.toList()

                    if (addedFromThisPage == 0) {
                        consecutiveDuplicatePages++
                        if (consecutiveDuplicatePages >= 2) {
                            hasMorePages = false
                            break
                        }
                    } else {
                        consecutiveDuplicatePages = 0
                    }
                }

                if (currentPage >= 30) {
                    hasMorePages = false
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                loadError = e.message ?: "Failed to load more titles"
            } finally {
                isInitialLoading = false
                isLoadingMore = false
            }
        }
    }

    LaunchedEffect(feedKey, genreId) {
        paginationJob?.cancel()
        allFetchedItems = emptyList()
        currentPage = 0
        hasMorePages = true
        loadError = null
        isInitialLoading = true
        isLoadingMore = false
        loadNextPages(minNewVisibleTarget = 18)
    }

    DisposableEffect(Unit) {
        onDispose { paginationJob?.cancel() }
    }

    val shouldLoadMore by remember {
        derivedStateOf {
            val total = gridState.layoutInfo.totalItemsCount
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            total > 0 && lastVisible >= total - 6
        }
    }

    LaunchedEffect(shouldLoadMore, hasMorePages, loadError, displayedItems.size) {
        if (shouldLoadMore && hasMorePages && !isLoadingMore && loadError == null && !isInitialLoading) {
            loadNextPages(minNewVisibleTarget = 12)
        }
    }

    fun handleCardTap(item: GlobalSearchResult) {
        if (item.overview.isNotBlank()) {
            OnlineMetadataResolver.seedOverviewHint(item.title, item.mediaType, item.overview)
        }
        if (onOpenTitleDetail != null) {
            onOpenTitleDetail(item)
            return
        }
        if (item.isInDrive) {
            if (item.mediaType == WatchlistMediaType.SERIES || item.driveSeries != null) {
                onNavigateToSeriesDetail(item.driveSeries?.id ?: item.id)
            } else {
                onPlayMovie(item.driveMovie?.id ?: item.id)
            }
        } else {
            targetForBookmarkSheet = item
        }
    }

    val pullRefreshState = rememberPullToRefreshState()
    LaunchedEffect(pullRefreshState) {
        var triggered = false
        snapshotFlow { pullRefreshState.distanceFraction }
            .map { it >= 1.0f }
            .distinctUntilChanged()
            .collect { past ->
                if (past && !triggered) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    triggered = true
                } else if (!past) {
                    triggered = false
                }
            }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CanvasDeep)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Back Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = TextPrimary
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = title,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = SurfaceElevated,
                    border = BorderStroke(0.5.dp, SurfaceBorder)
                ) {
                    Text(
                        text = "Page ${currentPage.coerceAtLeast(1)} / 30",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            PullToRefreshBox(
                isRefreshing = isRefreshing,
                state = pullRefreshState,
                onRefresh = {
                    coroutineScope.launch {
                        isRefreshing = true
                        paginationJob?.cancel()
                        GlobalCatalogSearchEngine.invalidateDiscoverCache()
                        allFetchedItems = emptyList()
                        currentPage = 0
                        hasMorePages = true
                        loadError = null
                        isLoadingMore = false
                        loadNextPages(minNewVisibleTarget = 18)
                        paginationJob?.join()
                        isRefreshing = false
                    }
                },
                indicator = {
                    if (isRefreshing || pullRefreshState.distanceFraction > 0.05f) {
                        PullToRefreshDefaults.Indicator(
                            state = pullRefreshState,
                            isRefreshing = isRefreshing,
                            color = AccentBlue,
                            containerColor = SurfaceElevated,
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (isInitialLoading && displayedItems.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(36.dp),
                            color = AccentBlue,
                            strokeWidth = 2.5.dp
                        )
                    }
                } else if (displayedItems.isEmpty() && !hasMorePages) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No new titles outside your Watchlist in this feed.",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 32.dp)
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(
                            items = displayedItems,
                            key = { "sub_${it.id}_${it.normalizedTitle}_${it.mediaType.name}" },
                            contentType = { "discover_poster_card" }
                        ) { item ->
                            val status = remember(revision, item.id, item.title) {
                                WatchlistManager.getStatus(item.id, item.title)
                            }
                            DiscoverPosterCard(
                                item = item,
                                watchlistStatus = status,
                                onCardClick = { handleCardTap(item) },
                                onBookmarkClick = { targetForBookmarkSheet = item },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (isLoadingMore || loadError != null || !hasMorePages) {
                            item(
                                key = "discover_sub_footer",
                                span = { GridItemSpan(maxLineSpan) }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 18.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    when {
                                        isLoadingMore -> {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(22.dp),
                                                    color = AccentBlue,
                                                    strokeWidth = 2.5.dp
                                                )
                                                Text(
                                                    text = "Loading page ${(currentPage + 1).coerceAtMost(30)}...",
                                                    fontSize = 12.sp,
                                                    color = TextSecondary
                                                )
                                            }
                                        }
                                        loadError != null -> {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Text(
                                                    text = loadError ?: "Failed to load more titles",
                                                    fontSize = 12.sp,
                                                    color = TextSecondary
                                                )
                                                OutlinedButton(
                                                    onClick = { loadNextPages(minNewVisibleTarget = 12) },
                                                    border = BorderStroke(1.dp, SurfaceBorder),
                                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AccentBlue)
                                                ) {
                                                    Text("Retry", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                                }
                                            }
                                        }
                                        !hasMorePages && displayedItems.isNotEmpty() -> {
                                            Text(
                                                text = "You've reached the end",
                                                fontSize = 12.sp,
                                                color = TextTertiary
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        targetForBookmarkSheet?.let { target ->
            val currentStatus = WatchlistManager.getStatus(target.id, target.title)
            WatchlistStatusBottomSheet(
                title = target.title,
                currentStatus = currentStatus,
                onSelectStatus = { newStatus ->
                    viewModel.updateWatchlistStatus(target, newStatus)
                },
                onDismiss = { targetForBookmarkSheet = null }
            )
        }
    }
}

@Composable
private fun DiscoverGenreCapsulesRow(
    genres: List<DiscoverGenreCapsule>,
    selectedGenre: DiscoverGenreCapsule,
    onSelectGenre: (DiscoverGenreCapsule) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(genres, key = { it.label }) { capsule ->
            val isSelected = selectedGenre.label == capsule.label
            val bg by animateColorAsState(
                targetValue = if (isSelected) AccentPrimary else SurfaceElevated,
                animationSpec = tween(180),
                label = "discover_genre_bg_${capsule.label}"
            )
            val textColor by animateColorAsState(
                targetValue = if (isSelected) CanvasDeep else TextSecondary,
                animationSpec = tween(180),
                label = "discover_genre_fg_${capsule.label}"
            )
            Surface(
                onClick = { onSelectGenre(capsule) },
                shape = RoundedCornerShape(18.dp),
                color = bg,
                border = if (isSelected) null else BorderStroke(0.5.dp, SurfaceBorder)
            ) {
                Text(
                    text = capsule.label,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = textColor,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }
    }
}

@Composable
private fun DiscoverShelfSection(
    title: String,
    items: List<GlobalSearchResult>,
    watchlistRevision: Int,
    onViewAllClick: () -> Unit,
    onItemClick: (GlobalSearchResult) -> Unit,
    onBookmarkClick: (GlobalSearchResult) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Surface(
                onClick = onViewAllClick,
                shape = RoundedCornerShape(14.dp),
                color = Color.Transparent
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "View All",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AccentBlue
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "View All $title",
                        tint = AccentBlue,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(
                items = items,
                key = { "shelf_${title}_${it.id}_${it.normalizedTitle}_${it.mediaType.name}" },
                contentType = { "discover_poster_card" }
            ) { item ->
                val status = remember(watchlistRevision, item.id, item.title) {
                    WatchlistManager.getStatus(item.id, item.title)
                }
                DiscoverPosterCard(
                    item = item,
                    watchlistStatus = status,
                    onCardClick = { onItemClick(item) },
                    onBookmarkClick = { onBookmarkClick(item) },
                    modifier = Modifier.width(136.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DiscoverPosterCard(
    item: GlobalSearchResult,
    watchlistStatus: WatchlistStatus,
    onCardClick: () -> Unit,
    onBookmarkClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val artworkUrl = item.posterUrl.ifBlank { item.backdropUrl }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                onClick = onCardClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onBookmarkClick()
                }
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(SurfaceElevated)
                .border(BorderStroke(0.5.dp, SurfaceBorder), RoundedCornerShape(10.dp))
        ) {
            if (artworkUrl.isNotBlank()) {
                val request = remember(artworkUrl, item.id) {
                    ImageRequest.Builder(context)
                        .data(artworkUrl)
                        .size(240, 360)
                        .bitmapConfig(Bitmap.Config.HARDWARE)
                        .crossfade(false)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xFF1E2638), Color(0xFF0F1420))
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(8.dp)
                    ) {
                        Icon(
                            imageVector = if (item.mediaType == WatchlistMediaType.SERIES) Icons.Rounded.Tv else Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = TextTertiary,
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = item.title,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Top-Start: Watchlist Status + Availability Badge
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (watchlistStatus != WatchlistStatus.UNWATCHED) {
                    WatchlistStatusPill(status = watchlistStatus)
                }

                if (item.isInDrive) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xCC08090D),
                        border = BorderStroke(0.5.dp, AccentBlue.copy(alpha = 0.7f))
                    ) {
                        Text(
                            text = "In Drive",
                            color = AccentPrimary,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xD908090D),
                        border = BorderStroke(0.5.dp, Color(0x5594A3B8))
                    ) {
                        Text(
                            text = "Not in Drive",
                            color = TextSecondary,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            // Top-End: Watchlist Bookmark Button
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            ) {
                WatchlistBookmarkButton(
                    status = watchlistStatus,
                    onClick = onBookmarkClick,
                    size = 28.dp
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = item.title,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(2.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (item.year.isNotBlank()) {
                Text(
                    text = item.year,
                    fontSize = 10.sp,
                    color = TextSecondary,
                    maxLines = 1
                )
            }
            val ratingText = item.rating.trim()
            if (ratingText.isNotBlank()) {
                if (item.year.isNotBlank()) {
                    Text(
                        text = "•",
                        fontSize = 10.sp,
                        color = TextTertiary
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = Color(0xFFF5C518),
                    modifier = Modifier.size(11.dp)
                )
                Text(
                    text = ratingText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary,
                    maxLines = 1
                )
            }
        }
    }
}
