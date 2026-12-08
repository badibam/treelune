package app.treelune.core.look

import app.treelune.core.grid.Grid

/**
 * The size of a tile (`tile_size`, docs/design/tile-display.md): its frame on the grid of four
 * columns, 1 to 4 cells wide and 1 to [MAX_HEIGHT] rows high; or, 4 wide only, a height that
 * follows its content ([height] null), the tile alone on its row as tall as its parts. What the
 * tile shows is its parts' (TileParts), never its size's: the same list holds for every owner, a
 * zone's tile and a thing's, and for a part laid in a tile.
 *
 * Stored as text, `<width>x<height>`: `1x1` … `4x10`, `4xcontent`.
 */
data class TileSize private constructor(val width: Int, val height: Int?) {

    /** Whether its height follows its content. */
    val followsContent: Boolean get() = height == null

    /** Its stored form, one of [ALL]'s. */
    val stored: String get() = "${width}x${height ?: CONTENT}"

    /** The cells it takes on the grid; a tile that follows its content takes one row, its height being its content's. */
    val cells: Grid.Size get() = Grid.Size(width, height ?: 1)

    override fun toString(): String = stored

    /** The room a body is given: [width] cells across, [rows] rows of cells high, null for as tall as its content. */
    data class Room(val width: Int, val rows: Int?)

    companion object {
        const val FULL = Grid.COLUMNS
        const val MAX_HEIGHT = 10
        private const val CONTENT = "content"

        /** A tile [width] wide, 1 to 4, [height] rows of cells high, 1 to [MAX_HEIGHT]. */
        fun of(width: Int, height: Int): TileSize {
            require(width in 1..FULL) { "A tile is 1 to $FULL cells wide, not $width" }
            require(height in 1..MAX_HEIGHT) { "A tile is 1 to $MAX_HEIGHT rows high, not $height" }
            return TileSize(width, height)
        }

        /** One cell. */
        val Cell = TileSize(1, 1)

        /** A tile across the whole width, as tall as its content. */
        val Content = TileSize(FULL, null)

        /** Every size, narrowest first, then the content's. */
        val ALL: List<TileSize> = (1..FULL).flatMap { w -> (1..MAX_HEIGHT).map { h -> of(w, h) } } + Content

        private val byStored = ALL.associateBy { it.stored }

        /** The size stored as [text]; null when it names none, which the services refuse. */
        fun parse(text: String?): TileSize? = text?.let { byStored[it.trim()] }

        /** The size of a stored row, which the services checked: one that names none is a corrupt row, and fails. */
        fun ofStored(text: String): TileSize = requireNotNull(parse(text)) { "No tile size '$text'" }
    }
}
