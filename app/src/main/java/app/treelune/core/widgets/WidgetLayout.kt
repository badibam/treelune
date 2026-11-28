package app.treelune.core.widgets

/**
 * How a widget lays its pieces in the cells of the launcher it is given (docs/UI.md, « Widgets »),
 * the shape the user gives it deciding without a setting: wider than tall, one row; taller than
 * wide, one column; a square of more than one cell, a grid filled row by row, as a zone's tile
 * folds into rows. A piece takes one cell, a pair two in that direction (beside its icon in a row
 * or a grid, under it in a column); a pair that does not fit at the end of a grid's row starts the
 * next. What does not fit is not shown, the first pieces first: the list stops at the first that
 * does not fit, its order being the user's.
 */
object WidgetLayout {

    /** The direction a widget's cells follow. */
    enum class Direction { ROW, COLUMN, GRID }

    /**
     * A piece placed: its index in the list, its row and its column, and the cells it takes along
     * its direction (a pair's second cell after its icon's).
     */
    data class Placed(val index: Int, val row: Int, val column: Int, val cells: Int)

    /** The cells of a widget of [columns] by [rows], and the pieces placed in them. */
    data class Plan(val direction: Direction, val columns: Int, val rows: Int, val placed: List<Placed>)

    /** The launcher's cells a widget [dp] wide or tall takes: Android's sizes, 73 dp a cell, 16 less for the whole. */
    fun cells(dp: Int): Int = ((dp + 16) / 73).coerceAtLeast(1)

    /** [cells], the cells each piece takes in order (1, or 2 for a pair), laid in a widget of [columns] by [rows]. */
    fun plan(columns: Int, rows: Int, cells: List<Int>): Plan {
        val direction = when {
            columns > rows -> Direction.ROW
            rows > columns -> Direction.COLUMN
            else -> Direction.GRID
        }
        // A row and a column are one line of cells, of the widget's length
        val (lines, length) = when (direction) {
            Direction.ROW -> 1 to columns
            Direction.COLUMN -> 1 to rows
            Direction.GRID -> rows to columns
        }
        val placed = mutableListOf<Placed>()
        var line = 0
        var at = 0
        for ((index, taken) in cells.withIndex()) {
            if (at + taken > length) {
                line++
                at = 0
            }
            if (line >= lines || taken > length) break
            placed += when (direction) {
                Direction.COLUMN -> Placed(index, row = at, column = 0, cells = taken)
                else -> Placed(index, row = line, column = at, cells = taken)
            }
            at += taken
        }
        // The widget's own grid: one line of cells for a row or a column
        val (gridColumns, gridRows) = when (direction) {
            Direction.ROW -> columns to 1
            Direction.COLUMN -> 1 to rows
            Direction.GRID -> columns to rows
        }
        return Plan(direction, gridColumns, gridRows, placed)
    }
}
