package app.treelune.core.versioning

import org.json.JSONObject
import java.text.Normalizer

/**
 * Gives each shortcut of a Study tool its id, made from its name, by which a reference designates
 * it whatever it is called later.
 *
 * Frozen: the names are the ones of v143. Shared by the database migration, the backup's import and
 * the history's copies.
 */
object StudyShortcutsAtV143 {

    const val TOOLTYPE = "study"

    private fun idOf(name: String): String = "s_" + Normalizer.normalize(name, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "").lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')

    /** The config [json] of a Study tool; null when nothing changed. */
    fun config(json: String): String? {
        val config = JSONObject(json)
        val array = config.optJSONArray("shortcuts") ?: return null
        val shortcuts = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
        val taken = shortcuts.map { it.optString("id") }.filter { it.isNotEmpty() }.toMutableSet()
        val without = shortcuts.filter { it.optString("id").isEmpty() }
        without.forEach { shortcut ->
            val base = idOf(shortcut.optString("name"))
            val id = generateSequence(1) { it + 1 }.map { if (it == 1) base else "${base}_$it" }.first { it !in taken }
            taken += id
            shortcut.put("id", id)
        }
        return if (without.isEmpty()) null else config.toString()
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
