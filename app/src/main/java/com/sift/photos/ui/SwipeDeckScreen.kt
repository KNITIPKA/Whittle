package com.sift.photos.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Hd
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.size.Size
import com.sift.photos.R
import com.sift.photos.SiftViewModel
import com.sift.photos.data.MediaItem
import com.sift.photos.theme.DeleteRed
import com.sift.photos.theme.FavoriteGold
import com.sift.photos.theme.KeepGreen
import com.sift.photos.theme.Motion
import com.sift.photos.theme.SiftShapeScale
import com.sift.photos.theme.StampTextStyle
import com.sift.photos.theme.deleteContainer
import com.sift.photos.theme.deleteOnContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val CardShape = RoundedCornerShape(30.dp)

/** Whether cards draw the blurred "lightbox" backdrop (a deck setting). */
private val LocalDeckBlur = staticCompositionLocalOf { true }

/** Media ids the user flipped to full-quality HD. Process-wide (not per-card state), so
 *  closing and reopening a card — or the whole deck — keeps the photo in HD and the button
 *  green. Tapping the green button removes the id, dropping back to the preview. */
private val hdEnabledIds = mutableStateMapOf<Long, Boolean>()

/** How long a JPEG XL photo must stay on screen (top card, or the current viewer page) before
 *  its full-resolution decode starts automatically. Short enough that anything the user
 *  actually looks at gets a head start before they could physically begin a pinch; long
 *  enough that flicking fast through a stack/pager never queues a decode for something only
 *  glimpsed for a frame. Shared with BinDetailScreen's ZoomableImage. */
internal const val HD_AUTO_DWELL_MS = 220L

/** The deck body's three faces; transitions between them cross-dissolve. */
private enum class DeckPhase { Loading, Cards, Finished }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeDeckScreen(
    viewModel: SiftViewModel,
    deckActions: DeckActions,
    favoritesEnabled: Boolean,
    onOpenBin: () -> Unit,
    onBack: () -> Unit,
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val appHaptics = rememberAppHaptics()

    // When the new top card is a restored (undone) card, start it off-screen on the
    // side it left, so it never flashes at the centre before animating back in.
    val initialOffset = if (ui.lastUndoDx != 0 || ui.lastUndoDy != 0) {
        Offset(ui.lastUndoDx * 1600f, ui.lastUndoDy * 1600f)
    } else {
        Offset.Zero
    }
    val controller = rememberCardController(
        key = ui.currentIndex,
        initialOffset = initialOffset,
        onKeep = { viewModel.keepTop() },
        onDelete = { viewModel.markTop() },
        onFavorite = { viewModel.favoriteTop() },
        onUndo = { viewModel.undoImmediate() },
        onFling = { direction ->
            // One clean haptic the instant a swipe commits: a firm thunk for delete,
            // a light tick for keep. No second buzz, so it doesn't feel doubled-up.
            if (direction < 0) appHaptics.heavy() else appHaptics.tick()
        },
        // Favorite (up) and return (down) get the same crisp tick at the moment of commit,
        // so every direction feels identical in the hand.
        onFlingUp = { appHaptics.tick() },
        onReturn = { appHaptics.tick() },
    )
    controller.canUndo = ui.canUndo
    controller.favoriteEnabled = favoritesEnabled

    // Feed the floating dock (which lives above the navigation animation) the deck's
    // accept/reject actions so its Delete / Keep buttons drive the same card animation.
    SideEffect {
        deckActions.enabled = !ui.isFinished && !ui.isLoading
        deckActions.onReject = { controller.flingAway(-1) }
        deckActions.onAccept = { controller.flingAway(1) }
    }

    // After an undo, animate the restored card back in from the side it left. Keyed on the undo
    // direction (not just the controller) so the entry animation fires whenever there's a pending
    // direction, even if a restore lands the deck on the same index and reuses the controller.
    LaunchedEffect(controller, ui.lastUndoDx, ui.lastUndoDy) {
        if (ui.lastUndoDx != 0 || ui.lastUndoDy != 0) {
            controller.animateIn()
            viewModel.consumeUndoDirection()
        }
    }

    Scaffold(
        topBar = {
            DeckTopBar(
                title = when {
                    ui.activeAlbum?.isAll == true -> stringResource(R.string.album_all_media)
                    ui.activeAlbum != null -> ui.activeAlbum!!.name
                    else -> stringResource(R.string.app_name)
                },
                binCount = ui.markedCount,
                onOpenBin = onOpenBin,
                onBack = onBack,
                reviewed = ui.reviewed,
                total = ui.total,
                remaining = ui.remaining,
                canUndo = ui.canUndo,
                undoCount = ui.historyCount,
                onUndo = { viewModel.undo() },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        // The Delete / Keep buttons live in the floating dock now; reserve room for it
        // beneath the card (but not on the finished screen, which has its own buttons).
        val dockReserve = if (ui.isFinished) 0.dp else DockContentHeight
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(bottom = dockReserve),
            contentAlignment = Alignment.Center,
        ) {
            // Cross-dissolve between loading / deck / finished, so the "all done" screen washes
            // in after the last card instead of snapping. The cards themselves are untouched —
            // the phase only changes when the deck starts or ends.
            val phase = when {
                ui.isLoading -> DeckPhase.Loading
                ui.isFinished -> DeckPhase.Finished
                else -> DeckPhase.Cards
            }
            Crossfade(
                targetState = phase,
                animationSpec = tween(Motion.Fast, easing = Motion.Standard),
                label = "deckPhase",
            ) { p ->
                when (p) {
                    DeckPhase.Loading -> LoadingDeck()
                    DeckPhase.Finished -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyState(
                            state = ui,
                            onOpenBin = onOpenBin,
                            onBack = onBack,
                        )
                    }
                    DeckPhase.Cards -> CompositionLocalProvider(LocalDeckBlur provides settings.blurInDeck) {
                        CardDeck(
                            media = ui.deck,
                            currentIndex = ui.currentIndex,
                            controller = controller,
                            soundEnabled = ui.soundEnabled,
                            onToggleSound = { viewModel.toggleSound() },
                            returnDx = ui.returnDx,
                            returnDy = ui.returnDy,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DeckTopBar(
    title: String,
    binCount: Int,
    onOpenBin: () -> Unit,
    onBack: () -> Unit,
    reviewed: Int,
    total: Int,
    remaining: Int,
    canUndo: Boolean,
    undoCount: Int,
    onUndo: () -> Unit,
) {
    val progress by animateFloatAsState(
        targetValue = if (total == 0) 0f else reviewed.toFloat() / total,
        animationSpec = tween(Motion.Fast, easing = Motion.Standard),
        label = "progress",
    )
    Column(Modifier.background(MaterialTheme.colorScheme.background)) {
        CenterAlignedTopAppBar(
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
            },
            title = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (total == 0) stringResource(R.string.deck_nothing_to_review) else stringResource(R.string.deck_remaining, remaining),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            actions = {
                BadgedBox(
                    badge = {
                        if (undoCount > 0) {
                            Badge(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ) { Text("$undoCount") }
                        }
                    },
                ) {
                    FilledTonalIconButton(
                        onClick = onUndo,
                        enabled = canUndo,
                        shape = SiftShapeScale.IconButton,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = stringResource(R.string.cd_undo_last))
                    }
                }
                Spacer(Modifier.size(8.dp))
                BadgedBox(
                    badge = {
                        if (binCount > 0) {
                            Badge(containerColor = DeleteRed, contentColor = Color.White) { Text("$binCount") }
                        }
                    },
                    modifier = Modifier.padding(end = 10.dp),
                ) {
                    FilledTonalIconButton(
                        onClick = onOpenBin,
                        shape = SiftShapeScale.IconButton,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = deleteContainer(),
                            contentColor = deleteOnContainer(),
                        ),
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.cd_open_bin))
                    }
                }
            },
            colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.Transparent),
        )
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun CardDeck(
    media: List<MediaItem>,
    currentIndex: Int,
    controller: CardController,
    soundEnabled: Boolean,
    onToggleSound: () -> Unit,
    returnDx: Int,
    returnDy: Int,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Warm up the cards just beyond the visible three: by the time a card becomes visible its
    // full-size image (or video poster frame) is already decoded, so fast consecutive swipes
    // never catch a blank card. Pure cache warming — nothing on screen changes.
    LaunchedEffect(media, currentIndex, controller.size) {
        val size = controller.size
        if (size.width <= 0 || size.height <= 0) return@LaunchedEffect
        val loader = SingletonImageLoader.get(context)
        for (i in currentIndex + 3..minOf(currentIndex + 4, media.lastIndex)) {
            loader.enqueue(
                ImageRequest.Builder(context)
                    .data(media[i].uri)
                    .size(Size(size.width, size.height))
                    .build(),
            )
        }
    }

    // Recompose the deck only when the return preview appears/disappears — NOT on every frame
    // of a drag. The preview card and indicator read the live progress in the draw phase, so
    // reading the raw value here would needlessly re-run this whole composable at 120 Hz.
    val returnPreviewVisible by remember(controller) {
        derivedStateOf { controller.downProgress > 0f }
    }

    Box(
        modifier = modifier.onSizeChanged { controller.size = it },
        contentAlignment = Alignment.Center,
    ) {
        val lastVisible = minOf(currentIndex + 2, media.lastIndex)
        for (i in lastVisible downTo currentIndex) {
            val item = media[i]
            val depth = i - currentIndex
            key(item.id) {
                if (depth == 0) {
                    TopCard(
                        item = item,
                        controller = controller,
                        soundEnabled = soundEnabled,
                        onToggleSound = onToggleSound,
                        dragScope = scope,
                    )
                } else {
                    BackgroundCard(item = item, depth = depth, controller = controller)
                }
            }
        }
        // Live preview of the previous card returning, driven by the downward drag.
        if (returnPreviewVisible && currentIndex > 0) {
            val prev = media[currentIndex - 1]
            key("return_${prev.id}") {
                ReturnPreviewCard(item = prev, controller = controller, returnDx = returnDx, returnDy = returnDy)
            }
            ReturnIndicator(progressProvider = { controller.downProgress }, modifier = Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun ReturnIndicator(progressProvider: () -> Float, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .graphicsLayer {
                // Read the drag progress here, in the draw phase, so the indicator tracks the
                // finger without recomposing anything.
                val progress = progressProvider()
                alpha = progress.coerceIn(0f, 1f)
                val s = 0.85f + 0.15f * progress
                scaleX = s
                scaleY = s
            }
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            Icons.AutoMirrored.Filled.Undo,
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier.size(24.dp),
        )
        Text(stringResource(R.string.stamp_return), color = Color.White, style = StampTextStyle)
    }
}

@Composable
private fun ReturnPreviewCard(item: MediaItem, controller: CardController, returnDx: Int, returnDy: Int) {
    MediaCard(
        item = item,
        isTop = false,
        soundEnabled = false,
        onToggleSound = {},
        elevation = 8.dp,
        showBackdrop = true,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                // Start just off-screen in the direction the card left (1.12×, not a big
                // overshoot) so it glides back to centre rather than whipping in from far away.
                val inv = 1f - controller.downProgress
                val tx = returnDx * size.width * 1.12f * inv
                translationX = tx
                translationY = returnDy * size.height * 1.12f * inv
                rotationZ = (tx / (if (size.width > 0f) size.width else 1f)) * 11f
            },
    )
}

@Composable
private fun BackgroundCard(item: MediaItem, depth: Int, controller: CardController) {
    MediaCard(
        item = item,
        isTop = false,
        soundEnabled = false,
        onToggleSound = {},
        elevation = if (depth == 1) 5.dp else 2.dp,
        showBackdrop = depth <= 1,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                // As the top card is dragged away (sideways OR up), each card behind advances
                // one slot: it grows to the size/position of the slot in front of it, so the
                // next card is already in place when the top one leaves — no late "pop".
                val p = controller.leaveProgress.coerceIn(0f, 1f)
                val base = 1f - depth * 0.055f
                val front = 1f - (depth - 1) * 0.055f
                val scale = base + (front - base) * p
                scaleX = scale
                scaleY = scale
                val baseY = depth * 16f
                val frontY = (depth - 1) * 16f
                translationY = (baseY + (frontY - baseY) * p).dp.toPx()
            },
    )
}

@Composable
private fun TopCard(
    item: MediaItem,
    controller: CardController,
    soundEnabled: Boolean,
    onToggleSound: () -> Unit,
    dragScope: CoroutineScope,
) {
    // Suppress swipe stamps while the card animates back in after an undo, or while a
    // sub-threshold drag springs back (so the return bounce never flashes a stamp).
    // Read as lambdas (evaluated in the draw/layer phase) so a drag never recomposes the
    // card — only redraws. This is the heart of the 120 Hz-smooth swipe.
    val signedProgress = { if (controller.isEntering || controller.settling) 0f else controller.progress }
    val favoriteProgress = { if (controller.isEntering || controller.settling) 0f else controller.favoriteProgress }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val grabHaptics = rememberAppHaptics()

    val gestureModifier = if (item.isVideo) {
        Modifier.pointerInput(controller) {
            val velocityTracker = VelocityTracker()
            detectDragGestures(
                // Light tap the instant you grab the card to start moving it.
                onDragStart = { velocityTracker.resetTracking(); grabHaptics.tick() },
                onDrag = { change, dragAmount ->
                    change.consume()
                    velocityTracker.addPosition(change.uptimeMillis, change.position)
                    dragScope.launch { controller.drag(dragAmount) }
                },
                onDragEnd = {
                    val v = velocityTracker.calculateVelocity()
                    controller.onDragEnd(Offset(v.x, v.y))
                },
                onDragCancel = { controller.onDragEnd() },
            )
        }
    } else {
        // Images: pinch to zoom & pan; single-finger drag swipes only when not zoomed.
        Modifier.pointerInput(controller) {
            awaitEachGesture {
                val velocityTracker = VelocityTracker()
                var grabbed = false
                var zoomCancelledSwipe = false
                awaitFirstDown(requireUnconsumed = false)
                velocityTracker.resetTracking()
                do {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.count { it.pressed }
                    if (pressed > 1 || zoom > 1f) {
                        // This gesture is a zoom/pan, not a swipe: spring any partial-swipe offset
                        // back to centre (once) so the card can't be left stranded when the
                        // gesture ends while zoomed (onDragEnd below is skipped for zoom > 1).
                        if (!zoomCancelledSwipe) {
                            controller.settleToCenter()
                            zoomCancelledSwipe = true
                        }
                        zoom = (zoom * event.calculateZoom()).coerceIn(1f, 5f)
                        pan = if (zoom > 1f) {
                            val panChange = event.calculatePan()
                            val maxX = controller.size.width * (zoom - 1f) / 2f
                            val maxY = controller.size.height * (zoom - 1f) / 2f
                            Offset(
                                (pan.x + panChange.x).coerceIn(-maxX, maxX),
                                (pan.y + panChange.y).coerceIn(-maxY, maxY),
                            )
                        } else {
                            Offset.Zero
                        }
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    } else {
                        val panChange = event.calculatePan()
                        if (panChange != Offset.Zero) {
                            if (!grabbed) {
                                grabbed = true
                                grabHaptics.tick() // light tap when the swipe-drag begins
                            }
                            dragScope.launch { controller.drag(panChange) }
                        }
                        event.changes.firstOrNull { it.pressed }
                            ?.let { velocityTracker.addPosition(it.uptimeMillis, it.position) }
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (event.changes.any { it.pressed })
                if (zoom <= 1f) {
                    pan = Offset.Zero
                    val v = velocityTracker.calculateVelocity()
                    controller.onDragEnd(Offset(v.x, v.y))
                }
            }
        }
    }

    MediaCard(
        item = item,
        isTop = true,
        soundEnabled = soundEnabled,
        onToggleSound = onToggleSound,
        elevation = 6.dp,
        showBackdrop = true,
        contentScale = zoom,
        contentOffset = pan,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val o = controller.offset.value
                val width = controller.size.width.takeIf { it > 0 } ?: 1
                // During a downward "return" (undo) drag, hold the top card still and let the
                // previous card slide back in over it. If the top card also moved down it would
                // lurch to its background slot the instant the cards swap — the old "broken" feel.
                val returnDrag = controller.canUndo && o.y > 0f && o.y > abs(o.x)
                translationX = if (returnDrag) 0f else o.x
                translationY = if (returnDrag) 0f else o.y
                rotationZ = if (returnDrag) 0f else (o.x / width) * 11f
            }
            .then(gestureModifier),
    ) {
        // Coloured wash + favorite glow, all painted in the draw phase straight from the
        // live drag value, so there is zero recomposition while the finger moves.
        Box(
            Modifier
                .matchParentSize()
                .drawBehind {
                    val p = signedProgress()
                    if (p != 0f) {
                        drawRect((if (p > 0f) KeepGreen else DeleteRed).copy(alpha = 0.30f * abs(p)))
                    }
                    val fp = favoriteProgress()
                    if (fp > 0f) drawRect(FavoriteGold.copy(alpha = 0.30f * fp))
                },
        )
        SwipeStamp(
            text = stringResource(R.string.stamp_keep),
            icon = Icons.Filled.Check,
            color = KeepGreen,
            alphaProvider = { signedProgress().coerceAtLeast(0f) },
            alignment = Alignment.TopStart,
            rotation = -16f,
        )
        SwipeStamp(
            text = stringResource(R.string.stamp_delete),
            icon = Icons.Filled.Delete,
            color = DeleteRed,
            alphaProvider = { (-signedProgress()).coerceAtLeast(0f) },
            alignment = Alignment.TopEnd,
            rotation = 16f,
        )
        FavoriteStamp(alphaProvider = favoriteProgress)
    }
}

@Composable
private fun BoxScope.FavoriteStamp(alphaProvider: () -> Float) {
    Row(
        modifier = Modifier
            .align(Alignment.Center)
            .graphicsLayer {
                val a = alphaProvider().coerceIn(0f, 1f)
                this.alpha = a
                val s = 0.85f + 0.15f * a
                scaleX = s
                scaleY = s
            }
            .border(width = 4.dp, color = FavoriteGold, shape = RoundedCornerShape(14.dp))
            .background(FavoriteGold.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Filled.Star, contentDescription = null, tint = FavoriteGold, modifier = Modifier.size(24.dp))
        Text(stringResource(R.string.stamp_favorite), color = FavoriteGold, style = StampTextStyle)
    }
}

@Composable
private fun MediaCard(
    item: MediaItem,
    isTop: Boolean,
    soundEnabled: Boolean,
    onToggleSound: () -> Unit,
    elevation: Dp,
    modifier: Modifier = Modifier,
    showBackdrop: Boolean = false,
    contentScale: Float = 1f,
    contentOffset: Offset = Offset.Zero,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val playback = if (item.isVideo && isTop) rememberVideoPlaybackState(item.uri, soundEnabled) else null

    // HD state: which photos are in full quality lives process-wide (hdEnabledIds), so the
    // choice and the green button survive reopening the card. The one-shot pulse + haptic
    // fire only when a decode the user actually waited for completes.
    val isJxlStill = isTop && !item.isVideo && LocalJxlEnabled.current &&
        item.displayName.endsWith(".jxl", ignoreCase = true)
    val hdEnabled = hdEnabledIds.containsKey(item.id)
    var hdLoading by remember(item.id) { mutableStateOf(false) }
    var hdShown by remember(item.id) { mutableStateOf(false) }
    var hdRequestedAt by remember(item.id) { mutableStateOf(0L) }
    val hdPulse = remember { Animatable(1f) }
    val hdScope = rememberCoroutineScope()
    val hdHaptics = rememberAppHaptics()

    // Full resolution starts decoding shortly after this becomes the top card — not gated on
    // a button press or a pinch — so by the time anyone actually looks closely (or zooms) it
    // has often already sharpened. The short dwell means a fast flick through many cards
    // doesn't queue a wasted decode for every single one it passes through; the LaunchedEffect
    // is cancelled the instant the card stops being top (a new card = a new composable
    // instance), so only a card the user actually pauses on triggers it. Silent
    // (hdRequestedAt stays 0): this is opportunistic, not something the user asked for.
    LaunchedEffect(isJxlStill) {
        if (isJxlStill && !hdEnabledIds.containsKey(item.id)) {
            delay(HD_AUTO_DWELL_MS)
            hdEnabledIds[item.id] = true
        }
    }

    Surface(
        modifier = modifier.graphicsLayer {
            scaleX = hdPulse.value
            scaleY = hdPulse.value
        },
        shape = CardShape,
        shadowElevation = elevation,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Box(Modifier.fillMaxSize()) {
            // Blurred, dimmed backdrop acts as an ambient "lightbox" so the photo
            // sits in focus and aspect-ratio letterboxing never shows empty bars.
            // Rendered on the top + next card so it's already visible mid-swipe.
            // Can be turned off in Theme settings (then letterboxing is the plain card colour).
            if (showBackdrop && LocalDeckBlur.current && !(item.isJxlFile && !LocalJxlEnabled.current)) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(item.uri)
                        .size(Size(384, 384))
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        .blur(36.dp),
                )
                Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.52f)))
            }

            // Foreground: the media itself, in its true aspect ratio. ProgressiveImage shows a
            // cached low-res layer instantly and sharpens when the full decode lands — heavy
            // originals (JPEG XL) otherwise leave the card blank for seconds.
            if (playback != null) {
                // First-frame poster under the player so there's no flash before playback starts.
                ProgressiveImage(
                    item = item,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
                VideoSurface(state = playback, modifier = Modifier.fillMaxSize())
            } else {
                ProgressiveImage(
                    item = item,
                    contentDescription = item.displayName,
                    hd = isJxlStill && hdEnabled,
                    onHdState = { state ->
                        when (state) {
                            is AsyncImagePainter.State.Loading -> hdLoading = true
                            is AsyncImagePainter.State.Error -> hdLoading = false
                            is AsyncImagePainter.State.Success -> {
                                hdLoading = false
                                if (!hdShown) {
                                    hdShown = true
                                    // One soft pulse + a tick when a decode the user actually
                                    // waited for lands; instant cache hits stay silent.
                                    if (hdRequestedAt != 0L && System.currentTimeMillis() - hdRequestedAt > 350) {
                                        hdHaptics.tick()
                                        hdScope.launch {
                                            hdPulse.animateTo(1.02f, tween(110))
                                            hdPulse.animateTo(1f, Motion.expressive())
                                        }
                                    }
                                }
                            }
                            else -> Unit
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = contentScale
                            scaleY = contentScale
                            translationX = contentOffset.x
                            translationY = contentOffset.y
                        },
                )
            }

            if (showBackdrop) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(if (playback != null) 210.dp else 168.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.66f)),
                            ),
                        ),
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 16.dp),
                ) {
                    if (playback != null) {
                        VideoControls(
                            playback = playback,
                            soundEnabled = soundEnabled,
                            onToggleSound = onToggleSound,
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    Column(Modifier.padding(horizontal = 6.dp)) {
                        Text(
                            text = captionTitle(item),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = captionSecondary(item),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.82f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = item.displayName,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.62f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // HD toggle, always present on a JPEG XL top card: dark chip = preview quality
            // (tap to decode the original, spinner while it runs), green chip = full quality
            // on screen (tap to drop back to the preview).
            if (isJxlStill) {
                val hdActive = hdEnabled && hdShown
                val chipColor by animateColorAsState(
                    targetValue = if (hdActive) KeepGreen else Color.Black.copy(alpha = 0.55f),
                    animationSpec = tween(Motion.Fast, easing = Motion.Standard),
                    label = "hdChipColor",
                )
                Surface(
                    onClick = {
                        if (hdEnabled) {
                            hdEnabledIds.remove(item.id)
                            hdShown = false
                            hdLoading = false
                        } else {
                            hdRequestedAt = System.currentTimeMillis()
                            hdEnabledIds[item.id] = true
                        }
                    },
                    shape = SiftShapeScale.Chip,
                    color = chipColor,
                    contentColor = Color.White,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 14.dp),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (hdLoading) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp),
                            )
                        } else {
                            Icon(
                                Icons.Filled.Hd,
                                contentDescription = stringResource(R.string.cd_decode_hd),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }

            overlay()
        }
    }
}

@Composable
private fun BoxScope.SwipeStamp(
    text: String,
    icon: ImageVector,
    color: Color,
    alphaProvider: () -> Float,
    alignment: Alignment,
    rotation: Float,
) {
    Row(
        modifier = Modifier
            .align(alignment)
            // Sit lower on the card (not jammed against the top edge) so the tilted stamp,
            // and longer localised words, have room and never clip the card corner.
            .padding(start = 16.dp, end = 16.dp, top = 54.dp)
            .graphicsLayer {
                rotationZ = rotation
                this.alpha = alphaProvider().coerceIn(0f, 1f)
            }
            .border(width = 4.dp, color = color, shape = RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.18f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
        Text(text, color = color, style = StampTextStyle)
    }
}

@Composable
private fun LoadingDeck() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = CardShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            shadowElevation = 6.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

// Built per call with the current default locale so the caption date follows the app language.
private fun captionTitle(item: MediaItem): String =
    if (item.dateSeconds > 0) {
        SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(Date(item.dateSeconds * 1000))
    } else {
        item.displayName
    }

private fun captionSecondary(item: MediaItem): String {
    val parts = ArrayList<String>(2)
    item.bucketName?.takeIf { it.isNotBlank() }?.let { parts += it }
    parts += formatSize(item.sizeBytes)
    return parts.joinToString("   ·   ")
}
