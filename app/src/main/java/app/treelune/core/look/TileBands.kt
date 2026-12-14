package app.treelune.core.look

import app.treelune.core.themes.TileRuleEnd
import kotlin.math.roundToInt

/**
 * The bands a tile's inside is cut into (TilePartsLayout, docs/design/tile-display.md): its rows
 * and its columns, each as large between the edges one sees, and on a zone's tile the rules that
 * box each of its parts. Pure arithmetic, read again at each drawing.
 */
object TileBands {

    /**
     * A band of a zone's tile (bands), in its content's coordinates: where its content starts and
     * ends, and where the rule above it starts (null for the first).
     */
    data class Band(val rule: Int?, val start: Int, val end: Int)

    /**
     * [count] bands of equal size across a zone's tile, whose content is [length] long and whose
     * seen edges stand [before] and [after] beyond it (ThemeContract.zoneTileInsets), parted by
     * rules [rule] thick: each band as large between its edges, its content kept as far from them
     * as the tile's is from its own. The last band's content ends at [length].
     */
    fun bands(length: Int, count: Int, before: Int, after: Int, rule: Int): List<Band> {
        val size = (length + before + after - (count - 1) * rule).toFloat() / count
        return (0 until count).map { k ->
            // Where the band starts, after its rule, the first at the tile's seen edge
            val top = k * (size + rule) - before
            Band(if (k == 0) null else (top - rule).roundToInt(), (top + before).roundToInt(), (top + size - after).roundToInt())
        }
    }

    /** The content's length of [count] bands each [pitch] long with its rule, as a tile that follows its content has them ([bands]). */
    fun followingLength(count: Int, pitch: Int, before: Int, after: Int, rule: Int): Int = count * pitch - rule - before - after

    /**
     * Where [row] starts in a tile that follows its content, its rows [pitch] apart, the part that
     * grows ending above the row [grownEnd] and [extra] taller than its rows: every row from there
     * down moved by as much, the one after the last included, which gives the tile's length.
     */
    fun followingTop(row: Int, pitch: Int, grownEnd: Int, extra: Int): Int = row * pitch + if (row >= grownEnd) extra else 0

    /** A box of a zone tile's inside on its bands and columns: a piece's place; [first] to [last], its bands. */
    data class Box(val column: Int, val width: Int, val first: Int, val last: Int) {
        /** The column after it. */
        val right: Int get() = column + width
    }

    /** A rule at the top of [band], from the line of column [from] to the line of column [until] (the inside's sides at the two ends), met at each end as [start] and [end] say. */
    data class Across(val band: Int, val from: Int, val until: Int, val start: TileRuleEnd, val end: TileRuleEnd)

    /** A rule on the line before [column], over the bands from [first] to [last], joined to the line above it or not, ending on the frame's bottom or not ([ThemeContract.TileColumnRule]). */
    data class Upright(val column: Int, val first: Int, val last: Int, val joinsAbove: Boolean, val endsOnFrame: Boolean)

    /**
     * The rules that close each of [boxes] on its four sides, on an inside [width] columns wide and
     * [count] bands high, the frame closing those on the inside's edge; what no box takes stays
     * open. Each side is a step of a line of the grid, drawn once where two boxes share it, the
     * steps in a row one rule. Where the two ways meet, a rule across that passes cuts the rule
     * between columns, which starts again under it, joined to it; one that ends there leaves it
     * whole, and says how it meets it ([TileRuleEnd]).
     */
    fun rules(boxes: List<Box>, width: Int, count: Int): Pair<List<Across>, List<Upright>> {
        fun across(band: Int, column: Int) = column in 0 until width && boxes.any { column >= it.column && column < it.right && (it.last == band - 1 || it.first == band) }
        fun upright(column: Int, band: Int) = band in 0 until count && boxes.any { band >= it.first && band <= it.last && (it.right == column || it.column == column) }
        fun meets(column: Int, band: Int): TileRuleEnd = when {
            column == 0 || column == width -> TileRuleEnd.SIDE
            upright(column, band - 1) && upright(column, band) -> TileRuleEnd.THROUGH
            upright(column, band - 1) -> TileRuleEnd.UP
            else -> TileRuleEnd.DOWN
        }
        val acrosses = (1 until count).flatMap { band ->
            runs(0 until width, { across(band, it) }).map { Across(band, it.first, it.last + 1, meets(it.first, band), meets(it.last + 1, band)) }
        }
        val uprights = (1 until width).flatMap { column ->
            // A rule across passing over the line parts what is above it from what is under it
            runs(0 until count, { upright(column, it) }, cutBefore = { across(it, column - 1) && across(it, column) }).map { bands ->
                val joins = bands.first == 0 || across(bands.first, column - 1) && across(bands.first, column)
                Upright(column, bands.first, bands.last, joins, bands.last == count - 1)
            }
        }
        return acrosses to uprights
    }

    /** The longest runs of [range] whose every step [holds], a new one starting at each step [cutBefore] says. */
    private fun runs(range: IntRange, holds: (Int) -> Boolean, cutBefore: (Int) -> Boolean = { false }): List<IntRange> {
        val found = mutableListOf<IntRange>()
        for (i in range) {
            if (!holds(i)) continue
            val last = found.lastOrNull()
            if (last != null && last.last == i - 1 && !cutBefore(i)) found[found.size - 1] = last.first..i else found += i..i
        }
        return found
    }
}
