package com.youtubemobile.app

import com.youtubemobile.app.data.catalog.OpenStreamsCatalog
import com.youtubemobile.app.data.network.NetworkErrorClassifier
import com.youtubemobile.app.data.network.SmartRetryInterceptor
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
        assertTrue(NetworkErrorClassifier.classify(SSLHandshakeException(" Untrusted cert")) is AppNetworkError.SslHandshakeFailure)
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

            // Must throw IOException because MockWebServer default URL is cleartext http://
            client.newCall(Request.Builder().url(server.url("/youtube/v3/videos")).build()).execute()
        }
    }

    @Test
    fun `Dual-Engine policy guard enforces YouTube ToS vs legal Creative Commons direct streams`() {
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

        val openDirectVideo = OpenStreamsCatalog.featuredOpenStreams.first()
        assertEquals(PlaybackSourceType.DIRECT_MEDIA3, openDirectVideo.sourceType)
        assertTrue(openDirectVideo.canDownloadLegally)
        assertTrue(openDirectVideo.supportsBackgroundScreenOffPlayback)
        assertTrue(openDirectVideo.directStreamUrl!!.startsWith("https://"))
    }
}
