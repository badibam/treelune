package app.treelune.tools.study

import app.treelune.core.fields.EntrySort
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.SortKey
import app.treelune.core.selection.EntrySelection
import org.json.JSONArray
import org.json.JSONObject

/**
 * A Study tool's config read (docs/TOOLS.md, « Study »): where its cards come from — questions
 * written in it, or the lines of another tool —, the fields its filter tiles are made of, the
 * order its new cards come in, and the day's limits.
 *
 * @property source The lines' entries, without a period; null when the questions are written here
 * @property filterFields The paths of the fields (the user's, or the source's) a series of filter tiles each shows
 * @property directions The ways a line is asked; none when the questions are written here
 * @property afterAnother A line's next direction enters once the one before it, in [directions]'s order, is acquired
 * @property newOrder The order the new cards come in; empty, the order they were added
 * @property newPerDay How many new cards the tool takes on in a day, whatever the tiles chosen
 * @property reviewsPerDay How many cards already seen it reviews in a day, whatever the tiles chosen
 * @property shortcuts The choices of tiles kept under a name
 * @property manual Whether its cards are asked whenever the person starts a session, all of those chosen, once each; the app chooses their day otherwise
 */
data class StudyDeck(
    val source: EntrySelection?,
    val filterFields: List<String>,
    val directions: List<Direction>,
    val afterAnother: Boolean,
    val newOrder: List<SortKey>,
    val newPerDay: Int,
    val reviewsPerDay: Int,
    val desiredRetention: Double,
    val shortcuts: List<Shortcut> = emptyList(),
    val manual: Boolean = false
) {
    /**
     * One way of asking a line: its fields on the front, those on the back, by path. The first
     * field of a face is the question or the answer, the others details.
     *
     * @property key Given at its creation and kept (StudyToolType.completeConfig): renaming a direction keeps its answers
     */
    data class Direction(val key: String, val name: String, val front: List<String>, val back: List<String>) {
        val fields: List<String> get() = front + back
    }

    /**
     * The tiles chosen: in a field's series, its values add up; between series, they narrow each
     * other. A series where nothing is chosen takes everything.
     *
     * @property values The values chosen, by the path of their field, as OptionValues writes them
     * @property directions The keys of the directions chosen, a series as the others
     */
    data class Scope(val values: Map<String, Set<String>> = emptyMap(), val directions: Set<String> = emptySet()) {
        val empty: Boolean get() = values.values.all { it.isEmpty() } && directions.isEmpty()

        /** This choice with [value] of [path] taken in, or out when it was in. */
        fun toggled(path: String, value: String): Scope {
            val series = values[path].orEmpty().let { if (value in it) it - value else it + value }
            return copy(values = if (series.isEmpty()) values - path else values + (path to series))
        }

        fun toggledDirection(key: String): Scope = copy(directions = if (key in directions) directions - key else directions + key)

        /** Its stored form, what a shortcut keeps: `{"values", "directions"}`, each left out when empty. */
        fun toJson(): JSONObject = JSONObject().apply {
            val chosen = values.filterValues { it.isNotEmpty() }
            if (chosen.isNotEmpty()) put(VALUES, JSONObject().apply { chosen.forEach { (path, v) -> put(path, JSONArray(v.toList())) } })
            if (directions.isNotEmpty()) put(DIRECTIONS, JSONArray(directions.toList()))
        }

        companion object {
            /**
             * The choice [json] holds under `values` and `directions`.
             *
             * @throws IllegalArgumentException on values that are not lists by field, [text] saying it
             */
            fun of(json: JSONObject, text: (String) -> String): Scope {
                val values = when (val stored = json.opt(VALUES)) {
                    null, JSONObject.NULL -> emptyMap()
                    is JSONObject -> stored.keys().asSequence().associateWith { path ->
                        val list = stored.opt(path) as? JSONArray ?: throw IllegalArgumentException(text("error_values").format(path))
                        app.treelune.core.fields.OptionValues.of(app.treelune.core.utils.JsonUtils.toList(list)).toSet()
                    }
                    else -> throw IllegalArgumentException(text("error_values").format(stored.toString()))
                }
                return Scope(values.filterValues { it.isNotEmpty() }, strings(json.optJSONArray(DIRECTIONS)).toSet())
            }
        }
    }

    /** A choice of tiles kept under a name. */
    data class Shortcut(val name: String, val scope: Scope)

    /** Whether its cards are the lines of another tool. */
    val readsLines: Boolean get() = source != null

    /** The source's tool. */
    val sourceId: String get() = source?.target?.id ?: error("a Study tool's source names no tool")

    fun direction(key: String): Direction? = directions.firstOrNull { it.key == key }

    /** Every field the config names: its tiles', its order's and its directions'. */
    val namedFields: List<String> get() = (filterFields + newOrder.map { it.field } + directions.flatMap { it.fields }).distinct()

    /**
     * Where the config names a field it cannot use, as the error says it: a series of tiles, the
     * order of the new cards, or a direction's front or back. A field that is no longer there
     * ([typeOf] null) is not named: its label is gone with it. A reference field is refused, its
     * text being the name of what it designates, which no card reads. Null when every field it
     * names can be used.
     */
    fun refusedField(typeOf: (String) -> FieldType?, sourceName: String, text: (String) -> String): String? {
        fun refused(path: String, place: String): String? = when (typeOf(path)) {
            null -> text("error_${place}_gone")
            FieldType.REFERENCE -> text("error_${place}_reference")
            else -> null
        }
        filterFields.firstNotNullOfOrNull { refused(it, "filter") }?.let { return it.format(sourceName) }
        newOrder.firstNotNullOfOrNull { key -> if (typeOf(key.field) == null) text("error_order_gone") else null }?.let { return it.format(sourceName) }
        directions.forEach { direction ->
            direction.front.firstNotNullOfOrNull { refused(it, "front") }?.let { return it.format(direction.name, sourceName) }
            direction.back.firstNotNullOfOrNull { refused(it, "back") }?.let { return it.format(direction.name, sourceName) }
        }
        return null
    }

    companion object {
        const val CONTENT = "content"
        const val WRITTEN = "written"
        const val LINES = "lines"
        const val SOURCE = "source"
        const val FILTER_FIELDS = "filter_fields"
        const val DIRECTIONS = "directions"
        const val KEY = "key"
        /** A shortcut's, by which a reference designates it (StudyShortcuts) */
        const val ID = "id"
        const val NAME = "name"
        const val FRONT = "front"
        const val BACK = "back"
        const val AFTER_ANOTHER = "one_direction_after_another"
        const val RHYTHM = "rhythm"
        const val AUTOMATIC = "automatic"
        const val MANUAL = "manual"
        const val NEW_ORDER = "new_order"
        const val NEW_PER_DAY = "new_per_day"
        const val REVIEWS_PER_DAY = "reviews_per_day"
        const val DESIRED_RETENTION = "desired_retention"
        const val SHORTCUTS = "shortcuts"
        const val VALUES = "values"

        /** Whether [config] takes its cards from another tool's lines; its questions are written in it otherwise. */
        fun readsLines(config: JSONObject): Boolean = config.optString(CONTENT) == LINES

        /** Whether the person chooses when to review ([MANUAL]); the app does otherwise. */
        fun isManual(config: JSONObject): Boolean = config.optString(RHYTHM) == MANUAL

        /**
         * [config] read, as the schema, its defaults and completeConfig leave it; [text] the
         * strings of the core, [own] those of the tool.
         *
         * @throws IllegalArgumentException on a source, an order or a shortcut that does not read
         * @throws org.json.JSONException on a setting missing, which its declared default always fills
         */
        fun of(config: JSONObject, text: (String) -> String, own: (String) -> String): StudyDeck {
            val lines = readsLines(config)
            return StudyDeck(
                source = if (lines) EntrySelection.fromJson(config.getJSONObject(SOURCE), text) else null,
                filterFields = strings(config.optJSONArray(FILTER_FIELDS)),
                directions = if (!lines) emptyList() else objects(config.optJSONArray(DIRECTIONS)).map { d ->
                    Direction(d.optString(KEY), d.optString(NAME), strings(d.optJSONArray(FRONT)), strings(d.optJSONArray(BACK)))
                },
                afterAnother = lines && config.getBoolean(AFTER_ANOTHER),
                newOrder = config.optJSONArray(NEW_ORDER)?.let { EntrySort.read(it, text) } ?: emptyList(),
                newPerDay = config.getInt(NEW_PER_DAY),
                reviewsPerDay = config.getInt(REVIEWS_PER_DAY),
                desiredRetention = config.getDouble(DESIRED_RETENTION),
                shortcuts = objects(config.optJSONArray(SHORTCUTS)).map { Shortcut(it.optString(NAME), Scope.of(it, own)) },
                manual = isManual(config)
            )
        }

        fun objects(array: JSONArray?): List<JSONObject> = array?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } } ?: emptyList()

        fun strings(array: JSONArray?): List<String> = array?.let { a -> (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotEmpty() } } } ?: emptyList()
    }
}
