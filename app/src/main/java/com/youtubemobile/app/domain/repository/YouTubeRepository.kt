package com.youtubemobile.app.domain.repository

import com.youtubemobile.app.data.local.LocalPlaylistEntity
import com.youtubemobile.app.data.local.OfflineDownloadEntity
import com.youtubemobile.app.domain.model.AbuseReasonItem
import com.youtubemobile.app.domain.model.ChannelInfo
import com.youtubemobile.app.domain.model.CommentItem
import com.youtubemobile.app.domain.model.CommentThreadItem
import com.youtubemobile.app.domain.model.PagedResult
import com.youtubemobile.app.domain.model.PlaylistInfo
import com.youtubemobile.app.domain.model.SearchFilters
import com.youtubemobile.app.domain.model.SearchResultsBundle
import com.youtubemobile.app.domain.model.VideoCategoryItem
import com.youtubemobile.app.domain.model.VideoItem
import com.youtubemobile.app.domain.model.VideoRating
import kotlinx.coroutines.flow.Flow

interface YouTubeRepository {
    fun isYouTubeApiConfigured(): Boolean

    suspend fun getHomeFeed(
        categoryId: String?,
        regionCode: String,
        personalized: Boolean,
        pageToken: String? = null
    ): Result<PagedResult<VideoItem>>

    suspend fun getVideoCategories(regionCode: String): Result<List<VideoCategoryItem>>

    suspend fun getShortsFeed(regionCode: String, pageToken: String? = null): Result<PagedResult<VideoItem>>

    suspend fun getVideoDetails(videoId: String): Result<VideoItem>

    suspend fun getRelatedVideos(video: VideoItem, regionCode: String): Result<List<VideoItem>>

    suspend fun searchContent(
        query: String,
        filters: SearchFilters,
        regionCode: String,
        pageToken: String? = null
    ): Result<SearchResultsBundle>

    suspend fun getSearchSuggestions(prefix: String): List<String>
    fun observeRecentSearches(): Flow<List<String>>
    suspend fun saveSearchQuery(query: String)
    suspend fun deleteSearchQuery(query: String)
    suspend fun clearAllSearches()

    suspend fun getChannelDetails(channelId: String): Result<ChannelInfo>
    suspend fun getChannelUploads(uploadsPlaylistId: String, pageToken: String? = null): Result<PagedResult<VideoItem>>
    suspend fun getSubscribedChannels(pageToken: String? = null): Result<PagedResult<ChannelInfo>>
    suspend fun getSubscriptionVideosFeed(): Result<List<VideoItem>>
    suspend fun toggleSubscription(channel: ChannelInfo): Result<ChannelInfo>

    suspend fun getVideoRating(videoId: String): Result<VideoRating>
    suspend fun rateVideo(videoId: String, rating: VideoRating): Result<Unit>

    suspend fun getComments(
        videoId: String,
        sortByNewest: Boolean,
        pageToken: String? = null
    ): Result<PagedResult<CommentThreadItem>>

    suspend fun getCommentReplies(parentCommentId: String): Result<List<CommentItem>>
    suspend fun postComment(videoId: String, text: String): Result<CommentThreadItem>
    suspend fun replyToComment(parentCommentId: String, text: String): Result<CommentItem>

    suspend fun getAbuseReasons(): Result<List<AbuseReasonItem>>
    suspend fun reportVideo(videoId: String, reasonId: String, note: String): Result<Unit>

    fun observeWatchHistory(): Flow<List<VideoItem>>
    fun observeContinueWatching(): Flow<List<VideoItem>>
    suspend fun recordPlaybackProgress(video: VideoItem, positionMs: Long)
    suspend fun getSavedResumePosition(videoId: String): Long
    suspend fun clearWatchHistory()

    fun observeWatchLater(): Flow<List<VideoItem>>
    fun observeIsInWatchLater(videoId: String): Flow<Boolean>
    suspend fun toggleWatchLater(video: VideoItem): Result<Boolean>
    suspend fun syncWatchLaterToYouTubePlaylist(): Result<String>

    suspend fun getLikedVideos(pageToken: String? = null): Result<PagedResult<VideoItem>>
    suspend fun getMyPlaylists(): Result<List<PlaylistInfo>>
    fun observeLocalPlaylists(): Flow<List<LocalPlaylistEntity>>
    fun observeLocalPlaylistVideos(playlistId: String): Flow<List<VideoItem>>
    suspend fun getPlaylistVideos(playlistId: String, isLocal: Boolean): Result<List<VideoItem>>
    suspend fun createPlaylist(title: String, description: String, syncToYouTube: Boolean): Result<PlaylistInfo>
    suspend fun addVideoToPlaylist(playlist: PlaylistInfo, video: VideoItem): Result<Unit>

    fun observeOfflineDownloads(): Flow<List<OfflineDownloadEntity>>
    fun downloadOpenStreamVideo(video: VideoItem): Result<Unit>
    suspend fun removeOfflineDownload(videoId: String)
}
