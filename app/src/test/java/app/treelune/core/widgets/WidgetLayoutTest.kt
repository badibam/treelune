package app.treelune.core.widgets

import app.treelune.core.widgets.WidgetLayout.Direction
import app.treelune.core.widgets.WidgetLayout.Placed
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * How a widget lays its pieces (WidgetLayout, docs/UI.md, « Widgets »): the shape the user gives it
 * decides, a pair takes two cells in its direction, what does not fit is left out from the first
 * that does not, a grid's pair that does not fit at the end of a row starting the next.
 */
class WidgetLayoutTest {

    @Test
    fun theLaunchersCells_fromTheWidgetsSize() {
        assertEquals(1, WidgetLayout.cells(40))
        assertEquals(1, WidgetLayout.cells(64))
        assertEquals(2, WidgetLayout.cells(130))
        assertEquals(4, WidgetLayout.cells(276))
    }

    @Test
    fun widerThanTall_oneRow_aPairBesideItsIcon() {
        val plan = WidgetLayout.plan(4, 1, listOf(1, 2, 1, 1))
        assertEquals(Direction.ROW, plan.direction)
        assertEquals(4 to 1, plan.columns to plan.rows)
        assertEquals(listOf(Placed(0, 0, 0, 1), Placed(1, 0, 1, 2), Placed(2, 0, 3, 1)), plan.placed)
    }

    @Test
    fun tallerThanWide_oneColumn_aPairUnderItsIcon() {
        val plan = WidgetLayout.plan(1, 3, listOf(2, 1, 1))
        assertEquals(Direction.COLUMN, plan.direction)
        assertEquals(1 to 3, plan.columns to plan.rows)
        assertEquals(listOf(Placed(0, 0, 0, 2), Placed(1, 2, 0, 1)), plan.placed)
    }

    @Test
    fun aSquare_aGridRowByRow_aPairThatDoesNotFitStartingTheNextRow() {
        val plan = WidgetLayout.plan(2, 2, listOf(1, 2, 1, 1))
        assertEquals(Direction.GRID, plan.direction)
        assertEquals(listOf(Placed(0, 0, 0, 1), Placed(1, 1, 0, 2)), plan.placed)
    }

    @Test
    fun whatDoesNotFit_isLeftOutFromTheFirstThatDoesNot() {
        // One cell: a pair does not fit, and the icon after it is not shown in its place
        assertEquals(emptyList<Placed>(), WidgetLayout.plan(1, 1, listOf(2, 1)).placed)
        assertEquals(listOf(Placed(0, 0, 0, 1)), WidgetLayout.plan(1, 1, listOf(1, 1)).placed)
    }
}
