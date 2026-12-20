package app.treelune.tools.statistics

import android.content.Context
import app.treelune.core.conditions.Conditions
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.TextLength
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.selection.EntryPeriod
import app.treelune.core.selection.TimePoint
import app.treelune.core.selection.TimeResolver
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import org.json.JSONArray
import org.json.JSONObject

/** What one line of the table is. */
enum class LineUnit(val key: String) {
    DAY("day"), WEEK("week"), MONTH("month"),
    /** A window opened, or closed, by each entry of one of the data */
    WINDOW("window"),
    /** An entry of a tool */
    ENTRY("entry"),
    /** An entry others designate by a Reference field, summing up those that do */
    DESIGNATED("designated");

    val isStep: Boolean get() = this == DAY || this == WEEK || this == MONTH
}

/**
 * The lines of a question's table.
 *
 * @property of The key of the data whose entries make the lines, or designate them; none for a step
 * @property reference For [LineUnit.DESIGNATED], the path of the Reference field
 * @property window For [LineUnit.WINDOW], its two bounds, relative to the moment
 * @property fromTime The slice of the day the moments are kept in, with [toTime]; null for all
 */
data class Lines(val unit: LineUnit, val of: String? = null, val reference: String? = null, val window: EntryPeriod = EntryPeriod(),
                 val fromTime: String? = null, val toTime: String? = null)

/**
 * A question put to the table (docs/TOOLS.md, « Statistics »), an entry's data: a summary of one
 * of the data, a link between two, what goes with one among all the others, or an experiment.
 * Data are named by their keys; what varies may also be the calendar's ([CALENDAR]) or before and
 * after a date ([SINCE]).
 */
class Question(val json: JSONObject, text: (String) -> String) {

    val type: String = json.optString(TYPE)
    private fun key(name: String): String? = json.optString(name).takeIf { it.isNotEmpty() }

    /** What varies. */
    val a: String? = key(A)
    /** What is looked at. */
    val b: String? = key(B)
    val since: String? = key(SINCE_DATE)
    val lag: Int = (json.opt(LAG) as? Number)?.toInt() ?: 0
    val context: String? = key(CONTEXT)
    val threshold: Any? = json.opt(THRESHOLD)?.takeIf { it != JSONObject.NULL }
    val contextThreshold: Any? = json.opt(CONTEXT_THRESHOLD)?.takeIf { it != JSONObject.NULL }
    /** The data tried when the link was found among them; empty for a link asked on its own. */
    val among: List<String> = strings(json.optJSONArray(AMONG))

    // An experiment
    val drawBy: String = json.optString(DRAW_BY)
    val draws: Int = (json.opt(DRAWS) as? Number)?.toInt() ?: 0
    val time: String? = key(TIME)
    val endsOn: String? = key(ENDS_ON)
    val sides: List<String> = listOf(json.optString(LABEL_A), json.optString(LABEL_B))
    /** For each side, the condition on the line that says its draw was followed; null when none does. */
    val followed: List<JSONObject?> = listOf(json.optJSONObject(FOLLOWED_A), json.optJSONObject(FOLLOWED_B))

    /** The lines of its table; an experiment's, those of its draws. */
    val lines: Lines = if (type == EXPERIMENT && drawBy == BY_DAY) Lines(LineUnit.DAY)
        else if (type == EXPERIMENT && drawBy == BY_OCCASION) Lines(LineUnit.WINDOW, window = window(json, text))
        else (json.optJSONObject(LINES) ?: JSONObject()).let { lines ->
            fun of(name: String) = lines.optString(name).takeIf { it.isNotEmpty() }
            Lines(LineUnit.entries.firstOrNull { it.key == lines.optString(UNIT) } ?: LineUnit.DAY, of(OF), of(REFERENCE), window(lines, text), of(FROM_TIME), of(TO_TIME))
        }

    /** The keys of the data that say whether a draw was followed. */
    val judging: Set<String> = followed.filterNotNull().flatMap { fieldsOf(it) }.toSet()

    /** The keys of the data it names. */
    val named: Set<String> = (listOfNotNull(a, b, context, lines.of).filter { it !in CALENDAR && it != SINCE } + among + judging).toSet()

    /**
     * Why it cannot be asked of a tool whose data read as [fields], by key, in words; null when it
     * can. [known] are the keys of the data the tool follows, those that do not read now included,
     * whose types are then not looked at.
     */
    fun problem(fields: Map<String, FieldDefinition>, known: Map<String, String>, s: StringsContext, calendar: TimeResolver): String? {
        named.firstOrNull { it !in known }?.let { return s.tool("error_unknown_data").format(it, known.entries.joinToString(", ") { (key, name) -> "$key ($name)" }) }
        fun name(key: String) = known.getValue(key)
        val measured = b
        if (measured != null) {
            if (measured !in known) return s.tool("error_measured_calendar")
            if (type != SUMMARY) fields[measured]?.let { if (!Kinds.isMeasured(it)) return s.tool("error_not_measured").format(name(measured)) }
        }
        when (lines.unit) {
            LineUnit.WINDOW -> {
                if (lines.window.start == null || lines.window.end == null) return s.tool("error_window_bounds")
                if (listOf(lines.window.start, lines.window.end).any { it is TimePoint.Fixed }) return s.tool("error_window_fixed")
                val (start, end) = lines.window.instants(calendar)
                if (start!! >= end!!) return s.tool("error_window_order")
                if (lines.of == null && type != EXPERIMENT) return s.tool("error_lines_of")
                if ((lines.fromTime == null) != (lines.toTime == null)) return s.tool("error_times")
            }
            LineUnit.ENTRY -> if (lines.of == null) return s.tool("error_lines_of")
            LineUnit.DESIGNATED -> if (lines.of == null || lines.reference == null) return s.tool("error_lines_reference")
            else -> {}
        }
        // Earlier lines exist only where lines are steps
        if (lag > 0 && !lines.unit.isStep) return s.tool("error_lag_lines")
        if (type == LINK) {
            val cause = a ?: return s.tool("error_cause")
            if (cause == measured) return s.tool("error_same_data")
            if (lag > 0 && (cause in CALENDAR || cause == SINCE)) return s.tool("error_lag_calendar")
            if (cause == SINCE && since == null) return s.tool("error_since")
            if (lines.unit == LineUnit.DESIGNATED && (cause in CALENDAR || cause == SINCE || context in CALENDAR)) return s.tool("error_calendar_undated")
            if (listOf(cause, context).any { it == WEEKDAY } && lines.unit in setOf(LineUnit.WEEK, LineUnit.MONTH)) return s.tool("error_weekday_lines")
            fields[cause]?.let { field ->
                if (!Kinds.isRead(field)) return s.tool("error_not_read").format(name(cause))
                threshold?.let { if (!Kinds.isNumber(field) || Kinds.number(it, field, calendar) == null) return s.tool("error_threshold").format(name(cause)) }
            }
            context?.let { key ->
                if (key == cause || key == measured) return s.tool("error_context_same")
                if (cause in CALENDAR) return s.tool("error_context_calendar")
                if (key == DATE) return s.tool("error_context_groups").format(s.tool("calendar_date"))
                fields[key]?.let { field ->
                    val groups = if (contextThreshold != null) Kinds.isNumber(field) && Kinds.number(contextThreshold, field, calendar) != null else Kinds.isGroups(field)
                    if (!groups) return s.tool("error_context_groups").format(name(key))
                }
            }
        }
        if (type == EXPERIMENT) {
            if (sides[0].trim().equals(sides[1].trim(), ignoreCase = true)) return s.tool("error_same_sides")
            if (drawBy != BY_ELEMENT && draws < LEAST_DRAWS) return s.tool("error_draws").format(LEAST_DRAWS)
            if (drawBy == BY_ELEMENT && lines.unit != LineUnit.ENTRY && lines.unit != LineUnit.DESIGNATED) return s.tool("error_element_lines")
        }
        return null
    }

    companion object {
        const val TYPE = "type"
        const val SUMMARY = "summary"
        const val LINK = "link"
        const val AROUND = "around"
        const val EXPERIMENT = "experiment"
        val TYPES = listOf(SUMMARY, LINK, AROUND, EXPERIMENT)

        const val LINES = "lines"
        const val UNIT = "unit"
        const val OF = "of"
        const val REFERENCE = "reference"
        const val FROM = "from"
        const val UNTIL = "until"
        const val FROM_TIME = "from_time"
        const val TO_TIME = "to_time"

        const val A = "varies"
        const val B = "measured"
        const val THRESHOLD = "threshold"
        const val SINCE_DATE = "since_date"
        const val LAG = "lag"
        const val CONTEXT = "context"
        const val CONTEXT_THRESHOLD = "context_threshold"
        const val AMONG = "found_among"
        const val ON_TILE = "on_tile"

        const val LABEL_A = "label_a"
        const val LABEL_B = "label_b"
        const val FOLLOWED_A = "followed_a"
        const val FOLLOWED_B = "followed_b"
        const val DRAW_BY = "draw_by"
        const val BY_DAY = "day"
        const val BY_OCCASION = "occasion"
        const val BY_ELEMENT = "element"
        const val DRAWS = "draws"
        const val TIME = "time"
        const val ENDS_ON = "ends_on"

        /** What varies and is no data of the tool: the calendar's, and before or after a date. */
        const val WEEKDAY = "weekday"
        const val MONTH = "month"
        const val DATE = "date"
        const val SINCE = "since"
        val CALENDAR = listOf(WEEKDAY, MONTH, DATE)

        /** The fewest draws whose verdict can ever be clear: of the 20 ways to part six, two give the largest gap, one in ten by chance alone; of the 70 to part eight, two. */
        const val LEAST_DRAWS = 8

        fun strings(array: JSONArray?): List<String> = if (array == null) emptyList() else (0 until array.length()).map { array.optString(it) }

        private fun window(json: JSONObject, text: (String) -> String): EntryPeriod {
            fun bound(name: String) = json.opt(name)?.takeIf { it != JSONObject.NULL }?.let { TimePoint.read(it, text) }
            return EntryPeriod(bound(FROM), bound(UNTIL))
        }

        /** The data the condition [condition] names, on either side. */
        private fun fieldsOf(condition: JSONObject): List<String> = Conditions.comparisons(condition).flatMap { comparison ->
            listOf(Conditions.LEFT, Conditions.RIGHT).mapNotNull { (comparison.opt(it) as? JSONObject)?.optString(Conditions.FIELD)?.takeIf { f -> f.isNotEmpty() } }
        }

        // -------------------------------------------------------------------------------------
        // The declaration
        // -------------------------------------------------------------------------------------

        /** What an entry's data holds, its type first (EntryFields.structure); drawn on screen by [drawn], by type. */
        fun nodes(context: Context, drawn: (String) -> app.treelune.core.fields.settings.SectionDrawing? = { null }): List<SettingNode> {
            val s = Strings.`for`(tool = "statistics", context = context)
            fun field(name: String, type: FieldType, config: Map<String, Any>? = null, required: Boolean = false, default: Any? = null, label: String = name, any: Boolean = false) =
                SettingNode.Field(FieldDefinition(name, s.tool("field_$label"), s.tool("schema_$label"), type, false, config), required = required, default = default, anyValue = any)
            fun short(name: String, required: Boolean = false, label: String = name) = field(name, FieldType.TEXT, mapOf("length" to TextLength.SHORT.name), required, label = label)
            fun choice(values: List<String>, label: String) = mapOf("options" to ChoiceSettings.storedOptions(values, values.associateWith { s.tool("${label}_$it") }))
            fun whole(min: Int, max: Int) = mapOf("min" to min, "max" to max, "decimals" to 0)
            fun instant(name: String) = SettingNode.Instant(name, s.tool("field_window_$name"), s.tool("reference_moment"), s.tool("schema_window_$name"), required = true)
            val window = listOf(instant(FROM), instant(UNTIL))
            // Every kind of line, in a summary, a link and what goes with one: written once for the AI, under a name
            fun lines(units: List<LineUnit>, definition: String? = null) = SettingNode.Group(LINES, s.tool("field_lines"), listOf(SettingNode.Variant(
                selector = field(UNIT, FieldType.CHOICE, choice(units.map { it.key }, "unit"), required = true, default = units.first().key),
                cases = units.associate { unit ->
                    unit.key to when (unit) {
                        LineUnit.WINDOW -> listOf(short(OF, required = true, label = "of_moment")) + window + listOf(field(FROM_TIME, FieldType.TIME), field(TO_TIME, FieldType.TIME))
                        LineUnit.ENTRY -> listOf(short(OF, required = true, label = "of_entry"))
                        LineUnit.DESIGNATED -> listOf(short(OF, required = true, label = "of_designating"), short(REFERENCE, required = true))
                        else -> emptyList()
                    }
                },
                descriptions = units.associate { it.key to s.tool("schema_unit_${it.key}") }
            )), required = true, description = s.tool("schema_lines"), definition = definition)
            val measured = short(B, required = true)
            val onTile = field(ON_TILE, FieldType.BOOLEAN)
            val every = lines(LineUnit.entries, "Lines")
            val lag = field(LAG, FieldType.NUMERIC, whole(0, 60))
            val cases = mapOf(
                SUMMARY to listOf(short(B, required = true, label = "described"), every, onTile),
                LINK to listOf(
                    short(A, required = true), field(THRESHOLD, FieldType.TEXT, any = true), field(SINCE_DATE, FieldType.DATE), measured, every, lag,
                    short(CONTEXT), field(CONTEXT_THRESHOLD, FieldType.TEXT, any = true),
                    SettingNode.ListOf(AMONG, s.tool("field_$AMONG"), SettingNode.Item.Value(FieldDefinition(AMONG, s.tool("field_$AMONG"), s.tool("schema_found_among_one"), FieldType.TEXT, false,
                        mapOf("length" to TextLength.SHORT.name))), distinct = true, description = s.tool("schema_$AMONG")),
                    onTile
                ),
                AROUND to listOf(short(B, required = true, label = "target"), every, onTile),
                EXPERIMENT to listOf(
                    short(LABEL_A, required = true), SettingNode.Condition(FOLLOWED_A, s.tool("field_followed_a"), s.tool("reference_line"), null, onRow = true),
                    short(LABEL_B, required = true), SettingNode.Condition(FOLLOWED_B, s.tool("field_followed_b"), s.tool("reference_line"), null, onRow = true),
                    measured,
                    SettingNode.Variant(
                        selector = field(DRAW_BY, FieldType.CHOICE, choice(listOf(BY_DAY, BY_OCCASION, BY_ELEMENT), "draw_by"), required = true, default = BY_DAY),
                        cases = mapOf(
                            BY_DAY to listOf(field(DRAWS, FieldType.NUMERIC, whole(LEAST_DRAWS, 1000), required = true, default = 30), field(TIME, FieldType.TIME, required = true, default = "08:00"), lag),
                            BY_OCCASION to listOf(field(DRAWS, FieldType.NUMERIC, whole(LEAST_DRAWS, 1000), required = true, default = 30)) + window,
                            BY_ELEMENT to listOf(lines(listOf(LineUnit.ENTRY, LineUnit.DESIGNATED)), field(ENDS_ON, FieldType.DATE, required = true))
                        ),
                        descriptions = listOf(BY_DAY, BY_OCCASION, BY_ELEMENT).associateWith { s.tool("schema_draw_by_$it") }
                    )
                )
            )
            return listOf(SettingNode.Variant(
                selector = field(TYPE, FieldType.CHOICE, choice(TYPES, "type"), required = true, default = LINK),
                cases = cases.mapValues { (type, nodes) -> drawn(type)?.let { listOf(SettingNode.Section(s.tool("type_$type"), nodes, drawn = it)) } ?: nodes },
                descriptions = TYPES.associateWith { s.tool("schema_type_$it") }
            ))
        }
    }
}
