package com.whittle.photos.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Size
import com.whittle.photos.R
import com.whittle.photos.data.MediaItem

/** Whether JPEG XL support is on (the settings switch). Provided app-wide so grids, the deck
 *  and the viewers can all short-circuit .jxl files into a stub the moment it's turned off. */
internal val LocalJxlEnabled = staticCompositionLocalOf { false }

/** True for files the JPEG XL pipeline owns. Alias of [MediaItem.isJxl], kept so existing
 *  UI call sites read naturally ("is this a JXL file"). */
internal val MediaItem.isJxlFile: Boolean get() = isJxl

/**
 * A full-size photo that appears INSTANTLY: a small cached thumbnail (memory cache, the system
 * thumbnail store, or the app's JXL cache — all millisecond-fast) renders underneath first,
 * and the full-quality decode fades in over it when ready. For heavy originals this reads as the
 * photo progressively sharpening instead of a blank card.
 *
 * That two-layer behaviour is what the name promises and it is real again: at some point this had
 * been reduced to a single request, so a photo that took a second or more to decode left the card
 * showing nothing but its blurred backdrop until it landed.
 *
 * Both requests are ordinary [AsyncImage]s, so Coil cancels them when the card leaves composition
 * — backing out of the deck abandons an in-flight decode rather than letting it run on.
 *
 * JPEG XL photos decode exactly once, at native resolution (see MediaStoreThumbnailFetcher):
 * the native decoder pays the same cost regardless of the requested size, so there's no
 * separate "preview" vs "HD" pass to ask for — this one full-size layer already is the best
 * quality there is. [onFullState] reports its [AsyncImagePainter.State] (e.g. to fire a
 * one-shot completion pulse/haptic when a real decode, not a cache hit, lands).
 *
 * With JPEG XL support switched off, a .jxl photo renders as a stub with a hint to enable it
 * in Settings — no image request is fired at all.
 *
 * Apply zoom/pan via [modifier]; both layers live in the same box so they transform together.
 */
@Composable
internal fun ProgressiveImage(
    item: MediaItem,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    targetSize: Size? = null,
    onFullState: ((AsyncImagePainter.State) -> Unit)? = null,
) {
    if (item.isJxlFile && !LocalJxlEnabled.current) {
        JxlDisabledStub(showHint = true, modifier = modifier.fillMaxSize())
        return
    }
    val context = LocalContext.current

    // Layer 1: a thumbnail-sized request. Kept at or below the fetcher's thumbnail threshold on
    // purpose, so it is answered by the system thumbnail store — measured at 8-19 ms even for a
    // 125 MB PNG — or, more often, straight from the memory cache the grid already filled. This is
    // what puts the photo on screen the instant the card appears.
    val previewRequest = remember(item.uri) {
        ImageRequest.Builder(context)
            .data(item.uri)
            .size(Size(PreviewPx, PreviewPx))
            .build()
    }

    // Layer 2: the real thing, drawn over the preview and cross-faded in when it lands. For an
    // ordinary photo that is a few tens of milliseconds later and invisible; for a pathological
    // one it is a second or so, during which you are looking at a soft version of the right photo
    // rather than an empty card.
    val fullRequest = remember(item.uri, item.isJxlFile, targetSize) {
        ImageRequest.Builder(context)
            .data(item.uri)
            .apply {
                if (item.isJxlFile) {
                    size(Size(1280, 1280))
                } else if (targetSize != null) {
                    size(targetSize)
                }
            }
            .crossfade(true)
            .build()
    }

    Box(modifier) {
        AsyncImage(
            model = previewRequest,
            contentDescription = null,
            contentScale = contentScale,
            modifier = Modifier.matchParentSize(),
        )
        // Left mounted underneath rather than swapped out once the full image arrives: it is the
        // same photo at the same aspect ratio, so it sits exactly behind, and keeping it means the
        // cross-fade never reveals an empty card mid-transition.
        AsyncImage(
            model = fullRequest,
            contentDescription = contentDescription,
            contentScale = contentScale,
            onState = onFullState,
            modifier = Modifier.matchParentSize(),
        )
    }
}

/**
 * Size of the instant preview layer. Must stay at or under the image fetcher's thumbnail threshold
 * so it takes the system-thumbnail fast path instead of decoding the original.
 */
private const val PreviewPx = 1024

/**
 * What a .jxl file shows while JPEG XL support is off: a quiet ".JXL" tag (grid tiles), plus
 * a hint to enable it in Settings on the full-size surfaces ([showHint]). Deliberately fires
 * no image request, so disabled JXL costs the scroll nothing at all.
 */
@Composable
internal fun JxlDisabledStub(showHint: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = ".JXL",
                style = if (showHint) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (showHint) {
                Text(
                    text = stringResource(R.string.jxl_disabled_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
        }
    }
}

/**
 * The placeholder behind a tile whose thumbnail hasn't been decoded yet, so an empty cell reads as
 * "loading" rather than a broken grey photo.
 *
 * Deliberately static. This used to pulse via an `infiniteRepeatable` animation — but that runs
 * **per un-loaded tile**, so a fast fling through un-cached photos had twenty-plus independent
 * animations each invalidating their own frame, at precisely the moment the frame budget is
 * tightest and the decoder is already saturated. Animating placeholders make scrolling worse in
 * exactly the situation they exist to reassure you about. A flat fill costs nothing, and the fast
 * gallery apps (ReFra included) all draw a plain colour here.
 */
@Composable
internal fun LoadingPulse(visible: Boolean, modifier: Modifier = Modifier) {
    if (!visible) return
    val color = MaterialTheme.colorScheme.surfaceContainerLow
    Box(modifier.background(color))
}
