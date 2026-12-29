package com.youtubemobile.app.ui.screens.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwitchAccount
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.layout.ContentScale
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
import com.youtubemobile.app.data.auth.GoogleAuthManager
import com.youtubemobile.app.data.local.AppPreferencesDataStore
import com.youtubemobile.app.data.local.OfflineDownloadEntity
import com.youtubemobile.app.domain.model.GoogleUserAccount
import com.youtubemobile.app.domain.model.PlaybackSourceType
import com.youtubemobile.app.domain.model.PlaylistInfo
import com.youtubemobile.app.domain.model.VideoItem
import com.youtubemobile.app.domain.repository.YouTubeRepository
import com.youtubemobile.app.ui.components.CompactVideoRowCard
import com.youtubemobile.app.ui.components.PlaylistRowCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

enum class LibrarySection {
    HISTORY, WATCH_LATER, LIKED, PLAYLISTS, DOWNLOADS
}

data class LibraryUiState(
    val selectedSection: LibrarySection = LibrarySection.HISTORY,
    val likedVideos: List<VideoItem> = emptyList(),
    val playlists: List<PlaylistInfo> = emptyList(),
    val openedPlaylist: PlaylistInfo? = null,
    val openedPlaylistVideos: List<VideoItem> = emptyList(),
    val languageTag: String = "vi"
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val repository: YouTubeRepository,
    authManager: GoogleAuthManager,
    preferences: AppPreferencesDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(LibraryUiState())
    val uiState: StateFlow<LibraryUiState> = _uiState.asStateFlow()

    val activeAccount = authManager.activeAccountFlow
    val continueWatching = repository.observeContinueWatching()
    val watchHistory = repository.observeWatchHistory()
    val watchLater = repository.observeWatchLater()
    val downloads = repository.observeOfflineDownloads()

    init {
        viewModelScope.launch {
            preferences.settingsFlow.collect { s ->
                _uiState.update { it.copy(languageTag = s.language.tag) }
            }
        }
        viewModelScope.launch {
            authManager.activeAccountFlow.collectLatest {
                refreshRemoteCollections()
            }
        }
    }

    fun selectSection(section: LibrarySection) {
        _uiState.update { it.copy(selectedSection = section) }
        if (section == LibrarySection.LIKED || section == LibrarySection.PLAYLISTS) {
            refreshRemoteCollections()
        }
    }

    fun refreshRemoteCollections() {
        viewModelScope.launch {
            repository.getMyPlaylists().onSuccess { list ->
                _uiState.update { it.copy(playlists = list) }
            }
            repository.getLikedVideos().onSuccess { paged ->
                _uiState.update { it.copy(likedVideos = paged.items) }
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch { repository.clearWatchHistory() }
    }

    fun syncWatchLaterToCloud(onMessage: (String) -> Unit) {
        viewModelScope.launch {
            repository.syncWatchLaterToYouTubePlaylist()
                .onSuccess(onMessage)
                .onFailure { e -> onMessage(e.localizedMessage ?: "Không thể đồng bộ Xem sau.") }
        }
    }

    fun createPlaylist(title: String, desc: String, syncRemote: Boolean, onMessage: (String) -> Unit) {
        viewModelScope.launch {
            repository.createPlaylist(title, desc, syncRemote).onSuccess { created ->
                onMessage("Đã tạo danh sách phát \"${created.title}\".")
                refreshRemoteCollections()
            }.onFailure { e ->
                onMessage(e.localizedMessage ?: "Tạo danh sách phát thất bại.")
            }
        }
    }

    fun openPlaylist(playlist: PlaylistInfo) {
        viewModelScope.launch {
            _uiState.update { it.copy(openedPlaylist = playlist, openedPlaylistVideos = emptyList()) }
            repository.getPlaylistVideos(playlist.id, playlist.isLocalOnly).onSuccess { items ->
                _uiState.update { it.copy(openedPlaylistVideos = items) }
            }
        }
    }

    fun closeOpenedPlaylist() {
        _uiState.update { it.copy(openedPlaylist = null, openedPlaylistVideos = emptyList()) }
    }

    fun deleteDownload(videoId: String) {
        viewModelScope.launch { repository.removeOfflineDownload(videoId) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    externalPlaylistToOpen: PlaylistInfo?,
    onConsumedExternalPlaylist: () -> Unit,
    onOpenVideo: (VideoItem, List<VideoItem>) -> Unit,
    onOpenAccountSettings: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val account: GoogleUserAccount? by viewModel.activeAccount.collectAsStateWithLifecycle(initialValue = null)
    val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle(initialValue = emptyList())
    val history by viewModel.watchHistory.collectAsStateWithLifecycle(initialValue = emptyList())
    val watchLater by viewModel.watchLater.collectAsStateWithLifecycle(initialValue = emptyList())
    val downloads by viewModel.downloads.collectAsStateWithLifecycle(initialValue = emptyList())

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }

    LaunchedEffect(externalPlaylistToOpen) {
        if (externalPlaylistToOpen != null) {
            viewModel.openPlaylist(externalPlaylistToOpen)
            onConsumedExternalPlaylist()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.nav_library), fontWeight = FontWeight.Bold)
                },
                actions = {
                    IconButton(
                        onClick = onOpenAccountSettings,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.action_settings))
                    }
                }
            )

            LazyColumn(
                contentPadding = PaddingValues(bottom = 96.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                // Account Profile & Multi-Account Switcher Card (clean 2-row layout, zero narrow text wrapping)
                item(key = "lib_account_card") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (account != null && account!!.avatarUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = account!!.avatarUrl,
                                        contentDescription = account!!.displayName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(CircleShape)
                                    )
                                } else {
                                    Icon(
                                        Icons.Default.AccountCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(52.dp)
                                    )
                                }

                                Spacer(Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = account?.displayName ?: "Khách (Chưa đăng nhập)",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = account?.email ?: "Đăng nhập Google để đồng bộ YouTube",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (account != null) {
                                        Text(
                                            text = if (account!!.hasYouTubeScope) "OAuth YouTube: Đã cấp quyền" else "OAuth YouTube: Chưa cấp quyền",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (account!!.hasYouTubeScope) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.error
                                            }
                                        )
                                    }
                                }
                            }

                            Button(
                                onClick = onOpenAccountSettings,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(
                                    Icons.Default.SwitchAccount,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(
                                        if (account == null) R.string.action_sign_in else R.string.action_switch_account
                                    )
                                )
                            }
                        }
                    }
                }

                // Continue Watching Horizontal Carousel
                if (continueWatching.isNotEmpty()) {
                    item(key = "lib_continue_watching") {
                        Column(modifier = Modifier.padding(vertical = 8.dp)) {
                            Text(
                                text = stringResource(R.string.library_continue_watching),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(continueWatching, key = { "cw_${it.id}" }) { item ->
                                    ContinueWatchingCard(
                                        video = item,
                                        onClick = { onOpenVideo(item, continueWatching) }
                                    )
                                }
                            }
                        }
                    }
                }

                // Section Selector Chips
                item(key = "lib_section_tabs") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val tabs = listOf(
                            LibrarySection.HISTORY to R.string.library_history,
                            LibrarySection.WATCH_LATER to R.string.library_watch_later,
                            LibrarySection.LIKED to R.string.library_liked_videos,
                            LibrarySection.PLAYLISTS to R.string.library_playlists,
                            LibrarySection.DOWNLOADS to R.string.library_downloads
                        )
                        items(tabs) { (sec, labelRes) ->
                            FilterChip(
                                selected = state.selectedSection == sec,
                                onClick = { viewModel.selectSection(sec) },
                                label = { Text(stringResource(labelRes)) }
                            )
                        }
                    }
                }

                when (state.selectedSection) {
                    LibrarySection.HISTORY -> {
                        if (history.isNotEmpty()) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    TextButton(onClick = viewModel::clearHistory) {
                                        Text(stringResource(R.string.action_clear_all))
                                    }
                                }
                            }
                        }
                        items(history, key = { "hist_${it.id}" }) { vid ->
                            CompactVideoRowCard(
                                video = vid,
                                languageTag = state.languageTag,
                                onClick = { onOpenVideo(vid, history) }
                            )
                        }
                    }

                    LibrarySection.WATCH_LATER -> {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AssistChip(
                                    onClick = {
                                        viewModel.syncWatchLaterToCloud { msg ->
                                            scope.launch { snackbarHostState.showSnackbar(msg) }
                                        }
                                    },
                                    leadingIcon = { Icon(Icons.Default.CloudSync, contentDescription = null) },
                                    label = { Text(stringResource(R.string.library_sync_watch_later)) }
                                )
                            }
                        }
                        items(watchLater, key = { "wl_${it.id}" }) { vid ->
                            CompactVideoRowCard(
                                video = vid,
                                languageTag = state.languageTag,
                                onClick = { onOpenVideo(vid, watchLater) }
                            )
                        }
                    }

                    LibrarySection.LIKED -> {
                        items(state.likedVideos, key = { "liked_${it.id}" }) { vid ->
                            CompactVideoRowCard(
                                video = vid,
                                languageTag = state.languageTag,
                                onClick = { onOpenVideo(vid, state.likedVideos) }
                            )
                        }
                    }

                    LibrarySection.PLAYLISTS -> {
                        item {
                            Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)) {
                                Button(onClick = { showCreatePlaylistDialog = true }) {
                                    Icon(Icons.Default.Add, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.library_create_playlist))
                                }
                            }
                        }
                        items(state.playlists, key = { "mypl_${it.id}" }) { pl ->
                            PlaylistRowCard(
                                playlist = pl,
                                onClick = { viewModel.openPlaylist(pl) }
                            )
                        }
                    }

                    LibrarySection.DOWNLOADS -> {
                        items(downloads, key = { "dl_${it.videoId}" }) { dl ->
                            OfflineDownloadRow(
                                entity = dl,
                                onPlay = {
                                    if (dl.status == "COMPLETED" && File(dl.localFilePath).exists()) {
                                        val offlineVideo = VideoItem(
                                            id = dl.videoId,
                                            title = dl.title,
                                            description = dl.licenseLabel,
                                            thumbnailUrl = dl.thumbnailUrl,
                                            highResThumbnailUrl = dl.thumbnailUrl,
                                            channelId = "offline",
                                            channelTitle = dl.channelTitle,
                                            durationSeconds = dl.durationSeconds,
                                            durationFormatted = dl.durationFormatted,
                                            sourceType = PlaybackSourceType.DIRECT_MEDIA3,
                                            directStreamUrl = File(dl.localFilePath).toURI().toString(),
                                            licenseLabel = dl.licenseLabel
                                        )
                                        onOpenVideo(offlineVideo, listOf(offlineVideo))
                                    }
                                },
                                onDelete = { viewModel.deleteDownload(dl.videoId) }
                            )
                        }
                    }
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

    // Create Playlist Modal
    if (showCreatePlaylistDialog) {
        var title by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var syncRemote by remember { mutableStateOf(account?.hasYouTubeScope == true) }

        AlertDialog(
            onDismissRequest = { showCreatePlaylistDialog = false },
            title = { Text(stringResource(R.string.library_create_playlist)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Tên danh sách phát") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = desc,
                        onValueChange = { desc = it },
                        label = { Text("Mô tả") }
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Đồng bộ lên tài khoản YouTube", modifier = Modifier.weight(1f))
                        Switch(checked = syncRemote, onCheckedChange = { syncRemote = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCreatePlaylistDialog = false
                        viewModel.createPlaylist(title, desc, syncRemote) { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        }
                    },
                    enabled = title.isNotBlank()
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePlaylistDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Playlist Items Sheet
    state.openedPlaylist?.let { pl ->
        ModalBottomSheet(onDismissRequest = viewModel::closeOpenedPlaylist) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(480.dp)
            ) {
                Text(
                    text = pl.title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(state.openedPlaylistVideos, key = { "plv_${it.id}" }) { vid ->
                        CompactVideoRowCard(
                            video = vid,
                            languageTag = state.languageTag,
                            onClick = {
                                val list = state.openedPlaylistVideos
                                viewModel.closeOpenedPlaylist()
                                onOpenVideo(vid, list)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchingCard(
    video: VideoItem,
    onClick: () -> Unit
) {
    val ratio = if (video.durationSeconds > 0L) {
        (video.resumePositionMs.toFloat() / (video.durationSeconds * 1000f)).coerceIn(0.05f, 1f)
    } else 0.3f

    Column(
        modifier = Modifier
            .width(168.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = video.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            LinearProgressIndicator(
                progress = { ratio },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .align(Alignment.BottomCenter),
                color = MaterialTheme.colorScheme.primary
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = video.title,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun OfflineDownloadRow(
    entity: OfflineDownloadEntity,
    onPlay: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = entity.status == "COMPLETED", onClick = onPlay)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = entity.thumbnailUrl,
            contentDescription = entity.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(120.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(entity.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2)
            val mb = String.format("%.1f MB", entity.fileSizeBytes / (1024.0 * 1024.0))
            Text(
                text = "${entity.status} • ${entity.progressPercent}% • $mb",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (entity.status == "DOWNLOADING") {
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { entity.progressPercent / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Default.DeleteOutline, contentDescription = stringResource(R.string.action_delete))
        }
    }
}
