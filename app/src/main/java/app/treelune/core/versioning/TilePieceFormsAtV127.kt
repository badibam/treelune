package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject

/**
 * Brings the pieces of a zone's tile to their v127 form: `{"id", "summary"}` becomes `{"id",
 * "form", "gesture"?}`. With its summary, a piece becomes a `pair`, which holds its gesture when
 * its thing has one; without, an `icon`.
 *
 * Shared by the database migration, the backup import and the history's copies.
 */
object TilePieceFormsAtV127 {

    /** The gesture a tool's pair receives; null for a tool type without gestures. */
    fun gestureOfTool(tooltype: String, configJson: String): String? = when (tooltype) {
        "notes", "journal", "structured", "agenda", "list" -> "add"
        "questionnaire" -> "fill"
        "sequence" -> "start"
        "tracking" -> JSONObject(configJson).let { config ->
            if ((config.optJSONArray("items")?.length() ?: 0) > 0 && config.optString("type") != "boolean") "shortcut_add" else "free_entry"
        }
        else -> null
    }

    /** The gesture of a Task's and a routine's pair. */
    const val START = "start"

    /** A zone's [tilePieces] in their new form, [gestures] giving the gesture of each thing that has one, by id; null for none. */
    fun pieces(tilePieces: String?, gestures: Map<String, String>): String? {
        if (tilePieces.isNullOrBlank()) return tilePieces
        val listed = JSONArray(tilePieces)
        return JSONArray((0 until listed.length()).map { listed.getJSONObject(it) }.map { piece ->
            val id = piece.getString("id")
            if (!piece.optBoolean("summary", false)) JSONObject().put("id", id).put("form", "icon")
            else JSONObject().put("id", id).put("form", "pair").apply { gestures[id]?.let { put("gesture", it) } }
        }).toString()
    }

    /** A zone's row or history copy rewritten in place. */
    fun zone(row: JSONObject, gestures: Map<String, String>): JSONObject = row.apply {
        if (has("tile_pieces") && !isNull("tile_pieces")) put("tile_pieces", pieces(getString("tile_pieces"), gestures) ?: JSONObject.NULL)
    }

    /** Rewrites the backup document's zones in place. */
    fun backup(data: JSONObject) {
        fun rows(key: String) = data.optJSONArray(key).let { array -> (0 until (array?.length() ?: 0)).map { array!!.getJSONObject(it) } }
        val gestures = buildMap {
            rows("tool_instances").forEach { tool -> gestureOfTool(tool.getString("tooltype"), tool.getString("config_json"))?.let { put(tool.getString("id"), it) } }
            (rows("tasks") + rows("routines")).forEach { put(it.getString("id"), START) }
        }
        rows("zones").forEach { zone(it, gestures) }
    }
}
