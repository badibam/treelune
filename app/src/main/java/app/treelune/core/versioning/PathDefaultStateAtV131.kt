package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject

/**
 * Brings the Paths' configs to their v131 form (docs/design/path-flow.md): the state a kind's
 * stages are in while no other is active is named by `default_state`. Until then it was the last
 * of its states, when neither noted, recorded nor ruled. The config a run done keeps stays as it
 * is: nothing is computed with it.
 *
 * Frozen: the names are the ones of v131. Shared by the database migration, the backup import and
 * the history's copies.
 */
object PathDefaultStateAtV131 {

    private fun objects(array: JSONArray?): List<JSONObject> = (0 until (array?.length() ?: 0)).mapNotNull { array!!.optJSONObject(it) }

    /** A Path's config, null when nothing changed. */
    fun config(json: String): String? {
        val config = JSONObject(json)
        var changed = false
        objects(config.optJSONArray("kinds")).filter { !it.has("default_state") }.forEach { kind ->
            val last = objects(kind.optJSONArray("states")).lastOrNull() ?: return@forEach
            if (last.optBoolean("manual") || last.optBoolean("record") || last.optJSONObject("when") != null || last.optString("key").isEmpty()) return@forEach
            kind.put("default_state", last.getString("key"))
            changed = true
        }
        return if (changed) config.toString() else null
    }

    /** A row (column -> value) of tool_instances at v131. */
    fun row(row: JSONObject): JSONObject {
        if (row.optString("tooltype") == "path") config(row.getString("config_json"))?.let { row.put("config_json", it) }
        return row
    }

    /** Rewrites the backup document's tools in place. */
    fun backup(data: JSONObject) = objects(data.optJSONArray("tool_instances")).forEach { row(it) }
}
