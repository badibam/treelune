package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject

/**
 * Brings the lists a Task sends an API to their v142 form: one that asks a Study tool's entries for
 * what only its answers have (a period, their date, their rating, the state they left) reads the
 * view `reviews`, under the names it has there. One that asks for nothing of the kind reads the
 * cards, and stays.
 *
 * Frozen: the names are the ones of v142. Shared by the database migration, the backup's import and
 * the history's copies.
 */
object StudyListsAtV142 {

    const val TOOLTYPE = "study"

    /** What an answer has and a card has not, by the path a list may ask it under, and its path in the view. */
    private val ANSWERS = mapOf(
        "timestamp" to "timestamp", "data.rating" to "data.rating",
        "state.stability" to "data.stability", "state.difficulty" to "data.difficulty", "state.due" to "data.due"
    )

    /** What a card has too, and its path in the view once the list reads it. */
    private val SHARED = mapOf("state.last_rating" to "data.rating", "created_at" to "timestamp", "updated_at" to "timestamp")

    private fun objects(array: JSONArray?): List<JSONObject> = (0 until (array?.length() ?: 0)).mapNotNull { array!!.optJSONObject(it) }

    /** The steps [json] of a Task, the Study tools being [tools]; null when nothing changed. */
    fun steps(json: String, tools: Set<String>): String? {
        if (tools.none { it in json }) return null
        val steps = JSONArray(json)
        var changed = false
        objects(steps).filter { it.optString("kind") == "call_api" }.mapNotNull { it.optJSONObject("inputs") }.forEach { inputs ->
            inputs.keys().forEach { name -> inputs.optJSONObject(name)?.optJSONObject("selection")?.let { changed = selection(it, tools) || changed } }
        }
        return if (changed) steps.toString() else null
    }

    /** [selection] in place; whether it changed. */
    private fun selection(selection: JSONObject, tools: Set<String>): Boolean {
        val target = selection.optJSONObject("target") ?: return false
        if (target.optString("kind") != "TOOL_INSTANCE" || target.optString("id") !in tools || selection.optString("view").isNotEmpty()) return false
        val fields = selection.optJSONArray("fields")?.let { array -> (0 until array.length()).map { array.getString(it) } }
        // The objects that name a field: a filter's two sides, a sort's keys
        val named = objects(selection.optJSONArray("filters")).flatMap { listOfNotNull(it.optJSONObject("left"), it.optJSONObject("right")) } + objects(selection.optJSONArray("sort"))
        val asked = fields.orEmpty() + named.map { it.optString("field") }
        if (!selection.has("period") && asked.none { it in ANSWERS }) return false
        fun path(field: String): String = ANSWERS[field] ?: SHARED[field] ?: field
        selection.put("view", "reviews")
        fields?.let { kept -> selection.put("fields", JSONArray(kept.map(::path).distinct())) }
        named.filter { it.has("field") }.forEach { it.put("field", path(it.getString("field"))) }
        return true
    }

    /** A row (column → value) of the table `tasks`. */
    fun row(row: JSONObject, tools: Set<String>): JSONObject = row.apply {
        if (!isNull("steps_json")) steps(getString("steps_json"), tools)?.let { put("steps_json", it) }
    }

    /** Rewrites the backup document's Tasks in place. */
    fun backup(data: JSONObject) {
        val tools = objects(data.optJSONArray("tool_instances")).filter { it.optString("tooltype") == TOOLTYPE }.map { it.getString("id") }.toSet()
        objects(data.optJSONArray("tasks")).forEach { row(it, tools) }
    }
}
