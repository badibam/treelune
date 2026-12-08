package app.treelune.core.look

import app.treelune.core.grid.Grid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A tile's size (docs/design/tile-display.md, « Les tailles »): one list for every owner, its stored form, its cells. */
class TileSizeTest {

    @Test
    fun theSizes_areOneToFourWide_oneToTenHigh_andTheContentOnTheWholeWidthAlone() {
        assertEquals(4 * 10 + 1, TileSize.ALL.size)
        assertEquals(listOf("1x1", "1x10", "2x1", "4x10", "4xcontent"), listOf(0, 9, 10, 39, 40).map { TileSize.ALL[it].stored })
        TileSize.ALL.forEach { assertEquals(it, TileSize.parse(it.stored)) }
        listOf("icon", "icons_2x1", "2xcontent", "5x1", "4x11", "2x0", "SQUARE", "", null).forEach { assertNull("$it", TileSize.parse(it)) }
    }

    @Test
    fun aTileThatFollowsItsContent_takesOneRowOnTheGrid() {
        assertTrue(TileSize.Content.followsContent)
        assertEquals(Grid.Size(4, 1), TileSize.Content.cells)
        assertEquals(Grid.Size(3, 2), TileSize.of(3, 2).cells)
    }
}
