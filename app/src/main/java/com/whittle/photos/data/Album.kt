package com.whittle.photos.data

import android.net.Uri
import androidx.compose.runtime.Immutable

enum class AlbumKind { All, Camera, Screenshots, Folder }

/** A folder (MediaStore bucket) of media, or the synthetic "All media" album. */
// @Immutable: same reasoning as MediaItem — keeps album cards skippable for Compose.
@Immutable
data class Album(
    val id: Long,
    val name: String,
    val count: Int,
    val photoCount: Int,
    val videoCount: Int,
    val sizeBytes: Long,
    val coverUri: Uri?,
    /** Whether the cover photo is a JPEG XL file, so the home screen can show the ".JXL"
     *  placeholder (instead of a blank tile) when JXL support is switched off. */
    val coverIsJxl: Boolean = false,
    val kind: AlbumKind = AlbumKind.Folder,
) {
    val isAll: Boolean get() = kind == AlbumKind.All

    companion object {
        const val ALL_ID = Long.MIN_VALUE
    }
}
