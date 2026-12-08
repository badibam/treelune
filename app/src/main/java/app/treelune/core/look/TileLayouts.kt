package app.treelune.core.look

import app.treelune.core.grid.Grid
import app.treelune.core.look.TileParts.Kind
import app.treelune.core.look.TileParts.Part
import app.treelune.core.tools.TileSummary

/**
 * What a thing's tile can show (docs/design/tile-settings.md): its [summary] where it has one, and
 * which of its summary and its body it keeps where a row is left for one only
 * ([TileSummary.BODY_FIRST]); its [body]; its second cell beside its icon ([second]); a gesture
 * its button plays ([gesture]); a short value under its icon ([value]).
 */
data class TileOffer(
    val summary: TileSummary,
    val body: Boolean,
    val second: Boolean,
    val gesture: Boolean,
    val value: Boolean
)

/**
 * The rules of tiles, pure: the sizes a thing's tile takes, the check a zone's blocks pass, a
 * zone's first blocks, and the parts laid in one column.
 */
object TileLayouts {

    /**
     * Whether a thing's tile takes [size] (docs/design/tile-settings.md, « La tuile d'une chose »):
     * the whole width, half of it, or a quarter, one or two rows high.
     */
    fun thingTakes(size: TileSize): Boolean = when (size.width) {
        TileSize.FULL, 2 -> true
        1 -> size.height != null && size.height <= 2
        else -> false
    }

    /** The sizes a thing's tile takes, in the order a list offers them. */
    val THING_SIZES: List<TileSize> = TileSize.ALL.filter { thingTakes(it) }

    /** Whether [part] stands wholly in the frame of [size]. */
    fun inFrame(part: Part, size: TileSize): Boolean = part.x + part.width <= size.width && (size.height == null || part.y + part.height <= size.height)

    /** Whether [part] stands wholly outside the frame of [size]: not shown. */
    fun outside(part: Part, size: TileSize): Boolean = part.x >= size.width || size.height != null && part.y >= size.height

    /** The parts of [parts] the tile of [size] shows: those in its frame. */
    fun shown(parts: List<Part>, size: TileSize): List<Part> = parts.filter { inFrame(it, size) }

    /**
     * The blocks a zone's new tile of [size] takes: on one row, its icon on its first cell and its
     * name on the others; on two rows or more, its icon across its first row and its name on the
     * rows under it; one cell wide and one row high, its icon alone. A tile that follows its
     * content takes one row.
     */
    fun zoneDefault(size: TileSize): List<Part> {
        val w = size.width
        val rows = size.height ?: 1
        return when {
            rows >= 2 -> listOf(Part(Kind.ICON, 0, 0, w, 1), Part(Kind.NAME, 0, 1, w, rows - 1))
            w >= 2 -> listOf(Part(Kind.ICON, 0, 0, 1, 1), Part(Kind.NAME, 1, 0, w - 1, 1))
            else -> listOf(Part(Kind.ICON, 0, 0, 1, 1))
        }
    }

    /** Why a tile is refused: a shared string's [key] and what it is formatted with. */
    data class Problem(val key: String, val args: List<Any> = emptyList())

    /**
     * The first problem of a zone's [parts] in a tile of [size], its pieces' choices checked
     * against the offer of their thing in [pieces] (by id; a thing no longer there is not checked,
     * its piece kept). Null when they hold:
     *
     * - each block of a zone's kinds, 1 to 4 cells wide and 1 to 10 high, on the grid of four
     *   columns, wholly in the frame or wholly outside: never astride its edge;
     * - a piece's choices its thing's (TileShow.check);
     * - no two overlapping;
     * - the zone's icon or its name in the frame, that the tile opens the zone.
     */
    fun check(parts: List<Part>, size: TileSize, pieces: Map<String, TileOffer>): Problem? {
        parts.forEachIndexed { i, part ->
            val n = i + 1
            val kind = part.kind.key
            if (part.kind !in Kind.ZONE) return Problem("tile_error_part_not_offered", listOf(n, kind))
            if (part.width !in 1..TileSize.FULL || part.height !in 1..TileSize.MAX_HEIGHT) return Problem("tile_error_part_size", listOf(n, kind, "${part.width}x${part.height}"))
            if (part.x < 0 || part.y < 0 || part.x + part.width > TileSize.FULL) return Problem("tile_error_part_place", listOf(n, kind))
            if (part.kind == Kind.PIECE) {
                val show = part.show ?: return Problem("tile_error_part_thing", listOf(n))
                pieces[part.thing]?.let { offer -> TileShow.check(show, offer)?.let { problem -> return Problem("tile_error_piece_show", listOf(n) + problem.args) } }
            }
            if (!inFrame(part, size) && !outside(part, size)) return Problem("tile_error_part_astride", listOf(n, kind))
        }
        for (i in parts.indices) for (j in i + 1 until parts.size) {
            if (parts[i].tile("a").overlaps(parts[j].tile("b"))) return Problem("tile_error_parts_overlap", listOf(i + 1, j + 1))
        }
        if (shown(parts, size).none { it.kind == Kind.ICON || it.kind == Kind.NAME }) return Problem("tile_error_zone_opens")
        return null
    }

    /**
     * [parts] with the block at [index] moved by an arrow (docs/design/tile-settings.md, « La
     * tuile d'une zone »), or null when it cannot go there; [dx] and [dy] are -1, 0 or 1.
     *
     * Left and right keep its row and go to the next column where it fits, over the blocks in
     * between. Down keeps its column and goes to the next row where it fits, the empty ones
     * included: there is always one under the lowest block. Up goes to the next row above where it
     * fits; without one, rows open for it at the nearest row above it where opening them makes
     * room, every block that starts there or lower moving down by its height. An empty row never
     * closes: in a tile, it may be wanted.
     */
    fun moved(parts: List<Part>, index: Int, dx: Int, dy: Int): List<Part>? {
        val part = parts[index]
        val others = parts.filterIndexed { i, _ -> i != index }
        fun fits(x: Int, y: Int) = x >= 0 && y >= 0 && x + part.width <= TileSize.FULL &&
            others.none { it.tile("a").overlaps(part.copy(x = x, y = y).tile("b")) }
        fun at(x: Int, y: Int) = parts.mapIndexed { i, p -> if (i == index) p.copy(x = x, y = y) else p }
        if (dx != 0) {
            return generateSequence(part.x + dx) { it + dx }.takeWhile { it >= 0 && it + part.width <= TileSize.FULL }
                .firstOrNull { fits(it, part.y) }?.let { at(it, part.y) }
        }
        if (dy > 0) {
            val bottom = others.maxOfOrNull { it.y + it.height } ?: 0
            return (part.y + 1..maxOf(bottom, part.y + 1)).firstOrNull { fits(part.x, it) }?.let { at(part.x, it) }
        }
        if (dy < 0) {
            (part.y - 1 downTo 0).firstOrNull { fits(part.x, it) }?.let { return at(part.x, it) }
            // Rows opened for it: at [row], those that start there or lower moving down by its height
            for (row in part.y - 1 downTo 0) {
                val shifted = parts.mapIndexed { i, p -> if (i == index) p.copy(y = row) else if (p.y >= row) p.copy(y = p.y + part.height) else p }
                val placed = shifted[index]
                if (shifted.withIndex().none { (i, p) -> i != index && p.tile("a").overlaps(placed.tile("b")) }) return shifted
            }
            return null
        }
        return null
    }

    /**
     * [parts] with the block at [index] taking [width] × [height] cells where it is, its column
     * brought left if it would leave the four columns. The blocks it grows over move down, keeping
     * their layout among themselves, into rows opened at the first row under it that no block
     * stands across; every block from there down moves down as many. A block never stands over
     * another, nor outside the four columns; an empty row never closes.
     */
    fun resized(parts: List<Part>, index: Int, width: Int, height: Int): List<Part> {
        val part = parts[index]
        val grown = part.copy(x = minOf(part.x, TileSize.FULL - width), width = width, height = height)
        val others = parts.withIndex().filter { it.index != index }
        val covered = others.filter { it.value.tile("a").overlaps(grown.tile("b")) }.map { it.index }.toSet()
        if (covered.isEmpty()) return parts.mapIndexed { i, p -> if (i == index) grown else p }
        val staying = parts.indices.filter { it != index && it !in covered }.map { parts[it] } + grown
        // The first row under the grown block that no staying block stands across
        val opening = generateSequence(grown.y + grown.height) { it + 1 }.first { row -> staying.none { it.y < row && row < it.y + it.height } }
        val top = covered.minOf { parts[it].y }
        val rows = covered.maxOf { parts[it].y + parts[it].height } - top
        return parts.mapIndexed { i, p ->
            when {
                i == index -> grown
                i in covered -> p.copy(y = opening + p.y - top)
                p.y >= opening -> p.copy(y = p.y + rows)
                else -> p
            }
        }
    }

    /** [part] at the first place free for it in the frame of [size], in reading order; under every block, on rows of its own, when none holds it. */
    fun placed(parts: List<Part>, size: TileSize, part: Part): Part {
        val rows = size.height ?: ((parts.maxOfOrNull { it.y + it.height } ?: 0) + part.height)
        for (y in 0..rows - part.height) for (x in 0..size.width - part.width) {
            val here = part.copy(x = x, y = y)
            if (parts.none { it.tile("a").overlaps(here.tile("b")) }) return here
        }
        return part.copy(x = 0, y = maxOf(size.height ?: 0, parts.maxOfOrNull { it.y + it.height } ?: 0))
    }

    /**
     * The parts shown of a tile of [size] as one column lays them (« Une colonne », Settings ›
     * Interface), and the cells the tile then takes: a tile 1 or 2 wide is drawn twice as wide,
     * its parts with it; a wider one cannot be, and its parts are stacked in their reading order,
     * each 2 wide or more across the whole width, each 1 wide on a half, packed.
     */
    fun oneColumn(parts: List<Part>, size: TileSize): Pair<List<Part>, Grid.Size> {
        val shown = shown(parts, size)
        if (size.height != null && size.width * 2 <= TileSize.FULL) {
            return shown.map { it.copy(x = it.x * 2, width = it.width * 2) } to Grid.Size(size.width * 2, size.height)
        }
        val order = Grid.readingOrder(shown.mapIndexed { i, part -> part.tile(i.toString()) })
        val packed = Grid.pack(order.map { it.copy(width = if (it.width >= 2) TileSize.FULL else 2) })
        val relaid = packed.map { tile -> shown[tile.id.toInt()].copy(x = tile.column, y = tile.row, width = tile.width) }
        return relaid to Grid.Size(TileSize.FULL, Grid.rowCount(packed).coerceAtLeast(1))
    }
}
