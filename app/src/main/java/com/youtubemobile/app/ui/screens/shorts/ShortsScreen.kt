package com.youtubemobile.app.ui.screens.shorts

import android.content.Intent
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.PauseCircleFilled
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbDownOffAlt
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.youtubemobile.app.R
import com.youtubemobile.app.data.local.AppPreferencesDataStore
import com.youtubemobile.app.domain.model.CommentThreadItem
import com.youtubemobile.app.domain.model.PlaybackSourceType
import com.youtubemobile.app.domain.model.VideoItem
import com.youtubemobile.app.domain.model.VideoRating
import com.youtubemobile.app.domain.repository.YouTubeRepository
import com.youtubemobile.app.domain.util.FormatUtils
import com.youtubemobile.app.player.YouTubeIFrameCommandHandle
import com.youtubemobile.app.player.YouTubeIFramePlayerBox
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ShortsUiState(
    val isLoading: Boolean = true,
    val shorts: List<VideoItem> = emptyList(),
    val nextPageToken: String? = null,
    val likedIds: Set<String> = emptySet(),
    val dislikedIds: Set<String> = emptySet(),
    val isMuted: Boolean = false,
    val commentsForVideo: List<CommentThreadItem> = emptyList(),
    val isLoadingComments: Boolean = false
)

@HiltViewModel
class ShortsViewModel @Inject constructor(
    private val repository: YouTubeRepository,
    private val preferences: AppPreferencesDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(ShortsUiState())
    val uiState: StateFlow<ShortsUiState> = _uiState.asStateFlow()

    init {
        loadShorts()
    }

    fun loadShorts() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val region = preferences.settingsFlow.first().regionCode
            repository.getShortsFeed(region).onSuccess { paged ->
                _uiState.update {
                    it.copy(isLoading = false, shorts = paged.items, nextPageToken = paged.nextPageToken)
                }
            }.onFailure {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    fun loadMoreIfNeeded(currentIndex: Int) {
        val snap = _uiState.value
        val token = snap.nextPageToken ?: return
        if (currentIndex < snap.shorts.size - 2) return
        viewModelScope.launch {
            val region = preferences.settingsFlow.first().regionCode
            repository.getShortsFeed(region, token).onSuccess { paged ->
                _uiState.update { prev ->
                    val seen = prev.shorts.mapTo(HashSet()) { it.id }
                    prev.copy(
                        shorts = prev.shorts + paged.items.filterNot { it.id in seen },
                        nextPageToken = paged.nextPageToken
                    )
                }
            }
        }
    }

    fun toggleMute() {
        _uiState.update { it.copy(isMuted = !it.isMuted) }
    }

    fun toggleLike(video: VideoItem, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            val alreadyLiked = video.id in _uiState.value.likedIds
            val target = if (alreadyLiked) VideoRating.NONE else VideoRating.LIKE
            repository.rateVideo(video.id, target).onSuccess {
                _uiState.update { st ->
                    st.copy(
                        likedIds = if (alreadyLiked) st.likedIds - video.id else st.likedIds + video.id,
                        dislikedIds = st.dislikedIds - video.id
                    )
                }
            }.onFailure { e ->
                onMessage(e.localizedMessage ?: "Cần đăng nhập Google OAuth để Thích video.")
            }
        }
    }

    fun toggleDislike(video: VideoItem, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            val alreadyDisliked = video.id in _uiState.value.dislikedIds
            val target = if (alreadyDisliked) VideoRating.NONE else VideoRating.DISLIKE
            repository.rateVideo(video.id, target).onSuccess {
                _uiState.update { st ->
                    st.copy(
                        dislikedIds = if (alreadyDisliked) st.dislikedIds - video.id else st.dislikedIds + video.id,
                        likedIds = st.likedIds - video.id
                    )
                }
            }.onFailure { e ->
                onMessage(e.localizedMessage ?: "Cần đăng nhập Google OAuth để đánh giá.")
            }
        }
    }

    fun loadComments(videoId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingComments = true, commentsForVideo = emptyList()) }
            repository.getComments(videoId, sortByNewest = false).onSuccess { paged ->
                _uiState.update { it.copy(isLoadingComments = false, commentsForVideo = paged.items) }
            }.onFailure {
                _uiState.update { it.copy(isLoadingComments = false) }
            }
        }
    }

    fun postComment(videoId: String, text: String, onMessage: (String) -> Unit) {
        if (text.isBlank()) return
        viewModelScope.launch {
            repository.postComment(videoId, text).onSuccess { created ->
                _uiState.update { it.copy(commentsForVideo = listOf(created) + it.commentsForVideo) }
            }.onFailure { e ->
                onMessage(e.localizedMessage ?: "Không thể gửi bình luận.")
            }
        }
    }
}

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortsScreen(
    onOpenChannel: (String) -> Unit,
    viewModel: ShortsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    var activeCommentsVideo by remember { mutableStateOf<VideoItem?>(null) }
    var commentDraft by remember { mutableStateOf("") }

    if (state.isLoading && state.shorts.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        return
    }

    val pagerState = rememberPagerState(pageCount = { state.shorts.size })

    LaunchedEffect(pagerState.settledPage) {
        viewModel.loadMoreIfNeeded(pagerState.settledPage)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { pageIndex ->
            val shortVideo = state.shorts[pageIndex]
            val isActivePage = pagerState.settledPage == pageIndex

            ShortVerticalPage(
                video = shortVideo,
                isActive = isActivePage,
                isMuted = state.isMuted,
                isLiked = shortVideo.id in state.likedIds,
                isDisliked = shortVideo.id in state.dislikedIds,
                onToggleMute = viewModel::toggleMute,
                onLike = {
                    viewModel.toggleLike(shortVideo) { msg ->
                        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                },
                onDislike = {
                    viewModel.toggleDislike(shortVideo) { msg ->
                        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                    }
                },
                onOpenComments = {
                    activeCommentsVideo = shortVideo
                    viewModel.loadComments(shortVideo.id)
                },
                onShare = {
                    val shareUrl = shortVideo.directStreamUrl ?: "https://www.youtube.com/shorts/${shortVideo.id}"
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "${shortVideo.title}\n$shareUrl")
                    }
                    context.startActivity(Intent.createChooser(sendIntent, shortVideo.title))
                },
                onChannelClick = { if (shortVideo.channelId.isNotBlank()) onOpenChannel(shortVideo.channelId) }
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
        )
    }

    activeCommentsVideo?.let { targetVideo ->
        ModalBottomSheet(onDismissRequest = { activeCommentsVideo = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = stringResource(R.string.comments_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = commentDraft,
                        onValueChange = { commentDraft = it },
                        placeholder = { Text(stringResource(R.string.comments_add_hint)) },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    IconButton(
                        onClick = {
                            val txt = commentDraft
                            commentDraft = ""
                            viewModel.postComment(targetVideo.id, txt) { msg ->
                                coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
                            }
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.comments_send))
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (state.isLoadingComments) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(state.commentsForVideo, key = { it.id }) { thread ->
                            Column {
                                Text(
                                    text = thread.topLevelComment.authorName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = thread.topLevelComment.textDisplay,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun ShortVerticalPage(
    video: VideoItem,
    isActive: Boolean,
    isMuted: Boolean,
    isLiked: Boolean,
    isDisliked: Boolean,
    onToggleMute: () -> Unit,
    onLike: () -> Unit,
    onDislike: () -> Unit,
    onOpenComments: () -> Unit,
    onShare: () -> Unit,
    onChannelClick: () -> Unit
) {
    val context = LocalContext.current
    var isPausedByTap by remember(video.id, isActive) { mutableStateOf(false) }
    val ytHandle = remember(video.id) { YouTubeIFrameCommandHandle() }

    Box(modifier = Modifier.fillMaxSize()) {
        if (isActive) {
            if (video.sourceType == PlaybackSourceType.DIRECT_MEDIA3 && !video.directStreamUrl.isNullOrBlank()) {
                val shortExo = remember(video.id) {
                    ExoPlayer.Builder(context).build().apply {
                        repeatMode = Player.REPEAT_MODE_ONE
                        setMediaItem(MediaItem.fromUri(video.directStreamUrl))
                        prepare()
                        playWhenReady = true
                    }
                }
                LaunchedEffect(isPausedByTap) {
                    if (isPausedByTap) shortExo.pause() else shortExo.play()
                }
                LaunchedEffect(isMuted) {
                    shortExo.volume = if (isMuted) 0f else 1f
                }
                DisposableEffect(video.id) {
                    onDispose { shortExo.release() }
                }

                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            player = shortExo
                        }
                    }
                )
            } else {
                LaunchedEffect(isPausedByTap) {
                    if (isPausedByTap) ytHandle.pause() else ytHandle.play()
                }
                LaunchedEffect(isMuted) {
                    ytHandle.setMuted(isMuted)
                }
                YouTubeIFramePlayerBox(
                    videoId = video.id,
                    startPositionMs = 0L,
                    commandHandle = ytHandle,
                    onReady = { ytHandle.setMuted(isMuted) },
                    onStateChange = { st -> if (st == 0) ytHandle.seekToMs(0L) },
                    onTimeUpdate = { _, _ -> },
                    onError = {},
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Tap anywhere to pause / resume for Media3 direct shorts (keep YouTube IFrame directly tappable)
        if (video.sourceType == PlaybackSourceType.DIRECT_MEDIA3) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(video.id) {
                        detectTapGestures(onTap = { isPausedByTap = !isPausedByTap })
                    }
            )
        }

        if (isPausedByTap) {
            Icon(
                imageVector = Icons.Default.PauseCircleFilled,
                contentDescription = "Paused",
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier
                    .size(72.dp)
                    .align(Alignment.Center)
            )
        }

        // Bottom Scrim
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f)))
                )
        )

        // Top Right Volume Mute Toggle
        IconButton(
            onClick = onToggleMute,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(14.dp)
                .size(48.dp)
                .background(Color.Black.copy(alpha = 0.45f), CircleShape)
        ) {
            Icon(
                imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = "Toggle Shorts volume",
                tint = Color.White
            )
        }

        // Right Action Rail (Like, Dislike, Comment, Share)
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 10.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ShortRailAction(
                icon = if (isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                tint = if (isLiked) MaterialTheme.colorScheme.primary else Color.White,
                label = FormatUtils.formatCompactCount(video.likeCount + if (isLiked) 1 else 0),
                contentDesc = stringResource(R.string.video_like),
                onClick = onLike
            )
            ShortRailAction(
                icon = Icons.Default.ThumbDownOffAlt,
                tint = if (isDisliked) MaterialTheme.colorScheme.primary else Color.White,
                label = stringResource(R.string.video_dislike),
                contentDesc = stringResource(R.string.video_dislike),
                onClick = onDislike
            )
            ShortRailAction(
                icon = Icons.AutoMirrored.Filled.Comment,
                tint = Color.White,
                label = FormatUtils.formatCompactCount(video.commentCount),
                contentDesc = stringResource(R.string.comments_title),
                onClick = onOpenComments
            )
            ShortRailAction(
                icon = Icons.Default.Share,
                tint = Color.White,
                label = stringResource(R.string.action_share),
                contentDesc = stringResource(R.string.action_share),
                onClick = onShare
            )
        }

        // Bottom Left Uploader & Title Overlay
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.78f)
                .padding(start = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                onClick = onChannelClick,
                color = Color.White.copy(alpha = 0.16f),
                shape = CircleShape
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = video.channelTitle.take(1).uppercase(),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "@${video.channelTitle}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Text(
                text = video.title,
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ShortRailAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    label: String,
    contentDesc: String,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(
            onClick = onClick,
            modifier = Modifier
                .size(48.dp)
                .background(Color.Black.copy(alpha = 0.42f), CircleShape)
        ) {
            Icon(imageVector = icon, contentDescription = contentDesc, tint = tint)
        }
        Spacer(Modifier.height(2.dp))
        Text(text = label, color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}
