package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject

/**
 * Brings the tiles to their v140 form: what a thing's tile shows is ticked — its items (`show`),
 * its buttons (`buttons`) — where it was four choices (`icon`, `with`, `with_place`, `content`)
 * and one gesture. A thing's `tile_show` and the `show` of each piece of a zone's `tile_parts`.
 *
 * What is ticked is what the tile drew at its size by the v139 rule ([drawn]), not all that its
 * choices asked for: v140 lays more on the same cells, and what was never seen would appear. A
 * summary held its own buttons until v139: each becomes a button ([Thing.inSummary]), the second
 * of a Tracking or a routine only where the summary had three cells or more, so that no name
 * shrinks for it.
 *
 * Frozen: the names and the rule are those of v139. Shared by the database migration, the
 * history's copies and the backup's.
 */
object TileShowAtV140 {

    const val SHOW = "tile_show"
    const val SIZE = "tile_size"
    const val PARTS = "tile_parts"

    /** The tables that keep a thing's tile in columns (a zone's and a tool's apart). */
    val THING_TABLES = listOf("variables", "routines", "tasks", "readouts")

    /**
     * What a thing's tile could show at v139: whether it had a summary, and its body kept before
     * it; its short value; the gesture its second cell played by default ([button], null for a
     * value or nothing there: [second]); the buttons its summary drew, and whether its body drew
     * them too.
     */
    class Thing(val summary: Boolean = true, val bodyFirst: Boolean = false, val value: Boolean = false, val second: Boolean = false, val button: String? = null,
                val inSummary: List<String> = emptyList(), val inBody: Boolean = false)

    fun tool(tooltype: String): Thing = when (tooltype) {
        "list" -> Thing(value = true, second = true, button = "add", inSummary = listOf("add"))
        "notes", "journal", "structured" -> Thing(second = true, button = "add", inSummary = listOf("add"))
        "agenda" -> Thing(second = true, button = "add")
        "questionnaire" -> Thing(value = true, second = true, button = "fill")
        "statistics" -> Thing(second = true, button = "draw")
        "sequence" -> Thing(second = true, button = "start", inSummary = listOf("start"))
        "tracking" -> Thing(value = true, second = true, button = "free_entry", inSummary = listOf("repeat_last", "edit_last"))
        "messages", "study" -> Thing(value = true, second = true)
        "chart", "path" -> Thing(bodyFirst = true)
        "schema" -> Thing(summary = false)
        else -> Thing()
    }

    val TASK = Thing(second = true, button = "start", inSummary = listOf("start"), inBody = true)
    val VALUED = Thing(value = true, second = true)

    /** A routine's, its buttons as its [usage] made them: run it or open its conversation, the first what its schedule does. */
    fun routine(usage: String?): Thing = Thing(second = true, button = "start", inBody = true, inSummary = when (usage) {
        "alone", "conversation" -> listOf("start")
        "conversation_or_alone" -> listOf("start", "run")
        else -> listOf("start", "chat")
    })

    /** The thing a [row] of [table] is. */
    fun thing(table: String, row: JSONObject): Thing = when (table) {
        "tool_instances" -> tool(row.optString("tooltype"))
        "routines" -> routine(row.optString("usage"))
        "tasks" -> TASK
        else -> VALUED
    }

    /** What a tile drew at v139: its icon, what stood with it, whether they stood one under the other, and its content; [room], the cells its summary was wide. */
    private class Drawn(val icon: Boolean, val name: Boolean, val value: Boolean, val button: String?, val under: Boolean, val summary: Boolean, val body: Boolean, val room: Int)

    /** The v139 rule, on a tile [w] cells wide and [h] rows high (null: as its content); [piece], in a zone's tile. */
    private fun drawn(show: JSONObject, w: Int, h: Int?, thing: Thing, piece: Boolean): Drawn {
        if (!piece && w == 1) {
            val pair = (h ?: 1) >= 2 && thing.second
            return Drawn(true, false, pair && thing.button == null, thing.button.takeIf { pair }, pair, false, false, 0)
        }
        val icon = show.optString("icon", "alone")
        val iconShown = icon != "none"
        val asked = show.optString("with", "name")
        val with = when (asked) {
            "value" -> if (thing.value) "value" else "none"
            "action" -> if (iconShown && thing.second && (thing.button != null || !thing.value)) "action" else "none"
            else -> asked
        }
        val content = show.optString("content", "summary_body")
        val summary = content.startsWith("summary") && thing.summary
        val body = content.endsWith("body")
        val under = show.optString("with_place", "beside") == "under"
        val column = iconShown && with != "none" && (under || w < 2) && (h == null || h >= 2)
        val inRow = iconShown && with != "none" && !column && w >= 2
        val head = iconShown || with != "none"
        // Alone, or one cell wide on one row: what was under the icon
        val beneath = if (iconShown && !column && !inRow) icon else "alone"

        var summaryDrawn = false
        var bodyDrawn = false
        var room = 0
        fun contentOn(width: Int, rows: Int?) {
            if (rows != null && rows <= 0) return
            val one = rows == 1 && summary && body
            summaryDrawn = summary && !(one && thing.bodyFirst)
            bodyDrawn = body && !(one && !thing.bodyFirst)
            if (summaryDrawn) room = width
        }
        val natural = when { !head -> 0; !iconShown || inRow -> 2; else -> 1 }.coerceAtMost(w)
        when {
            column && w - 1 >= 2 && (summary || body) -> contentOn(w - 1, h)
            column -> contentOn(w, h?.minus(2))
            !head -> contentOn(w, h)
            summary && w - natural >= 2 -> { summaryDrawn = true; room = w - natural; bodyDrawn = body && (h == null || h > 1) }
            else -> contentOn(w, h?.minus(1))
        }
        val beside = if (column || inRow || !iconShown) with else "none"
        return Drawn(iconShown, beside == "name" || beneath == "name_under", beside == "value" || beneath == "value_under" && thing.value,
            if (beside == "action") show.optString("gesture").takeIf { it.isNotEmpty() && !show.isNull("gesture") } ?: thing.button else null,
            column || beneath == "name_under" || beneath == "value_under", summaryDrawn, bodyDrawn, room)
    }

    /** Whether [show] is a v139 one: four choices, not a list of items. */
    private fun former(show: JSONObject): Boolean = show.opt("show") !is JSONArray

    /** What a tile of [size] (`<w>x<h>`, `4xcontent`) set by [show] draws, ticked; null when it is at v140 already. */
    fun show(show: JSONObject, size: String, thing: Thing, piece: Boolean = false): JSONObject? {
        if (!former(show)) return null
        val (w, h) = size.split("x").let { it[0].toInt() to it[1].toIntOrNull() }
        val drawn = drawn(show, w, h, thing, piece)
        val items = listOfNotNull("icon".takeIf { drawn.icon }, "name".takeIf { drawn.name }, "value".takeIf { drawn.value }, "summary".takeIf { drawn.summary }, "body".takeIf { drawn.body })
        // One cell wide, or a body alone on a row two cells wide, no cell is left for a button
        val held = when {
            drawn.summary -> thing.inSummary.take(if (drawn.room >= 3) 2 else if (drawn.room == 2) 1 else 0)
            drawn.body && thing.inBody -> thing.inSummary.take(if (w == 4) 2 else if (w == 3 || w == 2 && h != 1) 1 else 0)
            else -> emptyList()
        }
        val buttons = (listOfNotNull(drawn.button) + held).distinct()
        return JSONObject()
            // A tile that drew nothing (all its choices « none ») shows its icon: v140 asks for one thing at least
            .put("show", JSONArray(if (items.isEmpty() && buttons.isEmpty()) listOf("icon") else items))
            .put("buttons", JSONArray(buttons))
            .put("arrange", if (drawn.under) "under" else "beside")
            .apply { show.optString("value").takeIf { drawn.value && it.isNotEmpty() && !show.isNull("value") }?.let { put("value", it) } }
    }

    /** A zone's blocks [partsJson] at v140, each piece set by what it drew in its block; [things], by id. A piece whose thing is gone is read as one that has a summary and a body. Null when none changes. */
    fun zoneParts(partsJson: String, things: Map<String, Thing>): String? {
        val parts = JSONArray(partsJson)
        var changed = false
        for (i in 0 until parts.length()) {
            val part = parts.getJSONObject(i)
            if (part.optString("part") != "piece") continue
            val show = part.optJSONObject("show") ?: continue
            show(show, "${part.getInt("width")}x${part.getInt("height")}", things[part.optString("thing")] ?: Thing(), piece = true)?.let { part.put("show", it); changed = true }
        }
        return if (changed) parts.toString() else null
    }

    /** A tool's config (its JSON) at v140; null when it does not change. */
    fun toolConfig(tooltype: String, json: String): String? {
        val config = JSONObject(json)
        val show = config.optJSONObject(SHOW) ?: return null
        val size = config.optString(SIZE).takeIf { it.isNotEmpty() } ?: return null
        return show(show, size, tool(tooltype))?.let { config.put(SHOW, it).toString() }
    }

    /** A row or copy (column -> value) of a tool at v140: its config's. */
    fun toolRow(row: JSONObject): JSONObject {
        val json = if (row.isNull("config_json")) return row else row.optString("config_json").takeIf { it.isNotEmpty() } ?: return row
        toolConfig(row.optString("tooltype"), json)?.let { row.put("config_json", it) }
        return row
    }

    /** A row or copy of [table], one of [THING_TABLES], at v140. */
    fun thingRow(row: JSONObject, table: String): JSONObject {
        val stored = if (row.isNull(SHOW) || row.isNull(SIZE)) return row else row.optString(SHOW).takeIf { it.startsWith("{") } ?: return row
        show(JSONObject(stored), row.getString(SIZE), thing(table, row))?.let { row.put(SHOW, it.toString()) }
        return row
    }

    /** A zone's row or copy at v140. */
    fun zoneRow(row: JSONObject, things: Map<String, Thing>): JSONObject {
        val stored = if (row.isNull(PARTS)) return row else row.optString(PARTS).takeIf { it.startsWith("[") } ?: return row
        zoneParts(stored, things)?.let { row.put(PARTS, it) }
        return row
    }

    /** Rewrites the backup document's tiles in place: its things' and its zones'. */
    fun backup(data: JSONObject) {
        fun rows(key: String) = data.optJSONArray(key).let { array -> (0 until (array?.length() ?: 0)).map { array!!.getJSONObject(it) } }
        val things = mutableMapOf<String, Thing>()
        (THING_TABLES + "tool_instances").forEach { table -> rows(table).forEach { things[it.getString("id")] = thing(table, it) } }
        rows("tool_instances").forEach { toolRow(it) }
        THING_TABLES.forEach { table -> rows(table).forEach { thingRow(it, table) } }
        rows("zones").forEach { zoneRow(it, things) }
    }
}
