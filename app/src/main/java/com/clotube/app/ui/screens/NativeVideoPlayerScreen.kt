package com.clotube.app.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.viewModelScope
import com.clotube.app.data.AppSettingsPreferences
import com.clotube.app.data.SequenceManager
import com.clotube.app.model.VideoItem
import com.clotube.app.ui.components.ClotubeVideoPlayer
import com.clotube.app.viewmodel.VideoViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun NativeVideoPlayerScreen(
    fileId: String,
    viewModel: VideoViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    var activeFileId by remember(fileId) { mutableStateOf(fileId) }

    val movie = remember(activeFileId) {
        viewModel.getMovieById(activeFileId) ?: if (activeFileId.isNotBlank()) {
            VideoItem(id = activeFileId, title = "Movie")
        } else null
    }
    val movieTitle = remember(movie) {
        movie?.title?.ifBlank { null } ?: movie?.displayTitle?.ifBlank { null } ?: "Movie"
    }
    val sequences by viewModel.sequencesState.collectAsState()
    val nextSequenceMatch = remember(activeFileId, movieTitle, sequences) {
        SequenceManager.findNextInAnySequence(context, activeFileId, movieTitle)
    }

    var resumePositionMs by remember(activeFileId) { mutableLongStateOf(0L) }
    var isReadyToPlay by remember(activeFileId) { mutableStateOf(false) }
    var lastValidPositionMs by remember(activeFileId) { mutableLongStateOf(0L) }
    var lastValidDurationMs by remember(activeFileId) { mutableLongStateOf(movie?.durationMs ?: 0L) }
    var hasCommittedCompletion by remember(activeFileId) { mutableStateOf(false) }

    val toggleFullscreen: () -> Unit = {
        activity?.let { act ->
            act.requestedOrientation = if (isLandscape) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
    }

    // 1. Resolve resume position from DataStore before mounting player
    LaunchedEffect(activeFileId) {
        if (activeFileId.isBlank()) {
            onNavigateBack()
            return@LaunchedEffect
        }
        try {
            viewModel.stopAndReleaseCurrentPlayer()
        } catch (_: Throwable) {}

        val settings = AppSettingsPreferences.getSnapshot(context)
        resumePositionMs = if (settings.resumePlayback) {
            try {
                viewModel.playbackHistoryManager.getResumePosition(activeFileId)
            } catch (_: Throwable) {
                0L
            }
        } else {
            0L
        }
        if (resumePositionMs > 0L) {
            lastValidPositionMs = resumePositionMs
        }

        val movieThumb = movie?.thumbnailUrl?.takeIf { it.isNotBlank() } ?: movie?.fallbackThumbnailUrl
        val knownDurationMs = maxOf(
            movie?.durationMs ?: 0L,
            viewModel.playbackHistoryManager.getProgressSync(activeFileId)?.durationMs ?: 0L
        )
        if (knownDurationMs > 0L) {
            lastValidDurationMs = maxOf(lastValidDurationMs, knownDurationMs)
        }

        if (settings.resumePlayback && knownDurationMs > 1000L && resumePositionMs > 1000L && resumePositionMs < (knownDurationMs * 0.90f)) {
            try {
                viewModel.playbackHistoryManager.saveMoviePlaybackState(
                    fileId = activeFileId,
                    title = movieTitle,
                    positionMs = resumePositionMs,
                    durationMs = knownDurationMs,
                    thumbnailUrl = movieThumb
                )
            } catch (_: Throwable) {}
        }

        isReadyToPlay = true
    }

    fun persistProgressAndStop() {
        val finalPos = lastValidPositionMs
        val finalDur = lastValidDurationMs.coerceAtLeast(movie?.durationMs ?: 0L)
        if (finalPos > 0L) lastValidPositionMs = finalPos
        if (finalDur > 0L) lastValidDurationMs = maxOf(lastValidDurationMs, finalDur)

        val movieThumb = movie?.thumbnailUrl?.takeIf { it.isNotBlank() } ?: movie?.fallbackThumbnailUrl
        if (finalDur > 0L && finalPos >= (finalDur * 0.90f)) {
            if (!hasCommittedCompletion) {
                hasCommittedCompletion = true
                CoroutineScope(Dispatchers.IO + NonCancellable).launch {
                    try {
                        viewModel.playbackHistoryManager.markCompleted(
                            fileId = activeFileId,
                            title = movieTitle,
                            durationMs = finalDur,
                            isSeries = false,
                            thumbnailUrl = movieThumb
                        )
                        com.clotube.app.data.DriveSyncWorker.enqueue(context.applicationContext)
                    } catch (_: Throwable) {}
                }
            }
        } else if (finalPos > 1000L && finalDur > 0L) {
            CoroutineScope(Dispatchers.IO + NonCancellable).launch {
                try {
                    viewModel.playbackHistoryManager.saveMoviePlaybackState(
                        fileId = activeFileId,
                        title = movieTitle,
                        positionMs = finalPos,
                        durationMs = finalDur,
                        thumbnailUrl = movieThumb
                    )
                } catch (_: Throwable) {}
            }
        }
        try {
            viewModel.stopAndReleaseCurrentPlayer()
        } catch (_: Throwable) {}
    }

    val handleExit = {
        persistProgressAndStop()
        onNavigateBack()
    }

    // 3. Save progress on back navigation / disposal safely
    DisposableEffect(activeFileId) {
        onDispose {
            persistProgressAndStop()
        }
    }

    // Restore portrait orientation and system bars only when leaving NativeVideoPlayerScreen
    DisposableEffect(Unit) {
        val window = activity?.window
        val insets = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            insets?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    BackHandler {
        if (isLandscape) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            handleExit()
        }
    }

    if (isReadyToPlay && movie != null) {
        ClotubeVideoPlayer(
            episode = null,
            movie = movie,
            viewModel = viewModel,
            startPositionMs = resumePositionMs,
            nextSequenceMatch = nextSequenceMatch,
            onPlaySequenceNext = { nextStep ->
                if (nextStep.driveFileId.isNotBlank()) {
                    persistProgressAndStop()
                    isReadyToPlay = false
                    activeFileId = nextStep.driveFileId
                } else {
                    Toast.makeText(
                        context,
                        "${nextStep.title} is not in Drive yet",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onClosePlayer = {
                if (isLandscape) {
                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                } else {
                    handleExit()
                }
            },
            onToggleFullscreen = toggleFullscreen,
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        )
    }
}
