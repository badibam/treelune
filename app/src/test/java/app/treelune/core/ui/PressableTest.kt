package app.treelune.core.ui

import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A press shows long enough to be seen, however short the tap, and a scroll is not one. */
class PressableTest {

    /** What was shown, each with how long after the first, for [interactions], each after its wait. */
    private fun shown(vararg interactions: Pair<Long, Interaction>): List<Pair<Boolean, Long>> = runBlocking {
        val seen = mutableListOf<Pair<Boolean, Long>>()
        fun now() = System.nanoTime() / 1_000_000
        val start = now()
        flow { interactions.forEach { (wait, interaction) -> delay(wait); emit(interaction) } }
            .pressesShown(::now) { seen += it to now() - start }
        seen
    }

    private val first = PressInteraction.Press(Offset.Zero)
    private val second = PressInteraction.Press(Offset.Zero)

    @Test
    fun `a tap said pressed and released at once shows for a while`() {
        val seen = shown(0L to first, 0L to PressInteraction.Release(first))
        assertEquals(listOf(true, false), seen.map { it.first })
        assertTrue("${seen[1].second}", seen[1].second >= PRESS_SHOWN_MS - 1)
    }

    @Test
    fun `a press held longer goes as soon as it is let go`() {
        val seen = shown(0L to first, 300L to PressInteraction.Release(first))
        assertEquals(listOf(true, false), seen.map { it.first })
        assertTrue("${seen[1].second}", seen[1].second < 300 + PRESS_SHOWN_MS)
    }

    @Test
    fun `a press that turns into a scroll goes at once`() {
        val seen = shown(0L to first, 0L to PressInteraction.Cancel(first))
        assertTrue("${seen[1].second}", seen[1].second < PRESS_SHOWN_MS)
    }

    @Test
    fun `a second tap within the first one's showing keeps it shown for its own while`() {
        val seen = shown(0L to first, 0L to PressInteraction.Release(first), 60L to second, 0L to PressInteraction.Release(second))
        assertEquals(listOf(true, true, false), seen.map { it.first })
        assertTrue("${seen[2].second}", seen[2].second >= 60 + PRESS_SHOWN_MS - 1)
    }
}
