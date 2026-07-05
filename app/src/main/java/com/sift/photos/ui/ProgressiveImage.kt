package com.sift.photos.ui

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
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
import coil3.size.Size
import com.sift.photos.R
import com.sift.photos.data.MediaItem

/** Above the fetcher's preview cap, so this size is decoded from the original at full quality. */
private const val HD_DECODE_SIDE = 3000

/** Whether JPEG XL support is on (the settings switch). Provided app-wide so grids, the deck
 *  and the viewers can all short-circuit .jxl files into a stub the moment it's turned off. */
internal val LocalJxlEnabled = staticCompositionLocalOf { false }

/** True for files the JPEG XL pipeline owns. */
internal val MediaItem.isJxlFile: Boolean
    get() = displayName.endsWith(".jxl", ignoreCase = true)

/**
 * A full-size photo that appears INSTANTLY: a small cached thumbnail (memory cache, the system
 * thumbnail store, or the app's JXL cache — all millisecond-fast) renders underneath first,
 * and the full-quality decode fades in over it when ready. For heavy originals — JPEG XL in
 * particular, where a full decode takes seconds — this reads as the photo progressively
 * sharpening instead of a blank card.
 *
 * With JPEG XL support switched off, a .jxl photo renders as a stub with a hint to enable it
 * in Settings — no image request is fired at all.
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
    if (item.isJxlFile && !LocalJxlEnabled.current) {
        JxlDisabledStub(showHint = true, modifier = modifier.fillMaxSize())
        return
    }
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
 * A softly pulsing overlay for a tile whose thumbnail hasn't been decoded yet, so an empty
 * cell reads as "loading" rather than a broken grey photo. The alpha is derived from the
 * absolute frame clock, so every pulsing tile on screen breathes in perfect sync instead of
 * each running its own out-of-phase animation. Draw-phase only — no recomposition per frame.
 */
@Composable
internal fun LoadingPulse(visible: Boolean, modifier: Modifier = Modifier) {
    if (!visible) return
    val alpha = remember { mutableFloatStateOf(0.35f) }
    LaunchedEffect(Unit) {
        while (true) {
            withInfiniteAnimationFrameMillis { ms ->
                // Shared triangle wave over the global clock: 0.35 → 1 → 0.35 every 1.3 s.
                val phase = (ms % 1300L) / 1300f
                val tri = if (phase < 0.5f) phase * 2f else 2f - phase * 2f
                alpha.floatValue = 0.35f + tri * 0.65f
            }
        }
    }
    val color = MaterialTheme.colorScheme.surfaceContainerLow
    Box(
        modifier
            .graphicsLayer { this.alpha = alpha.floatValue }
            .background(color),
    )
}
