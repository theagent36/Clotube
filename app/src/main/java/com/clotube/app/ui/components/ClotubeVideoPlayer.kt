package com.clotube.app.ui.components

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import com.clotube.app.util.triggerNavigationHaptic
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.clotube.app.auth.TokenRefreshProvider
import com.clotube.app.data.PlaybackTrackPreferences
import com.clotube.app.data.TrackPreferenceState
import com.clotube.app.media.BluetoothAudioKeepAlive
import com.clotube.app.media.ClotubeAudioFocusManager
import com.clotube.app.media.ClotubeMediaSessionManager
import com.clotube.app.media.NetworkMonitor
import com.clotube.app.media.PipPlaybackController
import com.clotube.app.media.applyClotubeMediaOptions
import com.clotube.app.model.Episode
import com.clotube.app.viewmodel.VideoViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.math.roundToInt

inline fun <T> MediaPlayer?.safeCall(fallback: T, block: MediaPlayer.() -> T): T {
    if (this == null) return fallback
    return try {
        if (!isReleased) block() else fallback
    } catch (_: Throwable) {
        fallback
    }
}

// Defensive wrappers for all native LibVLC track queries
val MediaPlayer?.safeSpuTrack: Int
    get() = try {
        if (this != null && !isReleased) spuTrack else -1
    } catch (_: Throwable) {
        -1
    }

val MediaPlayer?.safeAudioTrack: Int
    get() = try {
        if (this != null && !isReleased) audioTrack else -1
    } catch (_: Throwable) {
        -1
    }

val MediaPlayer?.safeSpuTracks: Array<MediaPlayer.TrackDescription>?
    get() = try {
        if (this != null && !isReleased) spuTracks else null
    } catch (_: Throwable) {
        null
    }

val MediaPlayer?.safeAudioTracks: Array<MediaPlayer.TrackDescription>?
    get() = try {
        if (this != null && !isReleased) audioTracks else null
    } catch (_: Throwable) {
        null
    }

fun MediaPlayer?.safeSetSpuTrack(trackId: Int) {
    if (this == null || isReleased) return
    try {
        spuTrack = trackId
    } catch (_: Throwable) {}
}

fun MediaPlayer?.safeSetAudioTrack(trackId: Int) {
    if (this == null || isReleased) return
    try {
        audioTrack = trackId
    } catch (_: Throwable) {}
}

@androidx.annotation.Keep
data class TrackInfoItem(val id: Int, val name: String, val isSelected: Boolean)

fun calculateSafeSeekTargetMs(fraction: Float, totalDuration: Long): Long {
    if (totalDuration <= 0L) return 0L
    val rawTargetMs = (fraction * totalDuration).toLong()
    val maxSafeBoundaryMs = (totalDuration - 3000L).coerceAtLeast(0L)
    return rawTargetMs.coerceIn(0L, maxSafeBoundaryMs)
}

@Composable
fun ClotubeVideoPlayer(
    episode: Episode?,
    movie: com.clotube.app.model.VideoItem?,
    viewModel: VideoViewModel,
    startPositionMs: Long = 0L,
    onPlayerCreated: ((MediaPlayer) -> Unit)? = null,
    onClosePlayer: () -> Unit = {},
    onToggleFullscreen: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (movie != null) {
        val movieContext = LocalContext.current.applicationContext
        val movieTitle = movie.title.ifBlank { movie.displayTitle }.ifBlank { "Playing Movie" }
        val movieThumb = movie.thumbnailUrl.takeIf { it.isNotBlank() } ?: movie.fallbackThumbnailUrl.takeIf { it.isNotBlank() }
        val activePlayer = remember(movie.id, viewModel) {
            viewModel.vlcPlayerManager.getOrCreateMediaPlayer()
        }
        var movieLastValidPosMs by remember(movie.id) { mutableLongStateOf(startPositionMs.coerceAtLeast(0L)) }
        var movieLastValidDurMs by remember(movie.id) { mutableLongStateOf(movie.durationMs.coerceAtLeast(0L)) }
        var hasMarkedMovieCompleted by remember(movie.id) { mutableStateOf(false) }

        fun commitMovieCompletion(finalDurMs: Long) {
            if (hasMarkedMovieCompleted) return
            hasMarkedMovieCompleted = true
            val safeDur = finalDurMs.coerceAtLeast(movie.durationMs).coerceAtLeast(1000L)
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO + NonCancellable).launch {
                try {
                    viewModel.playbackHistoryManager.markCompleted(
                        fileId = movie.id,
                        title = movieTitle,
                        durationMs = safeDur,
                        isSeries = false,
                        thumbnailUrl = movieThumb
                    )
                    com.clotube.app.data.DriveSyncWorker.enqueue(movieContext)
                } catch (_: Throwable) {}
            }
        }

        fun persistMoviePauseOrStop(currentPos: Long, currentDur: Long, lastPos: Long, lastDur: Long) {
            val finalPos = currentPos.takeIf { it > 0L } ?: lastPos.takeIf { it > 0L } ?: movieLastValidPosMs
            val finalDur = currentDur.takeIf { it > 0L } ?: lastDur.takeIf { it > 0L } ?: movieLastValidDurMs.coerceAtLeast(movie.durationMs)
            if (finalPos > 0L) movieLastValidPosMs = finalPos
            if (finalDur > 0L) movieLastValidDurMs = maxOf(movieLastValidDurMs, finalDur)

            if (finalDur > 0L && finalPos >= (finalDur * 0.90f)) {
                commitMovieCompletion(finalDur)
            } else if (finalPos > 1000L && finalDur > 0L && !hasMarkedMovieCompleted) {
                kotlinx.coroutines.CoroutineScope(Dispatchers.IO + NonCancellable).launch {
                    try {
                        viewModel.playbackHistoryManager.saveMoviePlaybackState(
                            fileId = movie.id,
                            title = movieTitle,
                            positionMs = finalPos,
                            durationMs = finalDur,
                            thumbnailUrl = movieThumb
                        )
                    } catch (_: Throwable) {}
                }
            }
        }

        LaunchedEffect(activePlayer) {
            viewModel.registerActivePlayer(activePlayer)
            onPlayerCreated?.invoke(activePlayer)
        }
        ClotubeVideoPlayer(
            mediaPlayer = activePlayer,
            mediaId = movie.id,
            startPositionMs = startPositionMs,
            title = movieTitle,
            thumbnailUrl = movie.thumbnailUrl,
            fallbackDurationMs = movie.durationMs,
            modifier = modifier,
            isInitiallyFullscreen = true,
            onPlaybackTimeUpdated = { posMs, durMs ->
                if (posMs > 0L) movieLastValidPosMs = posMs
                if (durMs > 0L) movieLastValidDurMs = maxOf(movieLastValidDurMs, durMs)
            },
            onPlaybackPauseOrStop = { curPos, curDur, lastPos, lastDur ->
                persistMoviePauseOrStop(curPos, curDur, lastPos, lastDur)
            },
            onPlaybackEndedWithMetrics = { lastPos, lastDur ->
                val resolvedDur = maxOf(lastDur, movieLastValidDurMs, movie.durationMs, lastPos, 1000L)
                commitMovieCompletion(resolvedDur)
            },
            onReloadMedia = { startMs ->
                if (startMs == 0L) {
                    hasMarkedMovieCompleted = false
                    movieLastValidPosMs = 0L
                }
                viewModel.prepareAndPlayMovie(movie.id, startMs)
            },
            onPlayerCreated = onPlayerCreated,
            onToggleFullscreen = onToggleFullscreen,
            onNavigateBack = {
                val curPos = activePlayer.safeCall(0L) { time }
                val curDur = activePlayer.safeCall(0L) { length }
                persistMoviePauseOrStop(curPos, curDur, movieLastValidPosMs, movieLastValidDurMs)
                onClosePlayer()
            }
        )
    } else if (episode != null) {
        ClotubeVideoPlayer(
            episode = episode,
            viewModel = viewModel,
            startPositionMs = startPositionMs,
            onPlayerCreated = onPlayerCreated,
            onClosePlayer = onClosePlayer,
            onToggleFullscreen = onToggleFullscreen,
            modifier = modifier
        )
    }
}

@Composable
fun ClotubeVideoPlayer(
    episode: Episode,
    viewModel: VideoViewModel,
    onClosePlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    ClotubeVideoPlayer(
        episode = episode,
        viewModel = viewModel,
        seriesId = null,
        initialPositionMs = 0L,
        startPositionMs = 0L,
        nextEpisode = null,
        onPlayerCreated = null,
        onPreviousEpisode = null,
        onNextEpisode = null,
        onClosePlayer = onClosePlayer,
        onToggleFullscreen = null,
        modifier = modifier
    )
}

@Composable
fun ClotubeVideoPlayer(
    episode: Episode,
    viewModel: VideoViewModel,
    modifier: Modifier = Modifier,
    seriesId: String? = null,
    initialPositionMs: Long = 0L,
    startPositionMs: Long = initialPositionMs,
    nextEpisode: Episode? = null,
    onPlayerCreated: ((MediaPlayer) -> Unit)? = null,
    onPreviousEpisode: (() -> Unit)? = null,
    onNextEpisode: (() -> Unit)? = null,
    onToggleFullscreen: (() -> Unit)? = null,
    onNavigateBack: () -> Unit = {}
) {
    ClotubeVideoPlayer(
        episode = episode,
        viewModel = viewModel,
        seriesId = seriesId,
        initialPositionMs = initialPositionMs,
        startPositionMs = startPositionMs,
        nextEpisode = nextEpisode,
        onPlayerCreated = onPlayerCreated,
        onPreviousEpisode = onPreviousEpisode,
        onNextEpisode = onNextEpisode,
        onClosePlayer = onNavigateBack,
        onToggleFullscreen = onToggleFullscreen,
        modifier = modifier
    )
}

@Composable
fun ClotubeVideoPlayer(
    episode: Episode,
    viewModel: VideoViewModel,
    seriesId: String? = null,
    initialPositionMs: Long = 0L,
    startPositionMs: Long = initialPositionMs,
    nextEpisode: Episode? = null,
    onPlayerCreated: ((MediaPlayer) -> Unit)? = null,
    onPreviousEpisode: (() -> Unit)? = null,
    onNextEpisode: (() -> Unit)? = null,
    onClosePlayer: () -> Unit,
    onToggleFullscreen: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isFullscreen: Boolean? = null,
    onFullscreenChanged: ((Boolean) -> Unit)? = null,
    forceExplicitStartPosition: Boolean = false
) {
    val context = LocalContext.current
    val downloadRepository = remember { com.clotube.app.data.DownloadRepository(context) }
    LaunchedEffect(episode.id) {
        Log.i("ClotubePlayer", "--> ClotubeVideoPlayer COMPOSED for episode=${episode.id} (${episode.displayTitle})")
    }
    val coroutineScope = rememberCoroutineScope()
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val effectiveStartPositionMs = if (startPositionMs > 0L) startPositionMs else initialPositionMs
    val configIsLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val resolvedIsFullscreen = isFullscreen ?: configIsLandscape

    fun isScreenVisible(): Boolean {
        return lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }

    var isLoading by remember { mutableStateOf(false) }
    var isSurfaceReady by remember { mutableStateOf(false) }
    var isPlayerDisposed by remember { mutableStateOf(false) }
    var loadedEpisodeId by remember { mutableStateOf<String?>(null) }
    var activeLoadedEpisodeId by remember { mutableStateOf("") }
    var triggeredEpisodeId by remember { mutableStateOf<String?>(null) }
    var savedOnExitEpisodeId by remember { mutableStateOf<String?>(null) }

    var hasTriggeredNextForEpisode by remember(episode.id) { mutableStateOf(false) }
    var showFloatingNext by remember(episode.id) { mutableStateOf(false) }
    var isFloatingNextDismissed by remember(episode.id) { mutableStateOf(false) }
    var countdownJob by remember(episode.id) { mutableStateOf<Job?>(null) }
    var streamLoadJob by remember { mutableStateOf<Job?>(null) }

    val currentEpisodeState by rememberUpdatedState(episode)
    val currentNextEpisodeState by rememberUpdatedState(nextEpisode)
    val currentOnNextEpisodeState by rememberUpdatedState(onNextEpisode)
    val currentOnPreviousEpisodeState by rememberUpdatedState(onPreviousEpisode)

    val resolvedSeriesId = remember(seriesId, episode.id) {
        seriesId?.trim()?.ifBlank { null }
            ?: viewModel.getSeriesIdForEpisode(episode.id, episode.seriesTitle)
            ?: viewModel.getDefaultSeriesId()
            ?: ""
    }
    val currentResolvedSeriesId by rememberUpdatedState(resolvedSeriesId)

    // Reuse a single LibVLC and MediaPlayer across episode transitions so the landscape Surface
    // is never torn down or raced with asynchronous native .release() calls.
    val libVLCInstance = remember {
        LibVLC(
            context.applicationContext,
            arrayListOf(
                "--aout=audiotrack",
                "--audio-time-stretch",
                "--network-caching=1500",
                "--file-caching=1500",
                "--live-caching=1500",
                "--no-sub-autodetect-file",
                "--no-drop-late-frames",
                "--no-skip-frames",
                "--rtsp-tcp"
            )
        )
    }

    val mediaPlayer = remember(libVLCInstance) {
        MediaPlayer(libVLCInstance)
    }

    LaunchedEffect(mediaPlayer) {
        viewModel.registerActivePlayer(mediaPlayer)
        onPlayerCreated?.invoke(mediaPlayer)
    }

    val player = mediaPlayer
    val libVLC = libVLCInstance

    val audioFocusManager = remember {
        ClotubeAudioFocusManager(
            context = context,
            onPausePlayback = {
                val isCurrentlyPlaying = player.safeCall(false) { isPlaying }
                if (isCurrentlyPlaying) {
                    player.safeCall(Unit) { pause() }
                }
            },
            onResumePlayback = {
                val isCurrentlyPlaying = player.safeCall(false) { isPlaying }
                if (!isCurrentlyPlaying && !isLoading) {
                    player.safeCall(Unit) { play() }
                }
            }
        )
    }

    var activeStreamUrl by remember(episode.id) { mutableStateOf("") }
    var ensureListenerAttachedCallback by remember { mutableStateOf<(() -> Unit)?>(null) }
    var resetUiForEpisodeCallback by remember { mutableStateOf<((Long, Long) -> Unit)?>(null) }

    suspend fun loadAndPlayStream(
        targetEpisode: Episode,
        streamUrl: String,
        startPositionMs: Long = 0L,
        forceRefreshToken: Boolean = false
    ) {
        isLoading = true
        try {
            withContext(Dispatchers.IO) {
                val isLocalFile = streamUrl.startsWith("file:", ignoreCase = true)
                if (!isLocalFile) {
                    if (forceRefreshToken) {
                        viewModel.getFreshGoogleDriveAccessToken(forceRefresh = true)
                    } else {
                        val existingToken = viewModel.uiState.value.accessToken
                        if (existingToken.isNullOrBlank()) {
                            viewModel.getFreshGoogleDriveAccessToken(forceRefresh = false)
                        }
                    }
                }

                val totalDuration = targetEpisode.durationMs
                val safeStartMs = if (totalDuration > 0L && startPositionMs >= totalDuration - 5_000L) {
                    0L
                } else {
                    startPositionMs.coerceAtLeast(0L)
                }
                val startSec = (safeStartMs / 1000L).coerceAtLeast(0L)

                Log.i("ClotubePlayer", "--> loadAndPlayStream creating LibVLC Media: ep=${targetEpisode.id}, streamUrl=$streamUrl, startPositionMs=$startPositionMs, startSec=$startSec")
                val media = Media(libVLCInstance, Uri.parse(streamUrl)).apply {
                    if (isLocalFile) {
                        addOption(":file-caching=1500")
                        addOption(":clock-jitter=0")
                        addOption(":clock-synchro=0")
                    } else {
                        addOption(":network-caching=2000")
                        addOption(":file-caching=2000")
                        addOption(":http-reconnect")
                        addOption(":clock-jitter=0")
                        addOption(":clock-synchro=0")
                    }
                    applyClotubeMediaOptions(startSec)
                    val subScale = PlaybackTrackPreferences.getTrackPreferences(context).subtitleScalePercent
                    addOption(":sub-text-scale=$subScale")
                    if (startSec > 0L) {
                        addOption(":start-time=$startSec")
                    }
                    setHWDecoderEnabled(true, true)
                }
                try {
                    withContext(Dispatchers.Main) {
                        if (!isActive || isPlayerDisposed || currentEpisodeState.id != targetEpisode.id) {
                            return@withContext
                        }
                        ensureListenerAttachedCallback?.invoke()
                        mediaPlayer.safeCall(Unit) { stop() }
                        mediaPlayer.safeCall(Unit) { this.media = media }
                        activeLoadedEpisodeId = targetEpisode.id
                        if (isScreenVisible()) {
                            Log.i("ClotubePlayer", "--> Calling mediaPlayer.play() for ep=${targetEpisode.id}, startSec=$startSec, isLocal=$isLocalFile")
                            audioFocusManager.requestAudioFocus()
                            mediaPlayer.safeCall(Unit) { play() }
                            Log.i("ClotubePlayer", "--> MediaPlayer.play() invoked (offline=$isLocalFile)")
                        } else {
                            mediaPlayer.safeCall(Unit) { pause() }
                        }
                    }
                } finally {
                    try {
                        media.release()
                    } catch (_: Throwable) {}
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("ClotubePlayer", "Playback launch error: ${e.message}", e)
        } finally {
            if (currentEpisodeState.id == targetEpisode.id) {
                isLoading = false
            }
        }
    }

    fun saveEpisodeProgressIfNeeded(targetEpisode: Episode, seriesIdForSave: String) {
        if (hasTriggeredNextForEpisode ||
            triggeredEpisodeId == targetEpisode.id ||
            savedOnExitEpisodeId == targetEpisode.id ||
            activeLoadedEpisodeId != targetEpisode.id
        ) {
            return
        }
        savedOnExitEpisodeId = targetEpisode.id
        try {
            val current = mediaPlayer.safeCall(0L) { time }
            val total = mediaPlayer.safeCall(0L) { length }
            if (total > 0L && current >= 3000L) {
                val isNearEnd = current >= (total * 0.95f) || (total - current <= 15_000L)
                if (isNearEnd) {
                    val next = currentNextEpisodeState ?: viewModel.getNextEpisode(seriesIdForSave, targetEpisode.id)
                    viewModel.completeEpisode(
                        episode = targetEpisode,
                        seriesId = seriesIdForSave,
                        totalDurationMs = total,
                        nextEpisode = next
                    )
                } else {
                    viewModel.savePlaybackPositionImmediate(
                        fileId = targetEpisode.id,
                        positionMs = current,
                        durationMs = total,
                        title = targetEpisode.displayTitle,
                        seriesTitle = targetEpisode.seriesTitle.ifBlank { null },
                        seasonNumber = targetEpisode.seasonNumber,
                        episodeNumber = targetEpisode.episodeNumber,
                        isSeries = true,
                        seriesId = seriesIdForSave,
                        thumbnailUrl = targetEpisode.thumbnailUrl.ifBlank { null }
                    )
                }
            }
        } catch (_: Throwable) {}
    }

    fun triggerNextEpisodeSafely() {
        val finishedEpisode = currentEpisodeState
        if (hasTriggeredNextForEpisode || triggeredEpisodeId == finishedEpisode.id) return
        hasTriggeredNextForEpisode = true
        triggeredEpisodeId = finishedEpisode.id
        activeLoadedEpisodeId = ""
        countdownJob?.cancel()
        countdownJob = null
        showFloatingNext = false
        isFloatingNextDismissed = true
        streamLoadJob?.cancel()
        streamLoadJob = null

        // 1. Immediately detach listener and stop current player so EndReached or TimeChanged
        // cannot fire a second time or bleed old timestamps into the next episode!
        val finalDuration = mediaPlayer.safeCall(0L) { length }
            .coerceAtLeast(finishedEpisode.durationMs)
            .coerceAtLeast(1000L)
        mediaPlayer.safeCall(Unit) { setEventListener(null) }
        mediaPlayer.safeCall(Unit) { stop() }

        val upcomingEpisode = currentNextEpisodeState
            ?: viewModel.getNextEpisode(currentResolvedSeriesId, finishedEpisode.id)

        resetUiForEpisodeCallback?.invoke(0L, upcomingEpisode?.durationMs ?: 0L)

        // 2. Explicitly mark ONLY the finishedEpisode as completed, and set the nextEpisode resume pointer to 0L
        viewModel.viewModelScope.launch(Dispatchers.IO + NonCancellable) {
            viewModel.playbackHistoryManager.completeEpisodeAndAdvance(
                seriesId = currentResolvedSeriesId,
                seriesTitle = finishedEpisode.seriesTitle,
                completedEpisodeId = finishedEpisode.id,
                seasonNumber = finishedEpisode.seasonNumber,
                episodeNumber = finishedEpisode.episodeNumber,
                durationMs = finalDuration,
                nextEpisodeId = upcomingEpisode?.id,
                nextEpisodeTitle = upcomingEpisode?.displayTitle,
                nextSeasonNumber = upcomingEpisode?.seasonNumber,
                nextEpisodeNumber = upcomingEpisode?.episodeNumber,
                nextThumbnailUrl = upcomingEpisode?.thumbnailUrl
            )
            com.clotube.app.data.DriveSyncWorker.enqueue(context.applicationContext)
        }

        // 3. Advance UI to nextEpisode with explicit startPositionMs = 0L
        if (upcomingEpisode != null) {
            currentOnNextEpisodeState?.invoke()
        }
    }

    fun switchEpisodeFromControls(isNext: Boolean) {
        val outgoingEpisode = currentEpisodeState
        val current = mediaPlayer.safeCall(0L) { time }
        val total = mediaPlayer.safeCall(0L) { length }
        val isNearEnd = isNext && total > 0L && (current >= (total * 0.95f) || (total - current <= 15_000L))
        if (isNearEnd) {
            triggerNextEpisodeSafely()
            return
        }

        countdownJob?.cancel()
        countdownJob = null
        showFloatingNext = false
        streamLoadJob?.cancel()
        streamLoadJob = null

        saveEpisodeProgressIfNeeded(outgoingEpisode, currentResolvedSeriesId)
        activeLoadedEpisodeId = ""
        mediaPlayer.safeCall(Unit) { setEventListener(null) }
        mediaPlayer.safeCall(Unit) { stop() }

        val targetDuration = if (isNext) currentNextEpisodeState?.durationMs ?: 0L else 0L
        resetUiForEpisodeCallback?.invoke(0L, targetDuration)

        if (isNext) {
            currentOnNextEpisodeState?.invoke()
        } else {
            currentOnPreviousEpisodeState?.invoke()
        }
    }

    // Session-level LibVLC & MediaPlayer release ONLY when leaving ClotubeVideoPlayer entirely
    DisposableEffect(mediaPlayer) {
        audioFocusManager.requestAudioFocus()
        isPlayerDisposed = false
        onDispose {
            isPlayerDisposed = true
            streamLoadJob?.cancel()
            streamLoadJob = null
            countdownJob?.cancel()
            countdownJob = null

            // Abandon audio focus and silence callbacks FIRST
            try {
                audioFocusManager.abandonFocus()
            } catch (_: Throwable) {}

            viewModel.unregisterActivePlayer(mediaPlayer)
            saveEpisodeProgressIfNeeded(currentEpisodeState, currentResolvedSeriesId)
            loadedEpisodeId = null
            activeLoadedEpisodeId = ""

            val playerToRelease = player
            val vlcToRelease = libVLC

            // Synchronous Main-thread teardown before background native release
            playerToRelease.safeCall(Unit) { setEventListener(null) }
            playerToRelease.safeCall(Unit) { stop() }
            playerToRelease.safeCall(Unit) { detachViews() }

            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                try {
                    if (!playerToRelease.isReleased) {
                        playerToRelease.release()
                    }
                } catch (_: Throwable) {}
                try {
                    if (!vlcToRelease.isReleased) {
                        vlcToRelease.release()
                    }
                } catch (_: Throwable) {}
            }
        }
    }

    // Per-episode disposal ONLY handles progress saving (never tears down LibVLC or orientation)
    DisposableEffect(episode.id) {
        onDispose {
            saveEpisodeProgressIfNeeded(episode, resolvedSeriesId)
            if (!isPlayerDisposed) {
                activeLoadedEpisodeId = ""
                mediaPlayer.safeCall(Unit) { setEventListener(null) }
                mediaPlayer.safeCall(Unit) { stop() }
            }
        }
    }

    var computedInitialPositionMs by remember(episode.id) { mutableLongStateOf(effectiveStartPositionMs) }

    // Initial launch & episode switch with progress recovery (do not deadlock indefinitely on isSurfaceReady)
    LaunchedEffect(episode.id) {
        Log.i("ClotubePlayer", "--> LaunchedEffect triggered: ep=${episode.id}, isSurfaceReady=$isSurfaceReady, loadedId=$loadedEpisodeId")
        if (!isSurfaceReady) {
            withTimeoutOrNull(400L) {
                snapshotFlow { isSurfaceReady }.first { it }
            }
            Log.i("ClotubePlayer", "--> LaunchedEffect surface wait completed: ep=${episode.id}, isSurfaceReady=$isSurfaceReady")
        }
        if (loadedEpisodeId == episode.id && (isLoading || mediaPlayer.safeCall(false) { isPlaying })) return@LaunchedEffect
        loadedEpisodeId = episode.id

        // 1. Reset per-episode playback states
        hasTriggeredNextForEpisode = false
        if (triggeredEpisodeId == episode.id) {
            triggeredEpisodeId = null
        }
        if (savedOnExitEpisodeId == episode.id) {
            savedOnExitEpisodeId = null
        }
        showFloatingNext = false
        isFloatingNextDismissed = false
        isLoading = true
        activeLoadedEpisodeId = ""
        resetUiForEpisodeCallback?.invoke(effectiveStartPositionMs, episode.durationMs)

        // 2. Stop previous media cleanly on the existing MediaPlayer without detaching the landscape Surface!
        mediaPlayer.safeCall(Unit) { setEventListener(null) }
        mediaPlayer.safeCall(Unit) { stop() }

        // 3. Resolve playback source (offline-first check) and start position
        Log.i("ClotubePlayer", "--> Resolving playback source for ${episode.id} (${episode.displayTitle})")
        val (localFile, resumePos) = withContext(Dispatchers.IO) {
            val offlineFile = downloadRepository.resolveVerifiedOfflineFile(episode.id)
            val savedPos = if (forceExplicitStartPosition) {
                effectiveStartPositionMs
            } else if (effectiveStartPositionMs > 0L) {
                effectiveStartPositionMs
            } else {
                viewModel.playbackHistoryManager.getResumePosition(episode.id)
            }
            Pair(offlineFile, savedPos)
        }

        val streamUrl = if (localFile != null) {
            Log.i("ClotubePlayer", "--> Playing OFFLINE file: ${localFile.absolutePath} (${localFile.length()} bytes)")
            Uri.fromFile(localFile).toString()
        } else {
            val onlineUrl = com.clotube.app.media.DriveStreamEngine.getStreamUrl(episode.id)
            Log.i("ClotubePlayer", "--> Playing ONLINE proxy stream: $onlineUrl | Resume:${resumePos}ms")
            onlineUrl
        }
        if (streamUrl.isBlank()) {
            loadedEpisodeId = null
            isLoading = false
            Toast.makeText(context, "Stream link resolution failed", Toast.LENGTH_SHORT).show()
            return@LaunchedEffect
        }
        activeStreamUrl = streamUrl

        computedInitialPositionMs = resumePos
        resetUiForEpisodeCallback?.invoke(resumePos, episode.durationMs)
        try {
            loadAndPlayStream(
                targetEpisode = episode,
                streamUrl = streamUrl,
                startPositionMs = resumePos
            )
        } catch (ce: kotlinx.coroutines.CancellationException) {
            if (activeLoadedEpisodeId != episode.id) {
                loadedEpisodeId = null
            }
            throw ce
        } catch (e: Exception) {
            Log.e("ClotubePlayer", "Failed to load media: ${e.message}", e)
            isLoading = false
        }
    }

    // Periodic progress saving loop (guarded against episode transitions)
    LaunchedEffect(episode.id, mediaPlayer) {
        while (isActive) {
            delay(4000L)
            if (hasTriggeredNextForEpisode || activeLoadedEpisodeId != episode.id) continue
            val isPlaying = mediaPlayer.safeCall(false) { isPlaying }
            if (!isPlaying) continue
            val current = mediaPlayer.safeCall(0L) { time }
            val total = mediaPlayer.safeCall(0L) { length }
            if (hasTriggeredNextForEpisode || activeLoadedEpisodeId != episode.id) continue
            if (total > 0L && current >= 3000L) {
                viewModel.playbackHistoryManager.saveProgress(
                    fileId = episode.id,
                    title = episode.displayTitle,
                    seriesTitle = episode.seriesTitle.ifBlank { null },
                    seasonNumber = episode.seasonNumber,
                    episodeNumber = episode.episodeNumber,
                    isSeries = true,
                    seriesId = resolvedSeriesId,
                    positionMs = current,
                    durationMs = total,
                    thumbnailUrl = episode.thumbnailUrl.ifBlank { null }
                )
            }
        }
    }

    val sNum = episode.seasonNumber.toString().padStart(2, '0')
    val eNum = episode.episodeNumber.toString().padStart(2, '0')
    val formattedEpisodeTitle = "S${sNum}:E${eNum} • ${episode.displayTitle}"

    ClotubeVideoPlayer(
        mediaPlayer = mediaPlayer,
        mediaId = episode.id,
        title = formattedEpisodeTitle,
        thumbnailUrl = episode.thumbnailUrl,
        fallbackDurationMs = episode.durationMs,
        initialPositionMs = computedInitialPositionMs,
        startPositionMs = computedInitialPositionMs,
        activeStreamUrl = activeStreamUrl,
        tokenRefreshProvider = viewModel.tokenRefreshProvider,
        modifier = modifier,
        isInitiallyFullscreen = resolvedIsFullscreen,
        isFullscreen = resolvedIsFullscreen,
        audioFocusManager = audioFocusManager,
        onPreviousEpisode = currentOnPreviousEpisodeState?.let {
            { switchEpisodeFromControls(isNext = false) }
        },
        onNextEpisode = currentOnNextEpisodeState?.let {
            { switchEpisodeFromControls(isNext = true) }
        },
        nextEpisode = nextEpisode,
        onPlayNextEpisode = { _ ->
            triggerNextEpisodeSafely()
        },
        onFullscreenChanged = onFullscreenChanged,
        onReloadMedia = { reloadStartMs ->
            val targetEp = currentEpisodeState
            streamLoadJob?.cancel()
            streamLoadJob = coroutineScope.launch {
                val url = withContext(Dispatchers.IO) {
                    val offline = downloadRepository.resolveVerifiedOfflineFile(targetEp.id)
                    if (offline != null) {
                        Log.i("ClotubePlayer", "--> Reloading OFFLINE file: ${offline.absolutePath}")
                        Uri.fromFile(offline).toString()
                    } else {
                        val onlineUrl = activeStreamUrl.ifBlank { viewModel.getStreamUrlForEpisode(targetEp.id) }
                        Log.i("ClotubePlayer", "--> Reloading ONLINE stream: $onlineUrl")
                        onlineUrl
                    }
                }
                if (url.isNotBlank()) {
                    loadAndPlayStream(
                        targetEpisode = targetEp,
                        streamUrl = url,
                        startPositionMs = reloadStartMs,
                        forceRefreshToken = false
                    )
                }
            }
        },
        onPlaybackEnded = {
            triggerNextEpisodeSafely()
        },
        onSurfaceReady = {
            if (!isSurfaceReady) {
                isSurfaceReady = true
            }
        },
        onBindListenerAndReset = { ensureAttached, resetUi ->
            ensureListenerAttachedCallback = ensureAttached
            resetUiForEpisodeCallback = resetUi
        },
        onToggleFullscreen = onToggleFullscreen,
        onNavigateBack = {
            saveEpisodeProgressIfNeeded(currentEpisodeState, currentResolvedSeriesId)
            onClosePlayer()
        }
    )
}

@Composable
fun ClotubeVideoPlayer(
    mediaPlayer: MediaPlayer,
    mediaId: String = "",
    title: String,
    thumbnailUrl: String? = null,
    fallbackDurationMs: Long = 0L,
    initialPositionMs: Long = 0L,
    startPositionMs: Long = initialPositionMs,
    activeStreamUrl: String = "",
    tokenRefreshProvider: TokenRefreshProvider? = null,
    modifier: Modifier = Modifier,
    isInitiallyFullscreen: Boolean = false,
    isFullscreen: Boolean = isInitiallyFullscreen,
    audioFocusManager: ClotubeAudioFocusManager? = null,
    onPreviousEpisode: (() -> Unit)? = null,
    onNextEpisode: (() -> Unit)? = null,
    nextEpisode: Episode? = null,
    onPlayNextEpisode: ((Episode) -> Unit)? = null,
    nextEpisodeTitle: String? = null,
    onFullscreenChanged: ((Boolean) -> Unit)? = null,
    onIsPlayingChanged: ((Boolean) -> Unit)? = null,
    onPlaybackEnded: (() -> Unit)? = null,
    onPlaybackTimeUpdated: ((posMs: Long, durMs: Long) -> Unit)? = null,
    onPlaybackPauseOrStop: ((currentPosMs: Long, currentDurMs: Long, lastPosMs: Long, lastDurMs: Long) -> Unit)? = null,
    onPlaybackEndedWithMetrics: ((lastPosMs: Long, lastDurMs: Long) -> Unit)? = null,
    onReloadMedia: ((startPositionMs: Long) -> Unit)? = null,
    onPlayerCreated: ((MediaPlayer) -> Unit)? = null,
    onSurfaceReady: (() -> Unit)? = null,
    onToggleFullscreen: (() -> Unit)? = null,
    onNavigateBack: () -> Unit,
    onBindListenerAndReset: ((ensureAttached: () -> Unit, resetUi: (Long, Long) -> Unit) -> Unit)? = null
) {
    val context = LocalContext.current
    val downloadRepository = remember { com.clotube.app.data.DownloadRepository(context) }
    LaunchedEffect(mediaPlayer) {
        onPlayerCreated?.invoke(mediaPlayer)
    }
    val effectiveTokenRefreshProvider = remember(tokenRefreshProvider, context) {
        tokenRefreshProvider ?: TokenRefreshProvider(context.applicationContext)
    }
    val view = LocalView.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    var isPlayerDisposed by remember(mediaPlayer) { mutableStateOf(false) }

    val bluetoothAudioKeepAlive = remember {
        BluetoothAudioKeepAlive(coroutineScope)
    }

    DisposableEffect(bluetoothAudioKeepAlive) {
        bluetoothAudioKeepAlive.start()
        onDispose {
            bluetoothAudioKeepAlive.release()
        }
    }

    var sessionManagerRef by remember { mutableStateOf<ClotubeMediaSessionManager?>(null) }

    val effectiveAudioFocusManager = audioFocusManager ?: remember(context) {
        ClotubeAudioFocusManager(
            context = context,
            onPausePlayback = {
                bluetoothAudioKeepAlive.stop()
                val isCurrentlyPlaying = mediaPlayer.safeCall(false) { isPlaying }
                if (isCurrentlyPlaying) {
                    mediaPlayer.safeCall(Unit) { pause() }
                    val currentTime = mediaPlayer.safeCall(0L) { time }
                    sessionManagerRef?.updatePlaybackState(isPlaying = false, currentPositionMs = currentTime)
                }
            },
            onResumePlayback = {
                // Only resume if app is still foregrounded and visible on screen
                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    val isCurrentlyPlaying = mediaPlayer.safeCall(false) { isPlaying }
                    if (!isCurrentlyPlaying) {
                        bluetoothAudioKeepAlive.start()
                        mediaPlayer.safeCall(Unit) { play() }
                        val currentTime = mediaPlayer.safeCall(0L) { time }
                        sessionManagerRef?.updatePlaybackState(isPlaying = true, currentPositionMs = currentTime)
                    }
                }
            }
        )
    }

    DisposableEffect(effectiveAudioFocusManager, mediaPlayer, bluetoothAudioKeepAlive, lifecycleOwner) {
        effectiveAudioFocusManager.setPlaybackCallbacks(
            onPause = {
                bluetoothAudioKeepAlive.stop()
                val isCurrentlyPlaying = mediaPlayer.safeCall(false) { isPlaying }
                if (isCurrentlyPlaying) {
                    mediaPlayer.safeCall(Unit) { pause() }
                    val currentTime = mediaPlayer.safeCall(0L) { time }
                    sessionManagerRef?.updatePlaybackState(isPlaying = false, currentPositionMs = currentTime)
                }
            },
            onResume = {
                // Only resume if app is still foregrounded and visible on screen
                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    val isCurrentlyPlaying = mediaPlayer.safeCall(false) { isPlaying }
                    if (!isCurrentlyPlaying) {
                        bluetoothAudioKeepAlive.start()
                        mediaPlayer.safeCall(Unit) { play() }
                        val currentTime = mediaPlayer.safeCall(0L) { time }
                        sessionManagerRef?.updatePlaybackState(isPlaying = true, currentPositionMs = currentTime)
                    }
                }
            }
        )
        onDispose {}
    }

    fun requestPlaybackAudioFocus(): Boolean {
        return effectiveAudioFocusManager.requestAudioFocus()
    }

    fun abandonPlaybackAudioFocus() {
        effectiveAudioFocusManager.abandonAudioFocus()
    }

    DisposableEffect(effectiveAudioFocusManager) {
        onDispose {
            effectiveAudioFocusManager.cancelPendingResume()
            abandonPlaybackAudioFocus()
        }
    }

    val currentMediaId by rememberUpdatedState(mediaId)
    val currentFallbackDurationMs by rememberUpdatedState(fallbackDurationMs)
    val currentOnNextEpisode by rememberUpdatedState(onNextEpisode)
    val currentOnPreviousEpisode by rememberUpdatedState(onPreviousEpisode)
    val currentOnPlaybackEnded by rememberUpdatedState(onPlaybackEnded)
    val currentOnPlaybackTimeUpdated by rememberUpdatedState(onPlaybackTimeUpdated)
    val currentOnPlaybackPauseOrStop by rememberUpdatedState(onPlaybackPauseOrStop)
    val currentOnPlaybackEndedWithMetrics by rememberUpdatedState(onPlaybackEndedWithMetrics)
    val currentOnReloadMedia by rememberUpdatedState(onReloadMedia)
    val currentOnSurfaceReady by rememberUpdatedState(onSurfaceReady)
    val currentOnIsPlayingChanged by rememberUpdatedState(onIsPlayingChanged)

    var userIntendedToPlay by remember(mediaPlayer) { mutableStateOf(true) }
    var queueDebouncedSeekRef by remember { mutableStateOf<((Long) -> Unit)?>(null) }
    var handlePlayPauseToggleRef by remember { mutableStateOf<(() -> Unit)?>(null) }

    val sessionManager = remember(mediaPlayer) {
        ClotubeMediaSessionManager(
            context = context,
            actionPlayPauseToggle = {
                handlePlayPauseToggleRef?.invoke() ?: run {
                    mediaPlayer.let { player ->
                        if (player.safeCall(false) { isPlaying }) {
                            userIntendedToPlay = false
                            player.safeCall(Unit) { pause() }
                        } else {
                            userIntendedToPlay = true
                            requestPlaybackAudioFocus()
                            player.safeCall(Unit) { play() }
                        }
                    }
                }
            },
            actionPlay = {
                mediaPlayer.let { player ->
                    userIntendedToPlay = true
                    if (!player.safeCall(false) { isPlaying }) {
                        requestPlaybackAudioFocus()
                        player.safeCall(Unit) { play() }
                    }
                }
            },
            actionPause = {
                mediaPlayer.let { player ->
                    userIntendedToPlay = false
                    if (player.safeCall(false) { isPlaying }) {
                        player.safeCall(Unit) { pause() }
                    }
                }
            },
            actionNext = { currentOnNextEpisode?.invoke() },
            actionPrevious = { currentOnPreviousEpisode?.invoke() },
            actionFastForward = {
                queueDebouncedSeekRef?.invoke(10_000L) ?: run {
                    mediaPlayer.let { player ->
                        val maxLen = player.safeCall(0L) { length }.let { if (it > 0L) it else Long.MAX_VALUE }
                        val cur = player.safeCall(0L) { time }
                        player.safeCall(Unit) { time = (cur + 10_000L).coerceAtMost(maxLen) }
                    }
                }
            },
            actionRewind = {
                queueDebouncedSeekRef?.invoke(-10_000L) ?: run {
                    mediaPlayer.let { player ->
                        val cur = player.safeCall(0L) { time }
                        player.safeCall(Unit) { time = (cur - 10_000L).coerceAtLeast(0L) }
                    }
                }
            }
        )
    }

    DisposableEffect(sessionManager) {
        sessionManagerRef = sessionManager
        sessionManager.initialize()
        onDispose {
            if (sessionManagerRef == sessionManager) {
                sessionManagerRef = null
            }
            sessionManager.release()
        }
    }

    fun isScreenVisible(): Boolean {
        return lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }

    var isAppForegrounded by remember {
        mutableStateOf(isScreenVisible())
    }

    var internalFullscreen by remember(isInitiallyFullscreen) { mutableStateOf(isInitiallyFullscreen) }
    LaunchedEffect(isFullscreen) {
        internalFullscreen = isFullscreen
    }
    val currentFullscreen = if (onFullscreenChanged != null) isFullscreen else internalFullscreen
    var areControlsVisible by remember { mutableStateOf(true) }
    var isPlaying by remember(mediaPlayer) { mutableStateOf(mediaPlayer.safeCall(false) { isPlaying }) }
    var isBuffering by remember(mediaPlayer) { mutableStateOf(true) }
    var isSeeking by remember(mediaPlayer) { mutableStateOf(false) }
    var accumulatedSeekTargetMs by remember(mediaPlayer) { mutableLongStateOf(-1L) }
    var seekDebounceJob by remember { mutableStateOf<Job?>(null) }
    var seekWatchdogJob by remember { mutableStateOf<Job?>(null) }
    var hasEnded by remember(mediaPlayer) { mutableStateOf(false) }
    var isFirstFrameRendered by remember(mediaPlayer) { mutableStateOf(false) }
    var vlcVideoLayoutRef by remember { mutableStateOf<VLCVideoLayout?>(null) }
    var isViewsAttached by remember { mutableStateOf(false) }
    var autoHideJob by remember { mutableStateOf<Job?>(null) }

    val effectiveStartPositionMs = if (startPositionMs > 0L) startPositionMs else initialPositionMs
    var lastObservedMediaId by remember(mediaPlayer) { mutableStateOf(mediaId) }
    val isTransitioningToNewMedia = (lastObservedMediaId != mediaId)

    // Dynamic Network Handover, 8s Buffer Underrun Stall Watchdog & State
    var lastValidPositionMs by remember(mediaPlayer) {
        val curTime = mediaPlayer.safeCall(0L) { time }
        mutableLongStateOf(if (curTime > 0L) curTime else effectiveStartPositionMs)
    }
    var currentPositionMs by remember(mediaPlayer) {
        val curTime = mediaPlayer.safeCall(0L) { time }
        mutableLongStateOf(if (curTime > 0L) curTime else effectiveStartPositionMs)
    }
    var durationMs by remember(mediaPlayer) {
        val len = mediaPlayer.safeCall(0L) { length }
        mutableLongStateOf(if (len > 0L) len else fallbackDurationMs)
    }
    var lastValidDurationMs by remember(mediaPlayer) {
        val len = mediaPlayer.safeCall(0L) { length }
        mutableLongStateOf(maxOf(len, fallbackDurationMs).coerceAtLeast(0L))
    }
    var isPlaybackEnded by remember(mediaPlayer) { mutableStateOf(false) }
    var hasStartedOnce by remember(mediaPlayer) { mutableStateOf(false) }
    var isReconnecting by remember { mutableStateOf(false) }
    var pendingReloadOnReconnect by remember { mutableStateOf(false) }
    var stallWatchdogJob by remember { mutableStateOf<Job?>(null) }
    var stallRetryCount by remember(mediaPlayer) { mutableIntStateOf(0) }

    var currentActiveStreamUrl by remember(mediaPlayer) {
        mutableStateOf(activeStreamUrl)
    }
    var currentAccessToken by remember(mediaPlayer) { mutableStateOf("") }
    var lastTokenRefreshTimeMs by remember(mediaPlayer) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    var proactiveTokenRotationJob by remember(mediaPlayer) {
        mutableStateOf<Job?>(null)
    }

    var userSelectedAudioTrackId by remember(mediaPlayer) { mutableStateOf<Int?>(null) }
    var userSelectedSpuTrackId by remember(mediaPlayer) { mutableStateOf<Int?>(null) }
    var currentSpuTrackId by remember(mediaPlayer) { mutableIntStateOf(-1) }
    var currentAudioTrackId by remember(mediaPlayer) { mutableIntStateOf(-1) }

    // Update cached tracks safely when playing starts
    LaunchedEffect(mediaId, isBuffering) {
        if (!isBuffering && !mediaPlayer.isReleased) {
            currentSpuTrackId = mediaPlayer.safeSpuTrack
            currentAudioTrackId = mediaPlayer.safeAudioTrack
        }
    }

    var userSelectedPlaybackSpeed by remember(mediaPlayer) { mutableFloatStateOf(mediaPlayer.safeCall(1.0f) { rate }.takeIf { it > 0f } ?: 1.0f) }
    var currentSpeed by remember(mediaPlayer) { mutableFloatStateOf(mediaPlayer.safeCall(1.0f) { rate }.takeIf { it > 0f } ?: 1.0f) }
    var pendingTrackRestore by remember(mediaPlayer) { mutableStateOf(false) }
    var hasAppliedStickySubtitles by remember(mediaId) { mutableStateOf(false) }
    var userManuallySelectedSubtitles by remember(mediaId) { mutableStateOf(false) }
    var hasAppliedStickyAudio by remember(mediaId) { mutableStateOf(false) }
    var userManuallySelectedAudio by remember(mediaId) { mutableStateOf(false) }
    var trackDiscoveryGeneration by remember(mediaId) { mutableIntStateOf(0) }

    // Dedicated Reactive Restoration on Next Episode / ESAdded for Subtitles
    LaunchedEffect(mediaId, trackDiscoveryGeneration) {
        if (userManuallySelectedSubtitles) return@LaunchedEffect
        val prefs = PlaybackTrackPreferences.getTrackPreferences(context)
        if (!prefs.subtitlesEnabled) {
            if (mediaPlayer.safeSpuTrack != -1) {
                mediaPlayer.safeSetSpuTrack(-1)
            }
            currentSpuTrackId = -1
            hasAppliedStickySubtitles = true
            return@LaunchedEffect
        }

        val maxAttempts = if (trackDiscoveryGeneration == 0) 15 else 1
        for (attempt in 0 until maxAttempts) {
            if (userManuallySelectedSubtitles || mediaPlayer.isReleased) return@LaunchedEffect
            val rawTracks = mediaPlayer.safeSpuTracks
                ?.filter { it.id != -1 }
                ?.map { it.id to (it.name ?: "Track ${it.id}") }
                .orEmpty()

            if (rawTracks.isNotEmpty()) {
                val targetTrackId = PlaybackTrackPreferences.findMatchingSubtitleTrackId(rawTracks, prefs)
                if (targetTrackId != null) {
                    if (mediaPlayer.safeSpuTrack != targetTrackId) {
                        mediaPlayer.safeSetSpuTrack(targetTrackId)
                    }
                    currentSpuTrackId = targetTrackId
                    hasAppliedStickySubtitles = true
                    Log.i("ClotubeTracks", "--> Restored sticky subtitle trackId=$targetTrackId for mediaId=$mediaId")
                }
                return@LaunchedEffect
            }
            if (attempt < maxAttempts - 1) {
                delay(350L)
            }
        }
    }

    // Dedicated Reactive Restoration on Next Episode / ESAdded for Audio
    LaunchedEffect(mediaId, trackDiscoveryGeneration) {
        if (userManuallySelectedAudio) return@LaunchedEffect
        val prefs = PlaybackTrackPreferences.getTrackPreferences(context)
        if (prefs.preferredAudioLang.isBlank() && prefs.preferredAudioLabel.isBlank()) return@LaunchedEffect

        val maxAttempts = if (trackDiscoveryGeneration == 0) 15 else 1
        for (attempt in 0 until maxAttempts) {
            if (userManuallySelectedAudio || mediaPlayer.isReleased) return@LaunchedEffect
            val rawTracks = mediaPlayer.safeAudioTracks
                ?.filter { it.id != -1 }
                ?.map { it.id to (it.name ?: "Track ${it.id}") }
                .orEmpty()

            if (rawTracks.isNotEmpty()) {
                val targetTrackId = PlaybackTrackPreferences.findMatchingAudioTrackId(rawTracks, prefs)
                if (targetTrackId != null) {
                    if (mediaPlayer.safeAudioTrack != targetTrackId) {
                        mediaPlayer.safeSetAudioTrack(targetTrackId)
                    }
                    currentAudioTrackId = targetTrackId
                    hasAppliedStickyAudio = true
                    Log.i("ClotubeTracks", "--> Restored sticky audio trackId=$targetTrackId for mediaId=$mediaId")
                }
                return@LaunchedEffect
            }
            if (attempt < maxAttempts - 1) {
                delay(350L)
            }
        }
    }

    fun restoreTracksIfNeeded(player: MediaPlayer) {
        if (pendingTrackRestore) {
            // Ensure LibVLC has parsed the elementary stream tables
            val availableAudio = player.safeAudioTracks
            if (!availableAudio.isNullOrEmpty()) {
                userSelectedAudioTrackId?.let { targetAudioId ->
                    if (availableAudio.any { it.id == targetAudioId } && player.safeAudioTrack != targetAudioId) {
                        player.safeSetAudioTrack(targetAudioId)
                        currentAudioTrackId = targetAudioId
                        Log.d("ClotubePlayer", "Restored user audio track: $targetAudioId")
                    }
                }

                userSelectedSpuTrackId?.let { targetSpuId ->
                    val availableSpu = player.safeSpuTracks
                    if (targetSpuId == -1 || availableSpu?.any { it.id == targetSpuId } == true) {
                        if (player.safeSpuTrack != targetSpuId) {
                            player.safeSetSpuTrack(targetSpuId)
                            currentSpuTrackId = targetSpuId
                            Log.d("ClotubePlayer", "Restored user subtitle track: $targetSpuId")
                        }
                    }
                }

                if (player.safeCall(1.0f) { rate } != userSelectedPlaybackSpeed) {
                    player.safeCall(Unit) { rate = userSelectedPlaybackSpeed }
                    currentSpeed = userSelectedPlaybackSpeed
                    Log.d("ClotubePlayer", "Restored user playback speed: ${userSelectedPlaybackSpeed}x")
                }

                pendingTrackRestore = false
            }
        }

        if (!hasAppliedStickySubtitles || !hasAppliedStickyAudio) {
            trackDiscoveryGeneration++
        }
    }

    // Fast initial in-memory access token priming without blocking launch
    LaunchedEffect(mediaId) {
        if (currentAccessToken.isBlank()) {
            val cached = withContext(Dispatchers.IO) {
                effectiveTokenRefreshProvider.getValidAccessToken(forceRefresh = false)
            }
            if (!cached.isNullOrBlank()) {
                currentAccessToken = cached
                lastTokenRefreshTimeMs = System.currentTimeMillis()
                if (currentActiveStreamUrl.isBlank()) {
                    currentActiveStreamUrl = effectiveTokenRefreshProvider.buildAuthenticatedStreamUrl(mediaId, cached)
                }
            }
        }
    }

    // Proactive 45-Minute Background Token Rotation
    LaunchedEffect(mediaId) {
        proactiveTokenRotationJob?.cancel()
        proactiveTokenRotationJob = launch {
            while (isActive) {
                delay(45 * 60 * 1000L) // 45 minutes
                Log.d("ClotubePlayer", "Proactive 45-minute token rotation triggered for $mediaId")
                val freshToken = effectiveTokenRefreshProvider.refreshAccessToken()
                if (!freshToken.isNullOrBlank()) {
                    currentAccessToken = freshToken
                    lastTokenRefreshTimeMs = System.currentTimeMillis()
                    val newUrl = effectiveTokenRefreshProvider.buildAuthenticatedStreamUrl(mediaId, freshToken)
                    currentActiveStreamUrl = newUrl
                    Log.i("ClotubePlayer", "Proactively rotated token and updated currentActiveStreamUrl at 45m mark")
                }
            }
        }
    }

    fun softReloadStream(forceTokenRefresh: Boolean = false) {
        if (isReconnecting) return
        isReconnecting = true
        isBuffering = true
        stallWatchdogJob?.cancel()
        stallWatchdogJob = null

        coroutineScope.launch {
            try {
                val now = System.currentTimeMillis()
                val elapsedSinceRefresh = now - lastTokenRefreshTimeMs
                val needsTokenRefresh = currentAccessToken.isBlank() || elapsedSinceRefresh > 50 * 60 * 1000L

                if (needsTokenRefresh) {
                    Log.d("ClotubePlayer", "Executing token refresh in softReloadStream (elapsed=${elapsedSinceRefresh}ms, force=$forceTokenRefresh)")
                    val freshToken = withContext(Dispatchers.IO) {
                        if (forceTokenRefresh || elapsedSinceRefresh > 50 * 60 * 1000L) {
                            effectiveTokenRefreshProvider.refreshAccessToken()
                        } else {
                            effectiveTokenRefreshProvider.getValidAccessToken(forceRefresh = false)
                        }
                    }
                    if (!freshToken.isNullOrBlank()) {
                        currentAccessToken = freshToken
                        lastTokenRefreshTimeMs = System.currentTimeMillis()
                        val newUrl = effectiveTokenRefreshProvider.buildAuthenticatedStreamUrl(currentMediaId, freshToken)
                        currentActiveStreamUrl = newUrl
                        Log.i("ClotubePlayer", "Successfully refreshed token reactive in softReloadStream")
                    }
                }

                val resumeMs = lastValidPositionMs.coerceAtLeast(0L)
                val resumeSec = (resumeMs / 1000L).coerceAtLeast(0L)
                Log.d("ClotubePlayer", "softReloadStream() at resumeMs=$resumeMs, resumeSec=$resumeSec, userIntendedToPlay=$userIntendedToPlay")

                // Capture active tracks before any stream reload as fallback
                if (userSelectedAudioTrackId == null && mediaPlayer.safeAudioTrack != -1) {
                    userSelectedAudioTrackId = mediaPlayer.safeAudioTrack
                }
                if (userSelectedSpuTrackId == null && mediaPlayer.safeSpuTrack != -1) {
                    userSelectedSpuTrackId = mediaPlayer.safeSpuTrack
                }
                pendingTrackRestore = true

                val reloadCallback = currentOnReloadMedia
                if (reloadCallback != null) {
                    reloadCallback.invoke(resumeMs)
                    if (!userIntendedToPlay) {
                        mediaPlayer.safeCall(Unit) { pause() }
                    }
                    isReconnecting = false
                } else {
                    val downloadRepo = com.clotube.app.data.DownloadRepository(context)
                    val localFile = withContext(Dispatchers.IO) { downloadRepo.resolveVerifiedOfflineFile(currentMediaId) }
                    if (localFile != null && localFile.exists()) {
                        val nativeVlc = mediaPlayer.safeCall(null) { libVLC }
                        if (nativeVlc != null) {
                            mediaPlayer.safeCall(Unit) { stop() }
                            val media = Media(nativeVlc, Uri.fromFile(localFile)).apply {
                                addOption(":file-caching=1500")
                                addOption(":clock-jitter=0")
                                addOption(":clock-synchro=0")
                                if (resumeMs > 3000L) {
                                    addOption(":start-time=${resumeMs / 1000L}")
                                }
                                applyClotubeMediaOptions(resumeSec)
                                val subScale = PlaybackTrackPreferences.getTrackPreferences(context).subtitleScalePercent
                                addOption(":sub-text-scale=$subScale")
                                setHWDecoderEnabled(true, true)
                            }
                            try {
                                mediaPlayer.safeCall(Unit) { this.media = media }
                            } finally {
                                try { media.release() } catch (_: Throwable) {}
                            }

                            if (userIntendedToPlay && isScreenVisible()) {
                                requestPlaybackAudioFocus()
                                mediaPlayer.safeCall(Unit) { play() }
                            } else {
                                mediaPlayer.safeCall(Unit) { pause() }
                            }
                        }
                    } else {
                        val streamUrl = currentActiveStreamUrl.ifBlank {
                            activeStreamUrl.ifBlank {
                                mediaPlayer.safeCall("") { media?.uri?.toString().orEmpty() }
                            }
                        }
                        val nativeVlc = mediaPlayer.safeCall(null) { libVLC }
                        if (streamUrl.isNotBlank() && nativeVlc != null) {
                            mediaPlayer.safeCall(Unit) { stop() }
                            val media = Media(nativeVlc, Uri.parse(streamUrl)).apply {
                                addOption(":network-caching=2000")
                                addOption(":file-caching=2000")
                                addOption(":http-reconnect")
                                addOption(":clock-jitter=0")
                                addOption(":clock-synchro=0")
                                if (currentAccessToken.isNotBlank()) {
                                    addOption(":http-header=Authorization: Bearer $currentAccessToken")
                                }
                                if (resumeMs > 3000L) {
                                    addOption(":start-time=${resumeMs / 1000L}")
                                }
                                applyClotubeMediaOptions(resumeSec)
                                val subScale = PlaybackTrackPreferences.getTrackPreferences(context).subtitleScalePercent
                                addOption(":sub-text-scale=$subScale")
                                setHWDecoderEnabled(true, true)
                            }
                            try {
                                mediaPlayer.safeCall(Unit) { this.media = media }
                            } finally {
                                try { media.release() } catch (_: Throwable) {}
                            }

                            if (userIntendedToPlay && isScreenVisible()) {
                                requestPlaybackAudioFocus()
                                mediaPlayer.safeCall(Unit) { play() }
                            } else {
                                mediaPlayer.safeCall(Unit) { pause() }
                            }
                        }
                    }
                    isReconnecting = false
                }
            } catch (e: Exception) {
                Log.e("ClotubePlayer", "Error during softReloadStream: ${e.message}", e)
                isReconnecting = false
            }
        }
    }

    fun softReloadAtPosition(targetMs: Long) {
        lastValidPositionMs = targetMs.coerceAtLeast(0L)
        currentPositionMs = targetMs.coerceAtLeast(0L)
        softReloadStream(forceTokenRefresh = false)
    }

    val networkMonitor = remember {
        NetworkMonitor(
            context = context,
            hasRenderedFirstFrame = { isFirstFrameRendered }
        ) {
            Log.d("ClotubePlayer", "onNetworkHandover callback: pendingReload=$pendingReloadOnReconnect, userIntendedToPlay=$userIntendedToPlay, isEnded=$hasEnded")
            if (isFirstFrameRendered && (pendingReloadOnReconnect || (userIntendedToPlay && !hasEnded))) {
                pendingReloadOnReconnect = false
                softReloadStream(forceTokenRefresh = false)
            }
        }
    }

    // 1. LIFECYCLE CONTROLLER: Intercept backgrounding and stop playback leaks
    DisposableEffect(lifecycleOwner, mediaPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    isAppForegrounded = true
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isAppForegrounded = false
                    stallWatchdogJob?.cancel()
                    stallWatchdogJob = null
                    seekDebounceJob?.cancel()
                    seekDebounceJob = null
                    seekWatchdogJob?.cancel()
                    seekWatchdogJob = null
                    isBuffering = false
                    mediaPlayer.safeCall(Unit) {
                        if (isPlaying) pause()
                    }
                    val pauseTime = mediaPlayer.safeCall(0L) { time }
                    val pauseDur = mediaPlayer.safeCall(0L) { length }
                    if (pauseTime > 0L) lastValidPositionMs = pauseTime
                    if (pauseDur > 0L) {
                        durationMs = pauseDur
                        lastValidDurationMs = maxOf(lastValidDurationMs, pauseDur)
                    }
                    currentOnPlaybackPauseOrStop?.invoke(pauseTime, pauseDur, lastValidPositionMs, lastValidDurationMs)
                    isPlaying = false
                    bluetoothAudioKeepAlive.stop()
                }
                Lifecycle.Event.ON_STOP -> {
                    isAppForegrounded = false
                    stallWatchdogJob?.cancel()
                    stallWatchdogJob = null
                    seekDebounceJob?.cancel()
                    seekDebounceJob = null
                    seekWatchdogJob?.cancel()
                    seekWatchdogJob = null
                    isBuffering = false
                    val preStopTime = mediaPlayer.safeCall(0L) { time }
                    val preStopDur = mediaPlayer.safeCall(0L) { length }
                    mediaPlayer.safeCall(Unit) {
                        if (isPlaying) pause()
                    }
                    val stopTime = preStopTime.takeIf { it > 0L }
                        ?: mediaPlayer.safeCall(lastValidPositionMs) { time.coerceAtLeast(0L) }
                    if (stopTime > 0L) lastValidPositionMs = stopTime
                    if (preStopDur > 0L) {
                        durationMs = preStopDur
                        lastValidDurationMs = maxOf(lastValidDurationMs, preStopDur)
                    }
                    currentOnPlaybackPauseOrStop?.invoke(preStopTime, preStopDur, lastValidPositionMs, lastValidDurationMs)
                    isPlaying = false
                    sessionManager.updatePlaybackState(isPlaying = false, currentPositionMs = lastValidPositionMs)
                    effectiveAudioFocusManager.cancelPendingResume()
                    abandonPlaybackAudioFocus()
                    bluetoothAudioKeepAlive.stop()
                    if (isViewsAttached) {
                        mediaPlayer.safeCall(Unit) { detachViews() }
                        isViewsAttached = false
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    isAppForegrounded = true
                    bluetoothAudioKeepAlive.start()
                    val resumePlaying = mediaPlayer.safeCall(false) { isPlaying }
                    val resumeTime = mediaPlayer.safeCall(0L) { time }
                    sessionManager.updatePlaybackState(isPlaying = resumePlaying, currentPositionMs = resumeTime)
                    vlcVideoLayoutRef?.let { layout ->
                        layout.post {
                            mediaPlayer.safeCall(Unit) {
                                if (!isViewsAttached && layout.width > 0 && layout.height > 0) {
                                    try {
                                        attachViews(layout, null, false, true)
                                        videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                                        aspectRatio = "16:9"
                                        updateVideoSurfaces()
                                        isViewsAttached = true
                                        onSurfaceReady?.invoke()
                                        // Nudge decoder to refresh the current video frame on the newly attached surface
                                        val currentPos = time
                                        if (currentPos > 0L) {
                                            time = currentPos
                                        }
                                    } catch (_: Exception) {}
                                } else if (isViewsAttached && layout.width > 0 && layout.height > 0) {
                                    try {
                                        updateVideoSurfaces()
                                        onSurfaceReady?.invoke()
                                    } catch (_: Exception) {}
                                }
                            }
                        }
                    }
                }
                Lifecycle.Event.ON_DESTROY -> {
                    isAppForegrounded = false
                    stallWatchdogJob?.cancel()
                    stallWatchdogJob = null
                    seekDebounceJob?.cancel()
                    seekDebounceJob = null
                    seekWatchdogJob?.cancel()
                    seekWatchdogJob = null
                    effectiveAudioFocusManager.cancelPendingResume()
                    abandonPlaybackAudioFocus()
                    bluetoothAudioKeepAlive.release()
                    if (isViewsAttached) {
                        mediaPlayer.safeCall(Unit) { detachViews() }
                        isViewsAttached = false
                    }
                    mediaPlayer.safeCall(Unit) { stop() }
                    isPlaying = false
                }
                else -> Unit
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            val disposePos = mediaPlayer.safeCall(0L) { time }
            val disposeDur = mediaPlayer.safeCall(0L) { length }
            if (disposePos > 0L) lastValidPositionMs = disposePos
            if (disposeDur > 0L) {
                durationMs = disposeDur
                lastValidDurationMs = maxOf(lastValidDurationMs, disposeDur)
            }
            currentOnPlaybackPauseOrStop?.invoke(disposePos, disposeDur, lastValidPositionMs, lastValidDurationMs)
            lifecycleOwner.lifecycle.removeObserver(observer)
            effectiveAudioFocusManager.cancelPendingResume()
            abandonPlaybackAudioFocus()
            bluetoothAudioKeepAlive.release()
            seekDebounceJob?.cancel()
            seekDebounceJob = null
            seekWatchdogJob?.cancel()
            seekWatchdogJob = null
            if (isViewsAttached) {
                mediaPlayer.safeCall(Unit) { detachViews() }
                isViewsAttached = false
            }
            mediaPlayer.safeCall(Unit) { stop() }
        }
    }

    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            requestPlaybackAudioFocus()
        }
        val pos = mediaPlayer.safeCall(currentPositionMs) { time }
        sessionManager.updatePlaybackState(isPlaying = isPlaying, currentPositionMs = pos)
        currentOnIsPlayingChanged?.invoke(isPlaying)
    }

    var isFloatingNextDismissed by remember(mediaPlayer) { mutableStateOf(false) }

    // Measured track width for pixel-perfect thumb and preview alignment
    var trackWidthPx by remember { mutableFloatStateOf(0f) }

    // 1. Local dragging state isolation: decouples slider thumb & timestamps from LibVLC TimeChanged events
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val resetUiState: (Long, Long) -> Unit = { posMs, durMs ->
        isBuffering = true
        isPlaying = false
        isSeeking = false
        isDragging = false
        accumulatedSeekTargetMs = -1L
        seekDebounceJob?.cancel()
        seekDebounceJob = null
        seekWatchdogJob?.cancel()
        seekWatchdogJob = null
        stallWatchdogJob?.cancel()
        stallWatchdogJob = null
        stallRetryCount = 0
        isPlaybackEnded = false
        hasEnded = false
        hasStartedOnce = false
        isFirstFrameRendered = false
        userIntendedToPlay = true
        pendingReloadOnReconnect = false
        isFloatingNextDismissed = false
        currentPositionMs = posMs.coerceAtLeast(0L)
        lastValidPositionMs = posMs.coerceAtLeast(0L)
        durationMs = durMs.coerceAtLeast(0L)
        lastValidDurationMs = maxOf(durMs, currentFallbackDurationMs, 0L)
    }

    // Synchronize LibVLC Events across episode transitions (never detachViews on mediaId change)
    val playerEventListener = remember(mediaPlayer) {
        MediaPlayer.EventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Opening -> {
                    isBuffering = true
                    if (!isScreenVisible()) {
                        mediaPlayer.safeCall(Unit) { pause() }
                        isPlaying = false
                    }
                }
                MediaPlayer.Event.Buffering -> {
                    val percent = event.buffering
                    // Buffer Underrun Stall Watchdog (Strictly guarded for mid-stream drops only)
                    if (percent < 100f) {
                        isBuffering = true
                        if (isFirstFrameRendered && lastValidPositionMs > 0L && userIntendedToPlay && stallWatchdogJob == null && stallRetryCount < 1) {
                            stallWatchdogJob = coroutineScope.launch {
                                delay(25_000L)
                                if (isBuffering && networkMonitor.isConnected && isFirstFrameRendered && lastValidPositionMs > 0L) {
                                    stallRetryCount++
                                    Log.w("ClotubePlayer", "Buffer underrun stall watchdog triggered (25s freeze). Soft reloading stream...")
                                    softReloadStream(forceTokenRefresh = false)
                                }
                            }
                        }
                    } else {
                        stallWatchdogJob?.cancel()
                        stallWatchdogJob = null
                        isBuffering = false
                        if (accumulatedSeekTargetMs < 0L) {
                            isSeeking = false
                            seekWatchdogJob?.cancel()
                        }
                        if (!isScreenVisible()) {
                            mediaPlayer.safeCall(Unit) { pause() }
                            isPlaying = false
                        } else {
                            // If the player stalled or paused during initial buffering, ensure it starts playing
                            val currentlyPlaying = mediaPlayer.safeCall(false) { isPlaying }
                            if (userIntendedToPlay && !currentlyPlaying) {
                                requestPlaybackAudioFocus()
                                mediaPlayer.safeCall(Unit) { play() }
                            } else if (currentlyPlaying) {
                                hasStartedOnce = true
                                isFirstFrameRendered = true
                            }
                        }
                    }
                }
                MediaPlayer.Event.Playing -> {
                    trackDiscoveryGeneration++
                    stallWatchdogJob?.cancel()
                    stallWatchdogJob = null
                    if (accumulatedSeekTargetMs < 0L) {
                        isSeeking = false
                        seekWatchdogJob?.cancel()
                    }
                    // Safety enforcement: If VLC started playing while backgrounded, pause immediately
                    if (!isScreenVisible()) {
                        mediaPlayer.safeCall(Unit) { pause() }
                        isPlaying = false
                        val curPos = mediaPlayer.safeCall(currentPositionMs) { time }
                        sessionManager.updatePlaybackState(isPlaying = false, currentPositionMs = curPos)
                    } else {
                        requestPlaybackAudioFocus()
                        isPlaying = true
                        isBuffering = false
                        isPlaybackEnded = false
                        hasStartedOnce = true
                        val curPos = mediaPlayer.safeCall(currentPositionMs) { time }
                        val curLen = mediaPlayer.safeCall(0L) { length }
                        if (curPos > 0L) {
                            isFirstFrameRendered = true
                            lastValidPositionMs = curPos
                        }
                        if (curLen > 0L) {
                            durationMs = curLen
                            lastValidDurationMs = maxOf(lastValidDurationMs, curLen)
                        }
                        currentOnPlaybackTimeUpdated?.invoke(lastValidPositionMs, lastValidDurationMs)
                        sessionManager.updatePlaybackState(isPlaying = true, currentPositionMs = curPos)
                        if (!isViewsAttached) {
                            vlcVideoLayoutRef?.let { layout ->
                                if (layout.width > 0 && layout.height > 0) {
                                    mediaPlayer.safeCall(Unit) {
                                        attachViews(layout, null, false, true)
                                        videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                                        aspectRatio = "16:9"
                                    }
                                    isViewsAttached = true
                                }
                            }
                        }
                        mediaPlayer.safeCall(Unit) { updateVideoSurfaces() }
                        currentSpuTrackId = mediaPlayer.safeSpuTrack
                        currentAudioTrackId = mediaPlayer.safeAudioTrack
                    }
                }
                MediaPlayer.Event.Paused -> {
                    isPlaying = false
                    isBuffering = false
                    stallWatchdogJob?.cancel()
                    stallWatchdogJob = null
                    val curPos = mediaPlayer.safeCall(0L) { time }
                    val curLen = mediaPlayer.safeCall(0L) { length }
                    if (curPos > 0L) lastValidPositionMs = curPos
                    if (curLen > 0L) {
                        durationMs = curLen
                        lastValidDurationMs = maxOf(lastValidDurationMs, curLen)
                    }
                    currentOnPlaybackPauseOrStop?.invoke(curPos, curLen, lastValidPositionMs, lastValidDurationMs)
                    sessionManager.updatePlaybackState(isPlaying = false, currentPositionMs = curPos.takeIf { it > 0L } ?: lastValidPositionMs)
                }
                MediaPlayer.Event.Stopped -> {
                    isPlaying = false
                    isBuffering = false
                    stallWatchdogJob?.cancel()
                    stallWatchdogJob = null
                    val curPos = mediaPlayer.safeCall(0L) { time }
                    val curLen = mediaPlayer.safeCall(0L) { length }
                    if (curPos > 0L) lastValidPositionMs = curPos
                    if (curLen > 0L) {
                        durationMs = curLen
                        lastValidDurationMs = maxOf(lastValidDurationMs, curLen)
                    }
                    currentOnPlaybackPauseOrStop?.invoke(curPos, curLen, lastValidPositionMs, lastValidDurationMs)
                    sessionManager.updatePlaybackState(isPlaying = false, currentPositionMs = curPos.takeIf { it > 0L } ?: lastValidPositionMs)
                }
                MediaPlayer.Event.TimeChanged -> {
                    stallWatchdogJob?.cancel()
                    stallWatchdogJob = null
                    stallRetryCount = 0
                    isBuffering = false
                    if (event.timeChanged > 0L) {
                        lastValidPositionMs = event.timeChanged
                        val curLen = mediaPlayer.safeCall(0L) { length }
                        if (curLen > 0L) {
                            durationMs = curLen
                            lastValidDurationMs = maxOf(lastValidDurationMs, curLen)
                        }
                        currentOnPlaybackTimeUpdated?.invoke(lastValidPositionMs, lastValidDurationMs)
                        isPlaying = true
                        hasStartedOnce = true
                        isFirstFrameRendered = true
                        if (pendingTrackRestore) {
                            restoreTracksIfNeeded(mediaPlayer)
                            currentSpuTrackId = mediaPlayer.safeSpuTrack
                            currentAudioTrackId = mediaPlayer.safeAudioTrack
                        } else if (!hasAppliedStickySubtitles || !hasAppliedStickyAudio) {
                            trackDiscoveryGeneration++
                        }
                    }
                    if (isSeeking && (accumulatedSeekTargetMs < 0L)) {
                        isSeeking = false
                        seekWatchdogJob?.cancel()
                    }
                    // Strictly ignore TimeChanged events while user is dragging the slider or accumulating seek to eliminate jitter
                    if (!isDragging && accumulatedSeekTargetMs < 0L) {
                        isFirstFrameRendered = true
                        currentPositionMs = event.timeChanged.coerceAtLeast(0L)
                    }
                }
                MediaPlayer.Event.PositionChanged -> {
                    // Strictly ignore PositionChanged while isDragging to prevent slider snap-backs
                }
                MediaPlayer.Event.LengthChanged -> {
                    if (event.lengthChanged > 0L) {
                        durationMs = event.lengthChanged
                        lastValidDurationMs = maxOf(lastValidDurationMs, event.lengthChanged)
                        currentOnPlaybackTimeUpdated?.invoke(lastValidPositionMs, lastValidDurationMs)
                    }
                }
                MediaPlayer.Event.ESAdded,
                MediaPlayer.Event.Vout -> {
                    trackDiscoveryGeneration++
                }
                MediaPlayer.Event.EndReached,
                MediaPlayer.Event.EncounteredError -> {
                    val playerLen = mediaPlayer.safeCall(0L) { length }
                    val totalDur = maxOf(lastValidDurationMs, durationMs, playerLen, currentFallbackDurationMs).coerceAtLeast(0L)
                    if (totalDur > 0L) {
                        lastValidDurationMs = totalDur
                    }
                    val isPrematureEof = totalDur > 0L && lastValidPositionMs > 0L && lastValidPositionMs < (totalDur - 15_000L)
                    Log.d("ClotubePlayer", "Event ${if (event.type == MediaPlayer.Event.EndReached) "EndReached" else "EncounteredError"} for $currentMediaId, totalDur=$totalDur, lastValidPositionMs=$lastValidPositionMs, isPrematureEof=$isPrematureEof, hasStartedOnce=$hasStartedOnce")

                    if (event.type == MediaPlayer.Event.EncounteredError && !hasStartedOnce && !isFirstFrameRendered) {
                        // Stream failed before rendering first frame; never mark episode as watched
                        stallWatchdogJob?.cancel()
                        stallWatchdogJob = null
                        isPlaying = false
                        isPlaybackEnded = false
                        if (networkMonitor.isConnected && stallRetryCount < 1) {
                            stallRetryCount++
                            softReloadStream(forceTokenRefresh = true)
                        } else {
                            isBuffering = false
                        }
                    } else if (isPrematureEof) {
                        // Premature EOF guard: stream dropped prematurely due to socket reset
                        stallWatchdogJob?.cancel()
                        stallWatchdogJob = null
                        isPlaying = false
                        isBuffering = true
                        isPlaybackEnded = false

                        if (networkMonitor.isConnected) {
                            softReloadStream(forceTokenRefresh = false)
                        } else {
                            pendingReloadOnReconnect = true
                            Log.d("ClotubePlayer", "Network lost during premature EOF. Pending reload on reconnect.")
                        }
                    } else {
                        // Genuine playback completion
                        stallWatchdogJob?.cancel()
                        stallWatchdogJob = null
                        isPlaying = false
                        isBuffering = false
                        isSeeking = false
                        seekWatchdogJob?.cancel()
                        seekWatchdogJob = null
                        isPlaybackEnded = true
                        hasEnded = true
                        val endPos = mediaPlayer.safeCall(currentPositionMs) { time }
                        sessionManager.updatePlaybackState(isPlaying = false, currentPositionMs = endPos)
                        val hadValidPlayback = hasStartedOnce || isFirstFrameRendered || (totalDur > 0L && lastValidPositionMs >= totalDur * 0.90f)
                        if (hadValidPlayback) {
                            currentOnPlaybackEndedWithMetrics?.invoke(lastValidPositionMs, totalDur)
                        }
                        currentOnPlaybackEnded?.invoke()
                    }
                }
            }
        }
    }

    LaunchedEffect(mediaPlayer, onBindListenerAndReset) {
        onBindListenerAndReset?.invoke(
            { mediaPlayer.safeCall(Unit) { setEventListener(playerEventListener) } },
            resetUiState
        )
    }

    // Reset loading state and re-attach event listener whenever mediaId changes
    LaunchedEffect(mediaPlayer, mediaId) {
        lastObservedMediaId = mediaId
        resetUiState(effectiveStartPositionMs, fallbackDurationMs)
        lastTokenRefreshTimeMs = System.currentTimeMillis()
        userSelectedAudioTrackId = null
        userSelectedSpuTrackId = null
        currentSpuTrackId = -1
        currentAudioTrackId = -1
        pendingTrackRestore = false
        hasAppliedStickySubtitles = false
        userManuallySelectedSubtitles = false
        hasAppliedStickyAudio = false
        userManuallySelectedAudio = false
        trackDiscoveryGeneration = 0
        currentActiveStreamUrl = activeStreamUrl
        mediaPlayer.safeCall(Unit) { setEventListener(playerEventListener) }
    }

    val safeCurrentPositionMs = if (isTransitioningToNewMedia) effectiveStartPositionMs else currentPositionMs
    val safeDurationMs = if (isTransitioningToNewMedia) fallbackDurationMs else durationMs
    val effectiveCurrentPositionMs = if (accumulatedSeekTargetMs >= 0L) accumulatedSeekTargetMs else safeCurrentPositionMs

    val actualFraction = if (safeDurationMs > 0L) {
        (effectiveCurrentPositionMs.toFloat() / safeDurationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val displayFraction = if (isDragging) dragFraction else actualFraction
    val displayedCurrentTimeMs = if (isDragging) {
        (dragFraction * safeDurationMs).toLong()
    } else {
        effectiveCurrentPositionMs
    }

    val isScrubbing = isDragging
    val scrubFraction = dragFraction
    val activeFraction = displayFraction
    val displayPositionMs = displayedCurrentTimeMs

    LaunchedEffect(title) { isFloatingNextDismissed = false }

    // Volume & Brightness Gesture States with Continuous Float Accumulators
    val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var currentVolumeInt by remember { mutableIntStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var volumeAccumulator by remember { mutableFloatStateOf(currentVolumeInt.toFloat()) }

    val initialBrightness = remember {
        val wb = activity?.window?.attributes?.screenBrightness ?: -1f
        if (wb >= 0f) wb else {
            val sys = try {
                Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
            } catch (e: Exception) { 128 }
            (sys / 255f).coerceIn(0.1f, 1.0f)
        }
    }
    var currentBrightness by remember { mutableFloatStateOf(initialBrightness) }
    var brightnessAccumulator by remember { mutableFloatStateOf(initialBrightness) }

    var showGestureOverlay by remember { mutableStateOf(false) }
    var activeGestureMode by remember { mutableStateOf<PlayerGestureMode?>(null) }
    var lastLockedGestureMode by remember { mutableStateOf(PlayerGestureMode.BRIGHTNESS) }
    var gestureIndicatorFraction by remember { mutableFloatStateOf(0f) }
    var dismissGestureJob by remember { mutableStateOf<Job?>(null) }

    fun scheduleGestureDismiss() {
        dismissGestureJob?.cancel()
        dismissGestureJob = coroutineScope.launch {
            delay(1200)
            showGestureOverlay = false
            delay(350) // Wait for AnimatedVisibility exit transition to completely finish
            activeGestureMode = null // Safe to reset identity only after overlay is completely invisible
        }
    }

    // Dialogs & Overlays
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showAudioTrackDialog by remember { mutableStateOf(false) }
    var showStatsOverlay by remember { mutableStateOf(false) }

    // Dynamic Subtitle Font Scaling & Animated OSD Badge
    val trackPrefs by PlaybackTrackPreferences.getTrackPreferencesFlow(context)
        .collectAsState(initial = TrackPreferenceState())
    var currentSubScale by remember(trackPrefs.subtitleScalePercent) {
        mutableIntStateOf(trackPrefs.subtitleScalePercent)
    }
    var osdBadgeText by remember { mutableStateOf<String?>(null) }
    var osdDismissJob by remember { mutableStateOf<Job?>(null) }

    fun triggerOsdBadge(text: String) {
        osdBadgeText = text
        osdDismissJob?.cancel()
        osdDismissJob = coroutineScope.launch {
            kotlinx.coroutines.delay(1500)
            osdBadgeText = null
        }
    }

    // Synchronize LibVLC Events (session-scoped to mediaPlayer so episode switches never detach Surface)
    DisposableEffect(mediaPlayer) {
        networkMonitor.register()
        mediaPlayer.safeCall(Unit) {
            setEventListener(playerEventListener)
        }
        onDispose {
            isPlayerDisposed = true
            proactiveTokenRotationJob?.cancel()
            proactiveTokenRotationJob = null
            networkMonitor.unregister()
            stallWatchdogJob?.cancel()
            stallWatchdogJob = null
            seekDebounceJob?.cancel()
            seekDebounceJob = null
            seekWatchdogJob?.cancel()
            seekWatchdogJob = null
            mediaPlayer.safeCall(Unit) { setEventListener(null) }
            mediaPlayer.safeCall(Unit) {
                if (isPlaying) stop()
                if (isViewsAttached) {
                    detachViews()
                    isViewsAttached = false
                }
            }
            vlcVideoLayoutRef = null
        }
    }

    // Dynamic Screen-On WakeLock
    DisposableEffect(isPlaying) {
        val window = activity?.window
        if (isPlaying) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    // Auto-Reset Window Brightness on Exit
    DisposableEffect(Unit) {
        onDispose {
            activity?.let { act ->
                val lp = act.window.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                act.window.attributes = lp
            }
        }
    }

    // Polling Timeline Loop
    LaunchedEffect(mediaPlayer, isDragging, accumulatedSeekTargetMs) {
        while (isActive) {
            delay(250)
            if (!isTransitioningToNewMedia && !isDragging && accumulatedSeekTargetMs < 0L && !isSeeking) {
                val isPlayingNow = mediaPlayer.safeCall(false) { isPlaying }
                if (!isBuffering || isPlayingNow) {
                    val currentTime = mediaPlayer.safeCall(0L) { time.coerceAtLeast(0L) }
                    if (currentTime > 0L) {
                        currentPositionMs = currentTime
                        lastValidPositionMs = maxOf(lastValidPositionMs, currentTime)
                    }
                    val len = mediaPlayer.safeCall(0L) { length }
                    if (len > 0L) durationMs = len
                    if (isPlayingNow && currentTime > 0L) {
                        // Failsafe: if video is actively playing frames, dismiss loading spinner & placeholder immediately
                        isFirstFrameRendered = true
                        isBuffering = false
                        stallWatchdogJob?.cancel()
                        stallWatchdogJob = null
                        stallRetryCount = 0
                    }
                }
            }
        }
    }

    // Centralized Inactivity Timer: Restarts countdown on every interaction
    val isAnyModalOpen = showSpeedDialog || showSubtitleDialog || showAudioTrackDialog

    fun resetInactivityTimer() {
        autoHideJob?.cancel()
        if (isPlaying && !isScrubbing && !isAnyModalOpen) {
            autoHideJob = coroutineScope.launch {
                delay(3500)
                areControlsVisible = false
            }
        }
    }

    // Automatically trigger timer whenever controls become visible or play state toggles
    LaunchedEffect(areControlsVisible, isPlaying, isScrubbing, isAnyModalOpen) {
        if (areControlsVisible) {
            resetInactivityTimer()
        } else {
            autoHideJob?.cancel()
        }
    }



    // Dedicated orientation and insets controller bound strictly to explicit fullscreen state
    VideoPlayerOrientationController(
        isFullscreen = currentFullscreen,
        onFullscreenToggle = { newFs ->
            internalFullscreen = newFs
            onFullscreenChanged?.invoke(newFs)
            onToggleFullscreen?.invoke()
        }
    )

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    BackHandler(enabled = isLandscape || currentFullscreen) {
        internalFullscreen = false
        onFullscreenChanged?.invoke(false)
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    val remainingMs = (durationMs - currentPositionMs).coerceAtLeast(0L)
    val showFloatingNext = false

    // Unified Seek Dispatcher with 350ms Debounce & 4.5s Stall Watchdog
    fun queueDebouncedSeek(deltaMs: Long) {
        mediaPlayer.let { player ->
            val playerLen = player.safeCall(0L) { length }
            val totalDuration = if (playerLen > 0L) {
                playerLen
            } else if (durationMs > 0L) {
                durationMs
            } else {
                fallbackDurationMs
            }
            val playerTime = player.safeCall(-1L) { time }
            val currentBase = if (accumulatedSeekTargetMs >= 0L) {
                accumulatedSeekTargetMs
            } else if (playerTime >= 0L) {
                playerTime
            } else {
                currentPositionMs
            }
            val newTarget = (currentBase + deltaMs).coerceIn(0L, totalDuration.coerceAtLeast(0L))

            accumulatedSeekTargetMs = newTarget
            currentPositionMs = newTarget
            lastValidPositionMs = newTarget
            isSeeking = true
            isBuffering = true

            // Cancel previous timer; start 350ms window
            seekDebounceJob?.cancel()
            seekDebounceJob = coroutineScope.launch {
                delay(350) // Wait for user to finish rapid tapping

                val finalTarget = accumulatedSeekTargetMs
                accumulatedSeekTargetMs = -1L

                if (finalTarget >= 0L) {
                    player.safeCall(Unit) {
                        time = finalTarget
                    }
                    currentPositionMs = finalTarget
                    lastValidPositionMs = finalTarget
                    if (!player.safeCall(false) { isPlaying } && userIntendedToPlay) {
                        requestPlaybackAudioFocus()
                        player.safeCall(Unit) { play() }
                    }
                }

                // Arm a 4.5s watchdog in case Google Drive socket stalls
                seekWatchdogJob?.cancel()
                seekWatchdogJob = coroutineScope.launch {
                    delay(4500)
                    if (isSeeking && !player.safeCall(false) { isPlaying }) {
                        Log.w("ClotubePlayer", "Seek stalled, executing soft-recovery reload at $finalTarget ms")
                        softReloadAtPosition(finalTarget)
                    }
                }
            }
        }
    }

    queueDebouncedSeekRef = ::queueDebouncedSeek

    fun seekTo(targetTimeMs: Long) {
        seekDebounceJob?.cancel()
        seekDebounceJob = null
        accumulatedSeekTargetMs = -1L
        seekWatchdogJob?.cancel()
        seekWatchdogJob = null
        stallWatchdogJob?.cancel()
        stallWatchdogJob = null
        stallRetryCount = 0
        lastValidPositionMs = targetTimeMs
        val nativeLen = mediaPlayer.safeCall(0L) { length }
        val totalDur = if (durationMs > 0L) durationMs else nativeLen

        // Reactive token refresh if scrubbing after 50+ minutes of playback
        val elapsedSinceTokenRefresh = System.currentTimeMillis() - lastTokenRefreshTimeMs
        val isTokenLikelyExpired = elapsedSinceTokenRefresh > 50 * 60 * 1000L

        if (isTokenLikelyExpired) {
            Log.w("ClotubePlayer", "seekTo: More than 50 minutes elapsed since token refresh ($elapsedSinceTokenRefresh ms). Refreshing token and reloading at ${targetTimeMs}ms")
            val safeTarget = if (totalDur > 0L && targetTimeMs >= totalDur - 5000L) 0L else targetTimeMs.coerceAtLeast(0L)
            currentPositionMs = safeTarget
            lastValidPositionMs = safeTarget
            softReloadStream(forceTokenRefresh = true)
            return
        }

        val nativePlaying = mediaPlayer.safeCall(false) { isPlaying }
        val nativeTime = mediaPlayer.safeCall(-1L) { time }
        val isEofOrEnded = isPlaybackEnded ||
                (!nativePlaying && nativeTime <= 0L && (hasStartedOnce || isFirstFrameRendered)) ||
                (!nativePlaying && nativeTime == -1L) ||
                (totalDur > 0L && currentPositionMs >= totalDur - 1500L)
        if (isEofOrEnded) {
            val safeTarget = if (totalDur > 0L && targetTimeMs >= totalDur - 5000L) 0L else targetTimeMs.coerceAtLeast(0L)
            isPlaybackEnded = false
            isBuffering = true
            isSeeking = true
            currentPositionMs = safeTarget
            lastValidPositionMs = safeTarget

            // Capture active tracks before EOF reload as fallback
            if (userSelectedAudioTrackId == null && mediaPlayer.safeAudioTrack != -1) {
                userSelectedAudioTrackId = mediaPlayer.safeAudioTrack
            }
            if (userSelectedSpuTrackId == null && mediaPlayer.safeSpuTrack != -1) {
                userSelectedSpuTrackId = mediaPlayer.safeSpuTrack
            }
            pendingTrackRestore = true

            if (onReloadMedia != null) {
                onReloadMedia.invoke(safeTarget)
            } else {
                mediaPlayer.safeCall(Unit) { time = safeTarget }
                requestPlaybackAudioFocus()
                mediaPlayer.safeCall(Unit) { play() }
            }
        } else {
            isBuffering = true
            isSeeking = true
            mediaPlayer.safeCall(Unit) { time = targetTimeMs }
            currentPositionMs = targetTimeMs
            if (!mediaPlayer.safeCall(false) { isPlaying } && userIntendedToPlay) {
                requestPlaybackAudioFocus()
                mediaPlayer.safeCall(Unit) { play() }
            }
        }
    }

    fun handlePlayPauseToggle() {
        val nativeLen = mediaPlayer.safeCall(0L) { length }
        val totalDur = if (durationMs > 0L) durationMs else nativeLen
        val nativeState = mediaPlayer.safeCall(0) { playerState }
        val nativePlaying = mediaPlayer.safeCall(false) { isPlaying }
        val nativeTime = mediaPlayer.safeCall(-1L) { time }
        val isEnded = isPlaybackEnded ||
                nativeState == 6 ||
                (!nativePlaying && nativeTime <= 0L && (hasStartedOnce || isFirstFrameRendered)) ||
                (totalDur > 0L && currentPositionMs >= totalDur - 1500L)
        if (isEnded) {
            currentPositionMs = 0L
            lastValidPositionMs = 0L
            isPlaybackEnded = false
            isBuffering = true
            isPlaying = true
            userIntendedToPlay = true
            if (onReloadMedia != null) {
                onReloadMedia.invoke(0L)
            } else {
                mediaPlayer.safeCall(Unit) { time = 0L }
                requestPlaybackAudioFocus()
                mediaPlayer.safeCall(Unit) { play() }
            }
        } else if (nativePlaying) {
            userIntendedToPlay = false
            isPlaying = false
            stallWatchdogJob?.cancel()
            stallWatchdogJob = null
            isBuffering = false
            mediaPlayer.safeCall(Unit) { pause() }
            autoHideJob?.cancel() // Keep controls visible while paused
        } else {
            userIntendedToPlay = true
            isPlaying = true
            requestPlaybackAudioFocus()
            mediaPlayer.safeCall(Unit) { play() }
        }
        resetInactivityTimer()
    }

    handlePlayPauseToggleRef = ::handlePlayPauseToggle

    // Picture-in-Picture (PiP) State & Focus Management
    val isInPipMode by PipPlaybackController.isInPipMode.collectAsState()
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        try { focusRequester.requestFocus() } catch (_: Exception) {}
    }

    DisposableEffect(activity) {
        if (activity != null) {
            PipPlaybackController.bindPlayerCallbacks(
                activity = activity,
                onTogglePlayPause = { handlePlayPauseToggle() },
                onSeekRewind = { queueDebouncedSeek(-10_000L) },
                onSeekForward = { queueDebouncedSeek(10_000L) }
            )
        }
        onDispose {
            PipPlaybackController.unbindPlayerCallbacks()
        }
    }

    LaunchedEffect(isPlaying) {
        PipPlaybackController.isVideoActivelyPlaying = isPlaying
        if (activity != null) {
            PipPlaybackController.updatePipParams(activity)
        }
    }

    LaunchedEffect(isInPipMode) {
        if (isInPipMode) {
            showSpeedDialog = false
            showSubtitleDialog = false
            showAudioTrackDialog = false
            showStatsOverlay = false
            areControlsVisible = false
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown) {
                    when (keyEvent.key) {
                        Key.Spacebar, Key.Enter, Key.DirectionCenter, Key.MediaPlayPause -> {
                            handlePlayPauseToggle()
                            areControlsVisible = true
                            resetInactivityTimer()
                            true
                        }
                        Key.DirectionLeft, Key.MediaRewind -> {
                            resetInactivityTimer()
                            queueDebouncedSeek(-10_000L)
                            true
                        }
                        Key.DirectionRight, Key.MediaFastForward -> {
                            resetInactivityTimer()
                            queueDebouncedSeek(10_000L)
                            true
                        }
                        Key.F -> {
                            val newFs = !currentFullscreen
                            internalFullscreen = newFs
                            onFullscreenChanged?.invoke(newFs)
                            true
                        }
                        Key.C -> {
                            showSubtitleDialog = true
                            true
                        }
                        Key.Escape -> {
                            if (currentFullscreen) {
                                internalFullscreen = false
                                onFullscreenChanged?.invoke(false)
                            } else {
                                onNavigateBack()
                            }
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .background(Color.Black)
            .pointerInput(maxVolume) {
                var isLeftSide = false
                var isDragAllowed = false
                val scrubberDeadZonePx = with(density) { 56.dp.toPx() }

                detectDragGestures(
                    onDragStart = { offset ->
                        if (offset.y < size.height - scrubberDeadZonePx) {
                            isDragAllowed = true
                            dismissGestureJob?.cancel()
                            val isLeftHalf = offset.x < (size.width / 2f)
                            if (isLeftHalf) {
                                brightnessAccumulator = currentBrightness
                                activeGestureMode = PlayerGestureMode.BRIGHTNESS
                                lastLockedGestureMode = PlayerGestureMode.BRIGHTNESS
                                gestureIndicatorFraction = currentBrightness
                            } else {
                                volumeAccumulator = currentVolumeInt.toFloat()
                                activeGestureMode = PlayerGestureMode.VOLUME
                                lastLockedGestureMode = PlayerGestureMode.VOLUME
                                gestureIndicatorFraction = volumeAccumulator / maxVolume.toFloat()
                            }
                            showGestureOverlay = true
                        } else {
                            isDragAllowed = false
                        }
                    },
                    onDrag = { change, dragAmount ->
                        if (!isDragAllowed) return@detectDragGestures
                        change.consume()
                        dismissGestureJob?.cancel()
                        val deltaPercent = -dragAmount.y / (size.height * 0.65f)

                        when (activeGestureMode) {
                            PlayerGestureMode.BRIGHTNESS -> {
                                brightnessAccumulator = (brightnessAccumulator + deltaPercent).coerceIn(0.01f, 1.0f)
                                currentBrightness = brightnessAccumulator
                                activity?.let { act ->
                                    val lp = act.window.attributes
                                    lp.screenBrightness = currentBrightness
                                    act.window.attributes = lp
                                }
                                gestureIndicatorFraction = currentBrightness
                                showGestureOverlay = true
                            }
                            PlayerGestureMode.VOLUME -> {
                                val volumeDelta = deltaPercent * maxVolume
                                volumeAccumulator = (volumeAccumulator + volumeDelta).coerceIn(0f, maxVolume.toFloat())
                                val newVol = volumeAccumulator.roundToInt().coerceIn(0, maxVolume)
                                if (newVol != currentVolumeInt) {
                                    currentVolumeInt = newVol
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                                }
                                gestureIndicatorFraction = volumeAccumulator / maxVolume.toFloat()
                                showGestureOverlay = true
                            }
                            null -> Unit
                        }
                    },
                    onDragEnd = {
                        scheduleGestureDismiss()
                    },
                    onDragCancel = {
                        scheduleGestureDismiss()
                    }
                )
            }
    ) {
        // 1. LibVLC Native Viewport with TextureView for 100% Fill
        AndroidView(
            factory = { ctx ->
                VLCVideoLayout(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    vlcVideoLayoutRef = this

                    if (!isViewsAttached) {
                        mediaPlayer.safeCall(Unit) { detachViews() }
                        mediaPlayer.safeCall(Unit) {
                            attachViews(this@apply, null, false, true)
                            videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                            aspectRatio = "16:9"
                            if (width > 0 && height > 0) {
                                updateVideoSurfaces()
                            }
                            isViewsAttached = true
                        }
                    }
                    onSurfaceReady?.invoke()

                    // Attach LibVLC strictly when the AndroidView has finished measuring non-zero dimensions
                    val layoutListener = View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                        val newWidth = right - left
                        val newHeight = bottom - top
                        val oldWidth = oldRight - oldLeft
                        val oldHeight = oldBottom - oldTop

                        if (newWidth > 0 && newHeight > 0) {
                            onSurfaceReady?.invoke()
                            if (!isViewsAttached) {
                                mediaPlayer.safeCall(Unit) { detachViews() }
                                mediaPlayer.safeCall(Unit) {
                                    attachViews(this@apply, null, false, true)
                                    videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                                    aspectRatio = "16:9"
                                    updateVideoSurfaces()
                                    isViewsAttached = true
                                    val currentPos = time
                                    if (currentPos > 0L) {
                                        time = currentPos
                                    }
                                }
                            } else if (newWidth != oldWidth || newHeight != oldHeight) {
                                mediaPlayer.safeCall(Unit) { updateVideoSurfaces() }
                            }
                        }
                    }
                    addOnLayoutChangeListener(layoutListener)

                    post {
                        if (width > 0 && height > 0) {
                            if (!isViewsAttached) {
                                mediaPlayer.safeCall(Unit) { detachViews() }
                                mediaPlayer.safeCall(Unit) {
                                    attachViews(this@apply, null, false, true)
                                    videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                                    aspectRatio = "16:9"
                                    updateVideoSurfaces()
                                    isViewsAttached = true
                                    val currentPos = time
                                    if (currentPos > 0L) {
                                        time = currentPos
                                    }
                                }
                            } else {
                                mediaPlayer.safeCall(Unit) { updateVideoSurfaces() }
                            }
                        }
                        onSurfaceReady?.invoke()
                    }
                }
            },
            update = {},
            onReset = { layout ->
                if (isViewsAttached) {
                    mediaPlayer.safeCall(Unit) { detachViews() }
                    isViewsAttached = false
                }
                vlcVideoLayoutRef = null
            },
            onRelease = { layout ->
                if (isViewsAttached) {
                    mediaPlayer.safeCall(Unit) { detachViews() }
                    isViewsAttached = false
                }
                vlcVideoLayoutRef = null
            },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Poster placeholder while waiting for the first video frame
        if (!isFirstFrameRendered && !(isPlaying && currentPositionMs > 0L) && !thumbnailUrl.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = "Poster",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.50f))
                )
            }
        }

        // 3. Centered Vertical Brightness / Volume Capsule HUD
        AnimatedVisibility(
            visible = !isInPipMode && showGestureOverlay && activeGestureMode != null,
            enter = fadeIn() + scaleIn(initialScale = 0.85f),
            exit = fadeOut() + scaleOut(targetScale = 0.85f),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val modeToDisplay = activeGestureMode ?: lastLockedGestureMode
            CenteredGesturePill(
                valueFraction = gestureIndicatorFraction,
                mode = modeToDisplay
            )
        }

        // 4. Center Loading / Buffering Indicator
        val shouldShowSpinner = !isFirstFrameRendered || isBuffering || isSeeking

        if (!isInPipMode && shouldShowSpinner && !isScrubbing && !areControlsVisible) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(44.dp),
                    color = Color.White,
                    strokeWidth = 3.dp
                )
            }
        }

        // 5. Stats for Nerds Overlay
        if (!isInPipMode && showStatsOverlay) {
            StatsForNerdsOverlay(
                mediaPlayer = mediaPlayer,
                isBuffering = isBuffering,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 54.dp, start = 16.dp)
            )
        }

        // 7. HUD Controls Tap Revealer when hidden
        if (!isInPipMode && !areControlsVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        areControlsVisible = true
                        resetInactivityTimer()
                    }
            )
        }

        // 7. HUD Controls
        AnimatedVisibility(
            visible = !isInPipMode && (areControlsVisible || isScrubbing),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        areControlsVisible = false
                        autoHideJob?.cancel()
                    }
            ) {
                // Top Action Bar
                // In portrait, clear the top status bar vertically.
                // In landscape (where system bars are hidden in fullscreen), do NOT apply
                // horizontal displayCutout or navigationBars insets so both left and right
                // button groups stay symmetrically anchored to the screen edges in both
                // clockwise (ROTATION_270) and anticlockwise (ROTATION_90) orientations.
                val topBarInsetModifier = if (isLandscape) {
                    Modifier
                } else {
                    Modifier.windowInsetsPadding(WindowInsets.statusBars.only(WindowInsetsSides.Top))
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .then(topBarInsetModifier)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            resetInactivityTimer()
                        },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = {
                            view.triggerNavigationHaptic()
                            resetInactivityTimer()
                            val isLandscapeOrientation = activity?.resources?.configuration?.orientation == Configuration.ORIENTATION_LANDSCAPE
                            if (isLandscapeOrientation || currentFullscreen) {
                                internalFullscreen = false
                                onFullscreenChanged?.invoke(false)
                                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                            } else {
                                onNavigateBack()
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                        }

                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 4.dp, end = 8.dp)
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            resetInactivityTimer()
                            showStatsOverlay = !showStatsOverlay
                        }) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = "Stats",
                                tint = if (showStatsOverlay) Color(0xFF00E5FF) else Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        IconButton(onClick = {
                            resetInactivityTimer()
                            showAudioTrackDialog = true
                        }) {
                            Icon(Icons.Default.Audiotrack, contentDescription = "Audio", tint = Color.White, modifier = Modifier.size(22.dp))
                        }

                        val hasSubtitlesEnabled = remember(currentSpuTrackId, userSelectedSpuTrackId) {
                            (userSelectedSpuTrackId ?: currentSpuTrackId) != -1
                        }
                        IconButton(onClick = {
                            resetInactivityTimer()
                            showSubtitleDialog = true
                        }) {
                            Icon(
                                imageVector = if (hasSubtitlesEnabled) Icons.Default.ClosedCaption else Icons.Default.ClosedCaptionOff,
                                contentDescription = "Subtitles",
                                tint = if (hasSubtitlesEnabled) Color(0xFF00E5FF) else Color(0xFF94A3B8),
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Surface(
                            color = Color(0x33FFFFFF),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .clickable {
                                    resetInactivityTimer()
                                    showSpeedDialog = true
                                }
                        ) {
                            Text(
                                text = "${currentSpeed}x",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                            )
                        }

                        IconButton(onClick = {
                            resetInactivityTimer()
                            val newFs = !currentFullscreen
                            internalFullscreen = newFs
                            onFullscreenChanged?.invoke(newFs)
                        }) {
                            Icon(
                                imageVector = if (currentFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                contentDescription = "Toggle Fullscreen",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                // Center Controls Row (Skip / Play / Pause)
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        // Prevent row clicks from triggering the root background toggle
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            resetInactivityTimer()
                        },
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            resetInactivityTimer()
                            onPreviousEpisode?.invoke()
                        },
                        enabled = onPreviousEpisode != null,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipPrevious,
                            contentDescription = "Previous Episode",
                            tint = if (onPreviousEpisode != null) Color.White else Color(0x44FFFFFF),
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            resetInactivityTimer()
                            queueDebouncedSeek(-10_000L)
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Replay10,
                            contentDescription = "Rewind 10s",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    // Primary Play/Pause Action Button / White Loading Spinner
                    Box(
                        modifier = Modifier.size(64.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isBuffering && !isFirstFrameRendered) {
                            // PURE WHITE LOADING SPINNER
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(44.dp)
                            )
                        } else {
                            IconButton(
                                onClick = { handlePlayPauseToggle() },
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = Color.White,
                                    modifier = Modifier.size(44.dp)
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            resetInactivityTimer()
                            queueDebouncedSeek(10_000L)
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Forward10,
                            contentDescription = "Forward 10s",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            resetInactivityTimer()
                            if (onNextEpisode != null) {
                                onNextEpisode.invoke()
                            } else if (nextEpisode != null && onPlayNextEpisode != null) {
                                onPlayNextEpisode.invoke(nextEpisode)
                            }
                        },
                        enabled = onNextEpisode != null || (nextEpisode != null && onPlayNextEpisode != null),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next Episode",
                            tint = if (onNextEpisode != null || (nextEpisode != null && onPlayNextEpisode != null)) Color.White else Color(0x44FFFFFF),
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }

                // Bottom Timeline Scrubber Container
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .then(
                            if (currentFullscreen) {
                                Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                            } else {
                                Modifier
                            }
                        )
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            resetInactivityTimer()
                        }
                ) {
                    val previewWidthDp = 130.dp
                    val previewHeightDp = 74.dp
                    val previewWidthPx = with(density) { previewWidthDp.toPx() }
                    val previewHeightPx = with(density) { previewHeightDp.toPx() }

                    // Floating 16:9 Thumbnail Preview
                    if (isScrubbing && trackWidthPx > 0f) {
                        val thumbCenterXPx = activeFraction * trackWidthPx
                        val previewLeftXPx = (thumbCenterXPx - (previewWidthPx / 2f)).coerceIn(
                            0f,
                            (trackWidthPx - previewWidthPx).coerceAtLeast(0f)
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(0.dp)
                        ) {
                            Card(
                                modifier = Modifier
                                    .size(previewWidthDp, previewHeightDp)
                                    .offset {
                                        IntOffset(
                                            x = previewLeftXPx.roundToInt(),
                                            y = -(previewHeightPx + with(density) { 14.dp.toPx() }).roundToInt()
                                        )
                                    },
                                shape = RoundedCornerShape(10.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF131620)),
                                border = BorderStroke(1.5.dp, Color(0xFF00E5FF)),
                                elevation = CardDefaults.cardElevation(8.dp)
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    if (!thumbnailUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = thumbnailUrl,
                                            contentDescription = "Seek Preview",
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = ContentScale.Crop
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color(0xFF0B0E17)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = null,
                                                tint = Color(0x66FFFFFF),
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    }

                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(24.dp)
                                            .align(Alignment.BottomCenter)
                                            .background(Color.Black.copy(alpha = 0.70f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (safeDurationMs > 0L) "${formatTimecode(displayPositionMs)} / ${formatTimecode(safeDurationMs)}" else formatTimecode(displayPositionMs),
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Scrubber Interactive Track
                    val thumbDiameterDp = if (isScrubbing) 15.dp else 12.dp
                    val thumbDiameterPx = with(density) { thumbDiameterDp.toPx() }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(36.dp)
                            .onSizeChanged { trackWidthPx = it.width.toFloat() }
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val currentWidth = size.width.toFloat()
                                    if (currentWidth > 0f) {
                                        resetInactivityTimer()
                                        isDragging = true
                                        dragFraction = (down.position.x / currentWidth).coerceIn(0f, 1f)
                                    }

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val pointerChange = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (!pointerChange.pressed) {
                                            pointerChange.consume()
                                            break
                                        }
                                        pointerChange.consume()
                                        resetInactivityTimer()
                                        val width = size.width.toFloat()
                                        if (width > 0f) {
                                            dragFraction = (pointerChange.position.x / width).coerceIn(0f, 1f)
                                        }
                                    }

                                    if (safeDurationMs > 0L) {
                                        val targetMs = calculateSafeSeekTargetMs(dragFraction, safeDurationMs)
                                        seekTo(targetMs)
                                    }
                                    isDragging = false
                                    resetInactivityTimer()
                                }
                            },
                        contentAlignment = Alignment.CenterStart
                    ) {
                        // 1. Inactive Track
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0x33FFFFFF))
                        )

                        // 2. Active Played Track
                        val activeWidthPx = (activeFraction * trackWidthPx).coerceIn(0f, trackWidthPx)
                        Box(
                            modifier = Modifier
                                .width(with(density) { activeWidthPx.toDp() })
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xFF00E5FF))
                        )

                        // 3. Thumb Handle
                        val clampedThumbXPx = (activeWidthPx - (thumbDiameterPx / 2f)).coerceIn(
                            0f,
                            (trackWidthPx - thumbDiameterPx).coerceAtLeast(0f)
                        )

                        Box(
                            modifier = Modifier
                                .offset { IntOffset(clampedThumbXPx.roundToInt(), 0) }
                                .size(thumbDiameterDp)
                                .shadow(4.dp, CircleShape)
                                .clip(CircleShape)
                                .background(Color(0xFF00E5FF))
                        )
                    }

                    // Timecode Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatTimecode(displayPositionMs),
                            color = Color.White,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = formatTimecode(safeDurationMs),
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        // 6. Floating Next Episode Auto-Play Card (Absolute Highest Z-Index)
        if (!isInPipMode && nextEpisode != null && !isTransitioningToNewMedia && !isPlaybackEnded && !isBuffering && safeDurationMs > 0L) {
            NextEpisodeCountdownCard(
                currentPositionMs = if (isScrubbing) displayPositionMs else safeCurrentPositionMs,
                durationMs = safeDurationMs,
                isPlaying = isPlaying,
                nextEpisode = nextEpisode,
                onPlayNext = { ep ->
                    onPlayNextEpisode?.invoke(ep) ?: onNextEpisode?.invoke()
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .zIndex(100f)
                    .then(
                        if (currentFullscreen) {
                            Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                        } else {
                            Modifier
                        }
                    )
                    .padding(end = 16.dp, bottom = if (currentFullscreen) 80.dp else 16.dp),
                isScrubbing = isScrubbing
            )
        }

        // 7. Transient Animated OSD Pill Badge (e.g. Subtitle Scaling)
        AnimatedVisibility(
            visible = !isInPipMode && osdBadgeText != null,
            enter = fadeIn(animationSpec = androidx.compose.animation.core.tween(150)) + slideInVertically(initialOffsetY = { -it / 2 }),
            exit = fadeOut(animationSpec = androidx.compose.animation.core.tween(250)) + slideOutVertically(targetOffsetY = { -it / 2 }),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 16.dp)
                .zIndex(110f)
        ) {
            osdBadgeText?.let { text ->
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xDD10131B),
                    border = BorderStroke(1.dp, Color(0x33FFFFFF)),
                    shadowElevation = 8.dp
                ) {
                    Text(
                        text = text,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }

    // Modal: Playback Speed
    if (showSpeedDialog) {
        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            containerColor = Color(0xFF161A26),
            title = { Text("Playback Speed", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    speeds.forEach { speed ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    mediaPlayer.safeCall(Unit) { rate = speed }
                                    currentSpeed = speed
                                    userSelectedPlaybackSpeed = speed
                                    showSpeedDialog = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${speed}x" + if (speed == 1.0f) " (Normal)" else "",
                                color = if (currentSpeed == speed) Color(0xFF00E5FF) else Color.White,
                                fontSize = 14.sp
                            )
                            if (currentSpeed == speed) {
                                Text("✓", color = Color(0xFF00E5FF), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSpeedDialog = false }) { Text("Close", color = Color(0xFF94A3B8)) } },
            shape = RoundedCornerShape(16.dp)
        )
    }

    // Modal: Subtitles / Captions
    if (showSubtitleDialog) {
        val spuTracks = remember(mediaPlayer, userSelectedSpuTrackId, currentSpuTrackId) {
            val tracks = mediaPlayer.safeSpuTracks ?: emptyArray()
            val currentId = userSelectedSpuTrackId ?: currentSpuTrackId
            tracks.filter {
                it.id != -1 && !it.name.equals("Off", ignoreCase = true) && !it.name.equals("Disable", ignoreCase = true)
            }.map { TrackInfoItem(it.id, it.name, it.id == currentId) }
        }
        val isAnySubtitleSelected = (userSelectedSpuTrackId ?: currentSpuTrackId) != -1

        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            containerColor = Color(0xFF161A26),
            title = { Text("Captions / Subtitles", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                mediaPlayer.safeSetSpuTrack(-1)
                                userSelectedSpuTrackId = -1
                                currentSpuTrackId = -1
                                userManuallySelectedSubtitles = true
                                coroutineScope.launch(NonCancellable + Dispatchers.IO) {
                                    PlaybackTrackPreferences.saveSubtitleSelection(context, -1, "Off", -1)
                                }
                                showSubtitleDialog = false
                            }
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Disable",
                            color = if (!isAnySubtitleSelected) Color(0xFF00E5FF) else Color.White,
                            fontSize = 14.sp,
                            fontWeight = if (!isAnySubtitleSelected) FontWeight.Bold else FontWeight.Normal
                        )
                        if (!isAnySubtitleSelected) {
                            Text("✓", color = Color(0xFF00E5FF), fontWeight = FontWeight.Bold)
                        }
                    }

                    spuTracks.forEach { track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    mediaPlayer.safeSetSpuTrack(track.id)
                                    userSelectedSpuTrackId = track.id
                                    currentSpuTrackId = track.id
                                    userManuallySelectedSubtitles = true
                                    val activeIndex = spuTracks.indexOfFirst { it.id == track.id }
                                    coroutineScope.launch(NonCancellable + Dispatchers.IO) {
                                        PlaybackTrackPreferences.saveSubtitleSelection(context, track.id, track.name, activeIndex)
                                    }
                                    showSubtitleDialog = false
                                }
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = track.name,
                                color = if (track.isSelected) Color(0xFF00E5FF) else Color.White,
                                fontSize = 14.sp
                            )
                            if (track.isSelected) {
                                Text("✓", color = Color(0xFF00E5FF), fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    HorizontalDivider(color = Color(0xFF262A36), thickness = 0.8.dp, modifier = Modifier.padding(vertical = 8.dp))

                    // Font Size Stepper Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Subtitle Size",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    val newScale = (currentSubScale - 10).coerceAtLeast(60)
                                    currentSubScale = newScale
                                    coroutineScope.launch(NonCancellable + Dispatchers.IO) {
                                        PlaybackTrackPreferences.saveSubtitleScale(context, newScale)
                                    }
                                    triggerOsdBadge("Subtitle Size: $newScale%")
                                },
                                enabled = currentSubScale > 60,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Text(
                                    text = "-",
                                    color = if (currentSubScale > 60) Color.White else Color(0xFF64748B),
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Text(
                                text = "$currentSubScale%",
                                color = Color(0xFF00E5FF),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )

                            IconButton(
                                onClick = {
                                    val newScale = (currentSubScale + 10).coerceAtMost(200)
                                    currentSubScale = newScale
                                    coroutineScope.launch(NonCancellable + Dispatchers.IO) {
                                        PlaybackTrackPreferences.saveSubtitleScale(context, newScale)
                                    }
                                    triggerOsdBadge("Subtitle Size: $newScale%")
                                },
                                enabled = currentSubScale < 200,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Text(
                                    text = "+",
                                    color = if (currentSubScale < 200) Color.White else Color(0xFF64748B),
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSubtitleDialog = false }) { Text("Close", color = Color(0xFF94A3B8)) } },
            shape = RoundedCornerShape(16.dp)
        )
    }

    // Modal: Audio Tracks
    if (showAudioTrackDialog) {
        val audioTracks = remember(mediaPlayer, userSelectedAudioTrackId, currentAudioTrackId) {
            val tracks = mediaPlayer.safeAudioTracks ?: emptyArray()
            val currentId = userSelectedAudioTrackId ?: currentAudioTrackId
            tracks.map { TrackInfoItem(it.id, it.name, it.id == currentId) }
        }

        AlertDialog(
            onDismissRequest = { showAudioTrackDialog = false },
            containerColor = Color(0xFF161A26),
            title = { Text("Audio Track", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    if (audioTracks.isEmpty()) {
                        Text("No alternate audio tracks available.", color = Color(0xFF94A3B8), fontSize = 13.sp)
                    } else {
                        audioTracks.forEach { track ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        mediaPlayer.safeSetAudioTrack(track.id)
                                        userSelectedAudioTrackId = track.id
                                        currentAudioTrackId = track.id
                                        userManuallySelectedAudio = true
                                        coroutineScope.launch(NonCancellable + Dispatchers.IO) {
                                            PlaybackTrackPreferences.saveAudioSelection(context, track.id, track.name)
                                        }
                                        showAudioTrackDialog = false
                                    }
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = track.name,
                                    color = if (track.isSelected) Color(0xFF00E5FF) else Color.White,
                                    fontSize = 14.sp
                                )
                                if (track.isSelected) {
                                    Text("✓", color = Color(0xFF00E5FF), fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAudioTrackDialog = false }) { Text("Close", color = Color(0xFF94A3B8)) } },
            shape = RoundedCornerShape(16.dp)
        )
    }
}

@Composable
private fun StatsForNerdsOverlay(
    mediaPlayer: MediaPlayer,
    isBuffering: Boolean,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.widthIn(max = 280.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Black.copy(alpha = 0.8f)),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Color(0xFF2A3142))
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text("VIDEO STATS (LibVLC)", color = Color(0xFF00E5FF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            val currentRate = mediaPlayer.safeCall(1.0f) { rate }
            val currentTime = mediaPlayer.safeCall(0L) { time }
            val currentLength = mediaPlayer.safeCall(0L) { length }
            val currentAudio = mediaPlayer.safeAudioTrack
            val currentSpu = mediaPlayer.safeSpuTrack
            val isPlayingNow = mediaPlayer.safeCall(false) { isPlaying }
            StatText("Engine", "LibVLC (Native FFmpeg)")
            StatText("Speed", "${currentRate}x")
            StatText("Timecode", "${currentTime / 1000}s / ${currentLength / 1000}s")
            StatText("Audio Track", "$currentAudio")
            StatText("Subtitle Track", "$currentSpu")
            StatText("Player State", if (isBuffering) "Buffering/Loading" else if (isPlayingNow) "Playing" else "Paused/Stopped")
        }
    }
}

@Composable
private fun StatText(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = Color(0xFF94A3B8), fontSize = 10.sp)
        Text(value, color = Color.White, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
    }
}

private fun formatTimecode(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%02d:%02d", minutes, seconds)
    }
}
