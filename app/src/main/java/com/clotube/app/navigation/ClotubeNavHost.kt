package com.clotube.app.navigation

import android.net.Uri
import androidx.annotation.Keep
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.clotube.app.ui.components.OfflineStatusBanner
import com.clotube.app.ui.screens.ConnectDriveScreen
import com.clotube.app.ui.screens.DiscoverExpandedSubPageScreen
import com.clotube.app.ui.screens.HomeScreen
import com.clotube.app.ui.screens.MediaLibraryScreen
import com.clotube.app.ui.screens.NativeVideoPlayerScreen
import com.clotube.app.ui.screens.RecentScreen
import com.clotube.app.ui.screens.SearchScreen
import com.clotube.app.ui.screens.SeriesDetailScreen
import com.clotube.app.ui.screens.SettingsScreen
import com.clotube.app.ui.screens.WatchlistScreen
import com.clotube.app.data.WatchHistoryItem
import com.clotube.app.data.metadata.GlobalSearchResult
import com.clotube.app.model.WatchlistMediaType
import com.clotube.app.ui.screens.TitleDetailScreen
import com.clotube.app.ui.theme.AppleTvMotion
import com.clotube.app.viewmodel.NavigationTab
import com.clotube.app.viewmodel.VideoViewModel
import com.clotube.app.model.toMovie
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

object MaterialSharedZAxisMotion {
    val enterTransition: EnterTransition =
        scaleIn(
            initialScale = 0.92f,
            animationSpec = tween(380, easing = AppleTvMotion.SmoothOutEasing)
        ) + fadeIn(
            animationSpec = tween(280, easing = AppleTvMotion.SmoothOutEasing)
        )

    val exitTransition: ExitTransition =
        scaleOut(
            targetScale = 1.05f,
            animationSpec = tween(380, easing = AppleTvMotion.SmoothOutEasing)
        ) + fadeOut(
            animationSpec = tween(180)
        )

    val popEnterTransition: EnterTransition =
        scaleIn(
            initialScale = 1.05f,
            animationSpec = tween(360, easing = AppleTvMotion.SmoothOutEasing)
        ) + fadeIn(
            animationSpec = tween(260, easing = AppleTvMotion.SmoothOutEasing)
        )

    val popExitTransition: ExitTransition =
        scaleOut(
            targetScale = 0.92f,
            animationSpec = tween(340, easing = AppleTvMotion.SmoothOutEasing)
        ) + fadeOut(
            animationSpec = tween(180)
        )
}

object NavRoutes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val WATCHLIST = "watchlist"
    const val RECENT = "recent"
    const val MEDIA_LIBRARY = "media_library"
    const val PLAYER = "player/{fileId}/{title}?seriesId={seriesId}"
    const val SERIES_DETAIL = "series/{seriesId}?episodeId={episodeId}&positionMs={positionMs}&autoPlayEpisodeId={autoPlayEpisodeId}"
    const val SETTINGS = "settings?focusTmdb={focusTmdb}"
    const val DISCOVER_EXPANDED = "discover_expanded/{feedKey}/{title}?genreId={genreId}"

    fun settingsRoute(focusTmdb: Boolean = false): String = "settings?focusTmdb=$focusTmdb"
    const val TITLE_DETAIL =
        "title_detail?title={title}&mediaType={mediaType}&imdbId={imdbId}&tmdbId={tmdbId}&year={year}&posterUrl={posterUrl}&backdropUrl={backdropUrl}&overview={overview}&driveMovieId={driveMovieId}&driveSeriesId={driveSeriesId}"

    fun titleDetailRoute(
        title: String,
        mediaType: WatchlistMediaType = WatchlistMediaType.MOVIE,
        imdbId: String = "",
        tmdbId: Int? = null,
        year: String = "",
        posterUrl: String = "",
        backdropUrl: String = "",
        overview: String = "",
        driveMovieId: String = "",
        driveSeriesId: String = ""
    ): String {
        val encTitle = Uri.encode(title.trim().ifBlank { "Title" })
        val encType = Uri.encode(mediaType.name)
        val encImdb = Uri.encode(imdbId.trim())
        val encTmdb = Uri.encode(tmdbId?.toString().orEmpty())
        val encYear = Uri.encode(year.trim())
        val encPoster = Uri.encode(posterUrl.trim())
        val encBackdrop = Uri.encode(backdropUrl.trim())
        val encOverview = Uri.encode(overview.trim().take(1200))
        val encDriveMovie = Uri.encode(driveMovieId.trim())
        val encDriveSeries = Uri.encode(driveSeriesId.trim())
        return "title_detail?title=$encTitle&mediaType=$encType&imdbId=$encImdb&tmdbId=$encTmdb&year=$encYear&posterUrl=$encPoster&backdropUrl=$encBackdrop&overview=$encOverview&driveMovieId=$encDriveMovie&driveSeriesId=$encDriveSeries"
    }

    fun discoverExpandedRoute(feedKey: String, title: String, genreId: Int? = null): String {
        val safeFeedKey = Uri.encode(feedKey.trim())
        val encodedTitle = Uri.encode(title.trim().ifBlank { "Discover" })
        val genreParam = genreId?.toString().orEmpty()
        return "discover_expanded/$safeFeedKey/$encodedTitle?genreId=$genreParam"
    }

    fun playerRoute(fileId: String, title: String, seriesId: String? = null): String {
        val safeFileId = Uri.encode((fileId ?: "").trim())
        val safeTitle = (title ?: "").trim().ifBlank { "Video" }
        val encodedTitle = Uri.encode(safeTitle)
        return if (!seriesId.isNullOrBlank()) {
            val encodedSeriesId = Uri.encode(seriesId.trim())
            "player/$safeFileId/$encodedTitle?seriesId=$encodedSeriesId"
        } else {
            "player/$safeFileId/$encodedTitle?seriesId="
        }
    }

    fun seriesDetailRoute(
        seriesId: String,
        episodeId: String? = null,
        positionMs: Long = 0L,
        autoPlayEpisodeId: String? = null
    ): String {
        val safeSeriesId = Uri.encode((seriesId ?: "").trim())
        val effectiveAutoPlay = autoPlayEpisodeId ?: (if (positionMs > 0L || !episodeId.isNullOrBlank()) episodeId else null)
        val encodedAutoPlay = if (!effectiveAutoPlay.isNullOrBlank()) Uri.encode(effectiveAutoPlay.trim()) else ""
        val encodedEp = if (!episodeId.isNullOrBlank()) Uri.encode(episodeId.trim()) else ""
        return "series/$safeSeriesId?episodeId=$encodedEp&positionMs=$positionMs&autoPlayEpisodeId=$encodedAutoPlay"
    }
}

@Keep
sealed class Screen(val route: String) {
    object Home : Screen(NavRoutes.HOME)
    object Search : Screen(NavRoutes.SEARCH)
    object Watchlist : Screen(NavRoutes.WATCHLIST)
    object Recent : Screen(NavRoutes.RECENT)
    object MediaLibrary : Screen(NavRoutes.MEDIA_LIBRARY)
    object SeriesDetail : Screen(NavRoutes.SERIES_DETAIL)
    object Player : Screen(NavRoutes.PLAYER)
    object Settings : Screen(NavRoutes.SETTINGS)
    object DiscoverExpanded : Screen(NavRoutes.DISCOVER_EXPANDED)
    object TitleDetail : Screen(NavRoutes.TITLE_DETAIL)
}

@Composable
fun ClotubeNavHost(
    videoViewModel: VideoViewModel = viewModel(),
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController()
) {
    val isSignedIn by remember(videoViewModel) {
        videoViewModel.uiState.map { it.isSignedIn }.distinctUntilChanged()
    }.collectAsState(initial = videoViewModel.uiState.value.isSignedIn)

    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = remember(context) {
        var ctx = context
        while (ctx is android.content.ContextWrapper) {
            if (ctx is com.clotube.app.MainActivity) return@remember ctx
            ctx = ctx.baseContext
        }
        ctx as? com.clotube.app.MainActivity
    }

    val signInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (activity != null) {
            activity.handleGoogleSignInResult(result.data)
        } else {
            videoViewModel.handleSignInResult(result.data)
        }
    }

    if (!isSignedIn) {
        val authUiState by remember(videoViewModel) {
            videoViewModel.uiState
                .map { it.isLoading to it.errorMessage }
                .distinctUntilChanged()
        }.collectAsState(
            initial = videoViewModel.uiState.value.isLoading to videoViewModel.uiState.value.errorMessage
        )
        ConnectDriveScreen(
            isLoading = authUiState.first,
            errorMessage = authUiState.second,
            viewModel = videoViewModel,
            onConnectClick = {
                if (com.clotube.app.data.ByocConfigManager.isByocConfigured(context)) {
                    videoViewModel.signInWithByoc(context)
                } else {
                    val act = activity
                    if (act != null) {
                        com.clotube.app.auth.GoogleAuthManager.launchGoogleSignIn(act, signInLauncher)
                    } else {
                        com.clotube.app.auth.GoogleAuthManager.launchGoogleSignIn(context, signInLauncher)
                    }
                }
            }
        )
    } else {
        Box(modifier = modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = Screen.Home.route,
                modifier = Modifier.fillMaxSize(),
                // Global Material Shared Z-Axis Defaults
            enterTransition = { MaterialSharedZAxisMotion.enterTransition },
            exitTransition = { MaterialSharedZAxisMotion.exitTransition },
            popEnterTransition = { MaterialSharedZAxisMotion.popEnterTransition },
            popExitTransition = { MaterialSharedZAxisMotion.popExitTransition }
        ) {
            // HOME SCREEN (Root Destination)
            composable(
                route = NavRoutes.HOME,
                enterTransition = { MaterialSharedZAxisMotion.enterTransition },
                exitTransition = { MaterialSharedZAxisMotion.exitTransition },
                popEnterTransition = { MaterialSharedZAxisMotion.popEnterTransition },
                popExitTransition = { MaterialSharedZAxisMotion.popExitTransition }
            ) { homeBackStackEntry ->
                val highlightedWatchlistEntryId by homeBackStackEntry.savedStateHandle
                    .getStateFlow<String?>("highlighted_watchlist_entry_id", null)
                    .collectAsState()

                val openTitleDetail: (
                    title: String,
                    mediaType: WatchlistMediaType,
                    imdbId: String,
                    tmdbId: Int?,
                    year: String,
                    posterUrl: String,
                    backdropUrl: String,
                    driveMovieId: String,
                    driveSeriesId: String
                ) -> Unit = { title, mediaType, imdbId, tmdbId, year, posterUrl, backdropUrl, driveMovieId, driveSeriesId ->
                    navController.navigate(
                        NavRoutes.titleDetailRoute(
                            title = title,
                            mediaType = mediaType,
                            imdbId = imdbId,
                            tmdbId = tmdbId,
                            year = year,
                            posterUrl = posterUrl,
                            backdropUrl = backdropUrl,
                            driveMovieId = driveMovieId,
                            driveSeriesId = driveSeriesId
                        )
                    )
                }

                HomeScreen(
                    viewModel = videoViewModel,
                    onVideoSelected = { video ->
                        navController.navigate(NavRoutes.playerRoute(video.id, video.title))
                    },
                    onSeriesSelected = { series ->
                        navController.navigate(NavRoutes.seriesDetailRoute(series.id, autoPlayEpisodeId = null))
                    },
                    onResumePlayback = { fileId, title, seriesId, positionMs ->
                        val safeFileId = (fileId ?: "").trim()
                        val safeTitle = (title ?: "").trim().ifBlank { "Video" }
                        android.util.Log.i("ClotubePlayer", "--> NavHost onResumePlayback: fileId=$safeFileId, seriesId=$seriesId, positionMs=$positionMs")
                        if (safeFileId.isNotEmpty()) {
                            val isEpisode = videoViewModel.isEpisode(safeFileId, safeTitle) ||
                                (seriesId ?: "").isNotBlank() ||
                                safeTitle.contains(Regex("""S\d+E\d+|Season\s*\d+|Episode\s*\d+""", RegexOption.IGNORE_CASE))

                            val allKnownSeries = (videoViewModel.seriesList.value + videoViewModel.uiState.value.tvSeriesList).distinctBy { it.id }
                            val resolvedSeriesId = seriesId?.trim()?.ifBlank { null }?.takeIf { sid ->
                                allKnownSeries.isEmpty() || allKnownSeries.any { it.id == sid }
                            } ?: if (isEpisode) {
                                allKnownSeries.firstOrNull { s ->
                                    s.seasons.any { sn -> sn.episodes.any { ep -> ep.id == safeFileId } }
                                }?.id
                                    ?: videoViewModel.getSeriesIdForEpisode(safeFileId, null)
                                    ?: videoViewModel.getDefaultSeriesId()
                            } else null

                            if (!resolvedSeriesId.isNullOrEmpty() || isEpisode) {
                                val sId = resolvedSeriesId.orEmpty().ifBlank {
                                    videoViewModel.getDefaultSeriesId().orEmpty()
                                }
                                navController.navigate(NavRoutes.seriesDetailRoute(sId, episodeId = safeFileId, positionMs = positionMs, autoPlayEpisodeId = safeFileId))
                            } else {
                                navController.navigate(NavRoutes.playerRoute(safeFileId, safeTitle))
                            }
                        }
                    },
                    onNavigateToSettings = {
                        navController.navigate(NavRoutes.settingsRoute())
                    },
                    onNavigateToSeriesDetail = { seriesId, autoPlayEpisodeId ->
                        android.util.Log.i("ClotubePlayer", "--> NavHost navigating to SeriesDetail: seriesId=$seriesId, autoPlayEpisodeId=$autoPlayEpisodeId")
                        navController.navigate(NavRoutes.seriesDetailRoute(seriesId, episodeId = autoPlayEpisodeId, autoPlayEpisodeId = autoPlayEpisodeId))
                    },
                    onPlayMovie = { fileId ->
                        if (fileId.isNotBlank()) {
                            val movie = videoViewModel.getMovieById(fileId)
                            val title = movie?.title?.ifBlank { null } ?: movie?.displayTitle?.ifBlank { null } ?: "Movie"
                            android.util.Log.i("ClotubePlayer", "--> NavHost navigating to Movie Player: fileId=$fileId, title=$title")
                            navController.navigate(NavRoutes.playerRoute(fileId, title))
                        }
                    },
                    onNavigateToDiscoverExpanded = { feedKey, title, genreId ->
                        navController.navigate(NavRoutes.discoverExpandedRoute(feedKey, title, genreId))
                    },
                    onOpenSearch = {
                        navController.navigate(NavRoutes.SEARCH)
                    },
                    onOpenDiscoverTitleDetail = { result: GlobalSearchResult ->
                        val resolvedImdb = when {
                            result.id.startsWith("imdb_") -> result.id.removePrefix("imdb_")
                            result.id.startsWith("tt") -> result.id
                            else -> ""
                        }
                        val resolvedTmdb = when {
                            result.id.startsWith("tmdb_movie_") -> result.id.removePrefix("tmdb_movie_").toIntOrNull()
                            result.id.startsWith("tmdb_tv_") -> result.id.removePrefix("tmdb_tv_").toIntOrNull()
                            else -> null
                        }
                        val dMovieId = result.driveMovie?.id
                            ?: if (result.isInDrive && result.mediaType == WatchlistMediaType.MOVIE) result.id else ""
                        val dSeriesId = result.driveSeries?.id
                            ?: if (result.isInDrive && result.mediaType == WatchlistMediaType.SERIES) result.id else ""
                        navController.navigate(
                            NavRoutes.titleDetailRoute(
                                title = result.title,
                                mediaType = result.mediaType,
                                imdbId = resolvedImdb,
                                tmdbId = resolvedTmdb,
                                year = result.year,
                                posterUrl = result.posterUrl,
                                backdropUrl = result.backdropUrl,
                                overview = result.overview,
                                driveMovieId = dMovieId,
                                driveSeriesId = dSeriesId
                            )
                        )
                    },
                    onOpenTitleDetail = openTitleDetail,
                    highlightedWatchlistEntryId = highlightedWatchlistEntryId,
                    onWatchlistHighlightConsumed = {
                        homeBackStackEntry.savedStateHandle["highlighted_watchlist_entry_id"] = null
                    },
                    onOpenTmdbSettings = {
                        navController.navigate(NavRoutes.settingsRoute(focusTmdb = true))
                    }
                )
            }

            // SEARCH SCREEN
            composable(
                route = NavRoutes.SEARCH,
                enterTransition = { MaterialSharedZAxisMotion.enterTransition },
                exitTransition = { MaterialSharedZAxisMotion.exitTransition },
                popEnterTransition = { MaterialSharedZAxisMotion.popEnterTransition },
                popExitTransition = { MaterialSharedZAxisMotion.popExitTransition }
            ) {
                val movies by videoViewModel.moviesList.collectAsState()
                val seriesList by videoViewModel.seriesList.collectAsState()
                val uiState by videoViewModel.uiState.collectAsState()
                val effectiveMovies = uiState.movies
                    .ifEmpty { uiState.videos.map { it.toMovie() } }
                    .ifEmpty { movies }
                val effectiveSeries = uiState.tvSeriesList.ifEmpty { seriesList }
                SearchScreen(
                    viewModel = videoViewModel,
                    moviesList = effectiveMovies,
                    seriesList = effectiveSeries,
                    onBack = { navController.popBackStack() },
                    onMovieSelected = { movie ->
                        val title = movie.title.ifBlank { "Movie" }
                        navController.navigate(NavRoutes.playerRoute(movie.id, title))
                    },
                    onSeriesSelected = { series ->
                        navController.navigate(NavRoutes.seriesDetailRoute(series.id, autoPlayEpisodeId = null))
                    },
                    onOpenTitleDetail = { title, mediaType, imdbId, tmdbId, year, posterUrl, backdropUrl, driveMovieId, driveSeriesId ->
                        navController.navigate(
                            NavRoutes.titleDetailRoute(
                                title = title,
                                mediaType = mediaType,
                                imdbId = imdbId,
                                tmdbId = tmdbId,
                                year = year,
                                posterUrl = posterUrl,
                                backdropUrl = backdropUrl,
                                driveMovieId = driveMovieId,
                                driveSeriesId = driveSeriesId
                            )
                        )
                    },
                    onOpenTitleDetailWithOverview = { title, mediaType, imdbId, tmdbId, year, posterUrl, backdropUrl, driveMovieId, driveSeriesId, overview ->
                        navController.navigate(
                            NavRoutes.titleDetailRoute(
                                title = title,
                                mediaType = mediaType,
                                imdbId = imdbId,
                                tmdbId = tmdbId,
                                year = year,
                                posterUrl = posterUrl,
                                backdropUrl = backdropUrl,
                                overview = overview,
                                driveMovieId = driveMovieId,
                                driveSeriesId = driveSeriesId
                            )
                        )
                    },
                    onOpenTmdbSettings = {
                        navController.navigate(NavRoutes.settingsRoute(focusTmdb = true))
                    }
                )
            }

            // WATCHLIST SCREEN
            composable(
                route = NavRoutes.WATCHLIST,
                enterTransition = { MaterialSharedZAxisMotion.enterTransition },
                exitTransition = { MaterialSharedZAxisMotion.exitTransition },
                popEnterTransition = { MaterialSharedZAxisMotion.popEnterTransition },
                popExitTransition = { MaterialSharedZAxisMotion.popExitTransition }
            ) {
                val movies by videoViewModel.moviesList.collectAsState()
                val seriesList by videoViewModel.seriesList.collectAsState()
                val uiState by videoViewModel.uiState.collectAsState()
                val effectiveMovies = uiState.movies
                    .ifEmpty { uiState.videos.map { it.toMovie() } }
                    .ifEmpty { movies }
                val effectiveSeries = uiState.tvSeriesList.ifEmpty { seriesList }
                WatchlistScreen(
                    moviesList = effectiveMovies,
                    seriesList = effectiveSeries,
                    onMovieSelected = { entry ->
                        navController.navigate(NavRoutes.playerRoute(entry.id, entry.title))
                    },
                    onSeriesSelected = { entry ->
                        navController.navigate(NavRoutes.seriesDetailRoute(entry.id, autoPlayEpisodeId = null))
                    },
                    onOpenTitleDetail = { title, mediaType, imdbId, tmdbId, year, posterUrl, backdropUrl, driveMovieId, driveSeriesId ->
                        navController.navigate(
                            NavRoutes.titleDetailRoute(
                                title = title,
                                mediaType = mediaType,
                                imdbId = imdbId,
                                tmdbId = tmdbId,
                                year = year,
                                posterUrl = posterUrl,
                                backdropUrl = backdropUrl,
                                driveMovieId = driveMovieId,
                                driveSeriesId = driveSeriesId
                            )
                        )
                    }
                )
            }

            // RECENT / WATCH HISTORY SCREEN
            composable(
                route = NavRoutes.RECENT,
                enterTransition = { MaterialSharedZAxisMotion.enterTransition },
                exitTransition = { MaterialSharedZAxisMotion.exitTransition },
                popEnterTransition = { MaterialSharedZAxisMotion.popEnterTransition },
                popExitTransition = { MaterialSharedZAxisMotion.popExitTransition }
            ) {
                RecentScreen(
                    playbackHistoryManager = videoViewModel.playbackHistoryManager,
                    viewModel = videoViewModel,
                    onResumeItem = { historyItem ->
                        val safeFileId = (historyItem.fileId ?: "").trim()
                        val safeTitle = (historyItem.title ?: "").trim().ifBlank { "Video" }
                        if (safeFileId.isNotEmpty()) {
                            val isEpisode = historyItem.isSeries ||
                                videoViewModel.isEpisode(safeFileId, safeTitle) ||
                                (historyItem.seriesId ?: "").isNotBlank() ||
                                historyItem.seasonNumber > 0 ||
                                historyItem.episodeNumber > 0 ||
                                safeTitle.contains(Regex("""S\d+E\d+|Season\s*\d+|Episode\s*\d+""", RegexOption.IGNORE_CASE))

                            val resolvedSeriesId = if (!historyItem.seriesId.isNullOrBlank()) {
                                historyItem.seriesId?.trim()
                            } else if (isEpisode) {
                                videoViewModel.getSeriesIdForEpisode(safeFileId, historyItem.seriesTitle)
                                    ?: videoViewModel.getDefaultSeriesId()
                                    ?: videoViewModel.uiState.value.tvSeriesList.find { s -> s.seasons.any { season -> season.episodes.any { ep -> ep.id == safeFileId } } }?.id?.trim()
                            } else null

                            val resumePos = if (historyItem.progressFraction >= 0.95f) 0L else historyItem.positionMs
                            if (!resolvedSeriesId.isNullOrBlank() || isEpisode) {
                                val sId = resolvedSeriesId.orEmpty().ifBlank {
                                    videoViewModel.getDefaultSeriesId().orEmpty()
                                }
                                navController.navigate(NavRoutes.seriesDetailRoute(sId, episodeId = safeFileId, positionMs = resumePos, autoPlayEpisodeId = safeFileId))
                            } else {
                                navController.navigate(NavRoutes.playerRoute(safeFileId, safeTitle))
                            }
                        }
                    }
                )
            }

            // MEDIA LIBRARY SCREEN
            composable(
                route = NavRoutes.MEDIA_LIBRARY,
                enterTransition = { MaterialSharedZAxisMotion.enterTransition },
                exitTransition = { MaterialSharedZAxisMotion.exitTransition },
                popEnterTransition = { MaterialSharedZAxisMotion.popEnterTransition },
                popExitTransition = { MaterialSharedZAxisMotion.popExitTransition }
            ) {
                MediaLibraryScreen(
                    viewModel = videoViewModel,
                    onVideoSelected = { video ->
                        navController.navigate(NavRoutes.playerRoute(video.id, video.title))
                    },
                    onSeriesSelected = { series ->
                        navController.navigate(NavRoutes.seriesDetailRoute(series.id))
                    },
                    onOpenTitleDetail = { title, mediaType, imdbId, tmdbId, year, posterUrl, backdropUrl, driveMovieId, driveSeriesId ->
                        navController.navigate(
                            NavRoutes.titleDetailRoute(
                                title = title,
                                mediaType = mediaType,
                                imdbId = imdbId,
                                tmdbId = tmdbId,
                                year = year,
                                posterUrl = posterUrl,
                                backdropUrl = backdropUrl,
                                driveMovieId = driveMovieId,
                                driveSeriesId = driveSeriesId
                            )
                        )
                    }
                )
            }

            // SERIES DETAIL SCREEN
            composable(
                route = NavRoutes.SERIES_DETAIL,
                arguments = listOf(
                    navArgument("seriesId") { type = NavType.StringType },
                    navArgument("episodeId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("positionMs") {
                        type = NavType.LongType
                        defaultValue = 0L
                    },
                    navArgument("autoPlayEpisodeId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                ),
                enterTransition = { MaterialSharedZAxisMotion.enterTransition },
                exitTransition = { MaterialSharedZAxisMotion.exitTransition },
                popEnterTransition = { MaterialSharedZAxisMotion.popEnterTransition },
                popExitTransition = { MaterialSharedZAxisMotion.popExitTransition }
            ) { backStackEntry ->
                val seriesId = backStackEntry.arguments?.getString("seriesId") ?: ""
                val episodeId = backStackEntry.arguments?.getString("episodeId")
                val positionMs = backStackEntry.arguments?.getLong("positionMs") ?: 0L
                val autoPlayEpisodeId = backStackEntry.arguments?.getString("autoPlayEpisodeId")
                val effectiveAutoPlay = autoPlayEpisodeId?.ifBlank { null } ?: episodeId?.ifBlank { null }
                val initialSeries = remember(seriesId, effectiveAutoPlay) {
                    val combinedSeries = (videoViewModel.seriesList.value + videoViewModel.uiState.value.tvSeriesList).distinctBy { it.id }
                    combinedSeries.firstOrNull { it.id == seriesId && seriesId.isNotEmpty() }
                        ?: effectiveAutoPlay?.let { epId ->
                            combinedSeries.firstOrNull { s ->
                                s.seasons.any { sn -> sn.episodes.any { it.id == epId } }
                            }
                        }
                }
                val initialAccessToken = remember(seriesId) {
                    videoViewModel.uiState.value.accessToken ?: videoViewModel.getAccessToken()
                }

                SeriesDetailScreen(
                    seriesId = seriesId,
                    initialEpisodeId = effectiveAutoPlay,
                    initialPositionMs = positionMs,
                    autoPlayEpisodeId = effectiveAutoPlay,
                    initialSeries = initialSeries,
                    accessToken = initialAccessToken,
                    onNavigateBack = {
                        navController.popBackStack()
                    },
                    onOpenFullscreen = { fileId, title, sId, queue ->
                        if (queue.isNotEmpty()) {
                            val idx = queue.indexOfFirst { it.id == fileId }.coerceAtLeast(0)
                            videoViewModel.setSeriesQueue(queue, idx)
                        }
                        navController.navigate(NavRoutes.playerRoute(fileId, title, sId))
                    },
                    viewModel = videoViewModel
                )
            }

            composable(
                route = "series_detail/{seriesId}?autoPlayEpisodeId={autoPlayEpisodeId}",
                arguments = listOf(
                    navArgument("seriesId") { type = NavType.StringType },
                    navArgument("autoPlayEpisodeId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                ),
                enterTransition = { MaterialSharedZAxisMotion.enterTransition },
                exitTransition = { MaterialSharedZAxisMotion.exitTransition },
                popEnterTransition = { MaterialSharedZAxisMotion.popEnterTransition },
                popExitTransition = { MaterialSharedZAxisMotion.popExitTransition }
            ) { backStackEntry ->
                val seriesId = backStackEntry.arguments?.getString("seriesId") ?: ""
                val autoPlayEpisodeId = backStackEntry.arguments?.getString("autoPlayEpisodeId")?.ifBlank { null }
                val initialSeries = remember(seriesId, autoPlayEpisodeId) {
                    val combinedSeries = (videoViewModel.seriesList.value + videoViewModel.uiState.value.tvSeriesList).distinctBy { it.id }
                    combinedSeries.firstOrNull { it.id == seriesId && seriesId.isNotEmpty() }
                        ?: autoPlayEpisodeId?.let { epId ->
                            combinedSeries.firstOrNull { s ->
                                s.seasons.any { sn -> sn.episodes.any { it.id == epId } }
                            }
                        }
                }
                val initialAccessToken = remember(seriesId) {
                    videoViewModel.uiState.value.accessToken ?: videoViewModel.getAccessToken()
                }

                SeriesDetailScreen(
                    seriesId = seriesId,
                    initialEpisodeId = autoPlayEpisodeId,
                    autoPlayEpisodeId = autoPlayEpisodeId,
                    initialSeries = initialSeries,
                    accessToken = initialAccessToken,
                    onNavigateBack = {
                        navController.popBackStack()
                    },
                    onOpenFullscreen = { fileId, title, sId, queue ->
                        if (queue.isNotEmpty()) {
                            val idx = queue.indexOfFirst { it.id == fileId }.coerceAtLeast(0)
                            videoViewModel.setSeriesQueue(queue, idx)
                        }
                        navController.navigate(NavRoutes.playerRoute(fileId, title, sId))
                    },
                    viewModel = videoViewModel
                )
            }

            // FULLSCREEN VIDEO PLAYER
            composable(
                route = NavRoutes.PLAYER,
                arguments = listOf(
                    navArgument("fileId") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType },
                    navArgument("seriesId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                ),
                enterTransition = { MaterialSharedZAxisMotion.enterTransition },
                exitTransition = { MaterialSharedZAxisMotion.exitTransition },
                popEnterTransition = { MaterialSharedZAxisMotion.popEnterTransition },
                popExitTransition = { MaterialSharedZAxisMotion.popExitTransition }
            ) { backStackEntry ->
                val fileId = backStackEntry.arguments?.getString("fileId") ?: ""

                NativeVideoPlayerScreen(
                    fileId = fileId,
                    viewModel = videoViewModel,
                    onNavigateBack = {
                        navController.popBackStack()
                    }
                )
            }

            // SETTINGS SCREEN
            composable(
                route = NavRoutes.SETTINGS,
                arguments = listOf(
                    navArgument("focusTmdb") {
                        type = NavType.BoolType
                        defaultValue = false
                    }
                ),
                enterTransition = { MaterialSharedZAxisMotion.enterTransition },
                exitTransition = { MaterialSharedZAxisMotion.exitTransition },
                popEnterTransition = { MaterialSharedZAxisMotion.popEnterTransition },
                popExitTransition = { MaterialSharedZAxisMotion.popExitTransition }
            ) { backStackEntry ->
                val focusTmdb = backStackEntry.arguments?.getBoolean("focusTmdb") ?: false
                SettingsScreen(
                    viewModel = videoViewModel,
                    onNavigateBack = {
                        navController.popBackStack()
                    },
                    focusTmdb = focusTmdb
                )
            }

            // DISCOVER EXPANDED PAGINATED SUB-PAGE
            composable(
                route = NavRoutes.DISCOVER_EXPANDED,
                arguments = listOf(
                    navArgument("feedKey") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType },
                    navArgument("genreId") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    }
                ),
                enterTransition = { MaterialSharedZAxisMotion.enterTransition },
                exitTransition = { MaterialSharedZAxisMotion.exitTransition },
                popEnterTransition = { MaterialSharedZAxisMotion.popEnterTransition },
                popExitTransition = { MaterialSharedZAxisMotion.popExitTransition }
            ) { backStackEntry ->
                val feedKey = Uri.decode(backStackEntry.arguments?.getString("feedKey") ?: "popular_movies")
                val title = Uri.decode(backStackEntry.arguments?.getString("title") ?: "Discover")
                val genreId = backStackEntry.arguments?.getString("genreId")?.toIntOrNull()

                DiscoverExpandedSubPageScreen(
                    feedKey = feedKey,
                    title = title,
                    genreId = genreId,
                    viewModel = videoViewModel,
                    onNavigateBack = {
                        navController.popBackStack()
                    },
                    onPlayMovie = { fileId ->
                        if (fileId.isNotBlank()) {
                            val movie = videoViewModel.getMovieById(fileId)
                            val movieTitle = movie?.title?.ifBlank { null } ?: movie?.displayTitle?.ifBlank { null } ?: "Movie"
                            navController.navigate(NavRoutes.playerRoute(fileId, movieTitle))
                        }
                    },
                    onNavigateToSeriesDetail = { seriesId ->
                        if (seriesId.isNotBlank()) {
                            navController.navigate(NavRoutes.seriesDetailRoute(seriesId, autoPlayEpisodeId = null))
                        }
                    },
                    onOpenTitleDetail = { result: GlobalSearchResult ->
                        val resolvedImdb = when {
                            result.id.startsWith("imdb_") -> result.id.removePrefix("imdb_")
                            result.id.startsWith("tt") -> result.id
                            else -> ""
                        }
                        val resolvedTmdb = when {
                            result.id.startsWith("tmdb_movie_") -> result.id.removePrefix("tmdb_movie_").toIntOrNull()
                            result.id.startsWith("tmdb_tv_") -> result.id.removePrefix("tmdb_tv_").toIntOrNull()
                            else -> null
                        }
                        val dMovieId = result.driveMovie?.id
                            ?: if (result.isInDrive && result.mediaType == WatchlistMediaType.MOVIE) result.id else ""
                        val dSeriesId = result.driveSeries?.id
                            ?: if (result.isInDrive && result.mediaType == WatchlistMediaType.SERIES) result.id else ""
                        navController.navigate(
                            NavRoutes.titleDetailRoute(
                                title = result.title,
                                mediaType = result.mediaType,
                                imdbId = resolvedImdb,
                                tmdbId = resolvedTmdb,
                                year = result.year,
                                posterUrl = result.posterUrl,
                                backdropUrl = result.backdropUrl,
                                overview = result.overview,
                                driveMovieId = dMovieId,
                                driveSeriesId = dSeriesId
                            )
                        )
                    }
                )
            }

            // IMDB-STYLE TITLE DETAIL SCREEN (Supports recursive "More Like This" stack)
            composable(
                route = NavRoutes.TITLE_DETAIL,
                arguments = listOf(
                    navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    navArgument("mediaType") { type = NavType.StringType; defaultValue = WatchlistMediaType.MOVIE.name },
                    navArgument("imdbId") { type = NavType.StringType; nullable = true; defaultValue = "" },
                    navArgument("tmdbId") { type = NavType.StringType; nullable = true; defaultValue = "" },
                    navArgument("year") { type = NavType.StringType; nullable = true; defaultValue = "" },
                    navArgument("posterUrl") { type = NavType.StringType; nullable = true; defaultValue = "" },
                    navArgument("backdropUrl") { type = NavType.StringType; nullable = true; defaultValue = "" },
                    navArgument("overview") { type = NavType.StringType; nullable = true; defaultValue = "" },
                    navArgument("driveMovieId") { type = NavType.StringType; nullable = true; defaultValue = "" },
                    navArgument("driveSeriesId") { type = NavType.StringType; nullable = true; defaultValue = "" }
                ),
                enterTransition = { MaterialSharedZAxisMotion.enterTransition },
                exitTransition = { MaterialSharedZAxisMotion.exitTransition },
                popEnterTransition = { MaterialSharedZAxisMotion.popEnterTransition },
                popExitTransition = { MaterialSharedZAxisMotion.popExitTransition }
            ) { backStackEntry ->
                fun safeArg(key: String): String {
                    val v = backStackEntry.arguments?.getString(key).orEmpty()
                    return if (v.contains("%3A", ignoreCase = true) || v.contains("%2F", ignoreCase = true) || v.contains("%20", ignoreCase = true)) {
                        Uri.decode(v)
                    } else v
                }

                val titleArg = safeArg("title")
                val mediaTypeArg = if (safeArg("mediaType") == WatchlistMediaType.SERIES.name) {
                    WatchlistMediaType.SERIES
                } else {
                    WatchlistMediaType.MOVIE
                }
                val imdbArg = safeArg("imdbId")
                val tmdbArg = safeArg("tmdbId").toIntOrNull()
                val yearArg = safeArg("year")
                val posterArg = safeArg("posterUrl")
                val backdropArg = safeArg("backdropUrl")
                val overviewArg = safeArg("overview")
                val driveMovieArg = safeArg("driveMovieId")
                val driveSeriesArg = safeArg("driveSeriesId")

                TitleDetailScreen(
                    title = titleArg,
                    mediaType = mediaTypeArg,
                    imdbId = imdbArg,
                    tmdbId = tmdbArg,
                    year = yearArg,
                    fallbackPosterUrl = posterArg,
                    fallbackBackdropUrl = backdropArg,
                    fallbackOverview = overviewArg,
                    driveMovieId = driveMovieArg,
                    driveSeriesId = driveSeriesArg,
                    viewModel = videoViewModel,
                    onBack = { navController.popBackStack() },
                    onPlayDriveMovie = { movieId ->
                        val movie = videoViewModel.getMovieById(movieId)
                        val playTitle = movie?.displayTitle?.ifBlank { null }
                            ?: movie?.title?.ifBlank { null }
                            ?: titleArg.ifBlank { "Movie" }
                        navController.navigate(NavRoutes.playerRoute(movieId, playTitle))
                    },
                    onOpenDriveSeries = { seriesId ->
                        navController.navigate(NavRoutes.seriesDetailRoute(seriesId, autoPlayEpisodeId = null))
                    },
                    onOpenTitleDetail = { nextTitle, nextType, nextImdb, nextTmdb, nextYear, nextPoster, nextBackdrop ->
                        navController.navigate(
                            NavRoutes.titleDetailRoute(
                                title = nextTitle,
                                mediaType = nextType,
                                imdbId = nextImdb,
                                tmdbId = nextTmdb,
                                year = nextYear,
                                posterUrl = nextPoster,
                                backdropUrl = nextBackdrop
                            )
                        )
                    },
                    onJumpToWatchlistEntry = { entryId ->
                        runCatching {
                            navController.getBackStackEntry(NavRoutes.HOME)
                                .savedStateHandle["highlighted_watchlist_entry_id"] = entryId
                        }
                        videoViewModel.selectTab(NavigationTab.WATCHLIST)
                        navController.popBackStack(NavRoutes.HOME, inclusive = false)
                    },
                    onSearchQuery = { query ->
                        val trimmed = query.trim()
                        if (trimmed.isNotBlank()) {
                            videoViewModel.onSearchQueryChanged(trimmed)
                            navController.navigate(NavRoutes.SEARCH)
                        }
                    },
                    onGenreClick = { genreName ->
                        val cleanGenre = genreName.trim()
                        if (cleanGenre.isNotBlank()) {
                            val match = com.clotube.app.data.metadata.GlobalCatalogSearchEngine.DISCOVER_GENRES
                                .firstOrNull { it.label.equals(cleanGenre, ignoreCase = true) }
                            val genreId = if (mediaTypeArg == WatchlistMediaType.SERIES) {
                                match?.tvGenreId ?: match?.movieGenreId
                            } else {
                                match?.movieGenreId ?: match?.tvGenreId
                            }
                            if (match != null && genreId != null) {
                                val feedKey = if (mediaTypeArg == WatchlistMediaType.SERIES) "genre_series" else "genre_movies"
                                navController.navigate(NavRoutes.discoverExpandedRoute(feedKey, match.label, genreId))
                            } else {
                                videoViewModel.onSearchQueryChanged(cleanGenre)
                                navController.navigate(NavRoutes.SEARCH)
                            }
                        }
                    },
                    onOpenTmdbSettings = {
                        navController.navigate(NavRoutes.settingsRoute(focusTmdb = true))
                    }
                )
            }
        }

        OfflineStatusBanner(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
        )
    }
}
}
