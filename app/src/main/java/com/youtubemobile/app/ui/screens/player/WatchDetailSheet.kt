package com.youtubemobile.app.ui.screens.player

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil.compose.AsyncImage
import com.youtubemobile.app.R
import com.youtubemobile.app.data.local.AppPreferencesDataStore
import com.youtubemobile.app.domain.model.AbuseReasonItem
import com.youtubemobile.app.domain.model.ChannelInfo
import com.youtubemobile.app.domain.model.CommentThreadItem
import com.youtubemobile.app.domain.model.PlaybackSourceType
import com.youtubemobile.app.domain.model.PlaylistInfo
import com.youtubemobile.app.domain.model.VideoItem
import com.youtubemobile.app.domain.model.VideoRating
import com.youtubemobile.app.domain.repository.YouTubeRepository
import com.youtubemobile.app.domain.util.FormatUtils
import com.youtubemobile.app.player.DualEngineVideoStage
import com.youtubemobile.app.player.PlayerUiState
import com.youtubemobile.app.player.UnifiedPlayerController
import com.youtubemobile.app.ui.components.CompactVideoRowCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class WatchDetailUiState(
    val channel: ChannelInfo? = null,
    val userRating: VideoRating = VideoRating.NONE,
    val isInWatchLater: Boolean = false,
    val relatedVideos: List<VideoItem> = emptyList(),
    val comments: List<CommentThreadItem> = emptyList(),
    val sortCommentsNewest: Boolean = false,
    val isLoadingComments: Boolean = false,
    val playlists: List<PlaylistInfo> = emptyList(),
    val abuseReasons: List<AbuseReasonItem> = emptyList(),
    val autoplayNext: Boolean = true,
    val languageTag: String = "vi"
)

@HiltViewModel
class WatchDetailViewModel @Inject constructor(
    private val repository: YouTubeRepository,
    private val preferences: AppPreferencesDataStore,
    private val playerController: UnifiedPlayerController
) : ViewModel() {

    private val _uiState = MutableStateFlow(WatchDetailUiState())
    val uiState: StateFlow<WatchDetailUiState> = _uiState.asStateFlow()
    val downloadsFlow = repository.observeOfflineDownloads()

    init {
        viewModelScope.launch {
            preferences.settingsFlow.collect { s ->
                _uiState.update { it.copy(autoplayNext = s.autoplayNext, languageTag = s.language.tag) }
            }
        }
    }

    fun loadForVideo(video: VideoItem) {
        viewModelScope.launch {
            val settings = preferences.settingsFlow.first()
            _uiState.update {
                it.copy(
                    channel = null,
                    userRating = VideoRating.NONE,
                    relatedVideos = emptyList(),
                    comments = emptyList()
                )
            }

            launch {
                repository.observeIsInWatchLater(video.id).collect { saved ->
                    _uiState.update { it.copy(isInWatchLater = saved) }
                }
            }
            launch {
                if (video.channelId.isNotBlank()) {
                    repository.getChannelDetails(video.channelId).onSuccess { ch ->
                        _uiState.update { it.copy(channel = ch) }
                    }
                }
            }
            launch {
                repository.getVideoRating(video.id).onSuccess { r ->
                    _uiState.update { it.copy(userRating = r) }
                }
            }
            launch {
                repository.getRelatedVideos(video, settings.regionCode).onSuccess { rel ->
                    _uiState.update { it.copy(relatedVideos = rel) }
                    if (rel.isNotEmpty()) {
                        playerController.updateQueue(listOf(video) + rel)
                    }
                }
            }
            loadComments(video.id, sortNewest = _uiState.value.sortCommentsNewest)
        }
    }

    fun loadComments(videoId: String, sortNewest: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingComments = true, sortCommentsNewest = sortNewest) }
            repository.getComments(videoId, sortByNewest = sortNewest).onSuccess { paged ->
                _uiState.update { it.copy(isLoadingComments = false, comments = paged.items) }
            }.onFailure {
                _uiState.update { it.copy(isLoadingComments = false) }
            }
        }
    }

    fun toggleRating(video: VideoItem, target: VideoRating, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            val next = if (_uiState.value.userRating == target) VideoRating.NONE else target
            repository.rateVideo(video.id, next).onSuccess {
                _uiState.update { it.copy(userRating = next) }
            }.onFailure { e ->
                onMessage(e.localizedMessage ?: "Không thể cập nhật đánh giá.")
            }
        }
    }

    fun toggleSubscribe(onMessage: (String) -> Unit) {
        val ch = _uiState.value.channel ?: return
        viewModelScope.launch {
            repository.toggleSubscription(ch).onSuccess { updated ->
                _uiState.update { it.copy(channel = updated) }
            }.onFailure { e ->
                onMessage(e.localizedMessage ?: "Cần đăng nhập Google OAuth để đăng ký kênh.")
            }
        }
    }

    fun toggleWatchLater(video: VideoItem, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            repository.toggleWatchLater(video).onSuccess { added ->
                onMessage(if (added) "Đã lưu vào Xem sau." else "Đã xóa khỏi Xem sau.")
            }
        }
    }

    fun loadPlaylists() {
        viewModelScope.launch {
            repository.getMyPlaylists().onSuccess { list ->
                _uiState.update { it.copy(playlists = list) }
            }
        }
    }

    fun createAndAddToPlaylist(title: String, syncRemote: Boolean, video: VideoItem, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            repository.createPlaylist(title, "", syncRemote).onSuccess { pl ->
                repository.addVideoToPlaylist(pl, video).onSuccess {
                    onMessage("Đã tạo & lưu vào danh sách phát \"${pl.title}\".")
                    loadPlaylists()
                }.onFailure { e ->
                    onMessage(e.localizedMessage ?: "Không thể thêm vào playlist.")
                }
            }.onFailure { e ->
                onMessage(e.localizedMessage ?: "Không thể tạo playlist.")
            }
        }
    }

    fun addVideoToPlaylist(playlist: PlaylistInfo, video: VideoItem, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            repository.addVideoToPlaylist(playlist, video).onSuccess {
                onMessage("Đã lưu vào \"${playlist.title}\".")
            }.onFailure { e ->
                onMessage(e.localizedMessage ?: "Không thể lưu vào danh sách phát.")
            }
        }
    }

    fun downloadVideo(video: VideoItem, onMessage: (String) -> Unit) {
        repository.downloadOpenStreamVideo(video).onSuccess {
            onMessage("Đang tải xuống luồng mở hợp pháp vào Thư viện ngoại tuyến…")
        }.onFailure { e ->
            onMessage(e.localizedMessage ?: "Nguồn này không hỗ trợ tải xuống ngoại tuyến.")
        }
    }

    fun postComment(videoId: String, text: String, onMessage: (String) -> Unit) {
        if (text.isBlank()) return
        viewModelScope.launch {
            repository.postComment(videoId, text).onSuccess { created ->
                _uiState.update { it.copy(comments = listOf(created) + it.comments) }
            }.onFailure { e ->
                onMessage(e.localizedMessage ?: "Không thể gửi bình luận.")
            }
        }
    }

    fun replyComment(threadId: String, text: String, onMessage: (String) -> Unit) {
        if (text.isBlank()) return
        viewModelScope.launch {
            repository.replyToComment(threadId, text).onSuccess { reply ->
                _uiState.update { prev ->
                    prev.copy(
                        comments = prev.comments.map { t ->
                            if (t.id == threadId) {
                                t.copy(
                                    replies = t.replies + reply,
                                    totalReplyCount = t.totalReplyCount + 1
                                )
                            } else t
                        }
                    )
                }
            }.onFailure { e ->
                onMessage(e.localizedMessage ?: "Không thể gửi câu trả lời.")
            }
        }
    }

    fun loadReplies(threadId: String) {
        viewModelScope.launch {
            repository.getCommentReplies(threadId).onSuccess { replies ->
                _uiState.update { prev ->
                    prev.copy(
                        comments = prev.comments.map { t ->
                            if (t.id == threadId) t.copy(replies = replies) else t
                        }
                    )
                }
            }
        }
    }

    fun loadAbuseReasons() {
        viewModelScope.launch {
            repository.getAbuseReasons().onSuccess { list ->
                _uiState.update { it.copy(abuseReasons = list) }
            }
        }
    }

    fun submitAbuseReport(videoId: String, reasonId: String, note: String, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            repository.reportVideo(videoId, reasonId, note).onSuccess {
                onMessage("Đã gửi báo cáo vi phạm tới YouTube.")
            }.onFailure { e ->
                onMessage(e.localizedMessage ?: "Không thể gửi báo cáo.")
            }
        }
    }

    fun setAutoplayNext(enabled: Boolean) {
        viewModelScope.launch { preferences.setAutoplayNext(enabled) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullWatchScreen(
    playerState: PlayerUiState,
    playerController: UnifiedPlayerController,
    onEnterPip: () -> Unit,
    onOpenChannel: (String) -> Unit,
    viewModel: WatchDetailViewModel = hiltViewModel()
) {
    val video = playerState.currentVideo ?: return
    val detailState by viewModel.uiState.collectAsStateWithLifecycle()
    val downloads by viewModel.downloadsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var descriptionExpanded by remember(video.id) { mutableStateOf(false) }
    var showCommentsSheet by remember { mutableStateOf(false) }
    var showPlaylistDialog by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }

    LaunchedEffect(video.id) {
        viewModel.loadForVideo(video)
    }

    // In Fullscreen landscape or Picture-in-Picture, render ONLY the pure Dual-Engine video stage
    if (playerState.isFullscreen || playerState.isInPipMode) {
        DualEngineVideoStage(
            playerState = playerState,
            controller = playerController,
            onEnterPip = onEnterPip,
            modifier = Modifier.fillMaxSize()
        )
        return
    }

    val isDownloaded = downloads.any { it.videoId == video.id && it.status == "COMPLETED" }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            DualEngineVideoStage(
                playerState = playerState,
                controller = playerController,
                onEnterPip = onEnterPip
            )

            LazyColumn(
                contentPadding = PaddingValues(bottom = 32.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                // Title, Views, Upload Time, Expandable Description
                item(key = "watch_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { descriptionExpanded = !descriptionExpanded }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = video.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = if (descriptionExpanded) 6 else 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(6.dp))
                        val viewsText = "${FormatUtils.formatCompactCount(video.viewCount, detailState.languageTag)} lượt xem"
                        val timeText = FormatUtils.formatRelativeTime(video.publishedAt, detailState.languageTag)
                        Text(
                            text = listOf(viewsText, timeText, video.licenseLabel).filter { it.isNotBlank() }.joinToString(" • "),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        AnimatedVisibility(visible = descriptionExpanded) {
                            Column(modifier = Modifier.padding(top = 10.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        if (video.sourceType == PlaybackSourceType.YOUTUBE_IFRAME) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    Icons.Default.Info,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = stringResource(R.string.player_youtube_policy_note),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Spacer(Modifier.height(8.dp))
                                        }
                                        Text(
                                            text = video.description.ifBlank { "Không có mô tả chi tiết." },
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Channel Bar & Subscribe Button
                item(key = "watch_channel_bar") {
                    val ch = detailState.channel
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = video.channelId.isNotBlank()) { onOpenChannel(video.channelId) }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(40.dp)
                        ) {
                            if (!ch?.avatarUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = ch?.avatarUrl,
                                    contentDescription = video.channelTitle,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = video.channelTitle.take(1).uppercase(),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ch?.title ?: video.channelTitle,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (ch != null && ch.subscriberCount > 0L) {
                                Text(
                                    text = "${FormatUtils.formatCompactCount(ch.subscriberCount, detailState.languageTag)} người đăng ký",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (ch?.isSubscribed == true) {
                            FilledTonalButton(
                                onClick = {
                                    viewModel.toggleSubscribe { msg ->
                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                },
                                modifier = Modifier.height(44.dp)
                            ) {
                                Text(stringResource(R.string.channel_subscribed))
                            }
                        } else {
                            Button(
                                onClick = {
                                    viewModel.toggleSubscribe { msg ->
                                        scope.launch { snackbarHostState.showSnackbar(msg) }
                                    }
                                },
                                modifier = Modifier.height(44.dp)
                            ) {
                                Text(stringResource(R.string.channel_subscribe))
                            }
                        }
                    }
                }

                // Action Chips Row: Like, Dislike, Share, Watch Later, Save Playlist, Download, Report
                item(key = "watch_actions") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val isLiked = detailState.userRating == VideoRating.LIKE
                        val isDisliked = detailState.userRating == VideoRating.DISLIKE

                        AssistChip(
                            onClick = {
                                viewModel.toggleRating(video, VideoRating.LIKE) { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                                    contentDescription = null,
                                    tint = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            label = {
                                Text(
                                    FormatUtils.formatCompactCount(
                                        video.likeCount + if (isLiked) 1 else 0,
                                        detailState.languageTag
                                    )
                                )
                            }
                        )

                        AssistChip(
                            onClick = {
                                viewModel.toggleRating(video, VideoRating.DISLIKE) { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isDisliked) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
                                    contentDescription = null,
                                    tint = if (isDisliked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            label = { Text(stringResource(R.string.video_dislike)) }
                        )

                        AssistChip(
                            onClick = {
                                val url = video.directStreamUrl ?: "https://www.youtube.com/watch?v=${video.id}"
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, "${video.title}\n$url")
                                }
                                context.startActivity(Intent.createChooser(share, video.title))
                            },
                            leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                            label = { Text(stringResource(R.string.action_share)) }
                        )

                        AssistChip(
                            onClick = {
                                viewModel.toggleWatchLater(video) { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (detailState.isInWatchLater) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                                    contentDescription = null
                                )
                            },
                            label = { Text(stringResource(R.string.video_save_watch_later)) }
                        )

                        AssistChip(
                            onClick = {
                                viewModel.loadPlaylists()
                                showPlaylistDialog = true
                            },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                            label = { Text(stringResource(R.string.video_save_playlist)) }
                        )

                        AssistChip(
                            onClick = {
                                viewModel.downloadVideo(video) { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isDownloaded) Icons.Default.DownloadDone else Icons.Default.Download,
                                    contentDescription = null
                                )
                            },
                            label = {
                                Text(
                                    stringResource(
                                        if (isDownloaded) R.string.video_downloaded else R.string.video_download
                                    )
                                )
                            }
                        )

                        AssistChip(
                            onClick = {
                                viewModel.loadAbuseReasons()
                                showReportDialog = true
                            },
                            leadingIcon = { Icon(Icons.Default.Flag, contentDescription = null) },
                            label = { Text(stringResource(R.string.video_report)) }
                        )
                    }
                }

                // Comments Preview Teaser Card
                item(key = "watch_comments_preview") {
                    Surface(
                        onClick = { showCommentsSheet = true },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = stringResource(R.string.comments_title),
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = FormatUtils.formatCompactCount(
                                        video.commentCount.coerceAtLeast(detailState.comments.size.toLong()),
                                        detailState.languageTag
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            val firstComment = detailState.comments.firstOrNull()?.topLevelComment
                            Text(
                                text = if (firstComment != null) {
                                    "${firstComment.authorName}: ${firstComment.textDisplay}"
                                } else {
                                    "Chạm để xem, sắp xếp và viết bình luận…"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Up Next & Autoplay Header
                item(key = "watch_related_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.related_videos_title),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = stringResource(R.string.player_autoplay_next),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 8.dp)
                        )
                        Switch(
                            checked = detailState.autoplayNext,
                            onCheckedChange = viewModel::setAutoplayNext
                        )
                    }
                }

                // Related Videos List
                items(detailState.relatedVideos, key = { "rel_${it.id}" }) { relVideo ->
                    CompactVideoRowCard(
                        video = relVideo,
                        languageTag = detailState.languageTag,
                        onClick = {
                            playerController.openVideo(relVideo, detailState.relatedVideos)
                        }
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

    // Full Comments + Replies + Sort Bottom Sheet
    if (showCommentsSheet) {
        CommentsBottomSheet(
            videoId = video.id,
            comments = detailState.comments,
            isLoading = detailState.isLoadingComments,
            sortNewest = detailState.sortCommentsNewest,
            onSortChange = { newest -> viewModel.loadComments(video.id, newest) },
            onPostComment = { text ->
                viewModel.postComment(video.id, text) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onLoadReplies = viewModel::loadReplies,
            onReply = { threadId, text ->
                viewModel.replyComment(threadId, text) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onDismiss = { showCommentsSheet = false }
        )
    }

    // Save to Playlist Dialog
    if (showPlaylistDialog) {
        SaveToPlaylistDialog(
            playlists = detailState.playlists,
            onSelectPlaylist = { pl ->
                showPlaylistDialog = false
                viewModel.addVideoToPlaylist(pl, video) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onCreateNew = { title, syncRemote ->
                showPlaylistDialog = false
                viewModel.createAndAddToPlaylist(title, syncRemote, video) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onDismiss = { showPlaylistDialog = false }
        )
    }

    // Report Content Dialog
    if (showReportDialog) {
        ReportAbuseDialog(
            reasons = detailState.abuseReasons,
            onSubmit = { reasonId, note ->
                showReportDialog = false
                viewModel.submitAbuseReport(video.id, reasonId, note) { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                }
            },
            onDismiss = { showReportDialog = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommentsBottomSheet(
    videoId: String,
    comments: List<CommentThreadItem>,
    isLoading: Boolean,
    sortNewest: Boolean,
    onSortChange: (Boolean) -> Unit,
    onPostComment: (String) -> Unit,
    onLoadReplies: (String) -> Unit,
    onReply: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember(videoId) { mutableStateOf("") }
    var replyingThreadId by remember { mutableStateOf<String?>(null) }
    var replyDraft by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(520.dp)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.comments_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = !sortNewest,
                    onClick = { onSortChange(false) },
                    label = { Text(stringResource(R.string.comments_sort_top)) }
                )
                Spacer(Modifier.width(8.dp))
                FilterChip(
                    selected = sortNewest,
                    onClick = { onSortChange(true) },
                    label = { Text(stringResource(R.string.comments_sort_newest)) }
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    placeholder = { Text(stringResource(R.string.comments_add_hint)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        val txt = draft
                        draft = ""
                        onPostComment(txt)
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.comments_send))
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider()

            if (isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(comments, key = { it.id }) { thread ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = thread.topLevelComment.authorName,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = FormatUtils.formatRelativeTime(thread.topLevelComment.publishedAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = thread.topLevelComment.textDisplay,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = {
                                    replyingThreadId = if (replyingThreadId == thread.id) null else thread.id
                                }) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Reply,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("Trả lời")
                                }
                                if (thread.totalReplyCount > thread.replies.size) {
                                    TextButton(onClick = { onLoadReplies(thread.id) }) {
                                        Text("Xem ${thread.totalReplyCount} phản hồi")
                                    }
                                }
                            }

                            if (replyingThreadId == thread.id) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedTextField(
                                        value = replyDraft,
                                        onValueChange = { replyDraft = it },
                                        placeholder = { Text(stringResource(R.string.comments_reply_hint)) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            val txt = replyDraft
                                            replyDraft = ""
                                            replyingThreadId = null
                                            onReply(thread.id, txt)
                                        },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send reply")
                                    }
                                }
                            }

                            thread.replies.forEach { reply ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 24.dp, top = 6.dp)
                                ) {
                                    Text(
                                        text = reply.authorName,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = reply.textDisplay,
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
}

@Composable
private fun SaveToPlaylistDialog(
    playlists: List<PlaylistInfo>,
    onSelectPlaylist: (PlaylistInfo) -> Unit,
    onCreateNew: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var newTitle by remember { mutableStateOf("") }
    var syncToYouTube by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.video_save_playlist)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                playlists.take(6).forEach { pl ->
                    Surface(
                        onClick = { onSelectPlaylist(pl) },
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(pl.title, modifier = Modifier.weight(1f), fontWeight = FontWeight.Medium)
                            Text(
                                if (pl.isLocalOnly) "Cục bộ" else "YouTube",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
                HorizontalDivider()
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    label = { Text(stringResource(R.string.library_create_playlist)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Đồng bộ tạo trên tài khoản YouTube",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = syncToYouTube, onCheckedChange = { syncToYouTube = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreateNew(newTitle, syncToYouTube) },
                enabled = newTitle.isNotBlank()
            ) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun ReportAbuseDialog(
    reasons: List<AbuseReasonItem>,
    onSubmit: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedReasonId by remember(reasons) { mutableStateOf(reasons.firstOrNull()?.id ?: "S") }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.video_report)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                reasons.forEach { reason ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedReasonId = reason.id },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedReasonId == reason.id,
                            onClick = { selectedReasonId = reason.id }
                        )
                        Text(reason.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Ghi chú bổ sung (tùy chọn)") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSubmit(selectedReasonId, note) }) {
                Text(stringResource(R.string.comments_send))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
