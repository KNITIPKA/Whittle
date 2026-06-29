package com.sift.photos.data

import android.net.Uri

enum class AlbumKind { All, Camera, Screenshots, Folder }

/** A folder (MediaStore bucket) of media, or the synthetic "All media" album. */
data class Album(
    val id: Long,
    val name: String,
    val count: Int,
    val photoCount: Int,
    val videoCount: Int,
    val sizeBytes: Long,
    val coverUri: Uri?,
    val kind: AlbumKind = AlbumKind.Folder,
) {
    val isAll: Boolean get() = kind == AlbumKind.All

    companion object {
        const val ALL_ID = Long.MIN_VALUE
    }
}
