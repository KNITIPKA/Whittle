package com.whittle.photos.ui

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

/**
 * A file size in English units (e.g. "2.7 GB", "53 MB"), built by hand so it never
 * follows the device locale — the app's UI is English, so `Formatter.formatShortFileSize`
 * (which would print "2,7 ГБ" on a Ukrainian phone) is deliberately not used.
 */
internal fun formatSize(bytes: Long): String {
    if (bytes < 1000) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes / 1000.0
    var i = 0
    while (value >= 1000.0 && i < units.lastIndex) {
        value /= 1000.0
        i++
    }
    val text = if (value < 10) String.format(Locale.US, "%.1f", value) else String.format(Locale.US, "%.0f", value)
    return "$text ${units[i]}"
}
