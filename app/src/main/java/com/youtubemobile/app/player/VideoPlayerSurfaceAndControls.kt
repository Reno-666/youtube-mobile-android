package com.youtubemobile.app.player

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.youtubemobile.app.R
import com.youtubemobile.app.domain.model.PlaybackSourceType
import com.youtubemobile.app.domain.util.FormatUtils
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DualEngineVideoStage(
    playerState: PlayerUiState,
    controller: UnifiedPlayerController,
    onEnterPip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val video = playerState.currentVideo ?: return
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    var controlsVisible by remember { mutableStateOf(true) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var seekFeedbackText by remember { mutableStateOf<String?>(null) }
    var gestureHudLabel by remember { mutableStateOf<String?>(null) }
    var gestureHudPercent by remember { mutableFloatStateOf(0f) }
    var isBrightnessHud by remember { mutableStateOf(false) }

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableFloatStateOf(0f) }

    // Auto-hide overlay controls after 3.5s while playing
    LaunchedEffect(controlsVisible, playerState.isPlaying, isScrubbing, showSettingsSheet) {
        if (controlsVisible && playerState.isPlaying && !isScrubbing && !showSettingsSheet && !playerState.isControlsLocked) {
            delay(3500L)
            controlsVisible = false
        }
    }

    LaunchedEffect(seekFeedbackText) {
        if (seekFeedbackText != null) {
            delay(750L)
            seekFeedbackText = null
        }
    }

    LaunchedEffect(gestureHudLabel) {
        if (gestureHudLabel != null) {
            delay(900L)
            gestureHudLabel = null
        }
    }

    val isDirectMedia3 = video.sourceType == PlaybackSourceType.DIRECT_MEDIA3

    Column(
        modifier = if (playerState.isFullscreen || playerState.isInPipMode) {
            modifier.fillMaxSize().background(Color.Black)
        } else {
            modifier.fillMaxWidth().background(Color.Black)
        }
    ) {
        val stageModifier = if (playerState.isFullscreen || playerState.isInPipMode) {
            Modifier.fillMaxWidth().weight(1f).background(Color.Black)
        } else {
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)
        }

        Box(modifier = stageModifier) {
            // 1. Underlying Video Surface (Media3 ExoPlayer OR Official YouTube IFrame API)
            if (isDirectMedia3) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            keepScreenOn = true
                            player = controller.media3Manager.exoPlayer
                        }
                    },
                    update = { view ->
                        if (view.player !== controller.media3Manager.exoPlayer) {
                            view.player = controller.media3Manager.exoPlayer
                        }
                    }
                )
            } else {
                // YouTube IFrame remains unobstructed so tapping/controls & Google Required Minimum Functionality work cleanly
                YouTubeIFramePlayerBox(
                    videoId = video.id,
                    startPositionMs = video.resumePositionMs,
                    commandHandle = controller.iframeHandle,
                    onReady = {
                        controller.iframeHandle.setPlaybackRate(playerState.playbackSpeed)
                    },
                    onStateChange = controller::onYouTubeIFrameStateChange,
                    onTimeUpdate = controller::onYouTubeIFrameTime,
                    onError = controller::onYouTubeIFrameError,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // 2. Gesture Layer for Media3 ExoPlayer: Single-tap toggle, Double-tap +-10s seek, Left-swipe Brightness, Right-swipe Volume
            if (isDirectMedia3 && !playerState.isInPipMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(playerState.isControlsLocked) {
                            detectTapGestures(
                                onTap = { controlsVisible = !controlsVisible },
                                onDoubleTap = { offset ->
                                    if (playerState.isControlsLocked) return@detectTapGestures
                                    val width = size.width.toFloat().coerceAtLeast(1f)
                                    when {
                                        offset.x < width * 0.38f -> {
                                            controller.seekByDelta(-10_000L)
                                            seekFeedbackText = "-10s"
                                        }
                                        offset.x > width * 0.62f -> {
                                            controller.seekByDelta(10_000L)
                                            seekFeedbackText = "+10s"
                                        }
                                        else -> controller.togglePlayPause()
                                    }
                                }
                            )
                        }
                        .pointerInput(playerState.isControlsLocked) {
                            var startX = 0f
                            var accumBrightness = -1f
                            var accumVolumeFloat = -1f
                            detectVerticalDragGestures(
                                onDragStart = { offset ->
                                    startX = offset.x
                                    val winBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
                                    accumBrightness = if (winBrightness in 0f..1f) winBrightness else 0.5f
                                    val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                    accumVolumeFloat = curVol.toFloat() / maxVol.toFloat()
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    if (playerState.isControlsLocked) return@detectVerticalDragGestures
                                    change.consume()
                                    val height = size.height.toFloat().coerceAtLeast(1f)
                                    val deltaFraction = (-dragAmount / (height * 0.75f))
                                    val isLeftSide = startX < (size.width * 0.5f)

                                    if (isLeftSide && activity != null) {
                                        accumBrightness = (accumBrightness + deltaFraction).coerceIn(0.03f, 1.0f)
                                        val lp = activity.window.attributes
                                        lp.screenBrightness = accumBrightness
                                        activity.window.attributes = lp
                                        isBrightnessHud = true
                                        gestureHudPercent = accumBrightness
                                        gestureHudLabel = "${(accumBrightness * 100).toInt()}%"
                                    } else {
                                        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                        accumVolumeFloat = (accumVolumeFloat + deltaFraction).coerceIn(0f, 1f)
                                        val targetVol = (accumVolumeFloat * maxVol).toInt().coerceIn(0, maxVol)
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                        isBrightnessHud = false
                                        gestureHudPercent = accumVolumeFloat
                                        gestureHudLabel = "${(accumVolumeFloat * 100).toInt()}%"
                                    }
                                }
                            )
                        }
                )
            }

            // 3. Buffering Spinner (Media3 only; YouTube IFrame shows its own spinner without obscuring controls)
            if (isDirectMedia3 && playerState.isBuffering && playerState.playerErrorMessage == null) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = MaterialTheme.colorScheme.primary
                )
            }

        // 4. Error Banner with immediate Retry
        playerState.playerErrorMessage?.let { errMsg ->
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(16.dp),
                shape = RoundedCornerShape(14.dp),
                color = Color.Black.copy(alpha = 0.85f)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = errMsg,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(8.dp))
                    AssistChip(
                        onClick = controller::retryPlayback,
                        label = { Text(stringResource(R.string.action_retry), color = Color.White) },
                        leadingIcon = {
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White)
                        }
                    )
                }
            }
        }

        // 5. Double-Tap +-10s Seek Pill Feedback
        androidx.compose.animation.AnimatedVisibility(
            visible = seekFeedbackText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color.Black.copy(alpha = 0.72f)
            ) {
                Text(
                    text = seekFeedbackText.orEmpty(),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }

        // 6. Brightness / Volume Swipe HUD
        androidx.compose.animation.AnimatedVisibility(
            visible = gestureHudLabel != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 20.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color.Black.copy(alpha = 0.78f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (isBrightnessHud) Icons.Default.BrightnessMedium else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                    LinearProgressIndicator(
                        progress = { gestureHudPercent },
                        modifier = Modifier
                            .width(96.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.25f)
                    )
                    Text(
                        text = gestureHudLabel.orEmpty(),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        // 7. Locked Screen Pill (prevents accidental touch while watching)
        if (!playerState.isInPipMode && playerState.isControlsLocked) {
            androidx.compose.animation.AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp)
            ) {
                Surface(
                    onClick = controller::toggleControlsLock,
                    shape = RoundedCornerShape(28.dp),
                    color = Color.Black.copy(alpha = 0.8f)
                ) {
                    Row(
                        modifier = Modifier
                            .height(48.dp)
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.LockOpen, contentDescription = null, tint = Color.White)
                        Text(
                            text = stringResource(R.string.player_unlock_screen),
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }

        // 8. Full Native Transport & Cutout-Safe Overlay Controls (Media3 ExoPlayer)
        if (isDirectMedia3 && !playerState.isInPipMode && !playerState.isControlsLocked) {
            androidx.compose.animation.AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                val cutoutPadding = if (playerState.isFullscreen) {
                    Modifier.windowInsetsPadding(WindowInsets.displayCutout)
                } else {
                    Modifier
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.65f),
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.72f)
                                )
                            )
                        )
                        .then(cutoutPadding)
                ) {
                    // Top Row: Minimize, Engine Badge, Lock, CC, PiP, Settings
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                if (playerState.isFullscreen) controller.setFullscreen(false)
                                else controller.setMinimized(true)
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Default.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.action_close),
                                tint = Color.White
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color.White.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "Media3 • ${playerState.selectedQuality.label}",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }

                        Spacer(Modifier.weight(1f))

                        IconButton(
                            onClick = controller::toggleControlsLock,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Default.Lock,
                                contentDescription = stringResource(R.string.player_lock_screen),
                                tint = Color.White
                            )
                        }

                        IconButton(
                            onClick = onEnterPip,
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Default.PictureInPictureAlt,
                                contentDescription = stringResource(R.string.player_pip),
                                tint = Color.White
                            )
                        }

                        IconButton(
                            onClick = { showSettingsSheet = true },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Default.Settings,
                                contentDescription = stringResource(R.string.action_settings),
                                tint = Color.White
                            )
                        }
                    }

                    // Center Row: -10s, Play/Pause, +10s
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(28.dp)
                    ) {
                        IconButton(
                            onClick = {
                                controller.seekByDelta(-10_000L)
                                seekFeedbackText = "-10s"
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                        ) {
                            Icon(
                                Icons.Default.Replay10,
                                contentDescription = "Rewind 10 seconds",
                                tint = Color.White,
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        IconButton(
                            onClick = controller::togglePlayPause,
                            modifier = Modifier
                                .size(58.dp)
                                .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                        ) {
                            Icon(
                                imageVector = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                controller.seekByDelta(10_000L)
                                seekFeedbackText = "+10s"
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .background(Color.Black.copy(alpha = 0.45f), CircleShape)
                        ) {
                            Icon(
                                Icons.Default.Forward10,
                                contentDescription = "Forward 10 seconds",
                                tint = Color.White,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }

                    // Bottom Row: Timestamp, Scrubbable Timeline, Fullscreen Toggle
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        val totalMs = playerState.durationMs.coerceAtLeast(1L)
                        val displayedPos = if (isScrubbing) scrubPositionMs.toLong() else playerState.positionMs

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${FormatUtils.formatPositionMs(displayedPos)} / ${FormatUtils.formatPositionMs(playerState.durationMs)}",
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium
                            )
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = { controller.setFullscreen(!playerState.isFullscreen) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (playerState.isFullscreen) {
                                        Icons.Default.FullscreenExit
                                    } else {
                                        Icons.Default.Fullscreen
                                    },
                                    contentDescription = stringResource(R.string.player_fullscreen),
                                    tint = Color.White
                                )
                            }
                        }

                        Slider(
                            value = if (isScrubbing) scrubPositionMs else playerState.positionMs.toFloat(),
                            onValueChange = {
                                isScrubbing = true
                                scrubPositionMs = it
                            },
                            onValueChangeFinished = {
                                controller.seekTo(scrubPositionMs.toLong())
                                isScrubbing = false
                            },
                            valueRange = 0f..totalMs.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                        )
                    }
                }
            }
        }
        } // End Box(stageModifier)

        // Non-obscuring native quick-control toolbar directly beneath Official YouTube IFrame Player
        if (!isDirectMedia3 && !playerState.isInPipMode) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            if (playerState.isFullscreen) controller.setFullscreen(false)
                            else controller.setMinimized(true)
                        },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.action_close))
                    }
                    IconButton(
                        onClick = { controller.seekByDelta(-10_000L) },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Default.Replay10, contentDescription = "Rewind 10s")
                    }
                    IconButton(
                        onClick = controller::togglePlayPause,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (playerState.isPlaying) "Pause" else "Play"
                        )
                    }
                    IconButton(
                        onClick = { controller.seekByDelta(10_000L) },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Default.Forward10, contentDescription = "Forward 10s")
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "${playerState.playbackSpeed}x",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    IconButton(
                        onClick = { showSettingsSheet = true },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.action_settings))
                    }
                    IconButton(
                        onClick = onEnterPip,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Default.PictureInPictureAlt, contentDescription = stringResource(R.string.player_pip))
                    }
                    IconButton(
                        onClick = { controller.setFullscreen(!playerState.isFullscreen) },
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = if (playerState.isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            contentDescription = stringResource(R.string.player_fullscreen)
                        )
                    }
                }
            }
        }
    } // End Column

    // 9. Player Settings Bottom Sheet: Quality (144p-2160p + Auto), Speed (0.25x-2x), Subtitles, Audio Track
    if (showSettingsSheet) {
        ModalBottomSheet(onDismissRequest = { showSettingsSheet = false }) {
            PlayerSettingsSheetContent(
                state = playerState,
                onSelectQuality = { controller.selectQuality(it) },
                onSelectSpeed = { controller.setPlaybackSpeed(it) },
                onSelectSubtitle = { controller.selectSubtitle(it) },
                onSelectAudio = { controller.selectAudioTrack(it) },
                onDismiss = { showSettingsSheet = false }
            )
        }
    }
}

@Composable
private fun PlayerSettingsSheetContent(
    state: PlayerUiState,
    onSelectQuality: (VideoQualityOption) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectSubtitle: (MediaTrackOption) -> Unit,
    onSelectAudio: (MediaTrackOption) -> Unit,
    onDismiss: () -> Unit
) {
    val speeds = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Video Resolution Section (Auto + 144p..2160p)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.HighQuality, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                text = stringResource(R.string.player_quality),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        FlowWrapChips(
            items = state.availableQualities,
            isSelected = { it.id == state.selectedQuality.id || it.height == state.selectedQuality.height },
            label = { it.label },
            onSelect = onSelectQuality
        )

        HorizontalDivider()

        // Playback Speed Section (0.25x .. 2.0x)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                text = stringResource(R.string.player_speed),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        FlowWrapChips(
            items = speeds,
            isSelected = { it == state.playbackSpeed },
            label = { if (it == 1.0f) "1x (Chuẩn)" else "${it}x" },
            onSelect = onSelectSpeed
        )

        HorizontalDivider()

        // Subtitles / CC Section
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Default.ClosedCaption, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
                text = stringResource(R.string.player_subtitles),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        FlowWrapChips(
            items = state.availableSubtitles,
            isSelected = { it.id == state.selectedSubtitle.id },
            label = { it.label },
            onSelect = onSelectSubtitle
        )

        // Audio Track Section (for Media3 streams with multiple audio tracks)
        if (state.currentVideo?.sourceType == PlaybackSourceType.DIRECT_MEDIA3) {
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = stringResource(R.string.player_audio_track),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            FlowWrapChips(
                items = state.availableAudioTracks,
                isSelected = { it.id == state.selectedAudioTrack.id },
                label = { it.label },
                onSelect = onSelectAudio
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_close))
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun <T> FlowWrapChips(
    items: List<T>,
    isSelected: (T) -> Boolean,
    label: (T) -> String,
    onSelect: (T) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.chunked(3).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowItems.forEach { item ->
                    FilterChip(
                        selected = isSelected(item),
                        onClick = { onSelect(item) },
                        label = { Text(label(item), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
        }
    }
}

/**
 * Docked Mini Player displayed above Bottom Navigation when the user minimizes a playing video
 * to browse Home, Subscriptions, Search, or Library.
 */
@Composable
fun DockedMiniPlayerBar(
    playerState: PlayerUiState,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val video = playerState.currentVideo ?: return
    val progress = if (playerState.durationMs > 0L) {
        (playerState.positionMs.toFloat() / playerState.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = "Mini video player: ${video.title}" }
            .clickable(onClick = onExpand),
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = video.thumbnailUrl.ifBlank { video.highResThumbnailUrl },
                    contentDescription = video.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(96.dp)
                        .fillMaxHeight()
                        .padding(vertical = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black)
                )

                Spacer(Modifier.width(10.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = video.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = video.channelTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (playerState.isPlaying) "Pause" else "Play"
                    )
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close)
                    )
                }
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}
