package com.sift.photos.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import com.sift.photos.theme.Motion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Drag fractions required to commit each gesture (of card width / height). */
private const val DismissFraction = 0.18f
private const val FavoriteFraction = 0.16f
// How far down you pull to return the previous card. Tuned so the card returning from
// off-screen tracks your finger at a calm pace (a smaller value makes it whip in too fast,
// especially a favorite returning from the top, which travels a full card-height).
private const val UndoFraction = 0.20f

/** Tiny travel a flick must still cover, so a stationary release never counts as a swipe. */
private const val FlickMinFraction = 0.04f

/**
 * Holds the live drag/animation state for the top card and exposes programmatic
 * actions so the on-screen buttons can drive the same animations.
 *
 * [initialOffset] lets a card start off-screen (used for the undo "return" so it
 * never flashes at the centre for a frame before animating in).
 */
class CardController(
    private val scope: CoroutineScope,
    initialOffset: Offset = Offset.Zero,
) {

    val offset = Animatable(initialOffset, Offset.VectorConverter)

    var size by mutableStateOf(IntSize.Zero)
    /** Speed (px/s) above which a quick flick commits, even on a short drag. Set from density. */
    var velocityThreshold: Float = 1800f
    /** Whether a swipe-down "return" is currently possible (something to undo). */
    var canUndo by mutableStateOf(false)

    /** When false (the favourite feature is off — no MANAGE_MEDIA), a swipe-up does nothing:
     *  the favourite stamp never shows and the up-fling commit is suppressed. */
    var favoriteEnabled = true
    var onKeep: () -> Unit = {}
    var onDelete: () -> Unit = {}
    var onFavorite: () -> Unit = {}
    var onUndo: () -> Unit = {}

    /** Fired immediately when a horizontal swipe is committed, before the animation. */
    var onFling: (direction: Int) -> Unit = {}

    /** Fired the instant a swipe-up (favorite) commits, before its animation — so the haptic
     *  lands at the moment of decision, exactly like the left/right swipes. */
    var onFlingUp: () -> Unit = {}

    /** Fired the instant a swipe-down (return/undo) commits. */
    var onReturn: () -> Unit = {}

    var isLeaving by mutableStateOf(false)
        private set

    /** True while a sub-threshold drag is springing back to centre (suppresses swipe stamps so the
     *  return bounce can't briefly flash KEEP/DELETE/FAVORITE as it crosses the centre). */
    var settling by mutableStateOf(false)
        private set

    /** True while the card animates back in after an undo (suppresses swipe stamps). */
    var isEntering by mutableStateOf(initialOffset != Offset.Zero)
        private set

    /**
     * Signed horizontal progress: +1 fully "keep", -1 fully "delete".
     * Zero while the drag is vertical-dominant or within a small dead-zone, so the
     * KEEP/DELETE stamp never appears on a tiny move or during an up/down swipe.
     */
    val progress: Float
        get() {
            val width = size.width
            if (width <= 0) return 0f
            val x = offset.value.x
            val y = offset.value.y
            if (abs(y) >= abs(x)) return 0f
            val span = width * DismissFraction
            val dead = width * 0.06f
            return when {
                x > dead -> ((x - dead) / (span - dead)).coerceIn(0f, 1f)
                x < -dead -> ((x + dead) / (span - dead)).coerceIn(-1f, 0f)
                else -> 0f
            }
        }

    /** Upward progress toward "favorite", 0..1 (only when the drag is mostly upward). */
    val favoriteProgress: Float
        get() {
            if (!favoriteEnabled) return 0f
            val height = size.height
            if (height <= 0) return 0f
            val up = -offset.value.y
            if (up <= 0f || abs(offset.value.x) > up) return 0f
            return (up / (height * FavoriteFraction)).coerceIn(0f, 1f)
        }

    /**
     * How far the top card has moved toward leaving in ANY committing direction — sideways
     * (keep/delete) or up (favorite), 0..1. The background cards advance on this, so the next
     * card has already slid into place by the time the top one leaves, whichever way it went.
     * (A downward return doesn't remove the top card, so it's deliberately excluded.)
     */
    val leaveProgress: Float
        get() = maxOf(abs(progress), favoriteProgress)

    /** Downward progress toward "undo / return", 0..1 (only when mostly downward and undo is possible). */
    val downProgress: Float
        get() {
            if (!canUndo) return 0f
            val height = size.height
            if (height <= 0) return 0f
            val down = offset.value.y
            if (down <= 0f || abs(offset.value.x) > down) return 0f
            return (down / (height * UndoFraction)).coerceIn(0f, 1f)
        }

    suspend fun drag(delta: Offset) {
        if (isLeaving) return
        settling = false
        offset.snapTo(offset.value + delta)
    }

    fun onDragEnd(velocity: Offset = Offset.Zero) {
        val width = size.width
        val height = size.height
        if (width <= 0 || height <= 0) return
        val x = offset.value.x
        val y = offset.value.y
        val vx = velocity.x
        val vy = velocity.y
        // A fast flick commits even when the card hasn't travelled the full distance.
        val flickX = abs(vx) > velocityThreshold && abs(vx) > abs(vy) && abs(x) > width * FlickMinFraction
        val flickUp = vy < -velocityThreshold && abs(vy) > abs(vx) && -y > height * FlickMinFraction
        when {
            favoriteEnabled && (-y > height * FavoriteFraction || flickUp) && abs(y) > abs(x) -> flingUp()
            // No flick shortcut for the return: it commits only once the drag has pulled the
            // previous card all the way to centre (downProgress == 1), so the swap is seamless
            // instead of snapping in from a half-finished position.
            canUndo && y > height * UndoFraction && abs(y) > abs(x) -> {
                onReturn()
                onUndo()
                springBack()
            }
            x > width * DismissFraction || (flickX && vx > 0) -> flingAway(direction = 1)
            x < -width * DismissFraction || (flickX && vx < 0) -> flingAway(direction = -1)
            else -> springBack()
        }
    }

    fun flingAway(direction: Int) {
        if (isLeaving) return
        isLeaving = true
        onFling(direction)
        scope.launch {
            val width = if (size.width > 0) size.width.toFloat() else 1200f
            offset.animateTo(
                targetValue = Offset(direction * width * 1.55f, offset.value.y + 60f),
                animationSpec = tween(durationMillis = 200, easing = FastOutLinearInEasing),
            )
            if (direction > 0) onKeep() else onDelete()
        }
    }

    private fun flingUp() {
        if (isLeaving) return
        isLeaving = true
        onFlingUp() // haptic at the moment of commit, matching the left/right swipes
        scope.launch {
            val height = if (size.height > 0) size.height.toFloat() else 2000f
            offset.animateTo(
                targetValue = Offset(offset.value.x, -height * 1.4f),
                // Same spec as flingAway so favorite leaves with the exact feel of keep/delete.
                animationSpec = tween(durationMillis = 200, easing = FastOutLinearInEasing),
            )
            onFavorite()
        }
    }

    /** Spring the card back to centre without committing a swipe — used when a single-finger
     *  drag turns into a pinch-zoom, so a partial-swipe offset isn't left stranded off-centre. */
    fun settleToCenter() {
        if (isLeaving) return
        springBack()
    }

    private fun springBack() {
        settling = true
        scope.launch {
            try {
                // A quick, mostly-damped snap back to centre: it zips home with just a sliver
                // of life so the release feels tactile, not floaty or wobbly.
                offset.animateTo(
                    targetValue = Offset.Zero,
                    animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
                )
            } finally {
                settling = false
            }
        }
    }

    /** Animate a card that started off-screen back to the centre (undo "return"). */
    fun animateIn() {
        scope.launch {
            isEntering = true
            // Emphasized decelerate: the card rushes back in from off-screen and eases to a
            // calm stop, so an undo reads as instant rather than a slow glide.
            offset.animateTo(
                targetValue = Offset.Zero,
                animationSpec = tween(durationMillis = Motion.Enter, easing = Motion.EmphasizedDecelerate),
            )
            isEntering = false
        }
    }
}

@Composable
fun rememberCardController(
    key: Any?,
    initialOffset: Offset,
    onKeep: () -> Unit,
    onDelete: () -> Unit,
    onFavorite: () -> Unit,
    onUndo: () -> Unit,
    onFling: (direction: Int) -> Unit,
    onFlingUp: () -> Unit,
    onReturn: () -> Unit,
): CardController {
    val scope = rememberCoroutineScope()
    val flickThreshold = with(LocalDensity.current) { 700.dp.toPx() }
    // A new controller (and fresh offset) is created for every new top card.
    return remember(key) { CardController(scope, initialOffset) }.also {
        it.velocityThreshold = flickThreshold
        it.onKeep = onKeep
        it.onDelete = onDelete
        it.onFavorite = onFavorite
        it.onUndo = onUndo
        it.onFling = onFling
        it.onFlingUp = onFlingUp
        it.onReturn = onReturn
    }
}
