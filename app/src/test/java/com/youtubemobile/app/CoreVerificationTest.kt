package com.youtubemobile.app

import com.youtubemobile.app.data.auth.GoogleAuthManager
import com.youtubemobile.app.data.catalog.OpenStreamsCatalog
import com.youtubemobile.app.data.network.NetworkErrorClassifier
import com.youtubemobile.app.data.network.SmartRetryInterceptor
import com.youtubemobile.app.data.remote.YouTubePublicRssDataSource
import com.youtubemobile.app.domain.model.AppNetworkError
import com.youtubemobile.app.domain.model.PlaybackSourceType
import com.youtubemobile.app.domain.model.VideoItem
import com.youtubemobile.app.domain.util.FormatUtils
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class CoreVerificationTest {

    @Test
    fun `parse ISO-8601 durations and format timestamps accurately`() {
        assertEquals(3755L, FormatUtils.parseIsoDurationSeconds("PT1H2M35S"))
        assertEquals("1:02:35", FormatUtils.formatDuration(3755L))
        assertEquals(45L, FormatUtils.parseIsoDurationSeconds("PT45S"))
        assertEquals("0:45", FormatUtils.formatDuration(45L))
        assertEquals("LIVE", FormatUtils.formatDuration(0L, isLive = true))
    }

    @Test
    fun `extract YouTube video IDs from watch, short, and youtu_be deep links`() {
        assertEquals(
            "dQw4w9WgXcQ",
            FormatUtils.extractYouTubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=15s")
        )
        assertEquals(
            "abc123XYZ_-",
            FormatUtils.extractYouTubeVideoId("https://youtu.be/abc123XYZ_-")
        )
        assertEquals(
            "shortID9876",
            FormatUtils.extractYouTubeVideoId("https://www.youtube.com/shorts/shortID9876")
        )
    }

    @Test
    fun `classify DNS, SSL, Timeout, 401, 403 quotaExceeded, and 429 accurately`() {
        assertTrue(NetworkErrorClassifier.classify(UnknownHostException("googleapis.com")) is AppNetworkError.DnsFailure)
        assertTrue(NetworkErrorClassifier.classify(SSLHandshakeException("Untrusted cert")) is AppNetworkError.SslHandshakeFailure)
        assertTrue(NetworkErrorClassifier.classify(SocketTimeoutException("Read timed out")) is AppNetworkError.Timeout)
        assertTrue(NetworkErrorClassifier.classify(IOException("down"), isConnected = false) is AppNetworkError.Offline)

        val quotaJson = """
            {
              "error": {
                "code": 403,
                "message": "The request cannot be completed because you have exceeded your quota.",
                "errors": [{ "reason": "quotaExceeded" }]
              }
            }
        """.trimIndent()
        val classified403 = NetworkErrorClassifier.classifyHttp(403, quotaJson)
        assertTrue(classified403 is AppNetworkError.QuotaOrForbidden)
        assertEquals("quotaExceeded", (classified403 as AppNetworkError.QuotaOrForbidden).reason)

        assertTrue(NetworkErrorClassifier.classifyHttp(401, null) is AppNetworkError.Unauthorized)
        assertTrue(NetworkErrorClassifier.classifyHttp(429, null) is AppNetworkError.RateLimited)
    }

    @Test(expected = IOException::class)
    fun `SmartRetryInterceptor blocks non-HTTPS cleartext requests`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
            server.start()
            val client = OkHttpClient.Builder()
                .addInterceptor(SmartRetryInterceptor(maxRetries = 2, initialBackoffMs = 10L))
                .build()

            client.newCall(Request.Builder().url(server.url("/youtube/v3/videos")).build()).execute()
        }
    }

    @Test
    fun `OpenStreamsCatalog contains zero deprecated gtv-videos-bucket URLs and enforces policy`() {
        val youtubeEmbedVideo = VideoItem(
            id = "dQw4w9WgXcQ",
            title = "Official YouTube Video",
            description = "",
            thumbnailUrl = "",
            highResThumbnailUrl = "",
            channelId = "ch1",
            channelTitle = "Channel",
            sourceType = PlaybackSourceType.YOUTUBE_IFRAME
        )
        assertFalse(youtubeEmbedVideo.canDownloadLegally)
        assertFalse(youtubeEmbedVideo.supportsBackgroundScreenOffPlayback)

        assertTrue(OpenStreamsCatalog.featuredOpenStreams.isNotEmpty())
        OpenStreamsCatalog.featuredOpenStreams.forEach { item ->
            assertEquals(PlaybackSourceType.DIRECT_MEDIA3, item.sourceType)
            assertTrue(item.canDownloadLegally)
            assertTrue(item.supportsBackgroundScreenOffPlayback)
            assertTrue(item.directStreamUrl!!.startsWith("https://"))
            assertTrue(item.thumbnailUrl.startsWith("https://"))
            assertFalse("Must not use deprecated 403 gtv-videos-bucket", item.directStreamUrl.contains("gtv-videos-bucket"))
            assertFalse("Must not use deprecated 403 gtv-videos-bucket", item.thumbnailUrl.contains("gtv-videos-bucket"))
        }
    }

    @Test
    fun `parse official YouTube Atom RSS XML feed accurately`() {
        val sampleXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <feed xmlns:yt="http://www.youtube.com/xml/schemas/2015" xmlns:media="http://search.yahoo.com/mrss/" xmlns="http://www.w3.org/2005/Atom">
              <entry>
                <yt:videoId>2wvRG12xP1c</yt:videoId>
                <yt:channelId>UC_x5XG1OV2P6uZZ5FSM9Ttw</yt:channelId>
                <title>Hardware hacking with Gemini</title>
                <link rel="alternate" href="https://www.youtube.com/watch?v=2wvRG12xP1c"/>
                <author><name>Google for Developers</name></author>
                <published>2026-12-23T20:00:01+00:00</published>
                <media:group>
                  <media:thumbnail url="https://i3.ytimg.com/vi/2wvRG12xP1c/hqdefault.jpg" width="480" height="360"/>
                  <media:description>Demo description text</media:description>
                  <media:community>
                    <media:starRating count="1298" average="5.00"/>
                    <media:statistics views="144890"/>
                  </media:community>
                </media:group>
              </entry>
            </feed>
        """.trimIndent()

        val parsed = YouTubePublicRssDataSource.parseAtomFeedXml(sampleXml, "rss_tech")
        assertEquals(1, parsed.size)
        val v = parsed.first()
        assertEquals("2wvRG12xP1c", v.id)
        assertEquals("UC_x5XG1OV2P6uZZ5FSM9Ttw", v.channelId)
        assertEquals("Google for Developers", v.channelTitle)
        assertEquals("https://i3.ytimg.com/vi/2wvRG12xP1c/hqdefault.jpg", v.thumbnailUrl)
        assertEquals(144_890L, v.viewCount)
        assertEquals(1_298L, v.likeCount)
        assertEquals(PlaybackSourceType.YOUTUBE_IFRAME, v.sourceType)
    }

    @Test
    fun `OAuth loopback query parser decodes authorization code and state`() {
        val parsed = GoogleAuthManager.parseQueryParams("state=abc123&code=4%2F0AfJohXm&scope=openid+email")
        assertEquals("abc123", parsed["state"])
        assertEquals("4/0AfJohXm", parsed["code"])
        assertEquals("openid email", parsed["scope"])
    }
}
