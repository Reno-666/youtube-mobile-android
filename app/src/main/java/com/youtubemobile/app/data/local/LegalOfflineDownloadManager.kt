package com.youtubemobile.app.data.local

import android.content.Context
import com.youtubemobile.app.domain.model.PlaybackSourceType
import com.youtubemobile.app.domain.model.VideoItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

/**
 * Legal Offline Download Manager:
 * - Strictly enforces Google/YouTube policy: only downloads direct Creative Commons / open-licensed
 *   progressive streams (`PlaybackSourceType.DIRECT_MEDIA3` MP4 streams), NEVER scrapes or downloads
 *   YouTube proprietary video streams.
 */
@Singleton
class LegalOfflineDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    @Named("mediaOkHttp") private val okHttpClient: OkHttpClient,
    private val downloadDao: OfflineDownloadDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun observeDownloads(): Flow<List<OfflineDownloadEntity>> = downloadDao.observeDownloads()

    fun enqueueDownload(video: VideoItem): Result<Unit> {
        if (video.sourceType != PlaybackSourceType.DIRECT_MEDIA3 || video.directStreamUrl.isNullOrBlank()) {
            return Result.failure(
                IllegalStateException(
                    "Theo Điều khoản Dịch vụ của YouTube, không được phép tải tệp thô của video YouTube. Tính năng tải xuống ngoại tuyến chỉ mở cho các luồng trực tiếp có giấy phép mở (Creative Commons / Direct MP4)."
                )
            )
        }
        val url = video.directStreamUrl
        if (url.endsWith(".mpd", ignoreCase = true) || url.endsWith(".m3u8", ignoreCase = true)) {
            return Result.failure(
                IllegalStateException("Luồng adaptive manifest (.mpd/.m3u8) được phát trực tuyến kèm Media3 SimpleCache; tải tệp độc lập hỗ trợ các nguồn Direct MP4 Creative Commons.")
            )
        }

        val dir = File(context.filesDir, "legal_downloads").apply { mkdirs() }
        val targetFile = File(dir, "${video.id.replace(Regex("[^A-Za-z0-9_-]"), "_")}.mp4")

        scope.launch {
            downloadDao.upsertDownload(
                OfflineDownloadEntity(
                    videoId = video.id,
                    title = video.title,
                    channelTitle = video.channelTitle,
                    thumbnailUrl = video.thumbnailUrl,
                    durationFormatted = video.durationFormatted,
                    durationSeconds = video.durationSeconds,
                    localFilePath = targetFile.absolutePath,
                    fileSizeBytes = 0L,
                    licenseLabel = video.licenseLabel,
                    status = "DOWNLOADING",
                    progressPercent = 0
                )
            )

            runCatching {
                val request = Request.Builder().url(url).get().build()
                okHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("HTTP ${response.code}")
                    }
                    val body = response.body ?: error("Empty response body")
                    val total = body.contentLength()
                    var downloaded = 0L
                    var lastReportedPct = 0

                    body.byteStream().use { input ->
                        FileOutputStream(targetFile).use { output ->
                            val buffer = ByteArray(32 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                if (total > 0) {
                                    val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 99)
                                    if (pct - lastReportedPct >= 5) {
                                        lastReportedPct = pct
                                        downloadDao.upsertDownload(
                                            OfflineDownloadEntity(
                                                videoId = video.id,
                                                title = video.title,
                                                channelTitle = video.channelTitle,
                                                thumbnailUrl = video.thumbnailUrl,
                                                durationFormatted = video.durationFormatted,
                                                durationSeconds = video.durationSeconds,
                                                localFilePath = targetFile.absolutePath,
                                                fileSizeBytes = downloaded,
                                                licenseLabel = video.licenseLabel,
                                                status = "DOWNLOADING",
                                                progressPercent = pct
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }

                    downloadDao.upsertDownload(
                        OfflineDownloadEntity(
                            videoId = video.id,
                            title = video.title,
                            channelTitle = video.channelTitle,
                            thumbnailUrl = video.thumbnailUrl,
                            durationFormatted = video.durationFormatted,
                            durationSeconds = video.durationSeconds,
                            localFilePath = targetFile.absolutePath,
                            fileSizeBytes = targetFile.length(),
                            licenseLabel = video.licenseLabel,
                            status = "COMPLETED",
                            progressPercent = 100
                        )
                    )
                }
            }.onFailure {
                targetFile.delete()
                downloadDao.upsertDownload(
                    OfflineDownloadEntity(
                        videoId = video.id,
                        title = video.title,
                        channelTitle = video.channelTitle,
                        thumbnailUrl = video.thumbnailUrl,
                        durationFormatted = video.durationFormatted,
                        durationSeconds = video.durationSeconds,
                        localFilePath = "",
                        fileSizeBytes = 0L,
                        licenseLabel = video.licenseLabel,
                        status = "FAILED",
                        progressPercent = 0
                    )
                )
            }
        }
        return Result.success(Unit)
    }

    suspend fun removeDownload(videoId: String) {
        val existing = downloadDao.getDownload(videoId)
        if (existing != null && existing.localFilePath.isNotBlank()) {
            runCatching { File(existing.localFilePath).delete() }
        }
        downloadDao.deleteDownload(videoId)
    }
}
