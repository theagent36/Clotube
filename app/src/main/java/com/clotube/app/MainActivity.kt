package com.clotube.app

import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.clotube.app.data.DownloadRepository
import com.clotube.app.media.PipPlaybackController
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.clotube.app.data.DriveWatchHistorySync
import com.clotube.app.navigation.ClotubeNavHost
import com.clotube.app.network.ClotubeNetworkMonitor
import com.clotube.app.ui.components.AppUpdateDialog
import com.clotube.app.ui.components.ReleaseNotesDialog
import com.clotube.app.ui.theme.ClotubeTheme
import com.clotube.app.update.AppUpdateManager
import com.clotube.app.update.AppUpdateState
import com.clotube.app.viewmodel.VideoViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity() {
    private val videoViewModel: VideoViewModel by viewModels()
    private val driveWatchHistorySync by lazy { DriveWatchHistorySync.getInstance(this) }

    private val authRecoveryLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            android.util.Log.i("MainActivity", "User granted permissions! Refreshing library and syncing history...")
            videoViewModel.refreshCatalog(forceSync = true)
            videoViewModel.syncFromCloud(force = true)
        } else {
            android.util.Log.w("MainActivity", "User declined or dismissed permissions dialog")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        PipPlaybackController.register(this, this)
        ClotubeNetworkMonitor.startMonitoring(applicationContext)

        // Start background sync guardian services
        try {
            startService(android.content.Intent(this, com.clotube.app.data.ClotubeSyncService::class.java))
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Failed to start ClotubeSyncService: ${e.message}", e)
        }
        try {
            startService(android.content.Intent(this, com.clotube.app.sync.ClotubeTaskWatcherService::class.java))
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Failed to start ClotubeTaskWatcherService: ${e.message}", e)
        }

        // Auto-resume interrupted downloads on startup
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                DownloadRepository(applicationContext).resumeAllInterruptedDownloads()
            } catch (e: Exception) {
                android.util.Log.e("MainActivity", "Failed to resume downloads on startup: ${e.message}", e)
            }
        }

        // Bind recovery launcher so UserRecoverableAuthException displays the consent checkboxes
        videoViewModel.tokenRepository.recoveryIntentLauncher = { recoveryIntent ->
            authRecoveryLauncher.launch(recoveryIntent)
        }

        setContent {
            ClotubeTheme {
                // State controlling whether splash boot animation or main host is displayed
                var isBooting by remember { mutableStateOf(true) }

                Crossfade(
                    targetState = isBooting,
                    animationSpec = tween(durationMillis = 400),
                    label = "SplashToMainTransition"
                ) { booting ->
                    if (booting) {
                        ClotubeBootScreen(
                            iconResId = R.drawable.ic_clotube,
                            viewModel = videoViewModel,
                            onBootComplete = {
                                isBooting = false
                            }
                        )
                    } else {
                        var showAutoReleaseNotes by remember { mutableStateOf(false) }
                        var showAutoUpdateDialog by remember { mutableStateOf(false) }

                        LaunchedEffect(Unit) {
                            delay(1800L)
                            val triggerNotes = AppUpdateManager.consumePostUpdateReleaseNotesTrigger(applicationContext)
                            if (triggerNotes) {
                                showAutoReleaseNotes = true
                            }
                            val found = AppUpdateManager.checkForUpdatesOnStartup(applicationContext)
                            if (found != null && !triggerNotes) {
                                showAutoUpdateDialog = true
                            }
                        }

                        ClotubeNavHost(videoViewModel = videoViewModel)

                        ReleaseNotesDialog(
                            isOpen = showAutoReleaseNotes,
                            onDismissRequest = {
                                showAutoReleaseNotes = false
                                if (AppUpdateManager.updateState.value is AppUpdateState.UpdateAvailable) {
                                    showAutoUpdateDialog = true
                                }
                            }
                        )

                        AppUpdateDialog(
                            isOpen = showAutoUpdateDialog,
                            onDismissRequest = { showAutoUpdateDialog = false }
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ClotubeNetworkMonitor.onAppForegrounded(applicationContext)
    }

    override fun onResume() {
        super.onResume()
        ClotubeNetworkMonitor.onAppForegrounded(applicationContext)
        // Pull latest watch history, watchlist, and sequences whenever the app comes to foreground with cooldown deduplication
        videoViewModel.syncFromCloud(force = false)
        com.clotube.app.data.DriveWatchlistSync.getInstance(applicationContext).triggerForegroundPull(force = false)
        if (videoViewModel.uiState.value.isSignedIn && ClotubeNetworkMonitor.isOnline.value) {
            com.clotube.app.data.DriveSequenceSync.getInstance(applicationContext).triggerForegroundPull(force = false)
        }
    }

    override fun onPause() {
        super.onPause()
        val inPip = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) isInPictureInPictureMode else false
        } catch (_: Throwable) {
            false
        }
        if (!inPip) {
            videoViewModel.pauseActivePlayer()
            try {
                videoViewModel.playbackHistoryManager.backupImmediately()
            } catch (_: Throwable) {}
            videoViewModel.scheduleBackgroundDriveSync(applicationContext)
        }
    }

    override fun onStop() {
        super.onStop()
        ClotubeNetworkMonitor.onAppBackgrounded()
        val inPip = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) isInPictureInPictureMode else false
        } catch (_: Throwable) {
            false
        }
        if (!inPip) {
            // 1. Enforce global pause
            videoViewModel.pauseActivePlayer()

            // 2. When user presses Home or enters Recents, start immediate sync for history and watchlist
            try {
                videoViewModel.playbackHistoryManager.backupImmediately()
                com.clotube.app.data.DriveWatchlistSync.getInstance(applicationContext).enqueuePush()
            } catch (_: Throwable) {}

            // 3. Schedule WorkManager persistent sync to push watch history and watchlist to Drive
            com.clotube.app.sync.DriveSyncWorker.enqueueImmediateSync(applicationContext)
        }

        // Reset window brightness back to system default
        try {
            val lp = window.attributes
            lp.screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            window.attributes = lp
        } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            PipPlaybackController.unregister(this)
        } catch (_: Throwable) {}
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            PipPlaybackController.isPipSupported(this) &&
            PipPlaybackController.isVideoActivelyPlaying
        ) {
            try {
                enterPictureInPictureMode(PipPlaybackController.buildPipParams(this))
            } catch (t: Throwable) {
                android.util.Log.w("MainActivity", "Failed to enter PiP: ${t.message}")
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        try {
            PipPlaybackController.setInPipMode(isInPictureInPictureMode)
        } catch (_: Throwable) {}
    }

    fun handleGoogleSignInResult(data: android.content.Intent?) {
        try {
            val task = com.google.android.gms.auth.api.signin.GoogleSignIn.getSignedInAccountFromIntent(data)
            val account: com.google.android.gms.auth.api.signin.GoogleSignInAccount? =
                task.getResult(com.google.android.gms.common.api.ApiException::class.java)
            if (account != null) {
                val hasRead = com.google.android.gms.auth.api.signin.GoogleSignIn.hasPermissions(
                    account,
                    com.clotube.app.auth.GoogleAuthManager.DRIVE_READONLY_SCOPE
                )
                val hasFile = com.google.android.gms.auth.api.signin.GoogleSignIn.hasPermissions(
                    account,
                    com.clotube.app.auth.GoogleAuthManager.DRIVE_FILE_SCOPE
                )

                if (!hasRead || !hasFile) {
                    // Force Android to present the checkboxes!
                    com.google.android.gms.auth.api.signin.GoogleSignIn.requestPermissions(
                        this,
                        com.clotube.app.auth.GoogleAuthManager.REQUEST_CODE_DRIVE_PERMISSIONS,
                        account,
                        com.clotube.app.auth.GoogleAuthManager.DRIVE_READONLY_SCOPE,
                        com.clotube.app.auth.GoogleAuthManager.DRIVE_FILE_SCOPE
                    )
                } else {
                    // All permissions granted, proceed to Home
                    videoViewModel.onSignInSuccess(account)
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Google Sign-In failed", e)
            videoViewModel.handleSignInResult(data)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == com.clotube.app.auth.GoogleAuthManager.REQUEST_CODE_DRIVE_PERMISSIONS) {
            val account = com.google.android.gms.auth.api.signin.GoogleSignIn.getLastSignedInAccount(this)
            if (account != null && com.clotube.app.auth.GoogleAuthManager.hasAllDrivePermissions(this, account)) {
                videoViewModel.onSignInSuccess(account)
            } else {
                // User unchecked or cancelled permissions
                android.widget.Toast.makeText(
                    this,
                    "Drive permissions are required to use Clotube",
                    android.widget.Toast.LENGTH_LONG
                ).show()
                videoViewModel.onPermissionsDenied()
            }
        }
    }
}

@Composable
fun ClotubeBootScreen(
    iconResId: Int = R.drawable.ic_clotube,
    viewModel: VideoViewModel,
    onBootComplete: () -> Unit = {}
) {
    val iconScale = remember { Animatable(0.2f) }
    val iconAlpha = remember { Animatable(0f) }
    val letters = remember { "lotube".map { it.toString() } }
    val letterAlphas = remember { List(letters.size) { Animatable(0f) } }

    LaunchedEffect(Unit) {
        // 1. Fast local-only Frame-1 hydration (ProfileManager, MetadataDiskCache, CatalogCacheManager, Layer 1 & 2 CW snapshots)
        val localHydrationJob = async {
            withTimeoutOrNull(150L) {
                viewModel.hydrateLocalBootState()
            }
        }

        // 2. Play brand animation smoothly (~1.1s total)
        launch {
            iconAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 280)
            )
        }
        iconScale.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessLow
            )
        )

        delay(120)

        letters.forEachIndexed { index, _ ->
            launch {
                delay(index * 75L)
                letterAlphas[index].animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 180)
                )
            }
        }

        // Minimum visual hold so the wordmark is clearly legible
        delay(600)

        // 3. Await fast local hydration (<150ms), transition immediately, and run Drive sync in background
        localHydrationJob.await()
        launch(Dispatchers.IO) {
            viewModel.prepareInitialState()
        }
        onBootComplete()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF07090E)),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        ) {
            // Borderless Glowing "C" Glyph with Soft Radial Mask
            Box(
                modifier = Modifier
                    .size(92.dp)
                    .graphicsLayer {
                        scaleX = iconScale.value
                        scaleY = iconScale.value
                        alpha = iconAlpha.value
                        compositingStrategy = CompositingStrategy.Offscreen
                    }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.radialGradient(
                                0.0f to Color.White,
                                0.72f to Color.White,
                                0.98f to Color.Transparent,
                                center = center,
                                radius = size.minDimension / 2f
                            ),
                            blendMode = BlendMode.DstIn
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = iconResId),
                    contentDescription = "Clotube C Glyph",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }

            Spacer(modifier = Modifier.width((-6).dp))

            // Sequential "lotube" characters
            Row(verticalAlignment = Alignment.CenterVertically) {
                letters.forEachIndexed { index, letter ->
                    Text(
                        text = letter,
                        color = Color.White,
                        fontSize = 58.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.SansSerif,
                        letterSpacing = (-1).sp,
                        modifier = Modifier.graphicsLayer {
                            alpha = letterAlphas[index].value
                            translationX = (1f - letterAlphas[index].value) * -12f
                        }
                    )
                }
            }
        }
    }
}