package com.clotube.app.ui.components

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clotube.app.model.Episode
import com.clotube.app.data.PlaybackTrackPreferences
import com.clotube.app.ui.theme.*
import com.clotube.app.util.triggerClickHaptic
import com.clotube.app.util.triggerNavigationHaptic
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.annotation.OptIn
import androidx.media3.common.C as Media3C
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.util.Locale

private const val OVERLAY_TRACK_TYPE_AUDIO = 1
private const val OVERLAY_TRACK_TYPE_TEXT = 3

private data class OverlayMedia3Track(
    val flatIndex: Int,
    val mediaTrackGroup: TrackGroup,
    val trackIndex: Int,
    val name: String,
    val isSelected: Boolean
)

@OptIn(UnstableApi::class)
private fun extractOverlayTracks(tracks: Tracks, trackType: Int): List<OverlayMedia3Track> {
    val result = mutableListOf<OverlayMedia3Track>()
    var flatIdx = 0
    for (group in tracks.groups) {
        if (group.type != trackType) continue
        val mediaGroup = group.mediaTrackGroup
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val format = group.getTrackFormat(i)
            val lang = format.language?.trim().orEmpty()
            val label = format.label?.trim().orEmpty()
            val langName = if (lang.isNotBlank() && !lang.equals("und", ignoreCase = true)) {
                Locale.forLanguageTag(lang).getDisplayLanguage(Locale.ENGLISH).takeIf { it.isNotBlank() && !it.equals(lang, ignoreCase = true) }
            } else null
            val baseLabel = when {
                label.isNotBlank() -> label
                langName != null -> langName
                lang.isNotBlank() && !lang.equals("und", ignoreCase = true) -> lang.uppercase(Locale.ROOT)
                else -> "Track ${flatIdx + 1}"
            }
            val displayName = if (lang.isNotBlank() &&
                !lang.equals("und", ignoreCase = true) &&
                !baseLabel.contains(lang, ignoreCase = true)
            ) {
                "$baseLabel [$lang]"
            } else {
                baseLabel
            }
            result.add(
                OverlayMedia3Track(
                    flatIndex = flatIdx,
                    mediaTrackGroup = mediaGroup,
                    trackIndex = i,
                    name = displayName,
                    isSelected = group.isTrackSelected(i)
                )
            )
            flatIdx++
        }
    }
    return result
}

private fun ExoPlayer.overlayPositionMs(): Long {
    val pos = currentPosition
    return if (pos != Media3C.TIME_UNSET && pos >= 0L) pos else 0L
}

private fun ExoPlayer.overlayDurationMs(): Long {
    val dur = duration
    return if (dur != Media3C.TIME_UNSET && dur > 0L) dur else 0L
}

enum class VideoScaleMode(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    STRETCH("Stretch")
}

enum class SeekRippleDirection {
    FORWARD,
    BACKWARD
}

/**
 * Minimalist Cinema Player HUD matching Apple TV+ and Netflix.
 * Features:
 * - Edge-to-edge Top Action Bar with Episode Title and Quick Settings gear.
 * - Center Console with frosted glass Play/Pause spring circle and ±10s skip buttons.
 * - Floating Bottom Scrubber with cobalt/white track and monospace elapsed/countdown timestamps.
 * - 3.5s Inactivity Auto-Fade, single-tap HUD toggle, and double-tap ±10s seek ripple.
 */
@OptIn(ExperimentalMaterial3Api::class, UnstableApi::class)
@Composable
fun PlayerControlsOverlay(
    exoPlayer: ExoPlayer,
    durationMs: Long,
    currentPositionMs: Long,
    episodeTitle: String,
    onSeekTo: (Long) -> Unit,
    onClosePlayer: () -> Unit,
    onBackClick: () -> Unit = onClosePlayer,
    modifier: Modifier = Modifier,
    isBuffering: Boolean = false,
    isFullscreen: Boolean = false,
    onToggleFullscreen: (() -> Unit)? = null,
    nextEpisode: Episode? = null,
    onPlayNext: ((Episode) -> Unit)? = null,
    onScaleModeChanged: ((VideoScaleMode) -> Unit)? = null,
    seekStepSeconds: Int = 10,
    cinemaColorEnhancement: Boolean = false
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? Activity
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val coroutineScope = rememberCoroutineScope()
    val effectiveSeekStepSec = seekStepSeconds.coerceIn(5, 30)
    val seekStepMs = effectiveSeekStepSec * 1000L
    var showRemainingTime by rememberSaveable { mutableStateOf(false) }

    fun getSafeCurrentTime(): Long = exoPlayer.overlayPositionMs().takeIf { it > 0L } ?: currentPositionMs

    val defaultToggleFullscreen: () -> Unit = {
        activity?.let { act ->
            act.requestedOrientation = if (isLandscape) {
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
    }
    val handleToggleFullscreen = onToggleFullscreen ?: defaultToggleFullscreen

    var isVisible by remember { mutableStateOf(true) }
    var internalBuffering by remember { mutableStateOf(isBuffering) }
    LaunchedEffect(isBuffering) {
        internalBuffering = isBuffering
    }
    val effectiveBuffering = isBuffering || internalBuffering

    var isPlaying by remember { mutableStateOf(exoPlayer.isPlaying) }
    var isPlaybackEnded by remember { mutableStateOf(false) }
    var hasStartedOnce by remember { mutableStateOf(false) }
    var hideJob by remember { mutableStateOf<Job?>(null) }
    var showQuickSettingsSheet by remember { mutableStateOf(false) }
    var currentScaleMode by remember { mutableStateOf(VideoScaleMode.FIT) }
    var lastAppliedScaleMode by remember { mutableStateOf<VideoScaleMode?>(null) }

    LaunchedEffect(currentScaleMode) {
        if (lastAppliedScaleMode == null) {
            lastAppliedScaleMode = currentScaleMode
            return@LaunchedEffect
        }
        if (lastAppliedScaleMode == currentScaleMode) return@LaunchedEffect
        lastAppliedScaleMode = currentScaleMode
        onScaleModeChanged?.invoke(currentScaleMode)
    }

    // Quick Double-Tap Seek Ripple Animation
    var seekRippleDirection by remember { mutableStateOf<SeekRippleDirection?>(null) }
    var seekRippleTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(seekRippleTrigger) {
        if (seekRippleTrigger > 0) {
            delay(650)
            seekRippleDirection = null
        }
    }

    // Local dragging state isolation: decouples slider thumb & timestamps from player events
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var playbackPositionMs by remember(currentPositionMs) { mutableLongStateOf(currentPositionMs) }

    val totalDurationMs = if (durationMs > 0L) durationMs else exoPlayer.overlayDurationMs().coerceAtLeast(1L)
    val currentTimeMs = playbackPositionMs

    val actualFraction = if (totalDurationMs > 0L) {
        (currentTimeMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val displayFraction = if (isDragging) dragFraction else actualFraction
    val displayedCurrentTimeMs = if (isDragging) {
        (dragFraction * totalDurationMs).toLong()
    } else currentTimeMs

    fun resetTimer() {
        hideJob?.cancel()
        if (!effectiveBuffering && isPlaying && !isDragging && !showQuickSettingsSheet) {
            hideJob = coroutineScope.launch {
                delay(3500)
                isVisible = false
            }
        }
    }

    LaunchedEffect(isVisible, isPlaying, effectiveBuffering, isDragging, showQuickSettingsSheet) {
        if (isVisible && !effectiveBuffering) {
            resetTimer()
        } else {
            hideJob?.cancel()
        }
    }

    BackHandler(enabled = true) {
        if (isLandscape) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            onClosePlayer()
        }
    }

    // Media3 Event Synchronization with Dragging Isolation
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> internalBuffering = true
                    Player.STATE_READY -> {
                        internalBuffering = false
                        isPlaybackEnded = false
                    }
                    Player.STATE_ENDED -> {
                        isPlaying = false
                        isPlaybackEnded = true
                        internalBuffering = false
                    }
                    Player.STATE_IDLE -> {
                        isPlaying = false
                        internalBuffering = false
                    }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) {
                    isPlaybackEnded = false
                    hasStartedOnce = true
                    internalBuffering = false
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                internalBuffering = false
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
        }
    }

    LaunchedEffect(exoPlayer, isDragging) {
        while (true) {
            delay(300L)
            if (!isDragging && exoPlayer.isPlaying) {
                playbackPositionMs = exoPlayer.overlayPositionMs()
            }
        }
    }

    fun seekDelta(deltaMs: Long) {
        view.triggerClickHaptic()
        val current = playbackPositionMs
        val target = (current + deltaMs).coerceIn(0L, totalDurationMs)
        playbackPositionMs = target
        onSeekTo(target)
        resetTimer()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(seekStepMs) {
                detectTapGestures(
                    onTap = {
                        isVisible = !isVisible
                        if (isVisible && !effectiveBuffering) resetTimer() else hideJob?.cancel()
                    },
                    onDoubleTap = { offset ->
                        val isLeft = offset.x < size.width / 2f
                        if (isLeft) {
                            seekDelta(-seekStepMs)
                            seekRippleDirection = SeekRippleDirection.BACKWARD
                            seekRippleTrigger++
                        } else {
                            seekDelta(seekStepMs)
                            seekRippleDirection = SeekRippleDirection.FORWARD
                            seekRippleTrigger++
                        }
                    }
                )
            }
    ) {
        // Subtle non-blocking cinema warmth tint overlay when enabled
        if (cinemaColorEnhancement) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x0AFFD8A8))
            )
        }

        // Double-Tap Seek Ripple Animation
        AnimatedVisibility(
            visible = seekRippleDirection != null,
            enter = fadeIn(tween(100)),
            exit = fadeOut(tween(300)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                if (seekRippleDirection == SeekRippleDirection.BACKWARD) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(0.42f)
                            .align(Alignment.CenterStart)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0x55FFFFFF), Color.Transparent)
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = when (effectiveSeekStepSec) {
                                    5 -> Icons.Default.Replay5
                                    30 -> Icons.Default.Replay30
                                    else -> Icons.Default.Replay10
                                },
                                contentDescription = "Rewind $effectiveSeekStepSec seconds",
                                tint = Color.White,
                                modifier = Modifier.size(46.dp)
                            )
                            Text(
                                text = "-${effectiveSeekStepSec}s",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else if (seekRippleDirection == SeekRippleDirection.FORWARD) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(0.42f)
                            .align(Alignment.CenterEnd)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color.Transparent, Color(0x55FFFFFF))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = when (effectiveSeekStepSec) {
                                    5 -> Icons.Default.Forward5
                                    30 -> Icons.Default.Forward30
                                    else -> Icons.Default.Forward10
                                },
                                contentDescription = "Forward $effectiveSeekStepSec seconds",
                                tint = Color.White,
                                modifier = Modifier.size(46.dp)
                            )
                            Text(
                                text = "+${effectiveSeekStepSec}s",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Centered Buffering Indicator when HUD is hidden
        if (effectiveBuffering && !isVisible) {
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

        // HUD Controls Container
        AnimatedVisibility(
            visible = isVisible || isDragging,
            enter = fadeIn(animationSpec = tween(240, easing = AppleTvMotion.SmoothOutEasing)),
            exit = fadeOut(animationSpec = tween(320, easing = AppleTvMotion.FastExitEasing)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0xD9000000),
                                Color(0x40000000),
                                Color(0xD9000000)
                            )
                        )
                    )
            ) {
                // ========================================================
                // 1. TOP ACTION BAR
                // ========================================================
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
                        ) { resetTimer() },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Left: Back button + Title
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val backInteractionSource = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = {
                                view.triggerNavigationHaptic()
                                resetTimer()
                                if (isLandscape) {
                                    activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                } else {
                                    onClosePlayer()
                                }
                            },
                            interactionSource = backInteractionSource,
                            modifier = Modifier
                                .appleTvPressable(backInteractionSource, pressedScale = 0.88f)
                                .size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Text(
                            text = episodeTitle,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Right: Quick Settings + Fullscreen toggle
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val settingsInteractionSource = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = {
                                view.triggerClickHaptic()
                                resetTimer()
                                showQuickSettingsSheet = true
                            },
                            interactionSource = settingsInteractionSource,
                            modifier = Modifier
                                .appleTvPressable(settingsInteractionSource, pressedScale = 0.88f)
                                .size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Playback Settings",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        val fullscreenInteractionSource = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = {
                                view.triggerClickHaptic()
                                resetTimer()
                                handleToggleFullscreen()
                            },
                            interactionSource = fullscreenInteractionSource,
                            modifier = Modifier
                                .appleTvPressable(fullscreenInteractionSource, pressedScale = 0.88f)
                                .size(40.dp)
                        ) {
                            Icon(
                                imageVector = if (isLandscape || isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                contentDescription = if (isLandscape || isFullscreen) "Exit Fullscreen" else "Enter Fullscreen",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                // ========================================================
                // 2. CENTER CONSOLE CONTROLS
                // ========================================================
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { resetTimer() },
                    horizontalArrangement = Arrangement.spacedBy(36.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Rewind by configured seekStepSeconds
                    val rewindInteractionSource = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = { seekDelta(-seekStepMs) },
                        interactionSource = rewindInteractionSource,
                        modifier = Modifier
                            .appleTvPressable(rewindInteractionSource, pressedScale = 0.88f)
                            .size(44.dp)
                    ) {
                        Icon(
                            imageVector = when (effectiveSeekStepSec) {
                                5 -> Icons.Default.Replay5
                                30 -> Icons.Default.Replay30
                                else -> Icons.Default.Replay10
                            },
                            contentDescription = "Rewind ${effectiveSeekStepSec}s",
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    // Center Play/Pause Floating Icon
                    val playPauseInteractionSource = remember { MutableInteractionSource() }

                    Box(
                        modifier = Modifier
                            .appleTvPressable(playPauseInteractionSource, pressedScale = 0.88f)
                            .size(64.dp)
                            .clickable(
                                interactionSource = playPauseInteractionSource,
                                indication = null,
                                enabled = !effectiveBuffering
                            ) {
                                view.triggerClickHaptic()
                                resetTimer()
                                if (exoPlayer.isPlaying) {
                                    isPlaying = false
                                    exoPlayer.pause()
                                } else {
                                    val totalDur = if (totalDurationMs > 0L) totalDurationMs else exoPlayer.overlayDurationMs()
                                    val isEofOrEnded = isPlaybackEnded ||
                                            exoPlayer.playbackState == Player.STATE_ENDED ||
                                            (!exoPlayer.isPlaying && exoPlayer.overlayPositionMs() <= 0L && hasStartedOnce) ||
                                            (totalDur > 0L && currentTimeMs >= totalDur - 1500L)
                                    if (isEofOrEnded) {
                                        val startMs = if (totalDur > 0L && currentTimeMs >= totalDur - 5000L) 0L else currentTimeMs.coerceAtLeast(0L)
                                        playbackPositionMs = startMs
                                        isPlaybackEnded = false
                                        isPlaying = true
                                        onSeekTo(startMs)
                                    } else {
                                        isPlaying = true
                                        exoPlayer.play()
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (effectiveBuffering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(44.dp),
                                color = Color.White,
                                strokeWidth = 3.dp
                            )
                        } else {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    }

                    // Forward by configured seekStepSeconds
                    val forwardInteractionSource = remember { MutableInteractionSource() }
                    IconButton(
                        onClick = { seekDelta(seekStepMs) },
                        interactionSource = forwardInteractionSource,
                        modifier = Modifier
                            .appleTvPressable(forwardInteractionSource, pressedScale = 0.88f)
                            .size(44.dp)
                    ) {
                        Icon(
                            imageVector = when (effectiveSeekStepSec) {
                                5 -> Icons.Default.Forward5
                                30 -> Icons.Default.Forward30
                                else -> Icons.Default.Forward10
                            },
                            contentDescription = "Forward ${effectiveSeekStepSec}s",
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }

                // ========================================================
                // 3. FLOATING BOTTOM SCRUBBER HUD (Inline [Current] [Scrubber] [Total / -Remaining])
                // ========================================================
                val bottomBarModifier = if (isFullscreen) {
                    Modifier
                        .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                        .padding(horizontal = 20.dp, vertical = 6.dp)
                } else {
                    Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .then(bottomBarModifier)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { resetTimer() },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatTime(displayedCurrentTimeMs),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        softWrap = false
                    )

                    Slider(
                        value = displayFraction,
                        onValueChange = { frac ->
                            resetTimer()
                            isDragging = true
                            dragFraction = frac.coerceIn(0f, 1f)
                        },
                        onValueChangeFinished = {
                            val targetMs = (dragFraction * totalDurationMs).toLong()
                            onSeekTo(targetMs)
                            playbackPositionMs = targetMs
                            isDragging = false
                            resetTimer()
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = AccentBlue,
                            inactiveTrackColor = Color(0x33FFFFFF)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                            .height(if (isFullscreen) 36.dp else 32.dp)
                    )

                    val remainingMs = (totalDurationMs - displayedCurrentTimeMs).coerceAtLeast(0L)
                    val remainingFormatted = if (totalDurationMs > 0L) "-${formatTime(remainingMs)}" else "--:--"
                    val rightTimeText = if (showRemainingTime) {
                        remainingFormatted
                    } else if (totalDurationMs > 0L) {
                        formatTime(totalDurationMs)
                    } else {
                        "--:--"
                    }
                    val timeInteractionSource = remember { MutableInteractionSource() }
                    val rightMinWidth = if (totalDurationMs >= 3_600_000L) 60.dp else 44.dp

                    Box(
                        modifier = Modifier
                            .widthIn(min = rightMinWidth)
                            .clickable(
                                interactionSource = timeInteractionSource,
                                indication = null
                            ) {
                                showRemainingTime = !showRemainingTime
                                resetTimer()
                            }
                            .padding(horizontal = 2.dp, vertical = 4.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Text(
                            text = rightTimeText,
                            color = if (showRemainingTime) Color(0xFFFFFFFF) else Color(0xFFCBD5E1),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // Next Episode Auto-Play Card
                if (nextEpisode != null) {
                    NextEpisodeCountdownCard(
                        currentPositionMs = displayedCurrentTimeMs,
                        durationMs = totalDurationMs,
                        isPlaying = isPlaying,
                        nextEpisode = nextEpisode,
                        onPlayNext = { ep -> onPlayNext?.invoke(ep) },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                            .padding(end = 16.dp, bottom = 80.dp),
                        isScrubbing = isDragging
                    )
                }
            }
        }
    }

    // ========================================================
    // QUICK SETTINGS MODAL BOTTOM SHEET
    // ========================================================
    if (showQuickSettingsSheet) {
        PlayerQuickSettingsSheet(
            exoPlayer = exoPlayer,
            currentSpeed = exoPlayer.playbackParameters.speed.takeIf { it > 0f } ?: 1.0f,
            onSpeedChange = { newRate ->
                exoPlayer.setPlaybackSpeed(newRate)
            },
            currentScaleMode = currentScaleMode,
            onScaleModeChange = { newMode ->
                currentScaleMode = newMode
            },
            onDismiss = {
                showQuickSettingsSheet = false
                resetTimer()
            }
        )
    }
}

/**
 * Sleek glass modal bottom sheet containing audio, subtitles, speed, and aspect ratio controls.
 */
@OptIn(ExperimentalMaterial3Api::class, UnstableApi::class)
@Composable
fun PlayerQuickSettingsSheet(
    exoPlayer: ExoPlayer,
    currentSpeed: Float,
    onSpeedChange: (Float) -> Unit,
    currentScaleMode: VideoScaleMode,
    onScaleModeChange: (VideoScaleMode) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var trackRevision by remember { mutableIntStateOf(0) }
    val audioTracks = remember(trackRevision, exoPlayer.currentTracks) {
        extractOverlayTracks(exoPlayer.currentTracks, OVERLAY_TRACK_TYPE_AUDIO)
    }
    val spuTracks = remember(trackRevision, exoPlayer.currentTracks) {
        extractOverlayTracks(exoPlayer.currentTracks, OVERLAY_TRACK_TYPE_TEXT)
    }
    val isSubtitleDisabled = exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(OVERLAY_TRACK_TYPE_TEXT) ||
        spuTracks.none { it.isSelected }
    var selectedAudioTrackId by remember(audioTracks) {
        mutableIntStateOf(audioTracks.firstOrNull { it.isSelected }?.flatIndex ?: -1)
    }
    var selectedSubtitleTrackId by remember(spuTracks, isSubtitleDisabled) {
        mutableIntStateOf(if (isSubtitleDisabled) -1 else spuTracks.firstOrNull { it.isSelected }?.flatIndex ?: -1)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xF210131B),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color(0x33FFFFFF))
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 36.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Playback Settings",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = Color(0xFF94A3B8)
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 1. Audio Stream Selector
            Text(
                text = "AUDIO STREAM",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                color = Color(0xFF64748B)
            )
            Spacer(modifier = Modifier.height(8.dp))
            if (audioTracks.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(audioTracks) { track ->
                        val isSelected = (track.flatIndex == selectedAudioTrackId)
                        QuickSettingChip(
                            label = track.name,
                            isSelected = isSelected,
                            onClick = {
                                selectedAudioTrackId = track.flatIndex
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .setOverrideForType(TrackSelectionOverride(track.mediaTrackGroup, track.trackIndex))
                                    .build()
                                trackRevision++
                                coroutineScope.launch(kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO) {
                                    PlaybackTrackPreferences.saveAudioSelection(context, track.flatIndex, track.name)
                                }
                            }
                        )
                    }
                }
            } else {
                Text(
                    text = "Default Audio Stream",
                    fontSize = 13.sp,
                    color = Color(0xFF94A3B8)
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 2. Subtitle Selector
            Text(
                text = "SUBTITLES",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                color = Color(0xFF64748B)
            )
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    QuickSettingChip(
                        label = "Off",
                        isSelected = (selectedSubtitleTrackId == -1),
                        onClick = {
                            selectedSubtitleTrackId = -1
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .clearOverridesOfType(OVERLAY_TRACK_TYPE_TEXT)
                                .setTrackTypeDisabled(OVERLAY_TRACK_TYPE_TEXT, true)
                                .build()
                            trackRevision++
                            coroutineScope.launch(kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO) {
                                PlaybackTrackPreferences.saveSubtitleSelection(context, -1, "Off", -1)
                            }
                        }
                    )
                }
                items(spuTracks) { track ->
                    val isSelected = (track.flatIndex == selectedSubtitleTrackId)
                    QuickSettingChip(
                        label = track.name,
                        isSelected = isSelected,
                        onClick = {
                            selectedSubtitleTrackId = track.flatIndex
                            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                .buildUpon()
                                .setTrackTypeDisabled(OVERLAY_TRACK_TYPE_TEXT, false)
                                .setOverrideForType(TrackSelectionOverride(track.mediaTrackGroup, track.trackIndex))
                                .build()
                            trackRevision++
                            coroutineScope.launch(kotlinx.coroutines.NonCancellable + kotlinx.coroutines.Dispatchers.IO) {
                                PlaybackTrackPreferences.saveSubtitleSelection(context, track.flatIndex, track.name, track.flatIndex)
                            }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 3. Playback Speed
            Text(
                text = "PLAYBACK SPEED",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                color = Color(0xFF64748B)
            )
            Spacer(modifier = Modifier.height(8.dp))
            val speedOptions = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                speedOptions.forEach { speed ->
                    val isSelected = kotlin.math.abs(currentSpeed - speed) < 0.05f
                    val label = if (speed == 1.0f) "1.0x" else "${speed}x"
                    QuickSettingChip(
                        label = label,
                        isSelected = isSelected,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onSpeedChange(speed)
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 4. Aspect Ratio Toggle (Fit / Fill / Stretch)
            Text(
                text = "ASPECT RATIO",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                color = Color(0xFF64748B)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                VideoScaleMode.entries.forEach { mode ->
                    val isSelected = (mode == currentScaleMode)
                    QuickSettingChip(
                        label = mode.label,
                        isSelected = isSelected,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onScaleModeChange(mode)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun QuickSettingChip(
    label: String,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) AccentBlue else Color(0xFF181C26),
        border = if (isSelected) null else BorderStroke(1.dp, Color(0x14FFFFFF)),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isSelected) Color.White else Color(0xFF94A3B8),
                maxLines = 1
            )
        }
    }
}

private fun formatTime(ms: Long): String {
    val sec = (ms / 1000).coerceAtLeast(0)
    val h = sec / 3600
    val m = (sec % 3600) / 60
    val s = sec % 60
    return if (h > 0) {
        String.format(java.util.Locale.US, "%02d:%02d:%02d", h, m, s)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", m, s)
    }
}
