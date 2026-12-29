package com.youtubemobile.app.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.youtubemobile.app.data.network.NetworkConnectivityObserver
import com.youtubemobile.app.domain.model.VideoItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

data class VideoQualityOption(
    val id: String,
    val label: String,
    val height: Int, // 0 = Auto ABR
    val groupIndex: Int = -1,
    val trackIndex: Int = -1
)

data class MediaTrackOption(
    val id: String,
    val label: String,
    val language: String?,
    val groupIndex: Int = -1,
    val trackIndex: Int = -1
)

@Singleton
@OptIn(UnstableApi::class)
class Media3PlayerManager @Inject constructor(
    @ApplicationContext private val context: Context,
    @Named("mediaOkHttp") private val mediaOkHttpClient: OkHttpClient,
    private val connectivityObserver: NetworkConnectivityObserver
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val trackSelector: DefaultTrackSelector = DefaultTrackSelector(context).apply {
        setParameters(buildUponParameters().setForceHighestSupportedBitrate(false))
    }

    private val simpleCache: SimpleCache by lazy {
        val cacheFolder = File(context.cacheDir, "media3_video_stream_cache")
        SimpleCache(
            cacheFolder,
            LeastRecentlyUsedCacheEvictor(200L * 1024L * 1024L),
            StandaloneDatabaseProvider(context)
        )
    }

    val exoPlayer: ExoPlayer by lazy {
        val okHttpFactory = OkHttpDataSource.Factory(mediaOkHttpClient)
        val upstreamFactory = DefaultDataSource.Factory(context, okHttpFactory)
        val cacheDataSourceFactory = CacheDataSource.Factory()
            .setCache(simpleCache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        ExoPlayer.Builder(context)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(context)
                    .setDataSourceFactory(cacheDataSourceFactory)
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()
    }

    private var pendingNetworkRecovery = false
    private var manualQualityLocked = false

    init {
        exoPlayer.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
                ) {
                    pendingNetworkRecovery = true
                }
            }
        })

        // Automatic adaptive bitrate cap & seamless reconnection on Wi-Fi <-> 4G/5G transition
        scope.launch {
            connectivityObserver.status.collectLatest { netStatus ->
                if (!manualQualityLocked) {
                    val maxAutoHeight = if (netStatus.isCellular || netStatus.isMetered) 720 else 2160
                    trackSelector.setParameters(
                        trackSelector.buildUponParameters()
                            .setMaxVideoSize(Int.MAX_VALUE, maxAutoHeight)
                    )
                }
                if (netStatus.isConnected && pendingNetworkRecovery) {
                    pendingNetworkRecovery = false
                    val resumePos = exoPlayer.currentPosition
                    exoPlayer.prepare()
                    if (resumePos > 0) exoPlayer.seekTo(resumePos)
                    exoPlayer.playWhenReady = true
                }
            }
        }
    }

    fun loadDirectVideo(video: VideoItem, startPositionMs: Long = 0L, autoPlay: Boolean = true) {
        val url = video.directStreamUrl ?: return
        pendingNetworkRecovery = false

        val subtitleConfigs = video.subtitles.map { sub ->
            val mime = when {
                sub.url.endsWith(".srt", true) -> MimeTypes.APPLICATION_SUBRIP
                sub.url.endsWith(".ttml", true) -> MimeTypes.APPLICATION_TTML
                else -> MimeTypes.TEXT_VTT
            }
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(mime)
                .setLanguage(sub.languageCode)
                .setLabel(sub.label)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
        }

        val mediaItemBuilder = MediaItem.Builder()
            .setMediaId(video.id)
            .setUri(Uri.parse(url))
            .setSubtitleConfigurations(subtitleConfigs)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(video.title)
                    .setArtist(video.channelTitle)
                    .setArtworkUri(
                        video.highResThumbnailUrl.ifBlank { video.thumbnailUrl }
                            .takeIf { it.isNotBlank() }
                            ?.let(Uri::parse)
                    )
                    .build()
            )

        when {
            url.endsWith(".mpd", ignoreCase = true) ->
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
            url.endsWith(".m3u8", ignoreCase = true) ->
                mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }

        exoPlayer.setMediaItem(mediaItemBuilder.build(), startPositionMs.coerceAtLeast(0L))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = autoPlay
    }

    fun inspectVideoQualities(tracks: Tracks): List<VideoQualityOption> {
        val autoOption = VideoQualityOption(id = "auto", label = "Auto (Adaptive)", height = 0)
        val discovered = mutableListOf<VideoQualityOption>()

        tracks.groups.forEachIndexed { groupIdx, group ->
            if (group.type == C.TRACK_TYPE_VIDEO) {
                for (trackIdx in 0 until group.length) {
                    if (group.isTrackSupported(trackIdx)) {
                        val format = group.getTrackFormat(trackIdx)
                        val h = format.height
                        if (h > 0) {
                            val badge = when {
                                h >= 2160 -> "${h}p 4K"
                                h >= 1440 -> "${h}p QHD"
                                h >= 1080 -> "${h}p FHD"
                                h >= 720 -> "${h}p HD"
                                else -> "${h}p"
                            }
                            discovered.add(
                                VideoQualityOption(
                                    id = "track_${groupIdx}_${trackIdx}_$h",
                                    label = badge,
                                    height = h,
                                    groupIndex = groupIdx,
                                    trackIndex = trackIdx
                                )
                            )
                        }
                    }
                }
            }
        }

        val uniqueDiscovered = discovered
            .distinctBy { it.height }
            .sortedByDescending { it.height }

        if (uniqueDiscovered.size > 1) {
            return listOf(autoOption) + uniqueDiscovered
        }

        // Standard preset caps (144p..2160p) when manifest hasn't exposed multi-rendition groups yet
        return listOf(
            autoOption,
            VideoQualityOption("cap_2160", "2160p 4K", 2160),
            VideoQualityOption("cap_1440", "1440p QHD", 1440),
            VideoQualityOption("cap_1080", "1080p FHD", 1080),
            VideoQualityOption("cap_720", "720p HD", 720),
            VideoQualityOption("cap_480", "480p", 480),
            VideoQualityOption("cap_360", "360p", 360),
            VideoQualityOption("cap_240", "240p", 240),
            VideoQualityOption("cap_144", "144p", 144)
        )
    }

    fun applyVideoQuality(option: VideoQualityOption) {
        val builder = trackSelector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)

        if (option.height <= 0) {
            manualQualityLocked = false
            val isMetered = connectivityObserver.readCurrentStatus().isMetered
            builder.setMaxVideoSize(Int.MAX_VALUE, if (isMetered) 720 else 2160)
                .setMinVideoSize(0, 0)
        } else {
            manualQualityLocked = true
            val groups = exoPlayer.currentTracks.groups
            if (option.groupIndex in groups.indices && option.trackIndex >= 0) {
                val mediaTrackGroup = groups[option.groupIndex].mediaTrackGroup
                if (option.trackIndex < mediaTrackGroup.length) {
                    builder.addOverride(TrackSelectionOverride(mediaTrackGroup, option.trackIndex))
                }
            }
            builder.setMaxVideoSize(Int.MAX_VALUE, option.height)
        }
        trackSelector.setParameters(builder)
    }

    fun inspectSubtitleTracks(tracks: Tracks): List<MediaTrackOption> {
        val options = mutableListOf(
            MediaTrackOption(id = "off", label = "Tắt phụ đề (Off)", language = null)
        )
        tracks.groups.forEachIndexed { groupIdx, group ->
            if (group.type == C.TRACK_TYPE_TEXT) {
                for (trackIdx in 0 until group.length) {
                    if (group.isTrackSupported(trackIdx)) {
                        val fmt = group.getTrackFormat(trackIdx)
                        val label = fmt.label ?: fmt.language?.uppercase() ?: "Track ${trackIdx + 1}"
                        options.add(
                            MediaTrackOption(
                                id = "sub_${groupIdx}_$trackIdx",
                                label = label,
                                language = fmt.language,
                                groupIndex = groupIdx,
                                trackIndex = trackIdx
                            )
                        )
                    }
                }
            }
        }
        return options
    }

    fun applySubtitleTrack(option: MediaTrackOption) {
        val builder = trackSelector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)

        if (option.id == "off") {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            val groups = exoPlayer.currentTracks.groups
            if (option.groupIndex in groups.indices && option.trackIndex >= 0) {
                val tg = groups[option.groupIndex].mediaTrackGroup
                if (option.trackIndex < tg.length) {
                    builder.addOverride(TrackSelectionOverride(tg, option.trackIndex))
                }
            } else if (!option.language.isNullOrBlank()) {
                builder.setPreferredTextLanguage(option.language)
            }
        }
        trackSelector.setParameters(builder)
    }

    fun inspectAudioTracks(tracks: Tracks): List<MediaTrackOption> {
        val options = mutableListOf<MediaTrackOption>()
        tracks.groups.forEachIndexed { groupIdx, group ->
            if (group.type == C.TRACK_TYPE_AUDIO) {
                for (trackIdx in 0 until group.length) {
                    if (group.isTrackSupported(trackIdx)) {
                        val fmt = group.getTrackFormat(trackIdx)
                        val lang = fmt.language?.uppercase() ?: "DEFAULT"
                        val channels = if (fmt.channelCount > 0) "${fmt.channelCount}ch" else ""
                        val label = listOfNotNull(fmt.label, lang, channels.takeIf { it.isNotEmpty() })
                            .distinct()
                            .joinToString(" • ")
                        options.add(
                            MediaTrackOption(
                                id = "aud_${groupIdx}_$trackIdx",
                                label = label,
                                language = fmt.language,
                                groupIndex = groupIdx,
                                trackIndex = trackIdx
                            )
                        )
                    }
                }
            }
        }
        return options.ifEmpty {
            listOf(MediaTrackOption(id = "aud_default", label = "Mặc định (Original Audio)", language = null))
        }
    }

    fun applyAudioTrack(option: MediaTrackOption) {
        val groups = exoPlayer.currentTracks.groups
        val builder = trackSelector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        if (option.groupIndex in groups.indices && option.trackIndex >= 0) {
            val tg = groups[option.groupIndex].mediaTrackGroup
            if (option.trackIndex < tg.length) {
                builder.addOverride(TrackSelectionOverride(tg, option.trackIndex))
            }
        }
        trackSelector.setParameters(builder)
    }
}
