package com.whittle.photos.ui

import androidx.compose.animation.Crossfade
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

/** How many upcoming cards to warm. Photos only — see the prefetch loop. */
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
    // A keyed `remember` fires exactly once per new undo direction.
    remember(ui.lastUndoDx, ui.lastUndoDy) {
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
    LaunchedEffect(ui.lastUndoDx, ui.lastUndoDy) {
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

    // Warm up the cards beyond the visible three: by the time a card becomes visible its
    // full-size image (or video poster frame) is already decoded, so fast consecutive swipes
    // never catch a blank card. Pure cache warming — nothing on screen changes.
    //
    // The window used to be just two cards (+3..+4), which a fast thumb outruns instantly. Six
    // ahead keeps the pipeline full at any realistic sorting speed. JPEG XL is warmed at the
    // cheap thumbnail size rather than 1280 px: the grid/thumb tier is what makes the card appear
    // instantly, and paying for a full preview decode on a photo that may never be reached is
    // exactly what used to saturate the CPU (and the disk cache) during a fast run.
    LaunchedEffect(media, currentIndex, controller.size) {
        val size = controller.size
        if (size.width <= 0 || size.height <= 0) return@LaunchedEffect
        val loader = SingletonImageLoader.get(context)
        for (i in currentIndex + 1..minOf(currentIndex + PrefetchAhead, media.lastIndex)) {
            val item = media[i]
            // Photos only. A video's poster frame is extracted with MediaMetadataRetriever, which
            // on a large file is heavy and holds a hardware decoder; running six of those at once
            // for cards the user may never reach can wedge the whole device. Videos load their
            // frame when their card is actually reached.
            if (item.isVideo) continue
            val request = ImageRequest.Builder(context)
                .data(item.uri)
                .size(if (item.isJxlFile) Size(512, 512) else Size(size.width, size.height))
                .build()
            loader.enqueue(request)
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
                    )
                } else {
                    BackgroundCard(item = item, depth = depth, controller = controller)
                }
            }
        }
        // Cards that have already been committed and are only animating off-screen. They sit above
        // the stack (they were the top card a moment ago) and take no input: the deck advanced the
        // instant the swipe was decided, so these are purely the exit frame catching up.
        for (card in controller.flying) {
            key("fly_${card.item.id}") {
                FlyingCardView(card = card, controller = controller)
            }
        }
        // Live preview of the previous card returning, driven by the downward drag.
        // Reading controller.downProgress in the draw phase (via graphicsLayer) avoids
        // recomposing the entire deck on every frame of a drag.
        if (returnPreviewVisible && currentIndex > 0) {
            val prev = media[currentIndex - 1]
            key("return_${prev.id}") {
                ReturnPreviewCard(
                    item = prev,
                    controller = controller,
                    returnDx = returnDx,
                    returnDy = returnDy
                )
            }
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

/**
 * A committed card on its way off-screen. Its colour wash and stamp are frozen at the decision
 * that sent it away, so the exit still reads as "kept" / "binned" / "favourited" even though the
 * deck has already moved on to the next photo underneath.
 */
@Composable
private fun FlyingCardView(card: FlyingCard, controller: CardController) {
    MediaCard(
        item = card.item,
        isTop = false,
        soundEnabled = false,
        onToggleSound = {},
        elevation = 6.dp,
        showBackdrop = true,
        deckSize = controller.size,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val width = if (size.width > 0f) size.width else 1f
                translationX = card.x
                translationY = card.y
                rotationZ = (card.x / width) * 11f
            },
    ) {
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
            SwipeStamp(
                text = stringResource(if (card.washDirection > 0) R.string.stamp_keep else R.string.stamp_delete),
                icon = if (card.washDirection > 0) Icons.Filled.Check else Icons.Filled.Delete,
                color = washColor,
                alphaProvider = { 1f },
                alignment = if (card.washDirection > 0) Alignment.TopStart else Alignment.TopEnd,
                rotation = if (card.washDirection > 0) -16f else 16f,
            )
        }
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
        deckSize = controller.size,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                // Read the drag progress here, in the draw phase, so the preview tracks the
                // finger without recomposing anything.
                val progress = controller.downProgress
                alpha = progress.coerceIn(0f, 1f)

                // Start just off-screen in the direction the card left (1.12×, not a big
                // overshoot) so it glides back to centre rather than whipping in from far away.
                val inv = 1f - progress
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
        // Still on the next card as well as the top one, so the backdrop is already there mid-swipe
        // instead of popping in when the card is promoted. That was worth questioning when this
        // meant a second full-screen 36.dp blur; now that the backdrop decodes 96px and blurs 12.dp
        // it costs almost nothing, so the smoother transition wins.
        showBackdrop = depth <= 1,
        deckSize = controller.size,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                // Same one-frame rule as the top card: if this photo has already been committed
                // (two swipes landing inside a single frame), its flying copy is the one to show.
                if (controller.isCommitted(item.id)) {
                    alpha = 0f
                    return@graphicsLayer
                }
                alpha = 1f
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
) {
    // Suppress swipe stamps while the card animates back in after an undo, or while a
    // sub-threshold drag springs back (so the return bounce never flashes a stamp).
    // Read as lambdas (evaluated in the draw/layer phase) so a drag never recomposes the
    // card — only redraws. This is the heart of the 120 Hz-smooth swipe.
    val signedProgress = { if (controller.isEntering || controller.settling) 0f else controller.progress }
    val favoriteProgress = { if (controller.isEntering || controller.settling) 0f else controller.favoriteProgress }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    // NOTE: no haptic when the drag begins. A swipe now buzzes exactly once, at the moment the
    // decision is made — see the commit callbacks in SwipeDeckScreen. Tapping on grab as well
    // meant every swipe fired three separate effects (grab, threshold crossed, commit), which at
    // sorting speed ran together into one continuous mush instead of reading as feedback. It also
    // fired on drags that were never going to commit at all.
    val gestureModifier = if (item.isVideo) {
        Modifier.pointerInput(controller) {
            val velocityTracker = VelocityTracker()
            // See the image branch below: accumulated travel, not the local pointer position,
            // because the card itself is translated as it follows the finger.
            var travel = Offset.Zero
            detectDragGestures(
                onDragStart = { velocityTracker.resetTracking(); travel = Offset.Zero },
                onDrag = { change, dragAmount ->
                    change.consume()
                    travel += dragAmount
                    velocityTracker.addPosition(change.uptimeMillis, travel)
                    // Applied synchronously — no coroutine hop per motion event.
                    controller.drag(dragAmount)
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
                var zoomCancelledSwipe = false
                // Velocity has to be measured in a frame that isn't moving. Pointer positions are
                // reported in the card's LOCAL space, and the card is translated by graphicsLayer
                // to follow the finger — so during a swipe the local position barely changes and
                // the measured speed comes out far too low, losing flicks. Accumulating the pan
                // deltas gives a stable, translation-independent track.
                var travel = Offset.Zero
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
                            controller.drag(panChange)
                            travel += panChange
                        }
                        event.changes.firstOrNull { it.pressed }
                            ?.let { velocityTracker.addPosition(it.uptimeMillis, travel) }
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
        deckSize = controller.size,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                // This photo has been committed and is already drawn as a flying card; the deck
                // just hasn't recomposed to the next one yet. Hide the stale copy for that single
                // frame so the photo isn't briefly visible in two places at once.
                if (controller.isCommitted(item.id)) {
                    alpha = 0f
                    return@graphicsLayer
                }
                alpha = 1f
                val ox = controller.offsetX
                val oy = controller.offsetY
                val width = controller.size.width.takeIf { it > 0 } ?: 1
                // During a downward "return" (undo) drag, hold the top card still and let the
                // previous card slide back in over it. If the top card also moved down it would
                // lurch to its background slot the instant the cards swap — the old "broken" feel.
                val returnDrag = controller.canUndo && oy > 0f && oy > abs(ox)
                translationX = if (returnDrag) 0f else ox
                translationY = if (returnDrag) 0f else oy
                rotationZ = if (returnDrag) 0f else (ox / width) * 11f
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
                val context = LocalContext.current
                // A postage-stamp source, blurred gently, stretched to fill. This used to request
                // the photo at FULL card size (1280 px for JXL) and then apply a 36.dp blur to it
                // — a full-screen RenderEffect over a multi-megapixel bitmap, every frame the card
                // moved. Blurring 96 px and letting the GPU scale it up is visually identical (it's
                // an out-of-focus wash by definition) for a tiny fraction of the cost, and it no
                // longer duplicates the foreground's full-size request.
                val backdropRequest = remember(item.uri) {
                    ImageRequest.Builder(context)
                        .data(item.uri)
                        .size(Size(BackdropSourcePx, BackdropSourcePx))
                        .build()
                }
                AsyncImage(
                    model = backdropRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .matchParentSize()
                        .blur(12.dp),
                )
                Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.52f)))
            }

            // Foreground: the media itself, in its true aspect ratio. ProgressiveImage shows a
            // cached low-res layer instantly and sharpens when the full decode lands — heavy
            // originals (JPEG XL) otherwise leave the card blank for seconds.
            if (item.isVideo && isTop) {
                // First-frame poster under the player so there's no flash before playback starts.
                ProgressiveImage(
                    item = item,
                    contentDescription = null,
                    targetSize = cardTargetSize,
                    modifier = Modifier.fillMaxSize(),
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
