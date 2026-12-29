package com.youtubemobile.app.ui.screens.search

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.youtubemobile.app.R
import com.youtubemobile.app.data.local.AppPreferencesDataStore
import com.youtubemobile.app.domain.model.ChannelInfo
import com.youtubemobile.app.domain.model.PlaylistInfo
import com.youtubemobile.app.domain.model.SearchContentType
import com.youtubemobile.app.domain.model.SearchDurationFilter
import com.youtubemobile.app.domain.model.SearchFilters
import com.youtubemobile.app.domain.model.SearchResultsBundle
import com.youtubemobile.app.domain.model.SearchSortOrder
import com.youtubemobile.app.domain.model.SearchUploadTimeFilter
import com.youtubemobile.app.domain.model.VideoItem
import com.youtubemobile.app.domain.repository.YouTubeRepository
import com.youtubemobile.app.ui.components.ChannelRowCard
import com.youtubemobile.app.ui.components.PlaylistRowCard
import com.youtubemobile.app.ui.components.VideoFeedCard
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    val suggestions: List<String> = emptyList(),
    val filters: SearchFilters = SearchFilters(),
    val hasSubmittedSearch: Boolean = false,
    val isLoading: Boolean = false,
    val results: SearchResultsBundle = SearchResultsBundle(),
    val errorMessage: String? = null,
    val languageTag: String = "vi"
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repository: YouTubeRepository,
    private val preferences: AppPreferencesDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()
    val recentSearches = repository.observeRecentSearches()

    private var suggestionJob: Job? = null

    fun onQueryChanged(newQuery: String) {
        _uiState.update { it.copy(query = newQuery, hasSubmittedSearch = false) }
        suggestionJob?.cancel()
        suggestionJob = viewModelScope.launch {
            delay(220L)
            val list = repository.getSearchSuggestions(newQuery)
            _uiState.update { it.copy(suggestions = list) }
        }
    }

    fun submitSearch(explicitQuery: String? = null) {
        val q = (explicitQuery ?: _uiState.value.query).trim()
        if (q.isEmpty()) return
        _uiState.update { it.copy(query = q, hasSubmittedSearch = true, isLoading = true, errorMessage = null) }

        viewModelScope.launch {
            val prefs = preferences.settingsFlow.first()
            repository.searchContent(
                query = q,
                filters = _uiState.value.filters,
                regionCode = prefs.regionCode
            ).onSuccess { bundle ->
                _uiState.update {
                    it.copy(isLoading = false, results = bundle, languageTag = prefs.language.tag)
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = err.localizedMessage ?: "Tìm kiếm thất bại.")
                }
            }
        }
    }

    fun updateFilters(transform: (SearchFilters) -> SearchFilters) {
        val next = transform(_uiState.value.filters)
        _uiState.update { it.copy(filters = next) }
        if (_uiState.value.query.isNotBlank()) {
            submitSearch()
        }
    }

    fun deleteHistoryItem(q: String) {
        viewModelScope.launch { repository.deleteSearchQuery(q) }
    }

    fun clearAllHistory() {
        viewModelScope.launch { repository.clearAllSearches() }
    }

    fun toggleChannelSubscription(channel: ChannelInfo) {
        viewModelScope.launch {
            repository.toggleSubscription(channel).onSuccess { updated ->
                _uiState.update { prev ->
                    prev.copy(
                        results = prev.results.copy(
                            channels = prev.results.channels.map { if (it.id == updated.id) updated else it }
                        )
                    )
                }
            }
        }
    }
}

@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenVideo: (VideoItem, List<VideoItem>) -> Unit,
    onOpenChannel: (String) -> Unit,
    onOpenPlaylist: (PlaylistInfo) -> Unit,
    viewModel: SearchViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle(initialValue = emptyList())
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showFilters by remember { mutableStateOf(false) }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                viewModel.submitSearch(spoken)
                focusManager.clearFocus()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Search Input Bar
            Surface(tonalElevation = 2.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_close))
                    }

                    OutlinedTextField(
                        value = state.query,
                        onValueChange = viewModel::onQueryChanged,
                        placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                viewModel.submitSearch()
                            }
                        ),
                        trailingIcon = {
                            if (state.query.isNotEmpty()) {
                                IconButton(onClick = { viewModel.onQueryChanged("") }) {
                                    Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.action_delete))
                                }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )

                    // Voice Search (checks device support cleanly)
                    IconButton(
                        onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            }
                            if (intent.resolveActivity(context.packageManager) != null) {
                                voiceLauncher.launch(intent)
                            } else {
                                scope.launch {
                                    snackbarHostState.showSnackbar(context.getString(R.string.search_voice_unavailable))
                                }
                            }
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = stringResource(R.string.action_voice_search))
                    }

                    IconButton(
                        onClick = { showFilters = !showFilters },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.FilterList, contentDescription = "Search filters")
                    }
                }
            }

            // Content Type Tabs (Videos | Shorts | Channels | Playlists)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val types = listOf(
                    SearchContentType.VIDEOS to R.string.search_type_all,
                    SearchContentType.SHORTS to R.string.search_type_shorts,
                    SearchContentType.CHANNELS to R.string.search_type_channels,
                    SearchContentType.PLAYLISTS to R.string.search_type_playlists
                )
                items(types) { (type, labelRes) ->
                    FilterChip(
                        selected = state.filters.type == type,
                        onClick = { viewModel.updateFilters { it.copy(type = type) } },
                        label = { Text(stringResource(labelRes)) }
                    )
                }
            }

            // Expandable Filter Panel (Order, Duration, Upload Time)
            AnimatedVisibility(visible = showFilters) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(stringResource(R.string.search_filter_order), style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val orders = listOf(
                            SearchSortOrder.RELEVANCE to "Liên quan nhất",
                            SearchSortOrder.UPLOAD_DATE to "Mới đăng tải",
                            SearchSortOrder.VIEW_COUNT to "Lượt xem",
                            SearchSortOrder.RATING to "Đánh giá"
                        )
                        items(orders) { (order, label) ->
                            FilterChip(
                                selected = state.filters.order == order,
                                onClick = { viewModel.updateFilters { it.copy(order = order) } },
                                label = { Text(label) }
                            )
                        }
                    }

                    Text(stringResource(R.string.search_filter_duration), style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val durations = listOf(
                            SearchDurationFilter.ANY to "Mọi thời lượng",
                            SearchDurationFilter.SHORT_UNDER_4M to "< 4 phút",
                            SearchDurationFilter.MEDIUM_4_TO_20M to "4 – 20 phút",
                            SearchDurationFilter.LONG_OVER_20M to "> 20 phút"
                        )
                        items(durations) { (dur, label) ->
                            FilterChip(
                                selected = state.filters.duration == dur,
                                onClick = { viewModel.updateFilters { it.copy(duration = dur) } },
                                label = { Text(label) }
                            )
                        }
                    }

                    Text(stringResource(R.string.search_filter_time), style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val times = listOf(
                            SearchUploadTimeFilter.ANY to "Mọi lúc",
                            SearchUploadTimeFilter.TODAY to "24 giờ qua",
                            SearchUploadTimeFilter.THIS_WEEK to "Tuần này",
                            SearchUploadTimeFilter.THIS_MONTH to "Tháng này",
                            SearchUploadTimeFilter.THIS_YEAR to "Năm nay"
                        )
                        items(times) { (tm, label) ->
                            FilterChip(
                                selected = state.filters.uploadTime == tm,
                                onClick = { viewModel.updateFilters { it.copy(uploadTime = tm) } },
                                label = { Text(label) }
                            )
                        }
                    }
                    HorizontalDivider()
                }
            }

            // Body: History & Suggestions OR Results
            if (!state.hasSubmittedSearch) {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 88.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (state.query.isBlank() && recentSearches.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.search_recent_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = viewModel::clearAllHistory) {
                                    Text(stringResource(R.string.action_clear_all))
                                }
                            }
                        }
                        items(recentSearches, key = { "hist_$it" }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        focusManager.clearFocus()
                                        viewModel.submitSearch(item)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = item,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 14.dp)
                                )
                                IconButton(
                                    onClick = { viewModel.deleteHistoryItem(item) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.action_delete))
                                }
                            }
                        }
                    } else {
                        items(state.suggestions, key = { "sug_$it" }) { suggestion ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        focusManager.clearFocus()
                                        viewModel.submitSearch(suggestion)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Search, contentDescription = null)
                                Text(
                                    text = suggestion,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 14.dp)
                                )
                                IconButton(
                                    onClick = { viewModel.onQueryChanged(suggestion) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Default.NorthWest, contentDescription = "Fill query")
                                }
                            }
                        }
                    }
                }
            } else if (state.isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (state.errorMessage != null) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(state.errorMessage.orEmpty(), color = MaterialTheme.colorScheme.error)
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 96.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(state.results.channels, key = { "ch_${it.id}" }) { ch ->
                        ChannelRowCard(
                            channel = ch,
                            languageTag = state.languageTag,
                            onClick = { onOpenChannel(ch.id) },
                            onToggleSubscribe = { viewModel.toggleChannelSubscription(ch) }
                        )
                    }
                    items(state.results.playlists, key = { "pl_${it.id}" }) { pl ->
                        PlaylistRowCard(
                            playlist = pl,
                            onClick = { onOpenPlaylist(pl) }
                        )
                    }
                    items(state.results.videos, key = { "vid_${it.id}" }) { video ->
                        VideoFeedCard(
                            video = video,
                            languageTag = state.languageTag,
                            onClick = { onOpenVideo(video, state.results.videos) },
                            onChannelClick = onOpenChannel
                        )
                    }
                    if (state.results.videos.isEmpty() && state.results.channels.isEmpty() && state.results.playlists.isEmpty()) {
                        item {
                            Spacer(Modifier.height(48.dp))
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text("Không tìm thấy kết quả phù hợp cho \"${state.query}\".")
                            }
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
}
