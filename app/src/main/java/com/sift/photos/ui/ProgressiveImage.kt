package com.sift.photos.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Size
import com.sift.photos.data.MediaItem

/**
 * A full-size photo that appears INSTANTLY: a small cached thumbnail (memory cache, the system
 * thumbnail store, or the app's JXL cache — all millisecond-fast) renders underneath first,
 * and the full-quality decode fades in over it when ready. For heavy originals — JPEG XL in
 * particular, where a full decode takes seconds — this reads as the photo progressively
 * sharpening instead of a blank card.
 *
 * Apply zoom/pan via [modifier]; both layers live in the same box so they transform together.
 */
@Composable
internal fun ProgressiveImage(
    item: MediaItem,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
) {
    val context = LocalContext.current
    Box(modifier) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(item.uri)
                .size(Size(512, 512))
                .build(),
            contentDescription = null,
            contentScale = contentScale,
            modifier = Modifier.fillMaxSize(),
        )
        AsyncImage(
            model = item.uri,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
