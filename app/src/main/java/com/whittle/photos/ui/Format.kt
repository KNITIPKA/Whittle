package com.whittle.photos.ui

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.whittle.photos.data.MediaItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Formats a video duration in milliseconds as m:ss (or h:mm:ss). */
internal fun formatDuration(durationMs: Long): String {
    val totalSeconds = durationMs / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

@Composable
internal fun appLocale(): Locale = LocalConfiguration.current.locales[0] ?: Locale.ENGLISH

/** Use the app's current language for both the decimal separator and the unit label. */
@Composable
internal fun formatSize(bytes: Long): String {
    val context = LocalContext.current
    val locale = appLocale()
    return remember(context, locale, bytes) { Formatter.formatShortFileSize(context, bytes) }
}

@Composable
internal fun mediaCaptionDate(item: MediaItem, includeTime: Boolean = false): String {
    val locale = appLocale()
    return remember(item.dateSeconds, item.displayName, includeTime, locale) {
        if (item.dateSeconds <= 0) {
            item.displayName
        } else {
            val pattern = if (includeTime) "d MMMM yyyy  ·  HH:mm" else "d MMMM yyyy"
            DateTimeFormatter.ofPattern(pattern, locale)
                .withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochSecond(item.dateSeconds))
        }
    }
}
