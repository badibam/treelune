package app.treelune.core.look

import app.treelune.core.grid.Grid
import app.treelune.core.look.TileParts.Kind
import app.treelune.core.look.TileParts.Part
import app.treelune.core.tools.TileSummary

/**
 * What an owner's tile can show (docs/design/tile-display.md, « Les parties »): the icon, the
 * header and the name always; its [summary] where it has one (a type whose summary stands only
 * beside its header, [TileSummary.BESIDE], lays it there in the presets but takes it anywhere);
 * its [body]; its pair, when it has a second cell ([second]); a gesture on its icon or its pair
 * ([gesture]); a value under its icon ([value]).
 */
data class TileOffer(
    val summary: TileSummary,
    val body: Boolean,
    val second: Boolean,
    val gesture: Boolean,
    val value: Boolean
) {
    /** Whether a part of [kind] is offered. */
    fun offers(kind: Kind): Boolean = when (kind) {
        Kind.ICON, Kind.HEADER, Kind.NAME -> true
        Kind.PAIR -> second
        Kind.SUMMARY -> summary != TileSummary.NONE
        Kind.BODY -> body
    }

    companion object {
        /** A zone's own parts: its icon, its header, its name; the rest of its tile is its pieces. */
        val ZONE = TileOffer(TileSummary.NONE, body = false, second = false, gesture = false, value = false)
    }
}

/**
 * The rules of a tile's parts, pure: the sizes each part takes, the presets that fill a frame in
 * one touch, the check a write passes, and the parts laid in one column.
 */
object TileLayouts {

    /** Whether a part of [kind] takes [width] × [height] cells: the icon any, the pair two cells, a text 2 wide at least, the body more than one cell. */
    fun takes(kind: Kind, width: Int, height: Int): Boolean {
        if (width !in 1..TileSize.FULL || height !in 1..TileSize.MAX_HEIGHT) return false
        return when (kind) {
            Kind.ICON -> true
            Kind.PAIR -> width == 2 && height == 1 || width == 1 && height == 2
            Kind.HEADER, Kind.NAME, Kind.SUMMARY -> width >= 2
            Kind.BODY -> width * height > 1
        }
    }

    /** The sizes a part of [kind] takes, in the order a list offers them. */
    fun sizes(kind: Kind): List<Grid.Size> =
        (1..TileSize.FULL).flatMap { w -> (1..TileSize.MAX_HEIGHT).map { h -> Grid.Size(w, h) } }.filter { takes(kind, it.width, it.height) }

    /** Whether [part] stands wholly in the frame of [size]. */
    fun inFrame(part: Part, size: TileSize): Boolean = part.x + part.width <= size.width && (size.height == null || part.y + part.height <= size.height)

    /** Whether [part] stands wholly outside the frame of [size]: not shown. */
    fun outside(part: Part, size: TileSize): Boolean = part.x >= size.width || size.height != null && part.y >= size.height

    /** The parts of [parts] the tile of [size] shows: those in its frame. */
    fun shown(parts: List<Part>, size: TileSize): List<Part> = parts.filter { inFrame(it, size) }

    /** The ready-made layouts of a thing's tile (« Icône », « Paire », « En-tête et résumé », « Corps seul »), never stored. */
    enum class Preset(val key: String) {
        ICON("icon"), PAIR("pair"), TEXT("header_summary"), BODY("body");

        companion object {
            fun of(key: String): Preset? = entries.firstOrNull { it.key == key }
        }
    }

    /**
     * [preset] laid in the frame of [size] for an owner that offers [offer]; null when it does not
     * hold there: a pair without a second cell or in one cell, a text one cell wide, a body that
     * is not offered or in one cell.
     *
     * - The icon fills the frame (one row of a tile that follows its content).
     * - The pair takes two cells, in a row when the frame is 2 wide or more, in a column otherwise.
     * - The text is today's tile with words: the header on the first row; the summary beside it 4
     *   wide, under it narrower when there is a second row (a type whose summary stands only
     *   beside its header has none narrower), the header then across the whole first row when
     *   there is no summary; the body on the rows left, growing in a tile that follows its content.
     * - The body fills the frame, growing in a tile that follows its content.
     */
    fun preset(preset: Preset, size: TileSize, offer: TileOffer): List<Part>? {
        val w = size.width
        val h = size.height
        return when (preset) {
            Preset.ICON -> listOf(Part(Kind.ICON, 0, 0, w, h ?: 1))
            Preset.PAIR -> when {
                !offer.second -> null
                w >= 2 -> listOf(Part(Kind.PAIR, 0, 0, 2, 1))
                h != null && h >= 2 -> listOf(Part(Kind.PAIR, 0, 0, 1, 2))
                else -> null
            }
            Preset.BODY -> if (!offer.body || w * (h ?: 2) <= 1) null else listOf(Part(Kind.BODY, 0, 0, w, h ?: 1, grows = h == null))
            Preset.TEXT -> if (w < 2) null else text(size, offer)
        }
    }

    /** The text layout of [preset]: the header, the summary beside it or under it, the body on the rows left. */
    private fun text(size: TileSize, offer: TileOffer): List<Part> {
        val w = size.width
        val h = size.height
        val beside = w == TileSize.FULL && offer.summary != TileSummary.NONE
        val under = !beside && offer.summary == TileSummary.ALWAYS && (h == null || h >= 2)
        val parts = mutableListOf<Part>()
        when {
            beside -> {
                parts += Part(Kind.HEADER, 0, 0, 2, 1)
                parts += Part(Kind.SUMMARY, 2, 0, 2, 1)
            }
            under -> {
                parts += Part(Kind.HEADER, 0, 0, w, 1)
                parts += Part(Kind.SUMMARY, 0, 1, w, 1)
            }
            else -> parts += Part(Kind.HEADER, 0, 0, w, 1)
        }
        val top = if (under) 2 else 1
        if (offer.body) when {
            h == null -> parts += Part(Kind.BODY, 0, top, w, 1, grows = true)
            h > top -> parts += Part(Kind.BODY, 0, top, w, h - top)
        }
        return parts
    }

    /** The parts a new thing's tile of [size] takes: the text, or the icon where no text holds. */
    fun default(size: TileSize, offer: TileOffer): List<Part> = preset(Preset.TEXT, size, offer) ?: preset(Preset.ICON, size, offer)!!

    /**
     * The parts a zone's new tile of [size] takes: its header over the whole frame, its icon over
     * its name two rows high or more (one row of a tile that follows its content); its icon alone
     * one cell wide.
     */
    fun zoneDefault(size: TileSize): List<Part> =
        if (size.width < 2) listOf(Part(Kind.ICON, 0, 0, 1, size.height ?: 1)) else listOf(Part(Kind.HEADER, 0, 0, size.width, size.height ?: 1))

    /** Why parts are refused: a shared string's [key] and what it is formatted with. */
    data class Problem(val key: String, val args: List<Any> = emptyList())

    /**
     * The first problem of [parts] in a tile of [size], an owner offering [offer] for its own
     * parts; a zone's pieces checked against the offer of their thing in [pieces] (by id; a thing
     * no longer there is not checked, its parts kept), a piece refused outside a zone ([pieces]
     * null). Null when they hold:
     *
     * - each part's kind offered, at a size it takes, its options its kind's and offered (a value
     *   under an icon, a gesture), a body growing only in a tile that follows its content, one at most;
     * - each on the grid of four columns, wholly in the frame or wholly outside: never astride its edge;
     * - no two overlapping.
     */
    fun check(parts: List<Part>, size: TileSize, offer: TileOffer, pieces: Map<String, TileOffer>?): Problem? {
        parts.forEachIndexed { i, part ->
            val n = i + 1
            val kind = part.kind.key
            val thingOffer = when {
                part.thing == null -> offer
                pieces == null -> return Problem("tile_error_part_thing", listOf(n))
                else -> pieces[part.thing]
            }
            if (thingOffer != null && !thingOffer.offers(part.kind)) return Problem("tile_error_part_not_offered", listOf(n, kind))
            if (!takes(part.kind, part.width, part.height)) return Problem("tile_error_part_size", listOf(n, kind, "${part.width}x${part.height}"))
            if (part.x < 0 || part.y < 0 || part.x + part.width > TileSize.FULL) return Problem("tile_error_part_place", listOf(n, kind))
            if (part.grows && (part.kind != Kind.BODY || !size.followsContent)) return Problem("tile_error_part_grows", listOf(n, kind))
            if (part.below != TileParts.Below.NONE && part.kind != Kind.ICON) return Problem("tile_error_part_option", listOf(n, kind, TileParts.BELOW))
            if (part.below == TileParts.Below.VALUE && thingOffer != null && !thingOffer.value) return Problem("tile_error_part_no_value", listOf(n))
            if (part.value != null && (part.kind != Kind.ICON || part.below != TileParts.Below.VALUE)) return Problem("tile_error_part_option", listOf(n, kind, TileParts.VALUE))
            if (part.gesture != null) {
                if (part.kind != Kind.ICON && part.kind != Kind.PAIR) return Problem("tile_error_part_option", listOf(n, kind, TileParts.GESTURE))
                if (thingOffer != null && !thingOffer.gesture) return Problem("tile_error_part_no_gesture", listOf(n))
            }
            if (!inFrame(part, size) && !outside(part, size)) return Problem("tile_error_part_astride", listOf(n, kind))
        }
        if (parts.count { it.grows } > 1) return Problem("tile_error_parts_grow")
        for (i in parts.indices) for (j in i + 1 until parts.size) {
            if (parts[i].tile("a").overlaps(parts[j].tile("b"))) return Problem("tile_error_parts_overlap", listOf(i + 1, j + 1))
        }
        return null
    }

    /**
     * The parts shown of a tile of [size] as one column lays them (docs/design/tile-display.md,
     * « Une colonne »), and the cells the tile then takes: a tile 1 or 2 wide is drawn twice as
     * wide, its parts with it; a wider one cannot be, and its parts are stacked in their reading
     * order, each 2 wide or more across the whole width, each 1 wide on a half, packed.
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
