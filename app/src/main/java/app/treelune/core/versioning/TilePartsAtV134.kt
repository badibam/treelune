package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject

/**
 * Brings the tiles to their v134 form (docs/design/tile-display.md, « La migration »): the size
 * no longer says what a tile shows, its parts do. `tile_size` loses its forms in icons (`icon`
 * becomes `1x1`, `icons_2x1` `2x1`); each tile gains `tile_parts`, the parts it showed laid on its
 * cells, so that nothing changes on screen; a zone's pieces (`tile_pieces`, `tile_pieces_icons`)
 * become parts of its things, laid where its tile showed them, those it did not show outside its
 * frame. A zone, a variable, a routine, a Task and a readout keep them in columns, a tool in its
 * config.
 *
 * What each thing can show is the one of the day, written here: a tool type's summary and second
 * cell, a variable of one value or several.
 *
 * Shared by the database migration, the backup import and the history's copies.
 */
object TilePartsAtV134 {

    const val SIZE = "tile_size"
    const val PARTS = "tile_parts"
    const val PIECES = "tile_pieces"
    const val PIECES_ICONS = "tile_pieces_icons"

    /** The tables that keep the size in a column, a thing's (a zone's apart). */
    val THING_TABLES = listOf("variables", "routines", "tasks", "readouts")

    /** Where a thing's summary stood: in every size, only beside its header (4 wide), nowhere. */
    enum class Summary { ALWAYS, BESIDE, NONE }

    /**
     * What a thing's tile could show at v133: its [summary], a [body], a second cell beside its
     * icon ([second]), its value under its icon in one cell as a piece ([stacked]: a variable, a readout).
     */
    data class Thing(val summary: Summary, val body: Boolean, val second: Boolean, val stacked: Boolean = false)

    /** A thing no longer there, as a zone's piece: drawn as a tool with a second cell would be, never shown since. */
    val UNKNOWN = Thing(Summary.ALWAYS, body = true, second = true)

    /** A tool of [tooltype]. */
    fun tool(tooltype: String): Thing = Thing(
        summary = when (tooltype) {
            "path" -> Summary.BESIDE
            "schema" -> Summary.NONE
            else -> Summary.ALWAYS
        },
        body = true,
        second = tooltype in setOf("messages", "flashcards", "list", "questionnaire", "sequence", "notes", "agenda", "journal", "structured", "tracking")
    )

    /** A variable whose definition is [definitionJson]: its summary its value when it has one only. */
    fun variable(definitionJson: String): Thing {
        val values = runCatching { JSONObject(definitionJson).optJSONArray("values")?.length() ?: 1 }.getOrDefault(1)
        return Thing(if (values > 1) Summary.NONE else Summary.ALWAYS, body = true, second = true, stacked = true)
    }

    val ROUTINE = Thing(Summary.ALWAYS, body = true, second = true)
    val TASK = Thing(Summary.ALWAYS, body = true, second = true)
    val READOUT = Thing(Summary.ALWAYS, body = false, second = true, stacked = true)

    /** The size [stored] became: its form in icons gone. */
    fun size(stored: String): String = when {
        stored == "icon" -> "1x1"
        stored.startsWith("icons_") -> stored.removePrefix("icons_")
        else -> stored
    }

    private fun part(kind: String, x: Int, y: Int, w: Int, h: Int, extra: JSONObject.() -> Unit = {}): JSONObject =
        JSONObject().put("part", kind).put("x", x).put("y", y).put("width", w).put("height", h).apply(extra)

    /** Width and height of a size at v134 ([size]'s), the height null for one that follows its content. */
    private fun cells(stored: String): Pair<Int, Int?> {
        val (w, h) = stored.split("x")
        return w.toInt() to h.toIntOrNull()
    }

    /**
     * The parts a thing's tile of the v133 size [former] showed: its icon alone; in a pair its icon
     * and its second cell, or its icon alone across both without one; with text its header, its
     * summary beside it (4 wide) or under it (2 wide, two rows or more), the header across the
     * first row without one, its body on the rows left.
     */
    fun thingParts(former: String, thing: Thing): JSONArray {
        if (former == "icon") return JSONArray().put(part("icon", 0, 0, 1, 1))
        val (w, h) = cells(size(former))
        if (former.startsWith("icons_")) return JSONArray().put(part(if (thing.second) "pair" else "icon", 0, 0, w, h!!))
        return JSONArray(text(w, h, thing))
    }

    /** A thing's tile with text, [w] × [h] ([h] null for one that follows its content). */
    private fun text(w: Int, h: Int?, thing: Thing): List<JSONObject> {
        val beside = w == 4 && thing.summary != Summary.NONE
        val under = !beside && thing.summary == Summary.ALWAYS && (h == null || h >= 2)
        val parts = mutableListOf<JSONObject>()
        when {
            beside -> { parts += part("header", 0, 0, 2, 1); parts += part("summary", 2, 0, 2, 1) }
            under -> { parts += part("header", 0, 0, w, 1); parts += part("summary", 0, 1, w, 1) }
            else -> parts += part("header", 0, 0, w, 1)
        }
        val top = if (under) 2 else 1
        if (thing.body) when {
            h == null -> parts += part("body", 0, top, w, 1) { put("grows", true) }
            h > top -> parts += part("body", 0, top, w, h - top)
        }
        return parts
    }

    /** One piece of a zone at v133: its thing's id, its form, its gesture. */
    private data class Piece(val id: String, val form: String, val gesture: String?)

    private fun pieces(stored: String?): List<Piece> {
        if (stored.isNullOrBlank()) return emptyList()
        val array = JSONArray(stored)
        return (0 until array.length()).map { array.getJSONObject(it) }.map {
            Piece(it.getString("id"), it.optString("form", "icon"), it.optString("gesture").takeIf { g -> g.isNotEmpty() && !it.isNull("gesture") })
        }
    }

    /**
     * A piece in icons, as its strip or its icons drew it: its icon, which plays its gesture when
     * it acts; its pair, its value under its icon in one cell for a variable and a readout, its
     * icon alone without a second cell. Its cells along [vertical]. Laid at 0, 0.
     */
    private fun iconPiece(piece: Piece, thing: Thing, vertical: Boolean): JSONObject = when {
        piece.form == "acts" && piece.gesture != null -> part("icon", 0, 0, 1, 1) { put("gesture", piece.gesture); put("thing", piece.id) }
        piece.form == "pair" && thing.stacked -> part("icon", 0, 0, 1, 1) { put("below", "value"); put("thing", piece.id) }
        piece.form == "pair" && thing.second -> part("pair", 0, 0, if (vertical) 1 else 2, if (vertical) 2 else 1) {
            piece.gesture?.let { put("gesture", it) }; put("thing", piece.id)
        }
        else -> part("icon", 0, 0, 1, 1) { put("thing", piece.id) }
    }

    /**
     * A piece in text, as its own tile drew it inside a zone's tile [zoneWidth] wide: with its
     * summary, a line (4 wide: its header and its summary side by side) or a condensed tile (2
     * wide: one under the other); without, a minimal tile, its header. A thing without a summary
     * there keeps its header, and in a condensed tile its body under it. Its parts laid from 0, 0.
     */
    private fun textPiece(piece: Piece, thing: Thing, zoneWidth: Int): List<JSONObject> {
        fun p(kind: String, x: Int, y: Int, w: Int, h: Int) = part(kind, x, y, w, h) { put("thing", piece.id) }
        if (piece.form == "icon") return listOf(p("header", 0, 0, 2, 1))
        return if (zoneWidth >= 4) {
            if (thing.summary == Summary.NONE) listOf(p("header", 0, 0, 4, 1)) else listOf(p("header", 0, 0, 2, 1), p("summary", 2, 0, 2, 1))
        } else when {
            thing.summary == Summary.ALWAYS -> listOf(p("header", 0, 0, 2, 1), p("summary", 0, 1, 2, 1))
            thing.body -> listOf(p("header", 0, 0, 2, 1), p("body", 0, 1, 2, 1))
            else -> listOf(p("header", 0, 0, 2, 2))
        }
    }

    /** A group of parts moved as one: their box's width and height, and the parts at their offsets in it. */
    private class Block(val parts: List<JSONObject>) {
        val width = parts.maxOf { it.getInt("x") + it.getInt("width") }
        val height = parts.maxOf { it.getInt("y") + it.getInt("height") }
        fun at(x: Int, y: Int): List<JSONObject> = parts.map { JSONObject(it.toString()).put("x", it.getInt("x") + x).put("y", it.getInt("y") + y) }
    }

    /**
     * [blocks] packed on [width] columns from row [fromRow], each at the first free place along
     * its row then the next ones, around [taken]; those that do not hold in [rows] (null: no
     * limit), and all after the first that does not, laid outside the frame, under it from row
     * [outsideFrom] on their own rows.
     */
    private fun pack(blocks: List<Block>, width: Int, fromRow: Int, rows: Int?, taken: List<IntArray>, outsideFrom: Int): List<JSONObject> {
        val placed = mutableListOf<IntArray>()
        placed += taken
        fun free(x: Int, y: Int, w: Int, h: Int) = placed.none { x < it[0] + it[2] && it[0] < x + w && y < it[1] + it[3] && it[1] < y + h }
        val out = mutableListOf<JSONObject>()
        var row = fromRow
        var column = 0
        var cut = false
        var outsideRow = outsideFrom
        for (block in blocks) {
            if (!cut) {
                var at: IntArray? = null
                while (at == null) {
                    if (column + block.width > width) { row++; column = 0; continue }
                    if (rows != null && row + block.height > rows) break
                    if (free(column, row, block.width, block.height)) at = intArrayOf(column, row, block.width, block.height) else column++
                }
                if (at != null) {
                    placed += at
                    out += block.at(at[0], at[1])
                    continue
                }
                cut = true
            }
            out += block.at(0, outsideRow)
            outsideRow += block.height
        }
        return out
    }

    /**
     * A zone's parts, from its v133 size [former], its [tilePieces] and whether it drew them in
     * [icons], each thing found in [things] by id ([UNKNOWN] for one no longer there):
     *
     * - in icons (`icon`, `icons_1x3`, `icons_4x1`…): its icon on the first cell, then each piece
     *   along the strip in its order, as many as held, the rest outside;
     * - with text: its header on its first row (on the first two cells when its pieces in icons
     *   start beside it, 4 wide), across the whole tile when it has no piece and two rows or more;
     *   its pieces on the rows under it, in their order, packed, what does not hold outside.
     */
    fun zoneParts(former: String, tilePieces: String?, icons: Boolean, things: (String) -> Thing): JSONArray {
        val listed = pieces(tilePieces)
        val (w, h) = cells(size(former))
        val outsideFrom = h ?: 0
        if (former == "icon" || former.startsWith("icons_")) {
            val vertical = h!! > 1
            val length = if (vertical) h else w
            val parts = mutableListOf(part("icon", 0, 0, 1, 1))
            var at = 1
            var cut = false
            var outsideRow = outsideFrom.coerceAtLeast(1)
            listed.forEach { piece ->
                val laid = iconPiece(piece, things(piece.id), vertical)
                val cells = if (vertical) laid.getInt("height") else laid.getInt("width")
                if (!cut && at + cells <= length) {
                    parts += JSONObject(laid.toString()).put("x", if (vertical) 0 else at).put("y", if (vertical) at else 0)
                    at += cells
                } else {
                    cut = true
                    // Outside, under the frame: a column's pieces laid flat on their own rows
                    parts += JSONObject(laid.toString()).put("x", 0).put("y", outsideRow)
                        .apply { if (vertical && laid.getString("part") == "pair") { put("width", 2); put("height", 1) } }
                    outsideRow += 1
                }
            }
            return JSONArray(parts)
        }
        if (listed.isEmpty()) return JSONArray().put(part("header", 0, 0, w, if (h != null && h >= 2) h else 1))
        val beside = icons && w == 4
        val header = part("header", 0, 0, if (beside) 2 else w, 1)
        val rows = h
        val blocks = listed.map { piece ->
            val thing = things(piece.id)
            if (icons) Block(listOf(iconPiece(piece, thing, vertical = false))) else Block(textPiece(piece, thing, w))
        }
        val taken = listOf(intArrayOf(0, 0, if (beside) 2 else w, 1))
        val laid = pack(blocks, w, if (beside) 0 else 1, rows, taken, outsideFrom)
        return JSONArray(listOf(header) + laid)
    }

    /** A thing's row or copy (column -> value) at v134, [thing] what it can show. One already at v134 is left as it is. */
    fun thingRow(row: JSONObject, thing: Thing): JSONObject {
        if (row.has(PARTS) || !row.has(SIZE)) return row
        val former = row.getString(SIZE)
        row.put(PARTS, thingParts(former, thing).toString())
        row.put(SIZE, size(former))
        return row
    }

    /** A tool's config (its JSON) at v134; null when it is already there or holds no size. */
    fun toolConfig(tooltype: String, json: String): String? {
        val config = JSONObject(json)
        if (config.has(PARTS) || !config.has(SIZE)) return null
        val former = config.getString(SIZE)
        config.put(PARTS, thingParts(former, tool(tooltype)))
        config.put(SIZE, size(former))
        return config.toString()
    }

    /** A tool's row or copy at v134: its config's. */
    fun toolRow(row: JSONObject): JSONObject {
        val json = row.optString("config_json").takeIf { it.isNotEmpty() && !row.isNull("config_json") } ?: return row
        toolConfig(row.optString("tooltype"), json)?.let { row.put("config_json", it) }
        return row
    }

    /** A zone's row or copy at v134, [things] what each of its pieces can show. One already at v134 is left as it is. */
    fun zoneRow(row: JSONObject, things: (String) -> Thing): JSONObject {
        if (row.has(PARTS) || !row.has(SIZE)) return row
        val former = row.getString(SIZE)
        val pieces = if (row.isNull(PIECES)) null else row.optString(PIECES).takeIf { it.isNotEmpty() }
        row.put(PARTS, zoneParts(former, pieces, row.optBoolean(PIECES_ICONS, false), things).toString())
        row.put(SIZE, size(former))
        row.remove(PIECES)
        row.remove(PIECES_ICONS)
        return row
    }

    /** Rewrites the backup document's tiles in place: its things' and its zones'. */
    fun backup(data: JSONObject) {
        fun rows(key: String) = data.optJSONArray(key).let { array -> (0 until (array?.length() ?: 0)).map { array!!.getJSONObject(it) } }
        val things = mutableMapOf<String, Thing>()
        rows("tool_instances").forEach { things[it.getString("id")] = tool(it.getString("tooltype")); toolRow(it) }
        rows("variables").forEach { val t = variable(it.optString("definition_json", "{}")); things[it.getString("id")] = t; thingRow(it, t) }
        rows("routines").forEach { things[it.getString("id")] = ROUTINE; thingRow(it, ROUTINE) }
        rows("tasks").forEach { things[it.getString("id")] = TASK; thingRow(it, TASK) }
        rows("readouts").forEach { things[it.getString("id")] = READOUT; thingRow(it, READOUT) }
        rows("zones").forEach { zoneRow(it) { id -> things[id] ?: UNKNOWN } }
    }
}
