package app.treelune.core.look

import app.treelune.core.grid.Grid
import app.treelune.core.look.TileParts.Kind
import app.treelune.core.look.TileParts.Part
import app.treelune.core.tools.TileSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What docs/TOOLS.md « Tiles » promises of a zone's blocks: checked (nothing astride the frame,
 * nothing overlapping, its title in the frame, a piece's choices its thing's); the arrows that
 * jump over blocks and open rows; one column stacking the parts. What a thing's tile lays is
 * TileLayTest's.
 */
class TileLayoutsTest {

    private val tool = TileOffer(TileSummary.SUMMARY_FIRST, body = true, value = true, button = "add")
    private val variable = TileOffer(TileSummary.SUMMARY_FIRST, body = true, value = true, button = null)

    private fun cells(parts: List<Part>) = parts.map { "${it.kind.key}@${it.x},${it.y} ${it.width}x${it.height}" }

    @Test
    fun aThingsSizes_areAQuarterHalfOrWholeWidth_aQuarterTwoRowsAtMost() {
        assertTrue(TileLayouts.thingTakes(TileSize.of(1, 2)))
        assertTrue(!TileLayouts.thingTakes(TileSize.of(1, 3)))
        assertTrue(!TileLayouts.thingTakes(TileSize.of(3, 1)))
        assertTrue(TileLayouts.thingTakes(TileSize.Content))
    }

    @Test
    fun aZonesTile_needsItsTitle_once_nothingAstride_nothingOverlapping() {
        val size = TileSize.of(4, 1)
        val title = Part(Kind.TITLE, 0, 0, 2, 1, layout = TileParts.Layout.ICON_NAME_BESIDE)
        assertNull(TileLayouts.check(TileLayouts.zoneDefault(size), size, emptyMap()))
        assertEquals("tile_error_zone_opens", TileLayouts.check(listOf(Part(Kind.PIECE, 0, 0, 1, 1, thing = "t", show = TileShow.PIECE)), size, emptyMap())?.key)
        assertEquals("tile_error_title_twice", TileLayouts.check(listOf(title, title.copy(x = 2)), size, emptyMap())?.key)
        assertEquals("tile_error_part_astride", TileLayouts.check(listOf(title, Part(Kind.PIECE, 3, 0, 1, 2, thing = "t", show = TileShow.PIECE)), size, emptyMap())?.key)
        assertEquals("tile_error_parts_overlap", TileLayouts.check(listOf(title, Part(Kind.PIECE, 1, 0, 2, 1, thing = "t", show = TileShow.PIECE)), size, emptyMap())?.key)
        // Outside the frame, a block is kept: it is not shown
        assertNull(TileLayouts.check(listOf(title, Part(Kind.PIECE, 0, 1, 4, 1, thing = "t", show = TileShow.PIECE)), size, emptyMap()))
        // A title in the frame is what opens the zone: one left outside does not
        assertEquals("tile_error_zone_opens", TileLayouts.check(listOf(title.copy(y = 1)), size, emptyMap())?.key)
    }

    @Test
    fun aPiece_takesItsThingsChoicesOnly() {
        val size = TileSize.of(4, 1)
        val title = Part(Kind.TITLE, 0, 0, 1, 1, layout = TileParts.Layout.ICON)
        val piece = Part(Kind.PIECE, 1, 0, 1, 1, thing = "v", show = TileShow.PIECE.copy(buttons = listOf("add")))
        assertEquals("tile_error_piece_show", TileLayouts.check(listOf(title, piece), size, mapOf("v" to variable))?.key)
        assertNull(TileLayouts.check(listOf(title, piece), size, mapOf("v" to tool)))
    }

    @Test
    fun theArrows_jumpOverBlocks_goDownIntoEmptyRows_andOpenRowsGoingUp() {
        val icon = Part(Kind.TITLE, 0, 0, 1, 1)
        val name = Part(Kind.PIECE, 1, 0, 2, 1)
        // Right, over the name, to the next column where it fits
        assertEquals(3, TileLayouts.moved(listOf(icon, name), 0, 1, 0)!![0].x)
        // Down, into a row nothing holds yet: rows never close
        assertEquals(1, TileLayouts.moved(listOf(icon, name), 0, 0, 1)!![0].y)
        assertEquals(2, TileLayouts.moved(listOf(icon.copy(y = 1), name), 0, 0, 1)!![0].y)
        // Up, over a block across the whole width: rows open for it, the block moving down
        val wide = Part(Kind.PIECE, 0, 0, 4, 1)
        val opened = TileLayouts.moved(listOf(wide, icon.copy(y = 1)), 1, 0, -1)!!
        assertEquals(0, opened[1].y)
        assertEquals(1, opened[0].y)
        // Left from the first column: nowhere
        assertNull(TileLayouts.moved(listOf(icon, name), 0, -1, 0))
    }

    @Test
    fun aBlockGrown_pushesDownWhatItCovers_neverStandsOverAnother_norLeavesTheColumns() {
        val icon = Part(Kind.TITLE, 0, 0, 1, 1)
        val name = Part(Kind.PIECE, 1, 0, 3, 1)
        val under = Part(Kind.PIECE, 0, 1, 4, 1)
        val grown = TileLayouts.resized(listOf(icon, name, under), 0, 2, 2)
        // The piece it covered moves down under it, the one under it under that one
        assertEquals(listOf("title@0,0 2x2", "piece@1,2 3x1", "piece@0,3 4x1"), cells(grown))
        for (i in grown.indices) for (j in i + 1 until grown.size) assertTrue(!grown[i].tile("a").overlaps(grown[j].tile("b")))
        // Wider than the columns left: brought left
        assertEquals(0, TileLayouts.resized(listOf(name), 0, 4, 1).single().x)
    }

    @Test
    fun oneColumn_stacksAWideTilesParts_andDoublesANarrowOne() {
        val parts = listOf(Part(Kind.HEADER, 0, 0, 2, 1), Part(Kind.SUMMARY, 2, 0, 2, 1))
        val (laid, cells) = TileLayouts.oneColumn(parts, TileSize.of(4, 1))
        assertEquals(Grid.Size(4, 2), cells)
        assertEquals(listOf(0, 1), laid.map { it.y })
        assertEquals(Grid.Size(4, 2), TileLayouts.oneColumn(listOf(Part(Kind.ICON, 0, 0, 2, 2)), TileSize.of(2, 2)).second)
    }

    @Test
    fun aPieceAdded_takesTheFirstPlaceFree_orARowUnderTheTile() {
        val title = Part(Kind.TITLE, 0, 0, 2, 1)
        val piece = Part(Kind.PIECE, 0, 0, 1, 1, thing = "t", show = TileShow.PIECE)
        val size = TileSize.of(4, 1)
        val first = TileLayouts.placed(listOf(title), size, piece)
        assertEquals(2 to 0, first.x to first.y)
        val full = TileLayouts.placed(listOf(title.copy(width = 4)), size, piece)
        assertEquals(0 to 1, full.x to full.y)
        assertTrue(TileLayouts.outside(full, size))
    }
}
