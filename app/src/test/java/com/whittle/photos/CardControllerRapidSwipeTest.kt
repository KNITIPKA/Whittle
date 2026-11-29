package com.whittle.photos

import android.net.TestUri
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import com.whittle.photos.data.MediaItem
import com.whittle.photos.ui.CardController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.suspendCancellableCoroutine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards the two swipe-deck regressions found on device.
 *
 * The deck commits a swipe synchronously but learns the new index through a StateFlow, so it
 * arrives a frame later. Everything here exercises that window: swipes landing faster than the
 * ViewModel's index can propagate.
 */
class CardControllerRapidSwipeTest {

    /** Animations park on the first frame and never advance, so nothing here depends on timing. */
    private object NeverTicks : MonotonicFrameClock {
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R =
            suspendCancellableCoroutine { }
    }

    private val cardWidth = 1000
    private val cardHeight = 2000

    private fun item(id: Long) = MediaItem(
        id = id,
        uri = TestUri,
        displayName = "photo_$id.jpg",
        bucketId = 1L,
        bucketName = "Camera",
        dateSeconds = 1_700_000_000L,
        sizeBytes = 1024L,
        isVideo = false,
        durationMs = 0L,
    )

    private class Harness {
        val kept = mutableListOf<Unit>()
        val deleted = mutableListOf<Unit>()
    }

    private fun controller(deck: List<MediaItem>, harness: Harness): CardController {
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob() + NeverTicks)
        return CardController(scope).apply {
            size = IntSize(cardWidth, cardHeight)
            onKeep = { harness.kept += Unit }
            onDelete = { harness.deleted += Unit }
            onDeckChanged(deck, 0)
        }
    }

    /** Drag clear of the commit threshold and release, with no flick velocity. */
    private fun CardController.swipe(dx: Float) {
        drag(Offset(dx, 0f))
        onDragEnd()
    }

    @Test
    fun `a swipe committed before the deck advances takes the next card, not a repeat`() {
        val deck = List(5) { item(it.toLong()) }
        val harness = Harness()
        val c = controller(deck, harness)

        // Three swipes inside one frame: onDeckChanged is NOT called in between, exactly as
        // happens when the user swipes faster than the ViewModel's index can reach composition.
        c.swipe(400f)
        c.swipe(400f)
        c.swipe(400f)

        assertEquals("every swipe must commit — none may be dropped", 3, harness.kept.size)
        assertEquals(
            "each commit must consume the NEXT photo",
            listOf(0L, 1L, 2L),
            c.flying.map { it.item.id },
        )
    }

    @Test
    fun `the drag offset is always zero after a commit`() {
        val deck = List(5) { item(it.toLong()) }
        val c = controller(deck, Harness())

        c.swipe(400f)
        assertEquals(0f, c.offsetX, 0.001f)
        assertEquals(0f, c.offsetY, 0.001f)

        c.swipe(-400f)
        assertEquals(0f, c.offsetX, 0.001f)
        assertEquals(0f, c.offsetY, 0.001f)
    }

    /**
     * The actual on-device bug: a rejected commit used to return without clearing the offset, so
     * the next gesture accumulated on top of it and could commit the OPPOSITE way to the swipe.
     */
    @Test
    fun `a commit with the deck exhausted leaves no offset to contaminate the next swipe`() {
        val deck = listOf(item(0L))
        val harness = Harness()
        val c = controller(deck, harness)

        c.swipe(400f)                                   // consumes the only card
        assertEquals(1, harness.kept.size)

        c.drag(Offset(400f, 0f))                        // nothing left to commit
        c.onDragEnd()
        assertEquals("no card left, so nothing may commit", 1, harness.kept.size)
        assertEquals("a rejected commit must still reset the card", 0f, c.offsetX, 0.001f)

        // Now swipe LEFT. With a stale +400 still on the card this used to land as a right swipe.
        c.drag(Offset(-400f, 0f))
        c.onDragEnd()
        assertEquals("a left swipe must never register as a keep", 1, harness.kept.size)
    }

    @Test
    fun `swiping left after a right commit never fires the opposite action`() {
        val deck = List(6) { item(it.toLong()) }
        val harness = Harness()
        val c = controller(deck, harness)

        // Alternate directions as fast as possible, with no deck update in between.
        c.swipe(400f)
        c.swipe(-400f)
        c.swipe(400f)
        c.swipe(-400f)

        assertEquals("two right swipes → two keeps", 2, harness.kept.size)
        assertEquals("two left swipes → two deletes", 2, harness.deleted.size)
    }

    @Test
    fun `the in-flight count is drawn down as the deck catches up`() {
        val deck = List(6) { item(it.toLong()) }
        val harness = Harness()
        val c = controller(deck, harness)

        c.swipe(400f)
        c.swipe(400f)
        // Composition catches up with both commits.
        c.onDeckChanged(deck, 2)

        c.swipe(400f)
        assertEquals(
            "after catching up, the next swipe takes the card actually on top",
            listOf(0L, 1L, 2L),
            c.flying.map { it.item.id },
        )
    }

    @Test
    fun `undo drops the restored card's flight before it can be swiped again`() {
        val deck = List(4) { item(it.toLong()) }
        val c = controller(deck, Harness())

        c.swipe(400f)
        c.swipe(-400f)
        c.onDeckChanged(deck, 2)
        c.onDeckChanged(deck, 1)

        assertEquals(listOf(0L), c.flying.map { it.item.id })

        c.swipe(400f)

        assertEquals(listOf(0L, 1L), c.flying.map { it.item.id })
        assertEquals(1, c.flying.last().washDirection)
    }

    @Test
    fun `a sub-threshold drag commits nothing`() {
        val deck = List(3) { item(it.toLong()) }
        val harness = Harness()
        val c = controller(deck, harness)

        c.drag(Offset(cardWidth * 0.05f, 0f))
        c.onDragEnd()

        assertEquals(0, harness.kept.size)
        assertEquals(0, harness.deleted.size)
        assertTrue("nothing should be flying", c.flying.isEmpty())
    }

    /**
     * The return gesture snaps home instead of springing. An under-damped settle here made the
     * returning card visibly bounce, and strobed the return preview as the offset rang through
     * zero.
     */
    @Test
    fun `committing a return leaves the card exactly at centre`() {
        val deck = List(3) { item(it.toLong()) }
        val harness = Harness()
        var undos = 0
        val c = controller(deck, harness).apply {
            canUndo = true
            onUndo = { undos++ }
            onDeckChanged(deck, 1)
        }

        c.drag(Offset(0f, cardHeight * 0.5f))
        c.onDragEnd()

        assertEquals(1, undos)
        assertEquals("the return must land, not ring", 0f, c.offsetY, 0.001f)
        assertEquals(0f, c.offsetX, 0.001f)
        assertEquals("a return removes no card", 0, harness.kept.size + harness.deleted.size)
        assertEquals(0f, c.downProgress, 0.001f)
        assertEquals(1f, c.returnPreviewProgress, 0.001f)

        c.onDeckChanged(deck, 0)

        assertEquals(0f, c.returnPreviewProgress, 0.001f)
        assertEquals(0L, c.topItem?.id)
    }

    @Test
    fun `a sideways swipe that drifts down never triggers return`() {
        val deck = List(3) { item(it.toLong()) }
        val harness = Harness()
        var undos = 0
        val c = controller(deck, harness).apply {
            canUndo = true
            onUndo = { undos++ }
            onDeckChanged(deck, 1)
        }

        c.drag(Offset(-40f, 10f))
        c.drag(Offset(-250f, 490f))

        assertEquals(0f, c.returnPreviewProgress, 0.001f)
        c.onDragEnd()
        assertEquals(0, undos)
        assertEquals(1, harness.deleted.size)
    }

    @Test
    fun `a cancelled downward drag never commits and cannot affect the next swipe`() {
        val deck = List(3) { item(it.toLong()) }
        val harness = Harness()
        var undos = 0
        val c = controller(deck, harness).apply {
            canUndo = true
            onUndo = { undos++ }
            onDeckChanged(deck, 1)
        }

        c.drag(Offset(0f, 500f))
        c.settleToCenter()
        c.onDragEnd()

        assertEquals(0, undos)
        assertEquals(0f, c.returnPreviewProgress, 0.001f)
        c.swipe(400f)
        assertEquals(0, undos)
        assertEquals(1, harness.kept.size)
    }

    @Test
    fun `a committed card is hidden only until the deck moves past it`() {
        val deck = List(4) { item(it.toLong()) }
        val c = controller(deck, Harness())

        c.swipe(400f)
        assertTrue("the committed photo is still composed, so it must hide", c.isCommitted(0L))
        assertNotEquals(true, c.isCommitted(1L))

        c.onDeckChanged(deck, 1)
        assertNotEquals("once the deck advances, nothing is mid-commit", true, c.isCommitted(0L))
    }
}
