package com.clotube.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ClosedCaptionOff
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAddCheck
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C as Media3C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.clotube.app.R
import com.clotube.app.data.DriveCatalogMatcher
import com.clotube.app.data.DriveSequenceSync
import com.clotube.app.data.DriveWatchlistSync
import com.clotube.app.data.SequenceManager
import com.clotube.app.data.WatchlistManager
import com.clotube.app.data.metadata.GlobalSearchResult
import com.clotube.app.data.metadata.OnlineMetadataResolver
import com.clotube.app.data.metadata.RichCastMember
import com.clotube.app.data.metadata.RichTitleDetail
import com.clotube.app.data.metadata.TrailerAsset
import com.clotube.app.data.metadata.TrailerStreamOption
import com.clotube.app.data.metadata.WebVttCue
import com.clotube.app.model.WatchlistMediaType
import com.clotube.app.model.WatchlistStatus
import com.clotube.app.ui.components.WatchlistStatusBottomSheet
import com.clotube.app.ui.components.WatchlistStatusPill
import com.clotube.app.ui.theme.AccentBlue
import com.clotube.app.ui.theme.AccentPrimary
import com.clotube.app.ui.theme.CanvasDeep
import com.clotube.app.ui.theme.SurfaceBorder
import com.clotube.app.ui.theme.SurfaceDefault
import com.clotube.app.ui.theme.SurfaceElevated
import com.clotube.app.ui.theme.TextPrimary
import com.clotube.app.ui.theme.TextSecondary
import com.clotube.app.ui.theme.TextTertiary
import com.clotube.app.viewmodel.VideoViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TitleDetailScreen(
    title: String,
    mediaType: WatchlistMediaType,
    imdbId: String = "",
    tmdbId: Int? = null,
    year: String = "",
    fallbackPosterUrl: String = "",
    fallbackBackdropUrl: String = "",
    fallbackOverview: String = "",
    driveMovieId: String = "",
    driveSeriesId: String = "",
    viewModel: VideoViewModel,
    onBack: () -> Unit,
    onPlayDriveMovie: (movieId: String) -> Unit,
    onOpenDriveSeries: (seriesId: String) -> Unit,
    onOpenTitleDetail: (
        title: String,
        mediaType: WatchlistMediaType,
        imdbId: String,
        tmdbId: Int?,
        year: String,
        posterUrl: String,
        backdropUrl: String
    ) -> Unit,
    onJumpToWatchlistEntry: (entryIdOrNormalizedTitle: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val coroutineScope = rememberCoroutineScope()

    val driveMovies by viewModel.moviesList.collectAsState()
    val driveSeries by viewModel.seriesList.collectAsState()
    val sequences by viewModel.sequencesState.collectAsState()
    val watchlistSnapshot by viewModel.watchlistSnapshot.collectAsState()
    val revision = WatchlistManager.watchlistRevision

    var richDetail by remember(title, imdbId, tmdbId, mediaType) { mutableStateOf<RichTitleDetail?>(null) }
    var isResolvingDetail by remember(title, imdbId, tmdbId, mediaType) { mutableStateOf(true) }

    LaunchedEffect(title, imdbId, tmdbId, mediaType) {
        isResolvingDetail = true
        val resolved = OnlineMetadataResolver.resolveRichTitleDetail(
            context = context,
            title = title,
            mediaType = mediaType,
            imdbIdHint = imdbId,
            tmdbIdHint = tmdbId,
            yearHint = year,
            fallbackPosterUrl = fallbackPosterUrl,
            fallbackBackdropUrl = fallbackBackdropUrl,
            fallbackOverview = fallbackOverview
        )
        richDetail = resolved
        isResolvingDetail = false
    }

    val effectiveTitle = richDetail?.title?.ifBlank { title } ?: title
    val effectiveYear = richDetail?.year?.ifBlank { year } ?: year
    val effectiveImdbId = richDetail?.imdbId?.ifBlank { imdbId } ?: imdbId
    val effectivePosterUrl = remember(richDetail, fallbackPosterUrl) {
        listOf(richDetail?.posterUrl.orEmpty(), fallbackPosterUrl)
            .firstOrNull { it.isNotBlank() && !OnlineMetadataResolver.isDriveVideoFrameUrl(it) }
            .orEmpty()
    }
    val effectiveBackdropUrl = remember(richDetail, fallbackBackdropUrl, effectivePosterUrl) {
        listOf(richDetail?.backdropUrl.orEmpty(), fallbackBackdropUrl, effectivePosterUrl)
            .firstOrNull { it.isNotBlank() && !OnlineMetadataResolver.isDriveVideoFrameUrl(it) }
            .orEmpty()
    }

    val matchedDriveMovie = remember(driveMovies, driveMovieId, effectiveTitle, effectiveImdbId, mediaType) {
        if (mediaType == WatchlistMediaType.SERIES && driveMovieId.isBlank()) null
        else {
            driveMovieId.takeIf { it.isNotBlank() }?.let { id -> driveMovies.firstOrNull { it.id == id } }
                ?: DriveCatalogMatcher.findMatchingDriveMovie(driveMovies, effectiveImdbId, effectiveTitle)
        }
    }
    val matchedDriveSeries = remember(driveSeries, driveSeriesId, effectiveTitle, effectiveImdbId, mediaType) {
        if (mediaType == WatchlistMediaType.MOVIE && driveSeriesId.isBlank()) null
        else {
            driveSeriesId.takeIf { it.isNotBlank() }?.let { id -> driveSeries.firstOrNull { it.id == id } }
                ?: DriveCatalogMatcher.findMatchingDriveSeries(driveSeries, effectiveImdbId, effectiveTitle)
        }
    }

    val candidateLookupId = remember(effectiveImdbId, richDetail, tmdbId, effectiveTitle, mediaType) {
        when {
            effectiveImdbId.isNotBlank() -> effectiveImdbId
            richDetail?.canonicalId?.isNotBlank() == true -> richDetail!!.canonicalId
            tmdbId != null -> "${if (mediaType == WatchlistMediaType.SERIES) "tmdb_tv" else "tmdb_movie"}_$tmdbId"
            else -> "ext_${WatchlistManager.normalizeTitle(effectiveTitle).replace(" ", "_")}"
        }
    }

    val savedWatchlistEntry = remember(revision, watchlistSnapshot, candidateLookupId, effectiveTitle, matchedDriveMovie, matchedDriveSeries) {
        val driveKey = matchedDriveMovie?.id ?: matchedDriveSeries?.id ?: candidateLookupId
        val norm = WatchlistManager.normalizeTitle(effectiveTitle)
        watchlistSnapshot.items.firstOrNull {
            it.entry.id == driveKey || it.entry.id == candidateLookupId || it.entry.normalizedTitle == norm
        }?.entry
    }
    val watchlistStatus = remember(revision, candidateLookupId, effectiveTitle, matchedDriveMovie, matchedDriveSeries) {
        val driveKey = matchedDriveMovie?.id ?: matchedDriveSeries?.id ?: candidateLookupId
        val s1 = WatchlistManager.getStatus(driveKey, effectiveTitle)
        if (s1 != WatchlistStatus.UNWATCHED) s1 else WatchlistManager.getStatus(candidateLookupId, effectiveTitle)
    }

    var showWatchlistSheet by remember { mutableStateOf(false) }

    val matchingStudioPreset = remember(richDetail, effectiveTitle) {
        val normTitle = WatchlistManager.normalizeTitle(effectiveTitle)
        val normCollection = WatchlistManager.normalizeTitle(richDetail?.tmdbCollectionName.orEmpty())
        SequenceManager.STUDIO_PRESETS.firstOrNull { preset ->
            val normPreset = WatchlistManager.normalizeTitle(preset.name)
            (normCollection.isNotBlank() && (normCollection.contains(normPreset) || normPreset.contains(normCollection))) ||
                preset.keywords.any { kw ->
                    val nKw = WatchlistManager.normalizeTitle(kw)
                    nKw.isNotBlank() && (normTitle.contains(nKw) || (normCollection.isNotBlank() && normCollection.contains(nKw)))
                }
        }
    }
    val canSaveFranchise = remember(richDetail, matchingStudioPreset) {
        richDetail?.tmdbCollectionId != null || matchingStudioPreset != null
    }
    val franchiseDisplayName = remember(richDetail, matchingStudioPreset, effectiveTitle) {
        richDetail?.tmdbCollectionName?.takeIf { it.isNotBlank() }
            ?: matchingStudioPreset?.name
            ?: effectiveTitle
    }
    var isSavingFranchise by remember { mutableStateOf(false) }
    var franchiseSaved by remember(sequences, franchiseDisplayName) {
        val targetNorm = WatchlistManager.normalizeTitle(franchiseDisplayName)
        mutableStateOf(
            sequences.any { seq ->
                !seq.isDeleted && (
                    WatchlistManager.normalizeTitle(seq.name) == targetNorm ||
                        (matchingStudioPreset != null && seq.presetId == matchingStudioPreset.presetId)
                    )
            }
        )
    }

    // Inline / Fullscreen Trailer State
    val trailers = richDetail?.trailers.orEmpty()
    var activeTrailerIndex by remember(title, imdbId, tmdbId) { mutableIntStateOf(0) }
    var isTrailerPlaying by remember(title, imdbId, tmdbId) { mutableStateOf(false) }
    var isTrailerFullscreen by remember(title, imdbId, tmdbId) { mutableStateOf(false) }
    var activeTrailerAsset by remember(trailers, activeTrailerIndex) {
        mutableStateOf(trailers.getOrNull(activeTrailerIndex))
    }

    // Resolve streams on demand when a trailer without pre-resolved streams is selected
    LaunchedEffect(trailers, activeTrailerIndex, isTrailerPlaying) {
        val base = trailers.getOrNull(activeTrailerIndex)
        activeTrailerAsset = base
        if (base != null && base.streams.isEmpty() && !base.youtubeVideoId.isNullOrBlank()) {
            val resolved = OnlineMetadataResolver.resolveStreamsForTrailer(base)
            activeTrailerAsset = resolved
        }
    }

    // Orientation lifecycle safety for fullscreen trailer playback
    LaunchedEffect(isTrailerFullscreen) {
        if (activity != null) {
            activity.requestedOrientation = if (isTrailerFullscreen) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
    DisposableEffect(activity) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
    BackHandler(enabled = isTrailerFullscreen) {
        isTrailerFullscreen = false
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CanvasDeep)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 44.dp)
        ) {
            // 1. HERO BACKDROP / INLINE TRAILER VIEWPORT
            item(key = "detail_hero_viewport") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black)
                        .statusBarsPadding()
                        .aspectRatio(16f / 9f)
                ) {
                    if (isTrailerPlaying && !isTrailerFullscreen && activeTrailerAsset != null) {
                        InlineBackdropTrailerPlayer(
                            trailer = activeTrailerAsset!!,
                            isFullscreen = false,
                            hasNextTrailer = trailers.size > 1,
                            onNextTrailer = {
                                if (trailers.isNotEmpty()) {
                                    activeTrailerIndex = (activeTrailerIndex + 1) % trailers.size
                                }
                            },
                            onToggleFullscreen = { isTrailerFullscreen = true },
                            onCloseTrailer = {
                                isTrailerFullscreen = false
                                isTrailerPlaying = false
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        if (effectiveBackdropUrl.isNotBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(effectiveBackdropUrl)
                                    .crossfade(false)
                                    .bitmapConfig(Bitmap.Config.HARDWARE)
                                    .build(),
                                contentDescription = effectiveTitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(SurfaceElevated, CanvasDeep)
                                        )
                                    )
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colorStops = arrayOf(
                                            0.0f to Color(0x8008090D),
                                            0.45f to Color.Transparent,
                                            1.0f to CanvasDeep
                                        )
                                    )
                                )
                        )

                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0x9908090D))
                                .border(0.5.dp, SurfaceBorder, CircleShape)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        if (trailers.isNotEmpty()) {
                            Surface(
                                onClick = { isTrailerPlaying = true },
                                shape = RoundedCornerShape(24.dp),
                                color = Color(0xB310131B),
                                border = BorderStroke(1.dp, Color(0x40FFFFFF)),
                                modifier = Modifier.align(Alignment.Center)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Play Trailer",
                                        tint = TextPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "Play Trailer",
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        } else if (!isResolvingDetail) {
                            Surface(
                                onClick = {
                                    val q = listOf(effectiveTitle, effectiveYear, "official trailer")
                                        .filter { it.isNotBlank() }
                                        .joinToString(" ")
                                    val ytSearchUrl = "https://www.youtube.com/results?search_query=${Uri.encode(q)}"
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ytSearchUrl)))
                                    }
                                },
                                shape = RoundedCornerShape(24.dp),
                                color = Color(0xB310131B),
                                border = BorderStroke(1.dp, Color(0x40FFFFFF)),
                                modifier = Modifier.align(Alignment.Center)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = "Search Trailer on YouTube",
                                        tint = TextPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Search Trailer on YouTube ↗",
                                        color = TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Loading progress strip while network enrichment resolves
            if (isResolvingDetail) {
                item(key = "detail_loading_strip") {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = AccentBlue,
                        trackColor = SurfaceDefault
                    )
                }
            }

            // 2. TRAILER SWITCHER STRIP
            if (trailers.isNotEmpty()) {
                item(key = "detail_trailer_switcher") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                    ) {
                        Text(
                            text = "Trailers (${trailers.size})",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(trailers.size, key = { idx -> "tr_${trailers[idx].id}_$idx" }) { idx ->
                                val item = trailers[idx]
                                val isActive = isTrailerPlaying && idx == activeTrailerIndex
                                TrailerSwitcherPillButton(
                                    trailer = item,
                                    isActive = isActive,
                                    onClick = {
                                        activeTrailerIndex = idx
                                        isTrailerPlaying = true
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 3. POSTER HEADER, IMDB BADGE & METADATA PILLS
            item(key = "detail_poster_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier
                            .width(104.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceElevated)
                            .border(0.5.dp, SurfaceBorder, RoundedCornerShape(10.dp))
                    ) {
                        if (effectivePosterUrl.isNotBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(effectivePosterUrl)
                                    .size(width = 240, height = 360)
                                    .crossfade(false)
                                    .bitmapConfig(Bitmap.Config.HARDWARE)
                                    .build(),
                                contentDescription = effectiveTitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = if (mediaType == WatchlistMediaType.SERIES) Icons.Rounded.Tv else Icons.Rounded.Movie,
                                contentDescription = null,
                                tint = TextTertiary,
                                modifier = Modifier
                                    .size(30.dp)
                                    .align(Alignment.Center)
                            )
                        }

                        if (watchlistStatus != WatchlistStatus.UNWATCHED) {
                            WatchlistStatusPill(
                                status = watchlistStatus,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(6.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = effectiveTitle,
                            color = TextPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 25.sp
                        )

                        val tagline = richDetail?.tagline.orEmpty()
                        if (tagline.isNotBlank()) {
                            Text(
                                text = tagline,
                                color = TextSecondary,
                                fontSize = 12.sp,
                                fontStyle = FontStyle.Italic,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        val cert = richDetail?.contentRating.orEmpty()
                        val runtime = richDetail?.runtimeFormatted.orEmpty()
                        val relDate = richDetail?.releaseDate.orEmpty()
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (effectiveYear.isNotBlank()) {
                                MetadataBadgePill(text = effectiveYear)
                            }
                            if (cert.isNotBlank()) {
                                MetadataBadgePill(text = cert, isHighlighted = true)
                            }
                            if (runtime.isNotBlank()) {
                                MetadataBadgePill(text = runtime)
                            }
                            if (relDate.isNotBlank() && relDate != effectiveYear) {
                                MetadataBadgePill(text = relDate)
                            }
                            MetadataBadgePill(
                                text = if (mediaType == WatchlistMediaType.SERIES) "Series" else "Movie"
                            )
                        }

                        val imdbRating = richDetail?.imdbRating.orEmpty()
                        val tmdbRating = richDetail?.tmdbRating.orEmpty()
                        val voteCount = richDetail?.imdbVoteCount.orEmpty()
                        if (imdbRating.isNotBlank() || tmdbRating.isNotBlank()) {
                            Surface(
                                onClick = {
                                    if (effectiveImdbId.isNotBlank()) {
                                        val intent = Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://www.imdb.com/title/$effectiveImdbId/")
                                        )
                                        runCatching { context.startActivity(intent) }
                                    }
                                },
                                enabled = effectiveImdbId.isNotBlank(),
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0x1FF5C518),
                                border = BorderStroke(0.5.dp, Color(0x66F5C518))
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Star,
                                        contentDescription = null,
                                        tint = Color(0xFFF5C518),
                                        modifier = Modifier.size(15.dp)
                                    )
                                    val displayScore = imdbRating.ifBlank { tmdbRating }
                                    Text(
                                        text = "$displayScore/10",
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (voteCount.isNotBlank()) {
                                        Text(
                                            text = "($voteCount)",
                                            color = TextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    if (effectiveImdbId.isNotBlank()) {
                                        Text(
                                            text = "IMDb ↗",
                                            color = Color(0xFFF5C518),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. GENRES, OVERVIEW & CREATOR CREDIT
            item(key = "detail_overview_and_genres") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val genres = richDetail?.genres.orEmpty()
                    if (genres.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            genres.forEach { genreName ->
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = SurfaceElevated,
                                    border = BorderStroke(0.5.dp, SurfaceBorder)
                                ) {
                                    Text(
                                        text = genreName,
                                        color = AccentPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }

                    val overview = richDetail?.overview?.ifBlank { fallbackOverview } ?: fallbackOverview
                    if (overview.isNotBlank()) {
                        Text(
                            text = overview,
                            color = TextSecondary,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                    } else if (!isResolvingDetail) {
                        Text(
                            text = "No synopsis available yet for this title.",
                            color = TextTertiary,
                            fontSize = 12.sp
                        )
                    }

                    val directorOrCreator = richDetail?.directorOrCreator.orEmpty()
                    if (directorOrCreator.isNotBlank()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (mediaType == WatchlistMediaType.SERIES) "Creator:" else "Director:",
                                color = TextTertiary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = directorOrCreator,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // 5. PRIMARY ACTIONS (Watch Now / Open Series, Watchlist Split, Franchise Sequence)
            item(key = "detail_action_buttons") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (matchedDriveMovie != null) {
                        Button(
                            onClick = { onPlayDriveMovie(matchedDriveMovie.id) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentBlue,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Watch Now",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else if (matchedDriveSeries != null) {
                        Button(
                            onClick = { onOpenDriveSeries(matchedDriveSeries.id) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentBlue,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tv,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Open Series",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showWatchlistSheet = true },
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, SurfaceBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = SurfaceDefault,
                                contentColor = TextPrimary
                            )
                        ) {
                            Icon(
                                imageVector = if (watchlistStatus == WatchlistStatus.UNWATCHED) {
                                    Icons.Rounded.BookmarkAdd
                                } else {
                                    Icons.Rounded.Check
                                },
                                contentDescription = null,
                                tint = if (watchlistStatus == WatchlistStatus.UNWATCHED) AccentPrimary else AccentBlue,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            val label = when (watchlistStatus) {
                                WatchlistStatus.UNWATCHED -> "Add to Watchlist"
                                WatchlistStatus.WATCH_LATER -> "Watch Later"
                                WatchlistStatus.WATCHED -> "Watched"
                                WatchlistStatus.REWATCH -> "Rewatch"
                            }
                            Text(
                                text = label,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (watchlistStatus != WatchlistStatus.UNWATCHED) {
                            val jumpId = savedWatchlistEntry?.id ?: candidateLookupId
                            OutlinedButton(
                                onClick = { onJumpToWatchlistEntry(jumpId) },
                                modifier = Modifier.height(42.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color(0x663877EE)),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = Color(0x1A3877EE),
                                    contentColor = AccentBlue
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp)
                            ) {
                                Text(
                                    text = "View in Watchlist ↗",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    if (canSaveFranchise) {
                        OutlinedButton(
                            onClick = {
                                if (!isSavingFranchise && !franchiseSaved) {
                                    isSavingFranchise = true
                                    coroutineScope.launch {
                                        val created = withContext(Dispatchers.IO) {
                                            val seq = SequenceManager.resolveAndCreateFranchiseSequence(
                                                context = context,
                                                queryTitle = franchiseDisplayName,
                                                tmdbCollectionId = richDetail?.tmdbCollectionId,
                                                driveMovies = driveMovies,
                                                driveSeries = driveSeries
                                            )
                                            if (seq != null) {
                                                DriveSequenceSync.getInstance(context).enqueuePush()
                                            }
                                            seq != null
                                        }
                                        isSavingFranchise = false
                                        if (created) {
                                            franchiseSaved = true
                                            Toast.makeText(
                                                context,
                                                "Saved franchise sequence in release order",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                }
                            },
                            enabled = !isSavingFranchise,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (franchiseSaved) Color(0x6610B981) else SurfaceBorder
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (franchiseSaved) Color(0x1A10B981) else SurfaceElevated,
                                contentColor = if (franchiseSaved) Color(0xFF34D399) else TextPrimary
                            )
                        ) {
                            Icon(
                                imageVector = if (franchiseSaved) {
                                    Icons.Rounded.PlaylistAddCheck
                                } else {
                                    Icons.AutoMirrored.Rounded.PlaylistAdd
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = when {
                                    isSavingFranchise -> "Building Franchise Sequence..."
                                    franchiseSaved -> "Saved to Sequences ✓"
                                    else -> "Save Franchise in Release Order"
                                },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // 6. TOP CAST CAROUSEL
            val cast = richDetail?.cast.orEmpty()
            if (cast.isNotEmpty()) {
                item(key = "detail_cast_section") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                    ) {
                        Text(
                            text = "Top Cast",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(cast, key = { "${it.id}_${it.name}" }) { member ->
                                CastMemberCard(member = member)
                            }
                        }
                    }
                }
            }

            // 7. MORE LIKE THIS CAROUSEL
            val moreLikeThis = richDetail?.moreLikeThis.orEmpty()
            if (moreLikeThis.isNotEmpty()) {
                item(key = "detail_more_like_this") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp)
                    ) {
                        Text(
                            text = "More Like This",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(moreLikeThis, key = { "rec_${it.id}_${it.title}" }) { rec ->
                                RecommendationPosterCard(
                                    item = rec,
                                    onClick = {
                                        if (rec.overview.isNotBlank()) {
                                            OnlineMetadataResolver.seedOverviewHint(rec.title, rec.mediaType, rec.overview)
                                        }
                                        val recImdb = if (rec.id.startsWith("imdb_")) rec.id.removePrefix("imdb_") else ""
                                        val recTmdb = when {
                                            rec.id.startsWith("tmdb_movie_") -> rec.id.removePrefix("tmdb_movie_").toIntOrNull()
                                            rec.id.startsWith("tmdb_tv_") -> rec.id.removePrefix("tmdb_tv_").toIntOrNull()
                                            else -> null
                                        }
                                        onOpenTitleDetail(
                                            rec.title,
                                            rec.mediaType,
                                            recImdb,
                                            recTmdb,
                                            rec.year,
                                            rec.posterUrl,
                                            rec.backdropUrl
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // FULLSCREEN TRAILER PLAYER OVERLAY (renders seamlessly above Detail content)
        if (isTrailerPlaying && isTrailerFullscreen && activeTrailerAsset != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(20f)
                    .background(Color.Black)
                    .navigationBarsPadding()
            ) {
                InlineBackdropTrailerPlayer(
                    trailer = activeTrailerAsset!!,
                    isFullscreen = true,
                    hasNextTrailer = trailers.size > 1,
                    onNextTrailer = {
                        if (trailers.isNotEmpty()) {
                            activeTrailerIndex = (activeTrailerIndex + 1) % trailers.size
                        }
                    },
                    onToggleFullscreen = { isTrailerFullscreen = false },
                    onCloseTrailer = {
                        isTrailerFullscreen = false
                        isTrailerPlaying = false
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (showWatchlistSheet) {
            val targetResult = remember(
                candidateLookupId,
                effectiveTitle,
                mediaType,
                effectiveYear,
                richDetail,
                effectivePosterUrl,
                effectiveBackdropUrl,
                matchedDriveMovie,
                matchedDriveSeries
            ) {
                GlobalSearchResult(
                    id = matchedDriveMovie?.id ?: matchedDriveSeries?.id ?: candidateLookupId,
                    title = effectiveTitle,
                    normalizedTitle = WatchlistManager.normalizeTitle(effectiveTitle),
                    mediaType = mediaType,
                    year = effectiveYear,
                    genre = richDetail?.genres?.take(3)?.joinToString(", ").orEmpty(),
                    overview = richDetail?.overview.orEmpty(),
                    posterUrl = effectivePosterUrl,
                    backdropUrl = effectiveBackdropUrl,
                    rating = richDetail?.imdbRating?.ifBlank { richDetail?.tmdbRating.orEmpty() }.orEmpty(),
                    isInDrive = matchedDriveMovie != null || matchedDriveSeries != null,
                    driveMovie = matchedDriveMovie,
                    driveSeries = matchedDriveSeries
                )
            }
            WatchlistStatusBottomSheet(
                title = effectiveTitle,
                currentStatus = watchlistStatus,
                onSelectStatus = { newStatus ->
                    viewModel.updateWatchlistStatus(targetResult, newStatus)
                    coroutineScope.launch(Dispatchers.IO) {
                        DriveWatchlistSync.getInstance(context).enqueuePush()
                    }
                },
                onDismiss = { showWatchlistSheet = false }
            )
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun InlineBackdropTrailerPlayer(
    trailer: TrailerAsset,
    isFullscreen: Boolean,
    hasNextTrailer: Boolean = false,
    onNextTrailer: () -> Unit = {},
    onToggleFullscreen: () -> Unit,
    onCloseTrailer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val playerScope = rememberCoroutineScope()

    var streams by remember(trailer.id, trailer.streams) { mutableStateOf(trailer.streams) }
    var selectedStreamIndex by remember(trailer.id) { mutableIntStateOf(0) }
    var isStreamResolving by remember(trailer.id) { mutableStateOf(trailer.streams.isEmpty()) }
    var embedRestricted by remember(trailer.id) { mutableStateOf(false) }
    var retryingDirectStreams by remember(trailer.id) { mutableStateOf(false) }
    var isPaused by remember(trailer.id) { mutableStateOf(false) }
    var isMuted by remember(trailer.id) { mutableStateOf(false) }
    var showQualityMenu by remember { mutableStateOf(false) }
    var showControls by remember { mutableStateOf(true) }

    // Closed Captions (WebVTT) state
    var captionsEnabled by remember(trailer.id) { mutableStateOf(false) }
    var captionCues by remember(trailer.id) { mutableStateOf<List<WebVttCue>>(emptyList()) }
    var captionsLoaded by remember(trailer.id) { mutableStateOf(false) }
    var noCaptionsOsd by remember { mutableStateOf(false) }
    var currentPosMs by remember(trailer.id) { mutableLongStateOf(0L) }

    LaunchedEffect(trailer) {
        if (trailer.streams.isEmpty() && !trailer.youtubeVideoId.isNullOrBlank()) {
            isStreamResolving = true
            val resolved = OnlineMetadataResolver.resolveStreamsForTrailer(trailer)
            streams = resolved.streams
            isStreamResolving = false
        } else {
            streams = trailer.streams
            isStreamResolving = false
        }
    }

    LaunchedEffect(captionsEnabled, trailer.captionUrl) {
        if (captionsEnabled && !captionsLoaded) {
            val cues = OnlineMetadataResolver.resolveTrailerWebVttCaptions(trailer)
            captionCues = cues
            captionsLoaded = true
            if (cues.isEmpty()) {
                captionsEnabled = false
                noCaptionsOsd = true
                delay(2200L)
                noCaptionsOsd = false
            }
        }
    }

    val activeStream: TrailerStreamOption? = streams.getOrNull(selectedStreamIndex) ?: streams.firstOrNull()

    val appContext = context.applicationContext
    val exoPlayer = remember(appContext) {
        ExoPlayer.Builder(appContext)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    var lastLoadedTrailerId by remember(exoPlayer) { mutableStateOf<String?>(null) }
    var hasExhaustedStreams by remember(trailer.id) { mutableStateOf(false) }
    val triedStreamIndices = remember(trailer.id) { mutableSetOf<Int>() }
    var isBuffering by remember(trailer.id) { mutableStateOf(false) }
    var isEnded by remember(trailer.id) { mutableStateOf(false) }
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

    // Load stream into ExoPlayer & preserve resume position when switching quality on same trailer
    LaunchedEffect(exoPlayer, trailer.id, activeStream?.url, hasExhaustedStreams) {
        if (hasExhaustedStreams) return@LaunchedEffect
        val stream = activeStream ?: return@LaunchedEffect
        triedStreamIndices.add(selectedStreamIndex)

        val isSameTrailer = (lastLoadedTrailerId == trailer.id)
        val resumePos = if (isSameTrailer) {
            exoPlayer.currentPosition.takeIf { it != Media3C.TIME_UNSET && it > 0L } ?: 0L
        } else {
            0L
        }
        lastLoadedTrailerId = trailer.id

        val effectiveUserAgent = stream.userAgent?.takeIf { it.isNotBlank() } ?: "Mozilla/5.0"
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(effectiveUserAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)

        val mediaItem = MediaItem.fromUri(stream.url)
        val mediaSource = if (stream.isHls || stream.url.contains(".m3u8", ignoreCase = true)) {
            HlsMediaSource.Factory(httpDataSourceFactory).createMediaSource(mediaItem)
        } else {
            ProgressiveMediaSource.Factory(httpDataSourceFactory).createMediaSource(mediaItem)
        }

        isBuffering = true
        isEnded = false
        isPaused = false
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        exoPlayer.setMediaSource(mediaSource, resumePos)
        exoPlayer.volume = if (isMuted) 0f else 1f
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    LaunchedEffect(exoPlayer, isMuted) {
        exoPlayer.volume = if (isMuted) 0f else 1f
    }

    // Poll position/duration every 250ms so controls and WebVTT caption cues stay synced
    LaunchedEffect(exoPlayer, trailer.id) {
        while (true) {
            delay(250L)
            val pos = exoPlayer.currentPosition
            if (pos != Media3C.TIME_UNSET && pos >= 0L) {
                currentPosMs = pos
            }
        }
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    runCatching {
                        exoPlayer.pause()
                        isPaused = true
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    playerViewRef?.let { view ->
                        if (view.player == null) {
                            view.player = exoPlayer
                        }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = (playbackState == Player.STATE_BUFFERING)
                isEnded = (playbackState == Player.STATE_ENDED)
                if (playbackState == Player.STATE_ENDED) {
                    isPaused = true
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPaused = !playing
                if (playing) {
                    isBuffering = false
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val nextIdx = streams.indices.firstOrNull { it !in triedStreamIndices && it > selectedStreamIndex }
                    ?: streams.indices.firstOrNull { it !in triedStreamIndices }
                if (nextIdx != null) {
                    selectedStreamIndex = nextIdx
                } else {
                    runCatching { exoPlayer.stop() }
                    isBuffering = false
                    isPaused = true
                    hasExhaustedStreams = true
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            playerViewRef?.player = null
            playerViewRef = null
            exoPlayer.removeListener(listener)
            runCatching { exoPlayer.stop() }
            runCatching { exoPlayer.release() }
        }
    }

    val activeCueText = remember(captionsEnabled, captionCues, currentPosMs) {
        if (!captionsEnabled || captionCues.isEmpty()) ""
        else captionCues.firstOrNull { currentPosMs in it.startMs..it.endMs }?.text.orEmpty()
    }

    val canPlayDirect = activeStream != null && !hasExhaustedStreams
    val isUsingWebView = !canPlayDirect &&
        !isStreamResolving &&
        !embedRestricted &&
        !trailer.youtubeVideoId.isNullOrBlank()
    var trailerWebView by remember(trailer.id) { mutableStateOf<WebView?>(null) }

    DisposableEffect(lifecycleOwner, trailerWebView) {
        val wv = trailerWebView
        if (wv == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> runCatching { wv.onPause() }
                    Lifecycle.Event.ON_RESUME -> runCatching { wv.onResume() }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }
    }

    DisposableEffect(trailerWebView) {
        val wv = trailerWebView
        onDispose {
            if (wv != null) {
                runCatching {
                    wv.stopLoading()
                    wv.loadUrl("about:blank")
                    wv.destroy()
                }
            }
        }
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .then(
                if (!isUsingWebView) Modifier.clickable { showControls = !showControls }
                else Modifier
            )
    ) {
        if (canPlayDirect) {
            AndroidView(
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(R.layout.clotube_player_view, null, false) as PlayerView).apply {
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        player = exoPlayer
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        keepScreenOn = !isPaused && !isEnded
                        playerViewRef = this
                    }
                },
                update = { view ->
                    playerViewRef = view
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                    view.useController = false
                    view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    view.keepScreenOn = !isPaused && !isEnded
                },
                onReset = { view ->
                    view.player = null
                    if (playerViewRef === view) playerViewRef = null
                },
                onRelease = { view ->
                    view.player = null
                    if (playerViewRef === view) playerViewRef = null
                },
                modifier = Modifier.fillMaxSize()
            )
            if (isBuffering) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
        } else if (isUsingWebView) {
            val safeYtId = remember(trailer.youtubeVideoId) {
                trailer.youtubeVideoId.orEmpty().replace(Regex("[^a-zA-Z0-9_-]"), "")
            }
            val iframeHtml = remember(safeYtId) {
                """
                <!DOCTYPE html>
                <html>
                <head>
                <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
                <style>
                html, body, #player { margin: 0; padding: 0; width: 100%; height: 100%; background: #000000; overflow: hidden; }
                </style>
                </head>
                <body>
                <div id="player"></div>
                <script src="https://www.youtube.com/iframe_api"></script>
                <script>
                var player;
                function onYouTubeIframeAPIReady() {
                  player = new YT.Player('player', {
                    width: '100%',
                    height: '100%',
                    videoId: '$safeYtId',
                    playerVars: {
                      autoplay: 1,
                      playsinline: 1,
                      rel: 0,
                      modestbranding: 1,
                      enablejsapi: 1,
                      origin: 'https://www.youtube.com'
                    },
                    events: {
                      onError: function(event) {
                        if (window.ClotubeBridge && window.ClotubeBridge.onPlayerError) {
                          window.ClotubeBridge.onPlayerError(event.data || 152);
                        }
                      }
                    }
                  });
                }
                </script>
                </body>
                </html>
                """.trimIndent()
            }

            AndroidView(
                factory = { ctx ->
                    val mobileChromeUa =
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                    val jsBridge = object {
                        @JavascriptInterface
                        fun onPlayerError(errorCode: Int) {
                            if (errorCode in setOf(101, 150, 152, 153)) {
                                Handler(Looper.getMainLooper()).post {
                                    if (!embedRestricted) {
                                        embedRestricted = true
                                        retryingDirectStreams = true
                                        playerScope.launch {
                                            val resolved = withContext(Dispatchers.IO) {
                                                OnlineMetadataResolver.resolveStreamsForTrailer(trailer)
                                            }
                                            if (resolved.streams.isNotEmpty()) {
                                                triedStreamIndices.clear()
                                                hasExhaustedStreams = false
                                                selectedStreamIndex = 0
                                                streams = resolved.streams
                                                embedRestricted = false
                                            }
                                            retryingDirectStreams = false
                                        }
                                    }
                                }
                            }
                        }
                    }
                    WebView(ctx).apply {
                        setLayerType(View.LAYER_TYPE_HARDWARE, null)
                        setBackgroundColor(android.graphics.Color.BLACK)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.userAgentString = mobileChromeUa
                        webChromeClient = WebChromeClient()
                        webViewClient = WebViewClient()
                        addJavascriptInterface(jsBridge, "ClotubeBridge")
                        loadDataWithBaseURL(
                            "https://www.youtube.com",
                            iframeHtml,
                            "text/html",
                            "UTF-8",
                            null
                        )
                        trailerWebView = this
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

            // Minimal top-right & bottom-right controls over WebView without blocking player center
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
            ) {
                Surface(
                    onClick = {
                        val ytUrl = "https://www.youtube.com/watch?v=${trailer.youtubeVideoId}"
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ytUrl)))
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xB310131B),
                    border = BorderStroke(0.5.dp, SurfaceBorder)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "YouTube",
                            color = TextPrimary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "Open in YouTube",
                            tint = TextSecondary,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onCloseTrailer,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(0xB310131B))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close Trailer",
                        tint = TextPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            IconButton(
                onClick = onToggleFullscreen,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color(0xB310131B))
            ) {
                Icon(
                    imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    contentDescription = if (isFullscreen) "Exit Fullscreen" else "Fullscreen",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        } else {
            if (trailer.thumbnailUrl.isNotBlank()) {
                AsyncImage(
                    model = trailer.thumbnailUrl,
                    contentDescription = trailer.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xB308090D)),
                contentAlignment = Alignment.Center
            ) {
                IconButton(
                    onClick = onCloseTrailer,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(Color(0xB310131B))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close Trailer",
                        tint = TextPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }

                if (isStreamResolving || retryingDirectStreams) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(color = AccentBlue, modifier = Modifier.size(28.dp))
                        Text(
                            text = if (retryingDirectStreams) "Switching to direct stream..." else "Resolving trailer stream...",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(horizontal = 20.dp)
                    ) {
                        Text(
                            text = if (embedRestricted) {
                                "Publisher restricted in-app embed"
                            } else {
                                "Direct stream unavailable"
                            },
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!trailer.youtubeVideoId.isNullOrBlank()) {
                                Surface(
                                    onClick = {
                                        val ytUrl = "https://www.youtube.com/watch?v=${trailer.youtubeVideoId}"
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ytUrl)))
                                        }
                                    },
                                    shape = RoundedCornerShape(18.dp),
                                    color = AccentBlue
                                ) {
                                    Text(
                                        text = "Watch on YouTube ↗",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            } else if (!trailer.imdbVideoId.isNullOrBlank()) {
                                Surface(
                                    onClick = {
                                        val imdbVidUrl = "https://www.imdb.com/video/${trailer.imdbVideoId}/"
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(imdbVidUrl)))
                                        }
                                    },
                                    shape = RoundedCornerShape(18.dp),
                                    color = AccentBlue
                                ) {
                                    Text(
                                        text = "Watch on IMDb ↗",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }

                            if (hasNextTrailer) {
                                Surface(
                                    onClick = onNextTrailer,
                                    shape = RoundedCornerShape(18.dp),
                                    color = SurfaceElevated,
                                    border = BorderStroke(1.dp, SurfaceBorder)
                                ) {
                                    Text(
                                        text = "Next Trailer",
                                        color = TextPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Synchronized WebVTT Closed Captions Overlay
        if (activeCueText.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color(0xCC000000),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = if (showControls) 52.dp else 18.dp)
            ) {
                Text(
                    text = activeCueText,
                    color = Color.White,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        // "No captions available" brief OSD badge
        AnimatedVisibility(
            visible = noCaptionsOsd,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xCC10131B),
                border = BorderStroke(0.5.dp, SurfaceBorder)
            ) {
                Text(
                    text = "No captions available",
                    color = TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        // Top & Center Player Controls Overlay
        AnimatedVisibility(
            visible = showControls && !isUsingWebView,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xB3000000), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = trailer.title,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!trailer.youtubeVideoId.isNullOrBlank()) {
                            Surface(
                                onClick = {
                                    val ytUrl = "https://www.youtube.com/watch?v=${trailer.youtubeVideoId}"
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ytUrl)))
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0x9910131B),
                                border = BorderStroke(0.5.dp, SurfaceBorder)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = "YouTube",
                                        color = TextPrimary,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = "Open in YouTube",
                                        tint = TextSecondary,
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = onCloseTrailer,
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(0x9910131B))
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close Trailer",
                                tint = TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                // Center Play / Pause button
                if (canPlayDirect && !isBuffering) {
                    IconButton(
                        onClick = {
                            if (isEnded) {
                                exoPlayer.seekTo(0L)
                                exoPlayer.playWhenReady = true
                                exoPlayer.play()
                                isPaused = false
                            } else if (isPaused) {
                                exoPlayer.playWhenReady = true
                                exoPlayer.play()
                                isPaused = false
                            } else {
                                exoPlayer.pause()
                                isPaused = true
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color(0x9908090D))
                            .border(0.5.dp, SurfaceBorder, CircleShape)
                    ) {
                        Icon(
                            imageVector = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = if (isPaused) "Play" else "Pause",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                // Bottom Controls Bar (Mute, Quality Picker, CC, Fullscreen)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xCC000000))
                            )
                        )
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { isMuted = !isMuted },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = if (isMuted) {
                                Icons.AutoMirrored.Rounded.VolumeOff
                            } else {
                                Icons.AutoMirrored.Rounded.VolumeUp
                            },
                            contentDescription = if (isMuted) "Unmute" else "Mute",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Quality Switcher Pill
                        if (streams.isNotEmpty()) {
                            Box {
                                Surface(
                                    onClick = { showQualityMenu = true },
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xB3181C26),
                                    border = BorderStroke(0.5.dp, SurfaceBorder)
                                ) {
                                    Text(
                                        text = activeStream?.qualityLabel ?: "Auto",
                                        color = TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                DropdownMenu(
                                    expanded = showQualityMenu,
                                    onDismissRequest = { showQualityMenu = false },
                                    modifier = Modifier.background(SurfaceElevated)
                                ) {
                                    streams.forEachIndexed { idx, opt ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = opt.qualityLabel,
                                                    fontSize = 12.sp,
                                                    color = if (idx == selectedStreamIndex) AccentBlue else TextPrimary,
                                                    fontWeight = if (idx == selectedStreamIndex) FontWeight.Bold else FontWeight.Normal
                                                )
                                            },
                                            onClick = {
                                                selectedStreamIndex = idx
                                                showQualityMenu = false
                                            },
                                            colors = MenuDefaults.itemColors(textColor = TextPrimary)
                                        )
                                    }
                                }
                            }
                        }

                        // CC Toggle
                        IconButton(
                            onClick = { captionsEnabled = !captionsEnabled },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = if (captionsEnabled) {
                                    Icons.Rounded.ClosedCaption
                                } else {
                                    Icons.Rounded.ClosedCaptionOff
                                },
                                contentDescription = "Toggle Captions",
                                tint = if (captionsEnabled) AccentBlue else Color.White,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        // Fullscreen Toggle
                        IconButton(
                            onClick = onToggleFullscreen,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = if (isFullscreen) {
                                    Icons.Rounded.FullscreenExit
                                } else {
                                    Icons.Rounded.Fullscreen
                                },
                                contentDescription = if (isFullscreen) "Exit Fullscreen" else "Fullscreen",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrailerSwitcherPillButton(
    trailer: TrailerAsset,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (isActive) Color(0x263877EE) else SurfaceDefault,
        border = BorderStroke(
            width = if (isActive) 1.dp else 0.5.dp,
            color = if (isActive) AccentBlue else SurfaceBorder
        ),
        modifier = Modifier.width(164.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(SurfaceElevated)
            ) {
                if (trailer.thumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(trailer.thumbnailUrl)
                            .size(width = 160, height = 90)
                            .crossfade(false)
                            .build(),
                        contentDescription = trailer.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier
                        .size(16.dp)
                        .align(Alignment.Center)
                )
            }
            Text(
                text = trailer.title,
                color = if (isActive) AccentBlue else TextPrimary,
                fontSize = 11.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun MetadataBadgePill(
    text: String,
    isHighlighted: Boolean = false
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (isHighlighted) Color(0x26E2E8F0) else SurfaceElevated,
        border = BorderStroke(0.5.dp, SurfaceBorder)
    ) {
        Text(
            text = text,
            color = if (isHighlighted) TextPrimary else TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun CastMemberCard(member: RichCastMember) {
    val context = LocalContext.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(82.dp)
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(SurfaceElevated)
                .border(0.5.dp, SurfaceBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (member.profileUrl.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(member.profileUrl)
                        .size(width = 128, height = 128)
                        .crossfade(false)
                        .bitmapConfig(Bitmap.Config.HARDWARE)
                        .build(),
                    contentDescription = member.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                val initials = remember(member.name) {
                    member.name
                        .split(" ")
                        .filter { it.isNotBlank() }
                        .take(2)
                        .joinToString("") { it.first().uppercaseChar().toString() }
                        .ifBlank { "?" }
                }
                Text(
                    text = initials,
                    color = TextSecondary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = member.name,
            color = TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        if (member.character.isNotBlank()) {
            Text(
                text = member.character,
                color = TextTertiary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun RecommendationPosterCard(
    item: GlobalSearchResult,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val artworkUrl = item.posterUrl.ifBlank { item.backdropUrl }
    Column(
        modifier = Modifier
            .width(120.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(SurfaceElevated)
                .border(0.5.dp, SurfaceBorder, RoundedCornerShape(10.dp))
        ) {
            if (artworkUrl.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(artworkUrl)
                        .size(width = 240, height = 360)
                        .crossfade(false)
                        .bitmapConfig(Bitmap.Config.HARDWARE)
                        .build(),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = if (item.mediaType == WatchlistMediaType.SERIES) Icons.Rounded.Tv else Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = TextTertiary,
                    modifier = Modifier
                        .size(24.dp)
                        .align(Alignment.Center)
                )
            }

            if (item.rating.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xCC08090D),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Star,
                            contentDescription = null,
                            tint = Color(0xFFF5C518),
                            modifier = Modifier.size(10.dp)
                        )
                        Text(
                            text = item.rating,
                            color = TextPrimary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(5.dp))
        Text(
            text = item.title,
            color = TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (item.year.isNotBlank()) {
            Text(
                text = item.year,
                color = TextTertiary,
                fontSize = 10.sp
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
