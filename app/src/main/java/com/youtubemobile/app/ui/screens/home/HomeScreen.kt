package com.youtubemobile.app.ui.screens.home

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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PlayCircleFilled
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.youtubemobile.app.data.network.NetworkConnectivityObserver
import com.youtubemobile.app.data.security.KeystoreCryptoManager
import com.youtubemobile.app.domain.model.GoogleUserAccount
import com.youtubemobile.app.domain.model.VideoCategoryItem
import com.youtubemobile.app.domain.model.VideoItem
import com.youtubemobile.app.domain.repository.YouTubeRepository
import com.youtubemobile.app.ui.components.AccountAvatarIconButton
import com.youtubemobile.app.ui.components.VideoFeedCard
import com.youtubemobile.app.ui.components.VideoSkeletonCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isAppending: Boolean = false,
    val apiConfigured: Boolean = false,
    val fromOfflineCache: Boolean = false,
    val categories: List<VideoCategoryItem> = emptyList(),
    val selectedCategoryId: String = "",
    val shortsShelf: List<VideoItem> = emptyList(),
    val videos: List<VideoItem> = emptyList(),
    val nextPageToken: String? = null,
    val errorMessage: String? = null,
    val regionCode: String = "VN",
    val languageTag: String = "vi"
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: YouTubeRepository,
    private val preferences: AppPreferencesDataStore,
    private val connectivityObserver: NetworkConnectivityObserver,
    private val keystore: KeystoreCryptoManager,
    authManager: GoogleAuthManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()
    val activeAccount = authManager.activeAccountFlow

    private var wasOffline = false

    init {
        viewModelScope.launch {
            combine(
                preferences.settingsFlow.map { it.regionCode to it.language.tag }.distinctUntilChanged(),
                keystore.credentialsVersion
            ) { pair, _ -> pair }
                .collectLatest { (region, langTag) ->
                    _uiState.update { it.copy(regionCode = region, languageTag = langTag) }
                    loadCategoriesAndFeed(forceRefresh = false)
                }
        }

        // Automatically refresh when network comes back online after being offline
        viewModelScope.launch {
            connectivityObserver.status.collectLatest { net ->
                if (!net.isConnected) {
                    wasOffline = true
                } else if (wasOffline) {
                    wasOffline = false
                    loadCategoriesAndFeed(forceRefresh = true)
                }
            }
        }
    }

    fun selectCategory(categoryId: String) {
        if (_uiState.value.selectedCategoryId == categoryId) return
        _uiState.update { it.copy(selectedCategoryId = categoryId) }
        loadFeed(isRefresh = false)
    }

    fun refresh() {
        loadCategoriesAndFeed(forceRefresh = true)
    }

    private fun loadCategoriesAndFeed(forceRefresh: Boolean) {
        viewModelScope.launch {
            val region = preferences.settingsFlow.first().regionCode
            val cats = repository.getVideoCategories(region).getOrDefault(emptyList())
            val shorts = repository.getShortsFeed(region).getOrNull()?.items.orEmpty().take(8)
            _uiState.update {
                it.copy(
                    categories = cats,
                    shortsShelf = shorts,
                    apiConfigured = repository.isYouTubeApiConfigured()
                )
            }
            loadFeed(isRefresh = forceRefresh)
        }
    }

    private fun loadFeed(isRefresh: Boolean) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = !isRefresh && it.videos.isEmpty(),
                    isRefreshing = isRefresh,
                    errorMessage = null,
                    apiConfigured = repository.isYouTubeApiConfigured()
                )
            }
            val current = _uiState.value
            val catParam = current.selectedCategoryId.takeIf { it.isNotBlank() }
            val result = repository.getHomeFeed(
                categoryId = catParam,
                regionCode = current.regionCode,
                personalized = catParam == null,
                pageToken = null
            )

            result.onSuccess { paged ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        videos = paged.items,
                        nextPageToken = paged.nextPageToken,
                        fromOfflineCache = paged.fromCache,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = err.localizedMessage ?: "Không thể tải danh sách video."
                    )
                }
            }
        }
    }

    fun loadNextPage() {
        val snapshot = _uiState.value
        val token = snapshot.nextPageToken ?: return
        if (snapshot.isLoading || snapshot.isAppending || snapshot.isRefreshing) return

        viewModelScope.launch {
            _uiState.update { it.copy(isAppending = true) }
            val catParam = snapshot.selectedCategoryId.takeIf { it.isNotBlank() }
            repository.getHomeFeed(
                categoryId = catParam,
                regionCode = snapshot.regionCode,
                personalized = catParam == null,
                pageToken = token
            ).onSuccess { paged ->
                _uiState.update { prev ->
                    val seen = prev.videos.mapTo(HashSet()) { it.id }
                    prev.copy(
                        isAppending = false,
                        videos = prev.videos + paged.items.filterNot { it.id in seen },
                        nextPageToken = paged.nextPageToken
                    )
                }
            }.onFailure {
                _uiState.update { it.copy(isAppending = false) }
            }
        }
    }

    fun toggleWatchLater(video: VideoItem) {
        viewModelScope.launch {
            repository.toggleWatchLater(video)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenVideo: (VideoItem, List<VideoItem>) -> Unit,
    onOpenShort: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenAccountSettings: () -> Unit,
    onOpenChannel: (String) -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val activeAccount: GoogleUserAccount? by viewModel.activeAccount.collectAsStateWithLifecycle(initialValue = null)
    val listState = rememberLazyListState()

    val shouldAppend by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 4 && lastVisible >= total - 3
        }
    }

    LaunchedEffect(shouldAppend, state.nextPageToken) {
        if (shouldAppend && state.nextPageToken != null) {
            viewModel.loadNextPage()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayCircleFilled,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            },
            actions = {
                IconButton(
                    onClick = onOpenSearch,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = stringResource(R.string.action_search)
                    )
                }
                AccountAvatarIconButton(
                    account = activeAccount,
                    onClick = onOpenAccountSettings
                )
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        )

        // Topic Categories Chips Bar
        if (state.categories.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(state.categories, key = { it.id.ifBlank { "all" } }) { category ->
                    FilterChip(
                        selected = state.selectedCategoryId == category.id,
                        onClick = { viewModel.selectCategory(category.id) },
                        label = { Text(category.title) }
                    )
                }
            }
        }

        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 96.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                // Compact onboarding strip when YouTube Data API v3 Key is not yet configured (live RSS + Media3 already active!)
                if (!state.apiConfigured) {
                    item(key = "api_onboarding_card") {
                        Card(
                            onClick = onOpenAccountSettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    Icons.Default.Key,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.api_key_banner_title),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Đang phát nguồn YouTube RSS chính thức + Media3 4K. Chạm để thêm API Key / OAuth.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2
                                    )
                                }
                            }
                        }
                    }
                }

                // Skeleton Shimmer Loading State
                if (state.isLoading) {
                    items(4) {
                        VideoSkeletonCard()
                    }
                } else if (state.errorMessage != null && state.videos.isEmpty()) {
                    item(key = "error_box") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = state.errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.error
                            )
                            Button(onClick = viewModel::refresh) {
                                Icon(Icons.Default.Refresh, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.action_retry))
                            }
                        }
                    }
                } else {
                    // Shorts Horizontal Shelf on Home
                    if (state.shortsShelf.isNotEmpty() && state.selectedCategoryId.isBlank()) {
                        item(key = "home_shorts_shelf") {
                            ShortsHomeShelf(
                                shorts = state.shortsShelf,
                                onSelectShort = { onOpenShort() }
                            )
                        }
                    }

                    items(state.videos, key = { it.id }) { video ->
                        VideoFeedCard(
                            video = video,
                            languageTag = state.languageTag,
                            onClick = { onOpenVideo(video, state.videos) },
                            onChannelClick = onOpenChannel,
                            onWatchLaterClick = { viewModel.toggleWatchLater(video) }
                        )
                    }

                    if (state.isAppending) {
                        item(key = "pagination_spinner") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortsHomeShelf(
    shorts: List<VideoItem>,
    onSelectShort: () -> Unit
) {
    Column(modifier = Modifier.padding(vertical = 8.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Bolt,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Text(
                text = stringResource(R.string.nav_shorts),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(shorts, key = { "shelf_${it.id}" }) { shortItem ->
                Box(
                    modifier = Modifier
                        .width(136.dp)
                        .aspectRatio(9f / 15f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(onClick = onSelectShort)
                ) {
                    AsyncImage(
                        model = shortItem.highResThumbnailUrl.ifBlank { shortItem.thumbnailUrl },
                        contentDescription = shortItem.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                                )
                            )
                    )
                    Surface(
                        color = Color.Transparent,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = shortItem.title,
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
