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
 * What docs/TOOLS.md « Tiles » promises: a thing's choices laid by one rule (the head in a
 * row or a column, the summary beside it where two cells are left, the body under it, a type's
 * priority where a row is left for one only, what stays empty shared, a thing's tile one cell
 * wide ignoring the choices); a zone's blocks checked (nothing astride the frame, nothing
 * overlapping, its icon or its name in the frame, a piece's choices its thing's); the arrows that
 * jump over blocks and open rows; one column stacking the parts.
 */
class TileLayoutsTest {

    private val tool = TileOffer(TileSummary.SUMMARY_FIRST, body = true, second = true, gesture = true, value = true)
    private val chart = TileOffer(TileSummary.BODY_FIRST, body = true, second = false, gesture = false, value = false)
    private val variable = TileOffer(TileSummary.SUMMARY_FIRST, body = true, second = true, gesture = false, value = true)

    private fun lay(show: TileShow.Show, w: Int, h: Int?, offer: TileOffer = tool, piece: Boolean = false) = TileShow.lay(show, w, h, offer, piece)
    private fun cells(parts: List<Part>) = parts.map { "${it.kind.key}@${it.x},${it.y} ${it.width}x${it.height}" + (if (it.stacked) " stacked" else "") + (if (it.grows) " grows" else "") }

    @Test
    fun theDefault_laysTheTilesOfBefore_header_summaryBesideOrUnder_bodyOnTheRowsLeft() {
        assertEquals(listOf("header@0,0 2x1", "summary@2,0 2x1"), cells(lay(TileShow.DEFAULT, 4, 1)))
        assertEquals(listOf("header@0,0 2x1", "summary@2,0 2x1", "body@0,1 4x2"), cells(lay(TileShow.DEFAULT, 4, 3)))
        assertEquals(listOf("header@0,0 2x1"), cells(lay(TileShow.DEFAULT, 2, 1)))
        assertEquals(listOf("header@0,0 2x1", "summary@0,1 2x1", "body@0,2 2x2"), cells(lay(TileShow.DEFAULT, 2, 4)))
        assertEquals(listOf("header@0,0 2x1", "summary@2,0 2x1", "body@0,1 4x1 grows"), cells(lay(TileShow.DEFAULT, 4, null)))
    }

    @Test
    fun whereOneRowIsLeft_aTypeKeepsItsSummaryOrItsBody_asItDeclares() {
        assertEquals(listOf("header@0,0 2x1", "summary@0,1 2x1"), cells(lay(TileShow.DEFAULT, 2, 2)))
        assertEquals(listOf("header@0,0 2x1", "body@0,1 2x1"), cells(lay(TileShow.DEFAULT, 2, 2, chart)))
    }

    @Test
    fun theIconAlone_leavesItsSummaryTheRestOfTheRow_andAloneTakesTheWholeTile() {
        val icon = TileShow.Show(TileShow.Icon.ALONE, TileShow.With.NONE, TileShow.Place.BESIDE, TileShow.Content.SUMMARY)
        assertEquals(listOf("icon@0,0 1x1", "summary@1,0 3x1"), cells(lay(icon, 4, 1)))
        assertEquals(listOf("icon@0,0 4x2"), cells(lay(icon.copy(content = TileShow.Content.NONE), 4, 2)))
    }

    @Test
    fun aColumn_leavesTheContentTheWholeRight_whenTwoColumnsAreLeft_elseItGoesUnder() {
        val column = TileShow.Show(TileShow.Icon.ALONE, TileShow.With.SECOND, TileShow.Place.UNDER, TileShow.Content.SUMMARY_BODY)
        assertEquals(listOf("pair@0,0 1x2 stacked", "summary@1,0 3x1", "body@1,1 3x1"), cells(lay(column, 4, 2)))
        assertEquals(listOf("pair@0,0 1x2 stacked", "summary@1,0 3x1", "body@1,1 3x2"), cells(lay(column, 4, 3)))
        assertEquals(listOf("pair@0,0 2x2 stacked", "summary@0,2 2x1", "body@0,3 2x1"), cells(lay(column, 2, 4)))
        // A piece one cell wide: the icon, its button under it, its body under them
        assertEquals(listOf("pair@0,0 1x2 stacked", "body@0,2 1x2"), cells(lay(column.copy(content = TileShow.Content.BODY), 1, 4, piece = true)))
    }

    @Test
    fun aThingsTileOneCellWide_ignoresItsChoices() {
        assertEquals(listOf("icon@0,0 1x1"), cells(lay(TileShow.DEFAULT, 1, 1)))
        assertEquals(listOf("pair@0,0 1x2 stacked"), cells(lay(TileShow.DEFAULT, 1, 2)))
    }

    @Test
    fun theValueBesideTheIcon_isABand_andAThingWithoutAGestureHasNoButton() {
        val value = TileShow.Show(TileShow.Icon.ALONE, TileShow.With.VALUE, TileShow.Place.BESIDE, TileShow.Content.NONE)
        val laid = lay(value, 2, 1, variable)
        assertEquals(listOf("header@0,0 2x1"), cells(laid))
        assertEquals(TileParts.Below.VALUE, laid.single().below)
        assertTrue(TileShow.With.SECOND !in TileShow.withOffered(variable, iconShown = true))
        assertTrue(TileShow.With.SECOND in TileShow.withOffered(tool, iconShown = true))
    }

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
        val piece = Part(Kind.PIECE, 1, 0, 1, 1, thing = "v", show = TileShow.PIECE.copy(with = TileShow.With.SECOND))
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
    fun withoutAnIcon_theSecondPlaceTakesTheNameOrTheValue() {
        assertEquals(listOf(TileShow.With.NONE, TileShow.With.NAME, TileShow.With.VALUE), TileShow.withOffered(variable, iconShown = false))
        val value = TileShow.Show(TileShow.Icon.NONE, TileShow.With.VALUE, TileShow.Place.BESIDE, TileShow.Content.NONE)
        val laid = lay(value, 2, 1, variable).single()
        assertEquals(Kind.NAME, laid.kind)
        assertEquals(TileParts.Below.VALUE, laid.below)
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
    fun aNewTile_takesWhatItsThingHas_itsIconItsNameItsSummaryAndItsBody() {
        assertEquals(TileShow.DEFAULT, TileShow.fit(TileShow.DEFAULT, tool))
        val withoutBody = TileOffer(TileSummary.SUMMARY_FIRST, body = false, second = true, gesture = false, value = false)
        assertEquals(TileShow.DEFAULT.copy(content = TileShow.Content.SUMMARY), TileShow.fit(TileShow.DEFAULT, withoutBody))
        val drawing = TileOffer(TileSummary.NONE, body = true, second = false, gesture = false, value = false)
        assertEquals(TileShow.DEFAULT.copy(content = TileShow.Content.BODY), TileShow.fit(TileShow.DEFAULT, drawing))
    }

    @Test
    fun whatStandsUnderTheIcon_isDrawnOnlyWhenNothingGoesWithIt() {
        val named = TileShow.Show(TileShow.Icon.NAME_UNDER, TileShow.With.NONE, TileShow.Place.BESIDE, TileShow.Content.NONE)
        assertEquals(TileParts.Below.NAME, lay(named, 2, 2).single().below)
        val pair = lay(named.copy(with = TileShow.With.SECOND), 2, 1).single()
        assertEquals(Kind.PAIR, pair.kind)
        assertEquals(TileParts.Below.NONE, pair.below)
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
