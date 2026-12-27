package app.treelune.core.drawing.diagram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The part of a diagram shown over the whole screen: what the fingers hold stays under them, and no edge leaves the room's. */
class DiagramWindowTest {

    private fun placing(window: DiagramWindow, unit: Float = 1f, width: Float = 1000f, height: Float = 2000f) = DiagramPlacing(width, height, 500f, 800f, unit, window)

    @Test
    fun `whole at first, centered, never above its full size`() {
        val whole = placing(DiagramWindow())
        assertEquals(0.4f, whole.scale, 0.001f)
        assertEquals(50f, whole.left, 0.01f)
        assertEquals(0f, whole.top, 0.01f)
        assertEquals(1f, placing(DiagramWindow(), width = 100f, height = 100f).scale, 0.001f)
    }

    @Test
    fun `enlarged, what stands under the fingers stays there`() {
        val before = placing(DiagramWindow())
        val point = before.pointAt(300f, 350f)
        val after = placing(before.zoomed(3f, 300f, 350f))
        assertEquals(1.2f, after.scale, 0.001f)
        assertEquals(point.first, after.pointAt(300f, 350f).first, 0.5f)
        assertEquals(point.second, after.pointAt(300f, 350f).second, 0.5f)
    }

    @Test
    fun `moved, it follows the finger and stops at its edges`() {
        val close = DiagramWindow(5f)
        val moved = placing(placing(close).moved(40f, -60f))
        assertEquals(placing(close).left + 40f, moved.left, 0.5f)
        assertEquals(placing(close).top - 60f, moved.top, 0.5f)
        val edge = placing(placing(close).moved(100_000f, 100_000f))
        assertEquals(0f, edge.left, 0.01f)
        assertEquals(0f, edge.top, 0.01f)
    }

    @Test
    fun `no further than its largest, nor than the whole, and by whole pixels for a pixel theme`() {
        assertEquals(3f, placing(placing(DiagramWindow()).zoomed(1_000f, 10f, 10f)).scale, 0.001f)
        assertTrue(placing(DiagramWindow(2f)).zoomed(0.01f, 10f, 10f).whole)
        assertEquals(2f / 3f, placing(DiagramWindow(2f), unit = 3f).scale, 0.001f)
    }
}
