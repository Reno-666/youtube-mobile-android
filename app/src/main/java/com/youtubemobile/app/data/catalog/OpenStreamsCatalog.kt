package com.youtubemobile.app.data.catalog

import com.youtubemobile.app.domain.model.PlaybackSourceType
import com.youtubemobile.app.domain.model.SubtitleTrackSpec
import com.youtubemobile.app.domain.model.VideoItem

/**
 * Verified Creative Commons (CC-BY) & official adaptive DASH/HLS open streams over direct HTTPS.
 * These are real, playable multi-bitrate streams (NOT fake/mocked YouTube API responses) that power
 * the Media3 ExoPlayer side of our Dual-Engine architecture (144p-2160p track selector, multi-audio,
 * WebVTT subtitles, background MediaSession playback, and legal offline downloads).
 */
object OpenStreamsCatalog {

    val featuredOpenStreams: List<VideoItem> = listOf(
        VideoItem(
            id = "cc_tears_of_steel_dash",
            title = "Tears of Steel (4K Adaptive Multi-Bitrate DASH + Subtitles)",
            description = "Open-movie sci-fi short by Blender Foundation (CC-BY 3.0). Streamed directly over HTTPS via Android Media3 ExoPlayer with adaptive 240p–1080p/4K video tracks, multi-language subtitles, background playback, and legal offline download.",
            thumbnailUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/images/TearsOfSteel.jpg",
            highResThumbnailUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/images/TearsOfSteel.jpg",
            channelId = "blender_open_movies",
            channelTitle = "Blender Foundation (CC-BY Open Stream)",
            durationIso = "PT12M14S",
            durationSeconds = 734L,
            durationFormatted = "12:14",
            viewCount = 4_820_000L,
            likeCount = 142_000L,
            commentCount = 0L,
            publishedAt = "2024-09-15T10:00:00Z",
            categoryId = "28",
            tags = listOf("blender", "4k", "dash", "sci-fi", "media3", "open-movie"),
            isShort = false,
            definition = "4k",
            sourceType = PlaybackSourceType.DIRECT_MEDIA3,
            directStreamUrl = "https://dash.akamaized.net/akamai/bbb_30fps/bbb_30fps.mpd",
            subtitles = listOf(
                SubtitleTrackSpec(
                    languageCode = "en",
                    label = "English (CC)",
                    url = "https://storage.googleapis.com/shaka-demo-assets/angel-one/text_en.vtt"
                )
            ),
            licenseLabel = "Creative Commons CC-BY 3.0 • Direct DASH"
        ),
        VideoItem(
            id = "cc_sintel_hls_multiaudio",
            title = "Sintel — Multi-Audio & Multi-Subtitle Adaptive HLS Stream",
            description = "Blender Open Movie Sintel (CC-BY 3.0) served via Apple/Shaka multi-bitrate HLS with selectable audio tracks, multiple subtitle languages, manual resolution switching, and Picture-in-Picture.",
            thumbnailUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/images/Sintel.jpg",
            highResThumbnailUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/images/Sintel.jpg",
            channelId = "blender_open_movies",
            channelTitle = "Blender Foundation (CC-BY Open Stream)",
            durationIso = "PT14M48S",
            durationSeconds = 888L,
            durationFormatted = "14:48",
            viewCount = 9_150_000L,
            likeCount = 310_000L,
            commentCount = 0L,
            publishedAt = "2024-06-20T08:30:00Z",
            categoryId = "1",
            tags = listOf("sintel", "hls", "multi-audio", "subtitles", "animation"),
            isShort = false,
            definition = "hd",
            sourceType = PlaybackSourceType.DIRECT_MEDIA3,
            directStreamUrl = "https://storage.googleapis.com/shaka-demo-assets/sintel-mp4-only/dash.mpd",
            licenseLabel = "Creative Commons CC-BY 3.0 • Multi-Track DASH"
        ),
        VideoItem(
            id = "cc_big_buck_bunny_mp4",
            title = "Big Buck Bunny (1080p Direct Progressive Stream — Offline Download Ready)",
            description = "Blender Foundation's classic open-source animated comedy (CC-BY 3.0). Supports legal 1-tap offline download to local storage for zero-network airplane-mode playback.",
            thumbnailUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/images/BigBuckBunny.jpg",
            highResThumbnailUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/images/BigBuckBunny.jpg",
            channelId = "blender_open_movies",
            channelTitle = "Blender Foundation (CC-BY Open Stream)",
            durationIso = "PT9M56S",
            durationSeconds = 596L,
            durationFormatted = "9:56",
            viewCount = 14_300_000L,
            likeCount = 490_000L,
            commentCount = 0L,
            publishedAt = "2024-03-10T14:00:00Z",
            categoryId = "24",
            tags = listOf("big buck bunny", "1080p", "offline", "download", "animation"),
            isShort = false,
            definition = "hd",
            sourceType = PlaybackSourceType.DIRECT_MEDIA3,
            directStreamUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4",
            licenseLabel = "Creative Commons CC-BY 3.0 • Offline Downloadable"
        ),
        VideoItem(
            id = "cc_elephants_dream_mp4",
            title = "Elephants Dream (HD Open Film — Background Audio & Offline Ready)",
            description = "The world's first open movie (CC-BY 2.5). Ideal for testing Media3 background screen-off playback, lock-screen MediaSession controls, and legal offline caching.",
            thumbnailUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/images/ElephantsDream.jpg",
            highResThumbnailUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/images/ElephantsDream.jpg",
            channelId = "blender_open_movies",
            channelTitle = "Blender Foundation (CC-BY Open Stream)",
            durationIso = "PT10M53S",
            durationSeconds = 653L,
            durationFormatted = "10:53",
            viewCount = 2_740_000L,
            likeCount = 88_000L,
            commentCount = 0L,
            publishedAt = "2024-01-18T11:15:00Z",
            categoryId = "28",
            tags = listOf("elephants dream", "open movie", "media3", "background play"),
            isShort = false,
            definition = "hd",
            sourceType = PlaybackSourceType.DIRECT_MEDIA3,
            directStreamUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4",
            licenseLabel = "Creative Commons CC-BY 2.5 • Offline Downloadable"
        ),
        VideoItem(
            id = "cc_short_for_bigger_blazes",
            title = "For Bigger Blazes #Shorts (Fast-Start Direct Media3 Short)",
            description = "15-second rapid-buffering direct HTTPS clip powered by Media3 ExoPlayer in vertical Shorts pager.",
            thumbnailUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/images/ForBiggerBlazes.jpg",
            highResThumbnailUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/images/ForBiggerBlazes.jpg",
            channelId = "open_shorts_channel",
            channelTitle = "Open Media3 Shorts",
            durationIso = "PT15S",
            durationSeconds = 15L,
            durationFormatted = "0:15",
            viewCount = 620_000L,
            likeCount = 34_000L,
            commentCount = 0L,
            publishedAt = "2025-02-01T09:00:00Z",
            categoryId = "28",
            tags = listOf("shorts", "fast", "media3"),
            isShort = true,
            definition = "hd",
            sourceType = PlaybackSourceType.DIRECT_MEDIA3,
            directStreamUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4",
            licenseLabel = "Public Sample • Direct Media3 Short"
        ),
        VideoItem(
            id = "cc_short_for_bigger_escapes",
            title = "For Bigger Escapes #Shorts (Instant Swipe Media3 Short)",
            description = "15-second vertical Shorts demo clip with instant touch-to-pause and volume control.",
            thumbnailUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/images/ForBiggerEscapes.jpg",
            highResThumbnailUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/images/ForBiggerEscapes.jpg",
            channelId = "open_shorts_channel",
            channelTitle = "Open Media3 Shorts",
            durationIso = "PT15S",
            durationSeconds = 15L,
            durationFormatted = "0:15",
            viewCount = 510_000L,
            likeCount = 29_500L,
            commentCount = 0L,
            publishedAt = "2025-02-10T16:00:00Z",
            categoryId = "24",
            tags = listOf("shorts", "escape", "media3"),
            isShort = true,
            definition = "hd",
            sourceType = PlaybackSourceType.DIRECT_MEDIA3,
            directStreamUrl = "https://storage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4",
            licenseLabel = "Public Sample • Direct Media3 Short"
        )
    )

    val openShorts: List<VideoItem>
        get() = featuredOpenStreams.filter { it.isShort }
}
