package com.youtubemobile.app

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import android.util.Rational
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.youtubemobile.app.data.local.AppPreferencesDataStore
import com.youtubemobile.app.data.network.NetworkConnectivityObserver
import com.youtubemobile.app.domain.model.AppSettings
import com.youtubemobile.app.domain.model.NetworkStatus
import com.youtubemobile.app.domain.model.PlaylistInfo
import com.youtubemobile.app.domain.repository.YouTubeRepository
import com.youtubemobile.app.domain.util.FormatUtils
import com.youtubemobile.app.player.DockedMiniPlayerBar
import com.youtubemobile.app.player.UnifiedPlayerController
import com.youtubemobile.app.ui.components.NetworkStatusBanner
import com.youtubemobile.app.ui.screens.home.HomeScreen
import com.youtubemobile.app.ui.screens.library.LibraryScreen
import com.youtubemobile.app.ui.screens.player.FullWatchScreen
import com.youtubemobile.app.ui.screens.search.SearchScreen
import com.youtubemobile.app.ui.screens.settings.AccountAndSettingsSheet
import com.youtubemobile.app.ui.screens.shorts.ShortsScreen
import com.youtubemobile.app.ui.screens.subscriptions.SubscriptionsScreen
import com.youtubemobile.app.ui.theme.YouTubeMobileTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

// Typed routes following ui-ux-pro-max Jetpack Compose navigation guidelines
enum class MainTabRoute(
    val titleRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME(R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home),
    SHORTS(R.string.nav_shorts, Icons.Filled.Bolt, Icons.Outlined.Bolt),
    SUBSCRIPTIONS(R.string.nav_subscriptions, Icons.Filled.Subscriptions, Icons.Outlined.Subscriptions),
    LIBRARY(R.string.nav_library, Icons.Filled.VideoLibrary, Icons.Outlined.VideoLibrary)
}

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject
    lateinit var preferencesDataStore: AppPreferencesDataStore

    @Inject
    lateinit var connectivityObserver: NetworkConnectivityObserver

    @Inject
    lateinit var playerController: UnifiedPlayerController

    @Inject
    lateinit var repository: YouTubeRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIncomingDeepLink(intent)

        setContent {
            val settings by preferencesDataStore.settingsFlow.collectAsStateWithLifecycle(
                initialValue = AppSettings()
            )
            val networkStatus by connectivityObserver.status.collectAsStateWithLifecycle(
                initialValue = NetworkStatus()
            )
            val playerState by playerController.state.collectAsStateWithLifecycle()

            // Auto-rotate to sensor landscape & hide system bars on Fullscreen
            LaunchedEffect(playerState.isFullscreen) {
                val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                if (playerState.isFullscreen) {
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    insetsController.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    insetsController.hide(WindowInsetsCompat.Type.systemBars())
                } else {
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    insetsController.show(WindowInsetsCompat.Type.systemBars())
                }
            }

            YouTubeMobileTheme(
                themeMode = settings.themeMode,
                dynamicColor = settings.dynamicColor
            ) {
                YouTubeMobileAppShell(
                    networkStatus = networkStatus,
                    playerController = playerController,
                    onEnterPip = ::enterVideoPipMode
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingDeepLink(intent)
    }

    private fun handleIncomingDeepLink(intent: Intent?) {
        val dataString = intent?.dataString ?: return
        val ytId = FormatUtils.extractYouTubeVideoId(dataString) ?: return
        lifecycleScope.launch {
            repository.getVideoDetails(ytId).onSuccess { video ->
                playerController.openVideo(video)
            }
        }
    }

    private fun enterVideoPipMode() {
        val activeVideo = playerController.state.value.currentVideo ?: return
        val ratio = if (activeVideo.isShort) Rational(9, 16) else Rational(16, 9)
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(ratio)
            .build()
        runCatching {
            enterPictureInPictureMode(params)
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val pState = playerController.state.value
        if (pState.currentVideo != null && pState.isPlaying && !pState.isMinimized) {
            enterVideoPipMode()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        playerController.setInPipMode(isInPictureInPictureMode)
    }

    override fun onStop() {
        super.onStop()
        playerController.onActivityBackgrounded(isEnteringPip = isInPictureInPictureMode)
    }
}

@Composable
private fun YouTubeMobileAppShell(
    networkStatus: NetworkStatus,
    playerController: UnifiedPlayerController,
    onEnterPip: () -> Unit
) {
    val playerState by playerController.state.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(MainTabRoute.HOME) }
    var showSearchOverlay by rememberSaveable { mutableStateOf(false) }
    var showAccountSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var pendingChannelIdToInspect by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingPlaylistToOpen by androidx.compose.runtime.remember { mutableStateOf<PlaylistInfo?>(null) }

    val hasActiveVideo = playerState.currentVideo != null
    val isFullPlayerOpen = hasActiveVideo && !playerState.isMinimized

    // Predictable Android Back navigation: Fullscreen -> Mini Player -> Search -> Home Tab
    BackHandler(enabled = playerState.isFullscreen || isFullPlayerOpen || showSearchOverlay || currentTab != MainTabRoute.HOME) {
        when {
            playerState.isFullscreen -> playerController.setFullscreen(false)
            isFullPlayerOpen -> playerController.setMinimized(true)
            showSearchOverlay -> showSearchOverlay = false
            currentTab != MainTabRoute.HOME -> currentTab = MainTabRoute.HOME
        }
    }

    // In Picture-in-Picture or Fullscreen Landscape, show only the full watch surface without chrome
    if (isFullPlayerOpen && (playerState.isFullscreen || playerState.isInPipMode)) {
        FullWatchScreen(
            playerState = playerState,
            playerController = playerController,
            onEnterPip = onEnterPip,
            onOpenChannel = { channelId ->
                playerController.setFullscreen(false)
                playerController.setMinimized(true)
                pendingChannelIdToInspect = channelId
                currentTab = MainTabRoute.SUBSCRIPTIONS
            }
        )
        return
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars),
        bottomBar = {
            if (!isFullPlayerOpen) {
                Column {
                    // Mini Player docked cleanly above Bottom Navigation when navigating across tabs
                    if (hasActiveVideo && playerState.isMinimized) {
                        DockedMiniPlayerBar(
                            playerState = playerState,
                            onExpand = { playerController.setMinimized(false) },
                            onTogglePlayPause = playerController::togglePlayPause,
                            onClose = playerController::closePlayer
                        )
                    }

                    // Ergonomic one-handed Material 3 Bottom Navigation (4 destinations <= 5 limit)
                    NavigationBar {
                        MainTabRoute.entries.forEach { tab ->
                            val selected = !showSearchOverlay && currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    showSearchOverlay = false
                                    if (tab == MainTabRoute.SHORTS && hasActiveVideo) {
                                        // Pause long-form player when entering Shorts vertical feed
                                        playerController.pause()
                                    }
                                    currentTab = tab
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.titleRes)
                                    )
                                },
                                label = { Text(stringResource(tab.titleRes), maxLines = 1) }
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            NetworkStatusBanner(status = networkStatus)

            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    isFullPlayerOpen -> {
                        FullWatchScreen(
                            playerState = playerState,
                            playerController = playerController,
                            onEnterPip = onEnterPip,
                            onOpenChannel = { cid ->
                                playerController.setMinimized(true)
                                showSearchOverlay = false
                                pendingChannelIdToInspect = cid
                                currentTab = MainTabRoute.SUBSCRIPTIONS
                            }
                        )
                    }

                    showSearchOverlay -> {
                        SearchScreen(
                            onBack = { showSearchOverlay = false },
                            onOpenVideo = { video, queue ->
                                playerController.openVideo(video, queue)
                            },
                            onOpenChannel = { cid ->
                                showSearchOverlay = false
                                pendingChannelIdToInspect = cid
                                currentTab = MainTabRoute.SUBSCRIPTIONS
                            },
                            onOpenPlaylist = { pl ->
                                showSearchOverlay = false
                                pendingPlaylistToOpen = pl
                                currentTab = MainTabRoute.LIBRARY
                            }
                        )
                    }

                    currentTab == MainTabRoute.HOME -> {
                        HomeScreen(
                            onOpenVideo = { video, queue -> playerController.openVideo(video, queue) },
                            onOpenShort = {
                                playerController.pause()
                                currentTab = MainTabRoute.SHORTS
                            },
                            onOpenSearch = { showSearchOverlay = true },
                            onOpenAccountSettings = { showAccountSettingsSheet = true },
                            onOpenChannel = { cid ->
                                pendingChannelIdToInspect = cid
                                currentTab = MainTabRoute.SUBSCRIPTIONS
                            }
                        )
                    }

                    currentTab == MainTabRoute.SHORTS -> {
                        ShortsScreen(
                            onOpenChannel = { cid ->
                                pendingChannelIdToInspect = cid
                                currentTab = MainTabRoute.SUBSCRIPTIONS
                            }
                        )
                    }

                    currentTab == MainTabRoute.SUBSCRIPTIONS -> {
                        SubscriptionsScreen(
                            externalChannelIdToInspect = pendingChannelIdToInspect,
                            onConsumedExternalChannel = { pendingChannelIdToInspect = null },
                            onOpenVideo = { video, queue -> playerController.openVideo(video, queue) },
                            onOpenAccountSignIn = { showAccountSettingsSheet = true }
                        )
                    }

                    currentTab == MainTabRoute.LIBRARY -> {
                        LibraryScreen(
                            externalPlaylistToOpen = pendingPlaylistToOpen,
                            onConsumedExternalPlaylist = { pendingPlaylistToOpen = null },
                            onOpenVideo = { video, queue -> playerController.openVideo(video, queue) },
                            onOpenAccountSettings = { showAccountSettingsSheet = true }
                        )
                    }
                }
            }
        }
    }

    if (showAccountSettingsSheet) {
        AccountAndSettingsSheet(
            onDismiss = { showAccountSettingsSheet = false },
            onCredentialsUpdated = {}
        )
    }
}
