package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject

/**
 * Brings a readout's tile to its v137 form (docs/design/tile-settings.md): its whole sentence is
 * its body, its summary its core. A readout's tile, or its piece on its zone's tile, that showed
 * its summary without its name in sight showed its whole sentence until v136: it now shows its
 * body, so that nothing changes on screen.
 *
 * Shared by the database migration, the backup import and the history's copies.
 */
object ReadoutBodyAtV137 {

    const val SHOW = "tile_show"
    const val PARTS = "tile_parts"

    /** [show] (a `tile_show`) at v137: its summary become its body where its name is not in sight; null when it does not change. */
    fun show(show: JSONObject): JSONObject? {
        val named = show.optString("with") == "name" || show.optString("icon") == "name_under"
        if (named) return null
        val content = show.optString("content", "summary_body")
        val next = when (content) {
            "summary" -> "body"
            "summary_body" -> "body"
            else -> return null
        }
        return JSONObject(show.toString()).put("content", next)
    }

    /** A readout's row or copy at v137, its `tile_show` as text. */
    fun readoutRow(row: JSONObject): JSONObject {
        val stored = if (row.isNull(SHOW)) return row else row.optString(SHOW).takeIf { it.startsWith("{") } ?: return row
        show(JSONObject(stored))?.let { row.put(SHOW, it.toString()) }
        return row
    }

    /** A zone's blocks [partsJson] at v137, the pieces of [readouts] (by id) brought; null when none changes. */
    fun zoneParts(partsJson: String, readouts: Set<String>): String? {
        val parts = JSONArray(partsJson)
        var changed = false
        for (i in 0 until parts.length()) {
            val part = parts.getJSONObject(i)
            if (part.optString("part") != "piece" || part.optString("thing") !in readouts) continue
            val show = part.optJSONObject("show") ?: continue
            show(show)?.let { part.put("show", it); changed = true }
        }
        return if (changed) parts.toString() else null
    }

    /** A zone's row or copy at v137. */
    fun zoneRow(row: JSONObject, readouts: Set<String>): JSONObject {
        val stored = if (row.isNull(PARTS)) return row else row.optString(PARTS).takeIf { it.startsWith("[") } ?: return row
        zoneParts(stored, readouts)?.let { row.put(PARTS, it) }
        return row
    }

    /** Rewrites the backup document's readouts and zones in place. */
    fun backup(data: JSONObject) {
        fun rows(key: String) = data.optJSONArray(key).let { array -> (0 until (array?.length() ?: 0)).map { array!!.getJSONObject(it) } }
        val readouts = rows("readouts").map { it.getString("id") }.toSet()
        rows("readouts").forEach { readoutRow(it) }
        rows("zones").forEach { zoneRow(it, readouts) }
    }
}
