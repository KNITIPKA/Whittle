package com.sift.photos.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.MaterialTheme
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.size.Size
import com.sift.photos.data.MediaItem
import com.sift.photos.theme.Motion

/** Above the fetcher's preview cap, so this size is decoded from the original at full quality. */
private const val HD_DECODE_SIDE = 3000

/**
 * A full-size photo that appears INSTANTLY: a small cached thumbnail (memory cache, the system
 * thumbnail store, or the app's JXL cache — all millisecond-fast) renders underneath first,
 * and the full-quality decode fades in over it when ready. For heavy originals — JPEG XL in
 * particular, where a full decode takes seconds — this reads as the photo progressively
 * sharpening instead of a blank card.
 *
 * [hd] adds a third layer decoded from the ORIGINAL at up to [HD_DECODE_SIDE]px (bypassing the
 * preview cache) — driven by the deck's HD button; its progress is reported via [onHdState].
 *
 * Apply zoom/pan via [modifier]; all layers live in the same box so they transform together.
 */
@Composable
internal fun ProgressiveImage(
    item: MediaItem,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    hd: Boolean = false,
    onHdState: ((AsyncImagePainter.State) -> Unit)? = null,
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
        if (hd) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(item.uri)
                    .size(Size(HD_DECODE_SIDE, HD_DECODE_SIDE))
                    .build(),
                contentDescription = null,
                contentScale = contentScale,
                onState = onHdState,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * A softly pulsing overlay for a tile whose thumbnail hasn't been decoded yet, so an empty
 * cell reads as "loading" rather than a broken grey photo. Draw-phase only (the alpha is read
 * inside the graphics layer), so thirty of these cost next to nothing.
 */
@Composable
internal fun LoadingPulse(visible: Boolean, modifier: Modifier = Modifier) {
    if (!visible) return
    val pulse by rememberInfiniteTransition(label = "loadingPulse").animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(650, easing = Motion.Standard),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "loadingPulseAlpha",
    )
    val color = MaterialTheme.colorScheme.surfaceContainerLow
    Box(
        modifier
            .graphicsLayer { alpha = pulse }
            .background(color),
    )
}
