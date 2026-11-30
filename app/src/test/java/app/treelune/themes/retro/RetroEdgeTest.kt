package app.treelune.themes.retro

import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page's margin in the retro: what whole cells leave of the screen's width. */
class RetroEdgeTest {

    @Test
    fun `the page is whole cells, two drawing pixels at least left on each side`() {
        for (scale in 1..6) for (width in 320..1600) {
            val grid = RetroGrid(scale, Density(1f))
            val edge = grid.edgePx(width)
            val page = width - 2 * edge
            // An odd pixel left over stays in the page
            assertTrue("$width at $scale", page % grid.cellPx <= 1)
            assertTrue("$width at $scale", edge >= grid.px(RetroGrid.EDGE_MIN))
            assertTrue("$width at $scale", edge < grid.px(RetroGrid.EDGE_MIN) + grid.cellPx / 2 + 1)
        }
    }

    @Test
    fun `a screen of 1080 pixels at three per drawing pixel keeps 32 cells`() {
        assertEquals(12, RetroGrid(3, Density(1f)).edgePx(1080))
    }
}
