package com.whittle.photos.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

internal enum class MediaAccess { None, Limited, Full }

internal fun Context.mediaAccess(): MediaAccess {
    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    val photos = granted(Manifest.permission.READ_MEDIA_IMAGES)
    val videos = granted(Manifest.permission.READ_MEDIA_VIDEO)
    if (photos && videos) return MediaAccess.Full

    val selected = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
    return if (photos || videos || selected) MediaAccess.Limited else MediaAccess.None
}
