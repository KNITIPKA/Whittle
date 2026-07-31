package com.whittle.photos.data

import android.net.Uri
import androidx.compose.runtime.Immutable

/** A single image or video from the device's media store. */
// @Immutable lets Compose skip re-rendering thumbnails/cards whose item didn't change —
// without it, the platform Uri field makes the class "unstable" and every list cell
// re-composes on unrelated state changes (including every frame of a card drag).
@Immutable
data class MediaItem(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val bucketId: Long,
    val bucketName: String?,
    /** The photo/video's best-known date, for sorting, grouping and captions. Prefers
     *  MediaStore's DATE_TAKEN (from EXIF); when that's unavailable — always true for JPEG
     *  XL, which nothing on the platform can read metadata from — falls back to a date
     *  parsed from a camera-style filename, and only then to DATE_ADDED (when a file was
     *  copied onto the device, not when it was actually captured). */
    val dateSeconds: Long,
    val sizeBytes: Long,
    val isVideo: Boolean,
    /** Video duration in milliseconds; 0 for images. */
    val durationMs: Long,
    /** For items in the system trash: when they expire (≈ deletion time + 30 days), so
     *  sorting by this descending = most recently deleted first. 0 for live items. */
    val dateExpiresSeconds: Long = 0L,
    /**
     * True for JPEG XL files — the one format nothing on the platform can decode, so the app's
     * own decoder + caches handle it (and it can be switched off entirely in settings).
     *
     * A stored field, not a computed `get()`. Every grid tile and every deck card consults this
     * several times per composition, and as a getter each of those was a fresh case-insensitive
     * suffix comparison. It depends only on the file name, so it is resolved once when the item is
     * read out of MediaStore.
     */
    val isJxl: Boolean = displayName.endsWith(".jxl", ignoreCase = true),
)
