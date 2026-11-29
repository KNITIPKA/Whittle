package com.whittle.photos.ui

import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import com.whittle.photos.theme.Motion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.whittle.photos.data.MediaItem
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Drag fractions required to commit each gesture (of card width / height). */
private const val DismissFraction = 0.18f
private const val FavoriteFraction = 0.16f
// How far down you pull to return the previous card. Tuned so the card returning from
// off-screen tracks your finger at a calm pace (a smaller value makes it whip in too fast,
// especially a favorite returning from the top, which travels a full card-height).
private const val UndoFraction = 0.20f

/** A deliberate return should point clearly down even when a sideways swipe drifts. */
private const val ReturnDirectionRatio = 1.35f

private enum class DragDirection { Horizontal, Up, Return, Other }

/** Tiny travel a flick must still cover, so a stationary release never counts as a swipe. */
private const val FlickMinFraction = 0.04f

/** How long a committed card takes to clear the screen. Purely cosmetic now — the deck has
 *  already moved on to the next card by the time this plays. */
private const val FlightMillis = 200

/**
 * A card that has already been committed and is only animating off-screen. It is no longer
 * the top card and no longer accepts input: the deck advanced to the next photo the instant
 * the swipe was decided, and this is just the departing frame catching up.
 *
 * [washDirection] freezes the colour wash + stamp the card had at the moment of commit
 * (-1 delete, +1 keep, 0 favorite-up) so the exit still reads as a decision.
 */
@Stable
class FlyingCard(
    val item: MediaItem,
    val washDirection: Int,
    val isFavorite: Boolean,
    startX: Float,
    startY: Float,
) {
    var x by mutableFloatStateOf(startX)
        internal set
    var y by mutableFloatStateOf(startY)
        internal set
}

/**
 * Holds the live drag state for the top card, the list of cards currently flying away, and
 * programmatic actions so the on-screen dock buttons drive the same motion as a swipe.
 *
 * The important property: **committing a swipe never blocks input.** A commit hands the
 * departing photo to [flying] (which animates independently), snaps the top-card offset back
 * to centre and advances the deck in the same frame. There is no "leaving" state to wait out,
 * so you can swipe as fast as your thumb moves. The previous design awaited the 200 ms exit
 * animation before advancing, which is what made fast sorting feel stuck.
 *
 * The drag offset is plain float state written synchronously from the pointer handler — not an
 * `Animatable` driven through a coroutine — so a drag costs two state writes per motion event
 * and is read only in the draw phase (never recomposing the deck).
 */
@Stable
class CardController(private val scope: CoroutineScope) {

    // --- Top card drag offset (plain float state: no boxing, no coroutine per event) ---

    private var dragX by mutableFloatStateOf(0f)
    private var dragY by mutableFloatStateOf(0f)
    private var dragDirection by mutableStateOf<DragDirection?>(null)
    private var dragging = false

    /** Extra offset for a card animating back in after an undo, blended out by [entryT]. */
    private var entryX = 0f
    private var entryY = 0f
    private var entryT by mutableFloatStateOf(1f)
    private var entryGeneration = 0

    /** The top card's total on-screen offset, drag plus any un-finished undo re-entry. */
    val offsetX: Float get() = dragX + entryX * (1f - entryT)
    val offsetY: Float get() = dragY + entryY * (1f - entryT)

    var size by mutableStateOf(IntSize.Zero)

    /** Speed (px/s) above which a quick flick commits, even on a short drag. Set from density. */
    var velocityThreshold: Float = 1800f

    /** Whether a swipe-down "return" is currently possible (something to undo). */
    var canUndo by mutableStateOf(false)

    /** When false (the favourite feature is off — no MANAGE_MEDIA), a swipe-up does nothing:
     *  the favourite stamp never shows and the up-fling commit is suppressed. */
    var favoriteEnabled = true

    /**
     * The deck as composition currently sees it. [baseIndex] is the ViewModel's index, which only
     * reaches composition on the frame AFTER a commit — see [pendingCommits].
     */
    private var deck: List<MediaItem> = emptyList()
    private var baseIndex: Int = 0

    /**
     * Commits made that composition hasn't caught up with yet.
     *
     * A commit advances the ViewModel synchronously, but the new index arrives through a StateFlow
     * and so lands one frame later. Without this, a second swipe inside that window found the
     * already-committed photo still sitting in [topItem] and was rejected — and the rejection path
     * returned without clearing the drag offset, so the *next* gesture accumulated on top of a
     * stale offset and could commit in the opposite direction to the one the user swiped. Counting
     * the in-flight commits instead means a fast swipe simply takes the next card, and none are
     * dropped.
     */
    private var pendingCommits: Int = 0
    private var returningId by mutableStateOf<Long?>(null)

    /** The photo a commit would act on right now, accounting for commits still in flight. */
    val topItem: MediaItem? get() = deck.getOrNull(baseIndex + pendingCommits)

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

    /** Cards that have been committed and are animating off-screen. Rendered above the stack. */
    val flying: SnapshotStateList<FlyingCard> = mutableStateListOf()

    /** True while a sub-threshold drag is springing back to centre (suppresses swipe stamps so the
     *  return bounce can't briefly flash KEEP/DELETE/FAVORITE as it crosses the centre). */
    var settling by mutableStateOf(false)
        private set

    /** True while the card animates back in after an undo (suppresses swipe stamps). */
    var isEntering by mutableStateOf(false)
        private set

    private var settleJob: Job? = null
    private var settleGeneration = 0

    /**
     * Ids handed to [flying] whose commit composition hasn't caught up with yet.
     *
     * A commit is synchronous, but the new index reaches composition on the next frame, so for
     * that frame the departing photo is still the composed top card *and* is already drawn as a
     * flying card. [isCommitted] lets the top slot hide itself then (the flying copy is the one you
     * should see), and it keeps [leaveProgress] pinned so the cards behind hold their advanced
     * position instead of snapping backwards for a frame.
     */
    private val committedIds = mutableStateListOf<Long>()

    /** True while [id] has been committed but hasn't left composition yet. */
    fun isCommitted(id: Long): Boolean = committedIds.contains(id)

    // --- Progress readouts (all read in the draw phase; never during composition) ---

    /**
     * Signed horizontal progress: +1 fully "keep", -1 fully "delete".
     * Zero while the drag is vertical-dominant or within a small dead-zone, so the
     * KEEP/DELETE stamp never appears on a tiny move or during an up/down swipe.
     */
    val progress: Float
        get() {
            val width = size.width
            if (width <= 0) return 0f
            val x = dragX
            if (dragDirection != DragDirection.Horizontal) return 0f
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
            if (!favoriteEnabled || dragDirection != DragDirection.Up) return 0f
            val height = size.height
            if (height <= 0) return 0f
            val up = -dragY
            if (up <= 0f) return 0f
            return (up / (height * FavoriteFraction)).coerceIn(0f, 1f)
        }

    /**
     * How far the top card has moved toward leaving in ANY committing direction — sideways
     * (keep/delete) or up (favorite), 0..1. The background cards advance on this, so the next
     * card has already slid into place by the time the top one leaves, whichever way it went.
     * (A downward return doesn't remove the top card, so it's deliberately excluded.)
     */
    val leaveProgress: Float
        get() = if (committedIds.isNotEmpty()) 1f else maxOf(abs(progress), favoriteProgress)

    /** Downward progress toward "undo / return", 0..1 (only when mostly downward and undo is possible). */
    val downProgress: Float
        get() {
            if (!isReturnDragging) return 0f
            // Suppressed while springing back, exactly like the swipe stamps. The spring is
            // deliberately under-damped, so on a cancelled return drag the offset oscillates
            // through zero — and since the deck shows/hides the whole return preview on
            // `downProgress > 0`, that made the preview card strobe in and out as it rang.
            if (settling) return 0f
            val height = size.height
            if (height <= 0) return 0f
            val down = dragY
            if (down <= 0f) return 0f
            return (down / (height * UndoFraction)).coerceIn(0f, 1f)
        }

    val isReturnDragging: Boolean get() = canUndo && dragDirection == DragDirection.Return

    val returnPreviewProgress: Float get() = if (returningId != null) 1f else downProgress

    // --- Dragging ---

    /**
     * Move the top card by [delta]. Synchronous by design: the pointer handler calls this
     * directly instead of launching a coroutine per motion event.
     *
     * Deliberately does no threshold detection. It used to compute [progress] and
     * [favoriteProgress] both before and after the move — four evaluations per touch event — purely
     * to fire a haptic the moment the commit threshold was crossed. That tap was the middle of the
     * three buzzes a single swipe produced, and dropping it makes the drag cheaper as well as
     * cleaner: the one haptic that matters now fires on commit instead.
     */
    fun drag(delta: Offset) {
        if (returningId != null || delta == Offset.Zero) return
        if (!dragging) {
            cancelSettle()
            dragX = 0f
            dragY = 0f
            dragDirection = when {
                delta.y > ReturnDirectionRatio * abs(delta.x) -> DragDirection.Return
                -delta.y > abs(delta.x) -> DragDirection.Up
                abs(delta.x) >= abs(delta.y) -> DragDirection.Horizontal
                else -> DragDirection.Other
            }
            dragging = true
        }
        dragX += delta.x
        dragY += delta.y
    }

    fun onDragEnd(velocity: Offset = Offset.Zero) {
        if (!dragging) return
        dragging = false
        val width = size.width
        val height = size.height
        if (width <= 0 || height <= 0) {
            resetTop()
            return
        }
        val x = dragX
        val y = dragY
        val vx = velocity.x
        val vy = velocity.y
        // A fast flick commits even when the card hasn't travelled the full distance.
        val flickX = abs(vx) > velocityThreshold && abs(vx) > abs(vy) &&
            abs(x) > width * FlickMinFraction && x * vx > 0f
        val flickUp = vy < -velocityThreshold && abs(vy) > abs(vx) && -y > height * FlickMinFraction
        val returned = if (isReturnDragging && pendingCommits == 0 && y >= height * UndoFraction &&
            y > ReturnDirectionRatio * abs(x)
        ) deck.getOrNull(baseIndex - 1) else null
        when {
            returned != null -> {
                // Keep the centred preview visible until the same item becomes the top slot.
                returningId = returned.id
                resetTop()
                onReturn()
                onUndo()
            }
            dragDirection == DragDirection.Up && favoriteEnabled && (-y > height * FavoriteFraction || flickUp) -> flingUp()
            dragDirection == DragDirection.Horizontal && (abs(x) > width * DismissFraction || flickX) ->
                flingAway(direction = if (x > 0f) 1 else -1)
            else -> springBack()
        }
    }

    // --- Commits: advance the deck NOW, animate the departing card separately ---

    fun flingAway(direction: Int) {
        // Reset FIRST, unconditionally. The old code returned early when there was nothing to
        // commit and left the drag offset where the finger had dragged it — which the next gesture
        // then accumulated on top of, producing a commit in the wrong direction.
        val item = claimTopCard() ?: run { resetTop(); return }
        onFling(direction)
        launchFlight(
            card = FlyingCard(
                item = item,
                washDirection = direction,
                isFavorite = false,
                startX = offsetX,
                startY = offsetY,
            ),
            targetX = direction * cardWidth() * 1.55f,
            targetY = offsetY + 60f,
        )
        resetTop()
        if (direction > 0) onKeep() else onDelete()
    }

    private fun flingUp() {
        val item = claimTopCard() ?: run { resetTop(); return }
        onFlingUp() // haptic at the moment of commit, matching the left/right swipes
        launchFlight(
            card = FlyingCard(
                item = item,
                washDirection = 0,
                isFavorite = true,
                startX = offsetX,
                startY = offsetY,
            ),
            targetX = offsetX,
            targetY = -cardHeight() * 1.4f,
        )
        resetTop()
        onFavorite()
    }

    /**
     * Take ownership of the card a commit should act on, or null when the deck is exhausted.
     *
     * Advances [pendingCommits] so an immediately-following commit takes the NEXT photo rather than
     * being rejected — the ViewModel's own index advances per call the same way, so the two stay in
     * step even when several swipes land inside a single frame.
     */
    private fun claimTopCard(): MediaItem? {
        val item = topItem?.takeIf { returningId == null } ?: return null
        pendingCommits++
        committedIds += item.id
        return item
    }

    /**
     * Tell the controller what composition currently sees. Called from the deck every composition.
     * As the ViewModel's index catches up with the commits already made, the in-flight count is
     * drawn down and the committed ids that have left the visible window are released.
     */
    fun onDeckChanged(media: List<MediaItem>, currentIndex: Int) {
        val previousIndex = baseIndex
        val advanced = currentIndex - previousIndex
        if (advanced != 0 || deck !== media) returningId = null
        deck = media
        baseIndex = currentIndex
        if (advanced > 0) {
            pendingCommits = (pendingCommits - advanced).coerceAtLeast(0)
        } else if (advanced < 0) {
            // Went backwards (an undo, or a new session): nothing is in flight any more.
            pendingCommits = 0
            if (flying.isNotEmpty()) {
                val restored = media.subList(currentIndex, previousIndex.coerceAtMost(media.size))
                flying.removeAll { card -> restored.any { it.id == card.item.id } }
            }
        }
        // A committed photo only needs hiding while it is still one of the composed cards. Once
        // the deck has scrolled past it, it is gone from composition and the entry can go too.
        if (committedIds.isNotEmpty()) {
            if (pendingCommits == 0) {
                committedIds.clear()
            } else {
                val visible = HashSet<Long>(VisibleCards)
                for (i in currentIndex until currentIndex + VisibleCards) {
                    media.getOrNull(i)?.let { visible += it.id }
                }
                committedIds.retainAll { it in visible }
            }
        }
    }

    private fun launchFlight(card: FlyingCard, targetX: Float, targetY: Float) {
        // A restored card can be swiped again before its first exit animation finishes.
        flying.removeAll { it.item.id == card.item.id }
        flying += card
        scope.launch {
            try {
                val spec = tween<Float>(durationMillis = FlightMillis, easing = FastOutLinearInEasing)
                val fromX = card.x
                val fromY = card.y
                animate(initialValue = 0f, targetValue = 1f, animationSpec = spec) { t, _ ->
                    card.x = fromX + (targetX - fromX) * t
                    card.y = fromY + (targetY - fromY) * t
                }
            } finally {
                flying.remove(card)
            }
        }
    }

    /** Put the top slot back at centre, immediately, so the next card is already in place. */
    fun resetTop() {
        cancelSettle()
        dragging = false
        dragDirection = null
        entryGeneration++
        isEntering = false
        dragX = 0f
        dragY = 0f
        entryX = 0f
        entryY = 0f
        entryT = 1f
    }

    /** Spring the card back to centre without committing a swipe — used when a single-finger
     *  drag turns into a pinch-zoom, so a partial-swipe offset isn't left stranded off-centre. */
    fun settleToCenter() {
        if (!dragging) return
        dragging = false
        springBack()
    }

    private fun cancelSettle() {
        settleGeneration++
        settleJob?.cancel()
        settling = false
    }

    private fun springBack() {
        if (dragX == 0f && dragY == 0f) {
            dragDirection = null
            return
        }
        cancelSettle()
        val generation = settleGeneration
        settling = true
        settleJob = scope.launch {
            try {
                // A quick, mostly-damped snap back to centre: it zips home with just a sliver
                // of life so the release feels tactile, not floaty or wobbly.
                animate(
                    typeConverter = Offset.VectorConverter,
                    initialValue = Offset(dragX, dragY),
                    targetValue = Offset.Zero,
                    animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
                ) { value, _ ->
                    dragX = value.x
                    dragY = value.y
                }
            } finally {
                if (settleGeneration == generation) {
                    settling = false
                    dragDirection = null
                }
            }
        }
    }

    // --- Undo re-entry ---

    /**
     * Place a restored (undone) card off-screen on the side it left, synchronously, so it is
     * never drawn at the centre for a frame before the entry animation starts. Called from
     * composition the moment the undo lands (via a keyed `remember`), which is why it writes
     * only state that the draw phase reads.
     */
    fun armEntry(dx: Int, dy: Int) {
        if (dx == 0 && dy == 0) return
        entryGeneration++
        entryX = dx * cardWidth() * 1.12f
        entryY = dy * cardHeight() * 1.12f
        entryT = 0f
        isEntering = true
    }

    /** Animate a card armed by [armEntry] back to the centre. */
    suspend fun runEntry() {
        if (entryT >= 1f) return
        val generation = entryGeneration
        try {
            // Emphasized decelerate: the card rushes back in from off-screen and eases to a
            // calm stop, so an undo reads as instant rather than a slow glide.
            animate(
                initialValue = entryT,
                targetValue = 1f,
                animationSpec = tween(durationMillis = Motion.Enter, easing = Motion.EmphasizedDecelerate),
            ) { t, _ -> if (entryGeneration == generation) entryT = t }
        } finally {
            if (entryGeneration == generation) {
                entryT = 1f
                entryX = 0f
                entryY = 0f
                isEntering = false
            }
        }
    }

    private companion object {
        /** How many cards the deck composes at once (top plus the two behind it). */
        const val VisibleCards = 3
    }

    private fun cardWidth(): Float = if (size.width > 0) size.width.toFloat() else 1200f
    private fun cardHeight(): Float = if (size.height > 0) size.height.toFloat() else 2000f

}

@Composable
fun rememberCardController(
    /** Changes when a new sorting session starts, so the deck state resets. */
    sessionKey: Any?,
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
    // ONE controller for the whole session: it survives every card change, which is what lets a
    // commit advance the deck without waiting for (or being blocked by) the exit animation.
    return remember(sessionKey) { CardController(scope) }.also {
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
