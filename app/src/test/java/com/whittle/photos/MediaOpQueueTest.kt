package com.whittle.photos

import android.net.TestUri
import com.whittle.photos.data.MediaItem
import com.whittle.photos.data.MediaOp
import com.whittle.photos.data.MediaOpQueue
import com.whittle.photos.data.MediaOpSource
import com.whittle.photos.data.OpType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaOpQueueTest {
    @Test
    fun `requests wait in order for the active result`() {
        val queue = MediaOpQueue()
        val trash = operation(OpType.Trash, 1)
        val favorite = operation(OpType.Favorite, 1)
        queue.enqueue(trash)
        val active = requireNotNull(queue.next())
        queue.enqueue(favorite)

        assertEquals(trash, active)
        assertNull(queue.next())
        queue.complete(active, success = true)

        val next = requireNotNull(queue.next())
        assertEquals(favorite, next)
        queue.complete(active, success = true)
        assertNull(queue.next())
        queue.complete(next, success = true)
        assertTrue(queue.isEmpty)
    }

    @Test
    fun `large requests are split at the MediaStore limit`() {
        val queue = MediaOpQueue()
        val delete = operation(OpType.Delete, 4_001)
        queue.enqueue(delete)

        val sizes = listOf(2_000, 2_000, 1)
        val items = sizes.flatMap { size ->
            val chunk = requireNotNull(queue.next())
            assertEquals(size, chunk.items.size)
            assertEquals(delete.type, chunk.type)
            assertEquals(delete.source, chunk.source)
            queue.complete(chunk, success = true)
            chunk.items
        }

        assertEquals(delete.items, items)
        assertTrue(queue.isEmpty)
    }

    @Test
    fun `failed chunks discard the rest of their action and preserve later actions`() {
        val queue = MediaOpQueue()
        val delete = operation(OpType.Delete, 4_001)
        val restore = operation(OpType.Untrash, 1).copy(source = MediaOpSource.SystemTrash)
        queue.enqueue(delete)
        queue.enqueue(restore)

        queue.complete(requireNotNull(queue.next()), success = true)
        val failed = requireNotNull(queue.next())
        val unfinished = queue.complete(failed, success = false)

        assertEquals(delete.items.drop(2_000), unfinished)
        assertEquals(restore, queue.next())
    }

    private fun operation(type: OpType, count: Int) = MediaOp(
        type = type,
        items = List(count) { index ->
            MediaItem(
                id = index.toLong(),
                uri = TestUri,
                displayName = "photo_$index.jpg",
                bucketId = 1L,
                bucketName = "Camera",
                dateSeconds = 1_700_000_000L,
                sizeBytes = 1024L,
                isVideo = false,
                durationMs = 0L,
            )
        },
        source = MediaOpSource.Library,
    )
}
