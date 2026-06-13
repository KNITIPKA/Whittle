package com.sift.photos.data

import android.net.Uri

/** A single photo from the device's media store. */
data class PhotoItem(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val bucketName: String?,
    val dateAddedSeconds: Long,
    val sizeBytes: Long,
)
