package app.treelune.core.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When fields stand side by side: each holding in its own share, the gap taken out. */
class SideBySideTest {

    @Test
    fun theyHold_whenEachDoesInItsShare() {
        assertTrue(besideHolds(listOf(145, 145), listOf(1f, 1f), width = 300, gap = 10))
        // The gap counted, one no longer holds; the room its neighbour leaves does not help it
        assertFalse(besideHolds(listOf(146, 20), listOf(1f, 1f), width = 300, gap = 10))
    }

    @Test
    fun sharesFollowTheWeights() {
        assertTrue(besideHolds(listOf(100, 0), listOf(1f, 2f), width = 310, gap = 10))
        assertFalse(besideHolds(listOf(101, 0), listOf(1f, 2f), width = 310, gap = 10))
    }
}
