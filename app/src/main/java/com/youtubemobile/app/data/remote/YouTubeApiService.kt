package com.youtubemobile.app.data.remote

import com.youtubemobile.app.data.remote.dto.AbuseReasonDto
import com.youtubemobile.app.data.remote.dto.ChannelDto
import com.youtubemobile.app.data.remote.dto.CommentDto
import com.youtubemobile.app.data.remote.dto.CommentReplyInsertRequest
import com.youtubemobile.app.data.remote.dto.CommentThreadDto
import com.youtubemobile.app.data.remote.dto.CommentThreadInsertRequest
import com.youtubemobile.app.data.remote.dto.PlaylistDto
import com.youtubemobile.app.data.remote.dto.PlaylistInsertRequest
import com.youtubemobile.app.data.remote.dto.PlaylistItemDto
import com.youtubemobile.app.data.remote.dto.PlaylistItemInsertRequest
import com.youtubemobile.app.data.remote.dto.SearchItemDto
import com.youtubemobile.app.data.remote.dto.SubscriptionDto
import com.youtubemobile.app.data.remote.dto.SubscriptionInsertRequest
import com.youtubemobile.app.data.remote.dto.VideoCategoryDto
import com.youtubemobile.app.data.remote.dto.VideoDto
import com.youtubemobile.app.data.remote.dto.VideoRatingItemDto
import com.youtubemobile.app.data.remote.dto.VideoReportAbuseRequest
import com.youtubemobile.app.data.remote.dto.YouTubeListResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

interface YouTubeApiService {

    @GET("videos")
    suspend fun getVideos(
        @Query("part") part: String = "snippet,contentDetails,statistics",
        @Query("chart") chart: String? = null,
        @Query("id") ids: String? = null,
        @Query("myRating") myRating: String? = null,
        @Query("regionCode") regionCode: String? = null,
        @Query("videoCategoryId") videoCategoryId: String? = null,
        @Query("maxResults") maxResults: Int = 20,
        @Query("pageToken") pageToken: String? = null
    ): YouTubeListResponse<VideoDto>

    @GET("videoCategories")
    suspend fun getVideoCategories(
        @Query("part") part: String = "snippet",
        @Query("regionCode") regionCode: String = "VN",
        @Query("hl") hl: String = "vi_VN"
    ): YouTubeListResponse<VideoCategoryDto>

    @GET("search")
    suspend fun search(
        @Query("part") part: String = "snippet",
        @Query("q") query: String? = null,
        @Query("type") type: String? = "video",
        @Query("order") order: String = "relevance",
        @Query("videoDuration") videoDuration: String? = null,
        @Query("publishedAfter") publishedAfter: String? = null,
        @Query("channelId") channelId: String? = null,
        @Query("videoCategoryId") videoCategoryId: String? = null,
        @Query("regionCode") regionCode: String? = null,
        @Query("maxResults") maxResults: Int = 20,
        @Query("pageToken") pageToken: String? = null
    ): YouTubeListResponse<SearchItemDto>

    @GET("channels")
    suspend fun getChannels(
        @Query("part") part: String = "snippet,statistics,contentDetails,brandingSettings",
        @Query("id") ids: String? = null,
        @Query("mine") mine: Boolean? = null,
        @Query("maxResults") maxResults: Int = 25
    ): YouTubeListResponse<ChannelDto>

    @GET("subscriptions")
    suspend fun getSubscriptions(
        @Query("part") part: String = "snippet,contentDetails",
        @Query("mine") mine: Boolean = true,
        @Query("forChannelId") forChannelId: String? = null,
        @Query("maxResults") maxResults: Int = 25,
        @Query("pageToken") pageToken: String? = null
    ): YouTubeListResponse<SubscriptionDto>

    @POST("subscriptions")
    suspend fun subscribeChannel(
        @Query("part") part: String = "snippet",
        @Body request: SubscriptionInsertRequest
    ): SubscriptionDto

    @DELETE("subscriptions")
    suspend fun unsubscribeChannel(
        @Query("id") subscriptionId: String
    ): Response<Unit>

    @POST("videos/rate")
    suspend fun rateVideo(
        @Query("id") videoId: String,
        @Query("rating") rating: String
    ): Response<Unit>

    @GET("videos/getRating")
    suspend fun getVideoRating(
        @Query("id") videoIds: String
    ): YouTubeListResponse<VideoRatingItemDto>

    @GET("commentThreads")
    suspend fun getCommentThreads(
        @Query("part") part: String = "snippet,replies",
        @Query("videoId") videoId: String,
        @Query("order") order: String = "relevance",
        @Query("textFormat") textFormat: String = "plainText",
        @Query("maxResults") maxResults: Int = 25,
        @Query("pageToken") pageToken: String? = null
    ): YouTubeListResponse<CommentThreadDto>

    @GET("comments")
    suspend fun getCommentReplies(
        @Query("part") part: String = "snippet",
        @Query("parentId") parentId: String,
        @Query("textFormat") textFormat: String = "plainText",
        @Query("maxResults") maxResults: Int = 25,
        @Query("pageToken") pageToken: String? = null
    ): YouTubeListResponse<CommentDto>

    @POST("commentThreads")
    suspend fun postTopLevelComment(
        @Query("part") part: String = "snippet",
        @Body request: CommentThreadInsertRequest
    ): CommentThreadDto

    @POST("comments")
    suspend fun postCommentReply(
        @Query("part") part: String = "snippet",
        @Body request: CommentReplyInsertRequest
    ): CommentDto

    @GET("playlists")
    suspend fun getPlaylists(
        @Query("part") part: String = "snippet,contentDetails,status",
        @Query("mine") mine: Boolean? = null,
        @Query("channelId") channelId: String? = null,
        @Query("id") ids: String? = null,
        @Query("maxResults") maxResults: Int = 25,
        @Query("pageToken") pageToken: String? = null
    ): YouTubeListResponse<PlaylistDto>

    @POST("playlists")
    suspend fun createPlaylist(
        @Query("part") part: String = "snippet,status",
        @Body request: PlaylistInsertRequest
    ): PlaylistDto

    @DELETE("playlists")
    suspend fun deletePlaylist(
        @Query("id") playlistId: String
    ): Response<Unit>

    @GET("playlistItems")
    suspend fun getPlaylistItems(
        @Query("part") part: String = "snippet,contentDetails",
        @Query("playlistId") playlistId: String,
        @Query("maxResults") maxResults: Int = 25,
        @Query("pageToken") pageToken: String? = null
    ): YouTubeListResponse<PlaylistItemDto>

    @POST("playlistItems")
    suspend fun insertPlaylistItem(
        @Query("part") part: String = "snippet",
        @Body request: PlaylistItemInsertRequest
    ): PlaylistItemDto

    @DELETE("playlistItems")
    suspend fun deletePlaylistItem(
        @Query("id") playlistItemId: String
    ): Response<Unit>

    @GET("videoAbuseReportReasons")
    suspend fun getAbuseReasons(
        @Query("part") part: String = "snippet",
        @Query("hl") hl: String = "vi"
    ): YouTubeListResponse<AbuseReasonDto>

    @POST("videos/reportAbuse")
    suspend fun reportVideoAbuse(
        @Body request: VideoReportAbuseRequest
    ): Response<Unit>
}
