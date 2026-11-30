package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject

/**
 * Brings the Paths to their v130 form (docs/design/path-flow.md):
 * - a Path's config without `back_label` on its states, a button that is no more;
 * - a run closed keeps the config it was judged with: its root's state takes the Path's current
 *   one (`grammar`: its kinds, its root's kind, its link types), and each of its stages is marked
 *   (`frozen`);
 * - the rows of a Path's view `stages` say their run's status (`data.run_status`: prepared,
 *   running, awaiting, done) in place of whether it is closed (`data.closed`): a stored selection
 *   of that view that filters, orders, keeps or reduces by it reads the status. Closed is `in
 *   ["done"]`, not closed `in ["running", "awaiting"]`, a run prepared being new.
 *
 * Frozen: the names are the ones of v130. Shared by the database migration, the backup import and
 * the history's copies.
 */
object PathRunsAtV130 {

    private const val CLOSED = "data.closed"
    private const val STATUS = "data.run_status"
    private val GRAMMAR = listOf("kinds", "root_kind", "link_types")

    /** The JSON columns of each table that hold selections. */
    val COLUMNS = SeriesViewAtV121.COLUMNS

    // ------------------------------------------------------------------ selections

    /** One filter on whether the run is closed, in place, reading its status; whether it changed. */
    private fun filter(filter: JSONObject): Boolean {
        val left = filter.optJSONObject("left") ?: return false
        if (left.optString("field") != CLOSED) return false
        left.put("field", STATUS)
        val right = filter.optJSONObject("right")
        // Present or absent: every row has a status, as every row said whether it was closed
        if (right?.has("constant") == true) {
            val closed = right.opt("constant").toString() == "true"
            filter.put("op", "in")
            filter.put("right", JSONObject().put("constant", JSONArray(if (closed) listOf("done") else listOf("running", "awaiting"))))
        }
        return true
    }

    /** [selection] of a view `stages`, in place; whether it changed. */
    private fun selection(selection: JSONObject): Boolean {
        if (selection.optString("view") != "stages") return false
        var changed = false
        selection.optJSONArray("filters")?.let { filters ->
            for (i in 0 until filters.length()) filters.optJSONObject(i)?.let { changed = filter(it) || changed }
        }
        selection.optJSONArray("sort")?.let { sort ->
            for (i in 0 until sort.length()) sort.optJSONObject(i)?.takeIf { it.optString("field") == CLOSED }?.let { it.put("field", STATUS); changed = true }
        }
        selection.optJSONArray("fields")?.let { fields ->
            for (i in 0 until fields.length()) if (fields.optString(i) == CLOSED) { fields.put(i, STATUS); changed = true }
        }
        return changed
    }

    /** [json] walked whole, in place: each selection of a view `stages`, and what reduces it. Whether anything changed. */
    private fun walk(json: Any?): Boolean {
        var changed = false
        when (json) {
            is JSONObject -> {
                if (json.optString("view") == "stages") changed = selection(json) || changed
                if (json.optJSONObject("selection")?.optString("view") == "stages") {
                    if (json.optString("field") == CLOSED) { json.put("field", STATUS); changed = true }
                    json.optJSONObject("group")?.takeIf { it.optString("field") == CLOSED }?.let { it.put("field", STATUS); changed = true }
                }
                for (name in json.keys().asSequence().toList()) changed = walk(json.opt(name)) || changed
            }
            is JSONArray -> for (i in 0 until json.length()) changed = walk(json.opt(i)) || changed
        }
        return changed
    }

    /** A JSON that may hold selections, null when nothing changed. */
    fun json(json: String): String? {
        val value: Any = if (json.trimStart().startsWith("[")) JSONArray(json) else JSONObject(json)
        return if (walk(value)) value.toString() else null
    }

    // ------------------------------------------------------------------ the Paths

    private fun objects(array: JSONArray?): List<JSONObject> = (0 until (array?.length() ?: 0)).mapNotNull { array!!.optJSONObject(it) }

    /** A tool's config: its selections, and a Path's without `back_label`; null when nothing changed. */
    fun config(tooltype: String, json: String): String? {
        val config = JSONObject(json)
        var changed = walk(config)
        if (tooltype == "path") objects(config.optJSONArray("kinds")).flatMap { objects(it.optJSONArray("states")) }.forEach { state ->
            if (state.has("back_label")) { state.remove("back_label"); changed = true }
        }
        return if (changed) config.toString() else null
    }

    /** What a closed run keeps of its Path's [config]. */
    private fun grammar(config: String): JSONObject {
        val whole = JSONObject(config)
        return JSONObject().apply { GRAMMAR.forEach { key -> whole.opt(key)?.let { put(key, it) } } }
    }

    /**
     * The states of a Path's entries ([states], by id) that change: those of its closed runs, the
     * root's with the grammar of [config], each marked.
     */
    fun states(config: String, states: Map<String, String>): Map<String, String> {
        val read = states.mapValues { JSONObject(it.value) }
        fun parent(id: String) = read[id]?.optString("parent")?.takeIf { it.isNotEmpty() && it in read }
        fun root(id: String): String {
            var current = id
            val seen = mutableSetOf(id)
            while (true) current = parent(current)?.takeIf { seen.add(it) } ?: return current
        }
        val closed = read.keys.filter { id -> objects(read.getValue(id).optJSONArray("moves")).any { it.optString("state") == "end" } && parent(id) == null }.toSet()
        return read.keys.filter { root(it) in closed }.associateWith { id ->
            read.getValue(id).apply {
                put("frozen", true)
                if (id in closed) put("grammar", grammar(config))
            }.toString()
        }
    }

    /** A row (column -> value) of [table] at v130, but a Path's entries, which need their siblings ([states]). */
    fun row(table: String, row: JSONObject): JSONObject {
        COLUMNS[table]?.forEach { column ->
            val json = row.optString(column).takeIf { it.isNotEmpty() && !row.isNull(column) } ?: return@forEach
            val changed = if (table == "tool_instances") config(row.optString("tooltype"), json) else json(json)
            changed?.let { row.put(column, it) }
        }
        return row
    }

    /** Rewrites the backup document's tables in place. */
    fun backup(data: JSONObject) {
        COLUMNS.keys.forEach { table -> objects(data.optJSONArray(table)).forEach { row(table, it) } }
        val entries = objects(data.optJSONArray("tool_data"))
        objects(data.optJSONArray("tool_instances")).filter { it.optString("tooltype") == "path" }.forEach { path ->
            val own = entries.filter { it.optString("tool_instance_id") == path.getString("id") && !it.isNull("state") }
            val changed = states(path.getString("config_json"), own.associate { it.getString("id") to it.getString("state") })
            own.forEach { row -> changed[row.getString("id")]?.let { row.put("state", it) } }
        }
    }
}
