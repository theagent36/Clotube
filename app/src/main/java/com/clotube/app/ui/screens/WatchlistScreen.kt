package com.clotube.app.ui.screens

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.BasicAlertDialog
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
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.clotube.app.data.DriveCatalogMatcher
import com.clotube.app.data.DriveSequenceSync
import com.clotube.app.data.DriveWatchHistorySync
import com.clotube.app.data.DriveWatchlistSync
import com.clotube.app.data.SequenceManager
import com.clotube.app.data.SequenceStep
import com.clotube.app.data.WatchSequence
import com.clotube.app.data.WatchlistManager
import com.clotube.app.data.metadata.GlobalCatalogSearchEngine
import com.clotube.app.data.metadata.OnlineMetadataResolver
import com.clotube.app.model.Movie
import com.clotube.app.model.TvSeries
import com.clotube.app.model.WatchlistEntry
import com.clotube.app.model.WatchlistMediaType
import com.clotube.app.model.WatchlistStatus
import com.clotube.app.ui.components.ExternalTitleActionBottomSheet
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
import com.clotube.app.viewmodel.ResolvedWatchlistItem
import com.clotube.app.viewmodel.VideoViewModel
import com.clotube.app.viewmodel.WatchlistScreenSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private val sessionAttemptedPosterKeys = ConcurrentHashMap.newKeySet<String>()

enum class WatchlistViewTab(val label: String) {
    MY_LIST("My List"),
    SEQUENCES("Sequences")
}

enum class WatchlistFilter(val displayName: String, val status: WatchlistStatus?) {
    ALL("All", null),
    WATCH_LATER("Watch Later", WatchlistStatus.WATCH_LATER),
    WATCHED("Watched", WatchlistStatus.WATCHED),
    REWATCH("Rewatch", WatchlistStatus.REWATCH),
    CUSTOM_ONLY("Not in Drive", null)
}

/**
 * Obsidian Cinema Watchlist screen displaying cross-platform saved movies and TV series
 * with category filtering, real-time Drive sync, and interactive card actions.
 * Safely differentiates titles present in Google Drive vs external titles added from Global Search.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchlistScreen(
    moviesList: List<Movie>,
    seriesList: List<TvSeries>,
    onMovieSelected: (WatchlistEntry) -> Unit,
    onSeriesSelected: (WatchlistEntry) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: VideoViewModel? = null,
    onOpenTitleDetail: ((
        title: String,
        mediaType: WatchlistMediaType,
        imdbId: String,
        tmdbId: Int?,
        year: String,
        posterUrl: String,
        backdropUrl: String,
        driveMovieId: String,
        driveSeriesId: String
    ) -> Unit)? = null,
    highlightedEntryId: String? = null,
    onHighlightConsumed: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val prefs = remember {
        context.getSharedPreferences("clotube_watchlist_prefs", android.content.Context.MODE_PRIVATE)
    }
    var isListView by remember { mutableStateOf(prefs.getBoolean("is_list_view", false)) }
    var activeViewTab by rememberSaveable { mutableStateOf(WatchlistViewTab.MY_LIST) }

    val activeSequencesFlow = remember(viewModel) {
        viewModel?.sequencesState ?: SequenceManager.sequences.map { list -> list.filter { !it.isDeleted } }
    }
    val sequences by activeSequencesFlow.collectAsState(initial = SequenceManager.getActiveSequences())

    if (viewModel == null) {
        LaunchedEffect(Unit) {
            withContext(Dispatchers.IO) {
                SequenceManager.ensureLoaded(context)
            }
        }
        LaunchedEffect(moviesList, seriesList) {
            withContext(Dispatchers.Default) {
                SequenceManager.reconcileWithDriveAndHistory(moviesList, seriesList)
            }
        }
    }

    // Observe reactive revision state: instantaneous recomposition upon any mutation
    val revision = WatchlistManager.watchlistRevision

    var selectedFilter by remember { mutableStateOf(WatchlistFilter.ALL) }
    var isSyncing by remember { mutableStateOf(false) }

    // Bottom Sheet targets
    var itemForBottomSheet by remember { mutableStateOf<WatchlistEntry?>(null) }
    var itemForExternalSheet by remember { mutableStateOf<WatchlistEntry?>(null) }
    var showStudioPresetsSheet by remember { mutableStateOf(false) }
    var showCustomBuilderSheet by remember { mutableStateOf(false) }
    var editorTargetEntry by remember { mutableStateOf<WatchlistEntry?>(null) }
    var showAddCustomSheet by remember { mutableStateOf(false) }
    var activeHighlightId by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    val sequencesListState = rememberLazyListState()
    // Empty by default -> every sequence card starts collapsed when opening Sequences
    val expandedSequenceIds = rememberSaveable(
        saver = listSaver(
            save = { it.toList() },
            restore = { it.toMutableStateList() }
        )
    ) { mutableStateListOf<String>() }

    fun handleItemClick(item: ResolvedWatchlistItem) {
        if (onOpenTitleDetail != null) {
            val entry = item.entry
            val resolvedImdb = when {
                entry.id.startsWith("imdb_") -> entry.id.removePrefix("imdb_")
                entry.id.startsWith("tt") -> entry.id
                else -> ""
            }
            val resolvedTmdb = when {
                entry.id.startsWith("tmdb_movie_") -> entry.id.removePrefix("tmdb_movie_").toIntOrNull()
                entry.id.startsWith("tmdb_tv_") -> entry.id.removePrefix("tmdb_tv_").toIntOrNull()
                else -> null
            }
            val displayTitle = item.matchedDriveSeries?.title
                ?: item.matchedDriveMovie?.title
                ?: entry.title
            val poster = entry.posterUrl.ifBlank {
                item.matchedDriveMovie?.thumbnailUrl ?: item.matchedDriveSeries?.posterUrl ?: ""
            }
            val backdrop = entry.backdropUrl.ifBlank {
                item.matchedDriveSeries?.backdropUrl ?: poster
            }
            onOpenTitleDetail(
                displayTitle,
                entry.mediaType,
                resolvedImdb,
                resolvedTmdb,
                entry.year,
                poster,
                backdrop,
                item.matchedDriveMovie?.id.orEmpty(),
                item.matchedDriveSeries?.id.orEmpty()
            )
            return
        }
        if (item.isInDrive) {
            if (item.entry.mediaType == WatchlistMediaType.SERIES || item.matchedDriveSeries != null) {
                val effectiveId = item.matchedDriveSeries?.id ?: item.entry.id
                val effectiveTitle = item.matchedDriveSeries?.title ?: item.entry.title
                onSeriesSelected(item.entry.copy(id = effectiveId, title = effectiveTitle))
            } else {
                val effectiveId = item.matchedDriveMovie?.id ?: item.entry.id
                val effectiveTitle = item.matchedDriveMovie?.title ?: item.entry.title
                onMovieSelected(item.entry.copy(id = effectiveId, title = effectiveTitle))
            }
        } else {
            itemForExternalSheet = item.entry
        }
    }

    fun updateEntryStatus(targetEntry: WatchlistEntry, newStatus: WatchlistStatus) {
        coroutineScope.launch(Dispatchers.IO) {
            val matchedMovie = if (targetEntry.mediaType == WatchlistMediaType.MOVIE) {
                DriveCatalogMatcher.findMatchingDriveMovie(moviesList, targetEntry.id, targetEntry.title)
            } else null
            val matchedSeries = if (targetEntry.mediaType == WatchlistMediaType.SERIES) {
                DriveCatalogMatcher.findMatchingDriveSeries(seriesList, targetEntry.id, targetEntry.title)
            } else null
            val canonicalId = matchedMovie?.id ?: matchedSeries?.id ?: targetEntry.id

            WatchlistManager.setStatus(
                context = context,
                id = canonicalId,
                title = targetEntry.title,
                mediaType = targetEntry.mediaType,
                status = newStatus,
                posterUrl = targetEntry.posterUrl,
                backdropUrl = targetEntry.backdropUrl,
                year = targetEntry.year,
                genre = targetEntry.genre
            )
        }
    }

    // Consume pre-resolved WatchlistScreenSnapshot from VideoViewModel for 0ms repeat opens
    // and immediate spinner gating without empty-state flashing.
    val fallbackSnapshotFlow = remember { MutableStateFlow(WatchlistScreenSnapshot(isLoading = true)) }
    val watchlistSnapshot by remember(viewModel) {
        viewModel?.watchlistSnapshot ?: fallbackSnapshotFlow
    }.collectAsState()

    if (viewModel == null) {
        LaunchedEffect(revision, moviesList, seriesList) {
            val resolved = withContext(Dispatchers.Default) {
                WatchlistManager.ensureLoaded(context)
                val rawAll = WatchlistManager.getActiveItems(null)
                if (rawAll.isEmpty()) {
                    return@withContext WatchlistScreenSnapshot(isLoading = false)
                }
                val movieById = HashMap<String, Movie>(moviesList.size * 2)
                val movieByNorm = HashMap<String, Movie>(moviesList.size)
                for (m in moviesList) {
                    movieById[m.id] = m
                    val norm = WatchlistManager.normalizeTitle(m.title)
                    if (norm.isNotBlank() && !movieByNorm.containsKey(norm)) movieByNorm[norm] = m
                }
                val seriesById = HashMap<String, TvSeries>(seriesList.size * 2)
                val seriesByNorm = HashMap<String, TvSeries>(seriesList.size)
                for (s in seriesList) {
                    seriesById[s.id] = s
                    val norm = WatchlistManager.normalizeTitle(s.title)
                    if (norm.isNotBlank() && !seriesByNorm.containsKey(norm)) seriesByNorm[norm] = s
                }
                val map = LinkedHashMap<String, ResolvedWatchlistItem>(rawAll.size)
                for (entry in rawAll) {
                    val freshNorm = WatchlistManager.normalizeTitle(entry.title)
                    val normTitle = freshNorm.ifBlank { entry.normalizedTitle }
                    val matchedMovie = if (entry.mediaType != WatchlistMediaType.SERIES) {
                        movieById[entry.id] ?: movieByNorm[normTitle]
                    } else null
                    val matchedSeries = if (matchedMovie == null) {
                        seriesById[entry.id] ?: seriesByNorm[normTitle]
                    } else null
                    val isInDrive = matchedMovie != null || matchedSeries != null
                    val poster = matchedMovie?.thumbnailUrl?.ifBlank { null }
                        ?: matchedSeries?.thumbnailUrl?.ifBlank { null }
                        ?: matchedSeries?.posterUrl?.ifBlank { null }
                    val key = freshNorm.ifBlank { entry.normalizedTitle }.ifBlank { entry.id }
                    val existing = map[key]
                    map[key] = if (existing == null) {
                        ResolvedWatchlistItem(key, entry, matchedMovie, matchedSeries, isInDrive, poster)
                    } else {
                        ResolvedWatchlistItem(
                            dedupKey = key,
                            entry = WatchlistManager.mergeDuplicateEntries(existing.entry, entry),
                            matchedDriveMovie = matchedMovie ?: existing.matchedDriveMovie,
                            matchedDriveSeries = matchedSeries ?: existing.matchedDriveSeries,
                            isInDrive = isInDrive || existing.isInDrive,
                            liveDrivePoster = poster ?: existing.liveDrivePoster
                        )
                    }
                }
                val list = map.values.toList()
                WatchlistScreenSnapshot(isLoading = false, items = list, totalSavedCount = list.size)
            }
            fallbackSnapshotFlow.value = resolved
        }
    }

    val filteredItems = remember(watchlistSnapshot.items, selectedFilter) {
        val filterStatus = selectedFilter.status
        when {
            selectedFilter == WatchlistFilter.CUSTOM_ONLY -> watchlistSnapshot.items.filter { !it.isInDrive }
            filterStatus != null -> watchlistSnapshot.items.filter { it.entry.status == filterStatus }
            else -> watchlistSnapshot.items
        }
    }
    val totalSavedCount = watchlistSnapshot.totalSavedCount

    LaunchedEffect(watchlistSnapshot.items) {
        val snapshotItems = watchlistSnapshot.items
        val anchorIdx = if (isListView) listState.firstVisibleItemIndex else gridState.firstVisibleItemIndex
        val candidates = snapshotItems.withIndex()
            .filter { (_, item) ->
                val existingUrl = item.liveDrivePoster?.ifBlank { null }
                    ?: item.entry.posterUrl.ifBlank { item.entry.backdropUrl }
                existingUrl.isNullOrBlank() &&
                    !sessionAttemptedPosterKeys.contains(item.dedupKey)
            }
            .sortedBy { (idx, _) -> kotlin.math.abs(idx - anchorIdx) }
            .take(24)
            .map { it.value }

        if (candidates.isEmpty()) return@LaunchedEffect

        delay(650L)

        val resolvedUpdates = withContext(Dispatchers.IO) {
            val semaphore = Semaphore(3)
            val batchResults = ConcurrentHashMap<String, String>()
            coroutineScope {
                candidates.map { item ->
                    async {
                        semaphore.withPermit {
                            sessionAttemptedPosterKeys.add(item.dedupKey)
                            try {
                                val searchResults = GlobalCatalogSearchEngine.searchOnlineCatalog(item.entry.title)
                                val best = searchResults.firstOrNull {
                                    it.posterUrl.isNotBlank() && !OnlineMetadataResolver.isDriveVideoFrameUrl(it.posterUrl)
                                }?.posterUrl
                                    ?: searchResults.firstOrNull {
                                        it.backdropUrl.isNotBlank() && !OnlineMetadataResolver.isDriveVideoFrameUrl(it.backdropUrl)
                                    }?.backdropUrl
                                    ?: if (item.entry.mediaType == WatchlistMediaType.SERIES) {
                                        OnlineMetadataResolver.resolveSeries(item.entry.title).posterUrl
                                    } else {
                                        OnlineMetadataResolver.resolveMovie(item.entry.title).posterUrl
                                    }
                                if (!best.isNullOrBlank() && !OnlineMetadataResolver.isDriveVideoFrameUrl(best)) {
                                    batchResults[item.dedupKey] = best
                                }
                            } catch (_: Exception) {}
                        }
                    }
                }.awaitAll()
            }
            batchResults
        }

        if (resolvedUpdates.isNotEmpty()) {
            WatchlistManager.batchUpdatePosters(context, resolvedUpdates)
        }
    }

    LaunchedEffect(highlightedEntryId, filteredItems, isListView) {
        val targetHighlight = highlightedEntryId?.trim()?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        activeViewTab = WatchlistViewTab.MY_LIST
        selectedFilter = WatchlistFilter.ALL
        val matchIdx = filteredItems.indexOfFirst {
            it.entry.id == targetHighlight || it.dedupKey == targetHighlight
        }
        if (matchIdx >= 0) {
            if (isListView) {
                listState.animateScrollToItem(matchIdx)
            } else {
                gridState.animateScrollToItem(matchIdx)
            }
            activeHighlightId = filteredItems[matchIdx].dedupKey
            delay(1800L)
            activeHighlightId = null
            onHighlightConsumed?.invoke()
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(CanvasDeep)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ========================================================
            // 1. TOP HEADER (Title, Item Count, Manual Sync Button)
            // ========================================================
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Watchlist",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (activeViewTab == WatchlistViewTab.MY_LIST) {
                            if (watchlistSnapshot.isLoading && watchlistSnapshot.items.isEmpty()) {
                                "Loading watchlist..."
                            } else {
                                "$totalSavedCount ${if (totalSavedCount == 1) "title" else "titles"} saved"
                            }
                        } else {
                            "${sequences.size} ${if (sequences.size == 1) "sequence" else "sequences"}"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                        color = TextSecondary
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (activeViewTab == WatchlistViewTab.MY_LIST) {
                        Surface(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                showAddCustomSheet = true
                            },
                            shape = RoundedCornerShape(20.dp),
                            color = Color(0x1F3877EE),
                            border = BorderStroke(1.dp, Color(0x663877EE)),
                            modifier = Modifier.height(38.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Add Custom Title",
                                    tint = AccentBlue,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "Add",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AccentBlue
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val nextMode = !isListView
                                isListView = nextMode
                                prefs.edit().putBoolean("is_list_view", nextMode).apply()
                            },
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF161B26))
                                .border(BorderStroke(1.dp, Color(0x1FFFFFFF)), CircleShape)
                        ) {
                            Icon(
                                imageVector = if (!isListView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                                contentDescription = if (!isListView) "Switch to List View" else "Switch to Grid View",
                                tint = if (!isListView) Color.White else Color(0xFF3877EE),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    WatchlistSyncIconButton(
                        isSyncing = isSyncing,
                        onClick = {
                            if (!isSyncing) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                coroutineScope.launch {
                                    isSyncing = true
                                    withContext(Dispatchers.IO) {
                                        DriveWatchlistSync.getInstance(context).syncBidirectional(force = true)
                                        DriveSequenceSync.getInstance(context).syncBidirectional(force = true)
                                        SequenceManager.reconcileWithDriveAndHistory(moviesList, seriesList)
                                    }
                                    isSyncing = false
                                }
                            }
                        }
                    )
                }
            }

            // ========================================================
            // 1B. TOP VIEW SWITCHER (My List | Sequences)
            // ========================================================
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                shape = RoundedCornerShape(14.dp),
                color = SurfaceDefault,
                border = BorderStroke(1.dp, SurfaceBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    WatchlistViewTab.values().forEach { tab ->
                        val isSelected = activeViewTab == tab
                        val pillBg by animateColorAsState(
                            targetValue = if (isSelected) SurfaceElevated else Color.Transparent,
                            animationSpec = tween(durationMillis = 180),
                            label = "view_tab_bg_${tab.name}"
                        )
                        Surface(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                activeViewTab = tab
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = pillBg,
                            border = if (isSelected) BorderStroke(1.dp, SurfaceBorder) else null,
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = tab.label,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) TextPrimary else TextSecondary
                                )
                                if (tab == WatchlistViewTab.SEQUENCES && sequences.isNotEmpty()) {
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (isSelected) AccentBlue else Color(0xFF1F2636))
                                            .padding(horizontal = 6.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = sequences.size.toString(),
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Single-child Crossfade with hoisted LazyGridState / LazyListState preserves scroll positions
            // and never measures both the 100+ item grid and Sequences list on the same frame.
            Crossfade(
                targetState = activeViewTab,
                animationSpec = tween(durationMillis = 120),
                label = "WatchlistSubTabCrossfade",
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { currentTab ->
                when (currentTab) {
                    WatchlistViewTab.MY_LIST -> {
                        Column(modifier = Modifier.fillMaxSize()) {
                    // 2. FILTER PILLS (All, Watch Later, Watched, Rewatch, Not in Drive)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(WatchlistFilter.values()) { filter ->
                            val isSelected = selectedFilter == filter
                            val containerColor by animateColorAsState(
                                targetValue = if (isSelected) Color.White else SurfaceDefault,
                                animationSpec = tween(durationMillis = 180),
                                label = "filter_bg"
                            )
                            val contentColor by animateColorAsState(
                                targetValue = if (isSelected) CanvasDeep else TextSecondary,
                                animationSpec = tween(durationMillis = 180),
                                label = "filter_text"
                            )

                            Surface(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedFilter = filter
                                },
                                shape = RoundedCornerShape(20.dp),
                                color = containerColor,
                                border = if (isSelected) null else BorderStroke(0.5.dp, SurfaceBorder),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp)
                                ) {
                                    Text(
                                        text = filter.displayName,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = contentColor
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // 3. CONTENT GRID OR EMPTY STATE
                    if (watchlistSnapshot.isLoading && filteredItems.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(36.dp),
                                    color = AccentBlue,
                                    strokeWidth = 2.5.dp
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = "Loading Watchlist...",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextSecondary
                                )
                            }
                        }
                    } else if (!watchlistSnapshot.isLoading && filteredItems.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(72.dp)
                                        .clip(CircleShape)
                                        .background(SurfaceElevated)
                                        .border(BorderStroke(1.dp, SurfaceBorder), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bookmarks,
                                        contentDescription = null,
                                        tint = AccentBlue.copy(alpha = 0.8f),
                                        modifier = Modifier.size(34.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.height(16.dp))

                                Text(
                                    text = if (selectedFilter == WatchlistFilter.ALL) "Your Watchlist is Empty" else "No ${selectedFilter.displayName} Titles",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                    textAlign = TextAlign.Center
                                )

                                Spacer(modifier = Modifier.height(6.dp))

                                Text(
                                    text = "Tap the bookmark icon on any movie or series to save it across your Android and Desktop devices.",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = TextSecondary,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    } else if (isListView) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 110.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(
                                items = filteredItems,
                                key = { it.dedupKey },
                                contentType = { "watchlist_list_row" }
                            ) { item ->
                                WatchlistListRowCard(
                                    item = item,
                                    isHighlighted = activeHighlightId == item.dedupKey,
                                    onCardClick = { handleItemClick(item) },
                                    onEditClick = { editorTargetEntry = item.entry },
                                    onSelectStatus = { newStatus ->
                                        if (item.entry.status != newStatus) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            updateEntryStatus(item.entry, newStatus)
                                        }
                                    },
                                    onRemoveClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        updateEntryStatus(item.entry, WatchlistStatus.UNWATCHED)
                                    }
                                )
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(3),
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(
                                items = filteredItems,
                                key = { it.dedupKey },
                                contentType = { "watchlist_grid_card" }
                            ) { item ->
                                WatchlistGridCard(
                                    item = item,
                                    isHighlighted = activeHighlightId == item.dedupKey,
                                    onCardClick = { handleItemClick(item) },
                                    onLongClick = { editorTargetEntry = item.entry },
                                    onBookmarkClick = {
                                        itemForBottomSheet = item.entry
                                    }
                                )
                            }
                        }
                    }
                }
                    }

                    WatchlistViewTab.SEQUENCES -> {
                        SequencesTabContent(
                            sequences = sequences,
                            moviesList = moviesList,
                            seriesList = seriesList,
                            listState = sequencesListState,
                            expandedSequenceIds = expandedSequenceIds,
                            onOpenStudioPresets = { showStudioPresetsSheet = true },
                            onOpenCustomBuilder = { showCustomBuilderSheet = true },
                            onMovieSelected = onMovieSelected,
                            onSeriesSelected = onSeriesSelected,
                            onOpenTitleDetail = onOpenTitleDetail,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        // ========================================================
        // 4. WATCHLIST STATUS BOTTOM SHEETS
        // ========================================================

        // A. Standard Watchlist Status Bottom Sheet (bookmark action)
        itemForBottomSheet?.let { targetEntry ->
            WatchlistStatusBottomSheet(
                title = targetEntry.title,
                currentStatus = targetEntry.status,
                onSelectStatus = { newStatus ->
                    updateEntryStatus(targetEntry, newStatus)
                },
                onDismiss = { itemForBottomSheet = null }
            )
        }

        // B. External Title Action Bottom Sheet (clicking non-Drive item)
        itemForExternalSheet?.let { targetEntry ->
            ExternalTitleActionBottomSheet(
                entry = targetEntry,
                onSelectStatus = { newStatus ->
                    updateEntryStatus(targetEntry, newStatus)
                },
                onDismiss = { itemForExternalSheet = null }
            )
        }

        // C. Studio Preset Picker Bottom Sheet
        if (showStudioPresetsSheet) {
            StudioPresetPickerBottomSheet(
                existingSequences = sequences,
                moviesList = moviesList,
                seriesList = seriesList,
                onDismiss = { showStudioPresetsSheet = false }
            )
        }

        // D. Custom Sequence Builder Bottom Sheet
        if (showCustomBuilderSheet) {
            CustomSequenceBuilderBottomSheet(
                moviesList = moviesList,
                seriesList = seriesList,
                onDismiss = { showCustomBuilderSheet = false }
            )
        }

        // E. Watchlist Add / Edit Bottom Sheet
        if (showAddCustomSheet || editorTargetEntry != null) {
            WatchlistEditorBottomSheet(
                editingEntry = editorTargetEntry,
                onDismiss = {
                    showAddCustomSheet = false
                    editorTargetEntry = null
                }
            )
        }
    }
}

@Composable
private fun WatchlistSyncIconButton(
    isSyncing: Boolean,
    onClick: () -> Unit
) {
    val rotationDegrees = if (isSyncing) {
        val infiniteTransition = rememberInfiniteTransition(label = "sync_rotation")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "sync_angle"
        ).value
    } else {
        0f
    }

    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color(0xFF161B26))
            .border(BorderStroke(1.dp, Color(0x1FFFFFFF)), CircleShape)
    ) {
        Icon(
            imageVector = Icons.Rounded.Sync,
            contentDescription = "Sync Watchlist",
            tint = if (isSyncing) AccentBlue else TextSecondary,
            modifier = Modifier
                .size(20.dp)
                .then(if (isSyncing) Modifier.rotate(rotationDegrees) else Modifier)
        )
    }
}

/**
 * Desktop-style compact horizontal row card displayed when List View is enabled in WatchlistScreen.
 */
@Composable
private fun WatchlistListRowCard(
    item: ResolvedWatchlistItem,
    isHighlighted: Boolean = false,
    onCardClick: () -> Unit,
    onEditClick: () -> Unit = {},
    onSelectStatus: (WatchlistStatus) -> Unit,
    onRemoveClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val entry = item.entry
    val isInDrive = item.isInDrive
    val effectivePosterUrl = item.liveDrivePoster?.ifBlank { null }
        ?: entry.posterUrl.ifBlank { entry.backdropUrl }
    var imageLoadFailed by remember(item.dedupKey, effectivePosterUrl) { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onCardClick),
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF10141E),
        border = BorderStroke(
            width = if (isHighlighted) 2.dp else 1.dp,
            color = if (isHighlighted) AccentBlue else Color(0x1AFFFFFF)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: 2:3 Mini Poster Thumbnail
            Box(
                modifier = Modifier
                    .width(46.dp)
                    .height(68.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF161C2A)),
                contentAlignment = Alignment.Center
            ) {
                if (!imageLoadFailed && effectivePosterUrl.isNotBlank()) {
                    val rowCacheKey = "wl_row_${item.dedupKey}"
                    val rowImageRequest = remember(effectivePosterUrl, rowCacheKey) {
                        ImageRequest.Builder(context)
                            .data(effectivePosterUrl)
                            .size(width = 140, height = 210)
                            .bitmapConfig(Bitmap.Config.HARDWARE)
                            .crossfade(false)
                            .memoryCacheKey(rowCacheKey)
                            .diskCacheKey(rowCacheKey)
                            .build()
                    }
                    AsyncImage(
                        model = rowImageRequest,
                        contentDescription = entry.title,
                        contentScale = ContentScale.Crop,
                        onError = { imageLoadFailed = true },
                        onSuccess = { imageLoadFailed = false },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = if (entry.mediaType == WatchlistMediaType.SERIES) Icons.Rounded.Tv else Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = TextTertiary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Right: Metadata & Inline Status Controls
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.title,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val typeLabel = buildString {
                                append(if (entry.mediaType == WatchlistMediaType.SERIES) "Series" else "Movie")
                                if (entry.year.isNotBlank()) {
                                    append(" ")
                                    append(entry.year)
                                }
                            }
                            Text(
                                text = typeLabel,
                                color = Color(0xFF94A3B8),
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                            Text(
                                text = "•",
                                color = Color(0xFF475569),
                                fontSize = 11.sp
                            )
                            Text(
                                text = if (isInDrive) "In Google Drive" else "Not in Drive",
                                color = if (isInDrive) Color(0xFF3877EE) else Color(0xFF64748B),
                                fontSize = 11.sp,
                                fontWeight = if (isInDrive) FontWeight.Medium else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onEditClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit Title & Type",
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onRemoveClick),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove from Watchlist",
                            tint = Color(0xFF64748B),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                // Bottom Sub-Row: Inline Status Switcher Pills
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WatchlistInlineStatusChip(
                        label = "Watched",
                        isActive = entry.status == WatchlistStatus.WATCHED,
                        activeContainerColor = Color(0x2410B981),
                        activeBorderColor = Color(0x6610B981),
                        activeTextColor = Color(0xFF34D399),
                        onClick = { onSelectStatus(WatchlistStatus.WATCHED) }
                    )
                    WatchlistInlineStatusChip(
                        label = "Watch Later",
                        isActive = entry.status == WatchlistStatus.WATCH_LATER,
                        activeContainerColor = Color(0x243877EE),
                        activeBorderColor = Color(0x663877EE),
                        activeTextColor = Color(0xFF60A5FA),
                        onClick = { onSelectStatus(WatchlistStatus.WATCH_LATER) }
                    )
                    WatchlistInlineStatusChip(
                        label = "Rewatch",
                        isActive = entry.status == WatchlistStatus.REWATCH,
                        activeContainerColor = Color(0x24F59E0B),
                        activeBorderColor = Color(0x66F59E0B),
                        activeTextColor = Color(0xFFFBBF24),
                        onClick = { onSelectStatus(WatchlistStatus.REWATCH) }
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchlistInlineStatusChip(
    label: String,
    isActive: Boolean,
    activeContainerColor: Color,
    activeBorderColor: Color,
    activeTextColor: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (isActive) activeContainerColor else Color(0xFF161C2A),
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) activeBorderColor else Color(0x14FFFFFF)
        )
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
            color = if (isActive) activeTextColor else Color(0xFF64748B),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

/**
 * Individual 2:3 vertical poster card displayed in WatchlistScreen.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WatchlistGridCard(
    item: ResolvedWatchlistItem,
    isHighlighted: Boolean = false,
    onCardClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onBookmarkClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val haptic = LocalHapticFeedback.current
    val entry = item.entry
    val isInDrive = item.isInDrive
    val effectivePosterUrl = item.liveDrivePoster?.ifBlank { null }
        ?: entry.posterUrl.ifBlank { entry.backdropUrl }
    var imageLoadFailed by remember(item.dedupKey, effectivePosterUrl) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                onClick = onCardClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                }
            )
    ) {
        // Poster Box (2:3 aspect ratio)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(10.dp))
                .background(SurfaceElevated)
                .border(
                    BorderStroke(
                        width = if (isHighlighted) 2.dp else 0.5.dp,
                        color = if (isHighlighted) AccentBlue else SurfaceBorder
                    ),
                    RoundedCornerShape(10.dp)
                )
        ) {
            if (!imageLoadFailed && effectivePosterUrl.isNotBlank()) {
                val gridCacheKey = "wl_grid_${item.dedupKey}"
                val gridImageRequest = remember(effectivePosterUrl, gridCacheKey) {
                    ImageRequest.Builder(context)
                        .data(effectivePosterUrl)
                        .size(width = 240, height = 360)
                        .bitmapConfig(Bitmap.Config.HARDWARE)
                        .crossfade(false)
                        .memoryCacheKey(gridCacheKey)
                        .diskCacheKey(gridCacheKey)
                        .build()
                }
                AsyncImage(
                    model = gridImageRequest,
                    contentDescription = entry.title,
                    contentScale = ContentScale.Crop,
                    onError = { imageLoadFailed = true },
                    onSuccess = { imageLoadFailed = false },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // Fallback Obsidian Cinema Monogram & Icon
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
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(8.dp)
                    ) {
                        Icon(
                            imageVector = if (entry.mediaType == WatchlistMediaType.SERIES) Icons.Rounded.Tv else Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = TextTertiary,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = entry.title,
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

            // Top-Start Overlay Stack: Status Pill + Not in Drive Pill
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                WatchlistStatusPill(status = entry.status)

                if (!isInDrive) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xD908090D),
                        border = BorderStroke(0.5.dp, Color(0x5594A3B8))
                    ) {
                        Text(
                            text = "Not in Drive",
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            // Top-End Bookmark Button
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            ) {
                WatchlistBookmarkButton(
                    status = entry.status,
                    onClick = onBookmarkClick,
                    size = 28.dp
                )
            }

            // Bottom subtle gradient scrim
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xCC08090D))
                        )
                    )
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Media Type Tag (Movie / Series) + Year
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = if (entry.mediaType == WatchlistMediaType.SERIES) "Series" else "Movie",
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                color = AccentBlue
            )
            if (entry.year.isNotBlank()) {
                Text(
                    text = "•",
                    fontSize = 9.sp,
                    color = TextTertiary
                )
                Text(
                    text = entry.year,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Normal,
                    color = TextTertiary
                )
            }
        }

        Spacer(modifier = Modifier.height(2.dp))

        // Title text
        Text(
            text = entry.title,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// ========================================================
// 5. SEQUENCES TAB, CARDS & STUDIO/CUSTOM BUILDER SHEETS
// ========================================================

@Composable
private fun SequencesTabContent(
    sequences: List<WatchSequence>,
    moviesList: List<Movie>,
    seriesList: List<TvSeries>,
    listState: LazyListState,
    expandedSequenceIds: SnapshotStateList<String>,
    onOpenStudioPresets: () -> Unit,
    onOpenCustomBuilder: () -> Unit,
    onMovieSelected: (WatchlistEntry) -> Unit,
    onSeriesSelected: (WatchlistEntry) -> Unit,
    onOpenTitleDetail: ((
        title: String,
        mediaType: WatchlistMediaType,
        imdbId: String,
        tmdbId: Int?,
        year: String,
        posterUrl: String,
        backdropUrl: String,
        driveMovieId: String,
        driveSeriesId: String
    ) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var sequenceForDeleteConfirm by remember { mutableStateOf<WatchSequence?>(null) }
    var highlightedStepKey by remember { mutableStateOf<String?>(null) }

    // Precompute O(1) Drive lookup maps once per catalog change so virtualized step rows never do linear scans
    val driveLookups = remember(moviesList, seriesList) {
        val mById = HashMap<String, Movie>(moviesList.size * 2)
        val mByNorm = HashMap<String, Movie>(moviesList.size)
        for (m in moviesList) {
            mById[m.id] = m
            mById[m.id.trim()] = m
            val norm = WatchlistManager.normalizeTitle(m.title)
            if (norm.isNotBlank() && !mByNorm.containsKey(norm)) {
                mByNorm[norm] = m
            }
        }
        val sById = HashMap<String, TvSeries>(seriesList.size * 2)
        val sByNorm = HashMap<String, TvSeries>(seriesList.size)
        for (s in seriesList) {
            sById[s.id] = s
            sById[s.id.trim()] = s
            val norm = WatchlistManager.normalizeTitle(s.title)
            if (norm.isNotBlank() && !sByNorm.containsKey(norm)) {
                sByNorm[norm] = s
            }
        }
        Triple(mById to mByNorm, sById to sByNorm, Unit)
    }

    fun resolveStepMatchFast(step: SequenceStep): Triple<Boolean, Movie?, TvSeries?> {
        val (movieMaps, seriesMaps, _) = driveLookups
        val (mById, mByNorm) = movieMaps
        val (sById, sByNorm) = seriesMaps
        val isSeriesStep = step.mediaType.equals("series", ignoreCase = true) ||
            step.mediaType.equals("tv", ignoreCase = true)
        val normTitle = step.normalizedTitle.ifBlank { WatchlistManager.normalizeTitle(step.title) }
        val cleanDriveId = step.driveFileId.trim()

        val matchedMovie = if (!isSeriesStep) {
            (if (cleanDriveId.isNotBlank()) mById[cleanDriveId] else null)
                ?: (if (!WatchlistManager.isTemporaryExternalId(step.id)) mById[step.id.trim()] else null)
                ?: (if (normTitle.isNotBlank()) mByNorm[normTitle] else null)
        } else null

        val matchedSeries = if (isSeriesStep || matchedMovie == null) {
            (if (cleanDriveId.isNotBlank()) sById[cleanDriveId] else null)
                ?: (if (!WatchlistManager.isTemporaryExternalId(step.id)) sById[step.id.trim()] else null)
                ?: (if (normTitle.isNotBlank()) sByNorm[normTitle] else null)
        } else null

        val inDrive = cleanDriveId.isNotBlank() || matchedMovie != null || matchedSeries != null
        return Triple(inDrive, matchedMovie, matchedSeries)
    }

    fun launchStepPlayback(sequenceId: String, step: SequenceStep) {
        val (inDrive, matchedMovie, matchedSeries) = resolveStepMatchFast(step)
        val isSeries = matchedSeries != null || step.mediaType.equals("series", ignoreCase = true) ||
            step.mediaType.equals("tv", ignoreCase = true)
        if (onOpenTitleDetail != null) {
            val resolvedImdb = when {
                step.id.startsWith("imdb_") -> step.id.removePrefix("imdb_")
                step.id.startsWith("tt") -> step.id
                else -> ""
            }
            val resolvedTmdb = when {
                step.id.startsWith("tmdb_movie_") -> step.id.removePrefix("tmdb_movie_").toIntOrNull()
                step.id.startsWith("tmdb_tv_") -> step.id.removePrefix("tmdb_tv_").toIntOrNull()
                else -> null
            }
            val targetTitle = matchedSeries?.title ?: matchedMovie?.title ?: step.title
            val poster = step.posterUrl.ifBlank {
                matchedMovie?.thumbnailUrl ?: matchedSeries?.posterUrl ?: ""
            }
            val backdrop = matchedSeries?.backdropUrl?.takeIf { it.isNotBlank() } ?: poster
            onOpenTitleDetail(
                targetTitle,
                if (isSeries) WatchlistMediaType.SERIES else WatchlistMediaType.MOVIE,
                resolvedImdb,
                resolvedTmdb,
                step.year?.toString().orEmpty(),
                poster,
                backdrop,
                matchedMovie?.id.orEmpty(),
                matchedSeries?.id.orEmpty()
            )
            return
        }
        if (!inDrive) {
            if (sequenceId !in expandedSequenceIds) {
                expandedSequenceIds.add(sequenceId)
            }
            highlightedStepKey = "$sequenceId:${step.id}"
            return
        }
        val targetId = matchedSeries?.id ?: matchedMovie?.id ?: step.driveFileId.ifBlank { step.id }
        val targetTitle = matchedSeries?.title ?: matchedMovie?.title ?: step.title
        val entry = WatchlistEntry(
            id = targetId,
            normalizedTitle = step.normalizedTitle,
            title = targetTitle,
            mediaType = if (isSeries) WatchlistMediaType.SERIES else WatchlistMediaType.MOVIE,
            status = if (step.isWatched) WatchlistStatus.WATCHED else WatchlistStatus.WATCH_LATER,
            posterUrl = step.posterUrl,
            year = step.year?.toString().orEmpty()
        )
        if (isSeries) {
            onSeriesSelected(entry)
        } else {
            onMovieSelected(entry)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "seq_actions", contentType = "seq_actions") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onOpenStudioPresets,
                    shape = RoundedCornerShape(22.dp),
                    color = AccentBlue,
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Studio Presets",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }

                Surface(
                    onClick = onOpenCustomBuilder,
                    shape = RoundedCornerShape(22.dp),
                    color = SurfaceElevated,
                    border = BorderStroke(1.dp, SurfaceBorder),
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Custom Sequence",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        if (sequences.isEmpty()) {
            item(key = "seq_empty_state", contentType = "seq_empty_state") {
                Box(
                    modifier = Modifier
                        .fillParentMaxSize()
                        .padding(horizontal = 8.dp, vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = SurfaceDefault,
                        border = BorderStroke(1.dp, SurfaceBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(60.dp)
                                    .clip(CircleShape)
                                    .background(SurfaceElevated)
                                    .border(BorderStroke(1.dp, SurfaceBorder), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                    contentDescription = null,
                                    tint = AccentBlue,
                                    modifier = Modifier.size(30.dp)
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            Text(
                                text = "No Watch Sequences Yet",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            Text(
                                text = "Track official studio release-order marathons (MCU, Star Wars, Wizarding World, John Wick, Mission: Impossible, Dark Knight, LOTR) or build your own custom ordered marathon across Drive and Desktop.",
                                fontSize = 13.sp,
                                color = TextSecondary,
                                textAlign = TextAlign.Center,
                                lineHeight = 18.sp
                            )

                            Spacer(modifier = Modifier.height(18.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onOpenStudioPresets,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AccentBlue,
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Browse Presets", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                Surface(
                                    onClick = onOpenCustomBuilder,
                                    shape = RoundedCornerShape(12.dp),
                                    color = SurfaceElevated,
                                    border = BorderStroke(1.dp, SurfaceBorder),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "Create Custom",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = TextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            for (sequence in sequences) {
                val isExpanded = sequence.id in expandedSequenceIds
                item(key = "seq_header_${sequence.id}", contentType = "seq_header") {
                    SequenceHeaderCard(
                        sequence = sequence,
                        isExpanded = isExpanded,
                        onToggleExpand = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (isExpanded) {
                                expandedSequenceIds.remove(sequence.id)
                            } else {
                                expandedSequenceIds.add(sequence.id)
                            }
                        },
                        onUpNextClick = { nextStep ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            launchStepPlayback(sequence.id, nextStep)
                        },
                        onRequestDelete = { sequenceForDeleteConfirm = sequence }
                    )
                }

                if (isExpanded) {
                    itemsIndexed(
                        items = sequence.items,
                        key = { idx, step -> "seq_step_${sequence.id}_${idx}_${step.id}" },
                        contentType = { _, _ -> "seq_step_row" }
                    ) { index, step ->
                        val (inDrive, matchedMovie, matchedSeries) = resolveStepMatchFast(step)
                        val effectivePoster = step.posterUrl.ifBlank {
                            matchedSeries?.posterUrl?.takeIf { it.isNotBlank() }
                                ?: matchedMovie?.thumbnailUrl?.takeIf { it.isNotBlank() }
                                ?: ""
                        }
                        val stepKey = "${sequence.id}:${step.id}"
                        SequenceStepRow(
                            sequence = sequence,
                            index = index,
                            step = step,
                            inDrive = inDrive,
                            effectivePoster = effectivePoster,
                            isHighlighted = highlightedStepKey == stepKey,
                            onStepClick = {
                                if (inDrive) {
                                    launchStepPlayback(sequence.id, step)
                                } else {
                                    highlightedStepKey = stepKey
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    // Anti-flicker Sequence Delete Confirmation Dialog
    sequenceForDeleteConfirm?.let { targetSeq ->
        BasicAlertDialog(
            onDismissRequest = { sequenceForDeleteConfirm = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .widthIn(max = 400.dp)
        ) {
            val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
            SideEffect {
                dialogWindow?.setWindowAnimations(0)
                dialogWindow?.setDimAmount(0.65f)
            }

            Surface(
                color = Color(0xFF131722),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, SurfaceBorder)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 20.dp)
                ) {
                    Text(
                        text = "Delete Sequence?",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Remove \"${targetSeq.name}\" from your sequences? This syncs across your Android and Desktop devices without deleting any Drive media files.",
                        color = TextSecondary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { sequenceForDeleteConfirm = null }) {
                            Text("Cancel", color = TextSecondary)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        TextButton(
                            onClick = {
                                val idToDelete = targetSeq.id
                                sequenceForDeleteConfirm = null
                                expandedSequenceIds.remove(idToDelete)
                                coroutineScope.launch {
                                    SequenceManager.deleteSequence(context, idToDelete)
                                    DriveSequenceSync.getInstance(context).enqueuePush()
                                }
                            }
                        ) {
                            Text("Delete", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SequenceHeaderCard(
    sequence: WatchSequence,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
    onUpNextClick: (SequenceStep) -> Unit,
    onRequestDelete: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var headerMenuOpen by remember { mutableStateOf(false) }

    val total = sequence.items.size
    val watchedCount = remember(sequence.items) { sequence.items.count { it.isWatched } }
    val progress = if (total > 0) watchedCount.toFloat() / total.toFloat() else 0f
    val studioLabel = remember(sequence.presetId) {
        sequence.presetId?.let { pid ->
            SequenceManager.STUDIO_PRESETS.firstOrNull { it.presetId == pid }?.studio
        }
    }
    val nextIdx = remember(sequence.items) { sequence.items.indexOfFirst { !it.isWatched } }
    val nextStep = if (nextIdx >= 0) sequence.items[nextIdx] else null
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "seq_chevron_rot"
    )

    Surface(
        onClick = onToggleExpand,
        shape = RoundedCornerShape(16.dp),
        color = SurfaceDefault,
        border = BorderStroke(1.dp, SurfaceBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = sequence.name,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!studioLabel.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0x1F3877EE),
                                border = BorderStroke(0.5.dp, Color(0x4D3877EE))
                            ) {
                                Text(
                                    text = studioLabel,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AccentBlue,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = SurfaceElevated,
                            border = BorderStroke(0.5.dp, SurfaceBorder)
                        ) {
                            Text(
                                text = "$watchedCount / $total Watched",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (total > 0 && watchedCount == total) Color(0xFF34D399) else TextSecondary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                IconButton(
                    onClick = onToggleExpand,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (isExpanded) "Collapse" else "Expand",
                        tint = TextSecondary,
                        modifier = Modifier.rotate(chevronRotation)
                    )
                }

                Box {
                    IconButton(
                        onClick = { headerMenuOpen = true },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Sequence options",
                            tint = TextSecondary
                        )
                    }
                    if (headerMenuOpen) {
                        DropdownMenu(
                            expanded = true,
                            onDismissRequest = { headerMenuOpen = false },
                            containerColor = SurfaceElevated
                        ) {
                            DropdownMenuItem(
                                text = { Text("Auto-Arrange in Release Order", color = TextPrimary, fontSize = 13.sp) },
                                onClick = {
                                    headerMenuOpen = false
                                    coroutineScope.launch {
                                        SequenceManager.autoArrangeInReleaseOrder(context, sequence.id)
                                        DriveSequenceSync.getInstance(context).enqueuePush()
                                        Toast.makeText(context, "Sorted in release order", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete Sequence", color = Color(0xFFEF4444), fontSize = 13.sp) },
                                onClick = {
                                    headerMenuOpen = false
                                    onRequestDelete()
                                }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            LinearProgressIndicator(
                progress = { progress },
                color = AccentBlue,
                trackColor = SurfaceElevated,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(4.dp))
            )

            if (nextStep != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    onClick = { onUpNextClick(nextStep) },
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0x143877EE),
                    border = BorderStroke(1.dp, Color(0x333877EE)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = AccentBlue,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "▶ Up Next: #${nextIdx + 1} ${nextStep.title}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SequenceStepRow(
    sequence: WatchSequence,
    index: Int,
    step: SequenceStep,
    inDrive: Boolean,
    effectivePoster: String,
    isHighlighted: Boolean,
    onStepClick: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var stepMenuOpen by remember { mutableStateOf(false) }

    Surface(
        onClick = onStepClick,
        shape = RoundedCornerShape(12.dp),
        color = if (isHighlighted) Color(0x1F3877EE) else SurfaceElevated,
        border = BorderStroke(
            width = 1.dp,
            color = if (isHighlighted) AccentBlue else SurfaceBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = if (step.isWatched) Color(0x2410B981) else Color(0xFF1F2636)
            ) {
                Text(
                    text = "#${index + 1}",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (step.isWatched) Color(0xFF34D399) else TextSecondary,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier
                    .width(34.dp)
                    .height(50.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF141925)),
                contentAlignment = Alignment.Center
            ) {
                if (effectivePoster.isNotBlank()) {
                    val stepCacheKey = remember(step.id, step.normalizedTitle, step.title) {
                        "seq_step_${step.id}_${step.normalizedTitle.ifBlank { WatchlistManager.normalizeTitle(step.title) }}"
                    }
                    val stepImageRequest = remember(effectivePoster, stepCacheKey) {
                        ImageRequest.Builder(context)
                            .data(effectivePoster)
                            .size(96, 144)
                            .bitmapConfig(Bitmap.Config.HARDWARE)
                            .crossfade(false)
                            .memoryCacheKey(stepCacheKey)
                            .diskCacheKey(stepCacheKey)
                            .build()
                    }
                    AsyncImage(
                        model = stepImageRequest,
                        contentDescription = step.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    val initials = remember(step.title) {
                        step.title
                            .split(Regex("""\s+"""))
                            .filter { it.isNotBlank() }
                            .take(2)
                            .joinToString("") { it.take(1).uppercase() }
                            .ifBlank { "?" }
                    }
                    Text(
                        text = initials,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = step.title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (step.isWatched) TextSecondary else TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (step.year != null && step.year > 0) {
                        Text(
                            text = "(${step.year})",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = if (inDrive) Color(0x1F14B8A6) else Color(0x14FFFFFF)
                    ) {
                        Text(
                            text = if (inDrive) "In Drive" else "Not in Drive",
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (inDrive) Color(0xFF2DD4BF) else TextTertiary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    coroutineScope.launch {
                        SequenceManager.toggleStepWatched(
                            context = context,
                            sequenceId = sequence.id,
                            stepIndex = index,
                            watched = !step.isWatched
                        )
                        DriveSequenceSync.getInstance(context).enqueuePush()
                        DriveWatchlistSync.getInstance(context).enqueuePush()
                        DriveWatchHistorySync.pushHistoryAsync(context, force = true)
                    }
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = if (step.isWatched) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                    contentDescription = if (step.isWatched) "Mark unwatched" else "Mark watched",
                    tint = if (step.isWatched) AccentBlue else TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }

            Box {
                IconButton(
                    onClick = { stepMenuOpen = true },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Step actions",
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (stepMenuOpen) {
                    DropdownMenu(
                        expanded = true,
                        onDismissRequest = { stepMenuOpen = false },
                        containerColor = SurfaceElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text("Mark all up to here watched", color = TextPrimary, fontSize = 13.sp) },
                            onClick = {
                                stepMenuOpen = false
                                coroutineScope.launch {
                                    SequenceManager.markAllUpToStepWatched(context, sequence.id, index)
                                    DriveSequenceSync.getInstance(context).enqueuePush()
                                    DriveWatchlistSync.getInstance(context).enqueuePush()
                                    DriveWatchHistorySync.pushHistoryAsync(context, force = true)
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Move Up",
                                    color = if (index > 0) TextPrimary else TextTertiary,
                                    fontSize = 13.sp
                                )
                            },
                            enabled = index > 0,
                            onClick = {
                                stepMenuOpen = false
                                coroutineScope.launch {
                                    SequenceManager.reorderStep(context, sequence.id, index, index - 1)
                                    DriveSequenceSync.getInstance(context).enqueuePush()
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Move Down",
                                    color = if (index < sequence.items.lastIndex) TextPrimary else TextTertiary,
                                    fontSize = 13.sp
                                )
                            },
                            enabled = index < sequence.items.lastIndex,
                            onClick = {
                                stepMenuOpen = false
                                coroutineScope.launch {
                                    SequenceManager.reorderStep(context, sequence.id, index, index + 1)
                                    DriveSequenceSync.getInstance(context).enqueuePush()
                                }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Remove from Sequence", color = Color(0xFFEF4444), fontSize = 13.sp) },
                            onClick = {
                                stepMenuOpen = false
                                coroutineScope.launch {
                                    SequenceManager.removeStepFromSequence(context, sequence.id, index)
                                    DriveSequenceSync.getInstance(context).enqueuePush()
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioPresetPickerBottomSheet(
    existingSequences: List<WatchSequence>,
    moviesList: List<Movie>,
    seriesList: List<TvSeries>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDefault,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Text(
                text = "Studio Release-Order Slates",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Add an official franchise marathon sorted by theatrical release order.",
                fontSize = 12.sp,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(14.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(SequenceManager.STUDIO_PRESETS, key = { it.presetId }) { preset ->
                    val alreadyAdded = existingSequences.any { it.presetId == preset.presetId }
                    Surface(
                        onClick = {
                            coroutineScope.launch {
                                SequenceManager.createFromPreset(
                                    context = context,
                                    presetId = preset.presetId,
                                    driveMovies = moviesList,
                                    driveSeries = seriesList
                                )
                                DriveSequenceSync.getInstance(context).enqueuePush()
                                Toast.makeText(
                                    context,
                                    if (alreadyAdded) "Updated ${preset.name}" else "Added ${preset.name}",
                                    Toast.LENGTH_SHORT
                                ).show()
                                onDismiss()
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = SurfaceElevated,
                        border = BorderStroke(1.dp, SurfaceBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = preset.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = "${preset.studio} • ${preset.entries.size} titles",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (alreadyAdded) Color(0x2410B981) else Color(0x243877EE),
                                border = BorderStroke(
                                    0.5.dp,
                                    if (alreadyAdded) Color(0x6610B981) else Color(0x663877EE)
                                )
                            ) {
                                Text(
                                    text = if (alreadyAdded) "Added" else "Add Slate",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (alreadyAdded) Color(0xFF34D399) else AccentBlue,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class BuilderCandidateItem(
    val key: String,
    val title: String,
    val sourceTag: String,
    val isInDrive: Boolean,
    val step: SequenceStep
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomSequenceBuilderBottomSheet(
    moviesList: List<Movie>,
    seriesList: List<TvSeries>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var sequenceName by remember { mutableStateOf("") }
    var searchFilter by remember { mutableStateOf("") }
    val selectedSteps = remember { mutableStateListOf<SequenceStep>() }

    val catalogCandidates = remember(moviesList, seriesList, WatchlistManager.watchlistRevision) {
        val map = LinkedHashMap<String, BuilderCandidateItem>()
        for (movie in moviesList) {
            val norm = WatchlistManager.normalizeTitle(movie.title)
            val key = "movie:${norm.ifBlank { movie.id }}"
            map.putIfAbsent(
                key,
                BuilderCandidateItem(
                    key = key,
                    title = movie.title,
                    sourceTag = "In Drive",
                    isInDrive = true,
                    step = SequenceStep(
                        id = movie.id,
                        title = movie.title,
                        normalizedTitle = norm,
                        mediaType = "movie",
                        posterUrl = movie.thumbnailUrl.orEmpty(),
                        driveFileId = movie.id
                    )
                )
            )
        }
        for (series in seriesList) {
            val norm = WatchlistManager.normalizeTitle(series.title)
            val key = "series:${norm.ifBlank { series.id }}"
            map.putIfAbsent(
                key,
                BuilderCandidateItem(
                    key = key,
                    title = series.title,
                    sourceTag = "In Drive",
                    isInDrive = true,
                    step = SequenceStep(
                        id = series.id,
                        title = series.title,
                        normalizedTitle = norm,
                        mediaType = "series",
                        posterUrl = series.posterUrl.orEmpty(),
                        driveFileId = series.id
                    )
                )
            )
        }
        for (wl in WatchlistManager.getActiveItems()) {
            val norm = WatchlistManager.normalizeTitle(wl.title)
            val isSeries = wl.mediaType == WatchlistMediaType.SERIES
            val key = "${if (isSeries) "series" else "movie"}:${norm.ifBlank { wl.id }}"
            if (!map.containsKey(key)) {
                map[key] = BuilderCandidateItem(
                    key = key,
                    title = wl.title,
                    sourceTag = "Watchlist",
                    isInDrive = false,
                    step = SequenceStep(
                        id = wl.id,
                        title = wl.title,
                        normalizedTitle = norm,
                        year = wl.year.toIntOrNull(),
                        mediaType = if (isSeries) "series" else "movie",
                        posterUrl = wl.posterUrl
                    )
                )
            }
        }
        map.values.toList()
    }

    val filteredCandidates = remember(catalogCandidates, searchFilter) {
        val q = searchFilter.trim()
        if (q.isBlank()) {
            catalogCandidates.take(30)
        } else {
            catalogCandidates.filter { it.title.contains(q, ignoreCase = true) }.take(30)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDefault,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp)
        ) {
            Text(
                text = "Create Custom Sequence",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = sequenceName,
                onValueChange = { sequenceName = it },
                label = { Text("Sequence Name", color = TextSecondary) },
                placeholder = { Text("e.g. Sci-Fi Marathon", color = TextTertiary) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentBlue,
                    unfocusedBorderColor = SurfaceBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = AccentBlue
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = searchFilter,
                    onValueChange = { searchFilter = it },
                    placeholder = {
                        Text(
                            "Filter Drive / Watchlist or type custom title...",
                            color = TextTertiary,
                            fontSize = 12.sp
                        )
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentBlue,
                        unfocusedBorderColor = SurfaceBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = AccentBlue
                    ),
                    modifier = Modifier.weight(1f)
                )

                Surface(
                    onClick = {
                        val customTitle = searchFilter.trim()
                        if (customTitle.isNotBlank()) {
                            selectedSteps.add(
                                SequenceStep(
                                    id = UUID.randomUUID().toString(),
                                    title = customTitle,
                                    normalizedTitle = WatchlistManager.normalizeTitle(customTitle),
                                    mediaType = "movie",
                                    orderIndex = selectedSteps.size
                                )
                            )
                            searchFilter = ""
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = if (searchFilter.isNotBlank()) AccentBlue else SurfaceElevated,
                    border = BorderStroke(1.dp, SurfaceBorder),
                    modifier = Modifier.height(52.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    ) {
                        Text(
                            text = "+ Add Custom",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (searchFilter.isNotBlank()) Color.White else TextTertiary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (selectedSteps.isNotEmpty()) {
                    item(key = "selected_header") {
                        Text(
                            text = "Selected Order (${selectedSteps.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = AccentBlue
                        )
                    }
                    itemsIndexed(selectedSteps, key = { idx, s -> "sel_${idx}_${s.id}" }) { idx, step ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SurfaceElevated,
                            border = BorderStroke(1.dp, Color(0x403877EE)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AccentBlue
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = step.title,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = {
                                        if (idx > 0) {
                                            val item = selectedSteps.removeAt(idx)
                                            selectedSteps.add(idx - 1, item)
                                        }
                                    },
                                    enabled = idx > 0,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowUpward,
                                        contentDescription = "Move Up",
                                        tint = if (idx > 0) TextPrimary else TextTertiary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        if (idx < selectedSteps.lastIndex) {
                                            val item = selectedSteps.removeAt(idx)
                                            selectedSteps.add(idx + 1, item)
                                        }
                                    },
                                    enabled = idx < selectedSteps.lastIndex,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ArrowDownward,
                                        contentDescription = "Move Down",
                                        tint = if (idx < selectedSteps.lastIndex) TextPrimary else TextTertiary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { selectedSteps.removeAt(idx) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove",
                                        tint = Color(0xFFEF4444),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "catalog_header") {
                    Text(
                        text = "Drive & Watchlist Catalog",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextSecondary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                items(filteredCandidates, key = { it.key }) { candidate ->
                    val alreadyAdded = selectedSteps.any {
                        it.id == candidate.step.id ||
                            (it.normalizedTitle.isNotBlank() && it.normalizedTitle == candidate.step.normalizedTitle)
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceElevated,
                        border = BorderStroke(1.dp, SurfaceBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = candidate.title,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = candidate.sourceTag,
                                    fontSize = 10.sp,
                                    color = if (candidate.isInDrive) Color(0xFF2DD4BF) else AccentBlue
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (!alreadyAdded) {
                                        selectedSteps.add(
                                            candidate.step.copy(orderIndex = selectedSteps.size)
                                        )
                                    }
                                },
                                enabled = !alreadyAdded,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Add to sequence",
                                    tint = if (alreadyAdded) TextTertiary else AccentBlue
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Button(
                onClick = {
                    val cleanName = sequenceName.trim()
                    if (cleanName.isNotBlank() && selectedSteps.isNotEmpty()) {
                        val reindexed = selectedSteps.mapIndexed { idx, s -> s.copy(orderIndex = idx) }
                        coroutineScope.launch {
                            SequenceManager.createCustomSequence(context, cleanName, reindexed)
                            DriveSequenceSync.getInstance(context).enqueuePush()
                            Toast.makeText(context, "Saved \"$cleanName\"", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }
                    }
                },
                enabled = sequenceName.isNotBlank() && selectedSteps.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentBlue,
                    contentColor = Color.White,
                    disabledContainerColor = SurfaceElevated,
                    disabledContentColor = TextTertiary
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
            ) {
                Text(
                    text = "Save Sequence",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatchlistEditorBottomSheet(
    editingEntry: WatchlistEntry?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var titleInput by remember(editingEntry?.id) { mutableStateOf(editingEntry?.title.orEmpty()) }
    var mediaType by remember(editingEntry?.id) {
        mutableStateOf(editingEntry?.mediaType ?: WatchlistMediaType.MOVIE)
    }
    var selectedStatus by remember(editingEntry?.id) {
        mutableStateOf(
            editingEntry?.status?.takeIf { it != WatchlistStatus.UNWATCHED } ?: WatchlistStatus.WATCH_LATER
        )
    }
    var yearInput by remember(editingEntry?.id) { mutableStateOf(editingEntry?.year.orEmpty()) }
    var isSaving by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDefault,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Text(
                text = if (editingEntry == null) "Add Custom Title" else "Edit Watchlist Entry",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
            Spacer(modifier = Modifier.height(14.dp))

            OutlinedTextField(
                value = titleInput,
                onValueChange = { titleInput = it },
                label = { Text("Movie or Series title", color = TextSecondary) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentBlue,
                    unfocusedBorderColor = SurfaceBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    cursorColor = AccentBlue
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Media Type Segmented Row (Movie | Series)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "Movie" to WatchlistMediaType.MOVIE,
                    "Series" to WatchlistMediaType.SERIES
                ).forEach { (label, type) ->
                    val active = mediaType == type
                    Surface(
                        onClick = { mediaType = type },
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) Color(0x243877EE) else SurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (active) AccentBlue else SurfaceBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) AccentBlue else TextSecondary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Status Pill Row (Watch Later | Watched | Rewatch)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "Watch Later" to WatchlistStatus.WATCH_LATER,
                    "Watched" to WatchlistStatus.WATCHED,
                    "Rewatch" to WatchlistStatus.REWATCH
                ).forEach { (label, st) ->
                    val active = selectedStatus == st
                    Surface(
                        onClick = { selectedStatus = st },
                        shape = RoundedCornerShape(10.dp),
                        color = if (active) Color(0x243877EE) else SurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (active) AccentBlue else SurfaceBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) Color.White else TextSecondary
                            )
                        }
                    }
                }
            }

            if (editingEntry == null) {
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = yearInput,
                    onValueChange = { if (it.length <= 4) yearInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Year (e.g. 2024)", color = TextSecondary) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentBlue,
                        unfocusedBorderColor = SurfaceBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = AccentBlue
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    val cleanTitle = titleInput.trim()
                    if (cleanTitle.isNotBlank() && !isSaving) {
                        isSaving = true
                        coroutineScope.launch {
                            val savedEntry = withContext(Dispatchers.IO) {
                                if (editingEntry == null) {
                                    WatchlistManager.addCustomTitle(
                                        context = context,
                                        title = cleanTitle,
                                        mediaType = mediaType,
                                        status = selectedStatus,
                                        year = yearInput.trim()
                                    )
                                } else {
                                    WatchlistManager.updateEntryById(
                                        context = context,
                                        entryId = editingEntry.id,
                                        newTitle = cleanTitle,
                                        newMediaType = mediaType,
                                        newStatus = selectedStatus
                                    )
                                }
                            }
                            DriveWatchlistSync.getInstance(context).enqueuePush()

                            // Trigger asynchronous poster backfill for external titles without artwork
                            if (savedEntry != null && savedEntry.posterUrl.isBlank()) {
                                launch(Dispatchers.IO) {
                                    try {
                                        val searchResults = GlobalCatalogSearchEngine.searchOnlineCatalog(savedEntry.title)
                                        val bestPoster = searchResults.firstOrNull {
                                            it.posterUrl.isNotBlank() && !OnlineMetadataResolver.isDriveVideoFrameUrl(it.posterUrl)
                                        }?.posterUrl ?: if (savedEntry.mediaType == WatchlistMediaType.SERIES) {
                                            OnlineMetadataResolver.resolveSeries(savedEntry.title).posterUrl
                                        } else {
                                            OnlineMetadataResolver.resolveMovie(savedEntry.title).posterUrl
                                        }
                                        if (!bestPoster.isNullOrBlank() && !OnlineMetadataResolver.isDriveVideoFrameUrl(bestPoster)) {
                                            WatchlistManager.setStatus(
                                                context = context,
                                                id = savedEntry.id,
                                                title = savedEntry.title,
                                                mediaType = savedEntry.mediaType,
                                                status = savedEntry.status,
                                                posterUrl = bestPoster,
                                                backdropUrl = savedEntry.backdropUrl,
                                                year = savedEntry.year,
                                                genre = savedEntry.genre
                                            )
                                            DriveWatchlistSync.getInstance(context).enqueuePush()
                                        }
                                    } catch (_: Exception) {}
                                }
                            }

                            isSaving = false
                            onDismiss()
                        }
                    }
                },
                enabled = titleInput.isNotBlank() && !isSaving,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentBlue,
                    contentColor = Color.White,
                    disabledContainerColor = SurfaceElevated,
                    disabledContentColor = TextTertiary
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
            ) {
                Text(
                    text = "Save",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
