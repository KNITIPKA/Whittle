package com.sift.photos.data

import android.net.Uri

/** A single image or video from the device's media store. */
data class MediaItem(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val bucketId: Long,
    val bucketName: String?,
    val dateAddedSeconds: Long,
    val sizeBytes: Long,
    val isVideo: Boolean,
    /** Video duration in milliseconds; 0 for images. */
    val durationMs: Long,
)
