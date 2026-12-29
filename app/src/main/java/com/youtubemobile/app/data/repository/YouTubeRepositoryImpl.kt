package com.youtubemobile.app.data.repository

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.youtubemobile.app.data.auth.GoogleAuthManager
import com.youtubemobile.app.data.catalog.OpenStreamsCatalog
import com.youtubemobile.app.data.local.AppDatabase
import com.youtubemobile.app.data.local.CachedFeedDao
import com.youtubemobile.app.data.local.CachedFeedEntity
import com.youtubemobile.app.data.local.FollowedChannelDao
import com.youtubemobile.app.data.local.FollowedChannelEntity
import com.youtubemobile.app.data.local.LegalOfflineDownloadManager
import com.youtubemobile.app.data.local.LibraryDao
import com.youtubemobile.app.data.local.LocalPlaylistEntity
import com.youtubemobile.app.data.local.OfflineDownloadDao
import com.youtubemobile.app.data.local.OfflineDownloadEntity
import com.youtubemobile.app.data.local.SavedLibraryVideoEntity
import com.youtubemobile.app.data.local.SearchHistoryDao
import com.youtubemobile.app.data.local.SearchHistoryEntity
import com.youtubemobile.app.data.local.WatchHistoryDao
import com.youtubemobile.app.data.local.WatchHistoryEntity
import com.youtubemobile.app.data.network.NetworkConnectivityObserver
import com.youtubemobile.app.data.network.NetworkErrorClassifier
import com.youtubemobile.app.data.remote.YouTubeApiService
import com.youtubemobile.app.data.remote.YouTubePublicRssDataSource
import com.youtubemobile.app.data.remote.dto.ChannelDto
import com.youtubemobile.app.data.remote.dto.CommentDto
import com.youtubemobile.app.data.remote.dto.CommentReplyInsertRequest
import com.youtubemobile.app.data.remote.dto.CommentReplyInsertSnippet
import com.youtubemobile.app.data.remote.dto.CommentTextBody
import com.youtubemobile.app.data.remote.dto.CommentThreadDto
import com.youtubemobile.app.data.remote.dto.CommentThreadInsertRequest
import com.youtubemobile.app.data.remote.dto.CommentThreadInsertSnippet
import com.youtubemobile.app.data.remote.dto.PlaylistDto
import com.youtubemobile.app.data.remote.dto.PlaylistInsertRequest
import com.youtubemobile.app.data.remote.dto.PlaylistInsertSnippet
import com.youtubemobile.app.data.remote.dto.PlaylistItemInsertRequest
import com.youtubemobile.app.data.remote.dto.PlaylistItemInsertSnippet
import com.youtubemobile.app.data.remote.dto.PlaylistStatusDto
import com.youtubemobile.app.data.remote.dto.ResourceIdDto
import com.youtubemobile.app.data.remote.dto.SubscriptionInsertRequest
import com.youtubemobile.app.data.remote.dto.SubscriptionInsertSnippet
import com.youtubemobile.app.data.remote.dto.TopLevelCommentBody
import com.youtubemobile.app.data.remote.dto.VideoDto
import com.youtubemobile.app.data.remote.dto.VideoReportAbuseRequest
import com.youtubemobile.app.data.security.KeystoreCryptoManager
import com.youtubemobile.app.domain.model.AbuseReasonItem
import com.youtubemobile.app.domain.model.ChannelInfo
import com.youtubemobile.app.domain.model.CommentItem
import com.youtubemobile.app.domain.model.CommentThreadItem
import com.youtubemobile.app.domain.model.PagedResult
import com.youtubemobile.app.domain.model.PlaybackSourceType
import com.youtubemobile.app.domain.model.PlaylistInfo
import com.youtubemobile.app.domain.model.SearchContentType
import com.youtubemobile.app.domain.model.SearchFilters
import com.youtubemobile.app.domain.model.SearchResultsBundle
import com.youtubemobile.app.domain.model.VideoCategoryItem
import com.youtubemobile.app.domain.model.VideoItem
import com.youtubemobile.app.domain.model.VideoRating
import com.youtubemobile.app.domain.repository.YouTubeRepository
import com.youtubemobile.app.domain.util.FormatUtils
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

class ApiCallException(val userFriendlyMessage: String, cause: Throwable? = null) :
    Exception(userFriendlyMessage, cause)

@Singleton
@OptIn(ExperimentalCoroutinesApi::class)
class YouTubeRepositoryImpl @Inject constructor(
    private val api: YouTubeApiService,
    private val publicRss: YouTubePublicRssDataSource,
    private val authManager: GoogleAuthManager,
    private val keystore: KeystoreCryptoManager,
    private val connectivityObserver: NetworkConnectivityObserver,
    private val watchHistoryDao: WatchHistoryDao,
    private val libraryDao: LibraryDao,
    private val searchHistoryDao: SearchHistoryDao,
    private val offlineDownloadDao: OfflineDownloadDao,
    private val cachedFeedDao: CachedFeedDao,
    private val followedChannelDao: FollowedChannelDao,
    private val downloadManager: LegalOfflineDownloadManager,
    private val gson: Gson
) : YouTubeRepository {

    private val discoveredVocabulary = ConcurrentHashMap.newKeySet<String>().apply {
        addAll(
            listOf(
                "VTV24", "Vật Vờ Studio", "Android Developers", "Google for Developers",
                "Marques Brownlee", "Linus Tech Tips", "Lofi Girl", "TED",
                "Big Buck Bunny 4K", "Angel One DASH", "Sintel", "Media3 ExoPlayer"
            )
        )
    }

    override fun isYouTubeApiConfigured(): Boolean =
        keystore.getYouTubeApiKey().isNotBlank() ||
            runCatching { keystore.getGoogleWebClientId().isNotBlank() }.getOrDefault(false)

    private val hasApiOrOAuth: suspend () -> Boolean = {
        keystore.getYouTubeApiKey().isNotBlank() || authManager.getActiveBearerToken() != null
    }

    private suspend fun activeAccountKey(): String =
        authManager.activeAccountFlow.first()?.email?.lowercase() ?: AppDatabase.GUEST_ACCOUNT_KEY

    override suspend fun getHomeFeed(
        categoryId: String?,
        regionCode: String,
        personalized: Boolean,
        pageToken: String?
    ): Result<PagedResult<VideoItem>> {
        if (categoryId == CATEGORY_OPEN_MEDIA3) {
            return Result.success(
                PagedResult(items = enrichWithOfflineFiles(OpenStreamsCatalog.featuredOpenStreams.filter { !it.isShort }))
            )
        }

        val cacheKey = "home_${regionCode}_${categoryId ?: "all"}_$personalized"

        // Mode 1: Official Keyless Live YouTube RSS + Open Media3 4K Direct Streams (works immediately with zero API key!)
        if (!hasApiOrOAuth() || categoryId?.startsWith("rss_") == true) {
            return runCatching {
                val liveYoutube = publicRss.fetchLivePublicFeed(categoryId)
                val openDirect = if (categoryId.isNullOrBlank()) {
                    enrichWithOfflineFiles(OpenStreamsCatalog.featuredOpenStreams.filter { !it.isShort })
                } else emptyList()
                val combined = (openDirect.take(2) + liveYoutube + openDirect.drop(2)).distinctBy { it.id }
                if (combined.isNotEmpty()) {
                    recordVocabulary(combined)
                    saveFeedCache(cacheKey, combined)
                    PagedResult(items = combined, nextPageToken = null, fromCache = false)
                } else {
                    val cached = loadFeedCache(cacheKey)
                    if (!cached.isNullOrEmpty()) {
                        PagedResult(items = cached, fromCache = true)
                    } else {
                        PagedResult(items = enrichWithOfflineFiles(OpenStreamsCatalog.featuredOpenStreams.filter { !it.isShort }))
                    }
                }
            }.recoverCatching {
                val cached = loadFeedCache(cacheKey)
                if (!cached.isNullOrEmpty()) PagedResult(items = cached, fromCache = true)
                else PagedResult(items = enrichWithOfflineFiles(OpenStreamsCatalog.featuredOpenStreams.filter { !it.isShort }))
            }
        }

        // Mode 2: Full YouTube Data API v3 (mostPopular + personalized subscriptions + infinite pagination)
        return runApiCall(fallbackCacheKey = if (pageToken == null) cacheKey else null) {
            val items = mutableListOf<VideoItem>()

            if (personalized && pageToken == null && categoryId == null && authManager.getActiveBearerToken() != null) {
                runCatching {
                    val subVideos = getSubscriptionVideosFeed().getOrDefault(emptyList()).take(6)
                    items.addAll(subVideos)
                }
            }

            val response = api.getVideos(
                chart = "mostPopular",
                regionCode = regionCode,
                videoCategoryId = categoryId,
                maxResults = 20,
                pageToken = pageToken
            )
            val mapped = response.items.orEmpty().mapNotNull { it.toDomain() }
            val existingIds = items.mapTo(HashSet()) { it.id }
            items.addAll(mapped.filterNot { it.id in existingIds })

            if (pageToken == null && categoryId == null) {
                val featuredOpen = enrichWithOfflineFiles(OpenStreamsCatalog.featuredOpenStreams.filter { !it.isShort }.take(2))
                items.addAll(0, featuredOpen)
            }

            recordVocabulary(items)
            if (pageToken == null && items.isNotEmpty()) {
                saveFeedCache(cacheKey, items)
            }
            PagedResult(items = items, nextPageToken = response.nextPageToken, fromCache = false)
        }.recoverCatching {
            // If API key is invalid or quota exceeded, gracefully keep app working with Official YouTube RSS!
            val fallbackRss = publicRss.fetchLivePublicFeed(null)
            val open = enrichWithOfflineFiles(OpenStreamsCatalog.featuredOpenStreams.filter { !it.isShort })
            val merged = (open.take(2) + fallbackRss).distinctBy { it.id }
            if (merged.isNotEmpty()) PagedResult(items = merged, nextPageToken = null, fromCache = false)
            else throw it
        }
    }

    override suspend fun getVideoCategories(regionCode: String): Result<List<VideoCategoryItem>> {
        val openChip = VideoCategoryItem(id = CATEGORY_OPEN_MEDIA3, title = "Media3 4K Direct")
        if (!hasApiOrOAuth()) {
            val rssCats = publicRss.keylessCategories
            return Result.success(listOf(rssCats.first(), openChip) + rssCats.drop(1))
        }
        val base = listOf(VideoCategoryItem(id = "", title = "Tất cả"), openChip)
        return runCatching {
            val resp = api.getVideoCategories(
                regionCode = regionCode,
                hl = if (regionCode.equals("VN", true)) "vi_VN" else "en_US"
            )
            val dynamic = resp.items.orEmpty()
                .filter { it.snippet?.assignable == true && !it.id.isNullOrBlank() && !it.snippet.title.isNullOrBlank() }
                .take(12)
                .map { VideoCategoryItem(id = it.id!!, title = it.snippet!!.title!!) }
            base + dynamic
        }.recover {
            val rssCats = publicRss.keylessCategories
            listOf(rssCats.first(), openChip) + rssCats.drop(1)
        }
    }

    override suspend fun getShortsFeed(
        regionCode: String,
        pageToken: String?
    ): Result<PagedResult<VideoItem>> {
        val cacheKey = "shorts_$regionCode"
        if (!hasApiOrOAuth()) {
            return runCatching {
                val rssAll = publicRss.fetchLivePublicFeed(null)
                val rssShorts = rssAll.filter { it.isShort }.ifEmpty { rssAll.take(10) }
                val combined = (OpenStreamsCatalog.openShorts + rssShorts).distinctBy { it.id }
                if (combined.isNotEmpty()) saveFeedCache(cacheKey, combined)
                PagedResult(items = combined, nextPageToken = null)
            }.recover {
                PagedResult(items = OpenStreamsCatalog.openShorts, nextPageToken = null)
            }
        }
        return runApiCall(fallbackCacheKey = if (pageToken == null) cacheKey else null) {
            val searchResp = api.search(
                query = "#shorts",
                type = "video",
                videoDuration = "short",
                regionCode = regionCode,
                maxResults = 15,
                pageToken = pageToken
            )
            val ids = searchResp.items.orEmpty().mapNotNull { it.id?.videoId }.distinct()
            val fullVideos = if (ids.isNotEmpty()) {
                api.getVideos(ids = ids.joinToString(",")).items.orEmpty()
                    .mapNotNull { it.toDomain(forceShort = true) }
            } else {
                emptyList()
            }
            val combined = if (pageToken == null) {
                OpenStreamsCatalog.openShorts + fullVideos
            } else {
                fullVideos
            }
            if (pageToken == null && combined.isNotEmpty()) {
                saveFeedCache(cacheKey, combined)
            }
            PagedResult(items = combined, nextPageToken = searchResp.nextPageToken)
        }.recover {
            PagedResult(items = OpenStreamsCatalog.openShorts, nextPageToken = null)
        }
    }

    override suspend fun getVideoDetails(videoId: String): Result<VideoItem> {
        OpenStreamsCatalog.featuredOpenStreams.firstOrNull { it.id == videoId }?.let { openVideo ->
            return Result.success(enrichWithOfflineFiles(listOf(openVideo)).first())
        }
        offlineDownloadDao.getDownload(videoId)?.takeIf {
            it.status == "COMPLETED" && File(it.localFilePath).exists()
        }?.let { dl ->
            return Result.success(
                VideoItem(
                    id = dl.videoId,
                    title = dl.title,
                    description = "Phát ngoại tuyến từ tệp hợp pháp đã tải xuống (${dl.licenseLabel})",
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
            )
        }

        if (!hasApiOrOAuth()) {
            val oembedVideo = publicRss.fetchVideoByOEmbed(videoId)
            return if (oembedVideo != null) Result.success(oembedVideo)
            else Result.failure(ApiCallException("Không thể tải chi tiết video $videoId."))
        }

        return wrapApiCall {
            val resp = api.getVideos(ids = videoId)
            val dto = resp.items?.firstOrNull() ?: error("Không tìm thấy video $videoId")
            dto.toDomain() ?: error("Dữ liệu video không hợp lệ")
        }.recoverCatching {
            publicRss.fetchVideoByOEmbed(videoId) ?: throw it
        }
    }

    override suspend fun getRelatedVideos(video: VideoItem, regionCode: String): Result<List<VideoItem>> {
        if (video.sourceType == PlaybackSourceType.DIRECT_MEDIA3) {
            return Result.success(
                enrichWithOfflineFiles(OpenStreamsCatalog.featuredOpenStreams.filter { it.id != video.id })
            )
        }
        if (!hasApiOrOAuth()) {
            return runCatching {
                val sameChannel = if (video.channelId.isNotBlank()) {
                    publicRss.fetchChannelFeed(video.channelId).filter { it.id != video.id }
                } else emptyList()
                val more = publicRss.fetchLivePublicFeed(video.categoryId.takeIf { it.isNotBlank() })
                    .filter { it.id != video.id }
                (sameChannel.take(8) + more.take(8)).distinctBy { it.id }
            }.recover { OpenStreamsCatalog.featuredOpenStreams }
        }
        return wrapApiCall {
            val keywordQuery = (video.tags.take(3) + video.title.split(" ").filter { it.length > 3 }.take(4))
                .distinct()
                .joinToString(" ")
                .ifBlank { video.channelTitle }

            val searchResp = api.search(
                query = keywordQuery,
                type = "video",
                regionCode = regionCode,
                maxResults = 15
            )
            val ids = searchResp.items.orEmpty()
                .mapNotNull { it.id?.videoId }
                .filter { it != video.id }
                .distinct()

            if (ids.isEmpty()) emptyList()
            else api.getVideos(ids = ids.joinToString(",")).items.orEmpty().mapNotNull { it.toDomain() }
        }.recoverCatching {
            publicRss.fetchLivePublicFeed(null).filter { it.id != video.id }.take(12)
        }
    }

    override suspend fun searchContent(
        query: String,
        filters: SearchFilters,
        regionCode: String,
        pageToken: String?
    ): Result<SearchResultsBundle> {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            saveSearchQuery(trimmed)
        }

        // Direct YouTube URL or 11-char Video ID pasted into Search (works with OR without API Key via oEmbed!)
        val directYtId = FormatUtils.extractYouTubeVideoId(trimmed)
        if (directYtId != null && (trimmed.startsWith("http", true) || trimmed.length == 11)) {
            val detail = getVideoDetails(directYtId).getOrNull()
            if (detail != null) {
                return Result.success(SearchResultsBundle(videos = listOf(detail)))
            }
        }

        // Direct HTTPS Media3 stream URL (.mpd / .m3u8 / .mp4)
        if (trimmed.startsWith("https://", ignoreCase = true) &&
            (trimmed.endsWith(".mpd", true) || trimmed.endsWith(".m3u8", true) || trimmed.endsWith(".mp4", true))
        ) {
            val directVideo = VideoItem(
                id = "direct_${trimmed.hashCode().toUInt()}",
                title = trimmed.substringAfterLast('/').ifBlank { "Direct HTTPS Media3 Stream" },
                description = "Luồng trực tiếp HTTPS do người dùng mở qua Media3 ExoPlayer: $trimmed",
                thumbnailUrl = "",
                highResThumbnailUrl = "",
                channelId = "custom_https_stream",
                channelTitle = "Direct HTTPS Stream",
                durationFormatted = "STREAM",
                sourceType = PlaybackSourceType.DIRECT_MEDIA3,
                directStreamUrl = trimmed,
                licenseLabel = "User-Provided Direct HTTPS Stream"
            )
            return Result.success(SearchResultsBundle(videos = listOf(directVideo)))
        }

        val matchingOpen = OpenStreamsCatalog.featuredOpenStreams.filter { item ->
            val matchesQuery = item.title.contains(trimmed, ignoreCase = true) ||
                item.description.contains(trimmed, ignoreCase = true) ||
                item.tags.any { it.contains(trimmed, ignoreCase = true) }
            val matchesShort = filters.type != SearchContentType.SHORTS || item.isShort
            matchesQuery && matchesShort
        }

        // Keyless live search across Official YouTube RSS Feeds + Open Media3 Streams
        if (!hasApiOrOAuth()) {
            return runCatching {
                val liveRss = publicRss.fetchLivePublicFeed(null)
                val terms = trimmed.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
                if (filters.type == SearchContentType.CHANNELS) {
                    val accountKey = activeAccountKey()
                    val followedIds = followedChannelDao.getFollowedChannels(accountKey).mapTo(HashSet()) { it.channelId }
                    val matchingChannels = publicRss.defaultChannels.filter { ch ->
                        terms.all { t ->
                            ch.title.lowercase().contains(t) ||
                                ch.handle.lowercase().contains(t) ||
                                ch.categoryLabel.lowercase().contains(t)
                        }
                    }.map { spec ->
                        ChannelInfo(
                            id = spec.channelId,
                            title = spec.title,
                            description = spec.categoryLabel,
                            customUrl = spec.handle,
                            avatarUrl = liveRss.firstOrNull { it.channelId == spec.channelId }?.thumbnailUrl.orEmpty(),
                            uploadsPlaylistId = "rss:${spec.channelId}",
                            subscriptionId = if (spec.channelId in followedIds) "local_${spec.channelId}" else null
                        )
                    }
                    SearchResultsBundle(channels = matchingChannels)
                } else {
                    val matchedRss = liveRss.filter { v ->
                        val haystack = "${v.title} ${v.channelTitle} ${v.description}".lowercase()
                        val matchesTerms = terms.all { it in haystack }
                        val matchesType = filters.type != SearchContentType.SHORTS || v.isShort
                        matchesTerms && matchesType
                    }
                    SearchResultsBundle(videos = (enrichWithOfflineFiles(matchingOpen) + matchedRss).distinctBy { it.id })
                }
            }
        }

        return wrapApiCall {
            val publishedAfter = FormatUtils.publishedAfterIso(filters.uploadTime)
            when (filters.type) {
                SearchContentType.VIDEOS, SearchContentType.SHORTS -> {
                    val effectiveDuration = if (filters.type == SearchContentType.SHORTS) {
                        "short"
                    } else {
                        filters.duration.apiValue
                    }
                    val effectiveQuery = if (filters.type == SearchContentType.SHORTS && !trimmed.contains("#shorts", true)) {
                        "$trimmed #shorts"
                    } else {
                        trimmed
                    }
                    val resp = api.search(
                        query = effectiveQuery,
                        type = "video",
                        order = filters.order.apiValue,
                        videoDuration = effectiveDuration,
                        publishedAfter = publishedAfter,
                        regionCode = regionCode,
                        maxResults = 20,
                        pageToken = pageToken
                    )
                    val ids = resp.items.orEmpty().mapNotNull { it.id?.videoId }.distinct()
                    val videos = if (ids.isNotEmpty()) {
                        api.getVideos(ids = ids.joinToString(",")).items.orEmpty()
                            .mapNotNull { it.toDomain(forceShort = filters.type == SearchContentType.SHORTS) }
                    } else emptyList()
                    recordVocabulary(videos)
                    val finalVideos = if (pageToken == null) enrichWithOfflineFiles(matchingOpen) + videos else videos
                    SearchResultsBundle(videos = finalVideos, nextPageToken = resp.nextPageToken)
                }

                SearchContentType.CHANNELS -> {
                    val resp = api.search(
                        query = trimmed,
                        type = "channel",
                        order = filters.order.apiValue,
                        regionCode = regionCode,
                        maxResults = 20,
                        pageToken = pageToken
                    )
                    val channelIds = resp.items.orEmpty().mapNotNull { it.id?.channelId }.distinct()
                    val channels = if (channelIds.isNotEmpty()) {
                        api.getChannels(ids = channelIds.joinToString(",")).items.orEmpty().mapNotNull { it.toDomain() }
                    } else emptyList()
                    SearchResultsBundle(channels = channels, nextPageToken = resp.nextPageToken)
                }

                SearchContentType.PLAYLISTS -> {
                    val resp = api.search(
                        query = trimmed,
                        type = "playlist",
                        order = filters.order.apiValue,
                        regionCode = regionCode,
                        maxResults = 20,
                        pageToken = pageToken
                    )
                    val playlistIds = resp.items.orEmpty().mapNotNull { it.id?.playlistId }.distinct()
                    val playlists = if (playlistIds.isNotEmpty()) {
                        api.getPlaylists(ids = playlistIds.joinToString(",")).items.orEmpty().mapNotNull { it.toDomain() }
                    } else emptyList()
                    SearchResultsBundle(playlists = playlists, nextPageToken = resp.nextPageToken)
                }
            }
        }
    }

    override suspend fun getSearchSuggestions(prefix: String): List<String> {
        val clean = prefix.trim()
        val accountKey = activeAccountKey()
        if (clean.isEmpty()) {
            return searchHistoryDao.observeRecentSearches(accountKey).first().map { it.query }.take(10)
        }
        val historyMatches = searchHistoryDao.suggestPrefix(accountKey, clean).map { it.query }
        val vocabMatches = discoveredVocabulary
            .filter { it.contains(clean, ignoreCase = true) }
            .sortedBy { !it.startsWith(clean, ignoreCase = true) }
            .take(8)
        return (historyMatches + vocabMatches).distinct().take(10)
    }

    override fun observeRecentSearches(): Flow<List<String>> =
        authManager.activeAccountFlow.flatMapLatest { acc ->
            val key = acc?.email?.lowercase() ?: AppDatabase.GUEST_ACCOUNT_KEY
            searchHistoryDao.observeRecentSearches(key).map { list -> list.map { it.query } }
        }

    override suspend fun saveSearchQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            searchHistoryDao.upsertSearch(
                SearchHistoryEntity(accountKey = activeAccountKey(), query = trimmed)
            )
        }
    }

    override suspend fun deleteSearchQuery(query: String) {
        searchHistoryDao.deleteSearch(activeAccountKey(), query)
    }

    override suspend fun clearAllSearches() {
        searchHistoryDao.clearAllSearches(activeAccountKey())
    }

    override suspend fun getChannelDetails(channelId: String): Result<ChannelInfo> {
        val accountKey = activeAccountKey()
        if (channelId == "blender_open_movies" || channelId == "open_shorts_channel") {
            return Result.success(
                ChannelInfo(
                    id = channelId,
                    title = "Blender Foundation (CC-BY Open Streams)",
                    description = "Kho phim nguồn mở Creative Commons phát trực tiếp trên Android Media3 ExoPlayer.",
                    customUrl = "@BlenderFoundation",
                    avatarUrl = "https://i.ytimg.com/vi/aqz-KE-bpKQ/hqdefault.jpg",
                    subscriberCount = 1_850_000L,
                    videoCount = OpenStreamsCatalog.featuredOpenStreams.size.toLong()
                )
            )
        }

        if (!hasApiOrOAuth()) {
            val rssInfo = publicRss.fetchChannelInfoFromRss(channelId)
            val isLocalFollowed = followedChannelDao.isFollowed(accountKey, channelId)
            return if (rssInfo != null) {
                Result.success(rssInfo.copy(subscriptionId = if (isLocalFollowed) "local_$channelId" else null))
            } else {
                Result.failure(ApiCallException("Không thể tải thông tin kênh $channelId."))
            }
        }

        return wrapApiCall {
            val chDto = api.getChannels(ids = channelId).items?.firstOrNull()
                ?: error("Không tìm thấy thông tin kênh")
            var subscriptionId: String? = null
            if (authManager.getActiveBearerToken() != null) {
                subscriptionId = runCatching {
                    api.getSubscriptions(mine = true, forChannelId = channelId).items?.firstOrNull()?.id
                }.getOrNull()
            } else if (followedChannelDao.isFollowed(accountKey, channelId)) {
                subscriptionId = "local_$channelId"
            }
            chDto.toDomain(subscriptionId = subscriptionId) ?: error("Dữ liệu kênh không hợp lệ")
        }
    }

    override suspend fun getChannelUploads(
        uploadsPlaylistId: String,
        pageToken: String?
    ): Result<PagedResult<VideoItem>> {
        if (uploadsPlaylistId.isBlank()) {
            return Result.success(PagedResult(OpenStreamsCatalog.featuredOpenStreams))
        }
        if (uploadsPlaylistId.startsWith("rss:")) {
            val cid = uploadsPlaylistId.removePrefix("rss:")
            return Result.success(PagedResult(publicRss.fetchChannelFeed(cid)))
        }
        return wrapApiCall {
            val plItems = api.getPlaylistItems(playlistId = uploadsPlaylistId, pageToken = pageToken)
            val ids = plItems.items.orEmpty()
                .mapNotNull { it.contentDetails?.videoId ?: it.snippet?.resourceId?.videoId }
                .distinct()
            val videos = if (ids.isNotEmpty()) {
                api.getVideos(ids = ids.joinToString(",")).items.orEmpty().mapNotNull { it.toDomain() }
            } else emptyList()
            PagedResult(items = videos, nextPageToken = plItems.nextPageToken)
        }
    }

    override suspend fun getSubscribedChannels(pageToken: String?): Result<PagedResult<ChannelInfo>> {
        // When signed in with Google OAuth, pull real YouTube account subscriptions
        if (authManager.getActiveBearerToken() != null) {
            return wrapApiCall {
                runCatching {
                    val active = authManager.activeAccountFlow.first()
                    if (active != null && active.channelId == null) {
                        val mine = api.getChannels(mine = true).items?.firstOrNull()
                        if (mine != null) {
                            authManager.updateAccountChannelInfo(
                                email = active.email,
                                channelId = mine.id,
                                handle = mine.snippet?.customUrl,
                                avatarUrl = mine.snippet?.thumbnails?.bestStandardUrl()
                            )
                        }
                    }
                }

                val subsResp = api.getSubscriptions(mine = true, maxResults = 25, pageToken = pageToken)
                val subMap = subsResp.items.orEmpty()
                    .mapNotNull { sub ->
                        val cid = sub.snippet?.resourceId?.channelId ?: return@mapNotNull null
                        cid to sub
                    }
                    .toMap()

                val fullChannels = if (subMap.isNotEmpty()) {
                    api.getChannels(ids = subMap.keys.joinToString(",")).items.orEmpty()
                        .mapNotNull { dto -> dto.toDomain(subscriptionId = subMap[dto.id]?.id) }
                } else emptyList()

                PagedResult(items = fullChannels, nextPageToken = subsResp.nextPageToken)
            }
        }

        // Local Subscriptions Mode (works immediately without Google OAuth via Room + Official YouTube RSS)
        val key = activeAccountKey()
        var localFollowed = followedChannelDao.getFollowedChannels(key)
        if (localFollowed.isEmpty()) {
            // Pre-seed 4 popular public channels so the Subscriptions tab immediately displays live videos
            val starters = publicRss.defaultChannels.take(4)
            starters.forEach { spec ->
                followedChannelDao.upsertChannel(
                    FollowedChannelEntity(
                        accountKey = key,
                        channelId = spec.channelId,
                        title = spec.title,
                        avatarUrl = "",
                        handle = spec.handle
                    )
                )
            }
            localFollowed = followedChannelDao.getFollowedChannels(key)
        }
        val mapped = localFollowed.map { entity ->
            ChannelInfo(
                id = entity.channelId,
                title = entity.title,
                description = "Đang theo dõi cục bộ trên thiết bị",
                customUrl = entity.handle,
                avatarUrl = entity.avatarUrl,
                uploadsPlaylistId = "rss:${entity.channelId}",
                subscriptionId = "local_${entity.channelId}"
            )
        }
        return Result.success(PagedResult(items = mapped))
    }

    override suspend fun getSubscriptionVideosFeed(): Result<List<VideoItem>> {
        if (authManager.getActiveBearerToken() != null) {
            return wrapApiCall {
                val channels = getSubscribedChannels().getOrThrow().items.take(8)
                val videoIds = mutableListOf<String>()
                for (ch in channels) {
                    if (ch.uploadsPlaylistId.isNotBlank() && !ch.uploadsPlaylistId.startsWith("rss:")) {
                        runCatching {
                            val recent = api.getPlaylistItems(playlistId = ch.uploadsPlaylistId, maxResults = 3)
                            recent.items.orEmpty().forEach { item ->
                                val vid = item.contentDetails?.videoId ?: item.snippet?.resourceId?.videoId
                                if (!vid.isNullOrBlank()) videoIds.add(vid)
                            }
                        }
                    }
                }
                val distinctIds = videoIds.distinct().take(25)
                if (distinctIds.isEmpty()) {
                    emptyList()
                } else {
                    api.getVideos(ids = distinctIds.joinToString(",")).items.orEmpty()
                        .mapNotNull { it.toDomain() }
                        .sortedByDescending { it.publishedAt }
                }
            }
        }

        // Local Subscriptions Live RSS Feed
        return runCatching {
            val followed = getSubscribedChannels().getOrNull()?.items.orEmpty().take(8)
            coroutineScope {
                followed.map { ch ->
                    async { publicRss.fetchChannelFeed(ch.id).take(5) }
                }.awaitAll()
                    .flatten()
                    .distinctBy { it.id }
                    .sortedByDescending { it.publishedAt }
            }
        }
    }

    override suspend fun toggleSubscription(channel: ChannelInfo): Result<ChannelInfo> {
        if (authManager.getActiveBearerToken() != null) {
            return wrapApiCall {
                if (channel.isSubscribed && !channel.subscriptionId.isNullOrBlank() && !channel.subscriptionId.startsWith("local_")) {
                    api.unsubscribeChannel(channel.subscriptionId)
                    channel.copy(
                        subscriptionId = null,
                        subscriberCount = (channel.subscriberCount - 1).coerceAtLeast(0)
                    )
                } else {
                    val created = api.subscribeChannel(
                        request = SubscriptionInsertRequest(
                            snippet = SubscriptionInsertSnippet(
                                resourceId = ResourceIdDto(kind = "youtube#channel", channelId = channel.id)
                            )
                        )
                    )
                    channel.copy(
                        subscriptionId = created.id,
                        subscriberCount = channel.subscriberCount + 1
                    )
                }
            }
        }

        // Local follow/unfollow fallback when not signed into Google OAuth yet
        val key = activeAccountKey()
        return runCatching {
            if (channel.isSubscribed) {
                followedChannelDao.unfollowChannel(key, channel.id)
                channel.copy(subscriptionId = null)
            } else {
                followedChannelDao.upsertChannel(
                    FollowedChannelEntity(
                        accountKey = key,
                        channelId = channel.id,
                        title = channel.title,
                        avatarUrl = channel.avatarUrl,
                        handle = channel.customUrl
                    )
                )
                channel.copy(subscriptionId = "local_${channel.id}")
            }
        }
    }

    override suspend fun getVideoRating(videoId: String): Result<VideoRating> {
        if (authManager.getActiveBearerToken() == null || videoId.startsWith("cc_") || videoId.startsWith("direct_")) {
            return Result.success(VideoRating.NONE)
        }
        return wrapApiCall {
            val ratingStr = api.getVideoRating(videoId).items?.firstOrNull()?.rating
            when (ratingStr) {
                "like" -> VideoRating.LIKE
                "dislike" -> VideoRating.DISLIKE
                else -> VideoRating.NONE
            }
        }
    }

    override suspend fun rateVideo(videoId: String, rating: VideoRating): Result<Unit> {
        if (videoId.startsWith("cc_") || videoId.startsWith("direct_")) {
            return Result.failure(ApiCallException("Đây là luồng mở Creative Commons trực tiếp (không phải ID video YouTube), không gọi endpoint videos.rate của YouTube."))
        }
        if (authManager.getActiveBearerToken() == null) {
            return Result.failure(ApiCallException("Vui lòng đăng nhập tài khoản Google (OAuth 2.0) trong Cài đặt để Like / Dislike video YouTube."))
        }
        return wrapApiCall {
            val resp = api.rateVideo(videoId = videoId, rating = rating.apiValue)
            if (!resp.isSuccessful) {
                throw ApiCallException(
                    NetworkErrorClassifier.classifyHttp(resp.code(), resp.errorBody()?.string()).userMessage
                )
            }
        }
    }

    override suspend fun getComments(
        videoId: String,
        sortByNewest: Boolean,
        pageToken: String?
    ): Result<PagedResult<CommentThreadItem>> {
        if (videoId.startsWith("cc_") || videoId.startsWith("direct_") || !hasApiOrOAuth()) {
            return Result.success(PagedResult(emptyList()))
        }
        return wrapApiCall {
            val resp = api.getCommentThreads(
                videoId = videoId,
                order = if (sortByNewest) "time" else "relevance",
                pageToken = pageToken
            )
            PagedResult(
                items = resp.items.orEmpty().mapNotNull { it.toDomain() },
                nextPageToken = resp.nextPageToken
            )
        }
    }

    override suspend fun getCommentReplies(parentCommentId: String): Result<List<CommentItem>> =
        wrapApiCall {
            api.getCommentReplies(parentId = parentCommentId).items.orEmpty().mapNotNull { it.toDomain() }
        }

    override suspend fun postComment(videoId: String, text: String): Result<CommentThreadItem> {
        if (authManager.getActiveBearerToken() == null) {
            return Result.failure(ApiCallException("Cần đăng nhập Google và cấp quyền OAuth YouTube để gửi bình luận."))
        }
        return wrapApiCall {
            val dto = api.postTopLevelComment(
                request = CommentThreadInsertRequest(
                    snippet = CommentThreadInsertSnippet(
                        videoId = videoId,
                        topLevelComment = TopLevelCommentBody(
                            snippet = CommentTextBody(textOriginal = text.trim())
                        )
                    )
                )
            )
            dto.toDomain() ?: error("Không thể đọc bình luận vừa gửi")
        }
    }

    override suspend fun replyToComment(parentCommentId: String, text: String): Result<CommentItem> {
        if (authManager.getActiveBearerToken() == null) {
            return Result.failure(ApiCallException("Cần đăng nhập Google và cấp quyền OAuth YouTube để trả lời bình luận."))
        }
        return wrapApiCall {
            val dto = api.postCommentReply(
                request = CommentReplyInsertRequest(
                    snippet = CommentReplyInsertSnippet(
                        parentId = parentCommentId,
                        textOriginal = text.trim()
                    )
                )
            )
            dto.toDomain() ?: error("Không thể đọc phản hồi vừa gửi")
        }
    }

    override suspend fun getAbuseReasons(): Result<List<AbuseReasonItem>> {
        val fallback = listOf(
            AbuseReasonItem("S", "Nội dung spam hoặc gây hiểu lầm"),
            AbuseReasonItem("V", "Nội dung bạo lực hoặc phản cảm"),
            AbuseReasonItem("H", "Ngôn từ kích động thù địch hoặc quấy rối"),
            AbuseReasonItem("Y", "Vi phạm bản quyền hoặc quyền riêng tư")
        )
        if (authManager.getActiveBearerToken() == null) return Result.success(fallback)
        return runCatching {
            val items = api.getAbuseReasons().items.orEmpty().mapNotNull { dto ->
                val id = dto.id ?: return@mapNotNull null
                val label = dto.snippet?.label ?: return@mapNotNull null
                AbuseReasonItem(id, label)
            }
            items.ifEmpty { fallback }
        }.recover { fallback }
    }

    override suspend fun reportVideo(videoId: String, reasonId: String, note: String): Result<Unit> {
        if (authManager.getActiveBearerToken() == null) {
            return Result.failure(ApiCallException("Vui lòng đăng nhập Google với quyền OAuth YouTube để gửi báo cáo vi phạm chính thức tới YouTube."))
        }
        return wrapApiCall {
            val resp = api.reportVideoAbuse(
                VideoReportAbuseRequest(
                    videoId = videoId,
                    reasonId = reasonId,
                    comments = note.trim().takeIf { it.isNotEmpty() }
                )
            )
            if (!resp.isSuccessful) {
                throw ApiCallException(
                    NetworkErrorClassifier.classifyHttp(resp.code(), resp.errorBody()?.string()).userMessage
                )
            }
        }
    }

    override fun observeWatchHistory(): Flow<List<VideoItem>> =
        authManager.activeAccountFlow.flatMapLatest { acc ->
            val key = acc?.email?.lowercase() ?: AppDatabase.GUEST_ACCOUNT_KEY
            watchHistoryDao.observeHistory(key).map { list -> list.map { it.toDomain() } }
        }

    override fun observeContinueWatching(): Flow<List<VideoItem>> =
        authManager.activeAccountFlow.flatMapLatest { acc ->
            val key = acc?.email?.lowercase() ?: AppDatabase.GUEST_ACCOUNT_KEY
            watchHistoryDao.observeContinueWatching(key).map { list -> list.map { it.toDomain() } }
        }

    override suspend fun recordPlaybackProgress(video: VideoItem, positionMs: Long) {
        watchHistoryDao.upsertHistory(
            WatchHistoryEntity(
                accountKey = activeAccountKey(),
                videoId = video.id,
                title = video.title,
                channelId = video.channelId,
                channelTitle = video.channelTitle,
                thumbnailUrl = video.thumbnailUrl.ifBlank { video.highResThumbnailUrl },
                durationFormatted = video.durationFormatted,
                durationSeconds = video.durationSeconds,
                viewCount = video.viewCount,
                sourceType = video.sourceType.name,
                directStreamUrl = video.directStreamUrl,
                resumePositionMs = positionMs.coerceAtLeast(0L),
                watchedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    override suspend fun getSavedResumePosition(videoId: String): Long =
        watchHistoryDao.getResumePosition(activeAccountKey(), videoId) ?: 0L

    override suspend fun clearWatchHistory() {
        watchHistoryDao.clearHistory(activeAccountKey())
    }

    override fun observeWatchLater(): Flow<List<VideoItem>> =
        authManager.activeAccountFlow.flatMapLatest { acc ->
            val key = acc?.email?.lowercase() ?: AppDatabase.GUEST_ACCOUNT_KEY
            libraryDao.observeCollectionVideos(key, AppDatabase.WATCH_LATER_COLLECTION)
                .map { list -> list.map { it.toDomain() } }
        }

    override fun observeIsInWatchLater(videoId: String): Flow<Boolean> =
        authManager.activeAccountFlow.flatMapLatest { acc ->
            val key = acc?.email?.lowercase() ?: AppDatabase.GUEST_ACCOUNT_KEY
            libraryDao.observeIsInCollection(key, AppDatabase.WATCH_LATER_COLLECTION, videoId)
        }

    override suspend fun toggleWatchLater(video: VideoItem): Result<Boolean> = runCatching {
        val key = activeAccountKey()
        val exists = libraryDao.observeIsInCollection(key, AppDatabase.WATCH_LATER_COLLECTION, video.id).first()
        if (exists) {
            libraryDao.removeCollectionVideo(key, AppDatabase.WATCH_LATER_COLLECTION, video.id)
            false
        } else {
            libraryDao.upsertCollectionVideo(
                SavedLibraryVideoEntity(
                    accountKey = key,
                    collectionId = AppDatabase.WATCH_LATER_COLLECTION,
                    videoId = video.id,
                    title = video.title,
                    channelId = video.channelId,
                    channelTitle = video.channelTitle,
                    thumbnailUrl = video.thumbnailUrl.ifBlank { video.highResThumbnailUrl },
                    durationFormatted = video.durationFormatted,
                    durationSeconds = video.durationSeconds,
                    viewCount = video.viewCount,
                    sourceType = video.sourceType.name,
                    directStreamUrl = video.directStreamUrl
                )
            )
            true
        }
    }

    override suspend fun syncWatchLaterToYouTubePlaylist(): Result<String> {
        if (authManager.getActiveBearerToken() == null) {
            return Result.failure(ApiCallException("Cần đăng nhập Google OAuth để đồng bộ danh sách Xem sau lên tài khoản YouTube."))
        }
        return wrapApiCall {
            val key = activeAccountKey()
            val localItems = libraryDao.getCollectionVideos(key, AppDatabase.WATCH_LATER_COLLECTION)
                .filter { it.sourceType == PlaybackSourceType.YOUTUBE_IFRAME.name }
            if (localItems.isEmpty()) {
                return@wrapApiCall "Danh sách Xem sau hiện chưa có video YouTube nào để đồng bộ."
            }

            val myPlaylists = api.getPlaylists(mine = true, maxResults = 50).items.orEmpty()
            val targetTitle = "Watch Later (YT Mobile)"
            val targetPlaylistId = myPlaylists.firstOrNull {
                it.snippet?.title.equals(targetTitle, ignoreCase = true)
            }?.id ?: api.createPlaylist(
                request = PlaylistInsertRequest(
                    snippet = PlaylistInsertSnippet(
                        title = targetTitle,
                        description = "Synced Watch Later queue from YT Mobile Android client"
                    ),
                    status = PlaylistStatusDto("private")
                )
            ).id ?: error("Không thể khởi tạo Playlist đồng bộ")

            val existingRemoteVideoIds = api.getPlaylistItems(playlistId = targetPlaylistId, maxResults = 50)
                .items.orEmpty()
                .mapNotNull { it.contentDetails?.videoId ?: it.snippet?.resourceId?.videoId }
                .toSet()

            var syncedCount = 0
            for (item in localItems) {
                if (item.videoId !in existingRemoteVideoIds) {
                    val inserted = api.insertPlaylistItem(
                        request = PlaylistItemInsertRequest(
                            snippet = PlaylistItemInsertSnippet(
                                playlistId = targetPlaylistId,
                                resourceId = ResourceIdDto(kind = "youtube#video", videoId = item.videoId)
                            )
                        )
                    )
                    libraryDao.upsertCollectionVideo(item.copy(syncedRemotePlaylistItemId = inserted.id))
                    syncedCount++
                }
            }
            "Đã đồng bộ $syncedCount video mới lên Playlist riêng tư \"$targetTitle\" trên YouTube."
        }
    }

    override suspend fun getLikedVideos(pageToken: String?): Result<PagedResult<VideoItem>> {
        if (authManager.getActiveBearerToken() == null) {
            return Result.failure(ApiCallException("Đăng nhập Google với quyền OAuth YouTube để xem danh sách Video đã thích."))
        }
        return wrapApiCall {
            val resp = api.getVideos(myRating = "like", maxResults = 20, pageToken = pageToken)
            PagedResult(
                items = resp.items.orEmpty().mapNotNull { it.toDomain() },
                nextPageToken = resp.nextPageToken
            )
        }
    }

    override suspend fun getMyPlaylists(): Result<List<PlaylistInfo>> {
        val key = activeAccountKey()
        val local = libraryDao.observeLocalPlaylists(key).first().map { entity ->
            val items = libraryDao.getCollectionVideos(key, entity.playlistId)
            PlaylistInfo(
                id = entity.playlistId,
                title = entity.title,
                description = entity.description,
                thumbnailUrl = items.firstOrNull()?.thumbnailUrl.orEmpty(),
                channelTitle = "Thư viện cục bộ",
                itemCount = items.size,
                privacyStatus = entity.privacyStatus,
                isLocalOnly = true
            )
        }

        if (authManager.getActiveBearerToken() == null) {
            return Result.success(local)
        }

        return wrapApiCall {
            val remote = api.getPlaylists(mine = true, maxResults = 30).items.orEmpty()
                .mapNotNull { it.toDomain() }
            remote + local
        }.recover { local }
    }

    override fun observeLocalPlaylists(): Flow<List<LocalPlaylistEntity>> =
        authManager.activeAccountFlow.flatMapLatest { acc ->
            val key = acc?.email?.lowercase() ?: AppDatabase.GUEST_ACCOUNT_KEY
            libraryDao.observeLocalPlaylists(key)
        }

    override fun observeLocalPlaylistVideos(playlistId: String): Flow<List<VideoItem>> =
        authManager.activeAccountFlow.flatMapLatest { acc ->
            val key = acc?.email?.lowercase() ?: AppDatabase.GUEST_ACCOUNT_KEY
            libraryDao.observeCollectionVideos(key, playlistId).map { list -> list.map { it.toDomain() } }
        }

    override suspend fun getPlaylistVideos(playlistId: String, isLocal: Boolean): Result<List<VideoItem>> {
        if (isLocal) {
            val items = libraryDao.getCollectionVideos(activeAccountKey(), playlistId).map { it.toDomain() }
            return Result.success(items)
        }
        return wrapApiCall {
            val plItems = api.getPlaylistItems(playlistId = playlistId, maxResults = 35)
            val ids = plItems.items.orEmpty()
                .mapNotNull { it.contentDetails?.videoId ?: it.snippet?.resourceId?.videoId }
                .distinct()
            if (ids.isEmpty()) emptyList()
            else api.getVideos(ids = ids.joinToString(",")).items.orEmpty().mapNotNull { it.toDomain() }
        }
    }

    override suspend fun createPlaylist(
        title: String,
        description: String,
        syncToYouTube: Boolean
    ): Result<PlaylistInfo> {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            return Result.failure(ApiCallException("Tên danh sách phát không được để trống."))
        }
        if (syncToYouTube && authManager.getActiveBearerToken() != null) {
            return wrapApiCall {
                val created = api.createPlaylist(
                    request = PlaylistInsertRequest(
                        snippet = PlaylistInsertSnippet(title = cleanTitle, description = description.trim()),
                        status = PlaylistStatusDto("private")
                    )
                )
                created.toDomain() ?: error("Tạo playlist YouTube thất bại")
            }
        }
        val localId = "local_pl_${UUID.randomUUID().toString().take(8)}"
        val entity = LocalPlaylistEntity(
            playlistId = localId,
            accountKey = activeAccountKey(),
            title = cleanTitle,
            description = description.trim()
        )
        libraryDao.upsertLocalPlaylist(entity)
        return Result.success(
            PlaylistInfo(
                id = localId,
                title = cleanTitle,
                description = description.trim(),
                thumbnailUrl = "",
                channelTitle = "Thư viện cục bộ",
                itemCount = 0,
                privacyStatus = "private",
                isLocalOnly = true
            )
        )
    }

    override suspend fun addVideoToPlaylist(playlist: PlaylistInfo, video: VideoItem): Result<Unit> {
        if (playlist.isLocalOnly) {
            libraryDao.upsertCollectionVideo(
                SavedLibraryVideoEntity(
                    accountKey = activeAccountKey(),
                    collectionId = playlist.id,
                    videoId = video.id,
                    title = video.title,
                    channelId = video.channelId,
                    channelTitle = video.channelTitle,
                    thumbnailUrl = video.thumbnailUrl.ifBlank { video.highResThumbnailUrl },
                    durationFormatted = video.durationFormatted,
                    durationSeconds = video.durationSeconds,
                    viewCount = video.viewCount,
                    sourceType = video.sourceType.name,
                    directStreamUrl = video.directStreamUrl
                )
            )
            return Result.success(Unit)
        }
        if (video.sourceType != PlaybackSourceType.YOUTUBE_IFRAME) {
            return Result.failure(ApiCallException("Luồng mở trực tiếp chỉ lưu được vào Playlist cục bộ hoặc Xem sau; Playlist trên máy chủ YouTube chỉ nhận ID video YouTube."))
        }
        return wrapApiCall {
            api.insertPlaylistItem(
                request = PlaylistItemInsertRequest(
                    snippet = PlaylistItemInsertSnippet(
                        playlistId = playlist.id,
                        resourceId = ResourceIdDto(kind = "youtube#video", videoId = video.id)
                    )
                )
            )
            Unit
        }
    }

    override fun observeOfflineDownloads(): Flow<List<OfflineDownloadEntity>> =
        downloadManager.observeDownloads()

    override fun downloadOpenStreamVideo(video: VideoItem): Result<Unit> =
        downloadManager.enqueueDownload(video)

    override suspend fun removeOfflineDownload(videoId: String) {
        downloadManager.removeDownload(videoId)
    }

    private suspend fun enrichWithOfflineFiles(videos: List<VideoItem>): List<VideoItem> {
        return videos.map { video ->
            val dl = offlineDownloadDao.getDownload(video.id)
            val file = dl?.localFilePath?.takeIf { it.isNotBlank() }?.let(::File)
            if (dl?.status == "COMPLETED" && file?.exists() == true) {
                video.copy(directStreamUrl = file.toURI().toString())
            } else {
                video
            }
        }
    }

    private fun recordVocabulary(videos: List<VideoItem>) {
        videos.forEach { v ->
            if (v.title.isNotBlank()) discoveredVocabulary.add(v.title.take(50))
            v.tags.take(4).forEach { tag -> if (tag.length >= 3) discoveredVocabulary.add(tag) }
        }
    }

    private suspend fun saveFeedCache(cacheKey: String, items: List<VideoItem>) {
        runCatching {
            cachedFeedDao.upsertCache(
                CachedFeedEntity(cacheKey = cacheKey, payloadJson = gson.toJson(items))
            )
        }
    }

    private suspend fun loadFeedCache(cacheKey: String): List<VideoItem>? {
        val raw = cachedFeedDao.getCache(cacheKey)?.payloadJson ?: return null
        return runCatching {
            val type = object : TypeToken<List<VideoItem>>() {}.type
            gson.fromJson<List<VideoItem>>(raw, type)
        }.getOrNull()
    }

    private suspend fun <T> wrapApiCall(block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: ApiCallException) {
            Result.failure(e)
        } catch (t: Throwable) {
            val isConnected = connectivityObserver.readCurrentStatus().isConnected
            val classified = NetworkErrorClassifier.classify(t, isConnected)
            Result.failure(ApiCallException(classified.userMessage, t))
        }
    }

    private suspend fun runApiCall(
        fallbackCacheKey: String?,
        block: suspend () -> PagedResult<VideoItem>
    ): Result<PagedResult<VideoItem>> {
        return try {
            Result.success(block())
        } catch (t: Throwable) {
            if (fallbackCacheKey != null) {
                val cached = loadFeedCache(fallbackCacheKey)
                if (!cached.isNullOrEmpty()) {
                    return Result.success(PagedResult(items = cached, nextPageToken = null, fromCache = true))
                }
            }
            val isConnected = connectivityObserver.readCurrentStatus().isConnected
            val classified = NetworkErrorClassifier.classify(t, isConnected)
            Result.failure(ApiCallException(classified.userMessage, t))
        }
    }

    private fun VideoDto.toDomain(forceShort: Boolean = false): VideoItem? {
        val vid = id ?: return null
        val sn = snippet ?: return null
        val iso = contentDetails?.duration ?: "PT0S"
        val secs = FormatUtils.parseIsoDurationSeconds(iso)
        val isLive = sn.liveBroadcastContent == "live"
        val isShortDetected = forceShort ||
            (secs in 1..61 && (sn.title?.contains("#shorts", ignoreCase = true) == true ||
                sn.description?.contains("#shorts", ignoreCase = true) == true))

        return VideoItem(
            id = vid,
            title = sn.title.orEmpty(),
            description = sn.description.orEmpty(),
            thumbnailUrl = sn.thumbnails?.bestStandardUrl().orEmpty(),
            highResThumbnailUrl = sn.thumbnails?.bestHighResUrl().orEmpty(),
            channelId = sn.channelId.orEmpty(),
            channelTitle = sn.channelTitle.orEmpty(),
            durationIso = iso,
            durationSeconds = secs,
            durationFormatted = FormatUtils.formatDuration(secs, isLive = isLive),
            viewCount = statistics?.viewCount?.toLongOrNull() ?: 0L,
            likeCount = statistics?.likeCount?.toLongOrNull() ?: 0L,
            commentCount = statistics?.commentCount?.toLongOrNull() ?: 0L,
            publishedAt = sn.publishedAt.orEmpty(),
            categoryId = sn.categoryId.orEmpty(),
            tags = sn.tags.orEmpty(),
            isShort = isShortDetected,
            isLive = isLive,
            definition = contentDetails?.definition ?: "hd",
            sourceType = PlaybackSourceType.YOUTUBE_IFRAME
        )
    }

    private fun ChannelDto.toDomain(subscriptionId: String? = null): ChannelInfo? {
        val cid = id ?: return null
        val sn = snippet ?: return null
        return ChannelInfo(
            id = cid,
            title = sn.title.orEmpty(),
            description = sn.description.orEmpty(),
            customUrl = sn.customUrl.orEmpty(),
            avatarUrl = sn.thumbnails?.bestStandardUrl().orEmpty(),
            bannerUrl = brandingSettings?.image?.bannerExternalUrl.orEmpty(),
            subscriberCount = statistics?.subscriberCount?.toLongOrNull() ?: 0L,
            videoCount = statistics?.videoCount?.toLongOrNull() ?: 0L,
            uploadsPlaylistId = contentDetails?.relatedPlaylists?.uploads.orEmpty(),
            subscriptionId = subscriptionId
        )
    }

    private fun PlaylistDto.toDomain(): PlaylistInfo? {
        val pid = id ?: return null
        val sn = snippet ?: return null
        return PlaylistInfo(
            id = pid,
            title = sn.title.orEmpty(),
            description = sn.description.orEmpty(),
            thumbnailUrl = sn.thumbnails?.bestStandardUrl().orEmpty(),
            channelTitle = sn.channelTitle.orEmpty(),
            itemCount = contentDetails?.itemCount ?: 0,
            privacyStatus = status?.privacyStatus ?: "private",
            isLocalOnly = false
        )
    }

    private fun CommentThreadDto.toDomain(): CommentThreadItem? {
        val tid = id ?: return null
        val sn = snippet ?: return null
        val top = sn.topLevelComment?.toDomain() ?: return null
        return CommentThreadItem(
            id = tid,
            videoId = sn.videoId.orEmpty(),
            topLevelComment = top,
            totalReplyCount = sn.totalReplyCount ?: 0,
            canReply = sn.canReply ?: true,
            replies = replies?.comments.orEmpty().mapNotNull { it.toDomain() }
        )
    }

    private fun CommentDto.toDomain(): CommentItem? {
        val cid = id ?: return null
        val sn = snippet ?: return null
        return CommentItem(
            id = cid,
            parentId = sn.parentId,
            authorName = sn.authorDisplayName.orEmpty(),
            authorAvatarUrl = sn.authorProfileImageUrl.orEmpty(),
            authorChannelId = sn.authorChannelId?.value.orEmpty(),
            textDisplay = sn.textDisplay ?: sn.textOriginal.orEmpty(),
            likeCount = sn.likeCount ?: 0L,
            publishedAt = sn.publishedAt.orEmpty()
        )
    }

    private fun WatchHistoryEntity.toDomain(): VideoItem = VideoItem(
        id = videoId,
        title = title,
        description = "",
        thumbnailUrl = thumbnailUrl,
        highResThumbnailUrl = thumbnailUrl,
        channelId = channelId,
        channelTitle = channelTitle,
        durationSeconds = durationSeconds,
        durationFormatted = durationFormatted,
        viewCount = viewCount,
        sourceType = runCatching { PlaybackSourceType.valueOf(sourceType) }
            .getOrDefault(PlaybackSourceType.YOUTUBE_IFRAME),
        directStreamUrl = directStreamUrl,
        resumePositionMs = resumePositionMs
    )

    private fun SavedLibraryVideoEntity.toDomain(): VideoItem = VideoItem(
        id = videoId,
        title = title,
        description = "",
        thumbnailUrl = thumbnailUrl,
        highResThumbnailUrl = thumbnailUrl,
        channelId = channelId,
        channelTitle = channelTitle,
        durationSeconds = durationSeconds,
        durationFormatted = durationFormatted,
        viewCount = viewCount,
        sourceType = runCatching { PlaybackSourceType.valueOf(sourceType) }
            .getOrDefault(PlaybackSourceType.YOUTUBE_IFRAME),
        directStreamUrl = directStreamUrl
    )

    companion object {
        const val CATEGORY_OPEN_MEDIA3 = "open_media3_streams"
    }
}
