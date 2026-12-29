package com.youtubemobile.app.ui.screens.subscriptions

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.youtubemobile.app.domain.model.ChannelInfo
import com.youtubemobile.app.domain.model.VideoItem
import com.youtubemobile.app.domain.repository.YouTubeRepository
import com.youtubemobile.app.ui.components.ChannelRowCard
import com.youtubemobile.app.ui.components.CompactVideoRowCard
import com.youtubemobile.app.ui.components.VideoFeedCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SubscriptionsUiState(
    val isSignedInWithScope: Boolean = false,
    val isLoading: Boolean = false,
    val channels: List<ChannelInfo> = emptyList(),
    val recentVideos: List<VideoItem> = emptyList(),
    val errorMessage: String? = null,
    val inspectedChannel: ChannelInfo? = null,
    val inspectedChannelVideos: List<VideoItem> = emptyList(),
    val languageTag: String = "vi"
)

@HiltViewModel
class SubscriptionsViewModel @Inject constructor(
    private val repository: YouTubeRepository,
    private val authManager: GoogleAuthManager,
    private val preferences: AppPreferencesDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(SubscriptionsUiState())
    val uiState: StateFlow<SubscriptionsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            preferences.settingsFlow.collect { s ->
                _uiState.update { it.copy(languageTag = s.language.tag) }
            }
        }
        viewModelScope.launch {
            authManager.activeAccountFlow.collectLatest { acc ->
                val authorized = acc?.hasYouTubeScope == true
                _uiState.update { it.copy(isSignedInWithScope = authorized) }
                if (authorized) {
                    reload()
                } else {
                    _uiState.update { it.copy(channels = emptyList(), recentVideos = emptyList()) }
                }
            }
        }
    }

    fun reload() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val chRes = repository.getSubscribedChannels()
            val vidRes = repository.getSubscriptionVideosFeed()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    channels = chRes.getOrNull()?.items.orEmpty(),
                    recentVideos = vidRes.getOrDefault(emptyList()),
                    errorMessage = chRes.exceptionOrNull()?.localizedMessage
                )
            }
        }
    }

    fun inspectChannel(channelId: String) {
        viewModelScope.launch {
            repository.getChannelDetails(channelId).onSuccess { ch ->
                _uiState.update { it.copy(inspectedChannel = ch, inspectedChannelVideos = emptyList()) }
                repository.getChannelUploads(ch.uploadsPlaylistId).onSuccess { uploads ->
                    _uiState.update { it.copy(inspectedChannelVideos = uploads.items) }
                }
            }
        }
    }

    fun dismissInspectedChannel() {
        _uiState.update { it.copy(inspectedChannel = null, inspectedChannelVideos = emptyList()) }
    }

    fun toggleInspectedSubscription() {
        val ch = _uiState.value.inspectedChannel ?: return
        viewModelScope.launch {
            repository.toggleSubscription(ch).onSuccess { updated ->
                _uiState.update { it.copy(inspectedChannel = updated) }
                reload()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(
    externalChannelIdToInspect: String?,
    onConsumedExternalChannel: () -> Unit,
    onOpenVideo: (VideoItem, List<VideoItem>) -> Unit,
    onOpenAccountSignIn: () -> Unit,
    viewModel: SubscriptionsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(externalChannelIdToInspect) {
        if (!externalChannelIdToInspect.isNullOrBlank()) {
            viewModel.inspectChannel(externalChannelIdToInspect)
            onConsumedExternalChannel()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.nav_subscriptions),
                    fontWeight = FontWeight.Bold
                )
            }
        )

        if (!state.isSignedInWithScope) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        Icons.Default.Subscriptions,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = "Đồng bộ kênh đăng ký từ tài khoản Google của bạn",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Đăng nhập bằng Google OAuth 2.0 (quyền youtube.readonly) để theo dõi danh sách kênh và video mới nhất.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Button(onClick = onOpenAccountSignIn) {
                        Icon(Icons.Default.AccountCircle, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.action_sign_in))
                    }
                }
            }
        } else if (state.isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 96.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (state.channels.isNotEmpty()) {
                    item(key = "sub_avatar_row") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            items(state.channels, key = { it.id }) { ch ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(68.dp)
                                        .clickable { viewModel.inspectChannel(ch.id) }
                                ) {
                                    AsyncImage(
                                        model = ch.avatarUrl,
                                        contentDescription = ch.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(54.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = ch.title,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                }

                items(state.recentVideos, key = { it.id }) { video ->
                    VideoFeedCard(
                        video = video,
                        languageTag = state.languageTag,
                        onClick = { onOpenVideo(video, state.recentVideos) },
                        onChannelClick = viewModel::inspectChannel
                    )
                }
            }
        }
    }

    // Channel Detail Modal Sheet (accessible from anywhere in the app!)
    state.inspectedChannel?.let { channel ->
        ModalBottomSheet(onDismissRequest = viewModel::dismissInspectedChannel) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(520.dp)
            ) {
                ChannelRowCard(
                    channel = channel,
                    languageTag = state.languageTag,
                    onClick = {},
                    onToggleSubscribe = viewModel::toggleInspectedSubscription
                )
                if (channel.description.isNotBlank()) {
                    Text(
                        text = channel.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
                HorizontalDivider()
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 8.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(state.inspectedChannelVideos, key = { "ch_up_${it.id}" }) { vid ->
                        CompactVideoRowCard(
                            video = vid,
                            languageTag = state.languageTag,
                            onClick = {
                                viewModel.dismissInspectedChannel()
                                onOpenVideo(vid, state.inspectedChannelVideos)
                            }
                        )
                    }
                }
            }
        }
    }
}
