package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject

/**
 * Brings the Flashcards tools to their v139 form, the Study tool (docs/TOOLS.md, « Study »):
 * - the tool type `flashcards` is `study`; its config says its cards are lines of another tool
 *   (`content`: `lines`), its grouping a series of filter tiles (`group_by` → `filter_fields`);
 * - an entry was a review; it is a card, its reviews the journal of its state, their values copied,
 *   never computed again. It keeps the id of the card's first review;
 * - what reads the reviews elsewhere reads the view `reviews`, where a view may be read (a reading,
 *   a chart's layer): `state.stability`, `state.difficulty`, `state.due` under `data`. Where none
 *   may (a message's pointer, a Task's entries), the cards are read: in the order of their
 *   creation, a filter on the rating on the last one's; a filter on what a card no longer has is
 *   left, its reading refusing it by name rather than widened in silence;
 * - a trigger on a review created hears a card changed too, each time;
 * - a Task's step asking a group or a direction asks a shortcut made for it.
 *
 * Frozen: the names are the ones of v139. Shared by the database migration, the backup's and the
 * part's import, and the history's copies, but those of the reviews, which cannot be put together.
 */
object StudyAtV139 {

    const val FORMER = "flashcards"
    const val TYPE = "study"

    /** The paths of a review's values, and theirs in the view `reviews`. */
    private val PATHS = mapOf(
        "state.stability" to "data.stability", "state.difficulty" to "data.difficulty", "state.due" to "data.due",
        "created_at" to "timestamp", "updated_at" to "timestamp"
    )

    /** The JSON columns that may hold selections, beside the tools' configs; a message's is read apart. */
    val COLUMNS = mapOf(
        "tasks" to listOf("steps_json", "triggers_json"),
        "routines" to listOf("triggers_json"),
        "readouts" to listOf("settings_json"),
        "variables" to listOf("definition_json")
    )
    const val MESSAGES = "session_messages"
    const val RICH_CONTENT = "rich_content_json"

    private fun objects(array: JSONArray?): List<JSONObject> = (0 until (array?.length() ?: 0)).mapNotNull { array!!.optJSONObject(it) }

    private fun read(json: String): Any = if (json.trimStart().startsWith("[")) JSONArray(json) else JSONObject(json)

    /** A shortcut a Task's step needs: the group and the direction it asked. */
    data class Asked(val toolId: String, val group: String?, val direction: String?) {
        val name: String get() = listOfNotNull(group, direction).joinToString(" · ")
    }

    /**
     * What is rewritten around the tools of [decks], the ids of the Flashcards tools. [asked]
     * gathers the shortcuts the Tasks' steps need, which their tools' configs then take.
     */
    class Readers(private val decks: Set<String>) {
        val asked = linkedSetOf<Asked>()

        private fun deckOf(selection: JSONObject): String? = selection.optJSONObject("target")
            ?.takeIf { it.optString("kind") == "TOOL_INSTANCE" }?.optString("id")?.takeIf { it in decks }

        /** Each text of [json] that is a path of a review, in place, its path in the view; what the selection's owner reads of it. */
        private fun renamed(json: Any?) {
            when (json) {
                is JSONObject -> json.keys().asSequence().toList().forEach { key ->
                    val child = json.opt(key)
                    if (child is String) PATHS[child]?.let { json.put(key, it) } else renamed(child)
                }
                is JSONArray -> for (i in 0 until json.length()) {
                    val child = json.opt(i)
                    if (child is String) PATHS[child]?.let { json.put(i, it) } else renamed(child)
                }
            }
        }

        /** The filters of [selection] on a review's rating, put on a card's last one. */
        private fun onLastRating(selection: JSONObject) = objects(selection.optJSONArray("filters")).forEach { filter ->
            listOf("left", "right").mapNotNull { filter.optJSONObject(it) }.filter { it.optString("field") == "data.rating" }.forEach { it.put("field", "state.last_rating") }
        }

        /** The selection [selection] its [owner] holds, in place; whether it changed. */
        private fun selection(owner: JSONObject, selection: JSONObject): Boolean {
            if (deckOf(selection) == null || selection.optString("view").isNotEmpty()) return false
            if (owner.has("reduction") || owner.optString("source") == "entries") {
                // The fields kept of a view are all of them
                selection.put("view", "reviews").remove("fields")
                renamed(owner)
            } else {
                objects(selection.optJSONArray("sort")).filter { it.optString("field") == "timestamp" }.forEach { it.put("field", "created_at") }
                onLastRating(selection)
            }
            return true
        }

        private fun trigger(trigger: JSONObject): Boolean {
            val entries = trigger.optJSONObject("entries") ?: return false
            if (trigger.optString("kind") != "entry_written" || deckOf(entries) == null) return false
            val writes = trigger.optJSONArray("writes")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
            if ("created" in writes) {
                trigger.put("writes", JSONArray((writes + "updated").distinct()))
                trigger.put("only_entering", false)
            }
            onLastRating(entries)
            return true
        }

        private fun step(step: JSONObject): Boolean {
            val tool = step.optString("tool_instance_id").takeIf { it in decks } ?: return false
            if (step.optString("kind") != "tool_operation") return false
            val params = step.optJSONObject("params") ?: return false
            if (step.optString("operation") != "due") return false
            fun constant(key: String) = params.optJSONObject(key)?.opt("constant")?.toString()?.takeIf { it.isNotEmpty() && it != "null" }
            val wanted = Asked(tool, constant("group"), constant("direction"))
            if (!params.has("group") && !params.has("direction")) return false
            params.remove("group")
            params.remove("direction")
            if (wanted.group != null || wanted.direction != null) {
                asked += wanted
                params.put("shortcut", JSONObject().put("constant", wanted.name))
            }
            return true
        }

        private fun walk(json: Any?): Boolean {
            var changed = false
            when (json) {
                is JSONObject -> {
                    changed = trigger(json) || step(json)
                    (json.opt("selection") as? JSONObject)?.let { changed = selection(json, it) || changed }
                    json.keys().asSequence().toList().forEach { key -> changed = walk(json.opt(key)) || changed }
                }
                is JSONArray -> for (i in 0 until json.length()) changed = walk(json.opt(i)) || changed
            }
            return changed
        }

        /** A JSON that may hold selections, null when nothing changed. */
        fun json(json: String): String? = if (decks.none { it in json }) null else read(json).let { if (walk(it)) it.toString() else null }

        /** A message's rich content, its pointers' configs each a JSON written as a text; null when nothing changed. */
        fun richContent(json: String): String? {
            if (decks.none { it in json }) return null
            val content = JSONObject(json)
            var changed = false
            objects(content.optJSONArray("segments")).filter { it.optString("enrichment_type") == "POINTER" }.forEach { segment ->
                segment.optString("config").takeIf { it.isNotEmpty() }?.let { json(it) }?.let { segment.put("config", it); changed = true }
            }
            return if (changed) content.toString() else null
        }

        /** An entry's state (a Session's run, a Path's kept config), which may hold readings, also in a JSON written as a text. */
        fun state(json: String): String? {
            if (decks.none { it in json }) return null
            val state = JSONObject(json)
            var changed = walk(state)
            (state.opt("run") as? String)?.let { json(it) }?.let { state.put("run", it); changed = true }
            return if (changed) state.toString() else null
        }

        /** A row (column → value) of [table] at v139, but a Flashcards tool's config and reviews. */
        fun row(table: String, row: JSONObject): JSONObject {
            fun column(name: String, transform: (String) -> String?) {
                if (!row.isNull(name)) row.optString(name).takeIf { it.isNotEmpty() }?.let(transform)?.let { row.put(name, it) }
            }
            COLUMNS[table]?.forEach { column(it, ::json) }
            when (table) {
                MESSAGES -> column(RICH_CONTENT, ::richContent)
                "tool_data" -> column("state", ::state)
                "tool_instances" -> column("config_json", ::json)
            }
            return row
        }
    }

    /** The config of a Flashcards tool, with the shortcuts [asked] of it. */
    fun config(json: String, asked: List<Asked> = emptyList()): String {
        val config = JSONObject(json)
        if (config.has("content")) return json
        config.put("content", "lines")
        val group = config.optString("group_by").takeIf { it.isNotEmpty() && !config.isNull("group_by") }
        config.remove("group_by")
        group?.let { config.put("filter_fields", JSONArray().put(it)) }
        val shortcuts = asked.filter { it.group == null || group != null }.map { wanted ->
            JSONObject().put("name", wanted.name).apply {
                wanted.group?.let { put("values", JSONObject().put(group!!, JSONArray().put(it))) }
                wanted.direction?.let { put("directions", JSONArray().put(it)) }
            }
        }
        if (shortcuts.isNotEmpty()) config.put("shortcuts", JSONArray(shortcuts))
        return config.toString()
    }

    /** A copy of a tool's row the history keeps, a Flashcards tool's among them. */
    fun toolRow(row: JSONObject, readers: Readers): JSONObject {
        if (row.optString("tooltype") != FORMER) return readers.row("tool_instances", row)
        return row.put("tooltype", TYPE).put("config_json", config(row.getString("config_json")))
    }

    private data class Review(val row: JSONObject, val card: Pair<String, String>, val at: Long)

    /**
     * The reviews of one tool ([rows], column → value) put together, one entry a card, its answers
     * in the order of their instant then of their writing, as the tool read them.
     *
     * @throws IllegalStateException on a review that does not read, or if the cards are not found
     *   again as they were: as many answers, and for each card the same first instant, last rating
     *   and due date
     */
    fun entries(rows: List<JSONObject>): List<JSONObject> {
        val reviews = rows.map { row ->
            val id = row.optString("id")
            val data = JSONObject(row.getString("data"))
            val line = data.optJSONObject("source_entry")?.optString("id").orEmpty()
            val direction = data.optString("direction")
            check(line.isNotEmpty() && direction.isNotEmpty() && !row.isNull("timestamp") && !row.isNull("state")) { "the review $id does not read: nothing is migrated" }
            Review(row, line to direction, row.getLong("timestamp"))
        }.sortedWith(compareBy({ it.at }, { it.row.getLong("created_at") }))
        val cards = reviews.groupBy { it.card }
        val entries = cards.map { (_, own) ->
            val first = own.first().row
            val journal = own.map { review ->
                val state = JSONObject(review.row.getString("state"))
                JSONObject().put("at", review.at).put("rating", JSONObject(review.row.getString("data")).getString("rating"))
                    .put("stability", state.getDouble("stability")).put("difficulty", state.getDouble("difficulty"))
                    .put("due", state.getLong("due")).put("fsrs_version", state.getString("fsrs_version"))
            }
            val data = JSONObject(first.getString("data")).apply { remove("rating") }
            JSONObject(first.toString()).put("tooltype", TYPE).put("timestamp", JSONObject.NULL).put("data", data.toString())
                .put("state", JSONObject().put("reviews", JSONArray(journal)).put("last_rating", journal.last().getString("rating")).toString())
                .put("updated_at", own.maxOf { it.row.getLong("updated_at") })
        }
        checkSame(cards, entries)
        return entries
    }

    private fun checkSame(cards: Map<Pair<String, String>, List<Review>>, entries: List<JSONObject>) {
        val journals = entries.associate { entry ->
            val data = JSONObject(entry.getString("data"))
            (data.getJSONObject("source_entry").getString("id") to data.getString("direction")) to objects(JSONObject(entry.getString("state")).getJSONArray("reviews"))
        }
        check(journals.values.sumOf { it.size } == cards.values.sumOf { it.size }) { "answers were lost: nothing is migrated" }
        cards.forEach { (card, own) ->
            val journal = journals[card] ?: error("the card $card was lost: nothing is migrated")
            val last = own.last().row
            check(journal.first().getLong("at") == own.first().at && journal.last().getString("rating") == JSONObject(last.getString("data")).getString("rating") &&
                journal.last().getLong("due") == JSONObject(last.getString("state")).getLong("due")) { "the card $card is not as it was: nothing is migrated" }
        }
    }

    /** Rewrites the backup document's tables in place. */
    fun backup(data: JSONObject) {
        val tools = objects(data.optJSONArray("tool_instances"))
        val decks = tools.filter { it.optString("tooltype") == FORMER }.map { it.getString("id") }.toSet()
        if (decks.isEmpty()) return
        val readers = Readers(decks)
        (COLUMNS.keys + MESSAGES).forEach { table -> objects(data.optJSONArray(table)).forEach { readers.row(table, it) } }
        tools.forEach { tool ->
            if (tool.getString("id") !in decks) readers.row("tool_instances", tool)
            else tool.put("tooltype", TYPE).put("config_json", config(tool.getString("config_json"), readers.asked.filter { it.toolId == tool.getString("id") }))
        }
        val rows = objects(data.optJSONArray("tool_data"))
        val (reviews, others) = rows.partition { it.optString("tool_instance_id") in decks }
        others.forEach { readers.row("tool_data", it) }
        if (reviews.isNotEmpty()) data.put("tool_data", JSONArray(others + reviews.groupBy { it.getString("tool_instance_id") }.values.flatMap { entries(it) }))
    }
}
