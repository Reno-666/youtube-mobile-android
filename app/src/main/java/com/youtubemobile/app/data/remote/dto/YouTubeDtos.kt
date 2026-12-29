package com.youtubemobile.app.data.remote.dto

import com.google.gson.annotations.SerializedName

data class YouTubeListResponse<T>(
    @SerializedName("nextPageToken") val nextPageToken: String? = null,
    @SerializedName("pageInfo") val pageInfo: PageInfoDto? = null,
    @SerializedName("items") val items: List<T>? = emptyList()
)

data class PageInfoDto(
    @SerializedName("totalResults") val totalResults: Int? = 0,
    @SerializedName("resultsPerPage") val resultsPerPage: Int? = 0
)

data class ThumbnailDto(
    @SerializedName("url") val url: String? = null,
    @SerializedName("width") val width: Int? = null,
    @SerializedName("height") val height: Int? = null
)

data class ThumbnailsDto(
    @SerializedName("default") val default: ThumbnailDto? = null,
    @SerializedName("medium") val medium: ThumbnailDto? = null,
    @SerializedName("high") val high: ThumbnailDto? = null,
    @SerializedName("standard") val standard: ThumbnailDto? = null,
    @SerializedName("maxres") val maxres: ThumbnailDto? = null
) {
    fun bestStandardUrl(): String =
        high?.url ?: medium?.url ?: standard?.url ?: default?.url.orEmpty()

    fun bestHighResUrl(): String =
        maxres?.url ?: standard?.url ?: high?.url ?: medium?.url ?: default?.url.orEmpty()
}

data class VideoDto(
    @SerializedName("id") val id: String? = null,
    @SerializedName("snippet") val snippet: VideoSnippetDto? = null,
    @SerializedName("contentDetails") val contentDetails: VideoContentDetailsDto? = null,
    @SerializedName("statistics") val statistics: VideoStatisticsDto? = null
)

data class VideoSnippetDto(
    @SerializedName("publishedAt") val publishedAt: String? = null,
    @SerializedName("channelId") val channelId: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("thumbnails") val thumbnails: ThumbnailsDto? = null,
    @SerializedName("channelTitle") val channelTitle: String? = null,
    @SerializedName("tags") val tags: List<String>? = null,
    @SerializedName("categoryId") val categoryId: String? = null,
    @SerializedName("liveBroadcastContent") val liveBroadcastContent: String? = null
)

data class VideoContentDetailsDto(
    @SerializedName("duration") val duration: String? = null,
    @SerializedName("dimension") val dimension: String? = null,
    @SerializedName("definition") val definition: String? = null,
    @SerializedName("caption") val caption: String? = null
)

data class VideoStatisticsDto(
    @SerializedName("viewCount") val viewCount: String? = null,
    @SerializedName("likeCount") val likeCount: String? = null,
    @SerializedName("commentCount") val commentCount: String? = null
)

data class SearchItemDto(
    @SerializedName("id") val id: SearchIdDto? = null,
    @SerializedName("snippet") val snippet: VideoSnippetDto? = null
)

data class SearchIdDto(
    @SerializedName("kind") val kind: String? = null,
    @SerializedName("videoId") val videoId: String? = null,
    @SerializedName("channelId") val channelId: String? = null,
    @SerializedName("playlistId") val playlistId: String? = null
)

data class VideoCategoryDto(
    @SerializedName("id") val id: String? = null,
    @SerializedName("snippet") val snippet: VideoCategorySnippetDto? = null
)

data class VideoCategorySnippetDto(
    @SerializedName("title") val title: String? = null,
    @SerializedName("assignable") val assignable: Boolean? = null
)

data class ChannelDto(
    @SerializedName("id") val id: String? = null,
    @SerializedName("snippet") val snippet: ChannelSnippetDto? = null,
    @SerializedName("statistics") val statistics: ChannelStatisticsDto? = null,
    @SerializedName("contentDetails") val contentDetails: ChannelContentDetailsDto? = null,
    @SerializedName("brandingSettings") val brandingSettings: ChannelBrandingDto? = null
)

data class ChannelSnippetDto(
    @SerializedName("title") val title: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("customUrl") val customUrl: String? = null,
    @SerializedName("thumbnails") val thumbnails: ThumbnailsDto? = null
)

data class ChannelStatisticsDto(
    @SerializedName("subscriberCount") val subscriberCount: String? = null,
    @SerializedName("videoCount") val videoCount: String? = null
)

data class ChannelContentDetailsDto(
    @SerializedName("relatedPlaylists") val relatedPlaylists: RelatedPlaylistsDto? = null
)

data class RelatedPlaylistsDto(
    @SerializedName("likes") val likes: String? = null,
    @SerializedName("uploads") val uploads: String? = null
)

data class ChannelBrandingDto(
    @SerializedName("image") val image: ChannelBannerImageDto? = null
)

data class ChannelBannerImageDto(
    @SerializedName("bannerExternalUrl") val bannerExternalUrl: String? = null
)

data class SubscriptionDto(
    @SerializedName("id") val id: String? = null,
    @SerializedName("snippet") val snippet: SubscriptionSnippetDto? = null
)

data class SubscriptionSnippetDto(
    @SerializedName("title") val title: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("resourceId") val resourceId: ResourceIdDto? = null,
    @SerializedName("thumbnails") val thumbnails: ThumbnailsDto? = null
)

data class ResourceIdDto(
    @SerializedName("kind") val kind: String = "youtube#channel",
    @SerializedName("channelId") val channelId: String? = null,
    @SerializedName("videoId") val videoId: String? = null
)

data class SubscriptionInsertRequest(
    @SerializedName("snippet") val snippet: SubscriptionInsertSnippet
)

data class SubscriptionInsertSnippet(
    @SerializedName("resourceId") val resourceId: ResourceIdDto
)

data class VideoRatingItemDto(
    @SerializedName("videoId") val videoId: String? = null,
    @SerializedName("rating") val rating: String? = null
)

data class CommentThreadDto(
    @SerializedName("id") val id: String? = null,
    @SerializedName("snippet") val snippet: CommentThreadSnippetDto? = null,
    @SerializedName("replies") val replies: CommentRepliesDto? = null
)

data class CommentThreadSnippetDto(
    @SerializedName("videoId") val videoId: String? = null,
    @SerializedName("topLevelComment") val topLevelComment: CommentDto? = null,
    @SerializedName("canReply") val canReply: Boolean? = true,
    @SerializedName("totalReplyCount") val totalReplyCount: Int? = 0
)

data class CommentRepliesDto(
    @SerializedName("comments") val comments: List<CommentDto>? = null
)

data class CommentDto(
    @SerializedName("id") val id: String? = null,
    @SerializedName("snippet") val snippet: CommentSnippetDto? = null
)

data class CommentSnippetDto(
    @SerializedName("videoId") val videoId: String? = null,
    @SerializedName("parentId") val parentId: String? = null,
    @SerializedName("textDisplay") val textDisplay: String? = null,
    @SerializedName("textOriginal") val textOriginal: String? = null,
    @SerializedName("authorDisplayName") val authorDisplayName: String? = null,
    @SerializedName("authorProfileImageUrl") val authorProfileImageUrl: String? = null,
    @SerializedName("authorChannelId") val authorChannelId: AuthorChannelIdDto? = null,
    @SerializedName("likeCount") val likeCount: Long? = 0L,
    @SerializedName("publishedAt") val publishedAt: String? = null
)

data class AuthorChannelIdDto(
    @SerializedName("value") val value: String? = null
)

data class CommentThreadInsertRequest(
    @SerializedName("snippet") val snippet: CommentThreadInsertSnippet
)

data class CommentThreadInsertSnippet(
    @SerializedName("videoId") val videoId: String,
    @SerializedName("topLevelComment") val topLevelComment: TopLevelCommentBody
)

data class TopLevelCommentBody(
    @SerializedName("snippet") val snippet: CommentTextBody
)

data class CommentTextBody(
    @SerializedName("textOriginal") val textOriginal: String
)

data class CommentReplyInsertRequest(
    @SerializedName("snippet") val snippet: CommentReplyInsertSnippet
)

data class CommentReplyInsertSnippet(
    @SerializedName("parentId") val parentId: String,
    @SerializedName("textOriginal") val textOriginal: String
)

data class PlaylistDto(
    @SerializedName("id") val id: String? = null,
    @SerializedName("snippet") val snippet: PlaylistSnippetDto? = null,
    @SerializedName("contentDetails") val contentDetails: PlaylistContentDetailsDto? = null,
    @SerializedName("status") val status: PlaylistStatusDto? = null
)

data class PlaylistSnippetDto(
    @SerializedName("title") val title: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("channelTitle") val channelTitle: String? = null,
    @SerializedName("thumbnails") val thumbnails: ThumbnailsDto? = null
)

data class PlaylistContentDetailsDto(
    @SerializedName("itemCount") val itemCount: Int? = 0
)

data class PlaylistStatusDto(
    @SerializedName("privacyStatus") val privacyStatus: String? = "private"
)

data class PlaylistInsertRequest(
    @SerializedName("snippet") val snippet: PlaylistInsertSnippet,
    @SerializedName("status") val status: PlaylistStatusDto = PlaylistStatusDto("private")
)

data class PlaylistInsertSnippet(
    @SerializedName("title") val title: String,
    @SerializedName("description") val description: String = ""
)

data class PlaylistItemDto(
    @SerializedName("id") val id: String? = null,
    @SerializedName("snippet") val snippet: PlaylistItemSnippetDto? = null,
    @SerializedName("contentDetails") val contentDetails: PlaylistItemContentDetailsDto? = null
)

data class PlaylistItemSnippetDto(
    @SerializedName("playlistId") val playlistId: String? = null,
    @SerializedName("title") val title: String? = null,
    @SerializedName("description") val description: String? = null,
    @SerializedName("channelId") val channelId: String? = null,
    @SerializedName("channelTitle") val channelTitle: String? = null,
    @SerializedName("videoOwnerChannelId") val videoOwnerChannelId: String? = null,
    @SerializedName("videoOwnerChannelTitle") val videoOwnerChannelTitle: String? = null,
    @SerializedName("thumbnails") val thumbnails: ThumbnailsDto? = null,
    @SerializedName("resourceId") val resourceId: ResourceIdDto? = null,
    @SerializedName("publishedAt") val publishedAt: String? = null
)

data class PlaylistItemContentDetailsDto(
    @SerializedName("videoId") val videoId: String? = null,
    @SerializedName("videoPublishedAt") val videoPublishedAt: String? = null
)

data class PlaylistItemInsertRequest(
    @SerializedName("snippet") val snippet: PlaylistItemInsertSnippet
)

data class PlaylistItemInsertSnippet(
    @SerializedName("playlistId") val playlistId: String,
    @SerializedName("resourceId") val resourceId: ResourceIdDto
)

data class AbuseReasonDto(
    @SerializedName("id") val id: String? = null,
    @SerializedName("snippet") val snippet: AbuseReasonSnippetDto? = null
)

data class AbuseReasonSnippetDto(
    @SerializedName("label") val label: String? = null
)

data class VideoReportAbuseRequest(
    @SerializedName("videoId") val videoId: String,
    @SerializedName("reasonId") val reasonId: String,
    @SerializedName("comments") val comments: String? = null
)
