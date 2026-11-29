package com.whittle.photos.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import org.intellij.lang.annotations.Language
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.size.Size
import com.whittle.photos.R
import com.whittle.photos.WhittleViewModel
import com.whittle.photos.data.MediaItem
import com.whittle.photos.theme.DeleteRed
import com.whittle.photos.theme.FavoriteGold
import com.whittle.photos.theme.KeepGreen
import com.whittle.photos.theme.Motion
import com.whittle.photos.theme.WhittleShapeScale
import com.whittle.photos.theme.StampTextStyle
import com.whittle.photos.theme.deleteContainer
import com.whittle.photos.theme.deleteOnContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private val CardShape = RoundedCornerShape(30.dp)

/** Pixel size requested for the blurred "lightbox" backdrop. It is blurred into an
 *  indistinguishable wash, so decoding it any larger is wasted work. */
private const val BackdropSourcePx = 96

private const val VisibleDeckCards = 3

/** Furthest offset ahead of the top card to prefetch. */
private const val PrefetchAhead = 6

/** Whether cards draw the blurred "lightbox" backdrop (a deck setting). */
private val LocalDeckBlur = staticCompositionLocalOf { true }

/** The deck body's three faces; transitions between them cross-dissolve. */
private enum class DeckPhase { Loading, Cards, Finished }

/**
 * The deck's backdrop: near-black, washed with green/red as you drag sideways and gold as you
 * drag up.
 *
 * Deliberately has NO time uniform. It used to take one, driven by an infinite transition, for a
 * `sin(t) * 0.01` brightness pulse that is invisible on any real screen — but reading an
 * animating value inside `drawBehind` meant the whole screen's background was re-rendered every
 * single frame, forever, even with the deck sitting perfectly still. Combined with the app asking
 * for the panel's highest refresh rate, that was a full-screen shader pass at 120 Hz competing
 * with image decoding for the entire time the deck was open. Now it redraws only while a finger
 * is actually moving a card.
 */
@Language("AGSL")
private const val BACKGROUND_SHADER = """
    uniform float2 iResolution;
    uniform float2 iOffset;
    uniform float iFavorite;

    half4 main(float2 fragCoord) {
        float2 uv = fragCoord / iResolution.xy;

        // Base background color (near black)
        half4 color = half4(0.06, 0.06, 0.08, 1.0);

        // Influence of the swipe (Left: Red, Right: Green)
        float swipeX = iOffset.x / iResolution.x;
        if (abs(swipeX) > 0.01) {
            float strength = clamp(abs(swipeX) * 2.0, 0.0, 1.0);
            half4 target = swipeX > 0.0 ? half4(0.1, 0.25, 0.15, 1.0) : half4(0.25, 0.1, 0.1, 1.0);
            color = mix(color, target, strength * (1.0 - length(uv - 0.5) * 0.8));
        }

        // Favorite glow (Top: Gold)
        if (iFavorite > 0.01) {
            float dist = length(uv - float2(0.5, 0.0));
            float strength = clamp(iFavorite * (1.0 - dist * 1.5), 0.0, 1.0);
            color = mix(color, half4(0.3, 0.25, 0.1, 1.0), strength);
        }

        return color;
    }
"""

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeDeckScreen(
    viewModel: WhittleViewModel,
    deckActions: DeckActions,
    favoritesEnabled: Boolean,
    onOpenBin: () -> Unit,
    onBack: () -> Unit,
) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val appHaptics = rememberAppHaptics()
    
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) RuntimeShader(BACKGROUND_SHADER) else null }

    val controller = rememberCardController(
        // One controller per sorting session — NOT per card. A commit can therefore advance the
        // deck immediately instead of waiting for the exit animation to finish.
        sessionKey = ui.activeAlbum?.id,
        onKeep = { viewModel.keepTop() },
        onDelete = { viewModel.markTop() },
        onFavorite = { viewModel.favoriteTop() },
        onUndo = { viewModel.undoImmediate() },
        onFling = { direction ->
            // THE haptic for a horizontal swipe — the only one. A firm thunk for delete, a light
            // tick for keep, so the two are distinguishable by feel alone without ever overlapping.
            if (direction < 0) appHaptics.heavy() else appHaptics.tick()
        },
        // Favorite (up) gets custom bouncy spark haptics, return (down) gets reverse swell haptics.
        onFlingUp = { appHaptics.favorite() },
        onReturn = { appHaptics.undo() },
    )
    controller.canUndo = ui.canUndo
    controller.favoriteEnabled = favoritesEnabled

    // Hand the controller the deck as composition sees it. It resolves the card a commit should
    // act on from this plus its own count of commits still in flight, so swipes landing faster
    // than the ViewModel's index can propagate still take consecutive cards.
    controller.onDeckChanged(ui.deck, ui.currentIndex)

    // When the new top card is a restored (undone) card, place it off-screen on the side it left
    // — synchronously, in this same composition — so it never flashes at the centre for a frame.
    // Keep distinct cards separate even when several consecutive undos come from the same side.
    val topId = ui.deck.getOrNull(ui.currentIndex)?.id
    remember(topId, ui.lastUndoDx, ui.lastUndoDy) {
        controller.armEntry(ui.lastUndoDx, ui.lastUndoDy)
        true
    }

    // Feed the floating dock (which lives above the navigation animation) the deck's
    // accept/reject actions so its Delete / Keep buttons drive the same card animation.
    SideEffect {
        deckActions.enabled = !ui.isFinished && !ui.isLoading
        deckActions.onReject = { controller.flingAway(-1) }
        deckActions.onAccept = { controller.flingAway(1) }
    }

    // Animate the armed card back in from the side it left.
    LaunchedEffect(topId, ui.lastUndoDx, ui.lastUndoDy) {
        if (ui.lastUndoDx != 0 || ui.lastUndoDy != 0) {
            controller.runEntry()
            viewModel.consumeUndoDirection()
        }
    }

    Scaffold(
        modifier = if (shader != null && Build.VERSION.SDK_INT >= 33) {
            Modifier.drawBehind {
                shader.setFloatUniform("iResolution", size.width, size.height)
                shader.setFloatUniform("iOffset", controller.offsetX, controller.offsetY)
                shader.setFloatUniform("iFavorite", controller.favoriteProgress)
                drawRect(ShaderBrush(shader))
            }
        } else Modifier,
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
                // Same single "reverse swell" the swipe-down return gives, so undoing feels
                // identical whichever way you ask for it. The button used to be silent while the
                // gesture buzzed.
                onUndo = { appHaptics.undo(); viewModel.undo() },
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
                        // One ExoPlayer for the whole deck instead of one built and released per
                        // video card — see WithSharedExoPlayer.
                        WithSharedExoPlayer {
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
                        shape = WhittleShapeScale.IconButton,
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
                        shape = WhittleShapeScale.IconButton,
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
    val context = LocalContext.current

    val size = controller.size
    val jxlEnabled = LocalJxlEnabled.current
    if (size.width > 0 && size.height > 0) {
        val loader = SingletonImageLoader.get(context)
        // Visible cards already load their own images. Keep one request per upcoming
        // photo so overlapping windows share work and leaving the deck cancels unneeded loads.
        for (i in currentIndex + VisibleDeckCards..minOf(currentIndex + PrefetchAhead, media.lastIndex)) {
            val item = media[i]
            // Poster extraction uses a hardware decoder. JPEG XL needs only its preview warmed.
            if (item.isVideo || (item.isJxlFile && !jxlEnabled)) continue
            val targetSize = if (item.isJxlFile) Size(512, 512) else Size(size.width, size.height)
            key(item.id) {
                LaunchedEffect(loader, item.uri, targetSize) {
                    val request = ImageRequest.Builder(context)
                        .data(item.uri)
                        .size(targetSize)
                        .build()
                    loader.execute(request)
                }
            }
        }
    }

    // Recompose the deck only when the return preview appears/disappears — NOT on every frame
    // of a drag. The preview card and indicator read the live progress in the draw phase, so
    // reading the raw value here would needlessly re-run this whole composable at 120 Hz.
    val returnPreviewVisible by remember(controller) {
        derivedStateOf { controller.returnPreviewProgress > 0f }
    }

    Box(
        modifier = modifier.onSizeChanged { controller.size = it },
        contentAlignment = Alignment.Center,
    ) {
        // Each ID keeps one MediaCard composition as its role changes. Replacing the background,
        // front, and flying composables discarded the painter at each handoff and flashed the card.
        val slots = linkedMapOf<Long, DeckCardSlot>()
        val previous = media.getOrNull(currentIndex - 1)
        if (previous != null) slots[previous.id] = DeckCardSlot(previous)
        val lastVisible = minOf(currentIndex + VisibleDeckCards - 1, media.lastIndex)
        for (i in lastVisible downTo currentIndex) {
            val item = media[i]
            slots[item.id] = DeckCardSlot(item, depth = i - currentIndex)
        }
        for (card in controller.flying) {
            slots.remove(card.item.id)
            slots[card.item.id] = DeckCardSlot(card.item, flight = card)
        }
        if (returnPreviewVisible && previous != null) {
            slots.remove(previous.id)
            slots[previous.id] = DeckCardSlot(previous, returning = true)
        }
        for ((id, slot) in slots) {
            key(id) {
                DeckCard(
                    slot = slot,
                    controller = controller,
                    soundEnabled = soundEnabled,
                    onToggleSound = onToggleSound,
                    returnDx = returnDx,
                    returnDy = returnDy,
                )
            }
        }
        if (returnPreviewVisible && previous != null) {
            ReturnIndicator(
                progressProvider = { controller.downProgress },
                modifier = Modifier.align(Alignment.Center)
            )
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

private data class DeckCardSlot(
    val item: MediaItem,
    val depth: Int = -1,
    val flight: FlyingCard? = null,
    val returning: Boolean = false,
)

@Composable
private fun DeckCard(
    slot: DeckCardSlot,
    controller: CardController,
    soundEnabled: Boolean,
    onToggleSound: () -> Unit,
    returnDx: Int,
    returnDy: Int,
) {
    val item = slot.item
    val flight = slot.flight
    val isTop = slot.depth == 0
    var zoom by remember(isTop) { mutableFloatStateOf(1f) }
    var pan by remember(isTop) { mutableStateOf(Offset.Zero) }
    val gestureModifier = if (isTop) {
        Modifier.pointerInput(controller, item.id, item.isVideo) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val velocityTracker = VelocityTracker()
                velocityTracker.addPosition(down.uptimeMillis, Offset.Zero)
                var travel = Offset.Zero
                var swiping = false
                var multiTouchOrZoom = zoom > 1f
                try {
                    do {
                        val event = awaitPointerEvent()
                        // Controls inside a video own their scrubs. A cancelled gesture must
                        // never be interpreted as a swipe release with a pending decision.
                        if (event.changes.any { it.isConsumed && it.position != it.previousPosition }) {
                            return@awaitEachGesture
                        }
                        val pressed = event.changes.count { it.pressed }
                        if (!multiTouchOrZoom && (event.changes.size > 1 || zoom > 1f)) {
                            controller.settleToCenter()
                            multiTouchOrZoom = true
                        }

                        val delta = event.calculatePan()
                        if (multiTouchOrZoom) {
                            // Stay in this mode until every finger is released, including when a
                            // pinch leaves a single finger down at exactly 1× zoom.
                            if (!item.isVideo) {
                                zoom = (zoom * event.calculateZoom()).coerceIn(1f, 5f)
                                val maxX = controller.size.width * (zoom - 1f) / 2f
                                val maxY = controller.size.height * (zoom - 1f) / 2f
                                pan = Offset(
                                    (pan.x + delta.x).coerceIn(-maxX, maxX),
                                    (pan.y + delta.y).coerceIn(-maxY, maxY),
                                )
                            }
                            if (pressed > 1 || zoom > 1f) {
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } else {
                            travel += delta
                            event.changes.firstOrNull { it.id == down.id }?.let {
                                velocityTracker.addPosition(it.uptimeMillis, travel)
                            }
                            if (swiping) {
                                controller.drag(delta)
                            } else if (travel.getDistance() > viewConfiguration.touchSlop) {
                                swiping = true
                                controller.drag(travel)
                            }
                            if (swiping) {
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                    if (swiping && !multiTouchOrZoom) {
                        val velocity = velocityTracker.calculateVelocity()
                        controller.onDragEnd(Offset(velocity.x, velocity.y))
                    }
                } finally {
                    controller.settleToCenter()
                }
            }
        }
    } else {
        Modifier.clearAndSetSemantics { }
    }

    MediaCard(
        item = item,
        isTop = isTop,
        soundEnabled = soundEnabled,
        onToggleSound = onToggleSound,
        elevation = when (slot.depth) {
            1 -> 5.dp
            2 -> 2.dp
            else -> 6.dp
        },
        showBackdrop = slot.depth < 2,
        contentScale = zoom,
        contentOffset = pan,
        deckSize = controller.size,
        modifier = Modifier
            .fillMaxSize()
            // Detect drags in the fixed deck coordinates. The image layer may translate and
            // rotate during that same drag, which must not change its measured direction.
            .then(gestureModifier)
            .graphicsLayer {
                val width = size.width.coerceAtLeast(1f)
                when {
                    slot.returning -> {
                        val progress = controller.returnPreviewProgress
                        alpha = progress
                        val remaining = 1f - progress
                        translationX = returnDx * size.width * 1.12f * remaining
                        translationY = returnDy * size.height * 1.12f * remaining
                        rotationZ = (translationX / width) * 11f
                    }
                    flight != null -> {
                        translationX = flight.x
                        translationY = flight.y
                        rotationZ = (flight.x / width) * 11f
                    }
                    slot.depth < 0 || controller.isCommitted(item.id) -> alpha = 0f
                    isTop -> {
                        // The previous card moves over the front card during a return drag.
                        if (!controller.isReturnDragging) {
                            translationX = controller.offsetX
                            translationY = controller.offsetY
                            rotationZ = (translationX / width) * 11f
                        }
                    }
                    else -> {
                        val remaining = 1f - controller.leaveProgress
                        val distance = slot.depth - 1 + remaining
                        val scale = 1f - distance * 0.055f
                        scaleX = scale
                        scaleY = scale
                        translationY = (distance * 16f).dp.toPx()
                    }
                }
            },
    ) {
        if (flight != null) {
            FlightStamp(flight)
        } else if (isTop) {
            ActiveSwipeStamps(controller)
        }
    }
}

@Composable
private fun BoxScope.FlightStamp(card: FlyingCard) {
    val washColor = when {
        card.isFavorite -> FavoriteGold
        card.washDirection > 0 -> KeepGreen
        else -> DeleteRed
    }
    Box(
        Modifier
            .matchParentSize()
            .drawBehind { drawRect(washColor.copy(alpha = 0.30f)) },
    )
    if (card.isFavorite) {
        FavoriteStamp(alphaProvider = { 1f })
    } else {
        val kept = card.washDirection > 0
        SwipeStamp(
            text = stringResource(if (kept) R.string.stamp_keep else R.string.stamp_delete),
            icon = if (kept) Icons.Filled.Check else Icons.Filled.Delete,
            color = washColor,
            alphaProvider = { 1f },
            alignment = if (kept) Alignment.TopStart else Alignment.TopEnd,
            rotation = if (kept) -16f else 16f,
        )
    }
}

@Composable
private fun BoxScope.ActiveSwipeStamps(controller: CardController) {
    val signedProgress = { if (controller.isEntering || controller.settling) 0f else controller.progress }
    val favoriteProgress = { if (controller.isEntering || controller.settling) 0f else controller.favoriteProgress }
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

/**
 * The one-shot "the slow decode landed" pulse + haptic for a JPEG XL card. Only ever created for
 * the top card (see [MediaCard]), so background cards allocate nothing.
 */
@Stable
private class JxlCelebration(
    val pulse: Animatable<Float, *>,
    private val shownAt: Long,
    private val scope: CoroutineScope,
    private val haptics: AppHaptics,
) {
    private var celebrated = false

    fun onState(state: AsyncImagePainter.State) {
        if (celebrated || state !is AsyncImagePainter.State.Success) return
        celebrated = true
        // A cache hit lands almost immediately; only a real decode earns the flourish.
        if (System.currentTimeMillis() - shownAt <= 350) return
        // Visual pulse only, no buzz. This fires whenever a slow JPEG XL decode happens to land,
        // which during fast sorting means unpredictable extra taps mixed into the swipe feedback.
        scope.launch {
            pulse.animateTo(1.02f, tween(110))
            pulse.animateTo(1f, Motion.expressive())
        }
    }
}

@Composable
private fun rememberJxlCelebration(itemId: Long): JxlCelebration {
    val scope = rememberCoroutineScope()
    val haptics = rememberAppHaptics()
    return remember(itemId) {
        JxlCelebration(
            pulse = Animatable(1f),
            shownAt = System.currentTimeMillis(),
            scope = scope,
            haptics = haptics,
        )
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
    deckSize: IntSize = IntSize.Zero,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val playback = if (item.isVideo && isTop) rememberVideoPlaybackState(item.uri, soundEnabled) else null
    val videoPoster = if (item.isVideo) rememberVideoPosterPainter(item.uri) else null

    // A JPEG XL photo decodes exactly ONCE per file now (see MediaStoreThumbnailFetcher — the
    // native decoder pays the same cost no matter what size you ask for, so there is no
    // separate "HD" pass to trigger any more; every full-screen view already IS full quality).
    // This just times how long THIS decode took, so a real decode (not an instant cache hit)
    // gets a satisfying one-shot pulse + haptic when it lands.
    //
    // All of it is gated on `isTop`: the two background cards and the fly-away card can never
    // show a pulse, so allocating them an Animatable, a coroutine scope and a haptics handle was
    // pure per-card waste on every single swipe.
    val isJxlStill = isTop && !item.isVideo && item.isJxlFile
    val celebration = if (isJxlStill) rememberJxlCelebration(item.id) else null

    val cardTargetSize = remember(deckSize, item.isJxlFile) {
        if (item.isJxlFile) {
            Size(1280, 1280)
        } else if (deckSize.width > 0 && deckSize.height > 0) {
            Size(deckSize.width, deckSize.height)
        } else {
            null
        }
    }

    Surface(
        modifier = if (celebration != null) {
            modifier.graphicsLayer {
                scaleX = celebration.pulse.value
                scaleY = celebration.pulse.value
            }
        } else {
            modifier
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
                val backdropModifier = Modifier.matchParentSize().blur(12.dp)
                if (videoPoster == null) {
                    val context = LocalContext.current
                    val request = remember(context, item.uri) {
                        ImageRequest.Builder(context)
                            .data(item.uri)
                            .size(Size(BackdropSourcePx, BackdropSourcePx))
                            .build()
                    }
                    AsyncImage(
                        model = request,
                        contentDescription = null,
                        modifier = backdropModifier,
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    // The foreground and backdrop can draw the same poster without competing
                    // MediaStore thumbnail requests for an incoming video.
                    Image(videoPoster, null, backdropModifier, contentScale = ContentScale.Crop)
                }
                val hasBackdrop = videoPoster == null ||
                    videoPoster.state.collectAsState().value is AsyncImagePainter.State.Success
                if (hasBackdrop) {
                    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.52f)))
                }
            }

            // Foreground: the media itself, in its true aspect ratio. ProgressiveImage shows a
            // cached low-res layer instantly and sharpens when the full decode lands — heavy
            // originals (JPEG XL) otherwise leave the card blank for seconds.
            if (videoPoster != null) {
                Image(
                    painter = videoPoster,
                    contentDescription = if (isTop) null else item.displayName,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
                if (playback != null) VideoSurface(state = playback, modifier = Modifier.fillMaxSize())
            } else {
                ProgressiveImage(
                    item = item,
                    contentDescription = item.displayName,
                    targetSize = cardTargetSize,
                    onFullState = celebration?.let { c -> { state -> c.onState(state) } },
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

            // Bottom gradient overlay: ensures caption text reads clearly over light photos/videos.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)),
                        ),
                    ),
            ) {
                val titleText = remember(item.dateSeconds, item.displayName) { captionTitle(item) }
                val secondaryText = remember(item.bucketName, item.sizeBytes) { captionSecondary(item) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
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
                            text = titleText,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = secondaryText,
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

private val captionDateFormat = ThreadLocal.withInitial {
    SimpleDateFormat("d MMMM yyyy", Locale.getDefault())
}

private fun captionTitle(item: MediaItem): String =
    if (item.dateSeconds > 0) {
        val formatter = captionDateFormat.get() ?: SimpleDateFormat("d MMMM yyyy", Locale.getDefault())
        formatter.format(Date(item.dateSeconds * 1000L))
    } else {
        item.displayName
    }

private fun captionSecondary(item: MediaItem): String {
    val parts = ArrayList<String>(2)
    item.bucketName?.takeIf { it.isNotBlank() }?.let { parts += it }
    parts += formatSize(item.sizeBytes)
    return parts.joinToString("   ·   ")
}
