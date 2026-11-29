package app.treelune.core.look

import app.treelune.core.grid.Grid
import app.treelune.core.themes.TileRuleEnd
import kotlin.math.roundToInt

/**
 * Where a zone's pieces go on its tile with text (docs/design/icon-tiles.md, « En taille à texte »),
 * on the grid of cells under its header, laid in their order (Grid.pack). In text ([plan]), each
 * piece as its own tile — with its summary a line 4 wide (4×1) in a body 4 wide, a condensed tile
 * (2×2) in one 2 wide; without, a minimal tile (2×1), two side by side 4 wide. In icons ([icons],
 * the zone's `tile_pieces_icons`), each piece its icon, one cell, or two side by side with its
 * second cell; 4 wide, they start beside the header, which keeps the first two cells of the first
 * row ([HEADER]). In a fixed body, what does not fit is left out and the last place says how many
 * (« +2 »): 2×1 in text, one cell in icons.
 */
object ZoneTileBody {

    /** A piece's tile in a body [width] cells wide, with its summary or without. */
    fun size(width: Int, summary: Boolean): TileSize = when {
        !summary -> TileSize.of(TileSize.HALF, 1)
        width >= TileSize.FULL -> TileSize.of(TileSize.FULL, 1)
        else -> TileSize.of(TileSize.HALF, 2)
    }

    /**
     * The room the pieces of a zone's tile of [size] have, in text or in [icons]: the rows under its
     * header ([TileSize.bodyWithoutSummary]); in icons 4 wide, the whole tile, the header keeping its place
     * ([besideHeader]). Null when it has none.
     */
    fun room(size: TileSize, icons: Boolean): TileSize.Room? =
        if (besideHeader(size, icons)) TileSize.Room(size.width, size.height) else size.bodyWithoutSummary

    /** Whether the pieces start beside the header: in icons, on a tile 4 wide with text. */
    fun besideHeader(size: TileSize, icons: Boolean): Boolean = icons && !size.inIcons && size.width == TileSize.FULL

    /**
     * The plan of a body [room] for pieces with their summary or without ([summaries], in order):
     * [placed], the pieces shown at their places (their ids the pieces' indices), and the place of
     * « +[more] » when some are left out.
     */
    data class Plan(val placed: List<Grid.Tile>, val more: Int, val morePlace: Grid.Tile?, val reserved: Grid.Tile? = null) {
        /** The rows it takes, the header's kept place included. */
        val rows: Int get() = Grid.rowCount(placed + listOfNotNull(morePlace, reserved))
    }

    /** The pieces in text, each with its summary or without ([summaries]). */
    fun plan(room: TileSize.Room, summaries: List<Boolean>): Plan =
        place(room, summaries.map { size(room.width, it).cells }, Grid.Size(TileSize.HALF, 1), null)

    /**
     * The pieces in icons, each a pair with its second cell or its icon alone ([pairs]); beside
     * the header when [besideHeader], which keeps the first two cells of the first row.
     */
    fun icons(room: TileSize.Room, pairs: List<Boolean>, besideHeader: Boolean): Plan =
        place(room, pairs.map { Grid.Size(if (it) 2 else 1, 1) }, Grid.Size(1, 1),
            if (besideHeader) Grid.Tile(HEADER, 0, 0, TileSize.HALF, 1) else null)

    private fun place(room: TileSize.Room, sizes: List<Grid.Size>, moreSize: Grid.Size, reserved: Grid.Tile?): Plan {
        fun tiles(count: Int) = sizes.take(count).mapIndexed { i, cells ->
            Grid.Tile(i.toString(), 0, 0, cells.width.coerceAtMost(room.width), cells.height)
        }
        // Laid on the body's own width, which may be narrower than the grid
        fun packed(tiles: List<Grid.Tile>) = pack(tiles, room.width, reserved)
        val all = packed(tiles(sizes.size))
        val rows = room.rows ?: return Plan(all, 0, null, reserved)
        if (Grid.rowCount(all + listOfNotNull(reserved)) <= rows) return Plan(all, 0, null, reserved)
        // The most pieces that fit with the place of « +N » after them
        for (count in sizes.size - 1 downTo 0) {
            val withMore = packed(tiles(count) + Grid.Tile(MORE, 0, 0, moreSize.width.coerceAtMost(room.width), moreSize.height))
            if (Grid.rowCount(withMore + listOfNotNull(reserved)) <= rows) {
                return Plan(withMore.filter { it.id != MORE }, sizes.size - count, withMore.single { it.id == MORE }, reserved)
            }
        }
        return Plan(emptyList(), sizes.size, null, reserved)
    }

    /** [order] laid as Grid.pack does, on [width] columns, around [reserved] when given. */
    private fun pack(order: List<Grid.Tile>, width: Int, reserved: Grid.Tile?): List<Grid.Tile> {
        val placed = mutableListOf<Grid.Tile>()
        var row = 0
        var column = 0
        for (tile in order) {
            while (true) {
                if (column + tile.width > width) { row++; column = 0; continue }
                val here = tile.copy(column = column, row = row)
                if (placed.none { it.overlaps(here) } && reserved?.overlaps(here) != true) { placed += here; break }
                column++
            }
        }
        return placed
    }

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

    private const val MORE = "more"

    /** The id of the header's kept place, in icons 4 wide. */
    const val HEADER = "header"
}
