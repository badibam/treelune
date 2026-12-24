package app.treelune.core.grid

import app.treelune.core.look.TileForm
import app.treelune.core.look.TileLayouts
import app.treelune.core.look.TileParts
import app.treelune.core.look.TileShow
import app.treelune.core.look.TileSize
import java.security.MessageDigest

/** One tile of a page as the AI's plan shows it: a zone's piece, or a zone on the home screen. */
data class PageTile(
    val id: String,
    val kind: String,
    val name: String,
    val size: TileSize,
    val iconName: String?,
    val iconColor: String?,
    val texture: String?,
    val column: Int,
    val row: Int,
    val itemWidth: String? = null,
    val itemLines: Int? = null,
    /** The parts its tile shows (TileParts): a zone's blocks, a thing's laid from its choices */
    val parts: List<TileParts.Part> = emptyList(),
    /** A thing's choices (TileShow), null for a zone */
    val show: TileShow.Show? = null,
    /** What its choices ask for and its size does not hold (TileLay) */
    val notShown: List<String> = emptyList(),
    /** Hidden from the page: in its section's hidden part, its place counted there */
    val hidden: Boolean = false
) {
    /** Its cells, with those it takes in one column, its parts stacked there (TileLayouts.oneColumn). */
    val gridTile: Grid.Tile get() = size.cells.let { Grid.Tile(id, column, row, it.width, it.height, TileLayouts.oneColumn(parts, size).second) }

    /** Whether its tile is in icons alone, every part it shows an icon or a button (TileForm). */
    val inIcons: Boolean get() = TileForm.of(size, TileLayouts.shown(parts, size)) == TileForm.ICONS
}

/** A section of a page: its name, null for the ungrouped one, and its tiles in reading order, the shown ones then the hidden ones. */
data class PageSection(val name: String?, val tiles: List<PageTile>)

/** The tile of the zone a page shows, as it stands on the home screen. */
data class PageZoneTile(
    val size: TileSize,
    val iconName: String?,
    val iconColor: String?,
    val texture: String?,
    val parts: List<TileParts.Part>
)

/**
 * A page the AI arranges (docs/AI.md, « Arranging a page »): a zone ([zoneId], with its own tile
 * [zoneTile]) or the home screen ([zoneId] null), its sections in their order, the ungrouped last.
 */
data class Page(val zoneId: String?, val sections: List<PageSection>, val zoneTile: PageZoneTile?, val oneColumn: Boolean) {

    val tiles: List<PageTile> = sections.flatMap { it.tiles }

    /** Each tile's mark, T1, T2… across the whole page in reading order: computed again at each read, never stored. */
    val refs: Map<String, String> = tiles.mapIndexed { index, tile -> tile.id to "T${index + 1}" }.toMap()
}

/** The plan of a [Page], the text the AI reads, and the print that proves it still describes the page. */
object PagePlan {

    private const val UNGROUPED = "(ungrouped)"
    private const val PRINT_LENGTH = 6

    /** The plan: its print, then what the page holds. */
    fun text(page: Page): String = "plan ${fingerprint(page)}\n${body(page)}"

    /** A short print of all the plan says and of the ids its marks stand for. */
    fun fingerprint(page: Page): String {
        val digest = MessageDigest.getInstance("SHA-256").digest((body(page) + page.tiles.joinToString(",") { it.id }).toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(PRINT_LENGTH)
    }

    private fun body(page: Page): String = buildList {
        if (page.oneColumn) add("one_column: the phone shows each section as its “one column” drawing; the 4-column grid is what is stored")
        page.zoneTile?.let { add(zoneTileLine(it, page)) }
        page.sections.forEach { section ->
            add("## ${section.name ?: UNGROUPED}")
            val (hidden, shown) = section.tiles.partition { it.hidden }
            addAll(drawing(shown.map { it.gridTile }, page))
            if (page.oneColumn && shown.isNotEmpty()) {
                add("one column:")
                val grows = shown.filter { it.size.followsContent }.map { it.id }.toSet()
                addAll(drawing(Grid.oneColumn(shown.map { it.gridTile }, grows), page))
            }
            // The hidden part, a grid of its own just after the section, shown only on demand
            if (hidden.isNotEmpty()) {
                add("hidden part:")
                addAll(drawing(hidden.map { it.gridTile }, page))
            }
            section.tiles.forEach { add(line(it, page)) }
        }
    }.joinToString("\n")

    private fun zoneTileLine(tile: PageZoneTile, page: Page): String = buildString {
        append("zone_tile ${tile.size.stored} ${tile.iconName ?: "-"} ${tile.iconColor ?: "-"} ${tile.texture ?: "-"}")
        append(" tile_parts=${parts(tile.parts, page)}")
    }

    private fun line(tile: PageTile, page: Page): String = buildString {
        append("${mark(tile.id, tile.inIcons, page)} ${tile.kind} «${tile.name}» ${tile.size.stored} ${tile.iconName ?: "-"} ${tile.iconColor ?: "-"} ${tile.texture ?: "-"}")
        if (tile.parts.any { it.kind == TileParts.Kind.BODY } && tile.itemWidth != null) append(" item_width=${tile.itemWidth} item_lines=${tile.itemLines}")
        if (tile.show != null) append(" tile_show=${TileShow.short(tile.show, tile.notShown)}") else append(" tile_parts=${parts(tile.parts, page)}")
        if (tile.hidden) append(" hidden")
    }

    /**
     * A zone's blocks in short, one after the other: its kind, its column and row, its cells; a
     * piece led by its thing's mark and followed by its choices in parentheses
     * (« T3:piece@1,0 2x1 (icon buttons=add beside) »), one whose thing is no
     * longer in the zone by « - ».
     */
    private fun parts(parts: List<TileParts.Part>, page: Page): String = if (parts.isEmpty()) "[]" else parts.joinToString("; ") { part ->
        buildString {
            part.thing?.let { append(page.refs[it] ?: "-"); append(":") }
            append("${part.kind.key}@${part.x},${part.y} ${part.width}x${part.height}")
            part.layout?.let { append(" ${it.key}") }
            part.show?.let { append(" (${TileShow.short(it)})") }
        }
    }

    /** A tile's mark, in lower case for a tile in icons, so that the drawing tells it from a tile with text. */
    private fun mark(id: String, inIcons: Boolean, page: Page): String =
        page.refs.getValue(id).let { if (inIcons) it.lowercase() else it }

    /** [tiles] drawn row by row on the four columns, an empty cell as a dot. */
    private fun drawing(tiles: List<Grid.Tile>, page: Page): List<String> {
        val inIcons = page.tiles.associate { it.id to it.inIcons }
        val cells = tiles.flatMap { tile ->
            (tile.row until tile.bottom).flatMap { row ->
                (tile.column until tile.column + tile.width).map { column -> (row to column) to mark(tile.id, inIcons.getValue(tile.id), page) }
            }
        }.toMap()
        return (0 until Grid.rowCount(tiles)).map { row ->
            (0 until Grid.COLUMNS).joinToString(" ") { column -> (cells[row to column] ?: ".").padStart(3) }
        }
    }
}
