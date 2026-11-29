package com.whittle.photos

import android.net.TestUri
import com.whittle.photos.data.LibraryMarkIds
import com.whittle.photos.data.MediaItem
import com.whittle.photos.data.projectLibraryMarks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryMarksTest {
    private val saved = LibraryMarkIds(
        marked = setOf(1L, 2L, 3L),
        kept = setOf(4L, 5L),
        favorites = setOf(6L, 7L, 8L),
    )

    @Test
    fun `limited access round trip keeps hidden marks and follows library order`() {
        val limited = projectLibraryMarks(media(7, 3, 4, 9, 2, 6), saved, preserveUnavailable = true)

        assertEquals(listOf(3L, 2L), limited.marked.map { it.id })
        assertEquals(setOf(4L), limited.kept)
        assertEquals(listOf(7L, 6L), limited.favorited.map { it.id })
        assertEquals(
            LibraryMarkIds(marked = setOf(1L), kept = setOf(5L), favorites = setOf(8L)),
            limited.unavailable,
        )
        val resaved = LibraryMarkIds(
            marked = limited.unavailable.marked + limited.marked.map { it.id },
            kept = limited.unavailable.kept + limited.kept,
            favorites = limited.unavailable.favorites + limited.favorited.map { it.id },
        )
        assertEquals(saved, resaved)

        val restored = projectLibraryMarks(media(8, 5, 1, 2, 7, 3, 4, 6), resaved, preserveUnavailable = false)

        assertEquals(listOf(1L, 2L, 3L), restored.marked.map { it.id })
        assertEquals(setOf(4L, 5L), restored.kept)
        assertEquals(listOf(8L, 7L, 6L), restored.favorited.map { it.id })
        assertEquals(LibraryMarkIds.Empty, restored.unavailable)
    }

    @Test
    fun `full access drops marks for missing files`() {
        val full = projectLibraryMarks(media(3, 5, 8), saved, preserveUnavailable = false)

        assertEquals(listOf(3L), full.marked.map { it.id })
        assertEquals(setOf(5L), full.kept)
        assertEquals(listOf(8L), full.favorited.map { it.id })
        assertEquals(LibraryMarkIds.Empty, full.unavailable)
    }

    @Test
    fun `empty limited access keeps all previously saved marks`() {
        val denied = projectLibraryMarks(emptyList(), saved, preserveUnavailable = true)

        assertTrue(denied.marked.isEmpty())
        assertTrue(denied.kept.isEmpty())
        assertTrue(denied.favorited.isEmpty())
        assertEquals(saved, denied.unavailable)
    }

    private fun media(vararg ids: Long): List<MediaItem> = ids.map { id ->
        MediaItem(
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
    }
}
