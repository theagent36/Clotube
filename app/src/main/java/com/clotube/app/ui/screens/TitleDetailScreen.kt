package com.clotube.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAddCheck
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.clotube.app.R
import com.clotube.app.data.DriveCatalogMatcher
import com.clotube.app.data.DriveSequenceSync
import com.clotube.app.data.DriveWatchlistSync
import com.clotube.app.data.SequenceManager
import com.clotube.app.data.TmdbKeyPreferences
import com.clotube.app.data.WatchlistManager
import com.clotube.app.data.metadata.GlobalSearchResult
import com.clotube.app.data.metadata.OnlineMetadataResolver
import com.clotube.app.data.metadata.RichCastMember
import com.clotube.app.data.metadata.RichCrewMember
import com.clotube.app.data.metadata.RichMediaPhoto
import com.clotube.app.data.metadata.RichTitleDetail
import com.clotube.app.data.metadata.RichUserReview
import com.clotube.app.data.metadata.TrailerAsset
import com.clotube.app.model.WatchlistMediaType
import com.clotube.app.model.WatchlistStatus
import com.clotube.app.ui.components.WatchlistBookmarkButton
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
import java.time.LocalDate
import java.util.Locale

private val ImdbGold = Color(0xFFF5C518)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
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
    modifier: Modifier = Modifier,
    onSearchQuery: (String) -> Unit = {},
    onGenreClick: (String) -> Unit = {},
    onOpenTmdbSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val activity = remember(context) { context.findActivity() }
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val driveMovies by viewModel.moviesList.collectAsState()
    val driveSeries by viewModel.seriesList.collectAsState()
    val sequences by viewModel.sequencesState.collectAsState()
    val watchlistSnapshot by viewModel.watchlistSnapshot.collectAsState()
    val savedTmdbCred by TmdbKeyPreferences.credentialState.collectAsState()
    val tmdbAuthError by TmdbKeyPreferences.authErrorState.collectAsState()
    val needsTmdbKey = savedTmdbCred.isBlank() || tmdbAuthError != null
    var isTmdbBannerDismissed by rememberSaveable(tmdbAuthError) { mutableStateOf(false) }
    val revision = WatchlistManager.watchlistRevision

    var richDetail by remember(title, imdbId, tmdbId, mediaType) { mutableStateOf<RichTitleDetail?>(null) }
    var isResolvingDetail by remember(title, imdbId, tmdbId, mediaType) { mutableStateOf(true) }
    var refreshTrigger by remember(title, imdbId, tmdbId, mediaType) { mutableIntStateOf(0) }

    LaunchedEffect(title, imdbId, tmdbId, mediaType, refreshTrigger) {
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
            fallbackOverview = fallbackOverview,
            forceRefresh = refreshTrigger > 0
        )
        richDetail = resolved
        isResolvingDetail = false
        if (refreshTrigger > 0) {
            Toast.makeText(context, "Metadata refreshed", Toast.LENGTH_SHORT).show()
        }
    }

    val effectiveTitle = richDetail?.title?.ifBlank { title } ?: title
    val effectiveOriginalTitle = richDetail?.originalTitle.orEmpty()
    val effectiveYear = richDetail?.year?.ifBlank { year } ?: year
    val effectiveImdbId = richDetail?.imdbId?.ifBlank { imdbId } ?: imdbId
    val effectiveTmdbId = richDetail?.tmdbId ?: tmdbId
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
    var showOverflowMenu by remember { mutableStateOf(false) }
    var isOverviewExpanded by remember(title, imdbId, tmdbId) { mutableStateOf(false) }
    var showCastCrewSheet by remember { mutableStateOf(false) }
    var lightboxInitialIndex by remember { mutableStateOf<Int?>(null) }
    var lightboxPhotos by remember { mutableStateOf<List<RichMediaPhoto>>(emptyList()) }
    var pendingRecWatchlistItem by remember { mutableStateOf<GlobalSearchResult?>(null) }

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

    val trailers = richDetail?.trailers.orEmpty()
    val productionCompanies = richDetail?.productionCompanies.orEmpty()
    val officialTrailer = remember(trailers) {
        trailers.firstOrNull { !it.youtubeVideoId.isNullOrBlank() } ?: trailers.firstOrNull()
    }
    val officialTrailerUrl = remember(officialTrailer, effectiveTitle, effectiveYear, productionCompanies) {
        OnlineMetadataResolver.buildOfficialTrailerUrl(
            trailer = officialTrailer,
            title = effectiveTitle,
            year = effectiveYear,
            productionCompanies = productionCompanies
        )
    }
    val photos = richDetail?.photos.orEmpty()
    val cast = richDetail?.cast.orEmpty()
    val crew = richDetail?.fullCrew.orEmpty()
    val moreLikeThis = richDetail?.moreLikeThis.orEmpty()
    val genres = richDetail?.genres.orEmpty()
    val keywords = richDetail?.keywords.orEmpty()
    val userReviews = richDetail?.userReviews.orEmpty()
    val overview = richDetail?.overview?.ifBlank { fallbackOverview } ?: fallbackOverview
    val releaseStatus = richDetail?.releaseStatus.orEmpty()
    val directors = remember(richDetail) {
        richDetail?.directors.orEmpty().ifEmpty {
            richDetail?.directorOrCreator.orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotBlank() }
        }
    }
    val writers = richDetail?.writers.orEmpty()
    val isFutureRelease = remember(richDetail?.releaseDate) {
        val dateStr = richDetail?.releaseDate.orEmpty().trim().take(10)
        if (Regex("""^\d{4}-\d{2}-\d{2}$""").matches(dateStr)) {
            runCatching { LocalDate.parse(dateStr).isAfter(LocalDate.now()) }.getOrDefault(false)
        } else {
            false
        }
    }
    val isUnreleased = remember(releaseStatus, isFutureRelease) {
        val lower = releaseStatus.lowercase(Locale.ROOT)
        isFutureRelease ||
            lower.contains("upcoming") ||
            lower.contains("post production") ||
            lower.contains("in production") ||
            lower.contains("planned") ||
            lower.contains("rumored") ||
            lower.contains("filming")
    }

    val openLightbox: (List<RichMediaPhoto>, Int) -> Unit = { list, idx ->
        if (list.isNotEmpty()) {
            lightboxPhotos = list
            lightboxInitialIndex = idx.coerceIn(0, list.lastIndex)
        }
    }

    val scrollToItemKey: (String) -> Unit = { targetKey ->
        coroutineScope.launch {
            val hasCreditsBlock = (isResolvingDetail && directors.isEmpty() && writers.isEmpty() && cast.isEmpty()) ||
                directors.isNotEmpty() || writers.isNotEmpty() || cast.isNotEmpty()
            var idx = 6 + (if (needsTmdbKey && !isTmdbBannerDismissed) 1 else 0) // top_bar, title_header, hero_viewport, poster_and_synopsis, action_buttons, ratings_strip (+ optional tmdb_key_banner)
            if (hasCreditsBlock) idx += 1
            val videosIndex = if (trailers.isNotEmpty()) idx++ else -1
            val photosIndex = if (photos.isNotEmpty()) idx else -1
            val resolvedIndex = when (targetKey) {
                "detail_videos_section" -> videosIndex
                "detail_photos_section" -> photosIndex
                else -> 0
            }
            if (resolvedIndex >= 0) {
                runCatching { listState.animateScrollToItem(resolvedIndex) }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CanvasDeep)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 96.dp)
        ) {
            // 1. TOP APP BAR (Edge-to-Edge Safe w/ statusBarsPadding)
            item(key = "detail_top_bar") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceDefault)
                        .statusBarsPadding()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = TextPrimary
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                val shareUrl = if (effectiveImdbId.isNotBlank()) {
                                    "https://www.imdb.com/title/$effectiveImdbId/"
                                } else if (effectiveTmdbId != null) {
                                    val tPath = if (mediaType == WatchlistMediaType.SERIES) "tv" else "movie"
                                    "https://www.themoviedb.org/$tPath/$effectiveTmdbId"
                                } else ""
                                val shareText = if (shareUrl.isNotBlank()) "$effectiveTitle ($effectiveYear)\n$shareUrl" else effectiveTitle
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                runCatching { context.startActivity(Intent.createChooser(intent, "Share Title")) }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share",
                                tint = TextPrimary,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Box {
                            IconButton(onClick = { showOverflowMenu = true }) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "More options",
                                    tint = TextPrimary
                                )
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false },
                                modifier = Modifier.background(SurfaceElevated)
                            ) {
                                if (effectiveImdbId.isNotBlank()) {
                                    DropdownMenuItem(
                                        text = { Text("Open on IMDb ↗", color = TextPrimary, fontSize = 13.sp) },
                                        onClick = {
                                            showOverflowMenu = false
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.imdb.com/title/$effectiveImdbId/"))
                                                )
                                            }
                                        },
                                        colors = MenuDefaults.itemColors(textColor = TextPrimary)
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("Refresh Metadata", color = TextPrimary, fontSize = 13.sp) },
                                    onClick = {
                                        showOverflowMenu = false
                                        Toast.makeText(context, "Refreshing metadata…", Toast.LENGTH_SHORT).show()
                                        refreshTrigger++
                                    },
                                    colors = MenuDefaults.itemColors(textColor = TextPrimary)
                                )
                                DropdownMenuItem(
                                    text = { Text("Copy Title", color = TextPrimary, fontSize = 13.sp) },
                                    onClick = {
                                        showOverflowMenu = false
                                        clipboardManager.setText(AnnotatedString(effectiveTitle))
                                        Toast.makeText(context, "Copied \"$effectiveTitle\"", Toast.LENGTH_SHORT).show()
                                    },
                                    colors = MenuDefaults.itemColors(textColor = TextPrimary)
                                )
                            }
                        }
                    }
                }
            }

            // 2. IMDb TITLE HEADER BLOCK
            item(key = "detail_title_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceDefault)
                        .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = effectiveTitle,
                        color = TextPrimary,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 31.sp
                    )
                    if (effectiveOriginalTitle.isNotBlank() && !effectiveOriginalTitle.equals(effectiveTitle, ignoreCase = true)) {
                        Text(
                            text = "Original title: $effectiveOriginalTitle",
                            color = TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    val metaParts = buildList {
                        if (effectiveYear.isNotBlank()) add(effectiveYear)
                        richDetail?.contentRating?.takeIf { it.isNotBlank() }?.let { add(it) }
                        richDetail?.runtimeFormatted?.takeIf { it.isNotBlank() }?.let { add(it) }
                        add(if (mediaType == WatchlistMediaType.SERIES) "Series" else "Movie")
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        Text(
                            text = metaParts.joinToString("  •  "),
                            color = TextSecondary,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isUnreleased && releaseStatus.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0x26F5C518),
                                border = BorderStroke(0.5.dp, Color(0x66F5C518))
                            ) {
                                Text(
                                    text = releaseStatus,
                                    color = ImdbGold,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 3. HERO 16:9 INLINE TRAILER / BACKDROP + 2-TILE MEDIA STRIP
            item(key = "detail_hero_viewport") {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.Black)
                            .aspectRatio(16f / 9f)
                            .clickable(enabled = !isResolvingDetail || officialTrailer != null) {
                                openExternalTrailerUrl(context, officialTrailerUrl)
                            }
                    ) {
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
                                        Brush.verticalGradient(colors = listOf(SurfaceElevated, CanvasDeep))
                                    )
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colorStops = arrayOf(
                                            0.0f to Color(0x3308090D),
                                            0.45f to Color.Transparent,
                                            1.0f to Color(0xE008090D)
                                        )
                                    )
                                )
                        )

                        Surface(
                            onClick = {
                                if (!isResolvingDetail || officialTrailer != null) {
                                    openExternalTrailerUrl(context, officialTrailerUrl)
                                }
                            },
                            enabled = !isResolvingDetail || officialTrailer != null,
                            shape = RoundedCornerShape(24.dp),
                            color = Color(0xCC10131B),
                            border = BorderStroke(1.dp, Color(0x4DFFFFFF)),
                            modifier = Modifier.align(Alignment.Center)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                when {
                                    officialTrailer?.youtubeVideoId != null -> {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = Color(0xFFFF0000),
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = if (officialTrailer.isOfficial) "Watch Official Trailer" else "Watch Trailer",
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = null,
                                            tint = TextSecondary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    officialTrailer?.imdbVideoId != null -> {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            tint = ImdbGold,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = "Watch Trailer on IMDb",
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = null,
                                            tint = TextSecondary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    isResolvingDetail -> {
                                        CircularProgressIndicator(
                                            color = AccentBlue,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Finding official trailer...",
                                            color = TextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    else -> {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                            contentDescription = null,
                                            tint = TextPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Search Official Trailer",
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }

                        if (officialTrailer != null) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = officialTrailer.title,
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (officialTrailer.channelName.isNotBlank() || officialTrailer.durationFormatted.isNotBlank()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        if (officialTrailer.channelName.isNotBlank()) {
                                            Text(
                                                text = officialTrailer.channelName,
                                                color = TextSecondary,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (officialTrailer.isVerifiedChannel || officialTrailer.isOfficial) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Verified,
                                                    contentDescription = "Verified official channel",
                                                    tint = ImdbGold,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.weight(1f))
                                        if (officialTrailer.durationFormatted.isNotBlank()) {
                                            Text(
                                                text = officialTrailer.durationFormatted,
                                                color = TextSecondary,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // IMDb 2-Tile Media Quick-Action Bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .background(SurfaceDefault)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable {
                                    if (trailers.isNotEmpty()) {
                                        scrollToItemKey("detail_videos_section")
                                    } else {
                                        val q = listOf(effectiveTitle, effectiveYear, "trailer").filter { it.isNotBlank() }.joinToString(" ")
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(q)}")))
                                        }
                                    }
                                },
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VideoLibrary,
                                contentDescription = null,
                                tint = TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${trailers.size} VIDEOS",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .padding(vertical = 10.dp)
                                .background(SurfaceBorder)
                        )
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable {
                                    if (photos.isNotEmpty()) {
                                        scrollToItemKey("detail_photos_section")
                                    } else if (effectivePosterUrl.isNotBlank()) {
                                        openLightbox(listOf(RichMediaPhoto(url = effectivePosterUrl, aspectRatio = 2f / 3f)), 0)
                                    }
                                },
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = null,
                                tint = TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "${photos.size} PHOTOS",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            )
                        }
                    }
                    HorizontalDivider(color = SurfaceBorder, thickness = 0.5.dp)

                    if (isResolvingDetail) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                            color = AccentBlue,
                            trackColor = SurfaceDefault
                        )
                    }
                }
            }

            // 4. POSTER + GENRE CHIPS + EXPANDABLE SYNOPSIS
            item(key = "detail_poster_and_synopsis") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(
                        modifier = Modifier
                            .width(108.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(SurfaceElevated)
                            .border(0.5.dp, SurfaceBorder, RoundedCornerShape(8.dp))
                            .clickable(enabled = effectivePosterUrl.isNotBlank()) {
                                openLightbox(listOf(RichMediaPhoto(url = effectivePosterUrl, aspectRatio = 2f / 3f)), 0)
                            }
                    ) {
                        if (effectivePosterUrl.isNotBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(effectivePosterUrl)
                                    .size(width = 270, height = 405)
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
                        modifier = Modifier
                            .weight(1f)
                            .animateContentSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (genres.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(genres, key = { "g_$it" }) { genreName ->
                                    Surface(
                                        onClick = { onGenreClick(genreName) },
                                        shape = RoundedCornerShape(8.dp),
                                        color = SurfaceDefault,
                                        border = BorderStroke(1.dp, SurfaceBorder)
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

                        val tagline = richDetail?.tagline.orEmpty()
                        if (tagline.isNotBlank()) {
                            Text(
                                text = "\"$tagline\"",
                                color = TextSecondary,
                                fontSize = 12.sp,
                                fontStyle = FontStyle.Italic,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (overview.isNotBlank()) {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = overview,
                                    color = TextSecondary,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    maxLines = if (isOverviewExpanded) Int.MAX_VALUE else 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (overview.length > 140) {
                                    Text(
                                        text = if (isOverviewExpanded) "Show less" else "Read more",
                                        color = ImdbGold,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clickable { isOverviewExpanded = !isOverviewExpanded }
                                    )
                                }
                            }
                        } else if (isResolvingDetail) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                ShimmerDetailBlock(modifier = Modifier.fillMaxWidth().height(12.dp), cornerRadius = 4.dp)
                                ShimmerDetailBlock(modifier = Modifier.fillMaxWidth(0.9f).height(12.dp), cornerRadius = 4.dp)
                                ShimmerDetailBlock(modifier = Modifier.fillMaxWidth(0.7f).height(12.dp), cornerRadius = 4.dp)
                            }
                        } else {
                            Text(
                                text = "No synopsis available yet for this title.",
                                color = TextTertiary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            // 5. PRIMARY ACTION STACK
            item(key = "detail_action_buttons") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (matchedDriveMovie != null) {
                        Button(
                            onClick = { onPlayDriveMovie(matchedDriveMovie.id) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(10.dp),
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
                            val specs = listOfNotNull(
                                matchedDriveMovie.resolutionBadge.takeIf { it.isNotBlank() },
                                matchedDriveMovie.durationFormatted.takeIf { it.isNotBlank() && it != "00:00" }
                            ).joinToString(" • ")
                            if (specs.isNotBlank()) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "($specs)",
                                    fontSize = 12.sp,
                                    color = Color(0xCCFFFFFF)
                                )
                            }
                        }
                    } else if (matchedDriveSeries != null) {
                        Button(
                            onClick = { onOpenDriveSeries(matchedDriveSeries.id) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(10.dp),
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

                    // IMDb-Style Split Watchlist Bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (watchlistStatus == WatchlistStatus.UNWATCHED) {
                            Button(
                                onClick = { showWatchlistSheet = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ImdbGold,
                                    contentColor = CanvasDeep
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BookmarkAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "+ Add to Watchlist",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = { showWatchlistSheet = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, SurfaceBorder),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = SurfaceElevated,
                                    contentColor = TextPrimary
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = AccentBlue,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                val label = when (watchlistStatus) {
                                    WatchlistStatus.WATCH_LATER -> "Watch Later"
                                    WatchlistStatus.WATCHED -> "Watched"
                                    WatchlistStatus.REWATCH -> "Rewatch"
                                    WatchlistStatus.UNWATCHED -> "Add to Watchlist"
                                }
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.width(2.dp))
                                Icon(
                                    imageVector = Icons.Rounded.ArrowDropDown,
                                    contentDescription = null,
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            val jumpId = savedWatchlistEntry?.id ?: candidateLookupId
                            OutlinedButton(
                                onClick = { onJumpToWatchlistEntry(jumpId) },
                                modifier = Modifier.height(46.dp),
                                shape = RoundedCornerShape(10.dp),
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

                    // Franchise / Collection Card
                    if (canSaveFranchise) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SurfaceElevated,
                            border = BorderStroke(1.dp, if (franchiseSaved) Color(0x6610B981) else SurfaceBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(
                                        text = franchiseDisplayName,
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (franchiseSaved) "Saved to Sequences" else "Franchise Collection",
                                        color = TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                                Surface(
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
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (franchiseSaved) Color(0x1A10B981) else SurfaceDefault,
                                    border = BorderStroke(0.5.dp, if (franchiseSaved) Color(0x6610B981) else SurfaceBorder)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (franchiseSaved) Icons.Rounded.PlaylistAddCheck else Icons.AutoMirrored.Rounded.PlaylistAdd,
                                            contentDescription = null,
                                            tint = if (franchiseSaved) Color(0xFF34D399) else TextPrimary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = when {
                                                isSavingFranchise -> "Saving..."
                                                franchiseSaved -> "Saved ✓"
                                                else -> "Save in Order"
                                            },
                                            color = if (franchiseSaved) Color(0xFF34D399) else TextPrimary,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 6. IMDb 3-COLUMN RATINGS & STATUS STRIP
            item(key = "detail_ratings_strip") {
                val cleanRating: (String) -> String = { raw ->
                    val s = raw.trim()
                    val v = s.toDoubleOrNull()
                    if (s.isBlank() || s.equals("N/A", ignoreCase = true) || s.equals("null", ignoreCase = true) || v == null || v <= 0.0) {
                        ""
                    } else {
                        String.format(Locale.US, "%.1f", v)
                    }
                }
                val imdbRating = cleanRating(richDetail?.imdbRating.orEmpty())
                val imdbVotes = richDetail?.imdbVoteCount.orEmpty()
                val metascore = richDetail?.metascore.orEmpty()
                val tmdbRating = cleanRating(richDetail?.tmdbRating.orEmpty())
                val popRank = richDetail?.popularityRank.orEmpty()
                val statusLabel = when {
                    releaseStatus.isNotBlank() -> releaseStatus
                    isFutureRelease -> "Upcoming"
                    effectiveYear.isNotBlank() -> effectiveYear
                    else -> "TBD"
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp)
                        .background(SurfaceDefault)
                ) {
                    HorizontalDivider(color = SurfaceBorder, thickness = 0.5.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Col 1: IMDb RATING
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable(enabled = effectiveImdbId.isNotBlank()) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.imdb.com/title/$effectiveImdbId/"))
                                        )
                                    }
                                }
                                .padding(horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            if (isResolvingDetail && imdbRating.isBlank()) {
                                ShimmerDetailBlock(modifier = Modifier.size(20.dp), cornerRadius = 10.dp)
                                ShimmerDetailBlock(modifier = Modifier.width(56.dp).height(14.dp), cornerRadius = 4.dp)
                                ShimmerDetailBlock(modifier = Modifier.width(44.dp).height(10.dp), cornerRadius = 4.dp)
                            } else {
                                Icon(
                                    imageVector = if (imdbRating.isNotBlank()) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                                    contentDescription = null,
                                    tint = ImdbGold,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = when {
                                        imdbRating.isNotBlank() -> "$imdbRating/10"
                                        isFutureRelease -> "Unrated"
                                        else -> "Not rated"
                                    },
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = when {
                                        imdbRating.isNotBlank() && imdbVotes.isNotBlank() -> "$imdbVotes • IMDb ↗"
                                        imdbRating.isBlank() && isFutureRelease -> "Pre-release"
                                        effectiveImdbId.isNotBlank() -> "IMDb ↗"
                                        else -> "IMDb ↗"
                                    },
                                    color = TextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Col 2: METASCORE / TMDB / POPULARITY
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            val metaInt = metascore.toIntOrNull()
                            if (isResolvingDetail && imdbRating.isBlank() && metaInt == null && tmdbRating.isBlank()) {
                                ShimmerDetailBlock(modifier = Modifier.size(20.dp), cornerRadius = 6.dp)
                                ShimmerDetailBlock(modifier = Modifier.width(56.dp).height(14.dp), cornerRadius = 4.dp)
                                ShimmerDetailBlock(modifier = Modifier.width(44.dp).height(10.dp), cornerRadius = 4.dp)
                            } else when {
                                metaInt != null -> {
                                    val badgeColor = when {
                                        metaInt >= 61 -> Color(0xFF66CC33)
                                        metaInt >= 40 -> Color(0xFFFFCC33)
                                        else -> Color(0xFFFF4444)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(badgeColor),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = metascore,
                                            color = CanvasDeep,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                    Text(
                                        text = "Metascore",
                                        color = TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                tmdbRating.isNotBlank() -> {
                                    Icon(
                                        imageVector = Icons.Rounded.Star,
                                        contentDescription = null,
                                        tint = AccentBlue,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "$tmdbRating/10",
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "TMDB",
                                        color = TextSecondary,
                                        fontSize = 10.sp
                                    )
                                }
                                popRank.isNotBlank() -> {
                                    Icon(
                                        imageVector = Icons.Rounded.TrendingUp,
                                        contentDescription = null,
                                        tint = TextSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = popRank,
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Popularity",
                                        color = TextSecondary,
                                        fontSize = 10.sp
                                    )
                                }
                                else -> {
                                    Icon(
                                        imageVector = Icons.Rounded.TrendingUp,
                                        contentDescription = null,
                                        tint = TextTertiary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "—",
                                        color = TextSecondary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "No score",
                                        color = TextTertiary,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }

                        // Col 3: RELEASE STATUS
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (isUnreleased) Color(0x26F5C518) else SurfaceElevated,
                                border = BorderStroke(0.5.dp, if (isUnreleased) Color(0x66F5C518) else SurfaceBorder)
                            ) {
                                Text(
                                    text = statusLabel,
                                    color = if (isUnreleased) ImdbGold else TextPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Text(
                                text = richDetail?.releaseDate?.takeIf { it.isNotBlank() } ?: effectiveYear.ifBlank { "Status" },
                                color = TextSecondary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    HorizontalDivider(color = SurfaceBorder, thickness = 0.5.dp)
                }
            }

            // 6B. NON-BLOCKING BYOK TMDB KEY REMINDER BANNER
            if (needsTmdbKey && !isTmdbBannerDismissed) {
                item(key = "detail_tmdb_key_banner") {
                    TmdbKeyHintBanner(
                        isAuthError = tmdbAuthError != null,
                        authErrorMessage = tmdbAuthError,
                        compactContextText = "Add a free TMDB key for TMDB score, full cast & similar titles",
                        onOpenSettings = onOpenTmdbSettings,
                        onDismiss = { isTmdbBannerDismissed = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }

            // 7. KEY CREDITS SUMMARY ROWS
            if (isResolvingDetail && directors.isEmpty() && writers.isEmpty() && cast.isEmpty()) {
                item(key = "detail_credits_shimmer") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SurfaceDefault)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ShimmerDetailBlock(modifier = Modifier.fillMaxWidth(0.75f).height(14.dp))
                        ShimmerDetailBlock(modifier = Modifier.fillMaxWidth(0.6f).height(14.dp))
                        ShimmerDetailBlock(modifier = Modifier.fillMaxWidth(0.85f).height(14.dp))
                    }
                }
            } else if (directors.isNotEmpty() || writers.isNotEmpty() || cast.isNotEmpty()) {
                item(key = "detail_credits_summary") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SurfaceDefault)
                    ) {
                        if (directors.isNotEmpty()) {
                            ImdbCreditSummaryRow(
                                label = if (mediaType == WatchlistMediaType.SERIES) "Creator" else "Director",
                                names = directors.take(3),
                                onNameClick = onSearchQuery,
                                onRowClick = { showCastCrewSheet = true }
                            )
                        }
                        if (writers.isNotEmpty()) {
                            HorizontalDivider(color = SurfaceBorder, thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
                            ImdbCreditSummaryRow(
                                label = "Writers",
                                names = writers.take(3),
                                onNameClick = onSearchQuery,
                                onRowClick = { showCastCrewSheet = true }
                            )
                        }
                        if (cast.isNotEmpty()) {
                            HorizontalDivider(color = SurfaceBorder, thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
                            ImdbCreditSummaryRow(
                                label = "Stars",
                                names = cast.take(3).map { it.name },
                                onNameClick = onSearchQuery,
                                onRowClick = { showCastCrewSheet = true }
                            )
                        }
                        HorizontalDivider(color = SurfaceBorder, thickness = 0.5.dp)
                    }
                }
            }

            // 8. SECTION: VIDEOS & TRAILERS
            if (trailers.isNotEmpty()) {
                item(key = "detail_videos_section") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp)
                    ) {
                        ImdbSectionHeader(
                            title = "Videos",
                            count = trailers.size,
                            actionText = if (trailers.size > 3) "See all" else null,
                            onActionClick = {
                                val q = listOf(effectiveTitle, effectiveYear, "trailers").filter { it.isNotBlank() }.joinToString(" ")
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(q)}")))
                                }
                            }
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            itemsIndexed(trailers, key = { idx, tr -> "vid_${tr.id}_$idx" }) { _, item ->
                                ImdbVideoCard(
                                    trailer = item,
                                    onClick = {
                                        val targetUrl = OnlineMetadataResolver.buildOfficialTrailerUrl(
                                            trailer = item,
                                            title = effectiveTitle,
                                            year = effectiveYear,
                                            productionCompanies = productionCompanies
                                        )
                                        openExternalTrailerUrl(context, targetUrl)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // 9. SECTION: PHOTOS & STILLS
            if (photos.isNotEmpty()) {
                item(key = "detail_photos_section") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp)
                    ) {
                        ImdbSectionHeader(
                            title = "Photos",
                            count = photos.size,
                            actionText = "See all",
                            onActionClick = { openLightbox(photos, 0) }
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            itemsIndexed(photos, key = { idx, ph -> "ph_${idx}_${ph.url.hashCode()}" }) { idx, photo ->
                                Box(
                                    modifier = Modifier
                                        .width(180.dp)
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(SurfaceElevated)
                                        .border(0.5.dp, SurfaceBorder, RoundedCornerShape(8.dp))
                                        .clickable { openLightbox(photos, idx) }
                                ) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(photo.thumbUrl.ifBlank { photo.url })
                                            .size(width = 480, height = 270)
                                            .crossfade(false)
                                            .bitmapConfig(Bitmap.Config.HARDWARE)
                                            .build(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 10. SECTION: TOP CAST
            if (cast.isNotEmpty() || isResolvingDetail) {
                item(key = "detail_cast_section") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp)
                    ) {
                        ImdbSectionHeader(
                            title = "Top Cast",
                            count = cast.size.takeIf { it > 0 },
                            actionText = if (cast.isNotEmpty()) "See all" else null,
                            onActionClick = { showCastCrewSheet = true }
                        )
                        if (cast.isNotEmpty()) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(cast, key = { "${it.id}_${it.name}" }) { member ->
                                    CastMemberCard(
                                        member = member,
                                        onClick = { onSearchQuery(member.name) }
                                    )
                                }
                            }
                        } else {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(4) {
                                    ShimmerDetailBlock(
                                        modifier = Modifier
                                            .width(118.dp)
                                            .height(210.dp),
                                        cornerRadius = 10.dp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 11. SECTION: MORE LIKE THIS
            if (moreLikeThis.isNotEmpty() || isResolvingDetail) {
                item(key = "detail_similar_section") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp)
                    ) {
                        ImdbSectionHeader(
                            title = "More Like This",
                            count = moreLikeThis.size.takeIf { it > 0 }
                        )
                        if (moreLikeThis.isNotEmpty()) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(moreLikeThis, key = { "rec_${it.id}_${it.title}" }) { rec ->
                                    val isInDriveMatch = remember(rec, driveMovies, driveSeries) {
                                        rec.isInDrive || if (rec.mediaType == WatchlistMediaType.SERIES) {
                                            DriveCatalogMatcher.findMatchingDriveSeries(driveSeries, "", rec.title) != null
                                        } else {
                                            DriveCatalogMatcher.findMatchingDriveMovie(driveMovies, "", rec.title) != null
                                        }
                                    }
                                    val recStatus = WatchlistManager.getStatus(rec.id, rec.title)
                                    RecommendationPosterCard(
                                        item = rec,
                                        isInDrive = isInDriveMatch,
                                        watchlistStatus = recStatus,
                                        onBookmarkClick = { pendingRecWatchlistItem = rec },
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
                        } else {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(4) {
                                    ShimmerDetailBlock(
                                        modifier = Modifier
                                            .width(126.dp)
                                            .height(225.dp),
                                        cornerRadius = 10.dp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 12. SECTION: STORYLINE
            if (overview.isNotBlank() || keywords.isNotEmpty()) {
                item(key = "detail_storyline_section") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ImdbSectionHeader(title = "Storyline")
                        if (overview.isNotBlank()) {
                            Text(
                                text = overview,
                                color = TextSecondary,
                                fontSize = 13.sp,
                                lineHeight = 20.sp,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                        if (keywords.isNotEmpty()) {
                            FlowRow(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                keywords.forEach { kw ->
                                    Surface(
                                        onClick = { onSearchQuery(kw) },
                                        shape = RoundedCornerShape(16.dp),
                                        color = SurfaceElevated,
                                        border = BorderStroke(0.5.dp, SurfaceBorder)
                                    ) {
                                        Text(
                                            text = kw,
                                            color = AccentPrimary,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                        val tagline = richDetail?.tagline.orEmpty()
                        val cert = richDetail?.contentRating.orEmpty()
                        if (tagline.isNotBlank() || cert.isNotBlank()) {
                            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                if (tagline.isNotBlank()) {
                                    HorizontalDivider(color = SurfaceBorder, thickness = 0.5.dp)
                                    ImdbSpecRow(label = "Tagline", value = tagline)
                                }
                                if (cert.isNotBlank()) {
                                    HorizontalDivider(color = SurfaceBorder, thickness = 0.5.dp)
                                    ImdbSpecRow(label = "Certificate", value = cert)
                                }
                            }
                        }
                    }
                }
            }

            // 13. SECTION: AWARDS & BOX OFFICE
            val awards = richDetail?.awardsSummary.orEmpty()
            val budget = richDetail?.budgetFormatted.orEmpty()
            val revenue = richDetail?.revenueFormatted.orEmpty()
            if (awards.isNotBlank() || budget.isNotBlank() || revenue.isNotBlank()) {
                item(key = "detail_awards_boxoffice") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ImdbSectionHeader(title = "Awards & Box Office")
                        if (awards.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0x14F5C518),
                                border = BorderStroke(0.5.dp, Color(0x40F5C518)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.EmojiEvents,
                                        contentDescription = null,
                                        tint = ImdbGold,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Text(
                                        text = awards,
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        if (budget.isNotBlank() || revenue.isNotBlank()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (budget.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = SurfaceDefault,
                                        border = BorderStroke(0.5.dp, SurfaceBorder),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text("Budget", color = TextSecondary, fontSize = 11.sp)
                                            Text(budget, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                                if (revenue.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = SurfaceDefault,
                                        border = BorderStroke(0.5.dp, SurfaceBorder),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text("Worldwide Gross", color = TextSecondary, fontSize = 11.sp)
                                            Text(revenue, color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 14. SECTION: USER REVIEWS
            if (userReviews.isNotEmpty()) {
                item(key = "detail_user_reviews") {
                    val featured = userReviews.first()
                    var reviewExpanded by remember(featured.author, featured.content) { mutableStateOf(false) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ImdbSectionHeader(
                            title = "User Reviews",
                            count = (richDetail?.totalReviewCount ?: 0).coerceAtLeast(userReviews.size)
                        )
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceElevated,
                            border = BorderStroke(0.5.dp, SurfaceBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .padding(14.dp)
                                    .animateContentSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = featured.author,
                                            color = TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (featured.createdAt.isNotBlank()) {
                                            Text(
                                                text = featured.createdAt,
                                                color = TextTertiary,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                    if (featured.rating.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = Color(0x1FF5C518),
                                            border = BorderStroke(0.5.dp, Color(0x66F5C518))
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            ) {
                                                Icon(Icons.Rounded.Star, null, tint = ImdbGold, modifier = Modifier.size(12.dp))
                                                Text(
                                                    text = "${featured.rating}/10",
                                                    color = TextPrimary,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                                Text(
                                    text = featured.content,
                                    color = TextSecondary,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    maxLines = if (reviewExpanded) Int.MAX_VALUE else 5,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (featured.content.length > 220) {
                                    Text(
                                        text = if (reviewExpanded) "Show less" else "Read full review",
                                        color = ImdbGold,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clickable { reviewExpanded = !reviewExpanded }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 15. SECTION: DETAILS / TECHNICAL SPECS
            item(key = "detail_specs_section") {
                val detail = richDetail
                val countriesStr = detail?.originCountries.orEmpty().joinToString(", ")
                val langsStr = detail?.spokenLanguages.orEmpty().joinToString(", ")
                val prodStr = detail?.productionCompanies.orEmpty().joinToString(", ")
                val runtimeSpec = when {
                    detail == null -> ""
                    detail.runtimeMinutes > 0 && detail.runtimeFormatted.isNotBlank() ->
                        "${detail.runtimeFormatted} (${detail.runtimeMinutes} min)"
                    detail.runtimeFormatted.isNotBlank() -> detail.runtimeFormatted
                    detail.runtimeMinutes > 0 -> "${detail.runtimeMinutes} min"
                    else -> ""
                }
                val localSpecs = matchedDriveMovie?.let { dm ->
                    listOfNotNull(
                        dm.resolutionBadge.takeIf { it.isNotBlank() },
                        dm.durationFormatted.takeIf { it.isNotBlank() && it != "00:00" },
                        dm.fileSize.takeIf { it.isNotBlank() }
                    ).joinToString(" • ")
                }.orEmpty()
                val seasonsEpStr = if (mediaType == WatchlistMediaType.SERIES && detail != null && (detail.totalSeasonCount > 0 || detail.totalEpisodeCount > 0)) {
                    listOfNotNull(
                        detail.totalSeasonCount.takeIf { it > 0 }?.let { "$it Seasons" },
                        detail.totalEpisodeCount.takeIf { it > 0 }?.let { "$it Episodes" }
                    ).joinToString(" • ")
                } else ""

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ImdbSectionHeader(title = "Details")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(SurfaceDefault)
                            .padding(horizontal = 16.dp)
                    ) {
                        val rows = buildList<Pair<String, String>> {
                            detail?.releaseDate?.takeIf { it.isNotBlank() }?.let { add("Release Date" to it) }
                            detail?.releaseStatus?.takeIf { it.isNotBlank() }?.let { add("Status" to it) }
                            if (countriesStr.isNotBlank()) add("Country of Origin" to countriesStr)
                            if (langsStr.isNotBlank()) add("Languages" to langsStr)
                            if (effectiveOriginalTitle.isNotBlank() && !effectiveOriginalTitle.equals(effectiveTitle, ignoreCase = true)) {
                                add("Also Known As" to effectiveOriginalTitle)
                            }
                            if (prodStr.isNotBlank()) add("Production" to prodStr)
                            if (runtimeSpec.isNotBlank()) add("Runtime" to runtimeSpec)
                            if (seasonsEpStr.isNotBlank()) add("Seasons / Episodes" to seasonsEpStr)
                            if (localSpecs.isNotBlank()) add("Local Drive File" to localSpecs)
                        }
                        rows.forEachIndexed { idx, (label, value) ->
                            if (idx > 0) HorizontalDivider(color = SurfaceBorder, thickness = 0.5.dp)
                            ImdbSpecRow(label = label, value = value)
                        }
                    }

                    // External Links Row
                    FlowRow(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (effectiveImdbId.isNotBlank()) {
                            ExternalLinkPill(label = "IMDb ↗") {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.imdb.com/title/$effectiveImdbId/"))
                                    )
                                }
                            }
                        }
                        if (effectiveTmdbId != null) {
                            val tPath = if (mediaType == WatchlistMediaType.SERIES) "tv" else "movie"
                            ExternalLinkPill(label = "TMDB ↗") {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.themoviedb.org/$tPath/$effectiveTmdbId"))
                                    )
                                }
                            }
                        }
                        detail?.officialHomepage?.takeIf { it.isNotBlank() }?.let { url ->
                            ExternalLinkPill(label = "Official Site ↗") {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }
                            }
                        }
                        ExternalLinkPill(label = "Search YouTube ↗") {
                            val q = listOf(effectiveTitle, effectiveYear, "trailer").filter { it.isNotBlank() }.joinToString(" ")
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(q)}"))
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.navigationBarsPadding())
                }
            }
        }

        // PHOTO LIGHTBOX
        val activeLightboxIdx = lightboxInitialIndex
        if (activeLightboxIdx != null && lightboxPhotos.isNotEmpty()) {
            FullscreenPhotoLightboxDialog(
                photos = lightboxPhotos,
                initialIndex = activeLightboxIdx,
                onDismiss = { lightboxInitialIndex = null }
            )
        }

        // FULL CAST & CREW SHEET
        if (showCastCrewSheet) {
            FullCastAndCrewSheet(
                cast = cast,
                crew = crew,
                onSelectPerson = { personName ->
                    showCastCrewSheet = false
                    onSearchQuery(personName)
                },
                onDismiss = { showCastCrewSheet = false }
            )
        }

        // PRIMARY TITLE WATCHLIST SHEET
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

        // RECOMMENDATION WATCHLIST SHEET
        pendingRecWatchlistItem?.let { recItem ->
            val recStatus = WatchlistManager.getStatus(recItem.id, recItem.title)
            WatchlistStatusBottomSheet(
                title = recItem.title,
                currentStatus = recStatus,
                onSelectStatus = { newStatus ->
                    viewModel.updateWatchlistStatus(recItem, newStatus)
                    coroutineScope.launch(Dispatchers.IO) {
                        DriveWatchlistSync.getInstance(context).enqueuePush()
                    }
                },
                onDismiss = { pendingRecWatchlistItem = null }
            )
        }
    }
}

private fun openExternalTrailerUrl(context: Context, url: String) {
    val clean = url.trim()
    if (clean.isBlank()) {
        Toast.makeText(context, "No app available to open link", Toast.LENGTH_SHORT).show()
        return
    }
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(clean)))
    }.onFailure {
        Toast.makeText(context, "No app available to open link", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun ImdbSectionHeader(
    title: String,
    count: Int? = null,
    actionText: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(ImdbGold)
            )
            Text(
                text = title,
                color = TextPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            if (count != null && count > 0) {
                Text(
                    text = "($count)",
                    color = TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
        if (!actionText.isNullOrBlank() && onActionClick != null) {
            Text(
                text = actionText,
                color = AccentBlue,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onActionClick)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ImdbCreditSummaryRow(
    label: String,
    names: List<String>,
    onNameClick: (String) -> Unit,
    onRowClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onRowClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(86.dp)
        )
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            names.forEachIndexed { idx, name ->
                Text(
                    text = if (idx < names.lastIndex) "$name," else name,
                    color = AccentBlue,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable { onNameClick(name) }
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = TextSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun ImdbSpecRow(
    label: String,
    value: String,
    isClickable: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isClickable && onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = TextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(126.dp)
        )
        Text(
            text = value,
            color = if (isClickable) AccentBlue else TextSecondary,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ExternalLinkPill(
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = SurfaceDefault,
        border = BorderStroke(1.dp, SurfaceBorder)
    ) {
        Text(
            text = label,
            color = AccentPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun ShimmerDetailBlock(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp
) {
    val transition = rememberInfiniteTransition(label = "detail_shimmer")
    val shift by transition.animateFloat(
        initialValue = -300f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_x"
    )
    val brush = Brush.linearGradient(
        colors = listOf(SurfaceDefault, SurfaceElevated, SurfaceDefault),
        start = Offset(shift, 0f),
        end = Offset(shift + 300f, 0f)
    )
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(brush)
    )
}

@Composable
private fun ImdbVideoCard(
    trailer: TrailerAsset,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = SurfaceElevated,
        border = BorderStroke(0.5.dp, SurfaceBorder),
        modifier = Modifier.width(230.dp)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(Color.Black)
            ) {
                if (trailer.thumbnailUrl.isNotBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(trailer.thumbnailUrl)
                            .size(width = 480, height = 270)
                            .crossfade(false)
                            .bitmapConfig(Bitmap.Config.HARDWARE)
                            .build(),
                        contentDescription = trailer.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(0x9908090D))
                        .border(1.dp, Color(0x66FFFFFF), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = if (trailer.isOfficial) Color(0xE6F5C518) else Color(0xCC10131B)
                    ) {
                        Text(
                            text = if (trailer.isOfficial) "Official" else trailer.type.ifBlank { "Trailer" },
                            color = if (trailer.isOfficial) CanvasDeep else TextPrimary,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                    if (trailer.durationFormatted.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = Color(0xCC08090D)
                        ) {
                            Text(
                                text = trailer.durationFormatted,
                                color = TextPrimary,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = trailer.title,
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = trailer.channelName.ifBlank {
                            if (!trailer.youtubeVideoId.isNullOrBlank()) "YouTube" else "IMDb"
                        },
                        color = TextSecondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (trailer.isVerifiedChannel || trailer.isOfficial) {
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = null,
                            tint = ImdbGold,
                            modifier = Modifier.size(11.dp)
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        tint = TextTertiary,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CastMemberCard(
    member: RichCastMember,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = SurfaceElevated,
        border = BorderStroke(0.5.dp, SurfaceBorder),
        modifier = Modifier.width(118.dp)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .background(SurfaceDefault),
                contentAlignment = Alignment.Center
            ) {
                val safeProfileUrl = remember(member.profileUrl) {
                    member.profileUrl.trim()
                        .replace("http://", "https://")
                        .takeIf { it.startsWith("https://") }
                        .orEmpty()
                }
                if (safeProfileUrl.isNotBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(safeProfileUrl)
                            .size(width = 240, height = 360)
                            .crossfade(true)
                            .setHeader(
                                "User-Agent",
                                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
                            )
                            .listener(
                                onError = { _, result ->
                                    Log.w("TitleDetail", "Cast photo failed for ${member.name}: ${result.throwable.message}")
                                }
                            )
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
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = member.name,
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 15.sp
                )
                if (member.character.isNotBlank()) {
                    Text(
                        text = member.character,
                        color = TextSecondary,
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun RecommendationPosterCard(
    item: GlobalSearchResult,
    isInDrive: Boolean,
    watchlistStatus: WatchlistStatus,
    onBookmarkClick: () -> Unit,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val artworkUrl = item.posterUrl.ifBlank { item.backdropUrl }
    Column(
        modifier = Modifier
            .width(126.dp)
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
                        .size(width = 260, height = 390)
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

            if (isInDrive) {
                Surface(
                    shape = RoundedCornerShape(5.dp),
                    color = Color(0xE63877EE),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = "In Drive",
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
            }

            WatchlistBookmarkButton(
                status = watchlistStatus,
                onClick = onBookmarkClick,
                size = 26.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        if (item.rating.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    tint = ImdbGold,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = item.rating,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Text(
            text = item.title,
            color = TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 15.sp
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

@Composable
private fun FullscreenPhotoLightboxDialog(
    photos: List<RichMediaPhoto>,
    initialIndex: Int,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, (photos.size - 1).coerceAtLeast(0)),
        pageCount = { photos.size }
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val photo = photos[page]
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(photo.url)
                            .crossfade(false)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xB310131B),
                    border = BorderStroke(0.5.dp, SurfaceBorder)
                ) {
                    Text(
                        text = "${pagerState.currentPage + 1} / ${photos.size}",
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0xB310131B))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = TextPrimary
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FullCastAndCrewSheet(
    cast: List<RichCastMember>,
    crew: List<RichCrewMember>,
    onSelectPerson: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Cast (${cast.size})", "Crew (${crew.size})")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDefault,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .navigationBarsPadding()
        ) {
            Text(
                text = "Cast & Crew",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = SurfaceDefault,
                contentColor = ImdbGold,
                indicator = { tabPositions ->
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                        color = ImdbGold
                    )
                },
                divider = { HorizontalDivider(color = SurfaceBorder, thickness = 0.5.dp) }
            ) {
                tabs.forEachIndexed { idx, label ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = {
                            Text(
                                text = label,
                                color = if (selectedTab == idx) TextPrimary else TextSecondary,
                                fontWeight = if (selectedTab == idx) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 13.sp
                            )
                        }
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                if (selectedTab == 0) {
                    items(cast, key = { "sheet_c_${it.id}_${it.name}" }) { member ->
                        PersonSheetRow(
                            name = member.name,
                            subtitle = member.character.ifBlank { "Cast" },
                            profileUrl = member.profileUrl,
                            onClick = { onSelectPerson(member.name) }
                        )
                    }
                } else {
                    items(crew, key = { "sheet_cr_${it.name}_${it.job}" }) { member ->
                        PersonSheetRow(
                            name = member.name,
                            subtitle = listOf(member.job, member.department).filter { it.isNotBlank() }.joinToString(" • "),
                            profileUrl = member.profileUrl,
                            onClick = { onSelectPerson(member.name) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonSheetRow(
    name: String,
    subtitle: String,
    profileUrl: String,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(SurfaceElevated)
                .border(0.5.dp, SurfaceBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            val safeProfileUrl = remember(profileUrl) {
                profileUrl.trim()
                    .replace("http://", "https://")
                    .takeIf { it.startsWith("https://") }
                    .orEmpty()
            }
            if (safeProfileUrl.isNotBlank()) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(safeProfileUrl)
                        .size(width = 96, height = 96)
                        .crossfade(true)
                        .setHeader(
                            "User-Agent",
                            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
                        )
                        .listener(
                            onError = { _, result ->
                                Log.w("TitleDetail", "Cast photo failed for $name: ${result.throwable.message}")
                            }
                        )
                        .build(),
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                val init = name.split(" ").filter { it.isNotBlank() }.take(2)
                    .joinToString("") { it.first().uppercaseChar().toString() }.ifBlank { "?" }
                Text(init, color = TextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Text(subtitle, color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = TextTertiary, modifier = Modifier.size(18.dp))
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
