package app.treelune.core.look

import app.treelune.core.themes.TileRuleEnd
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

    private fun across(band: Int, from: Int, until: Int, start: TileRuleEnd, end: TileRuleEnd) = TileBands.Across(band, from, until, start, end)
    private fun upright(column: Int, first: Int, last: Int, joinsAbove: Boolean = true, endsOnFrame: Boolean = false) = TileBands.Upright(column, first, last, joinsAbove, endsOnFrame)

    @Test
    fun rules_piecesFromTheStart_closed_theFreeSpaceStaysOpen() {
        // Three pieces filling a row, one under at the start, a row empty
        val boxes = listOf(TileBands.Box(0, 2, 0, 0), TileBands.Box(2, 1, 0, 0), TileBands.Box(3, 1, 0, 0), TileBands.Box(0, 1, 1, 1))
        val (across, upright) = TileBands.rules(boxes, width = 4, count = 3)
        assertEquals(listOf(across(1, 0, 4, TileRuleEnd.SIDE, TileRuleEnd.SIDE), across(2, 0, 1, TileRuleEnd.SIDE, TileRuleEnd.UP)), across)
        assertEquals(listOf(upright(1, 1, 1), upright(2, 0, 0), upright(3, 0, 0)), upright)
    }

    @Test
    fun rules_aPieceAfterTheTitle_closedOnItsStartToo() {
        // A tile of one band: the title over two columns, free, then two pieces
        val (across, upright) = TileBands.rules(listOf(TileBands.Box(2, 1, 0, 0), TileBands.Box(3, 1, 0, 0)), width = 4, count = 1)
        assertEquals(emptyList<TileBands.Across>(), across)
        assertEquals(listOf(upright(2, 0, 0, endsOnFrame = true), upright(3, 0, 0, endsOnFrame = true)), upright)
    }

    @Test
    fun rules_aPieceAmongFreeSpace_closedOnItsFourSides() {
        val (across, upright) = TileBands.rules(listOf(TileBands.Box(1, 2, 1, 1)), width = 4, count = 3)
        assertEquals(listOf(across(1, 1, 3, TileRuleEnd.DOWN, TileRuleEnd.DOWN), across(2, 1, 3, TileRuleEnd.UP, TileRuleEnd.UP)), across)
        // The rule above draws the corners
        assertEquals(listOf(upright(1, 1, 1, joinsAbove = false), upright(3, 1, 1, joinsAbove = false)), upright)
    }

    @Test
    fun rules_twoPiecesBesideATallOne_itsSideWholeBetweenThem() {
        val boxes = listOf(TileBands.Box(0, 2, 0, 1), TileBands.Box(2, 2, 0, 0), TileBands.Box(2, 2, 1, 1))
        val (across, upright) = TileBands.rules(boxes, width = 4, count = 2)
        assertEquals(listOf(across(1, 2, 4, TileRuleEnd.THROUGH, TileRuleEnd.SIDE)), across)
        assertEquals(listOf(upright(2, 0, 1, endsOnFrame = true)), upright)
    }

    @Test
    fun rules_aRuleAcrossPassing_partsTheColumnAboveFromTheOneUnder() {
        val boxes = listOf(TileBands.Box(0, 1, 0, 0), TileBands.Box(1, 3, 0, 0), TileBands.Box(0, 1, 1, 1), TileBands.Box(1, 3, 1, 1))
        val (across, upright) = TileBands.rules(boxes, width = 4, count = 2)
        assertEquals(listOf(across(1, 0, 4, TileRuleEnd.SIDE, TileRuleEnd.SIDE)), across)
        assertEquals(listOf(upright(1, 0, 0), upright(1, 1, 1, endsOnFrame = true)), upright)
    }

    @Test
    fun rules_twoPiecesTouchingByACorner_eachWhole() {
        val (across, upright) = TileBands.rules(listOf(TileBands.Box(0, 1, 0, 0), TileBands.Box(1, 1, 1, 1)), width = 3, count = 2)
        assertEquals(listOf(across(1, 0, 2, TileRuleEnd.SIDE, TileRuleEnd.DOWN)), across)
        assertEquals(listOf(upright(1, 0, 0), upright(1, 1, 1, endsOnFrame = true), upright(2, 1, 1, joinsAbove = false, endsOnFrame = true)), upright)
    }
}
