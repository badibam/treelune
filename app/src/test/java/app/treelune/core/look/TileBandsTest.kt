package app.treelune.core.look

import org.junit.Assert.assertEquals
import org.junit.Test

/** The bands a tile's inside is cut into, and the rules that box each part of a zone's tile (TileBands). */
class TileBandsTest {

    @Test
    fun bands_equalBetweenTheSeenEdges_theLastEndingAtTheLength() {
        // 300 of content, 10 beyond it at the top, 20 at the bottom, rules 6 thick: 3 bands of 106
        val bands = TileBands.bands(300, 3, 10, 20, 6)
        assertEquals(listOf(null, 96, 208), bands.map { it.rule })
        assertEquals(0, bands.first().start)
        assertEquals(300, bands.last().end)
        // Each band's content kept as far from its edges as the tile's is from its own
        bands.forEach { assertEquals(106 - 10 - 20, it.end - it.start) }
    }

    @Test
    fun followingTop_countsTheGrowth_whetherOrNotSomethingLiesUnderTheBody() {
        // Rows 100 apart, a header on the first, the body on the second, 250 taller than its row
        assertEquals(0, TileBands.followingTop(0, 100, grownEnd = 2, extra = 250))
        assertEquals(100, TileBands.followingTop(1, 100, grownEnd = 2, extra = 250))
        // The body last: the tile's end, where a third row would start, moves down by its growth
        assertEquals(450, TileBands.followingTop(2, 100, grownEnd = 2, extra = 250))
        // A part under the body starts as much lower, and the tile ends after it
        assertEquals(550, TileBands.followingTop(3, 100, grownEnd = 2, extra = 250))
    }

    @Test
    fun rules_boxEachPiece_theFreeSpaceStaysOpen() {
        // The Cuisine of 2026-11-29: the header beside two pieces on a row, one piece under, a row empty
        val boxes = listOf(TileBands.Box(0, 2, 0, 0), TileBands.Box(2, 1, 0, 0), TileBands.Box(3, 1, 0, 0), TileBands.Box(0, 1, 1, 1))
        val (across, upright) = TileBands.rules(boxes, width = 4, count = 3)
        assertEquals(listOf(
            TileBands.Across(1, 4, app.treelune.core.themes.TileRuleEnd.SIDE),
            TileBands.Across(2, 1, app.treelune.core.themes.TileRuleEnd.UP)
        ), across)
        // After the header and the first piece, joined to the frame; after the piece under, the rule above crossing it
        assertEquals(listOf(
            TileBands.Upright(0, joinsAbove = true, endsOnFrame = false),
            TileBands.Upright(1, joinsAbove = true, endsOnFrame = false),
            TileBands.Upright(3, joinsAbove = true, endsOnFrame = false)
        ), upright)
    }

    @Test
    fun rules_aRuleEndingOnAColumnGoingDown_theColumnLeavesItsJoint() {
        // A full row, then a piece one wide: the rule between them reaches the side; under that piece, its rule ends on its column from above
        val boxes = listOf(TileBands.Box(0, 4, 0, 0), TileBands.Box(0, 2, 1, 1), TileBands.Box(0, 1, 2, 2))
        val (across, upright) = TileBands.rules(boxes, width = 4, count = 3)
        assertEquals(app.treelune.core.themes.TileRuleEnd.UP, across.single { it.band == 2 }.end)
        // Under a box 2 wide ending above, one 1 wide starting: the rule goes to the wider, from above
        assertEquals(2, across.single { it.band == 2 }.until)
        assertEquals(listOf(TileBands.Upright(1, joinsAbove = true, endsOnFrame = false), TileBands.Upright(2, joinsAbove = true, endsOnFrame = true)), upright)
        // A box wider under than above: the rule ends on the lower box's column, going down, which does not join it
        val (across2, upright2) = TileBands.rules(listOf(TileBands.Box(0, 4, 0, 0), TileBands.Box(0, 1, 1, 1), TileBands.Box(0, 2, 2, 2)), width = 4, count = 3)
        assertEquals(TileBands.Across(2, 2, app.treelune.core.themes.TileRuleEnd.DOWN), across2.single { it.band == 2 })
        assertEquals(TileBands.Upright(2, joinsAbove = false, endsOnFrame = true), upright2.single { it.box == 2 })
    }
}
