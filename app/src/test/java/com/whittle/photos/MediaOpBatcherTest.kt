package com.whittle.photos

import android.net.TestUri
import com.whittle.photos.data.MediaItem
import com.whittle.photos.data.MediaOpBatcher
import com.whittle.photos.data.OpType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The batching behind the fix for the "moving item to trash" panel appearing mid-sort.
 *
 * Each system MediaStore request starts MediaProvider's own activity, so what matters here is the
 * NUMBER of requests a sorting run produces, not just that the right photos end up trashed.
 */
class MediaOpBatcherTest {

    private fun item(id: Long, name: String = "photo_$id.jpg") = MediaItem(
        id = id,
        uri = TestUri,
        displayName = name,
        bucketId = 1L,
        bucketName = "Camera",
        dateSeconds = 1_700_000_000L,
        sizeBytes = 1024L,
        isVideo = false,
        durationMs = 0L,
    )

    @Test
    fun `a run of swipes drains as a single request`() {
        val batcher = MediaOpBatcher()
        repeat(25) { i -> batcher.enqueue(OpType.Trash, listOf(item(i.toLong()))) }

        val drained = batcher.drain()

        // The whole point: 25 swipes must become ONE system request, not 25.
        assertEquals(1, drained.size)
        assertEquals(OpType.Trash, drained[0].first)
        assertEquals(25, drained[0].second.size)
        assertTrue("drain must leave the batcher empty", batcher.isEmpty)
    }

    @Test
    fun `undo before the flush cancels the trash entirely`() {
        val batcher = MediaOpBatcher()
        val photo = item(7L)

        batcher.enqueue(OpType.Trash, listOf(photo))
        batcher.enqueue(OpType.Untrash, listOf(photo))

        // Neither half should reach the system: nothing ever happened as far as MediaStore knows.
        assertTrue(batcher.isEmpty)
        assertEquals(emptyList<Any>(), batcher.drain())
    }

    @Test
    fun `undo of one swipe leaves the others queued`() {
        val batcher = MediaOpBatcher()
        val a = item(1L)
        val b = item(2L)
        val c = item(3L)

        batcher.enqueue(OpType.Trash, listOf(a))
        batcher.enqueue(OpType.Trash, listOf(b))
        batcher.enqueue(OpType.Trash, listOf(c))
        batcher.enqueue(OpType.Untrash, listOf(b))

        assertEquals(2, batcher.pendingCount(OpType.Trash))
        assertEquals(0, batcher.pendingCount(OpType.Untrash))

        val drained = batcher.drain()
        assertEquals(1, drained.size)
        assertEquals(listOf(1L, 3L), drained[0].second.map { it.id })
    }

    @Test
    fun `an untrash with nothing pending still goes out`() {
        val batcher = MediaOpBatcher()
        // Restoring a photo whose trash was already flushed must reach the system for real.
        batcher.enqueue(OpType.Untrash, listOf(item(9L)))

        val drained = batcher.drain()
        assertEquals(1, drained.size)
        assertEquals(OpType.Untrash, drained[0].first)
    }

    @Test
    fun `favorite and unfavorite cancel the same way`() {
        val batcher = MediaOpBatcher()
        val photo = item(4L)

        batcher.enqueue(OpType.Favorite, listOf(photo))
        batcher.enqueue(OpType.Unfavorite, listOf(photo))

        assertTrue(batcher.isEmpty)
    }

    @Test
    fun `trash and favorite are independent and drain as separate requests`() {
        val batcher = MediaOpBatcher()
        batcher.enqueue(OpType.Trash, listOf(item(1L)))
        batcher.enqueue(OpType.Favorite, listOf(item(2L)))

        // Different MediaStore operations can't share one request, so two is correct here.
        val drained = batcher.drain()
        assertEquals(2, drained.size)
        assertEquals(setOf(OpType.Trash, OpType.Favorite), drained.map { it.first }.toSet())
    }

    @Test
    fun `re-queueing the same photo does not duplicate it`() {
        val batcher = MediaOpBatcher()
        val photo = item(5L)
        batcher.enqueue(OpType.Trash, listOf(photo))
        batcher.enqueue(OpType.Trash, listOf(photo))

        assertEquals(1, batcher.pendingCount(OpType.Trash))
    }

    @Test
    fun `a permanent delete is never cancelled by a later op`() {
        val batcher = MediaOpBatcher()
        val photo = item(6L)
        batcher.enqueue(OpType.Delete, listOf(photo))
        // Delete has no inverse; an untrash must not silently swallow it.
        batcher.enqueue(OpType.Untrash, listOf(photo))

        assertEquals(1, batcher.pendingCount(OpType.Delete))
        assertFalse(batcher.isEmpty)
    }

    @Test
    fun `enqueueing nothing changes nothing`() {
        val batcher = MediaOpBatcher()
        batcher.enqueue(OpType.Trash, emptyList())
        assertTrue(batcher.isEmpty)
    }

    @Test
    fun `a trash after a cancelled pair queues again`() {
        val batcher = MediaOpBatcher()
        val photo = item(8L)
        batcher.enqueue(OpType.Trash, listOf(photo))
        batcher.enqueue(OpType.Untrash, listOf(photo))
        assertTrue(batcher.isEmpty)

        // Swiping the restored card away again must be sent, not eaten by stale bookkeeping.
        batcher.enqueue(OpType.Trash, listOf(photo))
        assertEquals(1, batcher.pendingCount(OpType.Trash))
    }
}
