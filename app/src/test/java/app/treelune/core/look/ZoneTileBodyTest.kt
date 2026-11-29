package app.treelune.core.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A zone's pieces in the body of its tile with text (docs/design/icon-tiles.md): each as its own
 * tile on the body's cells, in order; what does not fit counted at the last place.
 */
class ZoneTileBodyTest {

    private fun places(plan: ZoneTileBody.Plan) = plan.placed.map { Triple(it.id.toInt(), it.column, it.row) }

    @Test
    fun fourWide_aSummaryTakesALine_twoWithoutSideBySide() {
        val plan = ZoneTileBody.plan(TileSize.Room(4, 3), listOf(true, false, false, true))
        assertEquals(listOf(Triple(0, 0, 0), Triple(1, 0, 1), Triple(2, 2, 1), Triple(3, 0, 2)), places(plan))
        assertEquals(0, plan.more)
        assertNull(plan.morePlace)
    }

    @Test
    fun twoWide_aSummaryTakesACondensedTile_twoRows() {
        val plan = ZoneTileBody.plan(TileSize.Room(2, 3), listOf(true, false))
        assertEquals(listOf(Triple(0, 0, 0), Triple(1, 0, 2)), places(plan))
        assertEquals(ZoneTileBody.size(2, true), TileSize.of(2, 2))
    }

    @Test
    fun whatDoesNotFit_isCountedAtTheLastPlace() {
        // Two rows 4 wide: three minimal tiles fit beside the place of « +2 »
        val plan = ZoneTileBody.plan(TileSize.Room(4, 2), List(5) { false })
        assertEquals(3, plan.placed.size)
        assertEquals(2, plan.more)
        assertEquals(2, plan.morePlace!!.column)
        assertEquals(1, plan.morePlace!!.row)
    }

    @Test
    fun aBodyThatFollowsItsContent_showsThemAll() {
        val plan = ZoneTileBody.plan(TileSize.Room(4, null), List(9) { it % 2 == 0 })
        assertEquals(9, plan.placed.size)
        assertEquals(0, plan.more)
    }

    @Test
    fun inIconsFourWide_thePiecesStartBesideTheHeader() {
        // A pair, then three icons: the pair beside the header, the icons on the next row
        val plan = ZoneTileBody.icons(TileSize.Room(4, 2), listOf(true, false, false, false), besideHeader = true)
        assertEquals(listOf(Triple(0, 2, 0), Triple(1, 0, 1), Triple(2, 1, 1), Triple(3, 2, 1)), places(plan))
        assertEquals(0, plan.more)
    }

    @Test
    fun inIconsFourWideOnOneRow_whatDoesNotFitBesideTheHeaderIsCounted() {
        val plan = ZoneTileBody.icons(TileSize.Room(4, 1), List(3) { false }, besideHeader = true)
        assertEquals(listOf(Triple(0, 2, 0)), places(plan))
        assertEquals(2, plan.more)
        assertEquals(3, plan.morePlace!!.column)
    }

    @Test
    fun inIconsTwoWide_twoIconsARowUnderTheHeader() {
        val plan = ZoneTileBody.icons(TileSize.Room(2, 2), List(4) { false }, besideHeader = false)
        assertEquals(listOf(Triple(0, 0, 0), Triple(1, 1, 0), Triple(2, 0, 1), Triple(3, 1, 1)), places(plan))
    }

    @Test
    fun theRoomOfTheTile_inTextUnderTheHeader_inIconsFourWideTheWholeTile() {
        assertEquals(TileSize.Room(4, 2), ZoneTileBody.room(TileSize.of(4, 3), icons = false))
        assertEquals(TileSize.Room(4, 3), ZoneTileBody.room(TileSize.of(4, 3), icons = true))
        assertEquals(TileSize.Room(2, 2), ZoneTileBody.room(TileSize.of(2, 3), icons = true))
        assertNull(ZoneTileBody.room(TileSize.of(2, 1), icons = true))
        assertNull(ZoneTileBody.room(TileSize.of(4, 1), icons = false))
    }

    @Test
    fun bands_equalBetweenTheSeenEdges_theLastEndingAtTheLength() {
        // 300 of content, 10 beyond it at the top, 20 at the bottom, rules 6 thick: 3 bands of 106
        val bands = ZoneTileBody.bands(300, 3, 10, 20, 6)
        assertEquals(listOf(null, 96, 208), bands.map { it.rule })
        assertEquals(0, bands.first().start)
        assertEquals(300, bands.last().end)
        // Each band's content kept as far from its edges as the tile's is from its own
        bands.forEach { assertEquals(106 - 10 - 20, it.end - it.start) }
    }

    @Test
    fun rules_boxEachPiece_theFreeSpaceStaysOpen() {
        // The Cuisine of 2026-11-29: the header beside two pieces on a row, one piece under, a row empty
        val boxes = listOf(ZoneTileBody.Box(0, 2, 0, 0), ZoneTileBody.Box(2, 1, 0, 0), ZoneTileBody.Box(3, 1, 0, 0), ZoneTileBody.Box(0, 1, 1, 1))
        val (across, upright) = ZoneTileBody.rules(boxes, width = 4, count = 3)
        assertEquals(listOf(
            ZoneTileBody.Across(1, 4, app.treelune.core.themes.TileRuleEnd.SIDE),
            ZoneTileBody.Across(2, 1, app.treelune.core.themes.TileRuleEnd.UP)
        ), across)
        // After the header and the first piece, joined to the frame; after the piece under, the rule above crossing it
        assertEquals(listOf(
            ZoneTileBody.Upright(0, joinsAbove = true, endsOnFrame = false),
            ZoneTileBody.Upright(1, joinsAbove = true, endsOnFrame = false),
            ZoneTileBody.Upright(3, joinsAbove = true, endsOnFrame = false)
        ), upright)
    }

    @Test
    fun rules_aRuleEndingOnAColumnGoingDown_theColumnLeavesItsJoint() {
        // A full row, then a piece one wide: the rule between them reaches the side; under that piece, its rule ends on its column from above
        val boxes = listOf(ZoneTileBody.Box(0, 4, 0, 0), ZoneTileBody.Box(0, 2, 1, 1), ZoneTileBody.Box(0, 1, 2, 2))
        val (across, upright) = ZoneTileBody.rules(boxes, width = 4, count = 3)
        assertEquals(app.treelune.core.themes.TileRuleEnd.UP, across.single { it.band == 2 }.end)
        // Under a box 2 wide ending above, one 1 wide starting: the rule goes to the wider, from above
        assertEquals(2, across.single { it.band == 2 }.until)
        assertEquals(listOf(ZoneTileBody.Upright(1, joinsAbove = true, endsOnFrame = false), ZoneTileBody.Upright(2, joinsAbove = true, endsOnFrame = true)), upright)
        // A box wider under than above: the rule ends on the lower box's column, going down, which does not join it
        val (across2, upright2) = ZoneTileBody.rules(listOf(ZoneTileBody.Box(0, 4, 0, 0), ZoneTileBody.Box(0, 1, 1, 1), ZoneTileBody.Box(0, 2, 2, 2)), width = 4, count = 3)
        assertEquals(ZoneTileBody.Across(2, 2, app.treelune.core.themes.TileRuleEnd.DOWN), across2.single { it.band == 2 })
        assertEquals(ZoneTileBody.Upright(2, joinsAbove = false, endsOnFrame = true), upright2.single { it.box == 2 })
    }
}
