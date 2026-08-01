package com.whittle.photos

import android.net.TestUri
import com.whittle.photos.data.MediaItem
import com.whittle.photos.ui.ScrubberIndex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The date fast-scroller's index.
 *
 * It replaced a `List<String>` that held one entry per grid slot — tens of thousands of entries for
 * a large album, rebuilt on the main thread. These tests pin the mapping so the compact version
 * gives byte-identical answers to the list it replaced.
 */
class ScrubberIndexTest {

    private fun item(id: Long, dateSeconds: Long) = MediaItem(
        id = id,
        uri = TestUri,
        displayName = "photo_$id.jpg",
        bucketId = 1L,
        bucketName = "Camera",
        dateSeconds = dateSeconds,
        sizeBytes = 1024L,
        isVideo = false,
        durationMs = 0L,
    )

    /** Mirrors the label format the scrubber shows. */
    private fun fullDate(epochSeconds: Long): String =
        Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).toLocalDate()
            .format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault()))

    /** The exact list the old implementation built: one label per header slot + one per photo. */
    private fun referenceLabels(groups: List<Pair<String, List<MediaItem>>>): List<String> =
        buildList {
            groups.forEach { (_, groupItems) ->
                val label = fullDate(groupItems.first().dateSeconds)
                add(label)
                repeat(groupItems.size) { add(label) }
            }
        }

    private fun groups(vararg sizes: Int): List<Pair<String, List<MediaItem>>> {
        var id = 0L
        var day = 1_700_000_000L
        return sizes.map { size ->
            val date = day
            day -= 86_400L
            "label" to List(size) { item(id++, date) }
        }
    }

    @Test
    fun `empty grouping yields an empty index`() {
        val index = ScrubberIndex.of(emptyList())
        assertEquals(0, index.totalSlots)
        assertEquals("", index.labelAt(0))
    }

    @Test
    fun `total slots counts one header plus its photos per group`() {
        // 3 groups of 4, 1, 7 photos -> (1+4) + (1+1) + (1+7) = 15 slots.
        val index = ScrubberIndex.of(groups(4, 1, 7))
        assertEquals(15, index.totalSlots)
    }

    @Test
    fun `every slot maps to the same label the old list did`() {
        val g = groups(4, 1, 7, 2, 30)
        val expected = referenceLabels(g)
        val index = ScrubberIndex.of(g)

        assertEquals(expected.size, index.totalSlots)
        for (slot in expected.indices) {
            assertEquals("slot $slot", expected[slot], index.labelAt(slot))
        }
    }

    @Test
    fun `single group maps every slot to its label`() {
        val g = groups(5)
        val index = ScrubberIndex.of(g)
        val label = fullDate(g[0].second.first().dateSeconds)
        for (slot in 0 until index.totalSlots) {
            assertEquals(label, index.labelAt(slot))
        }
    }

    @Test
    fun `out of range slots clamp to the ends instead of throwing`() {
        val g = groups(3, 3)
        val index = ScrubberIndex.of(g)
        val first = fullDate(g[0].second.first().dateSeconds)
        val last = fullDate(g[1].second.first().dateSeconds)

        assertEquals(first, index.labelAt(-5))
        assertEquals(last, index.labelAt(index.totalSlots + 100))
    }

    /**
     * The scrollbar sizes its thumb as visibleRows/totalRows, so an error here shows up directly
     * as a thumb of the wrong height. Headers are full-width and take a whole row each.
     */
    @Test
    fun `total rows counts a header row plus the wrapped photo rows`() {
        // 4 photos and 1 photo, at 3 columns: (1 header + 2 rows) + (1 header + 1 row) = 5.
        assertEquals(5, ScrubberIndex.of(groups(4, 1)).totalRows(columns = 3))
    }

    @Test
    fun `total rows follows the column count`() {
        val g = groups(6)
        assertEquals("1 header + 6 rows", 7, ScrubberIndex.of(g).totalRows(columns = 1))
        assertEquals("1 header + 3 rows", 4, ScrubberIndex.of(g).totalRows(columns = 2))
        assertEquals("1 header + 1 row", 2, ScrubberIndex.of(g).totalRows(columns = 6))
        assertEquals("1 header + 1 row", 2, ScrubberIndex.of(g).totalRows(columns = 9))
    }

    @Test
    fun `total rows is always between the group count and the slot count`() {
        for (sizes in listOf(intArrayOf(1), intArrayOf(1, 1, 1), intArrayOf(7, 2, 30), IntArray(50) { 1 })) {
            val index = ScrubberIndex.of(groups(*sizes))
            for (columns in 1..5) {
                val rows = index.totalRows(columns)
                assertTrue("at least one row per group", rows >= sizes.size)
                assertTrue("never more rows than slots", rows <= index.totalSlots)
            }
        }
    }

    /**
     * The flat `items / columns` estimate the scrollbar falls back to under-counts whenever headers
     * are present — which is exactly why the exact figure is passed in.
     */
    @Test
    fun `the exact row count exceeds the naive items-over-columns estimate`() {
        val index = ScrubberIndex.of(groups(*IntArray(20) { 3 }))
        val columns = 3
        val naive = (index.totalSlots + columns - 1) / columns
        assertTrue(
            "exact ${index.totalRows(columns)} should exceed naive $naive",
            index.totalRows(columns) > naive,
        )
    }

    @Test
    fun `an empty index has no rows`() {
        assertEquals(0, ScrubberIndex.Empty.totalRows(columns = 3))
    }

    @Test
    fun `a degenerate column count does not divide by zero`() {
        val index = ScrubberIndex.of(groups(5))
        assertEquals(index.totalRows(columns = 1), index.totalRows(columns = 0))
    }

    /** The scrollbar snaps drags to these, so they must line up with the date headers. */
    @Test
    fun `group starts are the header slots, ascending`() {
        val index = ScrubberIndex.of(groups(4, 1, 7))
        // header, 4 photos | header, 1 photo | header, 7 photos
        assertArrayEquals(intArrayOf(0, 5, 7), index.groupStarts)
    }

    @Test
    fun `an empty grouping has no snap targets`() {
        assertEquals(0, ScrubberIndex.Empty.groupStarts.size)
    }

    @Test
    fun `every snap target maps to its own label`() {
        val g = groups(3, 3, 3)
        val index = ScrubberIndex.of(g)
        val labels = index.groupStarts.map { index.labelAt(it) }
        assertEquals("each group must resolve distinctly", labels.size, labels.toSet().size)
    }

    @Test
    fun `binary search is correct across many single-photo groups`() {
        // Worst case for the search: every group is one photo, so starts are 0, 2, 4, 6...
        val g = groups(*IntArray(200) { 1 })
        val expected = referenceLabels(g)
        val index = ScrubberIndex.of(g)

        assertEquals(expected.size, index.totalSlots)
        for (slot in expected.indices) {
            assertEquals("slot $slot", expected[slot], index.labelAt(slot))
        }
    }
}
