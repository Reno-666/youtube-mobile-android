package com.youtubemobile.app.data.remote

import com.google.gson.JsonParser
import com.youtubemobile.app.domain.model.ChannelInfo
import com.youtubemobile.app.domain.model.PlaybackSourceType
import com.youtubemobile.app.domain.model.VideoCategoryItem
import com.youtubemobile.app.domain.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import javax.xml.parsers.DocumentBuilderFactory

data class PublicRssChannelSpec(
    val channelId: String,
    val title: String,
    val categoryId: String,
    val categoryLabel: String,
    val handle: String = ""
)

/**
 * 100% Official Keyless YouTube Public Atom/RSS Feed & oEmbed Data Source:
 * - Uses official `https://www.youtube.com/feeds/videos.xml?channel_id=...`
 * - Uses official `https://www.youtube.com/oembed?url=...&format=json`
 * Allows live, fresh YouTube videos, thumbnails, views, channels, search, and Shorts to load
 * immediately on first launch WITHOUT requiring a YouTube Data API v3 Key or proxy/scraping.
 */
@Singleton
class YouTubePublicRssDataSource @Inject constructor(
    @Named("mediaOkHttp") private val okHttpClient: OkHttpClient
) {
    val defaultChannels: List<PublicRssChannelSpec> = listOf(
        PublicRssChannelSpec("UCabsTV34JwALXKGMqHpvUiA", "VTV24", CAT_NEWS, "Tin tức VN", "@vtv24"),
        PublicRssChannelSpec("UCEeXA5Tu7n9X5_zkOgGsyww", "Vật Vờ Studio", CAT_TECH, "Công nghệ", "@vatvostudio"),
        PublicRssChannelSpec("UCVHFbqXqoYvEWM1Ddxl0QDg", "Android Developers", CAT_TECH, "Công nghệ", "@AndroidDevelopers"),
        PublicRssChannelSpec("UC_x5XG1OV2P6uZZ5FSM9Ttw", "Google for Developers", CAT_TECH, "Công nghệ", "@GoogleDevelopers"),
        PublicRssChannelSpec("UCBJycsmduvYEL83R_U4JriQ", "Marques Brownlee", CAT_TECH, "Công nghệ", "@mkbhd"),
        PublicRssChannelSpec("UCXuqSBlHAE6Xw-yeJA0Tunw", "Linus Tech Tips", CAT_TECH, "Công nghệ", "@LinusTechTips"),
        PublicRssChannelSpec("UCSJ4gkVC6NrvII8umztf0Ow", "Lofi Girl", CAT_MUSIC, "Âm nhạc", "@LofiGirl"),
        PublicRssChannelSpec("UC-lHJZR3Gqxm24_Vd_AJ5Yw", "PewDiePie", CAT_GAMING, "Trò chơi", "@PewDiePie"),
        PublicRssChannelSpec("UCX6OQ3DkcsbYNE6H8uQQuVA", "MrBeast", CAT_ENTERTAINMENT, "Giải trí", "@MrBeast"),
        PublicRssChannelSpec("UCAuUUnT6oDeKwE6v1NGQxug", "TED", CAT_ENTERTAINMENT, "Giải trí", "@TED"),
        PublicRssChannelSpec("UCBR8-60-B28hp2BmDPdntcQ", "YouTube", CAT_ENTERTAINMENT, "Giải trí", "@YouTube")
    )

    val keylessCategories: List<VideoCategoryItem> = listOf(
        VideoCategoryItem(id = "", title = "Tất cả"),
        VideoCategoryItem(id = CAT_NEWS, title = "Tin tức VN"),
        VideoCategoryItem(id = CAT_TECH, title = "Công nghệ"),
        VideoCategoryItem(id = CAT_MUSIC, title = "Âm nhạc"),
        VideoCategoryItem(id = CAT_GAMING, title = "Trò chơi"),
        VideoCategoryItem(id = CAT_ENTERTAINMENT, title = "Giải trí")
    )

    suspend fun fetchLivePublicFeed(categoryId: String? = null): List<VideoItem> = withContext(Dispatchers.IO) {
        val selectedChannels = if (categoryId.isNullOrBlank()) {
            defaultChannels
        } else {
            defaultChannels.filter { it.categoryId == categoryId }.ifEmpty { defaultChannels }
        }

        coroutineScope {
            selectedChannels.map { spec ->
                async {
                    fetchChannelFeed(spec.channelId, spec.categoryId).take(6)
                }
            }.awaitAll()
                .flatten()
                .distinctBy { it.id }
                .sortedByDescending { it.publishedAt }
        }
    }

    suspend fun fetchChannelFeed(channelId: String, categoryId: String = ""): List<VideoItem> =
        withContext(Dispatchers.IO) {
            val url = "https://www.youtube.com/feeds/videos.xml?channel_id=$channelId"
            runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/atom+xml, application/xml, text/xml")
                    .get()
                    .build()
                okHttpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList()
                    val xml = resp.body?.string().orEmpty()
                    parseAtomFeedXml(xml, fallbackCategoryId = categoryId)
                }
            }.getOrDefault(emptyList())
        }

    suspend fun fetchChannelInfoFromRss(channelId: String): ChannelInfo? = withContext(Dispatchers.IO) {
        val videos = fetchChannelFeed(channelId)
        val first = videos.firstOrNull() ?: return@withContext null
        val known = defaultChannels.firstOrNull { it.channelId == channelId }
        ChannelInfo(
            id = channelId,
            title = first.channelTitle.ifBlank { known?.title ?: channelId },
            description = "Kênh YouTube công khai (đồng bộ trực tiếp qua Official YouTube Atom Feed).",
            customUrl = known?.handle.orEmpty(),
            avatarUrl = first.thumbnailUrl,
            videoCount = videos.size.toLong(),
            uploadsPlaylistId = "rss:$channelId"
        )
    }

    suspend fun fetchVideoByOEmbed(videoId: String): VideoItem? = withContext(Dispatchers.IO) {
        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        val encoded = URLEncoder.encode(watchUrl, "UTF-8")
        val endpoint = "https://www.youtube.com/oembed?url=$encoded&format=json"
        runCatching {
            val req = Request.Builder().url(endpoint).get().build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val raw = resp.body?.string().orEmpty()
                val obj = JsonParser.parseString(raw).asJsonObject
                val title = obj.get("title")?.asString.orEmpty()
                val author = obj.get("author_name")?.asString.orEmpty()
                val thumb = obj.get("thumbnail_url")?.asString
                    ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                VideoItem(
                    id = videoId,
                    title = title.ifBlank { "YouTube Video ($videoId)" },
                    description = "Video YouTube công khai nạp qua Official YouTube oEmbed API.",
                    thumbnailUrl = thumb,
                    highResThumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg",
                    channelId = "",
                    channelTitle = author.ifBlank { "YouTube Creator" },
                    durationFormatted = "YouTube",
                    sourceType = PlaybackSourceType.YOUTUBE_IFRAME,
                    licenseLabel = "YouTube Official Embed"
                )
            }
        }.getOrNull()
    }

    companion object {
        const val CAT_NEWS = "rss_news"
        const val CAT_TECH = "rss_tech"
        const val CAT_MUSIC = "rss_music"
        const val CAT_GAMING = "rss_gaming"
        const val CAT_ENTERTAINMENT = "rss_entertainment"

        fun parseAtomFeedXml(xml: String, fallbackCategoryId: String = ""): List<VideoItem> {
            if (xml.isBlank()) return emptyList()
            val results = mutableListOf<VideoItem>()
            runCatching {
                val factory = DocumentBuilderFactory.newInstance().apply {
                    isNamespaceAware = false
                    isCoalescing = true
                }
                val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
                val entries = doc.getElementsByTagName("entry")
                for (i in 0 until entries.length) {
                    val entry = entries.item(i) as? Element ?: continue
                    val videoId = entry.firstTagText("yt:videoId").ifBlank { entry.firstTagText("videoId") }
                    val channelId = entry.firstTagText("yt:channelId").ifBlank { entry.firstTagText("channelId") }
                    val title = entry.firstTagText("title")
                    val authorName = entry.firstTagText("name")
                    val published = entry.firstTagText("published")
                    val description = entry.firstTagText("media:description").ifBlank { entry.firstTagText("description") }

                    val thumbEl = entry.firstElement("media:thumbnail") ?: entry.firstElement("thumbnail")
                    val thumbnail = thumbEl?.getAttribute("url").orEmpty()
                        .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }

                    val statsEl = entry.firstElement("media:statistics") ?: entry.firstElement("statistics")
                    val views = statsEl?.getAttribute("views")?.toLongOrNull() ?: 0L

                    val ratingEl = entry.firstElement("media:starRating") ?: entry.firstElement("starRating")
                    val likes = ratingEl?.getAttribute("count")?.toLongOrNull() ?: 0L

                    val linkHref = entry.firstElement("link")?.getAttribute("href").orEmpty()
                    val looksShort = linkHref.contains("/shorts/", ignoreCase = true) ||
                        title.contains("#shorts", ignoreCase = true) ||
                        description.contains("#shorts", ignoreCase = true)

                    if (videoId.isNotBlank() && title.isNotBlank()) {
                        results.add(
                            VideoItem(
                                id = videoId,
                                title = title,
                                description = description,
                                thumbnailUrl = thumbnail,
                                highResThumbnailUrl = thumbnail,
                                channelId = channelId,
                                channelTitle = authorName,
                                durationFormatted = if (looksShort) "SHORT" else "YouTube",
                                viewCount = views,
                                likeCount = likes,
                                publishedAt = published,
                                categoryId = fallbackCategoryId,
                                isShort = looksShort,
                                sourceType = PlaybackSourceType.YOUTUBE_IFRAME,
                                licenseLabel = "YouTube Official Feed"
                            )
                        )
                    }
                }
            }
            return results
        }

        private fun Element.firstElement(tagName: String): Element? =
            getElementsByTagName(tagName).item(0) as? Element

        private fun Element.firstTagText(tagName: String): String =
            firstElement(tagName)?.textContent?.trim().orEmpty()
    }
}
