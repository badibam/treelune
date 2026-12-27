package app.treelune.tools.sequence.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** The lines of « What to play? » and « Which program? », grouped or not, and where the list opens. */
class LaunchLinesTest {

    private val grouped = launchLines(3, listOf("Cycle 1", "Cycle 1", "Cycle 2"))

    @Test
    fun `a title stands where the group changes, and none without groups`() {
        assertEquals(listOf(LaunchLine.Title("Cycle 1"), LaunchLine.Offered(0), LaunchLine.Offered(1), LaunchLine.Title("Cycle 2"), LaunchLine.Offered(2)), grouped)
        assertEquals(listOf(LaunchLine.Offered(0), LaunchLine.Offered(1)), launchLines(2, null))
        assertEquals(emptyList<LaunchLine>(), launchLines(0, null))
    }

    @Test
    fun `the list opens at the one played last, under its title when it is the first of its group`() {
        assertEquals(2, grouped.openedAt(1))
        assertEquals(3, grouped.openedAt(2))
        assertEquals("none played yet", 0, grouped.openedAt(-1))
    }

    @Test
    fun `a line gives the thing offered there, a title the one under it`() {
        assertEquals(1, grouped.rowAt(2))
        assertEquals(2, grouped.rowAt(3))
        assertEquals(2, grouped.rowAt(40))
    }

    @Test
    fun `only what is on the phone, one not tested yet among it, everything without the box`() {
        assertEquals(listOf(0, 1, 2), launchKept(listOf("a", "b", "c"), setOf("b"), presentOnly = false))
        assertEquals(listOf(0, 2), launchKept(listOf("a", "b", "c"), setOf("b"), presentOnly = true))
        assertEquals(emptyList<Int>(), launchKept(listOf("a"), setOf("a"), presentOnly = true))
    }
}
