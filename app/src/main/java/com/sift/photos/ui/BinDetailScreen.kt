package com.sift.photos.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.sift.photos.R
import com.sift.photos.SiftViewModel
import com.sift.photos.data.MediaItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BinDetailScreen(viewModel: SiftViewModel, startId: Long, binActions: BinItemActions, onBack: () -> Unit) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val items = ui.marked

    // Close automatically once the bin is empty.
    LaunchedEffect(items.isEmpty()) {
        if (items.isEmpty()) onBack()
    }
    if (items.isEmpty()) return

    val startIndex = remember(startId) { items.indexOfFirst { it.id == startId }.coerceAtLeast(0) }
    val pagerState = rememberPagerState(initialPage = startIndex) { items.size }
    val current = items.getOrNull(pagerState.currentPage)

    var soundEnabled by remember { mutableStateOf(false) }
    // While a photo is pinched in, the pager must not steal the pan as a page swipe.
    var currentScale by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(pagerState.currentPage) { currentScale = 1f }

    // Feed the persistent floating dock the Delete / Restore actions for the photo on screen,
    // rewired whenever you page to a new one, so the same bottom bar drives them (it never
    // slides away — it just morphs into Delete | Restore for this viewer).
    SideEffect {
        binActions.onDelete = { current?.let { viewModel.requestDeletePermanently(it) } }
        binActions.onRestore = { current?.let { viewModel.restoreFromBin(it) } }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                // Clamp the page number: when the current item is deleted, items.size drops a
                // frame before the pager settles, which would otherwise read e.g. "3 of 2".
                title = { Text(stringResource(R.string.bin_detail_position, (pagerState.currentPage + 1).coerceAtMost(items.size), items.size)) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = currentScale <= 1.01f,
            // Compose the neighbouring pages ahead of time so their images are already
            // loading (or loaded) before a swipe starts — paging lands on a ready photo.
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) { page ->
            val item = items.getOrNull(page) ?: return@HorizontalPager
            val isCurrent = page == pagerState.currentPage
            if (item.isVideo) {
                VideoPage(
                    item = item,
                    isCurrent = isCurrent,
                    soundEnabled = soundEnabled,
                    onToggleSound = { soundEnabled = !soundEnabled },
                )
            } else {
                ZoomableImage(
                    item = item,
                    isCurrent = isCurrent,
                    onScaleChanged = { if (isCurrent) currentScale = it },
                )
            }
        }
    }
}

/** A full-screen photo with pinch-to-zoom and pan. While zoomed it swallows drags (so you
 *  pan instead of paging); at 1× it stays out of the way and the pager swipes normally. */
@Composable
internal fun ZoomableImage(item: MediaItem, isCurrent: Boolean, onScaleChanged: (Float) -> Unit, showCaption: Boolean = true) {
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    // A JPEG XL photo starts its full-resolution decode shortly after it becomes the current
    // page — not gated on the user pinching in — so by the time anyone actually zooms it has
    // often already sharpened. The short dwell (same constant the deck card uses) means
    // flicking fast through many pages doesn't queue a decode for every one passed through;
    // the effect is cancelled the moment the page stops being current.
    var hdWanted by remember { mutableStateOf(false) }
    val jxlZoomable = item.isJxlFile && LocalJxlEnabled.current
    LaunchedEffect(isCurrent, jxlZoomable) {
        if (isCurrent && jxlZoomable) {
            delay(HD_AUTO_DWELL_MS)
            hdWanted = true
        }
    }

    // Leaving this page resets it, so flicking back always lands on a clean, un-zoomed photo.
    LaunchedEffect(isCurrent) {
        if (!isCurrent) {
            zoom = 1f
            pan = Offset.Zero
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // The photo fits in the space ABOVE the dock + caption strip, so even a long screenshot
        // is fully visible end-to-end instead of running behind the bottom bar.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(bottom = DockContentHeight + if (showCaption) CaptionReserve else 0.dp)
                .onSizeChanged { boxSize = it }
                .pointerInput(item.id) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (pressed > 1 || zoom > 1f) {
                                zoom = (zoom * event.calculateZoom()).coerceIn(1f, 5f)
                                pan = if (zoom > 1f) {
                                    val panChange = event.calculatePan()
                                    val maxX = boxSize.width * (zoom - 1f) / 2f
                                    val maxY = boxSize.height * (zoom - 1f) / 2f
                                    Offset(
                                        (pan.x + panChange.x).coerceIn(-maxX, maxX),
                                        (pan.y + panChange.y).coerceIn(-maxY, maxY),
                                    )
                                } else {
                                    Offset.Zero
                                }
                                onScaleChanged(zoom)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (zoom <= 1f) {
                            pan = Offset.Zero
                            onScaleChanged(1f)
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            // Instant cached preview underneath, full decode sharpening on top (see ProgressiveImage).
            ProgressiveImage(
                item = item,
                contentDescription = item.displayName,
                hd = hdWanted,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom
                        scaleY = zoom
                        translationX = pan.x
                        translationY = pan.y
                    },
            )
        }
        // Caption in a clean strip just above the dock (on the app background, theme colours),
        // so nothing is ever painted over the photo. Hidden while zoomed in.
        if (showCaption && zoom <= 1.01f) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = DockContentHeight)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                CaptionTexts(
                    item,
                    MaterialTheme.colorScheme.onSurface,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** A full-screen video with the standard scrubber controls. A still thumbnail sits under the
 *  player so there's no blank/stretched flash in the moment before the first frame renders. */
@Composable
internal fun VideoPage(item: MediaItem, isCurrent: Boolean, soundEnabled: Boolean, onToggleSound: () -> Unit, showCaption: Boolean = true) {
    val playback = if (isCurrent) rememberVideoPlaybackState(item.uri, soundEnabled) else null
    Box(modifier = Modifier.fillMaxSize()) {
        // The video fits above the dock + caption/scrubber strip, like the photos do. Without the
        // caption (trash viewer) it only needs room for the dock + the scrubber row.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(bottom = DockContentHeight + if (showCaption) VideoChromeReserve else VideoControlsReserve),
            contentAlignment = Alignment.Center,
        ) {
            // First-frame poster under the player so there's no flash before playback starts.
            ProgressiveImage(
                item = item,
                contentDescription = item.displayName,
                modifier = Modifier.fillMaxSize(),
            )
            if (playback != null) {
                VideoSurface(state = playback, modifier = Modifier.fillMaxSize())
            }
        }
        // Caption + scrubber in a clean strip above the dock, on the app background.
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = DockContentHeight)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            if (showCaption) {
                CaptionTexts(
                    item,
                    MaterialTheme.colorScheme.onSurface,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (playback != null) {
                if (showCaption) Spacer(Modifier.size(2.dp))
                VideoControls(
                    playback = playback,
                    soundEnabled = soundEnabled,
                    onToggleSound = onToggleSound,
                    modifier = Modifier.fillMaxWidth(),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** Date & time the item was taken, then its file name and size. */
@Composable
private fun CaptionTexts(item: MediaItem, primary: Color, secondary: Color) {
    Text(
        text = captionDateTime(item),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Text(
        text = "${item.displayName}   ·   ${formatSize(item.sizeBytes)}",
        style = MaterialTheme.typography.bodyMedium,
        color = secondary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private val CaptionReserve = 68.dp
private val VideoChromeReserve = 116.dp
// Just the scrubber row (no caption) — used by the trash viewer so the video fills more space.
private val VideoControlsReserve = 76.dp

// Built per call with the current default locale so the date follows the app language.
private fun captionDateTime(item: MediaItem): String =
    if (item.dateSeconds > 0) {
        SimpleDateFormat("d MMMM yyyy  ·  HH:mm", Locale.getDefault()).format(Date(item.dateSeconds * 1000))
    } else {
        item.displayName
    }
