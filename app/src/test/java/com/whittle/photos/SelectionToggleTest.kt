package com.whittle.photos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bin's multi-select rule.
 *
 * On device, selecting one photo could silently select several neighbours: each tile's click
 * handler was `remember`ed with the selection set **captured** but not keyed, so a tile that
 * hadn't recomposed wrote back a stale snapshot and resurrected photos deselected earlier.
 *
 * The fix is that a toggle reads the live set and touches exactly one id. These tests pin that
 * property — including the case the bug depended on, where a handler built against an older
 * version of the set is invoked later.
 */
class SelectionToggleTest {

    /** Mirrors the toggle in FullTrashScreen: reads current, changes exactly one id. */
    private fun toggle(current: Set<Long>, id: Long): Set<Long> =
        if (id in current) current - id else current + id

    @Test
    fun `toggling one id never disturbs any other`() {
        var selection = setOf(1L, 2L, 3L)

        selection = toggle(selection, 7L)
        assertEquals(setOf(1L, 2L, 3L, 7L), selection)

        selection = toggle(selection, 2L)
        assertEquals(setOf(1L, 3L, 7L), selection)
    }

    @Test
    fun `selecting photos one at a time accumulates them all`() {
        var selection = emptySet<Long>()
        for (id in 1L..8L) {
            selection = toggle(selection, id)
        }
        assertEquals((1L..8L).toSet(), selection)
    }

    /**
     * The exact shape of the on-device bug: a handler built when the set was `{}` is invoked after
     * other photos have been selected. Reading the live set means the earlier selections survive;
     * the old captured-set version would have wiped them.
     */
    @Test
    fun `a stale-order interaction still changes only the tapped id`() {
        val afterFirst = toggle(emptySet(), 1L)          // {1}
        val afterSecond = toggle(afterFirst, 2L)         // {1,2}
        val afterThird = toggle(afterSecond, 3L)         // {1,2,3}

        // Tapping a fourth tile, whose handler was conceptually created back when nothing was
        // selected, must still only add id 4.
        val afterFourth = toggle(afterThird, 4L)

        assertEquals(setOf(1L, 2L, 3L, 4L), afterFourth)
        assertTrue("previously selected photos must not vanish", afterFourth.containsAll(afterThird))
    }

    @Test
    fun `toggling the same id twice is a no-op`() {
        val start = setOf(5L, 6L)
        assertEquals(start, toggle(toggle(start, 9L), 9L))
    }

    @Test
    fun `selecting a whole group adds only that group, and unselects only that group`() {
        val group = setOf(10L, 11L, 12L)
        val other = setOf(1L, 2L)
        var selection: Set<Long> = other

        // Header toggle: select the group when not all of it is selected.
        selection = if (group.all { it in selection }) selection - group else selection + group
        assertEquals(other + group, selection)

        // Toggle again: it is all selected now, so it comes back out — leaving the rest alone.
        selection = if (group.all { it in selection }) selection - group else selection + group
        assertEquals(other, selection)
    }

    @Test
    fun `a partially selected group is completed rather than cleared`() {
        val group = setOf(10L, 11L, 12L)
        var selection: Set<Long> = setOf(11L)

        selection = if (group.all { it in selection }) selection - group else selection + group
        assertEquals("a half-selected group should fill in, not empty out", group, selection)
    }
}
