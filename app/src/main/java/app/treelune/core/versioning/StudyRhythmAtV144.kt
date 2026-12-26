package app.treelune.core.versioning

import org.json.JSONObject

/**
 * Says of each Study tool that its rhythm is the automatic one, the only one there was.
 *
 * Frozen: the names are the ones of v144. Shared by the database migration, the backup's import and
 * the history's copies.
 */
object StudyRhythmAtV144 {

    const val TOOLTYPE = "study"

    /** The config [json] of a Study tool; null when nothing changed. */
    fun config(json: String): String? {
        val config = JSONObject(json)
        return if (config.has("rhythm")) null else config.put("rhythm", "automatic").toString()
    }

    /** A row (column → value) of the table `tool_instances`. */
    fun row(row: JSONObject): JSONObject = row.apply {
        if (optString("tooltype") == TOOLTYPE && !isNull("config_json")) config(getString("config_json"))?.let { put("config_json", it) }
    }

    /** Rewrites the backup document's tools in place. */
    fun backup(data: JSONObject) {
        val tools = data.optJSONArray("tool_instances") ?: return
        (0 until tools.length()).mapNotNull { tools.optJSONObject(it) }.forEach { row(it) }
    }
}
