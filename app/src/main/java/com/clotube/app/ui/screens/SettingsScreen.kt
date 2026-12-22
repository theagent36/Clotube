package com.clotube.app.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.clotube.app.BuildConfig
import com.clotube.app.data.AppSettingsPreferences
import com.clotube.app.data.AppSettingsState
import com.clotube.app.data.ByocConfigManager
import com.clotube.app.data.MetadataDiskCache
import com.clotube.app.data.PlaybackTrackPreferences
import com.clotube.app.data.TmdbKeyPreferences
import com.clotube.app.data.TmdbTestResult
import com.clotube.app.data.TrackPreferenceState
import com.clotube.app.data.metadata.GlobalCatalogSearchEngine
import com.clotube.app.data.metadata.OnlineMetadataResolver
import com.clotube.app.diagnostics.ClotubeDiagnosticsLogger
import com.clotube.app.network.ClotubeNetworkMonitor
import com.clotube.app.ui.components.AppUpdateDialog
import com.clotube.app.ui.components.ByocSetupBottomSheet
import com.clotube.app.ui.components.DriveFolderPickerDialog
import com.clotube.app.ui.components.ReleaseNotesDialog
import com.clotube.app.ui.theme.*
import com.clotube.app.util.triggerNavigationHaptic
import com.clotube.app.viewmodel.VideoViewModel
import com.google.api.services.drive.model.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Storage utilization metrics snapshot in Megabytes.
 */
data class StorageMetrics(
    val metadataCacheMb: Double = 0.0,
    val imageCacheMb: Double = 0.0,
    val totalCacheMb: Double = 0.0,
    val isCalculating: Boolean = false
)

/**
 * Categorized Obsidian Cinema Settings Hub with live asynchronous MB disk usage calculation,
 * granular cache-clearing confirmation dialogs, sticky playback track defaults, and
 * dual-socket connection diagnostics.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: VideoViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    focusTmdb: Boolean = false
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val uiState by viewModel.uiState.collectAsState()
    val isOnline by ClotubeNetworkMonitor.isOnline.collectAsState()
    val isNetworkChecking by ClotubeNetworkMonitor.isChecking.collectAsState()
    val coroutineScope = rememberCoroutineScope()

    var showFolderPickerType by remember { mutableStateOf<String?>(null) }
    var availableDriveFolders by remember { mutableStateOf<List<File>>(emptyList()) }
    var isFetchingFolders by remember { mutableStateOf(false) }

    var showSignOutDialog by remember { mutableStateOf(false) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var showFullResetDialog by remember { mutableStateOf(false) }
    var showResetTracksDialog by remember { mutableStateOf(false) }
    var showAudioLanguageDialog by remember { mutableStateOf(false) }
    var showDefaultSubtitleDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showReleaseNotesDialog by remember { mutableStateOf(false) }
    var showByocSheet by remember { mutableStateOf(false) }
    var showAudioLangSheet by remember { mutableStateOf(false) }
    var showResetDefaultsDialog by remember { mutableStateOf(false) }
    var diagnosticsSizeBytes by remember { mutableLongStateOf(0L) }
    var isExportingDiagnostics by remember { mutableStateOf(false) }

    val byocConfig by ByocConfigManager.configFlow.collectAsState()
    val savedTmdbCred by TmdbKeyPreferences.credentialState.collectAsState()
    val tmdbAuthError by TmdbKeyPreferences.authErrorState.collectAsState()

    val listState = rememberLazyListState()
    var tmdbHighlightActive by remember { mutableStateOf(false) }
    var tmdbInputText by remember { mutableStateOf(savedTmdbCred) }
    var lastSyncedTmdbCred by remember { mutableStateOf(savedTmdbCred) }
    var tmdbKeyVisible by remember { mutableStateOf(false) }
    var isTestingTmdbKey by remember { mutableStateOf(false) }
    var isSavingTmdbKey by remember { mutableStateOf(false) }
    var tmdbTestResult by remember { mutableStateOf<TmdbTestResult?>(null) }

    LaunchedEffect(Unit) {
        TmdbKeyPreferences.ensureLoaded(context)
    }

    LaunchedEffect(savedTmdbCred) {
        if (tmdbInputText.isBlank() || tmdbInputText == lastSyncedTmdbCred) {
            tmdbInputText = savedTmdbCred
            lastSyncedTmdbCred = savedTmdbCred
        }
    }

    LaunchedEffect(focusTmdb) {
        if (focusTmdb) {
            tmdbHighlightActive = true
            delay(100L)
            listState.animateScrollToItem(index = 2)
            delay(2500L)
            tmdbHighlightActive = false
        }
    }

    val tmdbBorderColor by animateColorAsState(
        targetValue = if (tmdbHighlightActive) AccentBlue else SurfaceBorder,
        animationSpec = tween(durationMillis = 450),
        label = "tmdb_card_highlight_border"
    )

    val appSettings by remember(context) {
        AppSettingsPreferences.settingsFlow(context)
    }.collectAsState(initial = AppSettingsState())

    LaunchedEffect(Unit) {
        ByocConfigManager.ensureLoaded(context)
    }

    // Reactive sticky track preferences
    val trackPrefs by PlaybackTrackPreferences.getTrackPreferencesFlow(context)
        .collectAsState(initial = TrackPreferenceState())
    val defaultSubtitleMode by PlaybackTrackPreferences.defaultSubtitleStateFlow(context)
        .collectAsState(initial = trackPrefs.defaultSubtitleState)

    // Asynchronous Storage Metrics Calculation
    var storageMetrics by remember { mutableStateOf(StorageMetrics(isCalculating = true)) }

    fun refreshStorageMetrics() {
        coroutineScope.launch {
            storageMetrics = storageMetrics.copy(isCalculating = true)
            val updated = calculateStorageMetrics(context)
            storageMetrics = updated
        }
    }

    LaunchedEffect(Unit) {
        refreshStorageMetrics()
        diagnosticsSizeBytes = withContext(Dispatchers.IO) {
            ClotubeDiagnosticsLogger.getLogSizeBytes(context)
        }
    }

    // Folder Picker Dialog
    if (showFolderPickerType != null) {
        DriveFolderPickerDialog(
            folderType = showFolderPickerType!!,
            folders = availableDriveFolders,
            isLoading = isFetchingFolders,
            onFolderSelected = { selectedFolder ->
                viewModel.selectCustomFolder(showFolderPickerType!!, selectedFolder)
                showFolderPickerType = null
            },
            onDismiss = {
                showFolderPickerType = null
            }
        )
    }

    // Sign Out Confirmation Dialog
    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            title = {
                Text(
                    text = "Sign Out?",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Text(
                    text = "Are you sure you want to sign out? Your playback progress and library configuration will remain saved.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSignOutDialog = false
                        viewModel.signOut()
                        onNavigateBack()
                    }
                ) {
                    Text("Sign Out", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(16.dp)
        )
    }

    // Clear Metadata & Poster Cache Confirmation Dialog
    if (showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            title = {
                Text(
                    text = "Clear Metadata & Posters?",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Text(
                    text = "This will delete all locally cached TMDB/Cinemeta movie and series artwork and offline metadata (${String.format(Locale.US, "%.1f MB", storageMetrics.totalCacheMb)}). Images and descriptions will be re-fetched on demand.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearCacheDialog = false
                        coroutineScope.launch {
                            clearArtworkAndMetadataCache(context)
                            refreshStorageMetrics()
                            Toast.makeText(context, "Metadata & Poster cache cleared", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Clear Cache", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(16.dp)
        )
    }

    // Full Reset & Re-index Confirmation Dialog
    if (showFullResetDialog) {
        AlertDialog(
            onDismissRequest = { showFullResetDialog = false },
            title = {
                Text(
                    text = "Full Reset & Re-index?",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Text(
                    text = "This purges all folder discovery caches, deletes local poster metadata, and restarts library indexing from your Google Drive roots.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showFullResetDialog = false
                        coroutineScope.launch {
                            clearArtworkAndMetadataCache(context)
                            viewModel.clearCachedFoldersAndRescan()
                            refreshStorageMetrics()
                            Toast.makeText(context, "Library index reset triggered", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Reset & Re-index", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showFullResetDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(16.dp)
        )
    }

    // Reset Sticky Track Defaults Confirmation Dialog
    if (showResetTracksDialog) {
        AlertDialog(
            onDismissRequest = { showResetTracksDialog = false },
            title = {
                Text(
                    text = "Reset Track Preferences?",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Text(
                    text = "Reset your sticky audio and subtitle language selections back to default. Next time you play video files, tracks will default to stream 0.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetTracksDialog = false
                        coroutineScope.launch {
                            PlaybackTrackPreferences.resetTrackPreferences(context)
                            Toast.makeText(context, "Track preferences reset", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Reset", color = AccentBlue, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetTracksDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = SurfaceElevated,
            shape = RoundedCornerShape(16.dp)
        )
    }

    // Preferred Audio Language Picker Dialog (single-pass deterministic layout, zero window-animation flicker)
    if (showAudioLanguageDialog) {
        val audioLanguageOptions = listOf(
            "Original",
            "English",
            "Hindi",
            "Bengali",
            "Japanese",
            "Tamil",
            "Telugu",
            "Korean",
            "Spanish",
            "French",
            "German"
        )
        val currentAudioDisplay = PlaybackTrackPreferences.formatAudioLanguageDisplay(trackPrefs.preferredAudioLang)

        BasicAlertDialog(
            onDismissRequest = { showAudioLanguageDialog = false },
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
                        text = "Preferred Audio Language",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                    ) {
                        items(audioLanguageOptions.size) { index ->
                            val option = audioLanguageOptions[index]
                            val selected = option.equals(currentAudioDisplay, ignoreCase = true)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        showAudioLanguageDialog = false
                                        coroutineScope.launch {
                                            PlaybackTrackPreferences.setPreferredAudioLanguage(context, option)
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = {
                                        showAudioLanguageDialog = false
                                        coroutineScope.launch {
                                            PlaybackTrackPreferences.setPreferredAudioLanguage(context, option)
                                        }
                                    },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = AccentBlue,
                                        unselectedColor = TextSecondary
                                    )
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = option,
                                    color = if (selected) Color.White else TextSecondary,
                                    fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showAudioLanguageDialog = false }) {
                            Text("Cancel", color = TextSecondary)
                        }
                    }
                }
            }
        }
    }

    // Default Subtitle State Picker Dialog (single-pass deterministic layout, zero window-animation flicker)
    if (showDefaultSubtitleDialog) {
        val subtitleModes = listOf(
            "Off" to "Keep subtitles disabled unless enabled in player",
            "English" to "Automatically select English subtitle tracks",
            "Auto-Detect" to "Enable the first available default subtitle track"
        )

        BasicAlertDialog(
            onDismissRequest = { showDefaultSubtitleDialog = false },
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
                        text = "Default Subtitles",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Column(modifier = Modifier.fillMaxWidth()) {
                        subtitleModes.forEach { (mode, description) ->
                            val selected = mode.equals(defaultSubtitleMode, ignoreCase = true)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        showDefaultSubtitleDialog = false
                                        coroutineScope.launch {
                                            PlaybackTrackPreferences.setDefaultSubtitleState(context, mode)
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = {
                                        showDefaultSubtitleDialog = false
                                        coroutineScope.launch {
                                            PlaybackTrackPreferences.setDefaultSubtitleState(context, mode)
                                        }
                                    },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = AccentBlue,
                                        unselectedColor = TextSecondary
                                    )
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = mode,
                                        color = if (selected) Color.White else TextSecondary,
                                        fontSize = 14.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                    Text(
                                        text = description,
                                        color = TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showDefaultSubtitleDialog = false }) {
                            Text("Cancel", color = TextSecondary)
                        }
                    }
                }
            }
        }
    }

    // Reset Playback Defaults Confirmation Dialog (anti-flicker single-pass Surface)
    if (showResetDefaultsDialog) {
        BasicAlertDialog(
            onDismissRequest = { showResetDefaultsDialog = false },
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
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "Reset Playback Defaults?",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "Restore seek step, buffer depth, playback speed, countdown, subtitles, color boost, and language grouping back to defaults.",
                        color = TextSecondary,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(onClick = { showResetDefaultsDialog = false }) {
                            Text("Cancel", color = TextSecondary)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        TextButton(
                            onClick = {
                                showResetDefaultsDialog = false
                                coroutineScope.launch(Dispatchers.IO) {
                                    AppSettingsPreferences.resetToDefaults(context)
                                    PlaybackTrackPreferences.resetTrackPreferences(context)
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(
                                            context,
                                            "Playback defaults restored",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        ) {
                            Text("Reset", color = AccentBlue, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    // Preferred Audio Language Picker Bottom Sheet (lazy-guarded)
    if (showAudioLangSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showAudioLangSheet = false },
            sheetState = sheetState,
            containerColor = SurfaceDefault,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text(
                    text = "Preferred Audio Language",
                    color = TextPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Default audio stream preference when starting playback",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(14.dp))
                AppSettingsState.ALLOWED_AUDIO_LANGUAGES.forEach { (code, label) ->
                    val isSelected = appSettings.preferredAudioLanguage == code
                    Surface(
                        onClick = {
                            showAudioLangSheet = false
                            coroutineScope.launch(Dispatchers.IO) {
                                AppSettingsPreferences.setPreferredAudioLanguage(context, code)
                                val stickyName = if (code == AppSettingsState.AUDIO_AUTO) "Original" else label
                                PlaybackTrackPreferences.setPreferredAudioLanguage(context, stickyName)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) Color(0x1F3877EE) else SurfaceElevated,
                        border = BorderStroke(
                            0.5.dp,
                            if (isSelected) AccentBlue else SurfaceBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) Color.White else TextSecondary,
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    tint = AccentBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = CanvasDeep,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = CanvasDeep,
                    titleContentColor = Color.White
                ),
                title = {
                    Text(
                        text = "Settings",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                },
                navigationIcon = {
                    val view = LocalView.current
                    IconButton(onClick = {
                        view.triggerNavigationHaptic()
                        onNavigateBack()
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
                }
            )
        }
    ) { paddingValues ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(top = 8.dp, bottom = 110.dp)
        ) {
            // ========================================================
            // 1. ACCOUNT & GOOGLE DRIVE SECTION
            // ========================================================
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceDefault),
                    border = BorderStroke(1.dp, SurfaceBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!uiState.userAvatarUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(LocalContext.current)
                                    .data(uiState.userAvatarUrl)
                                    .crossfade(150)
                                    .bitmapConfig(Bitmap.Config.HARDWARE)
                                    .build(),
                                contentDescription = "Profile",
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .border(1.dp, SurfaceBorder, CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Surface(
                                modifier = Modifier.size(56.dp),
                                shape = CircleShape,
                                color = SurfaceElevated,
                                border = BorderStroke(1.dp, SurfaceBorder)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = uiState.userName?.take(1)?.uppercase() ?: "U",
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = uiState.userName ?: "Clotube User",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = uiState.userEmail ?: "Signed in with Google Drive",
                                fontSize = 13.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            // Inline status chip: "Google Drive Connected" with a soft emerald green dot
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .background(Color(0x1A10B981), RoundedCornerShape(12.dp))
                                    .border(0.5.dp, Color(0x3310B981), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF10B981))
                                    )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Google Drive Connected",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color(0xFF10B981)
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(10.dp))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceDefault),
                    border = BorderStroke(1.dp, SurfaceBorder)
                ) {
                    SettingsRow(
                        icon = Icons.Rounded.Key,
                        title = "Custom OAuth (BYOC)",
                        subtitle = if (byocConfig.isEnabled) "Using project: ${byocConfig.projectId}" else "Configure personal Google Cloud client_secret credentials",
                        trailingText = if (byocConfig.isEnabled) "Active" else "Default",
                        onClick = { showByocSheet = true }
                    )
                }
            }

            // ========================================================
            // 1B. TMDB API KEY (BYOK, LOCAL-ONLY)
            // ========================================================
            item(key = "settings_tmdb_section") {
                val sanitizedInput = remember(tmdbInputText) {
                    TmdbKeyPreferences.sanitizeCredential(tmdbInputText)
                }
                val isInputBearer = remember(sanitizedInput) {
                    sanitizedInput.isNotBlank() && TmdbKeyPreferences.isBearerToken(sanitizedInput)
                }
                val isSavedConnected = savedTmdbCred.isNotBlank() && tmdbAuthError == null
                val savedModeLabel = if (TmdbKeyPreferences.isBearerToken(savedTmdbCred)) "v4" else "v3"

                val statusLabel = when {
                    tmdbAuthError != null -> "Key Rejected (401)"
                    isSavedConnected -> "Connected ($savedModeLabel)"
                    else -> "Not Set"
                }
                val statusColor = when {
                    tmdbAuthError != null -> Color(0xFFEF4444)
                    isSavedConnected -> Color(0xFF10B981)
                    else -> TextSecondary
                }
                val statusBg = when {
                    tmdbAuthError != null -> Color(0x1AEF4444)
                    isSavedConnected -> Color(0x1A10B981)
                    else -> SurfaceElevated
                }
                val statusBorder = when {
                    tmdbAuthError != null -> Color(0x44EF4444)
                    isSavedConnected -> Color(0x3310B981)
                    else -> SurfaceBorder
                }

                Spacer(modifier = Modifier.height(10.dp))
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceDefault),
                    border = BorderStroke(if (tmdbHighlightActive) 1.5.dp else 1.dp, tmdbBorderColor)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(SurfaceElevated)
                                        .border(0.5.dp, SurfaceBorder, RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Key,
                                        contentDescription = null,
                                        tint = AccentBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = "TMDB API Key",
                                    color = TextPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = statusBg,
                                border = BorderStroke(0.5.dp, statusBorder)
                            ) {
                                Text(
                                    text = statusLabel,
                                    color = statusColor,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "Required for full global search, ratings, cast photos, genres, and recommendations. Stored locally on this device only (never synced to Drive).",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = tmdbInputText,
                            onValueChange = {
                                tmdbInputText = it
                                tmdbTestResult = null
                            },
                            singleLine = true,
                            placeholder = {
                                Text(
                                    text = "Paste v3 API Key or v4 Bearer Token",
                                    color = TextTertiary,
                                    fontSize = 12.5.sp
                                )
                            },
                            visualTransformation = if (tmdbKeyVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(onClick = { tmdbKeyVisible = !tmdbKeyVisible }) {
                                    Icon(
                                        imageVector = if (tmdbKeyVisible) {
                                            Icons.Rounded.VisibilityOff
                                        } else {
                                            Icons.Rounded.Visibility
                                        },
                                        contentDescription = if (tmdbKeyVisible) "Hide key" else "Show key",
                                        tint = TextSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentBlue,
                                unfocusedBorderColor = SurfaceBorder,
                                focusedContainerColor = SurfaceElevated,
                                unfocusedContainerColor = SurfaceElevated,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                cursorColor = AccentBlue
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (sanitizedInput.isNotBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (isInputBearer) {
                                    "Detected: v4 Bearer Token"
                                } else {
                                    "Detected: v3 API Key"
                                },
                                color = AccentBlue,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        if (tmdbAuthError != null && tmdbTestResult == null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0x1AEF4444),
                                border = BorderStroke(0.5.dp, Color(0x44EF4444)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = Color(0xFFEF4444),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Last TMDB error: $tmdbAuthError",
                                        color = Color(0xFFFCA5A5),
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.sp
                                    )
                                }
                            }
                        }

                        tmdbTestResult?.let { result ->
                            Spacer(modifier = Modifier.height(8.dp))
                            val bannerColor = if (result.isSuccess) Color(0xFF10B981) else Color(0xFFEF4444)
                            val bannerBg = if (result.isSuccess) Color(0x1A10B981) else Color(0x1AEF4444)
                            val bannerBorder = if (result.isSuccess) Color(0x3310B981) else Color(0x44EF4444)
                            val bannerText = if (result.isSuccess) Color(0xFF6EE7B7) else Color(0xFFFCA5A5)
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = bannerBg,
                                border = BorderStroke(0.5.dp, bannerBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = if (result.isSuccess) {
                                            Icons.Rounded.CheckCircle
                                        } else {
                                            Icons.Rounded.ErrorOutline
                                        },
                                        contentDescription = null,
                                        tint = bannerColor,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = result.message,
                                        color = bannerText,
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.sp
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    val cleaned = TmdbKeyPreferences.sanitizeCredential(tmdbInputText)
                                    if (cleaned.isBlank()) {
                                        Toast.makeText(
                                            context,
                                            "Enter a TMDB API Key or Bearer Token",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        return@Button
                                    }
                                    coroutineScope.launch {
                                        isSavingTmdbKey = true
                                        TmdbKeyPreferences.saveCredential(context, cleaned)
                                        tmdbInputText = cleaned
                                        lastSyncedTmdbCred = cleaned
                                        GlobalCatalogSearchEngine.invalidateDiscoverCache()
                                        OnlineMetadataResolver.clearCache()
                                        isSavingTmdbKey = false
                                        Toast.makeText(
                                            context,
                                            "TMDB key saved locally",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                enabled = !isSavingTmdbKey && sanitizedInput.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AccentBlue,
                                    contentColor = TextPrimary,
                                    disabledContainerColor = SurfaceElevated,
                                    disabledContentColor = TextTertiary
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier.height(38.dp)
                            ) {
                                Text(
                                    text = if (isSavingTmdbKey) "Saving..." else "Save Key",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    coroutineScope.launch {
                                        isTestingTmdbKey = true
                                        tmdbTestResult = null
                                        val res = TmdbKeyPreferences.testCredential(tmdbInputText)
                                        tmdbTestResult = res
                                        if (res.isSuccess &&
                                            TmdbKeyPreferences.sanitizeCredential(tmdbInputText) == savedTmdbCred
                                        ) {
                                            TmdbKeyPreferences.clearAuthError()
                                        }
                                        isTestingTmdbKey = false
                                    }
                                },
                                enabled = !isTestingTmdbKey && sanitizedInput.isNotBlank(),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = SurfaceElevated,
                                    contentColor = AccentPrimary,
                                    disabledContentColor = TextTertiary
                                ),
                                border = BorderStroke(0.5.dp, SurfaceBorder),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier.height(38.dp)
                            ) {
                                if (isTestingTmdbKey) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = AccentBlue
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                Text(
                                    text = if (isTestingTmdbKey) "Testing..." else "Test Key",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }

                            if (savedTmdbCred.isNotBlank()) {
                                Spacer(modifier = Modifier.weight(1f))
                                TextButton(
                                    onClick = {
                                        coroutineScope.launch {
                                            TmdbKeyPreferences.clearCredential(context)
                                            tmdbInputText = ""
                                            lastSyncedTmdbCred = ""
                                            tmdbTestResult = null
                                            GlobalCatalogSearchEngine.invalidateDiscoverCache()
                                            OnlineMetadataResolver.clearCache()
                                            Toast.makeText(
                                                context,
                                                "TMDB key removed",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    modifier = Modifier.height(38.dp)
                                ) {
                                    Text(
                                        text = "Clear",
                                        color = Color(0xFFEF4444),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider(thickness = 0.5.dp, color = SurfaceBorder)
                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    runCatching {
                                        uriHandler.openUri("https://www.themoviedb.org/settings/api")
                                    }
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Get a free TMDB API Key",
                                color = AccentBlue,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = "Open TMDB API Settings",
                                tint = AccentBlue,
                                modifier = Modifier.size(16.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = "Free for personal non-commercial use (attribution required). TMDB registration works best on a desktop browser — verify your email first.",
                            color = TextTertiary,
                            fontSize = 11.sp,
                            lineHeight = 14.5.sp
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = "This product uses the TMDB API but is not endorsed or certified by TMDB.",
                            color = TextTertiary,
                            fontSize = 10.5.sp,
                            lineHeight = 14.sp
                        )
                    }
                }
            }

            item {
                SettingsCategoryHeader("Google Drive Directories")
            }

            item {
                val movieCount = uiState.moviesList.size
                val moviesSubtitle = if (movieCount > 0) "/Google Drive/Movies • $movieCount titles" else "Google Drive > Movies"

                val seriesCount = uiState.tvSeriesList.size
                val seriesSubtitle = if (seriesCount > 0) "/Google Drive/Series • $seriesCount shows" else "Google Drive > Series"

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceDefault),
                    border = BorderStroke(1.dp, SurfaceBorder)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Movies Directory
                        SettingsRow(
                            icon = Icons.Rounded.Movie,
                            title = "Movies Directory",
                            subtitle = moviesSubtitle,
                            onClick = {
                                coroutineScope.launch {
                                    isFetchingFolders = true
                                    showFolderPickerType = "Movies"
                                    availableDriveFolders = viewModel.fetchAllDriveFolders()
                                    isFetchingFolders = false
                                }
                            }
                        )

                        SettingsRowDivider()

                        // Series Directory
                        SettingsRow(
                            icon = Icons.Rounded.Tv,
                            title = "Series Directory",
                            subtitle = seriesSubtitle,
                            onClick = {
                                coroutineScope.launch {
                                    isFetchingFolders = true
                                    showFolderPickerType = "Series"
                                    availableDriveFolders = viewModel.fetchAllDriveFolders()
                                    isFetchingFolders = false
                                }
                            }
                        )

                        SettingsRowDivider()

                        // Library Rescan / Sync
                        SettingsRow(
                            icon = Icons.Rounded.Sync,
                            title = "Sync Library & Cloud History",
                            subtitle = "Force background reconciliation with Google Drive",
                            onClick = {
                                viewModel.refreshAppFreshBoot()
                                Toast.makeText(context, "Synchronizing with Google Drive...", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }
            }

            // ========================================================
            // 2. PLAYBACK & CONTROLS SECTION
            // ========================================================
            item {
                SettingsCategoryHeader("Playback & Controls")
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceDefault),
                    border = BorderStroke(0.5.dp, SurfaceBorder)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Seek Step (5s | 10s | 30s)
                        SettingsPillRowBlock(
                            icon = Icons.Rounded.Forward10,
                            title = "Seek Step",
                            subtitle = "Double-tap and skip interval",
                            options = AppSettingsState.ALLOWED_SEEK_STEPS.map { "${it}s" to it },
                            selectedValue = appSettings.seekStepSeconds,
                            onSelect = { sec ->
                                coroutineScope.launch(Dispatchers.IO) {
                                    AppSettingsPreferences.setSeekStepSeconds(context, sec)
                                }
                            }
                        )

                        SettingsCardDivider()

                        // Default Playback Speed (0.75x .. 2.0x)
                        SettingsPillRowBlock(
                            icon = Icons.Rounded.Speed,
                            title = "Default Playback Speed",
                            subtitle = "Initial playback rate for movies and episodes",
                            options = AppSettingsState.ALLOWED_SPEEDS.map { spd ->
                                val label = if (spd == 1.0f) "1.0x" else "${spd}x"
                                label to spd
                            },
                            selectedValue = appSettings.defaultSpeed,
                            onSelect = { speed ->
                                coroutineScope.launch(Dispatchers.IO) {
                                    AppSettingsPreferences.setDefaultSpeed(context, speed)
                                }
                            }
                        )

                        SettingsCardDivider()

                        // Resume Playback
                        SettingsSwitchRow(
                            icon = Icons.Rounded.History,
                            title = "Resume Playback",
                            subtitle = "Continue movies and episodes from where you stopped",
                            checked = appSettings.resumePlayback,
                            onCheckedChange = { enabled ->
                                coroutineScope.launch(Dispatchers.IO) {
                                    AppSettingsPreferences.setResumePlayback(context, enabled)
                                }
                            }
                        )

                        SettingsCardDivider()

                        // Auto-Play Next Episode
                        SettingsSwitchRow(
                            icon = Icons.Rounded.SkipNext,
                            title = "Auto-Play Next Episode",
                            subtitle = "Automatically start the next episode after credits",
                            checked = appSettings.autoPlayNextEpisode,
                            onCheckedChange = { enabled ->
                                coroutineScope.launch(Dispatchers.IO) {
                                    AppSettingsPreferences.setAutoPlayNextEpisode(context, enabled)
                                }
                            }
                        )

                        // Next Episode Countdown (Animated)
                        AnimatedVisibility(visible = appSettings.autoPlayNextEpisode) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                SettingsCardDivider()
                                SettingsPillRowBlock(
                                    icon = Icons.Rounded.Timer,
                                    title = "Next Episode Countdown",
                                    subtitle = "Delay before loading the next episode",
                                    options = AppSettingsState.ALLOWED_COUNTDOWNS_SEC.map { "${it}s" to it },
                                    selectedValue = appSettings.nextEpisodeCountdownSeconds,
                                    onSelect = { sec ->
                                        coroutineScope.launch(Dispatchers.IO) {
                                            AppSettingsPreferences.setNextEpisodeCountdownSeconds(context, sec)
                                        }
                                    }
                                )
                            }
                        }

                        SettingsCardDivider()

                        // Hardware Acceleration Toggle (existing)
                        SettingsSwitchRow(
                            icon = Icons.Rounded.PlayCircle,
                            title = "Hardware Acceleration",
                            subtitle = "MediaCodec 4K/60fps direct pipeline",
                            checked = uiState.isHardwareAccelerationEnabled,
                            onCheckedChange = { viewModel.setHardwareAcceleration(it) }
                        )
                    }
                }
            }

            // ========================================================
            // 2B. STREAMING, AUDIO & SUBTITLES SECTION
            // ========================================================
            item {
                SettingsCategoryHeader("Streaming, Audio & Subtitles")
            }

            item {
                val audioLangDisplay = AppSettingsPreferences.formatAudioLanguageDisplay(appSettings.preferredAudioLanguage)

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceDefault),
                    border = BorderStroke(0.5.dp, SurfaceBorder)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Buffer Depth (Low 1.5s | Balanced 3.0s | High 5.0s)
                        SettingsPillRowBlock(
                            icon = Icons.Rounded.NetworkCheck,
                            title = "Buffer Depth",
                            subtitle = "Higher buffer improves stability on slower mobile networks",
                            options = listOf(
                                "Low 1.5s" to 1500,
                                "Balanced 3.0s" to 3000,
                                "High 5.0s" to 5000
                            ),
                            selectedValue = appSettings.bufferDepthMs,
                            onSelect = { depthMs ->
                                coroutineScope.launch(Dispatchers.IO) {
                                    AppSettingsPreferences.setBufferDepthMs(context, depthMs)
                                }
                            }
                        )

                        SettingsCardDivider()

                        // Default Subtitles (Auto | Always On | Off)
                        SettingsPillRowBlock(
                            icon = Icons.Rounded.Subtitles,
                            title = "Default Subtitles",
                            subtitle = "Initial caption behavior across movies and series",
                            options = listOf(
                                "Auto" to AppSettingsState.SUBTITLE_AUTO,
                                "Always On" to AppSettingsState.SUBTITLE_ON,
                                "Off" to AppSettingsState.SUBTITLE_OFF
                            ),
                            selectedValue = appSettings.defaultSubtitleState,
                            onSelect = { subState ->
                                coroutineScope.launch(Dispatchers.IO) {
                                    AppSettingsPreferences.setDefaultSubtitleState(context, subState)
                                    val mappedSticky = when (subState) {
                                        AppSettingsState.SUBTITLE_OFF -> "Off"
                                        AppSettingsState.SUBTITLE_ON -> "English"
                                        else -> "Auto-Detect"
                                    }
                                    PlaybackTrackPreferences.setDefaultSubtitleState(context, mappedSticky)
                                }
                            }
                        )

                        SettingsCardDivider()

                        // Preferred Audio Language Row -> ModalBottomSheet Picker
                        SettingsRow(
                            icon = Icons.Rounded.Audiotrack,
                            title = "Preferred Audio Language",
                            subtitle = "Active preference: $audioLangDisplay",
                            trailingText = audioLangDisplay,
                            onClick = { showAudioLangSheet = true }
                        )

                        SettingsCardDivider()

                        // Reset Sticky Track Defaults (existing)
                        SettingsRow(
                            icon = Icons.Rounded.RestartAlt,
                            title = "Reset Sticky Track Defaults",
                            subtitle = "Clear persisted language tokens and re-enable auto-selection",
                            onClick = { showResetTracksDialog = true }
                        )
                    }
                }
            }

            // ========================================================
            // 2C. VISUAL & LIBRARY SECTION
            // ========================================================
            item {
                SettingsCategoryHeader("Visual & Library")
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceDefault),
                    border = BorderStroke(0.5.dp, SurfaceBorder)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SettingsSwitchRow(
                            icon = Icons.Rounded.ColorLens,
                            title = "Cinema Color Enhancement",
                            subtitle = "Subtle contrast and warmth boost during video playback",
                            checked = appSettings.cinemaColorEnhancement,
                            onCheckedChange = { enabled ->
                                coroutineScope.launch(Dispatchers.IO) {
                                    AppSettingsPreferences.setCinemaColorEnhancement(context, enabled)
                                }
                            }
                        )

                        SettingsCardDivider()

                        SettingsSwitchRow(
                            icon = Icons.Rounded.Language,
                            title = "Group Movies by Language",
                            subtitle = "Separate Bollywood, Tollywood, Hollywood, and regional folders on Home",
                            checked = appSettings.groupMoviesByLanguage,
                            onCheckedChange = { enabled ->
                                coroutineScope.launch(Dispatchers.IO) {
                                    AppSettingsPreferences.setGroupMoviesByLanguage(context, enabled)
                                }
                            }
                        )

                        SettingsCardDivider()

                        SettingsRow(
                            icon = Icons.Rounded.Restore,
                            title = "Reset Playback Defaults",
                            subtitle = "Restore all playback, streaming, and visual settings to defaults",
                            onClick = { showResetDefaultsDialog = true }
                        )
                    }
                }
            }

            // ========================================================
            // 3. STORAGE & CACHE MANAGEMENT SECTION
            // ========================================================
            item {
                SettingsCategoryHeader("Storage & Cache Management")
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceDefault),
                    border = BorderStroke(1.dp, SurfaceBorder)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Storage Metrics Breakdown
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(SurfaceElevated),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Storage,
                                            contentDescription = null,
                                            tint = AccentBlue,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Column {
                                        Text(
                                            text = "Disk Cache Utilization",
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = Color.White
                                        )
                                        Text(
                                            text = "Local offline storage",
                                            fontSize = 12.sp,
                                            color = TextSecondary
                                        )
                                    }
                                }

                                if (storageMetrics.isCalculating) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = AccentBlue,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Text(
                                        text = String.format(Locale.US, "%.1f MB", storageMetrics.totalCacheMb),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // Cache detail breakdown rows
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Metadata & Synopses (7-day TTL)",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                                Text(
                                    text = String.format(Locale.US, "%.2f MB", storageMetrics.metadataCacheMb),
                                    fontSize = 12.sp,
                                    color = TextPrimary
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Posters & Backdrops (Coil Disk)",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                                Text(
                                    text = String.format(Locale.US, "%.1f MB", storageMetrics.imageCacheMb),
                                    fontSize = 12.sp,
                                    color = TextPrimary
                                )
                            }
                        }

                        SettingsRowDivider()

                        // Action: Clear Metadata & Poster Cache
                        SettingsRow(
                            icon = Icons.Rounded.CleaningServices,
                            title = "Clear Metadata & Poster Cache",
                            subtitle = "Free ${String.format(Locale.US, "%.1f MB", storageMetrics.totalCacheMb)} without affecting your Drive",
                            onClick = { showClearCacheDialog = true }
                        )

                        SettingsRowDivider()

                        // Action: Full Reset & Re-index
                        SettingsRow(
                            icon = Icons.Rounded.Refresh,
                            title = "Reset Discovery & Media Index",
                            subtitle = "Clear folder discovery and re-index media files",
                            onClick = { showFullResetDialog = true }
                        )
                    }
                }
            }

            // ========================================================
            // 4. DIAGNOSTICS & SYSTEM SECTION
            // ========================================================
            item {
                SettingsCategoryHeader("Diagnostics & System")
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceDefault),
                    border = BorderStroke(1.dp, SurfaceBorder)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // Connection Probe Status
                        SettingsRow(
                            icon = if (isOnline) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                            title = "HTTPS 204 & OS Network Validation",
                            subtitle = if (isOnline) "OS validated transport + HTTPS 204 probe active" else "OS validation offline / HTTPS 204 probe timed out",
                            trailingContent = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .background(
                                            if (isOnline) Color(0x1A10B981) else Color(0x26F59E0B),
                                            RoundedCornerShape(12.dp)
                                        )
                                        .border(
                                            0.5.dp,
                                            if (isOnline) Color(0x3310B981) else Color(0x4DF59E0B),
                                            RoundedCornerShape(12.dp)
                                        )
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (isOnline) Color(0xFF10B981) else Color(0xFFF59E0B))
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (isOnline) "Online" else "Offline",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = if (isOnline) Color(0xFF10B981) else Color(0xFFF59E0B)
                                    )
                                }
                            },
                            onClick = {
                                coroutineScope.launch {
                                    ClotubeNetworkMonitor.recheckNow()
                                    Toast.makeText(
                                        context,
                                        if (ClotubeNetworkMonitor.isOnline.value) "Online: Connection verified" else "Offline: Connection unreachable",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )

                        SettingsRowDivider()

                        // Media Engine Spec
                        SettingsRow(
                            icon = Icons.Rounded.Memory,
                            title = "Playback Engine",
                            subtitle = "LibVLC 3.6.0 • MediaCodec 4K Direct",
                            trailingText = "LibVLC",
                            onClick = {}
                        )

                        SettingsRowDivider()

                        // App Version
                        SettingsRow(
                            icon = Icons.Rounded.Info,
                            title = "Clotube Android Version",
                            subtitle = "Obsidian Cinema Edition",
                            trailingText = "v${BuildConfig.VERSION_NAME}",
                            onClick = {}
                        )

                        SettingsRowDivider()

                        // Check for Updates
                        SettingsRow(
                            icon = Icons.Rounded.SystemUpdate,
                            title = "Check for Updates",
                            subtitle = "Query latest GitHub releases & install APK",
                            trailingText = "GitHub",
                            onClick = {
                                showUpdateDialog = true
                            }
                        )

                        SettingsRowDivider()

                        // Release Notes / What's New
                        SettingsRow(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "What's New",
                            subtitle = "View feature highlights & release notes",
                            onClick = {
                                showReleaseNotesDialog = true
                            }
                        )

                        SettingsRowDivider()

                        // Export Diagnostics Log
                        val diagSizeLabel = if (diagnosticsSizeBytes <= 0L) {
                            "0 KB"
                        } else if (diagnosticsSizeBytes < 1024L * 1024L) {
                            "${maxOf(1L, diagnosticsSizeBytes / 1024L)} KB"
                        } else {
                            String.format(Locale.US, "%.1f MB", diagnosticsSizeBytes / (1024f * 1024f))
                        }
                        SettingsRow(
                            icon = Icons.Rounded.BugReport,
                            title = "Export Diagnostics Log",
                            subtitle = "Redacted log • $diagSizeLabel • Tokens, emails, and secrets are scrubbed before sharing",
                            trailingContent = if (isExportingDiagnostics) {
                                {
                                    CircularProgressIndicator(
                                        color = AccentBlue,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = {
                                if (!isExportingDiagnostics) {
                                    coroutineScope.launch {
                                        isExportingDiagnostics = true
                                        try {
                                            val exportedFile = ClotubeDiagnosticsLogger.exportRedactedLogFile(context)
                                            diagnosticsSizeBytes = withContext(Dispatchers.IO) {
                                                ClotubeDiagnosticsLogger.getLogSizeBytes(context)
                                            }
                                            ClotubeDiagnosticsLogger.shareDiagnostics(context, exportedFile)
                                        } catch (e: Exception) {
                                            Toast.makeText(
                                                context,
                                                "Failed to export diagnostics: ${e.localizedMessage ?: "Error"}",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        } finally {
                                            isExportingDiagnostics = false
                                        }
                                    }
                                }
                            }
                        )

                        SettingsRowDivider()

                        // Clear Diagnostics Log
                        SettingsRow(
                            icon = Icons.Rounded.DeleteOutline,
                            title = "Clear Diagnostics Log",
                            subtitle = "Clear cached crash logs and runtime diagnostics buffer",
                            onClick = {
                                coroutineScope.launch {
                                    withContext(Dispatchers.IO) {
                                        ClotubeDiagnosticsLogger.clearLogs(context)
                                    }
                                    diagnosticsSizeBytes = 0L
                                    Toast.makeText(context, "Diagnostics log cleared", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )

                        SettingsRowDivider()

                        // Developer Credit & GitHub Link
                        SettingsRow(
                            icon = Icons.Rounded.Code,
                            title = "Made by Angshuman Mondal",
                            subtitle = "https://github.com/theagent36",
                            trailingText = "GitHub",
                            onClick = {
                                val githubUrl = "https://github.com/theagent36"
                                runCatching {
                                    uriHandler.openUri(githubUrl)
                                }.onFailure {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(githubUrl))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                }
                            }
                        )
                    }
                }
            }

            // ========================================================
            // 5. ACCOUNT SIGN OUT
            // ========================================================
            item {
                SettingsCategoryHeader("Session")
            }

            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { showSignOutDialog = true },
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = SurfaceDefault),
                    border = BorderStroke(1.dp, SurfaceBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                            contentDescription = "Sign Out",
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Sign Out",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFEF4444)
                        )
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }

    // In-App Update Dialog
    AppUpdateDialog(
        isOpen = showUpdateDialog,
        onDismissRequest = { showUpdateDialog = false }
    )

    // Release Notes Modal
    ReleaseNotesDialog(
        isOpen = showReleaseNotesDialog,
        onDismissRequest = { showReleaseNotesDialog = false }
    )

    // Custom OAuth (BYOC) Wizard
    ByocSetupBottomSheet(
        isOpen = showByocSheet,
        onDismissRequest = { showByocSheet = false }
    )
}

/**
 * Standard settings row with Obsidian Cinema styling.
 */
@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    trailingText: String? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = AccentBlue,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (trailingContent != null) {
            trailingContent()
        } else if (trailingText != null) {
            Text(
                text = trailingText,
                fontSize = 13.sp,
                color = TextTertiary,
                fontWeight = FontWeight.Medium
            )
        } else {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = Color(0xFF64748B),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Inset divider line between settings rows.
 */
@Composable
private fun SettingsRowDivider() {
    SettingsCardDivider()
}

@Composable
private fun SettingsCardDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 66.dp, end = 16.dp)
            .height(0.5.dp)
            .background(Color(0x0FFFFFFF))
    )
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(SurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = AccentBlue,
                modifier = Modifier.size(20.dp)
            )
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = TextSecondary
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AccentBlue,
                uncheckedThumbColor = Color(0xFF94A3B8),
                uncheckedTrackColor = SurfaceElevated
            )
        )
    }
}

@Composable
private fun <T> SettingsPillRowBlock(
    icon: ImageVector,
    title: String,
    subtitle: String,
    options: List<Pair<String, T>>,
    selectedValue: T,
    onSelect: (T) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = AccentBlue,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { (label, value) ->
                val isSelected = value == selectedValue
                Surface(
                    onClick = { onSelect(value) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) AccentBlue else SurfaceElevated,
                    border = if (isSelected) null else BorderStroke(0.5.dp, SurfaceBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) Color.White else TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

/**
 * Subdued uppercase category header matching Obsidian Cinema layout.
 */
@Composable
private fun SettingsCategoryHeader(title: String) {
    Text(
        text = title.uppercase(),
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp,
        color = Color(0xFF64748B),
        modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp)
    )
}

/**
 * Calculates current disk usage for metadata and Coil image caches.
 */
private suspend fun calculateStorageMetrics(context: Context): StorageMetrics = withContext(Dispatchers.IO) {
    val metadataBytes = MetadataDiskCache.getCacheSizeBytes(context)
    val imageCacheDir = context.cacheDir.resolve("clotube_image_cache")
    val imageBytes = try {
        if (imageCacheDir.exists()) {
            imageCacheDir.walkTopDown()
                .filter { it.isFile }
                .map { it.length() }
                .sum()
        } else 0L
    } catch (_: Exception) {
        0L
    }

    val metaMb = metadataBytes / (1024.0 * 1024.0)
    val imgMb = imageBytes / (1024.0 * 1024.0)
    StorageMetrics(
        metadataCacheMb = metaMb,
        imageCacheMb = imgMb,
        totalCacheMb = metaMb + imgMb,
        isCalculating = false
    )
}

/**
 * Clears persistent metadata cache and Coil disk cache directory.
 */
private suspend fun clearArtworkAndMetadataCache(context: Context) = withContext(Dispatchers.IO) {
    MetadataDiskCache.clearAll(context)
    try {
        val imageCacheDir = context.cacheDir.resolve("clotube_image_cache")
        if (imageCacheDir.exists()) {
            imageCacheDir.deleteRecursively()
            imageCacheDir.mkdirs()
        }
    } catch (_: Exception) {
    }
}
