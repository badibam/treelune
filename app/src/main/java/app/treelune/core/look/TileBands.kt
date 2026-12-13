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

    /** A box of a zone tile's inside on its bands and columns: the header, or a piece's place; [first] to [last], its bands. */
    data class Box(val column: Int, val width: Int, val first: Int, val last: Int) {
        /** The column after it. */
        val right: Int get() = column + width
    }

    /** A rule at the top of [band], from the inside's start to the column [until], ending as [end] says. */
    data class Across(val band: Int, val until: Int, val end: TileRuleEnd)

    /** A rule between columns after the box of index [box], joined to the line above it or not ([ThemeContract.TileColumnRule]). */
    data class Upright(val box: Int, val joinsAbove: Boolean, val endsOnFrame: Boolean)

    /**
     * The rules that box each of [boxes] on an inside [width] columns wide and [count] bands
     * high: at the top of a band, a rule across the columns of the boxes it touches, those ending
     * above it and those starting on it, from the start (a box always starts a row there), to the
     * side or to the rule after the last of them, which comes from above, goes down or both; after
     * each box short of the side, a rule between columns, joined to the line above it unless that
     * line ends on it, the rule's end joining them.
     */
    fun rules(boxes: List<Box>, width: Int, count: Int): Pair<List<Across>, List<Upright>> {
        val across = (1 until count).mapNotNull { band ->
            val touching = boxes.filter { it.last == band - 1 || it.first == band }
            if (touching.isEmpty()) return@mapNotNull null
            val until = touching.maxOf { it.right }
            val end = if (until >= width) TileRuleEnd.SIDE else {
                val above = touching.any { it.last == band - 1 && it.right == until }
                val below = touching.any { it.first == band && it.right == until }
                when {
                    above && below -> TileRuleEnd.THROUGH
                    above -> TileRuleEnd.UP
                    else -> TileRuleEnd.DOWN
                }
            }
            Across(band, until, end)
        }
        val upright = boxes.indices.filter { boxes[it].right < width }.map { i ->
            val box = boxes[i]
            val joins = box.first == 0 || across.single { it.band == box.first }.until != box.right
            Upright(i, joins, box.last == count - 1)
        }
        return across to upright
    }
}
