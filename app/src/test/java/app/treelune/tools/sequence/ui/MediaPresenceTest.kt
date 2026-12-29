package app.treelune.tools.sequence.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** « What to play? » tests first the link nearest to what the list shows (docs/DATA.md, « Linked files »). */
class MediaPresenceTest {

    @Test
    fun `the nearest link comes first, the lower of two as near`() {
        assertEquals(10, nearestTo(listOf(2, 10, 40), 12))
        assertEquals(8, nearestTo(listOf(8, 12), 10))
        assertNull(nearestTo(emptyList(), 3))
    }

    @Test
    fun `an entry's media last together, unknown when one is`() {
        assertEquals(1_200L, totalLength(listOf(360L, 600L, 240L)))
        assertNull(totalLength(listOf(360L, null)))
        assertNull(totalLength(emptyList()))
    }
}
