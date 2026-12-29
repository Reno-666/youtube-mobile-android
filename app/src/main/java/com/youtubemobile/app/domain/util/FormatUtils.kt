package com.youtubemobile.app.domain.util

import com.youtubemobile.app.domain.model.SearchUploadTimeFilter
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale

object FormatUtils {

    private val isoDurationRegex =
        Regex("^P(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?$")

    fun parseIsoDurationSeconds(iso: String?): Long {
        if (iso.isNullOrBlank() || iso == "P0D") return 0L
        val match = isoDurationRegex.matchEntire(iso.trim()) ?: return 0L
        val days = match.groupValues[1].toLongOrNull() ?: 0L
        val hours = match.groupValues[2].toLongOrNull() ?: 0L
        val minutes = match.groupValues[3].toLongOrNull() ?: 0L
        val seconds = match.groupValues[4].toLongOrNull() ?: 0L
        return days * 86_400L + hours * 3_600L + minutes * 60L + seconds
    }

    fun formatDuration(seconds: Long, isLive: Boolean = false): String {
        if (isLive) return "LIVE"
        if (seconds <= 0L) return "0:00"
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hrs > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%d:%02d", mins, secs)
        }
    }

    fun formatPositionMs(positionMs: Long): String {
        val safeSeconds = (positionMs.coerceAtLeast(0L)) / 1000L
        return formatDuration(safeSeconds)
    }

    fun formatCompactCount(count: Long, languageTag: String = "vi"): String {
        val isVi = languageTag.startsWith("vi", ignoreCase = true)
        return when {
            count >= 1_000_000_000L -> {
                val v = count / 1_000_000_000.0
                if (isVi) String.format(Locale.US, "%.1f T", v) else String.format(Locale.US, "%.1fB", v)
            }
            count >= 1_000_000L -> {
                val v = count / 1_000_000.0
                if (isVi) String.format(Locale.US, "%.1f Tr", v) else String.format(Locale.US, "%.1fM", v)
            }
            count >= 1_000L -> {
                val v = count / 1_000.0
                if (isVi) String.format(Locale.US, "%.1f N", v) else String.format(Locale.US, "%.1fK", v)
            }
            else -> count.toString()
        }
    }

    fun formatRelativeTime(isoInstant: String?, languageTag: String = "vi", now: Instant = Instant.now()): String {
        if (isoInstant.isNullOrBlank()) return ""
        val published = runCatching { Instant.parse(isoInstant) }.getOrNull() ?: return isoInstant.take(10)
        val delta = Duration.between(published, now)
        val isVi = languageTag.startsWith("vi", ignoreCase = true)
        if (delta.isNegative || delta.toMinutes() < 1) {
            return if (isVi) "Vừa xong" else "Just now"
        }
        val minutes = delta.toMinutes()
        if (minutes < 60) return if (isVi) "$minutes phút trước" else "${minutes}m ago"
        val hours = delta.toHours()
        if (hours < 24) return if (isVi) "$hours giờ trước" else "${hours}h ago"
        val days = delta.toDays()
        if (days < 30) return if (isVi) "$days ngày trước" else "${days}d ago"
        val months = days / 30
        if (months < 12) return if (isVi) "$months tháng trước" else "${months}mo ago"
        val years = days / 365
        return if (isVi) "$years năm trước" else "${years}y ago"
    }

    fun publishedAfterIso(filter: SearchUploadTimeFilter, now: Instant = Instant.now()): String? {
        return when (filter) {
            SearchUploadTimeFilter.ANY -> null
            SearchUploadTimeFilter.TODAY -> now.minus(1, ChronoUnit.DAYS).toString()
            SearchUploadTimeFilter.THIS_WEEK -> now.minus(7, ChronoUnit.DAYS).toString()
            SearchUploadTimeFilter.THIS_MONTH -> now.minus(30, ChronoUnit.DAYS).toString()
            SearchUploadTimeFilter.THIS_YEAR -> now.minus(365, ChronoUnit.DAYS).toString()
        }
    }

    fun extractYouTubeVideoId(urlOrId: String): String? {
        val clean = urlOrId.trim()
        if (Regex("^[A-Za-z0-9_-]{11}$").matches(clean)) return clean
        val patterns = listOf(
            Regex("[?&]v=([A-Za-z0-9_-]{11})"),
            Regex("youtu\\.be/([A-Za-z0-9_-]{11})"),
            Regex("youtube\\.com/shorts/([A-Za-z0-9_-]{11})"),
            Regex("youtube\\.com/embed/([A-Za-z0-9_-]{11})")
        )
        for (p in patterns) {
            p.find(clean)?.groupValues?.getOrNull(1)?.let { return it }
        }
        return null
    }
}
