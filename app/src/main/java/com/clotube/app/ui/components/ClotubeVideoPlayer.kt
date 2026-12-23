package com.clotube.app.ui.components

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Log
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionOff
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Replay30
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C as Media3C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import coil.compose.AsyncImage
import com.clotube.app.ClotubeApp
import com.clotube.app.R
import com.clotube.app.auth.TokenRefreshProvider
import com.clotube.app.data.AppSettingsPreferences
import com.clotube.app.data.AppSettingsState
import com.clotube.app.data.NextSequenceStepMatch
import com.clotube.app.data.PlaybackTrackPreferences
import com.clotube.app.data.SequenceStep
import com.clotube.app.data.TrackPreferenceState
import com.clotube.app.media.BluetoothAudioKeepAlive
import com.clotube.app.media.ClotubeAudioFocusManager
import com.clotube.app.media.ClotubeMedia3Factory
import com.clotube.app.media.ClotubeMediaSessionManager
import com.clotube.app.media.DriveBlockCache
import com.clotube.app.media.NetworkMonitor
import com.clotube.app.media.PipPlaybackController
import com.clotube.app.media.StreamHttpDiagnostics
import com.clotube.app.model.Episode
import com.clotube.app.model.ExternalSubtitleTrack
import com.clotube.app.player.DriveMediaSourceFactory
import com.clotube.app.ui.theme.AccentBlue
import com.clotube.app.ui.theme.SurfaceBorder
import com.clotube.app.ui.theme.SurfaceElevated
import com.clotube.app.ui.theme.TextPrimary
import com.clotube.app.ui.theme.TextSecondary
import com.clotube.app.util.triggerNavigationHaptic
import com.clotube.app.viewmodel.VideoViewModel
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderManager
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.DecoderMode
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.roundToInt

// Media3 C track type / index constants (avoids shadowing by local androidx.media3.common.C stub)
private const val MEDIA3_TRACK_TYPE_AUDIO = 1
private const val MEDIA3_TRACK_TYPE_TEXT = 3
private const val MEDIA3_INDEX_UNSET = -1
private const val MEDIA3_SELECTION_FLAG_DEFAULT = 1

@androidx.annotation.Keep
data class TrackInfoItem(val id: Int, val name: String, val isSelected: Boolean)

private data class Media3TrackOption(
    val flatIndex: Int,
    val mediaTrackGroup: TrackGroup,
    val trackIndex: Int,
    val name: String,
    val language: String,
    val id: String,
    val isSelected: Boolean
)

fun calculateSafeSeekTargetMs(fraction: Float, totalDuration: Long): Long {
    if (totalDuration <= 0L) return 0L
    val rawTargetMs = (fraction * totalDuration).toLong()
    val maxSafeBoundaryMs = (totalDuration - 3000L).coerceAtLeast(0L)
    return rawTargetMs.coerceIn(0L, maxSafeBoundaryMs)
}

private val SUPPORTED_LOCAL_SUB_EXTENSIONS = setOf("srt", "ass", "vtt", "sub", "ssa")
private const val MAX_LOCAL_SUBTITLE_BYTES = 15L * 1024L * 1024L // 15 MB guard

private data class LocalSubtitleFile(
    val file: File,
    val displayName: String,
    val extension: String
)

private suspend fun stageLocalSubtitleFile(
    context: Context,
    uri: Uri
): Result<LocalSubtitleFile> = withContext(Dispatchers.IO) {
    runCatching {
        val resolver = context.contentResolver
        var resolvedName: String? = null
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) resolvedName = cursor.getString(idx)
            }
        }
        val displayName = resolvedName?.trim()?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.trim()?.takeIf { it.isNotBlank() }
            ?: "subtitle.srt"
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in SUPPORTED_LOCAL_SUB_EXTENSIONS) {
            throw IllegalArgumentException("Unsupported subtitle format")
        }

        val subDir = File(context.cacheDir, "external_subs").apply {
            if (!exists()) mkdirs()
        }
        val sanitizedName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val destFile = File(subDir, sanitizedName)
        if (destFile.exists()) destFile.delete()

        val inputStream = resolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to read selected subtitle file")
        inputStream.use { input ->
            FileOutputStream(destFile).use { output ->
                val buffer = ByteArray(8192)
                var totalRead = 0L
                while (true) {
                    val bytes = input.read(buffer)
                    if (bytes <= 0) break
                    totalRead += bytes
                    if (totalRead > MAX_LOCAL_SUBTITLE_BYTES) {
                        throw IllegalStateException("Selected file exceeds 15 MB limit")
                    }
                    output.write(buffer, 0, bytes)
                }
            }
        }
        LocalSubtitleFile(file = destFile, displayName = displayName, extension = ext)
    }
}

private fun inferLocalSubtitleMimeType(ext: String): String = when (ext.lowercase(Locale.ROOT)) {
    "vtt" -> MimeTypes.TEXT_VTT
    "ass", "ssa" -> MimeTypes.TEXT_SSA
    else -> MimeTypes.APPLICATION_SUBRIP
}

private fun inferSubtitleMimeType(sub: ExternalSubtitleTrack): String {
    if (sub.mimeType.isNotBlank()) return sub.mimeType
    val lowerName = sub.fileName.lowercase(Locale.ROOT)
    return when {
        lowerName.endsWith(".vtt") -> MimeTypes.TEXT_VTT
        lowerName.endsWith(".ass") || lowerName.endsWith(".ssa") -> MimeTypes.TEXT_SSA
        lowerName.endsWith(".ttml") || lowerName.endsWith(".xml") -> MimeTypes.APPLICATION_TTML
        else -> MimeTypes.APPLICATION_SUBRIP
    }
}

private fun buildMediaItemWithSubtitles(
    mediaId: String,
    uri: Uri,
    externalSubtitles: List<ExternalSubtitleTrack>
): MediaItem {
    val builder = MediaItem.Builder()
        .setMediaId(mediaId)
        .setUri(uri)

    val subtitleConfigs = externalSubtitles.mapNotNull { sub ->
        val subUri = sub.streamUri.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
            ?: sub.fileId.takeIf { it.isNotBlank() }?.let { DriveMediaSourceFactory.buildDriveStreamUri(it) }
            ?: return@mapNotNull null

        MediaItem.SubtitleConfiguration.Builder(subUri)
            .setMimeType(inferSubtitleMimeType(sub))
            .setLanguage(sub.languageCode.takeIf { it.isNotBlank() })
            .setLabel(sub.label.ifBlank { sub.fileName }.takeIf { it.isNotBlank() })
            .setId(sub.fileId.takeIf { it.isNotBlank() })
            .build()
    }
    if (subtitleConfigs.isNotEmpty()) {
        builder.setSubtitleConfigurations(subtitleConfigs)
    }
    return builder.build()
}

@OptIn(UnstableApi::class)
private fun extractMedia3Tracks(tracks: Tracks, trackType: Int): List<Media3TrackOption> {
    val result = mutableListOf<Media3TrackOption>()
    var flatIdx = 0
    for (group in tracks.groups) {
        if (group.type != trackType) continue
        val mediaGroup = group.mediaTrackGroup
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val format = group.getTrackFormat(i)
            val lang = format.language?.trim().orEmpty()
            val label = format.label?.trim().orEmpty()
            val id = format.id?.trim().orEmpty()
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
                Media3TrackOption(
                    flatIndex = flatIdx,
                    mediaTrackGroup = mediaGroup,
                    trackIndex = i,
                    name = displayName,
                    language = lang,
                    id = id,
                    isSelected = group.isTrackSelected(i)
                )
            )
            flatIdx++
        }
    }
    return result
}

private const val BINGE_WATCHDOG_TAG = "ClotubeBingeWatchdog"
private const val TOKEN_MAX_AGE_FOR_LOAD_MS = 45 * 60_000L
private const val TOKEN_MAX_AGE_FOR_STALL_REFRESH_MS = 35 * 60_000L
private const val INITIAL_STALL_TIMEOUT_MS = 15_000L
private const val MID_PLAYBACK_STALL_TIMEOUT_MS = 15_000L
private const val WATCHDOG_ACTIVE_BYTE_GRACE_MS = 8_000L
private const val WATCHDOG_DEAD_SOCKET_TIMEOUT_MS = 15_000L
private const val WATCHDOG_HARD_CAP_TIMEOUT_MS = 90_000L
private const val WATCHDOG_DEFER_LOG_INTERVAL_MS = 10_000L
private const val WATCHDOG_POLL_INTERVAL_MS = 1_000L
private const val BUFFER_GROWTH_PROGRESS_MS = 500L
private const val CONTINUOUS_PROGRESS_RESET_MS = 10_000L
private const val MAX_STALL_ATTEMPTS = 3

private val hdrHwExtractorMediaIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

@androidx.annotation.Keep
private class EpisodeFallbackState {
    var usedExtractorFallback by mutableStateOf(false)
    var usedDecoderFallback by mutableStateOf(false)
    var usedAuthRetry by mutableStateOf(false)
    var usedLengthOverrideFallback by mutableStateOf(false)
    var disableLengthOverride by mutableStateOf(false)

    fun reset() {
        usedExtractorFallback = false
        usedDecoderFallback = false
        usedAuthRetry = false
        usedLengthOverrideFallback = false
        disableLengthOverride = false
    }
}

private fun isTokenMissingOrStale(maxAgeMs: Long = TOKEN_MAX_AGE_FOR_LOAD_MS): Boolean {
    val cached = ClotubeApp.cachedBearerToken
    if (cached.isNullOrBlank()) return true
    val ts = ClotubeApp.cachedBearerTokenTimestampMs
    if (ts <= 0L) return true
    return (System.currentTimeMillis() - ts) >= maxAgeMs
}

private suspend fun ensureFreshDriveToken(
    provider: TokenRefreshProvider,
    maxAgeMs: Long = TOKEN_MAX_AGE_FOR_LOAD_MS
): String? {
    val cached = ClotubeApp.cachedBearerToken
    val ts = ClotubeApp.cachedBearerTokenTimestampMs
    val ageMs = if (ts > 0L) System.currentTimeMillis() - ts else Long.MAX_VALUE
    if (!cached.isNullOrBlank() && ageMs < maxAgeMs) {
        return cached
    }
    val forceRefresh = !cached.isNullOrBlank() && ageMs >= maxAgeMs
    val resolved = provider.getValidAccessToken(forceRefresh)?.takeIf { it.isNotBlank() }
    if (resolved != null) {
        val resolvedTs = ClotubeApp.cachedBearerTokenTimestampMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        val resolvedSrc = ClotubeApp.cachedBearerTokenSource.takeIf { it != "NONE" } ?: "GMS"
        ClotubeApp.updateCachedBearerToken(resolved, resolvedSrc, resolvedTs)
    }
    return resolved
}

private fun buildStreamOkHttpClientForPlayer(
    viewModel: VideoViewModel,
    diagnostics: StreamHttpDiagnostics
): OkHttpClient {
    return ClotubeMedia3Factory.buildStreamOkHttpClient(
        tokenProvider = {
            val cached = ClotubeApp.cachedBearerToken
            val ts = ClotubeApp.cachedBearerTokenTimestampMs
            val ageMs = if (ts > 0L) System.currentTimeMillis() - ts else Long.MAX_VALUE
            if (!cached.isNullOrBlank() && ageMs < TOKEN_MAX_AGE_FOR_LOAD_MS) {
                cached
            } else {
                // Executes exclusively on OkHttp's background dispatcher thread, never on Main UI thread.
                runBlocking(Dispatchers.IO) {
                    ensureFreshDriveToken(viewModel.tokenRefreshProvider, TOKEN_MAX_AGE_FOR_LOAD_MS)
                }
            }
        },
        onTokenExpired = {
            // Executes exclusively on OkHttp's background dispatcher thread, never on Main UI thread.
            runBlocking(Dispatchers.IO) {
                viewModel.tokenRefreshProvider.refreshAccessToken()?.takeIf { it.isNotBlank() }?.also { fresh ->
                    val ts = ClotubeApp.cachedBearerTokenTimestampMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                    val src = ClotubeApp.cachedBearerTokenSource.takeIf { it != "NONE" } ?: "GMS"
                    ClotubeApp.updateCachedBearerToken(fresh, src, ts)
                }
            }
        },
        diagnostics = diagnostics
    )
}

private fun ExoPlayer.safePositionMs(): Long {
    val pos = currentPosition
    return if (pos != Media3C.TIME_UNSET && pos >= 0L) pos else 0L
}

private fun ExoPlayer.safeDurationMs(): Long {
    val dur = duration
    return if (dur != Media3C.TIME_UNSET && dur > 0L) dur else 0L
}

private fun ExoPlayer.safeBufferedMs(): Long {
    val buf = bufferedPosition
    return if (buf != Media3C.TIME_UNSET && buf >= 0L) buf else 0L
}

@OptIn(UnstableApi::class)
private fun buildConfiguredExoPlayer(
    context: Context,
    renderersFactory: NextRenderersFactory
): ExoPlayer {
    val bufferDepthMs = AppSettingsPreferences.cachedBufferDepthMs
    val bufferForPlaybackMs = bufferDepthMs.coerceIn(1_000, 10_000)
    val bufferForPlaybackAfterRebufferMs = (bufferForPlaybackMs * 2).coerceIn(2_000, 15_000)
    val minBufferMs = maxOf(15_000, bufferForPlaybackMs * 4)
    val maxBufferMs = maxOf(60_000, bufferForPlaybackMs * 12)
    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            minBufferMs,
            maxBufferMs,
            bufferForPlaybackMs,
            bufferForPlaybackAfterRebufferMs
        )
        .setTargetBufferBytes(64 * 1024 * 1024)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()
    return ExoPlayer.Builder(context.applicationContext, renderersFactory)
        .setLoadControl(loadControl)
        .setSeekParameters(SeekParameters.CLOSEST_SYNC)
        .setHandleAudioBecomingNoisy(true)
        .build()
}

private fun matchesPreferredAudioLanguageCode(optionName: String, optionLang: String, targetCode: String): Boolean {
    val normalizedTarget = targetCode.trim().lowercase()
    if (normalizedTarget.isBlank() || normalizedTarget == AppSettingsState.AUDIO_AUTO) return false
    val langToken = PlaybackTrackPreferences.normalizeLanguageToken(optionLang)
    val nameToken = PlaybackTrackPreferences.normalizeLanguageToken(optionName)
    val aliases = when (normalizedTarget) {
        "en" -> setOf("en", "eng", "english")
        "hi" -> setOf("hi", "hin", "hindi")
        "bn" -> setOf("bn", "ben", "bengali", "bangla")
        "te" -> setOf("te", "tel", "telugu")
        "ta" -> setOf("ta", "tam", "tamil")
        "ja" -> setOf("ja", "jpn", "japanese")
        "ko" -> setOf("ko", "kor", "korean")
        else -> setOf(normalizedTarget)
    }
    return aliases.any { alias ->
        langToken == alias ||
            langToken.startsWith("$alias-") ||
            langToken.startsWith("${alias}_") ||
            nameToken.split(' ', '-', '_', '(', ')', '[', ']', '/', ',').any { it == alias }
    }
}

@Composable
fun ClotubeVideoPlayer(
    episode: Episode?,
    movie: com.clotube.app.model.VideoItem?,
    viewModel: VideoViewModel,
    startPositionMs: Long = 0L,
    onClosePlayer: () -> Unit = {},
    onToggleFullscreen: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    nextSequenceMatch: NextSequenceStepMatch? = null,
    onPlaySequenceNext: ((SequenceStep) -> Unit)? = null
) {
    if (movie != null) {
        val movieContext = LocalContext.current.applicationContext
        val movieTitle = movie.title.ifBlank { movie.displayTitle }.ifBlank { "Playing Movie" }
        val movieThumb = movie.thumbnailUrl.takeIf { it.isNotBlank() } ?: movie.fallbackThumbnailUrl.takeIf { it.isNotBlank() }
        val downloadRepository = remember(movieContext) { com.clotube.app.data.DownloadRepository(movieContext) }
        val fileSizeMap = remember { ConcurrentHashMap<String, Long>() }
        SideEffect {
            val knownSize = movie.sizeBytes.takeIf { it >= 65_536L }
                ?: viewModel.getMovieById(movie.id)?.sizeBytes?.takeIf { it >= 65_536L }
            if (knownSize != null) {
                fileSizeMap[movie.id] = knownSize
                DriveBlockCache.recordGlobalLearnedTotalSize("drive:${movie.id}", knownSize)
            }
        }

        val streamDiagnostics = remember(viewModel) { StreamHttpDiagnostics() }
        val overrideFileSizeLength = remember(viewModel) { AtomicBoolean(true) }
        val okHttpClient = remember(viewModel, streamDiagnostics) {
            buildStreamOkHttpClientForPlayer(viewModel, streamDiagnostics)
        }
        val fileSizeLookup: (String) -> Long? = remember {
            { fileId ->
                fileSizeMap[fileId]?.takeIf { it > 0L }
                    ?: DriveBlockCache.getGlobalLearnedTotalSize("drive:$fileId").takeIf { it > 0L }
            }
        }
        val decoderManager = remember { DecoderManager() }
        val exoPlayer = remember(movieContext) {
            val renderersFactory = NextRenderersFactory(movieContext)
                .apply { setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON) }
                .setDecoderManager(decoderManager)
            buildConfiguredExoPlayer(
                context = movieContext,
                renderersFactory = renderersFactory
            ).also { player ->
                decoderManager.attach(player)
            }
        }
        val blockCache = remember(exoPlayer) { DriveBlockCache() }
        val dataSourceFactory = remember(movieContext, okHttpClient, overrideFileSizeLength, blockCache) {
            ClotubeMedia3Factory.buildDriveDataSourceFactory(
                context = movieContext,
                okHttpClient = okHttpClient,
                fileSizeLookup = fileSizeLookup,
                simpleCache = null,
                bypassCache = false,
                overrideFileSizeLength = { overrideFileSizeLength.get() },
                blockCache = blockCache,
                bypassBlockCache = false,
                diagnostics = streamDiagnostics
            )
        }
        val bypassBlockCacheDataSourceFactory = remember(movieContext, okHttpClient, overrideFileSizeLength) {
            ClotubeMedia3Factory.buildDriveDataSourceFactory(
                context = movieContext,
                okHttpClient = okHttpClient,
                fileSizeLookup = fileSizeLookup,
                simpleCache = null,
                bypassCache = true,
                overrideFileSizeLength = { overrideFileSizeLength.get() },
                blockCache = null,
                bypassBlockCache = true,
                diagnostics = streamDiagnostics
            )
        }

        var movieLastValidPosMs by remember(movie.id) { mutableLongStateOf(startPositionMs.coerceAtLeast(0L)) }
        var movieLastValidDurMs by remember(movie.id) { mutableLongStateOf(movie.durationMs.coerceAtLeast(0L)) }
        var hasMarkedMovieCompleted by remember(movie.id) { mutableStateOf(false) }

        LaunchedEffect(movie.id, exoPlayer) {
            while (isActive) {
                delay(4000L)
                if (!exoPlayer.isPlaying) continue
                val pos = exoPlayer.safePositionMs()
                val dur = exoPlayer.safeDurationMs().takeIf { it > 0L } ?: movieLastValidDurMs.coerceAtLeast(movie.durationMs)
                if (pos > 0L) movieLastValidPosMs = pos
                if (dur > 0L) movieLastValidDurMs = maxOf(movieLastValidDurMs, dur)
                if (pos > 1000L && dur > 0L && !hasMarkedMovieCompleted) {
                    if (pos >= (dur * 0.90f)) {
                        hasMarkedMovieCompleted = true
                        CoroutineScope(Dispatchers.IO + NonCancellable).launch {
                            try {
                                viewModel.playbackHistoryManager.markCompleted(
                                    fileId = movie.id,
                                    title = movieTitle,
                                    durationMs = dur,
                                    isSeries = false,
                                    thumbnailUrl = movieThumb
                                )
                                com.clotube.app.data.DriveSyncWorker.enqueue(movieContext)
                            } catch (_: Throwable) {}
                        }
                    } else {
                        CoroutineScope(Dispatchers.IO + NonCancellable).launch {
                            try {
                                viewModel.playbackHistoryManager.saveMoviePlaybackState(
                                    fileId = movie.id,
                                    title = movieTitle,
                                    positionMs = pos,
                                    durationMs = dur,
                                    thumbnailUrl = movieThumb
                                )
                            } catch (_: Throwable) {}
                        }
                    }
                }
            }
        }

        fun commitMovieCompletion(finalDurMs: Long) {
            if (hasMarkedMovieCompleted) return
            hasMarkedMovieCompleted = true
            val safeDur = finalDurMs.coerceAtLeast(movie.durationMs).coerceAtLeast(1000L)
            CoroutineScope(Dispatchers.IO + NonCancellable).launch {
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
                CoroutineScope(Dispatchers.IO + NonCancellable).launch {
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

        ClotubeMedia3Player(
            engine = ClotubeMedia3Engine(
                player = exoPlayer,
                decoderManager = decoderManager,
                dataSourceFactory = dataSourceFactory,
                tokenRefreshProvider = viewModel.tokenRefreshProvider,
                okHttpClient = okHttpClient,
                ownsOkHttpClient = true,
                streamDiagnostics = streamDiagnostics,
                fileSizeLookup = fileSizeLookup,
                overrideFileSizeLengthFlag = overrideFileSizeLength,
                bypassCacheDataSourceFactory = bypassBlockCacheDataSourceFactory,
                blockCache = blockCache
            ),
            config = ClotubeMedia3ItemConfig(
                mediaId = movie.id,
                title = movieTitle,
                thumbnailUrl = movie.thumbnailUrl,
                fallbackDurationMs = movie.durationMs,
                initialPositionMs = startPositionMs,
                startPositionMs = startPositionMs,
                externalSubtitles = movie.externalSubtitles,
                isInitiallyFullscreen = true,
                nextSequenceMatch = nextSequenceMatch
            ),
            callbacks = ClotubeMedia3Callbacks(
                resolveMediaUriAndStartPos = {
                    val localFile = downloadRepository.resolveVerifiedOfflineFile(movie.id)
                    val uri = if (localFile != null) {
                        Uri.fromFile(localFile)
                    } else {
                        ensureFreshDriveToken(viewModel.tokenRefreshProvider, TOKEN_MAX_AGE_FOR_LOAD_MS)
                        DriveMediaSourceFactory.buildDriveStreamUri(movie.id)
                    }
                    val shouldResume = AppSettingsPreferences.getSnapshot(movieContext).resumePlayback
                    val savedPos = when {
                        startPositionMs > 0L -> startPositionMs
                        shouldResume -> viewModel.playbackHistoryManager.getResumePosition(movie.id)
                        else -> 0L
                    }
                    val safeResume = if (movie.durationMs > 0L && savedPos >= movie.durationMs - 5_000L) {
                        0L
                    } else {
                        savedPos.coerceAtLeast(0L)
                    }
                    uri to safeResume
                },
                onPlaySequenceNext = onPlaySequenceNext,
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
                onToggleFullscreen = onToggleFullscreen,
                onNavigateBack = {
                    val curPos = exoPlayer.safePositionMs()
                    val curDur = exoPlayer.safeDurationMs()
                    persistMoviePauseOrStop(curPos, curDur, movieLastValidPosMs, movieLastValidDurMs)
                    onClosePlayer()
                }
            ),
            modifier = modifier
        )
    } else if (episode != null) {
        ClotubeVideoPlayer(
            episode = episode,
            viewModel = viewModel,
            startPositionMs = startPositionMs,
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
        onPreviousEpisode = onPreviousEpisode,
        onNextEpisode = onNextEpisode,
        onClosePlayer = onNavigateBack,
        onToggleFullscreen = onToggleFullscreen,
        modifier = modifier
    )
}

@OptIn(UnstableApi::class)
@Composable
fun ClotubeVideoPlayer(
    episode: Episode,
    viewModel: VideoViewModel,
    seriesId: String? = null,
    initialPositionMs: Long = 0L,
    startPositionMs: Long = initialPositionMs,
    nextEpisode: Episode? = null,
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
    val appContext = context.applicationContext
    val appSettings by AppSettingsPreferences.settingsFlow(appContext).collectAsState(
        initial = AppSettingsState()
    )
    val currentAppSettings by rememberUpdatedState(appSettings)
    val downloadRepository = remember(appContext) { com.clotube.app.data.DownloadRepository(appContext) }
    val effectiveStartPositionMs = if (startPositionMs > 0L) startPositionMs else initialPositionMs
    val configIsLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val resolvedIsFullscreen = isFullscreen ?: configIsLandscape

    var hasTriggeredNextForEpisode by remember(episode.id) { mutableStateOf(false) }
    var activeLoadedEpisodeId by remember { mutableStateOf("") }
    var triggeredEpisodeId by remember { mutableStateOf<String?>(null) }
    var savedOnExitEpisodeId by remember { mutableStateOf<String?>(null) }
    var isPlayerDisposed by remember { mutableStateOf(false) }

    val currentEpisodeState by rememberUpdatedState(episode)
    val currentNextEpisodeState by rememberUpdatedState(nextEpisode)
    val currentOnNextEpisodeState by rememberUpdatedState(onNextEpisode)
    val currentOnPreviousEpisodeState by rememberUpdatedState(onPreviousEpisode)
    val currentEffectiveStartMs by rememberUpdatedState(effectiveStartPositionMs)
    val currentForceExplicitStart by rememberUpdatedState(forceExplicitStartPosition)

    val resolvedSeriesId = remember(seriesId, episode.id) {
        seriesId?.trim()?.ifBlank { null }
            ?: viewModel.getSeriesIdForEpisode(episode.id, episode.seriesTitle)
            ?: viewModel.getDefaultSeriesId()
            ?: ""
    }
    val currentResolvedSeriesId by rememberUpdatedState(resolvedSeriesId)

    val fileSizeMap = remember { ConcurrentHashMap<String, Long>() }
    SideEffect {
        if (episode.sizeBytes >= 65_536L) {
            fileSizeMap[episode.id] = episode.sizeBytes
        }
    }

    val streamDiagnostics = remember(viewModel) { StreamHttpDiagnostics() }
    val overrideFileSizeLength = remember(viewModel) { AtomicBoolean(true) }
    val okHttpClient = remember(viewModel, streamDiagnostics) {
        buildStreamOkHttpClientForPlayer(viewModel, streamDiagnostics)
    }
    val fileSizeLookup: (String) -> Long? = remember {
        { fileId ->
            fileSizeMap[fileId]?.takeIf { it > 0L }
                ?: DriveBlockCache.getGlobalLearnedTotalSize("drive:$fileId").takeIf { it > 0L }
        }
    }
    val decoderManager = remember { DecoderManager() }
    val exoPlayer = remember(appContext) {
        val renderersFactory = NextRenderersFactory(appContext)
            .apply { setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON) }
            .setDecoderManager(decoderManager)
        buildConfiguredExoPlayer(
            context = appContext,
            renderersFactory = renderersFactory
        ).also { player ->
            decoderManager.attach(player)
        }
    }
    val blockCache = remember(exoPlayer) { DriveBlockCache() }
    val dataSourceFactory = remember(appContext, okHttpClient, overrideFileSizeLength, blockCache) {
        ClotubeMedia3Factory.buildDriveDataSourceFactory(
            context = appContext,
            okHttpClient = okHttpClient,
            fileSizeLookup = fileSizeLookup,
            simpleCache = null,
            bypassCache = false,
            overrideFileSizeLength = { overrideFileSizeLength.get() },
            blockCache = blockCache,
            bypassBlockCache = false,
            diagnostics = streamDiagnostics
        )
    }
    val bypassBlockCacheDataSourceFactory = remember(appContext, okHttpClient, overrideFileSizeLength) {
        ClotubeMedia3Factory.buildDriveDataSourceFactory(
            context = appContext,
            okHttpClient = okHttpClient,
            fileSizeLookup = fileSizeLookup,
            simpleCache = null,
            bypassCache = true,
            overrideFileSizeLength = { overrideFileSizeLength.get() },
            blockCache = null,
            bypassBlockCache = true,
            diagnostics = streamDiagnostics
        )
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
            val current = exoPlayer.safePositionMs()
            val total = exoPlayer.safeDurationMs().takeIf { it > 0L } ?: targetEpisode.durationMs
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

    var resetUiForEpisodeCallback by remember { mutableStateOf<((Long, Long) -> Unit)?>(null) }

    fun triggerNextEpisodeSafely() {
        val finishedEpisode = currentEpisodeState
        if (hasTriggeredNextForEpisode || triggeredEpisodeId == finishedEpisode.id) return
        hasTriggeredNextForEpisode = true
        triggeredEpisodeId = finishedEpisode.id
        activeLoadedEpisodeId = ""

        val finalDuration = exoPlayer.safeDurationMs()
            .coerceAtLeast(finishedEpisode.durationMs)
            .coerceAtLeast(1000L)
        exoPlayer.stop()

        val upcomingEpisode = currentNextEpisodeState
            ?: viewModel.getNextEpisode(currentResolvedSeriesId, finishedEpisode.id)

        resetUiForEpisodeCallback?.invoke(0L, upcomingEpisode?.durationMs ?: 0L)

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
            com.clotube.app.data.DriveSyncWorker.enqueue(appContext)
        }

        if (upcomingEpisode != null) {
            currentOnNextEpisodeState?.invoke()
        }
    }

    fun switchEpisodeFromControls(isNext: Boolean) {
        val outgoingEpisode = currentEpisodeState
        val current = exoPlayer.safePositionMs()
        val total = exoPlayer.safeDurationMs()
        val isNearEnd = isNext && total > 0L && (current >= (total * 0.95f) || (total - current <= 15_000L))
        if (isNearEnd) {
            triggerNextEpisodeSafely()
            return
        }

        saveEpisodeProgressIfNeeded(outgoingEpisode, currentResolvedSeriesId)
        activeLoadedEpisodeId = ""
        exoPlayer.stop()

        val targetDuration = if (isNext) currentNextEpisodeState?.durationMs ?: 0L else 0L
        resetUiForEpisodeCallback?.invoke(0L, targetDuration)

        if (isNext) {
            currentOnNextEpisodeState?.invoke()
        } else {
            currentOnPreviousEpisodeState?.invoke()
        }
    }

    // Per-episode disposal ONLY handles progress saving (never tears down ExoPlayer or orientation)
    DisposableEffect(episode.id) {
        if (triggeredEpisodeId == episode.id) triggeredEpisodeId = null
        if (savedOnExitEpisodeId == episode.id) savedOnExitEpisodeId = null
        onDispose {
            saveEpisodeProgressIfNeeded(episode, resolvedSeriesId)
            if (!isPlayerDisposed) {
                activeLoadedEpisodeId = ""
            }
        }
    }

    // Periodic progress saving loop (guarded against episode transitions)
    LaunchedEffect(episode.id, exoPlayer) {
        while (isActive) {
            delay(4000L)
            if (hasTriggeredNextForEpisode || activeLoadedEpisodeId != episode.id) continue
            if (!exoPlayer.isPlaying) continue
            val current = exoPlayer.safePositionMs()
            val total = exoPlayer.safeDurationMs().takeIf { it > 0L } ?: episode.durationMs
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

    ClotubeMedia3Player(
        engine = ClotubeMedia3Engine(
            player = exoPlayer,
            decoderManager = decoderManager,
            dataSourceFactory = dataSourceFactory,
            tokenRefreshProvider = viewModel.tokenRefreshProvider,
            okHttpClient = okHttpClient,
            ownsOkHttpClient = true,
            streamDiagnostics = streamDiagnostics,
            fileSizeLookup = fileSizeLookup,
            overrideFileSizeLengthFlag = overrideFileSizeLength,
            bypassCacheDataSourceFactory = bypassBlockCacheDataSourceFactory,
            blockCache = blockCache
        ),
        config = ClotubeMedia3ItemConfig(
            mediaId = episode.id,
            title = formattedEpisodeTitle,
            thumbnailUrl = episode.thumbnailUrl,
            fallbackDurationMs = episode.durationMs,
            initialPositionMs = effectiveStartPositionMs,
            startPositionMs = effectiveStartPositionMs,
            externalSubtitles = episode.externalSubtitles,
            isInitiallyFullscreen = resolvedIsFullscreen,
            isFullscreen = resolvedIsFullscreen,
            nextEpisode = nextEpisode
        ),
        callbacks = ClotubeMedia3Callbacks(
            resolveMediaUriAndStartPos = {
                val targetEp = currentEpisodeState
                val offlineFile = downloadRepository.resolveVerifiedOfflineFile(targetEp.id)
                val uri = if (offlineFile != null) {
                    Log.i(ClotubeMedia3Factory.MEDIA3_STREAM_TAG, "Playing OFFLINE file: ${offlineFile.absolutePath} (${offlineFile.length()} bytes)")
                    Uri.fromFile(offlineFile)
                } else {
                    ensureFreshDriveToken(viewModel.tokenRefreshProvider, TOKEN_MAX_AGE_FOR_LOAD_MS)
                    val driveUri = DriveMediaSourceFactory.buildDriveStreamUri(targetEp.id)
                    Log.i(ClotubeMedia3Factory.MEDIA3_STREAM_TAG, "Playing Drive stream: $driveUri")
                    driveUri
                }
                val shouldResume = AppSettingsPreferences.getSnapshot(appContext).resumePlayback
                val savedPos = when {
                    currentForceExplicitStart -> currentEffectiveStartMs
                    currentEffectiveStartMs > 0L -> currentEffectiveStartMs
                    shouldResume -> viewModel.playbackHistoryManager.getResumePosition(targetEp.id)
                    else -> 0L
                }
                val totalDuration = targetEp.durationMs
                val safeResume = if (totalDuration > 0L && savedPos >= totalDuration - 5_000L) {
                    0L
                } else {
                    savedPos.coerceAtLeast(0L)
                }
                uri to safeResume
            },
            onPreviousEpisode = currentOnPreviousEpisodeState?.let {
                { switchEpisodeFromControls(isNext = false) }
            },
            onNextEpisode = currentOnNextEpisodeState?.let {
                { switchEpisodeFromControls(isNext = true) }
            },
            onPlayNextEpisode = { _ ->
                triggerNextEpisodeSafely()
            },
            onFullscreenChanged = onFullscreenChanged,
            onPlaybackEnded = {
                if (currentAppSettings.autoPlayNextEpisode) {
                    triggerNextEpisodeSafely()
                }
            },
            onMediaPreparedForId = { preparedId ->
                activeLoadedEpisodeId = preparedId
            },
            onSessionDisposing = {
                isPlayerDisposed = true
                saveEpisodeProgressIfNeeded(currentEpisodeState, currentResolvedSeriesId)
                activeLoadedEpisodeId = ""
            },
            onBindResetUi = { resetUi ->
                resetUiForEpisodeCallback = resetUi
            },
            onToggleFullscreen = onToggleFullscreen,
            onNavigateBack = {
                saveEpisodeProgressIfNeeded(currentEpisodeState, currentResolvedSeriesId)
                onClosePlayer()
            }
        ),
        modifier = modifier
    )
}

@androidx.annotation.Keep
private data class ClotubeMedia3Engine(
    val player: ExoPlayer,
    val decoderManager: DecoderManager,
    val dataSourceFactory: DataSource.Factory,
    val tokenRefreshProvider: TokenRefreshProvider? = null,
    val okHttpClient: OkHttpClient? = null,
    val ownsOkHttpClient: Boolean = false,
    val streamDiagnostics: StreamHttpDiagnostics? = null,
    val fileSizeLookup: ((String) -> Long?)? = null,
    val overrideFileSizeLengthFlag: AtomicBoolean? = null,
    val bypassCacheDataSourceFactory: DataSource.Factory? = null,
    val blockCache: DriveBlockCache? = null
)

private data class ClotubeMedia3ItemConfig(
    val mediaId: String,
    val title: String,
    val thumbnailUrl: String? = null,
    val fallbackDurationMs: Long = 0L,
    val initialPositionMs: Long = 0L,
    val startPositionMs: Long = initialPositionMs,
    val externalSubtitles: List<ExternalSubtitleTrack> = emptyList(),
    val isInitiallyFullscreen: Boolean = false,
    val isFullscreen: Boolean = isInitiallyFullscreen,
    val nextEpisode: Episode? = null,
    val nextSequenceMatch: NextSequenceStepMatch? = null
)

private class ClotubeMedia3Callbacks(
    val resolveMediaUriAndStartPos: suspend () -> Pair<Uri, Long>,
    val onPreviousEpisode: (() -> Unit)? = null,
    val onNextEpisode: (() -> Unit)? = null,
    val onPlayNextEpisode: ((Episode) -> Unit)? = null,
    val onPlaySequenceNext: ((SequenceStep) -> Unit)? = null,
    val onFullscreenChanged: ((Boolean) -> Unit)? = null,
    val onIsPlayingChanged: ((Boolean) -> Unit)? = null,
    val onPlaybackEnded: (() -> Unit)? = null,
    val onPlaybackTimeUpdated: ((posMs: Long, durMs: Long) -> Unit)? = null,
    val onPlaybackPauseOrStop: ((currentPosMs: Long, currentDurMs: Long, lastPosMs: Long, lastDurMs: Long) -> Unit)? = null,
    val onPlaybackEndedWithMetrics: ((lastPosMs: Long, lastDurMs: Long) -> Unit)? = null,
    val onMediaPreparedForId: ((String) -> Unit)? = null,
    val onSessionDisposing: (() -> Unit)? = null,
    val onBindResetUi: (((Long, Long) -> Unit) -> Unit)? = null,
    val onToggleFullscreen: (() -> Unit)? = null,
    val onNavigateBack: () -> Unit
)

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClotubeMedia3Player(
    engine: ClotubeMedia3Engine,
    config: ClotubeMedia3ItemConfig,
    callbacks: ClotubeMedia3Callbacks,
    modifier: Modifier = Modifier
) {
    val exoPlayer = engine.player
    val decoderManager = engine.decoderManager
    val dataSourceFactory = engine.dataSourceFactory
    val tokenRefreshProvider = engine.tokenRefreshProvider
    val mediaId = config.mediaId
    val title = config.title
    val thumbnailUrl = config.thumbnailUrl
    val fallbackDurationMs = config.fallbackDurationMs
    val initialPositionMs = config.initialPositionMs
    val startPositionMs = config.startPositionMs
    val externalSubtitles = config.externalSubtitles
    val isInitiallyFullscreen = config.isInitiallyFullscreen
    val isFullscreen = config.isFullscreen
    val nextEpisode = config.nextEpisode
    val nextSequenceMatch = config.nextSequenceMatch
    val currentCallbacks by rememberUpdatedState(callbacks)
    val resolveMediaUriAndStartPos: suspend () -> Pair<Uri, Long> = { currentCallbacks.resolveMediaUriAndStartPos() }
    val onPreviousEpisode = callbacks.onPreviousEpisode
    val onNextEpisode = callbacks.onNextEpisode
    val onPlayNextEpisode = callbacks.onPlayNextEpisode
    val onPlaySequenceNext = callbacks.onPlaySequenceNext
    val onFullscreenChanged = callbacks.onFullscreenChanged
    val onIsPlayingChanged = callbacks.onIsPlayingChanged
    val onPlaybackEnded = callbacks.onPlaybackEnded
    val onPlaybackTimeUpdated = callbacks.onPlaybackTimeUpdated
    val onPlaybackPauseOrStop = callbacks.onPlaybackPauseOrStop
    val onPlaybackEndedWithMetrics = callbacks.onPlaybackEndedWithMetrics
    val onMediaPreparedForId = callbacks.onMediaPreparedForId
    val onSessionDisposing = callbacks.onSessionDisposing
    val onBindResetUi = callbacks.onBindResetUi
    val onToggleFullscreen = callbacks.onToggleFullscreen
    val onNavigateBack = callbacks.onNavigateBack
    val context = LocalContext.current
    val effectiveTokenRefreshProvider = remember(tokenRefreshProvider, context) {
        tokenRefreshProvider ?: TokenRefreshProvider(context.applicationContext)
    }
    val view = LocalView.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val appSettings by AppSettingsPreferences.settingsFlow(context).collectAsState(
        initial = AppSettingsState()
    )
    val seekStepMs = appSettings.seekStepSeconds.coerceIn(5, 60) * 1000L
    val currentSeekStepMs by rememberUpdatedState(seekStepMs)

    var isPlayerDisposed by remember(exoPlayer) { mutableStateOf(false) }

    val bluetoothAudioKeepAlive = remember {
        BluetoothAudioKeepAlive(coroutineScope)
    }
    DisposableEffect(bluetoothAudioKeepAlive) {
        bluetoothAudioKeepAlive.start()
        onDispose { bluetoothAudioKeepAlive.release() }
    }

    var sessionManagerRef by remember { mutableStateOf<ClotubeMediaSessionManager?>(null) }

    fun isInPipNow(): Boolean {
        return PipPlaybackController.isInPipMode.value || (activity?.isInPictureInPictureMode == true)
    }

    fun isScreenVisible(): Boolean {
        return lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || isInPipNow()
    }

    var isPlaying by remember(exoPlayer) { mutableStateOf(exoPlayer.isPlaying) }
    var isBuffering by remember(exoPlayer) { mutableStateOf(true) }
    var isSeeking by remember(exoPlayer) { mutableStateOf(false) }
    var accumulatedSeekTargetMs by remember(exoPlayer) { mutableLongStateOf(-1L) }
    var seekDebounceJob by remember { mutableStateOf<Job?>(null) }
    var seekWatchdogJob by remember { mutableStateOf<Job?>(null) }
    var seekSafetyUnlockJob by remember { mutableStateOf<Job?>(null) }
    var hasEnded by remember(exoPlayer) { mutableStateOf(false) }
    var isFirstFrameRendered by remember(exoPlayer) { mutableStateOf(false) }
    var hasRenderedFirstFrame by remember(exoPlayer) { mutableStateOf(false) }
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    var autoHideJob by remember { mutableStateOf<Job?>(null) }

    val effectiveAudioFocusManager = remember(context, exoPlayer) {
        ClotubeAudioFocusManager(
            context = context,
            onPausePlayback = {
                bluetoothAudioKeepAlive.stop()
                if (exoPlayer.isPlaying) {
                    exoPlayer.pause()
                    sessionManagerRef?.updatePlaybackState(isPlaying = false, currentPositionMs = exoPlayer.safePositionMs())
                }
            },
            onResumePlayback = {
                if (isScreenVisible() && !exoPlayer.isPlaying) {
                    bluetoothAudioKeepAlive.start()
                    exoPlayer.play()
                    sessionManagerRef?.updatePlaybackState(isPlaying = true, currentPositionMs = exoPlayer.safePositionMs())
                }
            }
        )
    }

    fun requestPlaybackAudioFocus(): Boolean = effectiveAudioFocusManager.requestAudioFocus()
    fun abandonPlaybackAudioFocus() = effectiveAudioFocusManager.abandonAudioFocus()

    DisposableEffect(effectiveAudioFocusManager) {
        onDispose {
            effectiveAudioFocusManager.cancelPendingResume()
            abandonPlaybackAudioFocus()
        }
    }

    val currentMediaId by rememberUpdatedState(mediaId)
    val currentFallbackDurationMs by rememberUpdatedState(fallbackDurationMs)
    val currentExternalSubtitles by rememberUpdatedState(externalSubtitles)
    val currentResolveUriAndStartPos by rememberUpdatedState(resolveMediaUriAndStartPos)
    val currentOnNextEpisode by rememberUpdatedState(onNextEpisode)
    val currentOnPreviousEpisode by rememberUpdatedState(onPreviousEpisode)
    val currentOnPlaybackEnded by rememberUpdatedState(onPlaybackEnded)
    val currentOnPlaybackTimeUpdated by rememberUpdatedState(onPlaybackTimeUpdated)
    val currentOnPlaybackPauseOrStop by rememberUpdatedState(onPlaybackPauseOrStop)
    val currentOnPlaybackEndedWithMetrics by rememberUpdatedState(onPlaybackEndedWithMetrics)
    val currentOnMediaPreparedForId by rememberUpdatedState(onMediaPreparedForId)
    val currentOnSessionDisposing by rememberUpdatedState(onSessionDisposing)
    val currentOnIsPlayingChanged by rememberUpdatedState(onIsPlayingChanged)

    var userIntendedToPlay by remember(exoPlayer) { mutableStateOf(true) }
    var queueDebouncedSeekRef by remember { mutableStateOf<((Long) -> Unit)?>(null) }
    var handlePlayPauseToggleRef by remember { mutableStateOf<(() -> Unit)?>(null) }

    val sessionManager = remember(exoPlayer) {
        ClotubeMediaSessionManager(
            context = context,
            actionPlayPauseToggle = {
                handlePlayPauseToggleRef?.invoke() ?: run {
                    if (exoPlayer.isPlaying) {
                        userIntendedToPlay = false
                        exoPlayer.pause()
                    } else {
                        userIntendedToPlay = true
                        requestPlaybackAudioFocus()
                        exoPlayer.play()
                    }
                }
            },
            actionPlay = {
                userIntendedToPlay = true
                if (!exoPlayer.isPlaying) {
                    requestPlaybackAudioFocus()
                    exoPlayer.play()
                }
            },
            actionPause = {
                userIntendedToPlay = false
                if (exoPlayer.isPlaying) {
                    exoPlayer.pause()
                }
            },
            actionNext = { currentOnNextEpisode?.invoke() },
            actionPrevious = { currentOnPreviousEpisode?.invoke() },
            actionFastForward = {
                val step = currentSeekStepMs
                queueDebouncedSeekRef?.invoke(step) ?: run {
                    val maxLen = exoPlayer.safeDurationMs().let { if (it > 0L) it else Long.MAX_VALUE }
                    exoPlayer.seekTo((exoPlayer.safePositionMs() + step).coerceAtMost(maxLen))
                }
            },
            actionRewind = {
                val step = currentSeekStepMs
                queueDebouncedSeekRef?.invoke(-step) ?: run {
                    exoPlayer.seekTo((exoPlayer.safePositionMs() - step).coerceAtLeast(0L))
                }
            }
        )
    }

    DisposableEffect(sessionManager) {
        sessionManagerRef = sessionManager
        sessionManager.initialize()
        onDispose {
            if (sessionManagerRef == sessionManager) sessionManagerRef = null
            sessionManager.release()
        }
    }

    var internalFullscreen by remember(isInitiallyFullscreen) { mutableStateOf(isInitiallyFullscreen) }
    LaunchedEffect(isFullscreen) { internalFullscreen = isFullscreen }
    val currentFullscreen = if (onFullscreenChanged != null) isFullscreen else internalFullscreen
    var areControlsVisible by remember { mutableStateOf(true) }

    val effectiveStartPositionMs = if (startPositionMs > 0L) startPositionMs else initialPositionMs
    var lastObservedMediaId by remember(exoPlayer) { mutableStateOf(mediaId) }
    val isTransitioningToNewMedia = (lastObservedMediaId != mediaId)

    var lastValidPositionMs by remember(exoPlayer) { mutableLongStateOf(effectiveStartPositionMs) }
    var currentPositionMs by remember(exoPlayer) { mutableLongStateOf(effectiveStartPositionMs) }
    var bufferedPositionMs by remember(exoPlayer) { mutableLongStateOf(0L) }
    var durationMs by remember(exoPlayer) { mutableLongStateOf(fallbackDurationMs.coerceAtLeast(0L)) }
    var lastValidDurationMs by remember(exoPlayer) { mutableLongStateOf(fallbackDurationMs.coerceAtLeast(0L)) }
    var isPlaybackEnded by remember(exoPlayer) { mutableStateOf(false) }
    var hasStartedOnce by remember(exoPlayer) { mutableStateOf(false) }
    var isReconnecting by remember { mutableStateOf(false) }
    var pendingReloadOnReconnect by remember { mutableStateOf(false) }
    var stallWatchdogJob by remember { mutableStateOf<Job?>(null) }
    var watchdogGeneration by remember(exoPlayer) { mutableIntStateOf(0) }
    var stallAttempts by remember(exoPlayer) { mutableIntStateOf(0) }
    var stallExhausted by remember(exoPlayer) { mutableStateOf(false) }
    var hasTerminalError by remember(mediaId) { mutableStateOf(false) }
    var hasStalledWithFfmpeg by remember(mediaId) { mutableStateOf(false) }
    var bypassCacheForEpisode by remember(mediaId) { mutableStateOf(false) }
    var isLifecycleStarted by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    var lastTokenRefreshTimeMs by remember(exoPlayer) { mutableLongStateOf(0L) }

    var activeMediaUri by remember(exoPlayer) { mutableStateOf<Uri?>(null) }
    var activeMediaItem by remember(exoPlayer) { mutableStateOf<MediaItem?>(null) }
    var activeResumePosMs by remember(exoPlayer) { mutableLongStateOf(effectiveStartPositionMs) }
    var hasAppliedResumeSeek by remember(mediaId) { mutableStateOf(effectiveStartPositionMs <= 3_000L) }
    val fallbackState = remember(mediaId) { EpisodeFallbackState() }
    val currentFallbackState by rememberUpdatedState(fallbackState)
    var hasLoggedFirstReady by remember(exoPlayer) { mutableStateOf(false) }

    var userSelectedPlaybackSpeed by remember(exoPlayer) {
        mutableFloatStateOf(AppSettingsState().defaultSpeed)
    }
    var currentSpeed by remember(exoPlayer) { mutableFloatStateOf(userSelectedPlaybackSpeed) }
    var showRemainingTime by rememberSaveable { mutableStateOf(false) }
    var sequenceUpNextDismissedForMediaId by remember(mediaId) { mutableStateOf(false) }
    var currentResizeMode by remember(exoPlayer) { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    val currentScale by remember(exoPlayer) { mutableFloatStateOf(1.0f) }

    var hasAppliedStickyTracks by remember(exoPlayer) { mutableStateOf(false) }
    var hasAppliedStickySubtitles by remember(exoPlayer) { mutableStateOf(false) }
    var hasAppliedStickyAudio by remember(exoPlayer) { mutableStateOf(false) }
    var userManuallySelectedSubtitles by remember(exoPlayer) { mutableStateOf(false) }
    var userManuallySelectedAudio by remember(exoPlayer) { mutableStateOf(false) }
    var trackRevision by remember(exoPlayer) { mutableIntStateOf(0) }
    var loadedExternalSubtitle by remember(mediaId) { mutableStateOf<LocalSubtitleFile?>(null) }

    fun wrapWithLoadedExternalSubtitle(baseSource: MediaSource, localSub: LocalSubtitleFile? = loadedExternalSubtitle): MediaSource {
        val sub = localSub ?: return baseSource
        val mimeType = inferLocalSubtitleMimeType(sub.extension)
        val subConfig = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(sub.file))
            .setMimeType(mimeType)
            .setLanguage("ext")
            .setLabel(sub.displayName)
            .setSelectionFlags(MEDIA3_SELECTION_FLAG_DEFAULT)
            .build()
        val externalSubSource = SingleSampleMediaSource.Factory(DefaultDataSource.Factory(context))
            .createMediaSource(subConfig, Media3C.TIME_UNSET)
        return MergingMediaSource(baseSource, externalSubSource)
    }

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    fun lockSeekingWithSafetyTimeout() {
        isSeeking = true
        seekSafetyUnlockJob?.cancel()
        seekSafetyUnlockJob = coroutineScope.launch {
            delay(3_000L)
            if (isSeeking && accumulatedSeekTargetMs < 0L) {
                isSeeking = false
            }
        }
    }

    fun unlockSeeking() {
        seekSafetyUnlockJob?.cancel()
        seekSafetyUnlockJob = null
        if (accumulatedSeekTargetMs < 0L) {
            isSeeking = false
            seekWatchdogJob?.cancel()
        }
    }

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
        seekSafetyUnlockJob?.cancel()
        seekSafetyUnlockJob = null
        stallWatchdogJob?.cancel()
        stallWatchdogJob = null
        stallAttempts = 0
        stallExhausted = false
        hasTerminalError = false
        hasStalledWithFfmpeg = false
        bypassCacheForEpisode = false
        engine.overrideFileSizeLengthFlag?.set(true)
        engine.streamDiagnostics?.reset()
        isPlaybackEnded = false
        hasEnded = false
        hasStartedOnce = false
        isFirstFrameRendered = false
        hasRenderedFirstFrame = false
        hasLoggedFirstReady = false
        currentFallbackState.reset()
        userIntendedToPlay = true
        pendingReloadOnReconnect = false
        currentPositionMs = posMs.coerceAtLeast(0L)
        lastValidPositionMs = posMs.coerceAtLeast(0L)
        bufferedPositionMs = 0L
        durationMs = durMs.coerceAtLeast(0L)
        lastValidDurationMs = maxOf(durMs, currentFallbackDurationMs, 0L)
    }

    LaunchedEffect(onBindResetUi) {
        onBindResetUi?.invoke(resetUiState)
    }

    fun applyStickyTrackPreferences(tracks: Tracks) {
        if (hasAppliedStickyTracks) return
        val audioOptions = extractMedia3Tracks(tracks, MEDIA3_TRACK_TYPE_AUDIO)
        val textOptions = extractMedia3Tracks(tracks, MEDIA3_TRACK_TYPE_TEXT)
        if (audioOptions.isEmpty() && textOptions.isEmpty()) return

        coroutineScope.launch {
            val prefs = withContext(Dispatchers.IO) {
                PlaybackTrackPreferences.getTrackPreferences(context)
            }
            val settingsSnap = withContext(Dispatchers.IO) {
                AppSettingsPreferences.getSnapshot(context)
            }
            if (isPlayerDisposed) return@launch

            val paramsBuilder = exoPlayer.trackSelectionParameters.buildUpon()
            var changed = false

            if (!hasAppliedStickySubtitles && !userManuallySelectedSubtitles) {
                val hasStickySubtitleRule = prefs.preferredSubtitleLabel.isNotBlank() ||
                    prefs.preferredSubtitleLang.isNotBlank() ||
                    prefs.preferredSubtitleIndex >= 0
                if (hasStickySubtitleRule) {
                    if (!prefs.subtitlesEnabled) {
                        paramsBuilder
                            .clearOverridesOfType(MEDIA3_TRACK_TYPE_TEXT)
                            .setTrackTypeDisabled(MEDIA3_TRACK_TYPE_TEXT, true)
                        changed = true
                        hasAppliedStickySubtitles = true
                    } else if (textOptions.isNotEmpty()) {
                        val rawPairs = textOptions.map { it.flatIndex to it.name }
                        val matchedIndex = PlaybackTrackPreferences.findMatchingSubtitleTrackId(rawPairs, prefs)
                        if (matchedIndex == -1) {
                            paramsBuilder
                                .clearOverridesOfType(MEDIA3_TRACK_TYPE_TEXT)
                                .setTrackTypeDisabled(MEDIA3_TRACK_TYPE_TEXT, true)
                            changed = true
                            hasAppliedStickySubtitles = true
                        } else if (matchedIndex != null) {
                            textOptions.firstOrNull { it.flatIndex == matchedIndex }?.let { opt ->
                                paramsBuilder
                                    .setTrackTypeDisabled(MEDIA3_TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(TrackSelectionOverride(opt.mediaTrackGroup, opt.trackIndex))
                                changed = true
                                hasAppliedStickySubtitles = true
                            }
                        }
                    }
                } else {
                    when (settingsSnap.defaultSubtitleState) {
                        AppSettingsState.SUBTITLE_OFF -> {
                            paramsBuilder
                                .clearOverridesOfType(MEDIA3_TRACK_TYPE_TEXT)
                                .setTrackTypeDisabled(MEDIA3_TRACK_TYPE_TEXT, true)
                            changed = true
                            hasAppliedStickySubtitles = true
                        }
                        AppSettingsState.SUBTITLE_ON -> {
                            if (textOptions.isNotEmpty()) {
                                val targetOpt = textOptions.firstOrNull {
                                    matchesPreferredAudioLanguageCode(it.name, it.language, "en")
                                } ?: textOptions.first()
                                paramsBuilder
                                    .setTrackTypeDisabled(MEDIA3_TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(TrackSelectionOverride(targetOpt.mediaTrackGroup, targetOpt.trackIndex))
                                changed = true
                                hasAppliedStickySubtitles = true
                            }
                        }
                        else -> {
                            if (!prefs.subtitlesEnabled) {
                                paramsBuilder
                                    .clearOverridesOfType(MEDIA3_TRACK_TYPE_TEXT)
                                    .setTrackTypeDisabled(MEDIA3_TRACK_TYPE_TEXT, true)
                                changed = true
                                hasAppliedStickySubtitles = true
                            } else if (textOptions.isNotEmpty()) {
                                hasAppliedStickySubtitles = true
                            }
                        }
                    }
                }
            }

            if (!hasAppliedStickyAudio && !userManuallySelectedAudio && audioOptions.isNotEmpty()) {
                if (prefs.preferredAudioLang.isBlank() && prefs.preferredAudioLabel.isBlank()) {
                    val preferredCode = settingsSnap.preferredAudioLanguage
                    val matchedOpt = if (preferredCode != AppSettingsState.AUDIO_AUTO) {
                        audioOptions.firstOrNull { opt ->
                            matchesPreferredAudioLanguageCode(opt.name, opt.language, preferredCode)
                        }
                    } else {
                        null
                    }
                    if (matchedOpt != null) {
                        paramsBuilder.setOverrideForType(TrackSelectionOverride(matchedOpt.mediaTrackGroup, matchedOpt.trackIndex))
                        changed = true
                    }
                    hasAppliedStickyAudio = true
                } else {
                    val rawPairs = audioOptions.map { it.flatIndex to it.name }
                    val matchedIndex = PlaybackTrackPreferences.findMatchingAudioTrackId(rawPairs, prefs)
                    if (matchedIndex != null) {
                        audioOptions.firstOrNull { it.flatIndex == matchedIndex }?.let { opt ->
                            paramsBuilder.setOverrideForType(TrackSelectionOverride(opt.mediaTrackGroup, opt.trackIndex))
                            changed = true
                            hasAppliedStickyAudio = true
                        }
                    } else {
                        hasAppliedStickyAudio = true
                    }
                }
            }

            if (changed) {
                exoPlayer.trackSelectionParameters = paramsBuilder.build()
                trackRevision++
            }
            if (hasAppliedStickySubtitles && hasAppliedStickyAudio) {
                hasAppliedStickyTracks = true
            }
        }
    }

    fun isActiveUriOffline(): Boolean {
        val uri = activeMediaUri ?: return false
        return uri.scheme.equals("file", ignoreCase = true) || uri.scheme.equals("content", ignoreCase = true)
    }

    fun activeDataSourceFactory(bypassCache: Boolean = bypassCacheForEpisode): DataSource.Factory {
        return if (bypassCache && engine.bypassCacheDataSourceFactory != null) {
            engine.bypassCacheDataSourceFactory
        } else {
            dataSourceFactory
        }
    }

    suspend fun performReloadStream(
        forceTokenRefresh: Boolean = false,
        overridePositionMs: Long? = null,
        evictConnections: Boolean = false,
        bypassCache: Boolean = bypassCacheForEpisode,
        switchToSoftwareDecoder: Boolean = false,
        cancelWatchdog: Boolean = true
    ) {
        if (isReconnecting || isPlayerDisposed) return
        val reloadMediaId = currentMediaId
        isReconnecting = true
        isBuffering = true
        hasTerminalError = false
        if (cancelWatchdog) {
            stallWatchdogJob?.cancel()
            stallWatchdogJob = null
        }

        try {
            if (evictConnections && engine.okHttpClient != null) {
                ClotubeMedia3Factory.evictStaleConnections(engine.okHttpClient, reason = if (cancelWatchdog) "reload" else "watchdog")
            }
            if (forceTokenRefresh) {
                val freshToken = withContext(Dispatchers.IO) {
                    effectiveTokenRefreshProvider.refreshAccessToken()?.takeIf { it.isNotBlank() }
                }
                if (freshToken != null) {
                    val refreshedAtMs = ClotubeApp.cachedBearerTokenTimestampMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                    val src = ClotubeApp.cachedBearerTokenSource.takeIf { it != "NONE" } ?: "GMS"
                    ClotubeApp.updateCachedBearerToken(freshToken, src, refreshedAtMs)
                    lastTokenRefreshTimeMs = refreshedAtMs
                }
            }
            if (isPlayerDisposed || currentMediaId != reloadMediaId) return
            val item = activeMediaItem ?: run {
                val (uri, _) = withContext(Dispatchers.IO) { currentResolveUriAndStartPos() }
                if (uri.toString().isBlank()) return
                activeMediaUri = uri
                buildMediaItemWithSubtitles(reloadMediaId, uri, currentExternalSubtitles).also {
                    activeMediaItem = it
                }
            }
            if (isPlayerDisposed || currentMediaId != reloadMediaId) return
            val resumeMs = (overridePositionMs ?: lastValidPositionMs).coerceAtLeast(0L)
            if (switchToSoftwareDecoder) {
                withContext(Dispatchers.Main) {
                    if (!isPlayerDisposed) {
                        decoderManager.selectVideoDecoder(DecoderMode.SOFTWARE)
                        currentFallbackState.usedDecoderFallback = true
                    }
                }
            }
            val baseSource = ClotubeMedia3Factory.createProgressiveMediaSource(
                item = item,
                dataSourceFactory = activeDataSourceFactory(bypassCache),
                useFfmpegExtractor = !currentFallbackState.usedExtractorFallback,
                fileSizeLookup = engine.fileSizeLookup
            )
            val source = wrapWithLoadedExternalSubtitle(baseSource)
            withContext(Dispatchers.Main) {
                if (isPlayerDisposed || currentMediaId != reloadMediaId) return@withContext
                exoPlayer.stop()
                exoPlayer.clearMediaItems()
                exoPlayer.setMediaSource(source, resumeMs)
                exoPlayer.setPlaybackSpeed(userSelectedPlaybackSpeed)
                exoPlayer.prepare()
                val shouldPlay = userIntendedToPlay && isScreenVisible()
                if (shouldPlay) requestPlaybackAudioFocus()
                exoPlayer.playWhenReady = shouldPlay
                if (shouldPlay) exoPlayer.play()
            }
        } catch (e: Exception) {
            Log.e(ClotubeMedia3Factory.MEDIA3_STREAM_TAG, "softReloadStream failed: ${e.message}", e)
        } finally {
            isReconnecting = false
            if (cancelWatchdog && !isPlayerDisposed && userIntendedToPlay && isScreenVisible() && !stallExhausted && !hasEnded && !isPlaybackEnded) {
                watchdogGeneration++
            }
        }
    }

    fun softReloadStream(
        forceTokenRefresh: Boolean = false,
        overridePositionMs: Long? = null,
        evictConnections: Boolean = false,
        bypassCache: Boolean = bypassCacheForEpisode,
        switchToSoftwareDecoder: Boolean = false
    ) {
        if (isReconnecting || isPlayerDisposed) return
        coroutineScope.launch {
            performReloadStream(
                forceTokenRefresh = forceTokenRefresh,
                overridePositionMs = overridePositionMs,
                evictConnections = evictConnections,
                bypassCache = bypassCache,
                switchToSoftwareDecoder = switchToSoftwareDecoder,
                cancelWatchdog = true
            )
        }
    }

    fun softReloadAtPosition(targetMs: Long) {
        val safeTarget = targetMs.coerceAtLeast(0L)
        lastValidPositionMs = safeTarget
        currentPositionMs = safeTarget
        softReloadStream(forceTokenRefresh = false, overridePositionMs = safeTarget, evictConnections = true)
    }

    val networkMonitor = remember {
        NetworkMonitor(
            context = context,
            hasRenderedFirstFrame = { isFirstFrameRendered }
        ) {
            if (pendingReloadOnReconnect || (isFirstFrameRendered && userIntendedToPlay && !hasEnded && !hasTerminalError)) {
                val blockCache = engine.blockCache
                val lastByteElapsed = blockCache?.lastProgressElapsedMs ?: 0L
                val lastByteAgoMs = if (lastByteElapsed > 0L) {
                    (SystemClock.elapsedRealtime() - lastByteElapsed).coerceAtLeast(0L)
                } else {
                    Long.MAX_VALUE
                }
                if (!pendingReloadOnReconnect && blockCache != null && lastByteAgoMs < WATCHDOG_ACTIVE_BYTE_GRACE_MS) {
                    Log.i(
                        ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                        "NETWORK_HANDOVER_DEFER lastByteAgoMs=$lastByteAgoMs isPlaying=${exoPlayer.isPlaying}"
                    )
                    return@NetworkMonitor
                }
                pendingReloadOnReconnect = false
                stallExhausted = false
                stallAttempts = 0
                softReloadStream(forceTokenRefresh = false, evictConnections = true)
            }
        }
    }

    // Unified silent-spinner stall watchdog covering initial open, resume, and mid-playback
    LaunchedEffect(exoPlayer, mediaId, userIntendedToPlay, isLifecycleStarted, hasEnded, isPlaybackEnded, stallExhausted, isPlayerDisposed, watchdogGeneration) {
        stallWatchdogJob?.cancel()
        stallWatchdogJob = null
        if (!userIntendedToPlay || !isScreenVisible() || isPlayerDisposed || hasEnded || isPlaybackEnded || stallExhausted) {
            return@LaunchedEffect
        }
        val activeJob = coroutineScope.launch {
            Log.i(
                BINGE_WATCHDOG_TAG,
                "WATCHDOG_ARMED mediaId=$mediaId resumeMs=$activeResumePosMs isFirstFrameRendered=$isFirstFrameRendered"
            )
            var lastProgressWallMs = System.currentTimeMillis()
            var lastObservedPosMs = exoPlayer.safePositionMs()
            var lastObservedTotalBufMs = exoPlayer.totalBufferedDuration.coerceAtLeast(0L)
            var lastObservedBytesFetched = engine.blockCache?.totalBytesFetched ?: 0L
            var lastDeferLogElapsedMs = 0L
            var continuousAdvanceBasePosMs = -1L

            while (isActive && userIntendedToPlay && isScreenVisible() && !isPlayerDisposed && !hasEnded && !isPlaybackEnded && !stallExhausted) {
                delay(WATCHDOG_POLL_INTERVAL_MS)
                val now = System.currentTimeMillis()
                val nowElapsed = SystemClock.elapsedRealtime()
                val blockCache = engine.blockCache
                val curBytesFetched = blockCache?.totalBytesFetched ?: 0L
                val lastByteElapsed = blockCache?.lastProgressElapsedMs ?: 0L
                val pos = exoPlayer.safePositionMs()
                val totalBuf = exoPlayer.totalBufferedDuration.coerceAtLeast(0L)
                val pbState = exoPlayer.playbackState
                val currentlyPlaying = exoPlayer.isPlaying
                val waitingForBuffer = isBuffering || pbState == Player.STATE_BUFFERING

                // Guard against silently staying paused/frozen once READY with userIntendedToPlay == true
                if (!isSeeking && !isReconnecting && pbState == Player.STATE_READY && !currentlyPlaying) {
                    if (!exoPlayer.playWhenReady && isScreenVisible()) {
                        requestPlaybackAudioFocus()
                        exoPlayer.playWhenReady = true
                        exoPlayer.play()
                    }
                }

                // Reset stallAttempts only after >= 10s of continuous forward playback
                if (currentlyPlaying && lastObservedPosMs >= 0L && pos > lastObservedPosMs + 50L) {
                    if (continuousAdvanceBasePosMs < 0L) continuousAdvanceBasePosMs = lastObservedPosMs
                    if (pos - continuousAdvanceBasePosMs >= CONTINUOUS_PROGRESS_RESET_MS && stallAttempts > 0) {
                        Log.i(
                            BINGE_WATCHDOG_TAG,
                            "RECOVERED mediaId=$currentMediaId advancedMs=${pos - continuousAdvanceBasePosMs} resetting stallAttempts=$stallAttempts->0"
                        )
                        stallAttempts = 0
                        continuousAdvanceBasePosMs = pos
                    }
                    lastObservedPosMs = pos
                    lastObservedTotalBufMs = totalBuf
                    lastObservedBytesFetched = curBytesFetched
                    lastDeferLogElapsedMs = 0L
                    lastProgressWallMs = now
                    continue
                }

                val shouldMonitorStall = waitingForBuffer || (hasRenderedFirstFrame && !currentlyPlaying && !isSeeking && pbState != Player.STATE_IDLE && pbState != Player.STATE_ENDED)
                if (!shouldMonitorStall || isReconnecting) {
                    lastProgressWallMs = 0L
                    lastObservedPosMs = pos
                    lastObservedTotalBufMs = totalBuf
                    lastObservedBytesFetched = curBytesFetched
                    lastDeferLogElapsedMs = 0L
                    if (!currentlyPlaying) continuousAdvanceBasePosMs = -1L
                    continue
                }

                val posAdvanced = lastObservedPosMs >= 0L && pos > lastObservedPosMs + 50L
                val bufGrew = lastObservedTotalBufMs >= 0L && totalBuf >= lastObservedTotalBufMs + BUFFER_GROWTH_PROGRESS_MS
                if (lastProgressWallMs == 0L || posAdvanced || bufGrew) {
                    lastProgressWallMs = now
                    lastObservedBytesFetched = curBytesFetched
                    lastDeferLogElapsedMs = 0L
                    if (posAdvanced || lastObservedPosMs < 0L) lastObservedPosMs = pos
                    if (bufGrew || lastObservedTotalBufMs < 0L) lastObservedTotalBufMs = totalBuf
                    continue
                }

                val stalledForMs = now - lastProgressWallMs
                val thresholdMs = if (!isFirstFrameRendered) INITIAL_STALL_TIMEOUT_MS else MID_PLAYBACK_STALL_TIMEOUT_MS
                if (stalledForMs < thresholdMs) continue

                val bytesDelta = (curBytesFetched - lastObservedBytesFetched).coerceAtLeast(0L)
                val hasByteTimestamp = blockCache != null && lastByteElapsed > 0L
                val lastByteAgoMs = if (hasByteTimestamp) (nowElapsed - lastByteElapsed).coerceAtLeast(0L) else -1L
                val deadSocket = if (hasByteTimestamp) {
                    lastByteAgoMs >= WATCHDOG_DEAD_SOCKET_TIMEOUT_MS
                } else {
                    stalledForMs >= WATCHDOG_DEAD_SOCKET_TIMEOUT_MS
                }
                val hardCapHit = stalledForMs >= WATCHDOG_HARD_CAP_TIMEOUT_MS && totalBuf < 500L

                if (blockCache != null && !deadSocket && !hardCapHit) {
                    if (lastDeferLogElapsedMs == 0L || nowElapsed - lastDeferLogElapsedMs >= WATCHDOG_DEFER_LOG_INTERVAL_MS) {
                        lastDeferLogElapsedMs = nowElapsed
                        val deferMsg = "WATCHDOG_DEFER posMs=$pos bufMs=$totalBuf bytesDelta=$bytesDelta lastByteAgoMs=$lastByteAgoMs state=$pbState"
                        Log.i(BINGE_WATCHDOG_TAG, deferMsg)
                        Log.i(ClotubeMedia3Factory.MEDIA3_STREAM_TAG, deferMsg)
                    }
                    continue
                }

                val triggerReason = when {
                    deadSocket -> "zero_bytes_15s"
                    hardCapHit -> "hard_cap_90s"
                    else -> "stall_timeout"
                }

                continuousAdvanceBasePosMs = -1L
                val targetPos = pos.takeIf { it > 0L } ?: lastValidPositionMs.coerceAtLeast(activeResumePosMs)
                val tokenAgeSec = ClotubeApp.getCachedBearerTokenAgeSec()
                val lastHttpCode = engine.streamDiagnostics?.lastHttpCode ?: 0
                val lastHttpSummary = engine.streamDiagnostics?.lastHttpErrorSummary.orEmpty()
                val offline = isActiveUriOffline()

                if (!offline && !networkMonitor.isConnected) {
                    Log.w(
                        BINGE_WATCHDOG_TAG,
                        "OFFLINE mediaId=$currentMediaId posMs=$targetPos bufferedMs=$totalBuf tokenAgeSec=$tokenAgeSec lastHttpCode=$lastHttpCode attempt=$stallAttempts useFfmpeg=${!currentFallbackState.usedExtractorFallback} bypassCache=$bypassCacheForEpisode"
                    )
                    isBuffering = false
                    isSeeking = false
                    isPlaying = false
                    pendingReloadOnReconnect = true
                    stallExhausted = true
                    Toast.makeText(context, "No internet connection", Toast.LENGTH_SHORT).show()
                    break
                }

                val nextAttempt = stallAttempts + 1
                if (nextAttempt > MAX_STALL_ATTEMPTS) {
                    val concreteReason = when {
                        lastHttpCode == 403 -> lastHttpSummary.ifBlank { "HTTP 403 quota / auth failed" }
                        lastHttpCode == 401 -> lastHttpSummary.ifBlank { "HTTP 401 auth failed" }
                        lastHttpCode == 429 -> lastHttpSummary.ifBlank { "HTTP 429 rate limit exceeded" }
                        lastHttpCode >= 400 -> lastHttpSummary.ifBlank { "HTTP $lastHttpCode" }
                        else -> "Stream stalled after 3 retries"
                    }
                    Log.e(
                        BINGE_WATCHDOG_TAG,
                        "EXHAUSTED mediaId=$currentMediaId posMs=$targetPos bufferedMs=$totalBuf tokenAgeSec=$tokenAgeSec lastHttpCode=$lastHttpCode attempt=$stallAttempts useFfmpeg=${!currentFallbackState.usedExtractorFallback} bypassCache=$bypassCacheForEpisode reason=$concreteReason"
                    )
                    stallExhausted = true
                    hasTerminalError = true
                    userIntendedToPlay = false
                    isBuffering = false
                    isSeeking = false
                    isPlaying = false
                    exoPlayer.playWhenReady = false
                    Toast.makeText(context, concreteReason, Toast.LENGTH_LONG).show()
                    break
                }

                stallAttempts = nextAttempt
                val needTokenRefresh = !offline && (
                    isTokenMissingOrStale(TOKEN_MAX_AGE_FOR_STALL_REFRESH_MS) ||
                        lastHttpCode == 401 ||
                        lastHttpCode == 403
                    )
                val switchExtractor = nextAttempt >= 2
                val useBypassCache = nextAttempt >= 3
                val useSoftwareVideo = nextAttempt >= 3 && (hasRenderedFirstFrame || isFirstFrameRendered)

                if (!currentFallbackState.usedExtractorFallback) {
                    hasStalledWithFfmpeg = true
                }
                if (switchExtractor) {
                    currentFallbackState.usedExtractorFallback = true
                }
                if (useBypassCache) {
                    bypassCacheForEpisode = true
                }

                val triggerMsg = "WATCHDOG_TRIGGER mediaId=$currentMediaId posMs=$targetPos bufMs=$totalBuf bytesDelta=$bytesDelta lastByteAgoMs=$lastByteAgoMs isSeekable=${exoPlayer.isCurrentMediaItemSeekable} reason=$triggerReason stalledForMs=$stalledForMs tokenAgeSec=$tokenAgeSec lastHttpCode=$lastHttpCode attempt=$nextAttempt useFfmpeg=${!currentFallbackState.usedExtractorFallback} bypassCache=$bypassCacheForEpisode refreshToken=$needTokenRefresh swVideo=$useSoftwareVideo"
                Log.w(BINGE_WATCHDOG_TAG, triggerMsg)
                Log.w(ClotubeMedia3Factory.MEDIA3_STREAM_TAG, triggerMsg)
                performReloadStream(
                    forceTokenRefresh = needTokenRefresh,
                    overridePositionMs = targetPos,
                    evictConnections = true,
                    bypassCache = useBypassCache || bypassCacheForEpisode,
                    switchToSoftwareDecoder = useSoftwareVideo,
                    cancelWatchdog = false
                )
                lastProgressWallMs = System.currentTimeMillis()
                lastObservedPosMs = -1L
                lastObservedTotalBufMs = -1L
                lastObservedBytesFetched = engine.blockCache?.totalBytesFetched ?: 0L
                lastDeferLogElapsedMs = 0L
            }
        }
        stallWatchdogJob = activeJob
    }

    // Main ExoPlayer listener (session-scoped so episode swaps never tear down ExoPlayer)
    DisposableEffect(exoPlayer) {
        networkMonitor.register()
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = (playbackState == Player.STATE_BUFFERING)
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        if (stallExhausted || hasTerminalError) {
                            isBuffering = false
                        }
                    }
                    Player.STATE_READY -> {
                        unlockSeeking()
                        val dur = exoPlayer.safeDurationMs()
                        if (dur > 0L) {
                            durationMs = dur
                            lastValidDurationMs = maxOf(lastValidDurationMs, dur)
                        }
                        if (!hasLoggedFirstReady) {
                            hasLoggedFirstReady = true
                            Log.i(
                                ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                                "STATE_READY mediaId=$currentMediaId useFfmpeg=${!currentFallbackState.usedExtractorFallback} isCurrentMediaItemSeekable=${exoPlayer.isCurrentMediaItemSeekable} duration=${exoPlayer.duration}"
                            )
                        }
                        if (!hasAppliedResumeSeek && activeResumePosMs > 3_000L && exoPlayer.isCurrentMediaItemSeekable) {
                            val readyPos = exoPlayer.safePositionMs()
                            if (readyPos < 2_000L) {
                                Log.i(
                                    ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                                    "RESUME_SEEK_ENFORCE mediaId=$currentMediaId targetMs=$activeResumePosMs curPos=$readyPos"
                                )
                                exoPlayer.seekTo(activeResumePosMs)
                                currentPositionMs = activeResumePosMs
                                lastValidPositionMs = maxOf(lastValidPositionMs, activeResumePosMs)
                            }
                            hasAppliedResumeSeek = true
                        }
                        if (!isScreenVisible()) {
                            exoPlayer.pause()
                            isPlaying = false
                        } else if (userIntendedToPlay && !hasEnded && !stallExhausted) {
                            requestPlaybackAudioFocus()
                            if (!exoPlayer.playWhenReady) exoPlayer.playWhenReady = true
                            if (!exoPlayer.isPlaying) exoPlayer.play()
                        }
                        trackRevision++
                    }
                    Player.STATE_ENDED -> {
                        stallWatchdogJob?.cancel()
                        stallWatchdogJob = null
                        unlockSeeking()
                        val playerLen = exoPlayer.safeDurationMs()
                        val totalDur = maxOf(lastValidDurationMs, durationMs, playerLen, currentFallbackDurationMs).coerceAtLeast(0L)
                        if (totalDur > 0L) lastValidDurationMs = totalDur
                        val isPrematureEof = totalDur > 0L && lastValidPositionMs > 0L && lastValidPositionMs < (totalDur - 15_000L)
                        if (isPrematureEof && hasStartedOnce) {
                            isPlaying = false
                            isBuffering = true
                            isPlaybackEnded = false
                            if (networkMonitor.isConnected) {
                                softReloadStream(forceTokenRefresh = false)
                            } else {
                                pendingReloadOnReconnect = true
                            }
                        } else {
                            isPlaying = false
                            isBuffering = false
                            isPlaybackEnded = true
                            hasEnded = true
                            val endPos = exoPlayer.safePositionMs()
                            sessionManager.updatePlaybackState(isPlaying = false, currentPositionMs = endPos)
                            val hadValidPlayback = hasStartedOnce || isFirstFrameRendered || (totalDur > 0L && lastValidPositionMs >= totalDur * 0.90f)
                            if (hadValidPlayback) {
                                currentOnPlaybackEndedWithMetrics?.invoke(lastValidPositionMs, totalDur)
                            }
                            currentOnPlaybackEnded?.invoke()
                        }
                    }
                    else -> Unit
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) {
                    isPlaybackEnded = false
                    hasStartedOnce = true
                    isBuffering = false
                    val pos = exoPlayer.safePositionMs()
                    val dur = exoPlayer.safeDurationMs()
                    if (pos > 0L) lastValidPositionMs = pos
                    if (dur > 0L) {
                        durationMs = dur
                        lastValidDurationMs = maxOf(lastValidDurationMs, dur)
                    }
                    currentOnPlaybackTimeUpdated?.invoke(lastValidPositionMs, lastValidDurationMs)
                } else if (exoPlayer.playbackState == Player.STATE_READY) {
                    val curPos = exoPlayer.safePositionMs()
                    val curDur = exoPlayer.safeDurationMs()
                    if (curPos > 0L) lastValidPositionMs = curPos
                    if (curDur > 0L) {
                        durationMs = curDur
                        lastValidDurationMs = maxOf(lastValidDurationMs, curDur)
                    }
                    currentOnPlaybackPauseOrStop?.invoke(curPos, curDur, lastValidPositionMs, lastValidDurationMs)
                }
                sessionManager.updatePlaybackState(isPlaying = playing, currentPositionMs = exoPlayer.safePositionMs())
            }

            override fun onRenderedFirstFrame() {
                hasRenderedFirstFrame = true
                isFirstFrameRendered = true
                unlockSeeking()
                val pbState = exoPlayer.playbackState
                if (pbState == Player.STATE_READY || exoPlayer.isPlaying) {
                    isBuffering = false
                    if (userIntendedToPlay && isScreenVisible() && !hasEnded && !stallExhausted && !hasTerminalError) {
                        requestPlaybackAudioFocus()
                        if (!exoPlayer.playWhenReady) {
                            exoPlayer.playWhenReady = true
                        }
                        if (!exoPlayer.isPlaying) {
                            exoPlayer.play()
                        }
                    }
                } else if (pbState == Player.STATE_BUFFERING && userIntendedToPlay && !stallExhausted && !hasTerminalError) {
                    // Keep buffering state honest if the first frame rendered before playback buffer filled.
                    isBuffering = true
                    if (isScreenVisible()) {
                        requestPlaybackAudioFocus()
                        if (!exoPlayer.playWhenReady) exoPlayer.playWhenReady = true
                        exoPlayer.play()
                    }
                } else {
                    isBuffering = false
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT) {
                    unlockSeeking()
                    if (!isDragging && accumulatedSeekTargetMs < 0L) {
                        val pos = newPosition.positionMs.coerceAtLeast(0L)
                        currentPositionMs = pos
                        if (pos > 0L) lastValidPositionMs = pos
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                trackRevision++
                applyStickyTrackPreferences(tracks)
            }

            override fun onPlayerError(error: PlaybackException) {
                val state = currentFallbackState
                val item = activeMediaItem
                val uri = activeMediaUri
                val isRemoteUri = uri != null &&
                    !uri.scheme.equals("file", ignoreCase = true) &&
                    !uri.scheme.equals("content", ignoreCase = true)
                val sanitizedUri = uri?.let { raw ->
                    val sensitive = setOf("access_token", "key", "signature", "token")
                    val names = raw.queryParameterNames
                    if (names.isEmpty()) raw.toString()
                    else {
                        val b = raw.buildUpon().clearQuery()
                        for (n in names) {
                            b.appendQueryParameter(n, if (n.lowercase() in sensitive) "REDACTED" else raw.getQueryParameter(n))
                        }
                        b.build().toString()
                    }
                } ?: "null"
                Log.w(
                    ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                    "onPlayerError code=${error.errorCodeName} cause=${error.cause?.javaClass?.simpleName}:${error.cause?.message} useFfmpeg=${!state.usedExtractorFallback} isOffline=${!isRemoteUri} uri=$sanitizedUri"
                )
                val isHdrFfmpegReject = generateSequence<Throwable>(error) { it.cause }
                    .any { it.message?.contains("HDR metadata", ignoreCase = true) == true }
                if (isHdrFfmpegReject && currentMediaId.isNotBlank()) {
                    hdrHwExtractorMediaIds.add(currentMediaId)
                }
                val isLocalFileError = !isRemoteUri && (
                    error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ||
                        error.errorCode == PlaybackException.ERROR_CODE_IO_NO_PERMISSION
                    )
                val targetPos = exoPlayer.safePositionMs().takeIf { it > 0L } ?: lastValidPositionMs.coerceAtLeast(activeResumePosMs)

                val httpError = generateSequence<Throwable>(error) { it.cause }
                    .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                    .firstOrNull()
                val httpCode = httpError?.responseCode ?: engine.streamDiagnostics?.lastHttpCode ?: 0
                val isAuthHttpError = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS &&
                    httpError != null &&
                    (httpError.responseCode == 401 || httpError.responseCode == 403)
                val isTransientIoError = error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED

                val isParsingError = error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
                val isFfmpegReadError = error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE

                val isDecoderError = error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES

                // 0. Range length override guard: retry once without overriding DataSpec.length
                if (!isLocalFileError && !state.usedLengthOverrideFallback && error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE && item != null) {
                    state.usedLengthOverrideFallback = true
                    state.disableLengthOverride = true
                    engine.overrideFileSizeLengthFlag?.set(false)
                    Log.w(
                        ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                        "READ_POSITION_OUT_OF_RANGE mediaId=$currentMediaId fileSize=${engine.fileSizeLookup?.invoke(currentMediaId)}; retrying once without overriding DataSpec.length at ${targetPos}ms"
                    )
                    val baseSource = ClotubeMedia3Factory.createProgressiveMediaSource(
                        item = item,
                        dataSourceFactory = activeDataSourceFactory(),
                        useFfmpegExtractor = !state.usedExtractorFallback,
                        fileSizeLookup = engine.fileSizeLookup
                    )
                    val retrySource = wrapWithLoadedExternalSubtitle(baseSource)
                    exoPlayer.stop()
                    exoPlayer.clearMediaItems()
                    exoPlayer.setMediaSource(retrySource, targetPos)
                    exoPlayer.setPlaybackSpeed(userSelectedPlaybackSpeed)
                    exoPlayer.prepare()
                    val shouldPlay = userIntendedToPlay && isScreenVisible()
                    if (shouldPlay) requestPlaybackAudioFocus()
                    exoPlayer.playWhenReady = shouldPlay
                    if (shouldPlay) exoPlayer.play()
                    return
                }

                // 1. Remote Drive URI: 1-shot 401/403 token refresh or transient IO retry
                if (isRemoteUri && networkMonitor.isConnected && !state.usedAuthRetry && (isAuthHttpError || isTransientIoError) && item != null) {
                    state.usedAuthRetry = true
                    val errorMediaId = currentMediaId
                    Log.w(
                        ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                        "Auth/IO retry (${error.errorCodeName} http=$httpCode) at ${targetPos}ms for $errorMediaId"
                    )
                    coroutineScope.launch {
                        if (engine.okHttpClient != null) {
                            ClotubeMedia3Factory.evictStaleConnections(engine.okHttpClient, reason = "auth_io_retry")
                        }
                        val freshToken = withContext(Dispatchers.IO) {
                            effectiveTokenRefreshProvider.refreshAccessToken()?.takeIf { it.isNotBlank() }
                        }
                        if (freshToken != null) {
                            val refreshedAtMs = ClotubeApp.cachedBearerTokenTimestampMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                            val src = ClotubeApp.cachedBearerTokenSource.takeIf { it != "NONE" } ?: "GMS"
                            ClotubeApp.updateCachedBearerToken(freshToken, src, refreshedAtMs)
                            lastTokenRefreshTimeMs = refreshedAtMs
                        }
                        if (isPlayerDisposed || currentMediaId != errorMediaId) return@launch
                        val baseRetrySource = ClotubeMedia3Factory.createProgressiveMediaSource(
                            item = item,
                            dataSourceFactory = activeDataSourceFactory(),
                            useFfmpegExtractor = !state.usedExtractorFallback,
                            fileSizeLookup = engine.fileSizeLookup
                        )
                        val retrySource = wrapWithLoadedExternalSubtitle(baseRetrySource)
                        exoPlayer.stop()
                        exoPlayer.clearMediaItems()
                        exoPlayer.setMediaSource(retrySource, targetPos)
                        exoPlayer.setPlaybackSpeed(userSelectedPlaybackSpeed)
                        exoPlayer.prepare()
                        val shouldPlay = userIntendedToPlay && isScreenVisible()
                        if (shouldPlay) requestPlaybackAudioFocus()
                        exoPlayer.playWhenReady = shouldPlay
                        if (shouldPlay) exoPlayer.play()
                    }
                    return
                }

                // 2. Container / probe / unrecovered FFmpeg read error -> 1-shot DefaultMediaSourceFactory fallback
                if (!state.usedExtractorFallback && !isLocalFileError && !isAuthHttpError && item != null && (isParsingError || isFfmpegReadError)) {
                    state.usedExtractorFallback = true
                    Log.w(
                        ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                        "Extractor fallback to DefaultMediaSourceFactory (${error.errorCodeName}) at ${targetPos}ms"
                    )
                    val baseFallbackSource = ClotubeMedia3Factory.createProgressiveMediaSource(
                        item = item,
                        dataSourceFactory = activeDataSourceFactory(),
                        useFfmpegExtractor = false,
                        fileSizeLookup = engine.fileSizeLookup
                    )
                    val fallbackSource = wrapWithLoadedExternalSubtitle(baseFallbackSource)
                    exoPlayer.stop()
                    exoPlayer.clearMediaItems()
                    exoPlayer.setMediaSource(fallbackSource, targetPos)
                    exoPlayer.setPlaybackSpeed(userSelectedPlaybackSpeed)
                    exoPlayer.prepare()
                    val shouldPlay = userIntendedToPlay && isScreenVisible()
                    if (shouldPlay) requestPlaybackAudioFocus()
                    exoPlayer.playWhenReady = shouldPlay
                    if (shouldPlay) exoPlayer.play()
                    return
                }

                // 3. Decoder init / runtime decode error -> 1-shot non-hardware fallback via DecoderManager
                if (!state.usedDecoderFallback && item != null && isDecoderError) {
                    state.usedDecoderFallback = true
                    val isAudioRendererFailure = (error as? ExoPlaybackException)
                        ?.takeIf { it.type == ExoPlaybackException.TYPE_RENDERER }
                        ?.let { exoPlayer.getRendererType(it.rendererIndex) == MEDIA3_TRACK_TYPE_AUDIO } == true
                    if (isAudioRendererFailure) {
                        decoderManager.selectAudioDecoder(DecoderMode.FFMPEG)
                    } else {
                        decoderManager.selectVideoDecoder(DecoderMode.SOFTWARE)
                    }
                    Log.w(
                        ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                        "Decoder fallback (${if (isAudioRendererFailure) "audio=FFMPEG" else "video=SOFTWARE"}, ${error.errorCodeName}) at ${targetPos}ms"
                    )
                    val baseSource = ClotubeMedia3Factory.createProgressiveMediaSource(
                        item = item,
                        dataSourceFactory = activeDataSourceFactory(),
                        useFfmpegExtractor = !state.usedExtractorFallback,
                        fileSizeLookup = engine.fileSizeLookup
                    )
                    val source = wrapWithLoadedExternalSubtitle(baseSource)
                    exoPlayer.stop()
                    exoPlayer.clearMediaItems()
                    exoPlayer.setMediaSource(source, targetPos)
                    exoPlayer.setPlaybackSpeed(userSelectedPlaybackSpeed)
                    exoPlayer.prepare()
                    val shouldPlay = userIntendedToPlay && isScreenVisible()
                    if (shouldPlay) requestPlaybackAudioFocus()
                    exoPlayer.playWhenReady = shouldPlay
                    if (shouldPlay) exoPlayer.play()
                    return
                }

                // 4. Terminal error: stop loading indicators and do not loop
                val errDetail = engine.streamDiagnostics?.lastHttpErrorSummary
                    ?.takeIf { it.isNotBlank() && httpCode in intArrayOf(401, 403, 429) }
                    ?: error.errorCodeName
                Log.e(
                    ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                    "Terminal playback error (${error.errorCodeName} http=$httpCode detail=$errDetail): ${error.message}",
                    error
                )
                stallWatchdogJob?.cancel()
                stallWatchdogJob = null
                hasTerminalError = true
                stallExhausted = true
                unlockSeeking()
                isBuffering = false
                isSeeking = false
                isPlaying = false
                isPlaybackEnded = false
                Toast.makeText(context, "Playback error: $errDetail", Toast.LENGTH_SHORT).show()
            }
        }

        exoPlayer.addListener(listener)
        onDispose {
            isPlayerDisposed = true
            networkMonitor.unregister()
            stallWatchdogJob?.cancel()
            stallWatchdogJob = null
            seekDebounceJob?.cancel()
            seekDebounceJob = null
            seekWatchdogJob?.cancel()
            seekWatchdogJob = null
            seekSafetyUnlockJob?.cancel()
            seekSafetyUnlockJob = null

            val disposePos = exoPlayer.safePositionMs()
            val disposeDur = exoPlayer.safeDurationMs()
            if (disposePos > 0L) lastValidPositionMs = disposePos
            if (disposeDur > 0L) {
                durationMs = disposeDur
                lastValidDurationMs = maxOf(lastValidDurationMs, disposeDur)
            }
            currentOnPlaybackPauseOrStop?.invoke(disposePos, disposeDur, lastValidPositionMs, lastValidDurationMs)
            currentOnSessionDisposing?.invoke()

            playerViewRef?.player = null
            playerViewRef = null
            exoPlayer.removeListener(listener)
            runCatching { engine.blockCache?.release() }
            if (engine.ownsOkHttpClient && engine.okHttpClient != null) {
                val clientToClose = engine.okHttpClient
                CoroutineScope(Dispatchers.IO).launch {
                    ClotubeMedia3Factory.cancelAllCalls(clientToClose)
                    ClotubeMedia3Factory.evictStaleConnections(clientToClose, reason = "player_dispose")
                }
            }
            runCatching { exoPlayer.stop() }
            runCatching { decoderManager.detach() }
            runCatching { exoPlayer.release() }
        }
    }

    // Load stream for active mediaId
    LaunchedEffect(mediaId) {
        stallWatchdogJob?.cancel()
        stallWatchdogJob = null
        seekWatchdogJob?.cancel()
        seekWatchdogJob = null
        lastObservedMediaId = mediaId
        resetUiState(effectiveStartPositionMs, fallbackDurationMs)
        fallbackState.reset()
        decoderManager.selectVideoDecoder(DecoderMode.AUTO)
        decoderManager.selectAudioDecoder(DecoderMode.AUTO)
        hasAppliedStickyTracks = false
        hasAppliedStickySubtitles = false
        hasAppliedStickyAudio = false
        userManuallySelectedSubtitles = false
        userManuallySelectedAudio = false
        hasRenderedFirstFrame = false
        hasLoggedFirstReady = false
        isBuffering = true
        trackRevision++

        val (uri, resumePosMs) = withContext(Dispatchers.IO) {
            currentResolveUriAndStartPos()
        }
        if (uri.toString().isBlank()) {
            isBuffering = false
            hasTerminalError = true
            Toast.makeText(context, "Stream link resolution failed", Toast.LENGTH_SHORT).show()
            return@LaunchedEffect
        }

        activeMediaUri = uri
        activeResumePosMs = resumePosMs.coerceAtLeast(0L)
        hasAppliedResumeSeek = (activeResumePosMs <= 3_000L)
        currentPositionMs = activeResumePosMs
        lastValidPositionMs = activeResumePosMs

        val item = buildMediaItemWithSubtitles(mediaId, uri, currentExternalSubtitles)
        activeMediaItem = item
        val skipFfmpegForHdr = mediaId in hdrHwExtractorMediaIds
        if (skipFfmpegForHdr) {
            fallbackState.usedExtractorFallback = true
        }
        val mediaSource = ClotubeMedia3Factory.createProgressiveMediaSource(
            item = item,
            dataSourceFactory = activeDataSourceFactory(bypassCache = false),
            useFfmpegExtractor = !skipFfmpegForHdr,
            fileSizeLookup = engine.fileSizeLookup
        )

        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        val initialSpeed = withContext(Dispatchers.IO) {
            AppSettingsPreferences.getSnapshot(context).defaultSpeed.coerceIn(0.5f, 2.0f)
        }
        userSelectedPlaybackSpeed = initialSpeed
        currentSpeed = initialSpeed
        val isOffline = uri.scheme.equals("file", ignoreCase = true) || uri.scheme.equals("content", ignoreCase = true)
        val tokenPresent = !ClotubeApp.cachedBearerToken.isNullOrBlank()
        val tokenAgeSec = ClotubeApp.getCachedBearerTokenAgeSec()
        val fileSize = engine.fileSizeLookup?.invoke(mediaId) ?: -1L
        Log.i(
            ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
            "LOAD_START mediaId=$mediaId resumeMs=$activeResumePosMs useFfmpeg=${!skipFfmpegForHdr} tokenPresent=$tokenPresent tokenAgeSec=$tokenAgeSec offline=$isOffline fileSize=$fileSize"
        )
        exoPlayer.setMediaSource(mediaSource, activeResumePosMs)
        exoPlayer.setPlaybackSpeed(initialSpeed)
        exoPlayer.prepare()
        val shouldPlay = isScreenVisible()
        if (shouldPlay) requestPlaybackAudioFocus()
        exoPlayer.playWhenReady = shouldPlay
        if (shouldPlay) exoPlayer.play()
        currentOnMediaPreparedForId?.invoke(mediaId)
    }

    // Lifecycle observer (PiP-aware pause/stop/resume)
    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            val inPip = isInPipNow()
            when (event) {
                Lifecycle.Event.ON_START -> {
                    isLifecycleStarted = true
                }
                Lifecycle.Event.ON_PAUSE -> {
                    if (!inPip) {
                        isLifecycleStarted = false
                        stallWatchdogJob?.cancel()
                        stallWatchdogJob = null
                        seekDebounceJob?.cancel()
                        seekDebounceJob = null
                        seekWatchdogJob?.cancel()
                        seekWatchdogJob = null
                        isBuffering = false
                        if (exoPlayer.isPlaying) {
                            exoPlayer.pause()
                        }
                        val pauseTime = exoPlayer.safePositionMs()
                        val pauseDur = exoPlayer.safeDurationMs()
                        if (pauseTime > 0L) lastValidPositionMs = pauseTime
                        if (pauseDur > 0L) {
                            durationMs = pauseDur
                            lastValidDurationMs = maxOf(lastValidDurationMs, pauseDur)
                        }
                        currentOnPlaybackPauseOrStop?.invoke(pauseTime, pauseDur, lastValidPositionMs, lastValidDurationMs)
                        isPlaying = false
                        bluetoothAudioKeepAlive.stop()
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    if (!inPip) {
                        isLifecycleStarted = false
                        stallWatchdogJob?.cancel()
                        stallWatchdogJob = null
                        seekDebounceJob?.cancel()
                        seekDebounceJob = null
                        seekWatchdogJob?.cancel()
                        seekWatchdogJob = null
                        isBuffering = false
                        val preStopTime = exoPlayer.safePositionMs()
                        val preStopDur = exoPlayer.safeDurationMs()
                        if (exoPlayer.isPlaying) {
                            exoPlayer.pause()
                        }
                        if (preStopTime > 0L) lastValidPositionMs = preStopTime
                        if (preStopDur > 0L) {
                            durationMs = preStopDur
                            lastValidDurationMs = maxOf(lastValidDurationMs, preStopDur)
                        }
                        currentOnPlaybackPauseOrStop?.invoke(preStopTime, preStopDur, lastValidPositionMs, lastValidDurationMs)
                        isPlaying = false
                        sessionManager.updatePlaybackState(isPlaying = false, currentPositionMs = lastValidPositionMs)
                        bluetoothAudioKeepAlive.stop()
                        playerViewRef?.onPause()
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    isLifecycleStarted = true
                    bluetoothAudioKeepAlive.start()
                    playerViewRef?.onResume()
                    playerViewRef?.let { viewRef ->
                        if (viewRef.player == null) {
                            viewRef.player = exoPlayer
                        }
                    }
                    sessionManager.updatePlaybackState(
                        isPlaying = exoPlayer.isPlaying,
                        currentPositionMs = exoPlayer.safePositionMs()
                    )
                }
                Lifecycle.Event.ON_DESTROY -> {
                    isLifecycleStarted = false
                    stallWatchdogJob?.cancel()
                    stallWatchdogJob = null
                    seekDebounceJob?.cancel()
                    seekDebounceJob = null
                    seekWatchdogJob?.cancel()
                    seekWatchdogJob = null
                    effectiveAudioFocusManager.cancelPendingResume()
                    abandonPlaybackAudioFocus()
                    bluetoothAudioKeepAlive.release()
                    runCatching { exoPlayer.stop() }
                    isPlaying = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(isPlaying) {
        if (isPlaying) requestPlaybackAudioFocus()
        sessionManager.updatePlaybackState(isPlaying = isPlaying, currentPositionMs = exoPlayer.safePositionMs())
        currentOnIsPlayingChanged?.invoke(isPlaying)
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

    // Position polling loop (~250-500ms)
    LaunchedEffect(exoPlayer, isDragging, accumulatedSeekTargetMs) {
        while (isActive) {
            delay(300L)
            if (!isTransitioningToNewMedia && !isDragging && accumulatedSeekTargetMs < 0L) {
                val pos = exoPlayer.safePositionMs()
                val buf = exoPlayer.safeBufferedMs()
                val dur = exoPlayer.safeDurationMs()
                bufferedPositionMs = buf
                if (dur > 0L) {
                    durationMs = dur
                    lastValidDurationMs = maxOf(lastValidDurationMs, dur)
                }
                if (!isSeeking && (!isBuffering || exoPlayer.isPlaying)) {
                    val awaitingResumeSeek = !hasAppliedResumeSeek && activeResumePosMs > 3_000L
                    if (!awaitingResumeSeek && (pos > 0L || exoPlayer.isPlaying)) {
                        currentPositionMs = pos
                        if (pos > 0L) lastValidPositionMs = maxOf(lastValidPositionMs, pos)
                    } else if (awaitingResumeSeek && pos >= 2_000L) {
                        hasAppliedResumeSeek = true
                        currentPositionMs = pos
                        lastValidPositionMs = maxOf(lastValidPositionMs, pos)
                    }
                    if (exoPlayer.isPlaying && pos > 0L) {
                        isFirstFrameRendered = true
                        hasRenderedFirstFrame = true
                        isBuffering = false
                    }
                }
            }
        }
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
    val activeFraction = displayFraction
    val displayPositionMs = displayedCurrentTimeMs

    var trackWidthPx by remember { mutableFloatStateOf(0f) }

    // Volume & Brightness Gesture States
    val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var currentVolumeInt by remember { mutableIntStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var volumeAccumulator by remember { mutableFloatStateOf(currentVolumeInt.toFloat()) }

    val initialBrightness = remember {
        val wb = activity?.window?.attributes?.screenBrightness ?: -1f
        if (wb >= 0f) wb else {
            val sys = try {
                Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
            } catch (_: Exception) { 128 }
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
            delay(350)
            activeGestureMode = null
        }
    }

    // Dialogs & Overlays
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showSubtitleDialog by remember { mutableStateOf(false) }
    var showAudioTrackDialog by remember { mutableStateOf(false) }
    var showStatsOverlay by remember { mutableStateOf(false) }

    val trackPrefs by PlaybackTrackPreferences.getTrackPreferencesFlow(context)
        .collectAsState(initial = TrackPreferenceState())
    var currentSubScale by remember(trackPrefs.subtitleScalePercent) {
        mutableIntStateOf(
            trackPrefs.subtitleScalePercent.coerceIn(
                PlaybackTrackPreferences.MIN_SUBTITLE_SCALE_PERCENT,
                PlaybackTrackPreferences.MAX_SUBTITLE_SCALE_PERCENT
            )
        )
    }
    var osdBadgeText by remember { mutableStateOf<String?>(null) }
    var osdDismissJob by remember { mutableStateOf<Job?>(null) }
    var scaleSaveDebounceJob by remember { mutableStateOf<Job?>(null) }

    fun triggerOsdBadge(text: String) {
        osdBadgeText = text
        osdDismissJob?.cancel()
        osdDismissJob = coroutineScope.launch {
            delay(1500)
            osdBadgeText = null
        }
    }

    fun applyLiveSubtitleScale(scalePercent: Int) {
        val clamped = scalePercent.coerceIn(
            PlaybackTrackPreferences.MIN_SUBTITLE_SCALE_PERCENT,
            PlaybackTrackPreferences.MAX_SUBTITLE_SCALE_PERCENT
        )
        playerViewRef?.subtitleView?.apply {
            setApplyEmbeddedFontSizes(clamped == PlaybackTrackPreferences.DEFAULT_SUBTITLE_SCALE_PERCENT)
            setApplyEmbeddedStyles(clamped == PlaybackTrackPreferences.DEFAULT_SUBTITLE_SCALE_PERCENT)
            setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * (clamped / 100f))
        }
    }

    fun updateAndPersistSubtitleScale(newScale: Int, showOsd: Boolean) {
        val clamped = newScale.coerceIn(
            PlaybackTrackPreferences.MIN_SUBTITLE_SCALE_PERCENT,
            PlaybackTrackPreferences.MAX_SUBTITLE_SCALE_PERCENT
        )
        currentSubScale = clamped
        applyLiveSubtitleScale(clamped)
        scaleSaveDebounceJob?.cancel()
        scaleSaveDebounceJob = coroutineScope.launch(Dispatchers.IO) {
            delay(350L)
            PlaybackTrackPreferences.saveSubtitleScale(context, clamped)
        }
        if (showOsd) {
            triggerOsdBadge("Subtitle Size: $clamped%")
        }
    }

    fun applyExternalSubtitleToPlayer(localSub: LocalSubtitleFile?) {
        coroutineScope.launch {
            val uri = activeMediaUri ?: withContext(Dispatchers.IO) { currentResolveUriAndStartPos().first }
            if (uri.toString().isBlank() || isPlayerDisposed) return@launch
            activeMediaUri = uri
            val item = activeMediaItem ?: buildMediaItemWithSubtitles(currentMediaId, uri, currentExternalSubtitles).also {
                activeMediaItem = it
            }
            val primarySource = ClotubeMedia3Factory.createProgressiveMediaSource(
                item = item,
                dataSourceFactory = dataSourceFactory,
                useFfmpegExtractor = !currentFallbackState.usedExtractorFallback,
                fileSizeLookup = engine.fileSizeLookup
            )
            val mergedSource = wrapWithLoadedExternalSubtitle(primarySource, localSub)
            val savedPos = exoPlayer.safePositionMs().takeIf { it > 0L } ?: lastValidPositionMs.coerceAtLeast(0L)
            val wasPlaying = exoPlayer.playWhenReady || isPlaying

            loadedExternalSubtitle = localSub
            userManuallySelectedSubtitles = (localSub != null)
            hasAppliedStickySubtitles = (localSub != null)
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            exoPlayer.setMediaSource(mergedSource, savedPos)
            exoPlayer.setPlaybackSpeed(userSelectedPlaybackSpeed)
            val shouldDisableText = localSub == null && !trackPrefs.subtitlesEnabled
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                .buildUpon()
                .clearOverridesOfType(MEDIA3_TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(MEDIA3_TRACK_TYPE_TEXT, shouldDisableText)
                .build()
            exoPlayer.prepare()
            exoPlayer.playWhenReady = wasPlaying
            trackRevision++
            if (localSub != null) {
                triggerOsdBadge("Loaded: ${localSub.displayName}")
                if (localSub.extension == "sub") {
                    Toast.makeText(
                        context,
                        "Note: Binary VobSub .sub requires an .idx file; text .sub loaded.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } else {
                triggerOsdBadge("External subtitle removed")
            }
        }
    }

    val subtitlePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { pickedUri: Uri? ->
        if (pickedUri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val result = stageLocalSubtitleFile(context, pickedUri)
            result.onSuccess { sub ->
                applyExternalSubtitleToPlayer(sub)
            }.onFailure { err ->
                val msg = if (err is IllegalArgumentException) {
                    "Unsupported subtitle format. Choose .srt, .ass, .vtt, .sub, or .ssa"
                } else {
                    err.message ?: "Failed to load local subtitle"
                }
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Live subtitle scaling without reloading stream
    LaunchedEffect(currentSubScale, playerViewRef) {
        applyLiveSubtitleScale(currentSubScale)
    }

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

    LaunchedEffect(areControlsVisible, isPlaying, isScrubbing, isAnyModalOpen) {
        if (areControlsVisible) {
            resetInactivityTimer()
        } else {
            autoHideJob?.cancel()
        }
    }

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

    // Unified Seek Dispatcher with 350ms Debounce
    fun queueDebouncedSeek(deltaMs: Long) {
        val playerDur = exoPlayer.safeDurationMs()
        val totalDuration = when {
            playerDur > 0L -> playerDur
            durationMs > 0L -> durationMs
            else -> fallbackDurationMs
        }.coerceAtLeast(0L)
        val playerPos = exoPlayer.safePositionMs()
        val currentBase = if (accumulatedSeekTargetMs >= 0L) accumulatedSeekTargetMs else playerPos
        val newTarget = if (totalDuration > 0L) {
            (currentBase + deltaMs).coerceIn(0L, totalDuration)
        } else {
            (currentBase + deltaMs).coerceAtLeast(0L)
        }

        accumulatedSeekTargetMs = newTarget
        currentPositionMs = newTarget
        lastValidPositionMs = newTarget
        lockSeekingWithSafetyTimeout()
        isBuffering = true

        seekDebounceJob?.cancel()
        seekDebounceJob = coroutineScope.launch {
            delay(350)
            val finalTarget = accumulatedSeekTargetMs
            accumulatedSeekTargetMs = -1L

            if (finalTarget >= 0L) {
                Log.i(
                    ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                    "SEEK_REQ targetMs=$finalTarget fromMs=${exoPlayer.safePositionMs()} seekable=${exoPlayer.isCurrentMediaItemSeekable}"
                )
                exoPlayer.seekTo(finalTarget)
                currentPositionMs = finalTarget
                lastValidPositionMs = finalTarget
                lockSeekingWithSafetyTimeout()
                if (!exoPlayer.isPlaying && userIntendedToPlay) {
                    requestPlaybackAudioFocus()
                    exoPlayer.play()
                }
            }

            seekWatchdogJob?.cancel()
            seekWatchdogJob = coroutineScope.launch {
                val seekStartElapsed = SystemClock.elapsedRealtime()
                while (isActive && isSeeking && !exoPlayer.isPlaying && exoPlayer.playbackState == Player.STATE_BUFFERING) {
                    delay(2_000L)
                    if (!isActive || !isSeeking || exoPlayer.isPlaying || exoPlayer.playbackState != Player.STATE_BUFFERING) break
                    val nowElapsed = SystemClock.elapsedRealtime()
                    val elapsedSinceSeek = nowElapsed - seekStartElapsed
                    val blockCache = engine.blockCache
                    val lastByteElapsed = blockCache?.lastProgressElapsedMs ?: 0L
                    val lastByteAgoMs = if (blockCache != null && lastByteElapsed > 0L) {
                        (nowElapsed - lastByteElapsed).coerceAtLeast(0L)
                    } else {
                        elapsedSinceSeek
                    }
                    val deadSocket = lastByteAgoMs >= WATCHDOG_DEAD_SOCKET_TIMEOUT_MS
                    val hardCapHit = elapsedSinceSeek >= WATCHDOG_HARD_CAP_TIMEOUT_MS &&
                        exoPlayer.totalBufferedDuration.coerceAtLeast(0L) < 500L
                    if (!deadSocket && !hardCapHit) continue
                    Log.w(
                        ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
                        "WATCHDOG_TRIGGER seek_stalled posMs=$finalTarget lastByteAgoMs=$lastByteAgoMs elapsedMs=$elapsedSinceSeek reason=${if (deadSocket) "zero_bytes_15s" else "hard_cap_90s"}"
                    )
                    softReloadAtPosition(finalTarget)
                    break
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
        stallExhausted = false
        hasTerminalError = false

        val totalDur = if (durationMs > 0L) durationMs else exoPlayer.safeDurationMs()
        val safeTarget = if (totalDur > 0L) {
            targetTimeMs.coerceIn(0L, totalDur)
        } else {
            targetTimeMs.coerceAtLeast(0L)
        }
        lastValidPositionMs = safeTarget
        currentPositionMs = safeTarget

        val tokenAgeMs = if (ClotubeApp.cachedBearerTokenTimestampMs > 0L) {
            System.currentTimeMillis() - ClotubeApp.cachedBearerTokenTimestampMs
        } else if (lastTokenRefreshTimeMs > 0L) {
            System.currentTimeMillis() - lastTokenRefreshTimeMs
        } else {
            Long.MAX_VALUE
        }
        if (!isActiveUriOffline() && tokenAgeMs > TOKEN_MAX_AGE_FOR_LOAD_MS) {
            val clampedTarget = if (totalDur > 0L && safeTarget >= totalDur - 5000L) 0L else safeTarget
            currentPositionMs = clampedTarget
            lastValidPositionMs = clampedTarget
            softReloadStream(forceTokenRefresh = true, overridePositionMs = clampedTarget, evictConnections = true)
            return
        }

        val isEnded = isPlaybackEnded || exoPlayer.playbackState == Player.STATE_ENDED
        lockSeekingWithSafetyTimeout()
        isBuffering = true
        if (isEnded) {
            isPlaybackEnded = false
            hasEnded = false
        }
        Log.i(
            ClotubeMedia3Factory.MEDIA3_STREAM_TAG,
            "SEEK_REQ targetMs=$safeTarget fromMs=${exoPlayer.safePositionMs()} seekable=${exoPlayer.isCurrentMediaItemSeekable}"
        )
        exoPlayer.seekTo(safeTarget)
        if (!exoPlayer.isPlaying && userIntendedToPlay) {
            requestPlaybackAudioFocus()
            exoPlayer.play()
        }
    }

    fun handlePlayPauseToggle() {
        val isEnded = isPlaybackEnded ||
            exoPlayer.playbackState == Player.STATE_ENDED ||
            (durationMs > 0L && currentPositionMs >= durationMs - 1500L && !exoPlayer.isPlaying)
        if (isEnded) {
            currentPositionMs = 0L
            lastValidPositionMs = 0L
            isPlaybackEnded = false
            hasEnded = false
            hasTerminalError = false
            stallExhausted = false
            stallAttempts = 0
            isSeeking = false
            isBuffering = true
            isPlaying = true
            userIntendedToPlay = true
            requestPlaybackAudioFocus()
            exoPlayer.seekTo(0L)
            exoPlayer.playWhenReady = true
            exoPlayer.play()
        } else if (exoPlayer.isPlaying) {
            userIntendedToPlay = false
            isPlaying = false
            stallWatchdogJob?.cancel()
            stallWatchdogJob = null
            isBuffering = false
            exoPlayer.pause()
            autoHideJob?.cancel()
        } else if (hasTerminalError || stallExhausted || exoPlayer.playerError != null || exoPlayer.playbackState == Player.STATE_IDLE) {
            val retryPos = lastValidPositionMs.coerceAtLeast(activeResumePosMs)
            hasTerminalError = false
            stallExhausted = false
            stallAttempts = 0
            isSeeking = false
            isPlaybackEnded = false
            hasEnded = false
            userIntendedToPlay = true
            isBuffering = true
            currentFallbackState.usedAuthRetry = false
            if (hasStalledWithFfmpeg && !currentFallbackState.usedExtractorFallback) {
                currentFallbackState.usedExtractorFallback = true
            }
            Log.i(
                BINGE_WATCHDOG_TAG,
                "USER_RETRY mediaId=$currentMediaId posMs=$retryPos useFfmpeg=${!currentFallbackState.usedExtractorFallback} bypassCache=$bypassCacheForEpisode"
            )
            softReloadStream(
                forceTokenRefresh = !isActiveUriOffline(),
                overridePositionMs = retryPos,
                evictConnections = true
            )
        } else {
            userIntendedToPlay = true
            isSeeking = false
            val isStillBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING
            isBuffering = isStillBuffering
            isPlaying = !isStillBuffering
            requestPlaybackAudioFocus()
            exoPlayer.playWhenReady = true
            exoPlayer.play()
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
                onSeekRewind = { queueDebouncedSeek(-currentSeekStepMs) },
                onSeekForward = { queueDebouncedSeek(currentSeekStepMs) }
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

    var isPlayerAtScreenBottom by remember { mutableStateOf(false) }
    val systemBottomInsetDp = with(density) {
        WindowInsets.mandatorySystemGestures
            .union(WindowInsets.navigationBarsIgnoringVisibility)
            .only(WindowInsetsSides.Bottom)
            .getBottom(density)
            .toDp()
    }
    val needsBottomGestureClearance = currentFullscreen || isPlayerAtScreenBottom
    val bottomClearanceDp = if (needsBottomGestureClearance) {
        maxOf(systemBottomInsetDp, 28.dp) + 8.dp
    } else {
        0.dp
    }

    BoxWithConstraints(
        modifier = modifier
            .onGloballyPositioned { coordinates ->
                val bottomPx = coordinates.boundsInWindow().bottom
                val rootHeightPx = view.rootView.height.toFloat()
                val thresholdPx = with(density) { 4.dp.toPx() }
                val atBottom = rootHeightPx > 0f && bottomPx >= rootHeightPx - thresholdPx
                if (isPlayerAtScreenBottom != atBottom) {
                    isPlayerAtScreenBottom = atBottom
                }
            }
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
                            queueDebouncedSeek(-currentSeekStepMs)
                            true
                        }
                        Key.DirectionRight, Key.MediaFastForward -> {
                            resetInactivityTimer()
                            queueDebouncedSeek(currentSeekStepMs)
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
            .pointerInput(maxVolume, currentFullscreen, isPlayerAtScreenBottom, bottomClearanceDp) {
                var isDragAllowed = false
                val scrubberDeadZonePx = with(density) {
                    (if (needsBottomGestureClearance) bottomClearanceDp + 44.dp else 40.dp).toPx()
                }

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
                    onDragEnd = { scheduleGestureDismiss() },
                    onDragCancel = { scheduleGestureDismiss() }
                )
            }
    ) {
        // 1. Media3 PlayerView (TextureView)
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.clotube_player_view, null, false) as PlayerView).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    player = exoPlayer
                    keepScreenOn = isPlaying
                    resizeMode = currentResizeMode
                    subtitleView?.apply {
                        setApplyEmbeddedFontSizes(currentSubScale == PlaybackTrackPreferences.DEFAULT_SUBTITLE_SCALE_PERCENT)
                        setApplyEmbeddedStyles(currentSubScale == PlaybackTrackPreferences.DEFAULT_SUBTITLE_SCALE_PERCENT)
                        setFractionalTextSize(
                            SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * (currentSubScale / 100f)
                        )
                    }
                    playerViewRef = this
                }
            },
            update = { playerView ->
                playerViewRef = playerView
                if (playerView.player !== exoPlayer) {
                    playerView.player = exoPlayer
                }
                playerView.keepScreenOn = isPlaying
                if (playerView.resizeMode != currentResizeMode) {
                    playerView.resizeMode = currentResizeMode
                }
                playerView.subtitleView?.apply {
                    setApplyEmbeddedFontSizes(currentSubScale == PlaybackTrackPreferences.DEFAULT_SUBTITLE_SCALE_PERCENT)
                    setApplyEmbeddedStyles(currentSubScale == PlaybackTrackPreferences.DEFAULT_SUBTITLE_SCALE_PERCENT)
                    setFractionalTextSize(
                        SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * (currentSubScale / 100f)
                    )
                }
            },
            onReset = { playerView ->
                playerView.player = null
                if (playerViewRef === playerView) playerViewRef = null
            },
            onRelease = { playerView ->
                playerView.player = null
                if (playerViewRef === playerView) playerViewRef = null
            },
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (currentScale != 1.0f || (appSettings.cinemaColorEnhancement && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)) {
                        val cinemaRenderEffect = if (appSettings.cinemaColorEnhancement && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            remember {
                                val satMatrix = ColorMatrix().apply { setSaturation(1.08f) }
                                val contrastScale = 1.03f
                                val contrastOffset = (-0.5f * (contrastScale - 1f)) * 255f
                                val contrastMatrix = ColorMatrix(
                                    floatArrayOf(
                                        contrastScale, 0f, 0f, 0f, contrastOffset,
                                        0f, contrastScale, 0f, 0f, contrastOffset,
                                        0f, 0f, contrastScale * 0.99f, 0f, contrastOffset,
                                        0f, 0f, 0f, 1f, 0f
                                    )
                                )
                                satMatrix.postConcat(contrastMatrix)
                                RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(satMatrix))
                                    .asComposeRenderEffect()
                            }
                        } else {
                            null
                        }
                        Modifier.graphicsLayer {
                            scaleX = currentScale
                            scaleY = currentScale
                            renderEffect = cinemaRenderEffect
                        }
                    } else {
                        Modifier
                    }
                )
        )

        if (appSettings.cinemaColorEnhancement && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x0AFFD8A8))
            )
        }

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
                exoPlayer = exoPlayer,
                isBuffering = isBuffering,
                usedExtractorFallback = fallbackState.usedExtractorFallback,
                bufferedPositionMs = bufferedPositionMs,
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

        val currentTracksSnapshot = exoPlayer.currentTracks
        val textTracks = remember(trackRevision, currentTracksSnapshot) {
            extractMedia3Tracks(currentTracksSnapshot, MEDIA3_TRACK_TYPE_TEXT)
        }
        val audioTracks = remember(trackRevision, currentTracksSnapshot) {
            extractMedia3Tracks(currentTracksSnapshot, MEDIA3_TRACK_TYPE_AUDIO)
        }
        val hasSubtitlesEnabled = remember(textTracks, exoPlayer.trackSelectionParameters) {
            !exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(MEDIA3_TRACK_TYPE_TEXT) &&
                textTracks.any { it.isSelected }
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
                            queueDebouncedSeek(-seekStepMs)
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        val rewindIcon = when (appSettings.seekStepSeconds) {
                            5 -> Icons.Default.Replay5
                            30 -> Icons.Default.Replay30
                            else -> Icons.Default.Replay10
                        }
                        Icon(
                            imageVector = rewindIcon,
                            contentDescription = "Rewind ${appSettings.seekStepSeconds}s",
                            tint = Color.White,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    // Primary Play/Pause Action Button / White Loading Spinner
                    Box(
                        modifier = Modifier.size(64.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isBuffering || isSeeking) {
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
                            queueDebouncedSeek(seekStepMs)
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        val forwardIcon = when (appSettings.seekStepSeconds) {
                            5 -> Icons.Default.Forward5
                            30 -> Icons.Default.Forward30
                            else -> Icons.Default.Forward10
                        }
                        Icon(
                            imageVector = forwardIcon,
                            contentDescription = "Forward ${appSettings.seekStepSeconds}s",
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

                // Bottom Timeline Scrubber Container (Inline [Current] [Scrubber] [Total / -Remaining])
                val scrubberContainerPaddingModifier = if (needsBottomGestureClearance) {
                    Modifier.padding(
                        start = if (currentFullscreen) 20.dp else 14.dp,
                        end = if (currentFullscreen) 20.dp else 14.dp,
                        top = 4.dp,
                        bottom = bottomClearanceDp
                    )
                } else {
                    Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .then(scrubberContainerPaddingModifier)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            resetInactivityTimer()
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatTimecode(displayPositionMs),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = FontFamily.Monospace,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        softWrap = false
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (isScrubbing && trackWidthPx > 0f) {
                            val thumbCenterXPx = activeFraction * trackWidthPx
                            val gapPx = with(density) { 10.dp.roundToPx() }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xE610141E),
                                border = BorderStroke(1.dp, Color(0x8000E5FF)),
                                shadowElevation = 6.dp,
                                modifier = Modifier
                                    .zIndex(20f)
                                    .layout { measurable, _ ->
                                        val placeable = measurable.measure(Constraints())
                                        val x = (thumbCenterXPx - (placeable.width / 2f))
                                            .coerceIn(0f, (trackWidthPx - placeable.width).coerceAtLeast(0f))
                                            .roundToInt()
                                        val y = -(placeable.height + gapPx)
                                        layout(0, 0) {
                                            placeable.placeRelative(x, y)
                                        }
                                    }
                            ) {
                                Text(
                                    text = formatTimecode(displayPositionMs),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }

                        val thumbDiameterDp = if (isScrubbing) 15.dp else 12.dp
                        val thumbDiameterPx = with(density) { thumbDiameterDp.toPx() }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (currentFullscreen) 36.dp else 32.dp)
                                .onSizeChanged { trackWidthPx = it.width.toFloat() }
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val currentWidth = size.width.toFloat()
                                        if (currentWidth <= 0f) return@awaitEachGesture

                                        val pointerId = down.id
                                        val downPos = down.position
                                        val touchSlop = viewConfiguration.touchSlop
                                        var isHorizontalDrag = false
                                        var didStartScrub = false
                                        var gestureRejected = false
                                        var committed = false

                                        try {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                if (event.changes.any { it.isConsumed && it.id != pointerId }) {
                                                    gestureRejected = true
                                                    break
                                                }
                                                val pointerChange = event.changes.firstOrNull { it.id == pointerId }
                                                    ?: break
                                                if (!pointerChange.pressed) {
                                                    if (pointerChange.isConsumed || gestureRejected) {
                                                        break
                                                    }
                                                    if (isHorizontalDrag) {
                                                        val width = size.width.toFloat()
                                                        if (width > 0f) {
                                                            dragFraction = (pointerChange.position.x / width).coerceIn(0f, 1f)
                                                        }
                                                        committed = true
                                                    } else if (!down.isConsumed) {
                                                        // Genuine tap-to-seek before hitting touchSlop
                                                        resetInactivityTimer()
                                                        didStartScrub = true
                                                        isDragging = true
                                                        lockSeekingWithSafetyTimeout()
                                                        dragFraction = (downPos.x / currentWidth).coerceIn(0f, 1f)
                                                        committed = true
                                                    }
                                                    break
                                                }

                                                val dx = pointerChange.position.x - downPos.x
                                                val dy = pointerChange.position.y - downPos.y
                                                if (!isHorizontalDrag) {
                                                    if (abs(dy) >= touchSlop && abs(dy) > abs(dx)) {
                                                        // Vertical swipe (e.g., OS swipe-up/minimize): do not consume
                                                        gestureRejected = true
                                                        break
                                                    }
                                                    if (abs(dx) >= touchSlop && abs(dx) > abs(dy) * 1.2f) {
                                                        isHorizontalDrag = true
                                                        didStartScrub = true
                                                        pointerChange.consume()
                                                        resetInactivityTimer()
                                                        isDragging = true
                                                        lockSeekingWithSafetyTimeout()
                                                        val width = size.width.toFloat()
                                                        if (width > 0f) {
                                                            dragFraction = (pointerChange.position.x / width).coerceIn(0f, 1f)
                                                        }
                                                    }
                                                } else {
                                                    pointerChange.consume()
                                                    resetInactivityTimer()
                                                    val width = size.width.toFloat()
                                                    if (width > 0f) {
                                                        dragFraction = (pointerChange.position.x / width).coerceIn(0f, 1f)
                                                    }
                                                }
                                            }
                                        } catch (e: CancellationException) {
                                            committed = false
                                            throw e
                                        } finally {
                                            if (committed) {
                                                if (safeDurationMs > 0L) {
                                                    val targetMs = calculateSafeSeekTargetMs(dragFraction, safeDurationMs)
                                                    seekTo(targetMs)
                                                } else {
                                                    unlockSeeking()
                                                }
                                                isDragging = false
                                                resetInactivityTimer()
                                            } else if (didStartScrub) {
                                                isDragging = false
                                                unlockSeeking()
                                                resetInactivityTimer()
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color(0x33FFFFFF))
                            )

                            val activeWidthPx = (activeFraction * trackWidthPx).coerceIn(0f, trackWidthPx)
                            Box(
                                modifier = Modifier
                                    .width(with(density) { activeWidthPx.toDp() })
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color(0xFF00E5FF))
                            )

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
                    }

                    val rightTimeText = if (showRemainingTime && safeDurationMs > 0L) {
                        val remainingMs = (safeDurationMs - displayPositionMs).coerceAtLeast(0L)
                        "-${formatTimecode(remainingMs)}"
                    } else if (safeDurationMs > 0L) {
                        formatTimecode(safeDurationMs)
                    } else {
                        "--:--"
                    }
                    val rightMinWidth = if (safeDurationMs >= 3_600_000L) 60.dp else 44.dp
                    Box(
                        modifier = Modifier
                            .widthIn(min = rightMinWidth)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                showRemainingTime = !showRemainingTime
                                resetInactivityTimer()
                            }
                            .padding(horizontal = 2.dp, vertical = 4.dp),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Text(
                            text = rightTimeText,
                            color = if (showRemainingTime) Color(0xFFFFFFFF) else Color(0xFFCBD5E1),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            fontFamily = FontFamily.Monospace,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        // 6. Floating Next Episode Auto-Play Card (Absolute Highest Z-Index)
        val curPosForOverlay = if (isScrubbing) displayPositionMs else safeCurrentPositionMs
        val remainingMsForOverlay = (safeDurationMs - curPosForOverlay).coerceAtLeast(0L)
        val countdownWindowMs = appSettings.nextEpisodeCountdownSeconds.coerceIn(5, 60) * 1000L

        if (!isInPipMode && nextEpisode != null && !isTransitioningToNewMedia && !isPlaybackEnded && !isBuffering && safeDurationMs > 0L) {
            if (appSettings.autoPlayNextEpisode) {
                if (remainingMsForOverlay in 1L..countdownWindowMs) {
                    NextEpisodeCountdownCard(
                        currentPositionMs = curPosForOverlay,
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
            } else if (remainingMsForOverlay in 1L..countdownWindowMs && !isScrubbing) {
                Surface(
                    onClick = { onPlayNextEpisode?.invoke(nextEpisode) ?: onNextEpisode?.invoke() },
                    color = SurfaceElevated.copy(alpha = 0.94f),
                    contentColor = TextPrimary,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SurfaceBorder),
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
                        .padding(end = 16.dp, bottom = if (currentFullscreen) 80.dp else 16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Next Episode",
                            tint = AccentBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Next: S%02dE%02d".format(nextEpisode.seasonNumber, nextEpisode.episodeNumber),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                }
            }
        }

        // 6b. Floating Sequence Up Next Overlay Card
        val showSequenceUpNext = !isInPipMode &&
            nextEpisode == null &&
            nextSequenceMatch != null &&
            !sequenceUpNextDismissedForMediaId &&
            !isTransitioningToNewMedia &&
            !isBuffering &&
            safeDurationMs > 0L &&
            (
                (curPosForOverlay.toFloat() / safeDurationMs.toFloat() >= 0.90f) ||
                    (safeDurationMs - curPosForOverlay <= 60_000L) ||
                    isPlaybackEnded
                )
        if (showSequenceUpNext && nextSequenceMatch != null) {
            SequenceUpNextOverlayCard(
                match = nextSequenceMatch,
                autoPlayEnabled = appSettings.autoPlayNextEpisode,
                countdownSeconds = appSettings.nextEpisodeCountdownSeconds.coerceIn(5, 60),
                isPausedOrScrubbing = isScrubbing || (!isPlaying && !isPlaybackEnded),
                onPlayNext = { step -> onPlaySequenceNext?.invoke(step) },
                onDismiss = { sequenceUpNextDismissedForMediaId = true },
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
                    .padding(
                        end = 16.dp,
                        bottom = when {
                            currentFullscreen -> maxOf(bottomClearanceDp + 44.dp, 80.dp)
                            isPlayerAtScreenBottom -> maxOf(bottomClearanceDp + 44.dp, 76.dp)
                            else -> 76.dp
                        }
                    )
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
                                    exoPlayer.setPlaybackSpeed(speed)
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
        val spuTracks = remember(trackRevision, exoPlayer.currentTracks) {
            extractMedia3Tracks(exoPlayer.currentTracks, MEDIA3_TRACK_TYPE_TEXT)
        }
        val isAnySubtitleSelected = !exoPlayer.trackSelectionParameters.disabledTrackTypes.contains(MEDIA3_TRACK_TYPE_TEXT) &&
            spuTracks.any { it.isSelected }

        AlertDialog(
            onDismissRequest = { showSubtitleDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .widthIn(max = 420.dp),
            containerColor = Color(0xFF10131B),
            title = {
                val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
                SideEffect {
                    dialogWindow?.setWindowAnimations(0)
                    dialogWindow?.setDimAmount(0.65f)
                }
                Text("Captions / Subtitles", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Add Local Subtitle SAF Action Row
                    Surface(
                        onClick = {
                            subtitlePickerLauncher.launch(
                                arrayOf("text/*", "application/x-subrip", "application/octet-stream", "*/*")
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF181C26),
                        border = BorderStroke(0.5.dp, Color(0x14FFFFFF)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.UploadFile,
                                contentDescription = "Add Local Subtitle",
                                tint = Color(0xFF3877EE),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Add Local Subtitle (.srt / .ass / .vtt / .sub / .ssa)",
                                color = Color(0xFFE2E8F0),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    loadedExternalSubtitle?.let { extSub ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF181C26),
                            border = BorderStroke(1.dp, Color(0x663877EE)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Subtitles,
                                    contentDescription = null,
                                    tint = Color(0xFF3877EE),
                                    modifier = Modifier.size(16.dp)
                                )
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color(0x263877EE)
                                ) {
                                    Text(
                                        text = "LOCAL",
                                        color = Color(0xFF3877EE),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Text(
                                    text = extSub.displayName,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { applyExternalSubtitleToPlayer(null) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Remove Local Subtitle",
                                        tint = Color(0xFF94A3B8),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                    .buildUpon()
                                    .clearOverridesOfType(MEDIA3_TRACK_TYPE_TEXT)
                                    .setTrackTypeDisabled(MEDIA3_TRACK_TYPE_TEXT, true)
                                    .build()
                                userManuallySelectedSubtitles = true
                                hasAppliedStickySubtitles = true
                                trackRevision++
                                coroutineScope.launch(NonCancellable + Dispatchers.IO) {
                                    PlaybackTrackPreferences.saveSubtitleSelection(context, -1, "Off", -1)
                                }
                                showSubtitleDialog = false
                            }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Disable",
                            color = if (!isAnySubtitleSelected) Color(0xFF3877EE) else Color.White,
                            fontSize = 14.sp,
                            fontWeight = if (!isAnySubtitleSelected) FontWeight.Bold else FontWeight.Normal
                        )
                        if (!isAnySubtitleSelected) {
                            Text("✓", color = Color(0xFF3877EE), fontWeight = FontWeight.Bold)
                        }
                    }

                    spuTracks.forEach { track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                        .buildUpon()
                                        .setTrackTypeDisabled(MEDIA3_TRACK_TYPE_TEXT, false)
                                        .setOverrideForType(TrackSelectionOverride(track.mediaTrackGroup, track.trackIndex))
                                        .build()
                                    userManuallySelectedSubtitles = true
                                    hasAppliedStickySubtitles = true
                                    trackRevision++
                                    coroutineScope.launch(NonCancellable + Dispatchers.IO) {
                                        PlaybackTrackPreferences.saveSubtitleSelection(
                                            context,
                                            track.flatIndex,
                                            track.name,
                                            track.flatIndex
                                        )
                                    }
                                    showSubtitleDialog = false
                                }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = track.name,
                                color = if (track.isSelected && isAnySubtitleSelected) Color(0xFF3877EE) else Color.White,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (track.isSelected && isAnySubtitleSelected) {
                                Text("✓", color = Color(0xFF3877EE), fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    HorizontalDivider(color = Color(0x14FFFFFF), thickness = 0.8.dp, modifier = Modifier.padding(vertical = 6.dp))

                    // Caption Size Control Block (25% - 300%)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Caption Size",
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0x263877EE)
                        ) {
                            Text(
                                text = "${currentSubScale}%",
                                color = Color(0xFF3877EE),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    // Quick Preset Pills (50%, 100%, 150%)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(50, 100, 150).forEach { preset ->
                            val isActive = currentSubScale == preset
                            Surface(
                                onClick = { updateAndPersistSubtitleScale(preset, showOsd = true) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isActive) Color(0xFF3877EE) else Color(0xFF181C26),
                                border = if (isActive) null else BorderStroke(0.5.dp, Color(0x14FFFFFF)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "${preset}%",
                                    color = if (isActive) Color.White else Color(0xFF94A3B8),
                                    fontSize = 12.sp,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.padding(vertical = 7.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                            }
                        }
                    }

                    // Fine-tune Slider + Stepper (+/- 5%, 25%..300%)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            onClick = { updateAndPersistSubtitleScale(currentSubScale - 5, showOsd = true) },
                            enabled = currentSubScale > PlaybackTrackPreferences.MIN_SUBTITLE_SCALE_PERCENT,
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF181C26),
                            border = BorderStroke(0.5.dp, Color(0x14FFFFFF)),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "-",
                                    color = if (currentSubScale > PlaybackTrackPreferences.MIN_SUBTITLE_SCALE_PERCENT) {
                                        Color.White
                                    } else {
                                        Color(0xFF64748B)
                                    },
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Slider(
                            value = currentSubScale.toFloat(),
                            onValueChange = { raw ->
                                updateAndPersistSubtitleScale(raw.roundToInt(), showOsd = false)
                            },
                            onValueChangeFinished = {
                                triggerOsdBadge("Subtitle Size: $currentSubScale%")
                            },
                            valueRange = PlaybackTrackPreferences.MIN_SUBTITLE_SCALE_PERCENT.toFloat()..
                                PlaybackTrackPreferences.MAX_SUBTITLE_SCALE_PERCENT.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = Color(0xFF3877EE),
                                activeTrackColor = Color(0xFF3877EE),
                                inactiveTrackColor = Color(0xFF181C26)
                            ),
                            modifier = Modifier.weight(1f)
                        )

                        Surface(
                            onClick = { updateAndPersistSubtitleScale(currentSubScale + 5, showOsd = true) },
                            enabled = currentSubScale < PlaybackTrackPreferences.MAX_SUBTITLE_SCALE_PERCENT,
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF181C26),
                            border = BorderStroke(0.5.dp, Color(0x14FFFFFF)),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "+",
                                    color = if (currentSubScale < PlaybackTrackPreferences.MAX_SUBTITLE_SCALE_PERCENT) {
                                        Color.White
                                    } else {
                                        Color(0xFF64748B)
                                    },
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSubtitleDialog = false }) { Text("Close", color = Color(0xFF94A3B8)) } },
            shape = RoundedCornerShape(20.dp)
        )
    }

    // Modal: Audio Tracks
    if (showAudioTrackDialog) {
        val audioTrackList = remember(trackRevision, exoPlayer.currentTracks) {
            extractMedia3Tracks(exoPlayer.currentTracks, MEDIA3_TRACK_TYPE_AUDIO)
        }

        AlertDialog(
            onDismissRequest = { showAudioTrackDialog = false },
            containerColor = Color(0xFF161A26),
            title = { Text("Audio Track", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    if (audioTrackList.isEmpty()) {
                        Text("No alternate audio tracks available.", color = Color(0xFF94A3B8), fontSize = 13.sp)
                    } else {
                        audioTrackList.forEach { track ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                                            .buildUpon()
                                            .setOverrideForType(TrackSelectionOverride(track.mediaTrackGroup, track.trackIndex))
                                            .build()
                                        userManuallySelectedAudio = true
                                        hasAppliedStickyAudio = true
                                        trackRevision++
                                        coroutineScope.launch(NonCancellable + Dispatchers.IO) {
                                            PlaybackTrackPreferences.saveAudioSelection(context, track.flatIndex, track.name)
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

@OptIn(UnstableApi::class)
@Composable
private fun StatsForNerdsOverlay(
    exoPlayer: ExoPlayer,
    isBuffering: Boolean,
    usedExtractorFallback: Boolean,
    bufferedPositionMs: Long,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.widthIn(max = 300.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Black.copy(alpha = 0.8f)),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, Color(0xFF2A3142))
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text("VIDEO STATS (Media3)", color = Color(0xFF00E5FF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            val currentRate = exoPlayer.playbackParameters.speed
            val currentTime = exoPlayer.safePositionMs()
            val currentLength = exoPlayer.safeDurationMs()
            val vFmt = exoPlayer.videoFormat
            val aFmt = exoPlayer.audioFormat
            val counters = exoPlayer.videoDecoderCounters
            val fpsText = vFmt?.frameRate?.takeIf { it > 0f }?.let { String.format(Locale.US, "%.2f", it) } ?: "--"
            val videoInfo = if (vFmt != null) "${vFmt.width}x${vFmt.height} @ ${fpsText}fps" else "--"
            val audioInfo = if (aFmt != null) "${aFmt.sampleMimeType ?: "--"} ${aFmt.channelCount}ch" else "--"
            val dropped = counters?.droppedBufferCount ?: 0
            val rendered = counters?.renderedOutputBufferCount ?: 0

            StatText("Engine", if (usedExtractorFallback) "Media3 Default" else "Media3 + NextLib FFmpeg")
            StatText("Video", videoInfo)
            StatText("Audio", audioInfo)
            StatText("Frames", "rendered=$rendered dropped=$dropped")
            StatText("Speed", "${currentRate}x")
            StatText("Timecode", "${currentTime / 1000}s / ${currentLength / 1000}s (buf ${bufferedPositionMs / 1000}s)")
            StatText("Player State", if (isBuffering) "Buffering/Loading" else if (exoPlayer.isPlaying) "Playing" else "Paused/Stopped")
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
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

@Composable
private fun SequenceUpNextOverlayCard(
    match: NextSequenceStepMatch,
    autoPlayEnabled: Boolean,
    countdownSeconds: Int,
    isPausedOrScrubbing: Boolean,
    onPlayNext: (SequenceStep) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val step = match.nextStep
    val isInDrive = step.driveFileId.isNotBlank()
    var remainingSeconds by remember(match.sequenceId, step.id, countdownSeconds) {
        mutableIntStateOf(countdownSeconds)
    }
    var hasAutoTriggered by remember(match.sequenceId, step.id) { mutableStateOf(false) }

    LaunchedEffect(match.sequenceId, step.id, autoPlayEnabled, isInDrive, isPausedOrScrubbing) {
        if (!autoPlayEnabled || !isInDrive || isPausedOrScrubbing || hasAutoTriggered) return@LaunchedEffect
        while (remainingSeconds > 0 && !hasAutoTriggered) {
            delay(1_000L)
            remainingSeconds = (remainingSeconds - 1).coerceAtLeast(0)
        }
        if (!hasAutoTriggered && remainingSeconds == 0) {
            hasAutoTriggered = true
            onPlayNext(step)
        }
    }

    Card(
        modifier = modifier.widthIn(min = 250.dp, max = 330.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceElevated.copy(alpha = 0.94f)),
        border = BorderStroke(1.dp, SurfaceBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${match.sequenceName} • Step ${match.nextStepIndex + 1} of ${match.totalSteps}",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss up next",
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = buildString {
                    append(step.title)
                    step.year?.let { append(" ($it)") }
                },
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isInDrive) {
                    Surface(
                        onClick = {
                            if (!hasAutoTriggered) {
                                hasAutoTriggered = true
                                onPlayNext(step)
                            }
                        },
                        color = AccentBlue,
                        contentColor = Color.White,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (autoPlayEnabled && !isPausedOrScrubbing) {
                                    "Play Next (${remainingSeconds}s)"
                                } else {
                                    "Play Next"
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                } else {
                    Surface(
                        color = Color(0x26FFFFFF),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, SurfaceBorder)
                    ) {
                        Text(
                            text = "Not in Drive",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Dismiss", color = TextSecondary, fontSize = 12.sp)
                }
            }
        }
    }
}
