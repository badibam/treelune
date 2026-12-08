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
 * What docs/design/tile-display.md promised of a tile's parts: the presets that lay today's tiles,
 * the check of the frame (nothing astride its edge, nothing overlapping, each part at a size it
 * takes, a body alone growing), and one column stacking the parts as a page stacks its tiles.
 */
class TileLayoutsTest {

    private val tool = TileOffer(TileSummary.ALWAYS, body = true, second = true, gesture = true, value = true)
    private val besideOnly = TileOffer(TileSummary.BESIDE, body = true, second = false, gesture = false, value = false)
    private val noSummary = TileOffer(TileSummary.NONE, body = true, second = false, gesture = false, value = false)

    private fun p(kind: Kind, x: Int, y: Int, w: Int, h: Int, grows: Boolean = false, thing: String? = null) = Part(kind, x, y, w, h, grows, thing = thing)

    @Test
    fun theText_laysTodaysTiles_header_summaryBesideOrUnder_bodyOnTheRowsLeft() {
        assertEquals(listOf(p(Kind.HEADER, 0, 0, 2, 1), p(Kind.SUMMARY, 2, 0, 2, 1)), TileLayouts.preset(TileLayouts.Preset.TEXT, TileSize.of(4, 1), tool))
        assertEquals(listOf(p(Kind.HEADER, 0, 0, 2, 1), p(Kind.SUMMARY, 2, 0, 2, 1), p(Kind.BODY, 0, 1, 4, 2)), TileLayouts.preset(TileLayouts.Preset.TEXT, TileSize.of(4, 3), tool))
        assertEquals(listOf(p(Kind.HEADER, 0, 0, 2, 1)), TileLayouts.preset(TileLayouts.Preset.TEXT, TileSize.of(2, 1), tool))
        assertEquals(listOf(p(Kind.HEADER, 0, 0, 2, 1), p(Kind.SUMMARY, 0, 1, 2, 1), p(Kind.BODY, 0, 2, 2, 2)), TileLayouts.preset(TileLayouts.Preset.TEXT, TileSize.of(2, 4), tool))
        // A summary standing beside the header alone gives a narrow tile its body; without one, the header takes the row
        assertEquals(listOf(p(Kind.HEADER, 0, 0, 2, 1), p(Kind.BODY, 0, 1, 2, 2)), TileLayouts.preset(TileLayouts.Preset.TEXT, TileSize.of(2, 3), besideOnly))
        assertEquals(listOf(p(Kind.HEADER, 0, 0, 4, 1), p(Kind.BODY, 0, 1, 4, 1)), TileLayouts.preset(TileLayouts.Preset.TEXT, TileSize.of(4, 2), noSummary))
        // As tall as its content: the body grows
        assertEquals(p(Kind.BODY, 0, 1, 4, 1, grows = true), TileLayouts.preset(TileLayouts.Preset.TEXT, TileSize.Content, tool)!!.last())
    }

    @Test
    fun aPreset_thatDoesNotHold_isNotOffered() {
        assertNull(TileLayouts.preset(TileLayouts.Preset.TEXT, TileSize.of(1, 3), tool))
        assertNull(TileLayouts.preset(TileLayouts.Preset.PAIR, TileSize.Cell, tool))
        assertNull(TileLayouts.preset(TileLayouts.Preset.PAIR, TileSize.of(2, 1), noSummary))
        assertNull(TileLayouts.preset(TileLayouts.Preset.BODY, TileSize.Cell, tool))
        assertEquals(listOf(p(Kind.PAIR, 0, 0, 1, 2)), TileLayouts.preset(TileLayouts.Preset.PAIR, TileSize.of(1, 2), tool))
        // A new tile one cell wide takes its icon
        assertEquals(listOf(p(Kind.ICON, 0, 0, 1, 1)), TileLayouts.default(TileSize.Cell, tool))
    }

    @Test
    fun eachPart_takesItsSizes() {
        assertTrue(TileLayouts.takes(Kind.ICON, 3, 3))
        assertTrue(TileLayouts.takes(Kind.PAIR, 2, 1) && TileLayouts.takes(Kind.PAIR, 1, 2))
        assertTrue(!TileLayouts.takes(Kind.PAIR, 2, 2))
        assertTrue(!TileLayouts.takes(Kind.HEADER, 1, 2) && TileLayouts.takes(Kind.HEADER, 2, 1))
        assertTrue(!TileLayouts.takes(Kind.BODY, 1, 1) && TileLayouts.takes(Kind.BODY, 1, 2))
    }

    @Test
    fun thePartsHold_whollyInTheFrameOrWhollyOutside() {
        val size = TileSize.of(2, 1)
        assertNull(TileLayouts.check(listOf(p(Kind.HEADER, 0, 0, 2, 1), p(Kind.ICON, 2, 0, 1, 1), p(Kind.SUMMARY, 0, 3, 2, 1)), size, tool, null))
        assertEquals("tile_error_part_astride", TileLayouts.check(listOf(p(Kind.HEADER, 1, 0, 2, 1)), size, tool, null)?.key)
        assertEquals("tile_error_part_astride", TileLayouts.check(listOf(p(Kind.BODY, 0, 0, 2, 2)), size, tool, null)?.key)
        assertEquals("tile_error_parts_overlap", TileLayouts.check(listOf(p(Kind.HEADER, 0, 0, 2, 1), p(Kind.ICON, 1, 0, 1, 1)), size, tool, null)?.key)
        assertEquals("tile_error_part_place", TileLayouts.check(listOf(p(Kind.ICON, 4, 0, 1, 1)), size, tool, null)?.key)
        assertEquals("tile_error_part_size", TileLayouts.check(listOf(p(Kind.NAME, 0, 0, 1, 1)), size, tool, null)?.key)
    }

    @Test
    fun whatAnOwnerDoesNotOffer_isRefused() {
        assertEquals("tile_error_part_not_offered", TileLayouts.check(listOf(p(Kind.SUMMARY, 0, 0, 2, 1)), TileSize.of(2, 1), noSummary, null)?.key)
        assertEquals("tile_error_part_not_offered", TileLayouts.check(listOf(p(Kind.BODY, 0, 0, 2, 1)), TileSize.of(2, 1), TileOffer.ZONE, emptyMap())?.key)
        assertEquals("tile_error_part_no_value", TileLayouts.check(listOf(Part(Kind.ICON, 0, 0, 1, 1, below = TileParts.Below.VALUE)), TileSize.Cell, noSummary, null)?.key)
        assertEquals("tile_error_part_no_gesture", TileLayouts.check(listOf(Part(Kind.ICON, 0, 0, 1, 1, gesture = "add")), TileSize.Cell, noSummary, null)?.key)
        assertEquals("tile_error_part_option", TileLayouts.check(listOf(Part(Kind.NAME, 0, 0, 2, 1, below = TileParts.Below.NAME)), TileSize.of(2, 1), tool, null)?.key)
        // A piece outside a zone's tile, and a zone's piece against its thing's offer
        assertEquals("tile_error_part_thing", TileLayouts.check(listOf(p(Kind.ICON, 0, 0, 1, 1, thing = "t")), TileSize.Cell, tool, null)?.key)
        assertEquals("tile_error_part_not_offered", TileLayouts.check(listOf(p(Kind.PAIR, 0, 0, 2, 1, thing = "t")), TileSize.of(2, 1), TileOffer.ZONE, mapOf("t" to noSummary))?.key)
        assertNull(TileLayouts.check(listOf(p(Kind.PAIR, 0, 0, 2, 1, thing = "gone")), TileSize.of(2, 1), TileOffer.ZONE, emptyMap()))
    }

    @Test
    fun aBodyAlone_grows_inATileThatFollowsItsContent_onlyOne() {
        assertNull(TileLayouts.check(listOf(p(Kind.BODY, 0, 0, 4, 1, grows = true)), TileSize.Content, tool, null))
        assertEquals("tile_error_part_grows", TileLayouts.check(listOf(p(Kind.BODY, 0, 0, 4, 1, grows = true)), TileSize.of(4, 2), tool, null)?.key)
        assertEquals("tile_error_part_grows", TileLayouts.check(listOf(p(Kind.HEADER, 0, 0, 4, 1, grows = true)), TileSize.Content, tool, null)?.key)
        assertEquals("tile_error_parts_grow", TileLayouts.check(listOf(p(Kind.BODY, 0, 0, 2, 1, grows = true), p(Kind.BODY, 2, 0, 2, 1, grows = true)), TileSize.Content, tool, null)?.key)
    }

    @Test
    fun oneColumn_drawsANarrowTileTwiceAsWide_andStacksAWideOnesParts() {
        val narrow = listOf(p(Kind.HEADER, 0, 0, 2, 1), p(Kind.SUMMARY, 0, 1, 2, 1))
        assertEquals(listOf(p(Kind.HEADER, 0, 0, 4, 1), p(Kind.SUMMARY, 0, 1, 4, 1)) to Grid.Size(4, 2), TileLayouts.oneColumn(narrow, TileSize.of(2, 2)))
        val wide = listOf(p(Kind.HEADER, 0, 0, 2, 1), p(Kind.SUMMARY, 2, 0, 2, 1), p(Kind.BODY, 0, 1, 4, 2), p(Kind.ICON, 0, 5, 1, 1))
        // In their reading order, each 2 wide or more across the whole width; the one outside the frame left out
        assertEquals(listOf(p(Kind.HEADER, 0, 0, 4, 1), p(Kind.SUMMARY, 0, 1, 4, 1), p(Kind.BODY, 0, 2, 4, 2)) to Grid.Size(4, 4), TileLayouts.oneColumn(wide, TileSize.of(4, 3)))
        // Two icons a row, each on a half
        val icons = listOf(p(Kind.ICON, 0, 0, 1, 1), p(Kind.ICON, 1, 0, 1, 1), p(Kind.ICON, 2, 0, 1, 1))
        assertEquals(Grid.Size(4, 2), TileLayouts.oneColumn(icons, TileSize.of(3, 1)).second)
    }
}
