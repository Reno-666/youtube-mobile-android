package com.youtubemobile.app.player

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import com.youtubemobile.app.data.local.AppPreferencesDataStore
import com.youtubemobile.app.domain.model.PlaybackSourceType
import com.youtubemobile.app.domain.model.VideoItem
import com.youtubemobile.app.domain.repository.YouTubeRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

data class PlayerUiState(
    val currentVideo: VideoItem? = null,
    val queue: List<VideoItem> = emptyList(),
    val isMinimized: Boolean = false,
    val isFullscreen: Boolean = false,
    val isControlsLocked: Boolean = false,
    val isInPipMode: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val availableQualities: List<VideoQualityOption> = listOf(
        VideoQualityOption("auto", "Auto (Adaptive)", 0),
        VideoQualityOption("cap_2160", "2160p 4K", 2160),
        VideoQualityOption("cap_1440", "1440p QHD", 1440),
        VideoQualityOption("cap_1080", "1080p FHD", 1080),
        VideoQualityOption("cap_720", "720p HD", 720),
        VideoQualityOption("cap_480", "480p", 480),
        VideoQualityOption("cap_360", "360p", 360),
        VideoQualityOption("cap_240", "240p", 240),
        VideoQualityOption("cap_144", "144p", 144)
    ),
    val selectedQuality: VideoQualityOption = VideoQualityOption("auto", "Auto (Adaptive)", 0),
    val availableSubtitles: List<MediaTrackOption> = listOf(
        MediaTrackOption("off", "Tắt phụ đề (Off)", null),
        MediaTrackOption("yt_vi", "Tiếng Việt (CC)", "vi"),
        MediaTrackOption("yt_en", "English (CC)", "en")
    ),
    val selectedSubtitle: MediaTrackOption = MediaTrackOption("off", "Tắt phụ đề (Off)", null),
    val availableAudioTracks: List<MediaTrackOption> = listOf(
        MediaTrackOption("aud_default", "Mặc định (Original Audio)", null)
    ),
    val selectedAudioTrack: MediaTrackOption = MediaTrackOption("aud_default", "Mặc định (Original Audio)", null),
    val playerErrorMessage: String? = null
)

@Singleton
class UnifiedPlayerController @Inject constructor(
    @ApplicationContext private val appContext: Context,
    val media3Manager: Media3PlayerManager,
    private val repository: YouTubeRepository,
    private val preferences: AppPreferencesDataStore
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var progressPollingJob: Job? = null
    private var lastPersistedSecond: Long = -1L

    val iframeHandle = YouTubeIFrameCommandHandle()

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    init {
        media3Manager.exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isMedia3Active()) {
                    _state.update { it.copy(isPlaying = isPlaying) }
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (!isMedia3Active()) return
                _state.update {
                    it.copy(
                        isBuffering = playbackState == Player.STATE_BUFFERING,
                        durationMs = media3Manager.exoPlayer.duration.coerceAtLeast(0L)
                    )
                }
                if (playbackState == Player.STATE_ENDED) {
                    onPlaybackEnded()
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (!isMedia3Active()) return
                val qualities = media3Manager.inspectVideoQualities(tracks)
                val subs = media3Manager.inspectSubtitleTracks(tracks)
                val audios = media3Manager.inspectAudioTracks(tracks)
                _state.update { current ->
                    current.copy(
                        availableQualities = qualities,
                        availableSubtitles = subs,
                        availableAudioTracks = audios
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!isMedia3Active()) return
                _state.update {
                    it.copy(
                        isBuffering = false,
                        playerErrorMessage = "Lỗi phát luồng Media3 (${error.errorCodeName}): đang chờ mạng phục hồi hoặc bấm Thử lại."
                    )
                }
            }
        })
    }

    private fun isMedia3Active(): Boolean =
        _state.value.currentVideo?.sourceType == PlaybackSourceType.DIRECT_MEDIA3

    fun openVideo(video: VideoItem, queue: List<VideoItem> = emptyList()) {
        scope.launch {
            val savedResume = if (video.resumePositionMs > 0L) {
                video.resumePositionMs
            } else {
                repository.getSavedResumePosition(video.id)
            }
            val safeStartMs = if (video.durationSeconds > 15 && savedResume > (video.durationSeconds * 1000L - 8000L)) {
                0L
            } else {
                savedResume
            }

            // Stop previous engine cleanly
            if (video.sourceType == PlaybackSourceType.DIRECT_MEDIA3) {
                iframeHandle.pause()
                startBackgroundMediaServiceIfEnabled()
                media3Manager.loadDirectVideo(video, startPositionMs = safeStartMs, autoPlay = true)
                media3Manager.exoPlayer.setPlaybackSpeed(_state.value.playbackSpeed)
            } else {
                media3Manager.exoPlayer.pause()
                media3Manager.exoPlayer.clearMediaItems()
            }

            val defaultSubs = if (video.sourceType == PlaybackSourceType.YOUTUBE_IFRAME) {
                listOf(
                    MediaTrackOption("off", "Tắt phụ đề (Off)", null),
                    MediaTrackOption("yt_vi", "Tiếng Việt (CC)", "vi"),
                    MediaTrackOption("yt_en", "English (CC)", "en"),
                    MediaTrackOption("yt_ja", "日本語 (CC)", "ja"),
                    MediaTrackOption("yt_ko", "한국어 (CC)", "ko")
                )
            } else {
                media3Manager.inspectSubtitleTracks(media3Manager.exoPlayer.currentTracks)
            }

            _state.update {
                it.copy(
                    currentVideo = video.copy(resumePositionMs = safeStartMs),
                    queue = queue.ifEmpty { it.queue },
                    isMinimized = false,
                    isControlsLocked = false,
                    isBuffering = true,
                    isPlaying = true,
                    positionMs = safeStartMs,
                    durationMs = video.durationSeconds * 1000L,
                    availableSubtitles = defaultSubs,
                    playerErrorMessage = null
                )
            }

            repository.recordPlaybackProgress(video, safeStartMs)
            startProgressTicker()
        }
    }

    private fun startBackgroundMediaServiceIfEnabled() {
        scope.launch {
            val settings = preferences.settingsFlow.first()
            if (settings.backgroundPlayForOpenStreams) {
                runCatching {
                    ContextCompat.startForegroundService(
                        appContext,
                        Intent(appContext, PlaybackService::class.java)
                    )
                }
            }
        }
    }

    private fun startProgressTicker() {
        progressPollingJob?.cancel()
        progressPollingJob = scope.launch {
            while (isActive) {
                val activeVideo = _state.value.currentVideo ?: break
                if (activeVideo.sourceType == PlaybackSourceType.DIRECT_MEDIA3) {
                    val pos = media3Manager.exoPlayer.currentPosition.coerceAtLeast(0L)
                    val dur = media3Manager.exoPlayer.duration.coerceAtLeast(0L)
                    val buf = media3Manager.exoPlayer.bufferedPosition.coerceAtLeast(0L)
                    _state.update {
                        it.copy(positionMs = pos, durationMs = if (dur > 0) dur else it.durationMs, bufferedMs = buf)
                    }
                    persistProgressPeriodically(activeVideo, pos)
                }
                delay(500L)
            }
        }
    }

    private fun persistProgressPeriodically(video: VideoItem, positionMs: Long) {
        val currentSec = positionMs / 1000L
        if (currentSec > 0 && currentSec % 4L == 0L && currentSec != lastPersistedSecond) {
            lastPersistedSecond = currentSec
            scope.launch(Dispatchers.IO) {
                repository.recordPlaybackProgress(video, positionMs)
            }
        }
    }

    fun togglePlayPause() {
        val video = _state.value.currentVideo ?: return
        val nextPlay = !_state.value.isPlaying
        if (video.sourceType == PlaybackSourceType.DIRECT_MEDIA3) {
            if (nextPlay) media3Manager.exoPlayer.play() else media3Manager.exoPlayer.pause()
        } else {
            if (nextPlay) iframeHandle.play() else iframeHandle.pause()
            _state.update { it.copy(isPlaying = nextPlay) }
        }
    }

    fun pause() {
        val video = _state.value.currentVideo ?: return
        if (video.sourceType == PlaybackSourceType.DIRECT_MEDIA3) {
            media3Manager.exoPlayer.pause()
        } else {
            iframeHandle.pause()
            _state.update { it.copy(isPlaying = false) }
        }
    }

    fun seekTo(positionMs: Long) {
        val video = _state.value.currentVideo ?: return
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(positionMs))
        if (video.sourceType == PlaybackSourceType.DIRECT_MEDIA3) {
            media3Manager.exoPlayer.seekTo(clamped)
        } else {
            iframeHandle.seekToMs(clamped)
        }
        _state.update { it.copy(positionMs = clamped) }
    }

    fun seekByDelta(deltaMs: Long) {
        seekTo((_state.value.positionMs + deltaMs).coerceAtLeast(0L))
    }

    fun setPlaybackSpeed(speed: Float) {
        val safeSpeed = speed.coerceIn(0.25f, 2.0f)
        media3Manager.exoPlayer.setPlaybackSpeed(safeSpeed)
        iframeHandle.setPlaybackRate(safeSpeed)
        _state.update { it.copy(playbackSpeed = safeSpeed) }
    }

    fun selectQuality(option: VideoQualityOption) {
        if (isMedia3Active()) {
            media3Manager.applyVideoQuality(option)
        } else {
            iframeHandle.setQualityHint(option.height)
        }
        _state.update { it.copy(selectedQuality = option) }
    }

    fun selectSubtitle(option: MediaTrackOption) {
        if (isMedia3Active()) {
            media3Manager.applySubtitleTrack(option)
        } else {
            if (option.id == "off") {
                iframeHandle.setCaptionsEnabled(false)
            } else {
                iframeHandle.setCaptionsEnabled(true, option.language ?: "vi")
            }
        }
        _state.update { it.copy(selectedSubtitle = option) }
    }

    fun selectAudioTrack(option: MediaTrackOption) {
        if (isMedia3Active()) {
            media3Manager.applyAudioTrack(option)
        }
        _state.update { it.copy(selectedAudioTrack = option) }
    }

    fun setMinimized(minimized: Boolean) {
        _state.update {
            it.copy(
                isMinimized = minimized,
                isFullscreen = if (minimized) false else it.isFullscreen
            )
        }
    }

    fun setFullscreen(fullscreen: Boolean) {
        _state.update {
            it.copy(
                isFullscreen = fullscreen,
                isMinimized = if (fullscreen) false else it.isMinimized
            )
        }
    }

    fun toggleControlsLock() {
        _state.update { it.copy(isControlsLocked = !it.isControlsLocked) }
    }

    fun setInPipMode(inPip: Boolean) {
        _state.update { it.copy(isInPipMode = inPip) }
    }

    fun updateQueue(newQueue: List<VideoItem>) {
        _state.update { it.copy(queue = newQueue) }
    }

    fun closePlayer() {
        val current = _state.value.currentVideo
        val pos = _state.value.positionMs
        if (current != null && pos > 0L) {
            scope.launch(Dispatchers.IO) {
                repository.recordPlaybackProgress(current, pos)
            }
        }
        progressPollingJob?.cancel()
        media3Manager.exoPlayer.pause()
        media3Manager.exoPlayer.clearMediaItems()
        iframeHandle.pause()
        _state.update {
            PlayerUiState(playbackSpeed = it.playbackSpeed)
        }
    }

    fun retryPlayback() {
        val current = _state.value.currentVideo ?: return
        val pos = _state.value.positionMs
        _state.update { it.copy(playerErrorMessage = null, isBuffering = true) }
        if (current.sourceType == PlaybackSourceType.DIRECT_MEDIA3) {
            media3Manager.loadDirectVideo(current, startPositionMs = pos, autoPlay = true)
        } else {
            iframeHandle.loadVideo(current.id, (pos / 1000f).coerceAtLeast(0f))
        }
    }

    fun onYouTubeIFrameStateChange(ytState: Int) {
        if (isMedia3Active()) return
        // YT.PlayerState: -1 unstarted, 0 ended, 1 playing, 2 paused, 3 buffering, 5 cued
        when (ytState) {
            1 -> _state.update { it.copy(isPlaying = true, isBuffering = false, playerErrorMessage = null) }
            2 -> _state.update { it.copy(isPlaying = false, isBuffering = false) }
            3 -> _state.update { it.copy(isBuffering = true) }
            0 -> {
                _state.update { it.copy(isPlaying = false, isBuffering = false) }
                onPlaybackEnded()
            }
        }
    }

    fun onYouTubeIFrameTime(posMs: Long, durMs: Long) {
        if (isMedia3Active()) return
        val current = _state.value.currentVideo ?: return
        _state.update {
            it.copy(
                positionMs = posMs,
                durationMs = if (durMs > 0L) durMs else it.durationMs
            )
        }
        persistProgressPeriodically(current, posMs)
    }

    fun onYouTubeIFrameError(errorCode: Int) {
        if (isMedia3Active()) return
        val msg = when (errorCode) {
            2 -> "ID video YouTube không hợp lệ."
            5 -> "Lỗi trình phát HTML5 / kết nối mạng không ổn định."
            100 -> "Video này đã bị gỡ bỏ hoặc đặt ở chế độ riêng tư."
            101, 150 -> "Chủ sở hữu kênh đã chặn phát nhúng (Embed) cho video này theo cài đặt bản quyền YouTube."
            153 -> "Trình phát YouTube báo lỗi xác thực Referer (Mã 153). Hãy bấm Thử lại hoặc mở bằng ứng dụng YouTube."
            else -> "Lỗi phát YouTube IFrame (Mã $errorCode)."
        }
        _state.update { it.copy(isBuffering = false, isPlaying = false, playerErrorMessage = msg) }
    }

    fun onActivityBackgrounded(isEnteringPip: Boolean) {
        val current = _state.value.currentVideo ?: return
        if (isEnteringPip) return
        if (current.sourceType == PlaybackSourceType.YOUTUBE_IFRAME) {
            // Strictly honor YouTube ToS: pause YouTube embeds when screen turns off / app goes to background without PiP
            pause()
        } else {
            scope.launch {
                val bgAllowed = preferences.settingsFlow.first().backgroundPlayForOpenStreams
                if (!bgAllowed) {
                    pause()
                }
            }
        }
    }

    private fun onPlaybackEnded() {
        scope.launch {
            val autoplay = preferences.settingsFlow.first().autoplayNext
            if (!autoplay) return@launch
            val currentId = _state.value.currentVideo?.id ?: return@launch
            val queue = _state.value.queue
            val idx = queue.indexOfFirst { it.id == currentId }
            val nextVideo = if (idx >= 0 && idx + 1 < queue.size) {
                queue[idx + 1]
            } else {
                queue.firstOrNull { it.id != currentId }
            }
            if (nextVideo != null) {
                openVideo(nextVideo.copy(resumePositionMs = 0L), queue)
            }
        }
    }
}
