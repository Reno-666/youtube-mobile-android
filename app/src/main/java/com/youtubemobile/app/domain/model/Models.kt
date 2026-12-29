package com.youtubemobile.app.domain.model

enum class PlaybackSourceType {
    /** Official YouTube video played via compliant YouTube IFrame Player API */
    YOUTUBE_IFRAME,
    /** Direct HTTPS DASH / HLS / MP4 or legally downloaded local URI played via Android Media3 ExoPlayer */
    DIRECT_MEDIA3
}

data class SubtitleTrackSpec(
    val languageCode: String,
    val label: String,
    val url: String,
    val mimeType: String = "text/vtt"
)

data class VideoItem(
    val id: String,
    val title: String,
    val description: String,
    val thumbnailUrl: String,
    val highResThumbnailUrl: String,
    val channelId: String,
    val channelTitle: String,
    val channelAvatarUrl: String = "",
    val durationIso: String = "PT0S",
    val durationSeconds: Long = 0L,
    val durationFormatted: String = "0:00",
    val viewCount: Long = 0L,
    val likeCount: Long = 0L,
    val commentCount: Long = 0L,
    val publishedAt: String = "",
    val categoryId: String = "",
    val tags: List<String> = emptyList(),
    val isShort: Boolean = false,
    val isLive: Boolean = false,
    val definition: String = "hd",
    val sourceType: PlaybackSourceType = PlaybackSourceType.YOUTUBE_IFRAME,
    val directStreamUrl: String? = null,
    val subtitles: List<SubtitleTrackSpec> = emptyList(),
    val licenseLabel: String = "YouTube Standard",
    val resumePositionMs: Long = 0L
) {
    val canDownloadLegally: Boolean
        get() = sourceType == PlaybackSourceType.DIRECT_MEDIA3 && !directStreamUrl.isNullOrBlank() && !isLive

    val supportsBackgroundScreenOffPlayback: Boolean
        get() = sourceType == PlaybackSourceType.DIRECT_MEDIA3
}

data class ChannelInfo(
    val id: String,
    val title: String,
    val description: String,
    val customUrl: String = "",
    val avatarUrl: String,
    val bannerUrl: String = "",
    val subscriberCount: Long = 0L,
    val videoCount: Long = 0L,
    val uploadsPlaylistId: String = "",
    val subscriptionId: String? = null
) {
    val isSubscribed: Boolean get() = !subscriptionId.isNullOrBlank()
}

data class PlaylistInfo(
    val id: String,
    val title: String,
    val description: String,
    val thumbnailUrl: String,
    val channelTitle: String,
    val itemCount: Int,
    val privacyStatus: String = "private",
    val isLocalOnly: Boolean = false
)

data class CommentItem(
    val id: String,
    val parentId: String? = null,
    val authorName: String,
    val authorAvatarUrl: String,
    val authorChannelId: String = "",
    val textDisplay: String,
    val likeCount: Long,
    val publishedAt: String
)

data class CommentThreadItem(
    val id: String,
    val videoId: String,
    val topLevelComment: CommentItem,
    val totalReplyCount: Int,
    val canReply: Boolean = true,
    val replies: List<CommentItem> = emptyList()
)

data class GoogleUserAccount(
    val email: String,
    val displayName: String,
    val avatarUrl: String,
    val channelId: String? = null,
    val channelHandle: String? = null,
    val hasYouTubeScope: Boolean = false,
    val lastUsedEpochMs: Long = System.currentTimeMillis()
)

enum class VideoRating(val apiValue: String) {
    LIKE("like"),
    DISLIKE("dislike"),
    NONE("none")
}

data class VideoCategoryItem(
    val id: String,
    val title: String
)

data class AbuseReasonItem(
    val id: String,
    val label: String
)

enum class SearchContentType { VIDEOS, SHORTS, CHANNELS, PLAYLISTS }
enum class SearchSortOrder(val apiValue: String) {
    RELEVANCE("relevance"),
    UPLOAD_DATE("date"),
    VIEW_COUNT("viewCount"),
    RATING("rating")
}
enum class SearchDurationFilter(val apiValue: String?) {
    ANY(null),
    SHORT_UNDER_4M("short"),
    MEDIUM_4_TO_20M("medium"),
    LONG_OVER_20M("long")
}
enum class SearchUploadTimeFilter {
    ANY, TODAY, THIS_WEEK, THIS_MONTH, THIS_YEAR
}

data class SearchFilters(
    val type: SearchContentType = SearchContentType.VIDEOS,
    val order: SearchSortOrder = SearchSortOrder.RELEVANCE,
    val duration: SearchDurationFilter = SearchDurationFilter.ANY,
    val uploadTime: SearchUploadTimeFilter = SearchUploadTimeFilter.ANY
)

data class SearchResultsBundle(
    val videos: List<VideoItem> = emptyList(),
    val channels: List<ChannelInfo> = emptyList(),
    val playlists: List<PlaylistInfo> = emptyList(),
    val nextPageToken: String? = null
)

data class PagedResult<T>(
    val items: List<T>,
    val nextPageToken: String? = null,
    val fromCache: Boolean = false
)

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class AppLanguage(val tag: String, val label: String) {
    VIETNAMESE("vi", "Tiếng Việt"),
    ENGLISH("en", "English")
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val dynamicColor: Boolean = true,
    val language: AppLanguage = AppLanguage.VIETNAMESE,
    val regionCode: String = "VN",
    val autoplayNext: Boolean = true,
    val backgroundPlayForOpenStreams: Boolean = true,
    val preferredMaxQualityWifi: Int = 2160,
    val preferredMaxQualityCellular: Int = 720,
    val activeAccountEmail: String? = null
)

data class NetworkStatus(
    val isConnected: Boolean = true,
    val isWifi: Boolean = true,
    val isCellular: Boolean = false,
    val isMetered: Boolean = false,
    val transportLabel: String = "Wi-Fi"
)

sealed class AppNetworkError(open val userMessage: String) {
    data class Offline(override val userMessage: String = "Không có kết nối Internet. Đang sử dụng dữ liệu đệm.") : AppNetworkError(userMessage)
    data class DnsFailure(override val userMessage: String = "Không thể phân giải tên miền (DNS). Vui lòng kiểm tra kết nối Wi-Fi / 4G.") : AppNetworkError(userMessage)
    data class SslHandshakeFailure(override val userMessage: String = "Lỗi xác thực chứng chỉ bảo mật SSL/TLS. Kết nối đã bị chặn để bảo vệ tài khoản.") : AppNetworkError(userMessage)
    data class Timeout(override val userMessage: String = "Kết nối quá thời gian phản hồi (Timeout). Mạng yếu, vui lòng thử lại.") : AppNetworkError(userMessage)
    data class Unauthorized(override val userMessage: String = "Phiên đăng nhập OAuth đã hết hạn hoặc bị thu hồi. Vui lòng cấp quyền lại.") : AppNetworkError(userMessage)
    data class QuotaOrForbidden(val reason: String, override val userMessage: String) : AppNetworkError(userMessage)
    data class RateLimited(override val userMessage: String = "Máy chủ Google tạm giới hạn tốc độ truy vấn (HTTP 429). Vui lòng đợi ít giây.") : AppNetworkError(userMessage)
    data class ApiKeyMissing(override val userMessage: String = "Chưa cấu hình YouTube Data API v3 Key. Bạn có thể nhập khóa trong Cài đặt hoặc xem ngay các luồng Media3 4K mở.") : AppNetworkError(userMessage)
    data class HttpError(val code: Int, override val userMessage: String) : AppNetworkError(userMessage)
    data class Unknown(override val userMessage: String) : AppNetworkError(userMessage)
}
