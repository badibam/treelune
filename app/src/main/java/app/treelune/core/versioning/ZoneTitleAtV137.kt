package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject

/**
 * Brings a zone's tile laid at v136 to its v137 form (docs/design/tile-settings.md, « La tuile
 * d'une zone »): its own icon and name, two blocks at v136, become one title over the box that
 * held them, its icon and its name side by side, or the one over the other where the name stood
 * under the icon, the icon or the name alone where it had only one; its description is no longer
 * on its tile. Its pieces stay as they are. A zone laid at v136 by the v137 code (a title already)
 * is left as it is.
 *
 * Shared by the database migration, the backup import and the history's copies.
 */
object ZoneTitleAtV137 {

    const val PARTS = "tile_parts"

    /** A zone's blocks [partsJson] at v137; null when they hold no icon, name or description of their own. */
    fun zoneParts(partsJson: String): String? {
        val all = JSONArray(partsJson).let { array -> (0 until array.length()).map { array.getJSONObject(it) } }
        val own = all.filter { it.optString("part") in setOf("icon", "name", "description") }
        if (own.isEmpty()) return null
        val titled = own.filter { it.optString("part") != "description" }
        val out = all.filter { it !in own }.toMutableList()
        if (titled.isNotEmpty()) {
            val x = titled.minOf { it.getInt("x") }
            val y = titled.minOf { it.getInt("y") }
            val w = titled.maxOf { it.getInt("x") + it.getInt("width") } - x
            val h = titled.maxOf { it.getInt("y") + it.getInt("height") } - y
            val icon = titled.firstOrNull { it.optString("part") == "icon" }
            val name = titled.firstOrNull { it.optString("part") == "name" }
            val layout = when {
                icon != null && name != null -> if (name.getInt("y") >= icon.getInt("y") + icon.getInt("height")) "icon_name_under" else "icon_name_beside"
                icon != null -> "icon"
                else -> "name"
            }
            val title = JSONObject().put("part", "title").put("x", x).put("y", y).put("width", w).put("height", h).put("layout", layout)
            // A piece the title's box covers goes under every block, on rows of its own
            fun overlaps(a: JSONObject, b: JSONObject) = a.getInt("x") < b.getInt("x") + b.getInt("width") && b.getInt("x") < a.getInt("x") + a.getInt("width") &&
                a.getInt("y") < b.getInt("y") + b.getInt("height") && b.getInt("y") < a.getInt("y") + a.getInt("height")
            val covered = out.filter { overlaps(it, title) }
            out.removeAll(covered)
            out.add(0, title)
            var row = out.maxOf { it.getInt("y") + it.getInt("height") }
            covered.forEach { piece -> out += JSONObject(piece.toString()).put("x", 0).put("y", row); row += piece.getInt("height") }
        }
        return JSONArray(out).toString()
    }

    /** A zone's row or copy at v137. */
    fun zoneRow(row: JSONObject): JSONObject {
        val stored = if (row.isNull(PARTS)) return row else row.optString(PARTS).takeIf { it.startsWith("[") } ?: return row
        zoneParts(stored)?.let { row.put(PARTS, it) }
        return row
    }

    /** Rewrites the backup document's zones in place. */
    fun backup(data: JSONObject) {
        val zones = data.optJSONArray("zones") ?: return
        for (i in 0 until zones.length()) zoneRow(zones.getJSONObject(i))
    }
}
