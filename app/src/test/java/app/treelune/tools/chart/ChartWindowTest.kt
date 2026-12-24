package app.treelune.tools.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The part of a chart's axis that shows: enlarged about the fingers, moved, never past the ends. */
class ChartWindowTest {

    private fun same(expected: ChartWindow, given: ChartWindow) {
        assertEquals(expected.from, given.from, 1e-4f)
        assertEquals(expected.to, given.to, 1e-4f)
    }

    @Test
    fun enlarged_whatIsUnderTheFingersStaysThere() {
        val next = ChartWindow(0.2f, 0.6f).zoomed(2f, 0.25f)
        // 0.3 stood at a quarter of what showed, and still does
        assertEquals(0.3f, next.from + 0.25f * next.span, 1e-4f)
        assertEquals(0.2f, next.span, 1e-4f)
    }

    @Test
    fun reduced_itStopsAtTheWhole() {
        same(ChartWindow(), ChartWindow(0.4f, 0.6f).zoomed(0.01f, 0.5f))
        assertTrue(ChartWindow(0.4f, 0.6f).zoomed(0.01f, 0.9f).whole)
    }

    @Test
    fun enlarged_itStopsAtAHundredth() {
        assertEquals(ChartWindow.MIN_SPAN, ChartWindow().zoomed(5000f, 0.5f).span, 1e-4f)
    }

    @Test
    fun moved_itStopsAtBothEnds() {
        same(ChartWindow(0.8f, 1f), ChartWindow(0.4f, 0.6f).moved(10f))
        same(ChartWindow(0f, 0.2f), ChartWindow(0.4f, 0.6f).moved(-10f))
        same(ChartWindow(0.5f, 0.7f), ChartWindow(0.4f, 0.6f).moved(0.5f))
    }
}
