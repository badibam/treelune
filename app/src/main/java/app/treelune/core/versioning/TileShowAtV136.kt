package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject

/**
 * Brings the tiles to their v136 form (docs/design/tile-settings.md, « La migration 136 »): a
 * thing's tile is no longer laid by hand, it is set by four choices the app lays. A thing's
 * `tile_parts` becomes `tile_show`, read from what its parts showed in its frame; its size one a
 * thing takes (3 wide becomes 2, 1 wide 2 rows high at most). A zone keeps `tile_parts`: its
 * header, its icon and its name become its title, the parts of each of its things one piece, the
 * box that held them, set by what they showed.
 *
 * A variable, a routine, a Task and a readout keep them in columns, a tool in its config.
 *
 * Shared by the database migration, the backup import and the history's copies.
 */
object TileShowAtV136 {

    const val SIZE = "tile_size"
    const val PARTS = "tile_parts"
    const val SHOW = "tile_show"

    /** The tables that keep a thing's tile in columns (a zone's apart). */
    val THING_TABLES = listOf("variables", "routines", "tasks", "readouts")

    /** The tool types whose second cell said what their short value says (what waits, counted): their pair becomes their value beside the icon. */
    private val VALUE_SECOND_TOOLS = setOf("messages", "flashcards")

    /** A thing whose pair showed its value: a variable, a readout, and the tools of [VALUE_SECOND_TOOLS]. */
    fun valueSecond(table: String, tooltype: String? = null): Boolean =
        table == "variables" || table == "readouts" || table == "tool_instances" && tooltype in VALUE_SECOND_TOOLS

    /** The size a thing's tile [stored] becomes: 3 wide becomes 2, 1 wide 2 rows high at most, the others as they are. */
    fun thingSize(stored: String): String {
        val (w, h) = stored.split("x").let { it[0].toInt() to it[1].toIntOrNull() }
        return when {
            w == 3 -> "2x${h ?: 1}"
            w == 1 && (h == null || h > 2) -> "1x2"
            else -> stored
        }
    }

    private fun parts(json: Any?): List<JSONObject> {
        val array = when (json) {
            null, JSONObject.NULL -> return emptyList()
            is JSONArray -> json
            else -> json.toString().takeIf { it.isNotBlank() }?.let { JSONArray(it) } ?: return emptyList()
        }
        return (0 until array.length()).map { array.getJSONObject(it) }
    }

    /** Whether [part] stands in the frame of the size [stored] (`<w>x<h>`, `4xcontent`). */
    private fun inFrame(part: JSONObject, stored: String): Boolean {
        val (w, h) = stored.split("x").let { it[0].toInt() to it[1].toIntOrNull() }
        return part.getInt("x") + part.getInt("width") <= w && (h == null || part.getInt("y") + part.getInt("height") <= h)
    }

    /**
     * The choices that show what [shown] (parts of a thing in its frame) showed: a pair, the icon
     * and its second cell, beside it in a row, under it in a column, the value beside it for a
     * thing whose second cell was its value ([valueSecond]); a header, the icon and its name, under
     * it when stacked; an icon, with what it had under it; a name alone, without an icon; the
     * summary and the body, the content.
     */
    fun show(shown: List<JSONObject>, valueSecond: Boolean): JSONObject {
        fun first(kind: String) = shown.firstOrNull { it.optString("part") == kind }
        val pair = first("pair")
        val header = first("header")
        val icon = first("icon")
        val name = first("name")
        val show = JSONObject()
        when {
            pair != null -> {
                show.put("icon", "alone").put("with", if (valueSecond) "value" else "action")
                    .put("with_place", if (pair.getInt("height") > pair.getInt("width")) "under" else "beside")
                pair.optString("gesture").takeIf { it.isNotEmpty() && !pair.isNull("gesture") }?.let { if (!valueSecond) show.put("gesture", it) }
            }
            header != null -> show.put("icon", "alone").put("with", "name").put("with_place", if (header.getInt("height") >= 2) "under" else "beside")
            icon != null -> {
                show.put("icon", when (icon.optString("below")) { "name" -> "name_under"; "value" -> "value_under"; else -> "alone" })
                    .put("with", if (name != null) "name" else "none").put("with_place", "beside")
                icon.optString("value").takeIf { it.isNotEmpty() && !icon.isNull("value") }?.let { show.put("value", it) }
            }
            name != null -> show.put("icon", "none").put("with", "name").put("with_place", "beside")
            else -> show.put("icon", "none").put("with", "none").put("with_place", "beside")
        }
        val summary = first("summary") != null
        val body = first("body") != null
        show.put("content", when { summary && body -> "summary_body"; summary -> "summary"; body -> "body"; else -> "none" })
        return show
    }

    /** A thing's tile at v136 from its v135 [size] and [partsJson]: its size and its choices. */
    fun thing(size: String, partsJson: Any?, valueSecond: Boolean): Pair<String, JSONObject> =
        thingSize(size) to show(parts(partsJson).filter { inFrame(it, size) }, valueSecond)

    /**
     * A zone's blocks at v136 from its v135 [partsJson], each thing's being whether its pair showed
     * its value ([valueSecond], by id): its header, on one row its icon on its first cell and its
     * name on the others, stacked (two rows or more) its icon across its first row and its name
     * under it, its icon alone on a single cell; its icon and
     * its name as they were; each thing's parts one piece, the box that held them, set by what they
     * showed in it, and put under the tile, on rows of its own, where that box covers another block.
     */
    fun zone(size: String, partsJson: Any?, valueSecond: (String) -> Boolean): JSONArray {
        val all = parts(partsJson)
        val out = mutableListOf<JSONObject>()
        fun block(kind: String, x: Int, y: Int, w: Int, h: Int) = JSONObject().put("part", kind).put("x", x).put("y", y).put("width", w).put("height", h)
        // The zone's own parts, its header, its icon, its name: one title over the box that held them
        val own = all.filter { !it.has("thing") || it.isNull("thing") }.filter { it.optString("part") in setOf("header", "icon", "name") }
        if (own.isNotEmpty()) {
            val x = own.minOf { it.getInt("x") }
            val y = own.minOf { it.getInt("y") }
            val w = own.maxOf { it.getInt("x") + it.getInt("width") } - x
            val h = own.maxOf { it.getInt("y") + it.getInt("height") } - y
            val header = own.firstOrNull { it.optString("part") == "header" }
            val icon = own.firstOrNull { it.optString("part") == "icon" }
            val name = own.firstOrNull { it.optString("part") == "name" }
            val layout = when {
                header != null -> if (header.getInt("height") >= 2) "icon_name_under" else "icon_name_beside"
                icon != null && name != null -> if (name.getInt("y") >= icon.getInt("y") + icon.getInt("height")) "icon_name_under" else "icon_name_beside"
                icon != null -> "icon"
                else -> "name"
            }
            out += block("title", x, y, w, h).put("layout", layout)
        }
        val byThing = all.filter { it.has("thing") && !it.isNull("thing") }.groupBy { it.getString("thing") }
        val laidOut = mutableListOf<JSONObject>()
        byThing.forEach { (thing, own) ->
            val x = own.minOf { it.getInt("x") }
            val y = own.minOf { it.getInt("y") }
            val w = own.maxOf { it.getInt("x") + it.getInt("width") } - x
            val h = own.maxOf { it.getInt("y") + it.getInt("height") } - y
            val relative = own.map { JSONObject(it.toString()).put("x", it.getInt("x") - x).put("y", it.getInt("y") - y) }
            val piece = block("piece", x, y, w, h).put("thing", thing).put("show", show(relative, valueSecond(thing)))
            fun overlaps(a: JSONObject, b: JSONObject) = a.getInt("x") < b.getInt("x") + b.getInt("width") && b.getInt("x") < a.getInt("x") + a.getInt("width") &&
                a.getInt("y") < b.getInt("y") + b.getInt("height") && b.getInt("y") < a.getInt("y") + a.getInt("height")
            if (out.any { overlaps(it, piece) }) laidOut += piece else out += piece
        }
        // A piece whose box covers another block, under every block, on rows of its own
        var row = (out.maxOfOrNull { it.getInt("y") + it.getInt("height") } ?: 0).coerceAtLeast(size.split("x")[1].toIntOrNull() ?: 0)
        laidOut.forEach { piece ->
            out += JSONObject(piece.toString()).put("x", 0).put("y", row)
            row += piece.getInt("height")
        }
        return JSONArray(out)
    }

    /** A thing's row or copy (column -> value) at v136 from [table]. One already there, or holding no tile, is left as it is. */
    fun thingRow(row: JSONObject, table: String): JSONObject {
        if (row.has(SHOW) || !row.has(SIZE)) return row
        val (size, show) = thing(row.getString(SIZE), if (row.has(PARTS)) row.get(PARTS) else null, valueSecond(table))
        row.put(SIZE, size)
        row.put(SHOW, show.toString())
        row.remove(PARTS)
        return row
    }

    /** A tool's config (its JSON) at v136; null when it is already there or holds no size. */
    fun toolConfig(tooltype: String, json: String): String? {
        val config = JSONObject(json)
        if (config.has(SHOW) || !config.has(SIZE)) return null
        val (size, show) = thing(config.getString(SIZE), if (config.has(PARTS)) config.get(PARTS) else null, valueSecond("tool_instances", tooltype))
        config.put(SIZE, size)
        config.put(SHOW, show)
        config.remove(PARTS)
        return config.toString()
    }

    /** A tool's row or copy at v136: its config's. */
    fun toolRow(row: JSONObject): JSONObject {
        val json = row.optString("config_json").takeIf { it.isNotEmpty() && !row.isNull("config_json") } ?: return row
        toolConfig(row.optString("tooltype"), json)?.let { row.put("config_json", it) }
        return row
    }

    /** A zone's row or copy at v136. One already there (its parts holding neither its own icon, name or header, nor a thing's part) is left as it is. */
    fun zoneRow(row: JSONObject, valueSecond: (String) -> Boolean): JSONObject {
        if (!row.has(PARTS) || !row.has(SIZE)) return row
        val parts = parts(row.get(PARTS))
        if (parts.none { it.optString("part") in setOf("header", "icon", "name") || it.has("thing") && it.optString("part") != "piece" }) return row
        row.put(PARTS, zone(row.getString(SIZE), parts.let { JSONArray(it) }, valueSecond).toString())
        return row
    }

    /** Rewrites the backup document's tiles in place: its things' and its zones'. */
    fun backup(data: JSONObject) {
        fun rows(key: String) = data.optJSONArray(key).let { array -> (0 until (array?.length() ?: 0)).map { array!!.getJSONObject(it) } }
        val values = mutableSetOf<String>()
        rows("tool_instances").forEach { if (valueSecond("tool_instances", it.optString("tooltype"))) values += it.getString("id"); toolRow(it) }
        THING_TABLES.forEach { table -> rows(table).forEach { if (valueSecond(table)) values += it.getString("id"); thingRow(it, table) } }
        rows("zones").forEach { zoneRow(it) { id -> id in values } }
    }
}
