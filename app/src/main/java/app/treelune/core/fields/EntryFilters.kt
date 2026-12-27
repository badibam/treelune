package app.treelune.core.fields

import app.treelune.core.conditions.Conditions
import app.treelune.core.selection.Reference
import app.treelune.core.selection.TimeResolver
import org.json.JSONArray
import org.json.JSONObject

/**
 * A condition an entry filter puts on a field, by the key a query writes it with.
 *
 * Which ones apply depends on the field's type (EntryFilters.operatorsFor). ABSENT and PRESENT
 * take no value: a field left out of an entry means "no answer", and these ask for that.
 */
enum class FilterOperator(val key: String) {
    LESS("<"),
    LESS_OR_EQUAL("<="),
    EQUAL("="),
    GREATER_OR_EQUAL(">="),
    GREATER(">"),
    BETWEEN("between"),
    CONTAINS("contains"),
    IN("in"),
    ABSENT("absent"),
    PRESENT("present");

    companion object {
        fun of(key: String): FilterOperator? = entries.firstOrNull { it.key == key }
    }
}

/**
 * One filter of an entry query, checked against the field it names.
 *
 * @property field The field's path, as FieldPatternGrammar reads it ("timestamp", "data.value")
 * @property operator The condition
 * @property value The value in its stored form: milliseconds for an instant or a duration, a
 *   list of two for BETWEEN, a list of options for IN, null for ABSENT and PRESENT; for a
 *   reference, the thing it designates (Reference.thing), or a list of them
 * @property part What it reads of a date or an instant (its weekday, its time), null for the whole of it
 */
data class EntryFilter(val field: String, val operator: FilterOperator, val value: Any?, val part: FieldPart? = null)

/** A WHERE clause and the arguments bound to its placeholders, in order. */
data class SqlCondition(val clause: String, val args: List<Any>)

/**
 * The value filters of an entry query: which entries of a tool a read returns, by the values of
 * their fields.
 *
 * A filter is a condition put on each entry (Conditions): a field on the left, written values on
 * the right, `{"left": {"field": "data.duration"}, "op": "<", "right": {"constant": 21600000}}`.
 * The field is any path the entry schema describes and FieldPatternGrammar reads, among the ones
 * a filter may name (filterableFields), or the entry's id ([ID]). A variable or a reading on the right is refused: the
 * context reads it first, and hands the value it gave. Filters combine with AND: an OR exists only within a field, as IN over a
 * CHOICE's options or BETWEEN over a range. A period is a filter on timestamp like any other.
 *
 * Values are in their stored form. The model writes instants and durations in ISO 8601, which
 * the AI side converts before the query reaches the service, as it does for an entry.
 *
 * The filters run in SQL through SQLite's JSON functions, so that a page and the count beside it
 * are those of the filtered entries, not of the tool's whole history.
 */
object EntryFilters {

    /**
     * The path of an entry's id: a filter takes it (`=` one entry, `in` several), to read entries
     * already designated — a message's pointer to one entry, the AI reading one it knows. It is no
     * field of the tool: never offered among the fields a screen lists (filterableFields).
     */
    const val ID = "id"

    /** The id as a filter reads it: a text, met exactly. */
    private val ID_FIELD = FieldDefinition(name = ID, displayName = ID, description = null, type = FieldType.TEXT, alwaysVisible = false, config = null)
    private val ID_OPERATORS = setOf(FilterOperator.EQUAL, FilterOperator.IN)

    private val PRESENCE = setOf(FilterOperator.ABSENT, FilterOperator.PRESENT)
    private val ORDERED = setOf(
        FilterOperator.LESS, FilterOperator.LESS_OR_EQUAL, FilterOperator.EQUAL,
        FilterOperator.GREATER_OR_EQUAL, FilterOperator.GREATER, FilterOperator.BETWEEN
    )

    /** The columns of tool_data a root path names, which are all the root fields a filter takes. */
    private val COLUMNS = setOf(ID, "name", "timestamp", "created_at", "updated_at")

    private val DATE_PATTERN = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val TIME_PATTERN = Regex("^([01]?[0-9]|2[0-3]):[0-5][0-9]$")

    /**
     * The conditions [field] can be filtered with: its type's, and for a multiple reference
     * « contains one of », as a multiple choice, its references compared by the things they designate.
     */
    fun operatorsFor(field: FieldDefinition): Set<FilterOperator> =
        if (field.type == FieldType.REFERENCE && ReferenceTarget.isMultiple(field.config)) setOf(FilterOperator.IN) + PRESENCE
        // Whatever its year, a day is neither before nor after another: on it, or within a span
        else if (YearlyDays.isYearly(field)) setOf(FilterOperator.EQUAL, FilterOperator.BETWEEN) + PRESENCE
        else operatorsFor(field.type)

    /** The conditions a field of [type] can be filtered with. */
    fun operatorsFor(type: FieldType): Set<FilterOperator> = when (type) {
        FieldType.NUMERIC, FieldType.SCALE, FieldType.DURATION,
        FieldType.DATE, FieldType.TIME -> ORDERED + PRESENCE
        // An instant is never met exactly: "between" says the moment meant
        FieldType.DATETIME -> ORDERED - FilterOperator.EQUAL + PRESENCE
        FieldType.TEXT -> setOf(FilterOperator.EQUAL, FilterOperator.CONTAINS) + PRESENCE
        FieldType.CHOICE, FieldType.IMAGE_ZONE -> setOf(FilterOperator.IN) + PRESENCE
        FieldType.BOOLEAN -> setOf(FilterOperator.EQUAL) + PRESENCE
        // A pair of numbers: which of the two a comparison would be about is not said by the field
        FieldType.RANGE -> PRESENCE
        // The same thing
        FieldType.REFERENCE -> setOf(FilterOperator.EQUAL) + PRESENCE
        // Images or none: what is in them is no value to compare
        FieldType.FILE -> PRESENCE
    }

    /**
     * The fields the entries of a tool can be filtered on, by path: the core's name and
     * timestamp when the tool type uses them, when the entry was created and last changed, the
     * tool type's fields, the user's, and the state keys the tool type offers as filters.
     */
    fun filterableFields(
        declared: EntryFields,
        extra: List<FieldDefinition>,
        text: (String) -> String
    ): Map<String, FieldDefinition> = buildMap {
        if (declared.name != CoreFieldUsage.ABSENT) put("name", CoreFields.name(text, declared.nameUnique, declared.nameLabel, declared.nameLength))
        if (declared.timestamp != CoreFieldUsage.ABSENT) put("timestamp", CoreFields.timestamp(text))
        put("created_at", CoreFields.createdAt(text))
        put("updated_at", CoreFields.updatedAt(text))
        declared.data.forEach { put("data.${it.definition.name}", it.definition) }
        extra.forEach { put("extra.${it.name}", it) }
        declared.state.filter { it.filterable }.forEach { put("state.${it.definition.name}", it.definition) }
    }

    /**
     * The fields the entries of a tool can be put in order by, by path: the filterable ones
     * ([filterableFields]) and the state keys offered as sort keys alone (a manual position).
     * Which of them have an order is EntrySort's to say.
     */
    fun sortableFields(
        declared: EntryFields,
        extra: List<FieldDefinition>,
        text: (String) -> String
    ): Map<String, FieldDefinition> = filterableFields(declared, extra, text) + buildMap {
        declared.state.filter { it.sortable && !it.filterable }.forEach { put("state.${it.definition.name}", it.definition) }
    }

    /** The field [path] names among [fields], the entry's id included; null for none. */
    private fun fieldAt(path: String, fields: Map<String, FieldDefinition>): FieldDefinition? =
        fields[path] ?: ID_FIELD.takeIf { path == ID }

    /** The filters of a query, or why they cannot be run. */
    sealed interface Parsed {
        data class Ready(val filters: List<EntryFilter>) : Parsed
        data class Refused(val error: String) : Parsed
    }

    /**
     * Read and check [filters] against the [fields] of a tool (filterableFields). The first
     * filter that does not hold is refused with what is wrong with it: a filter left out would
     * widen the query in silence, and hand back entries the caller asked to leave out.
     *
     * @param text The shared string of a key, for the errors
     */
    fun parse(filters: JSONArray, fields: Map<String, FieldDefinition>, text: (String) -> String): Parsed {
        val parsed = mutableListOf<EntryFilter>()
        for (i in 0 until filters.length()) {
            val raw = filters.opt(i)
            val filter = raw as? JSONObject
                ?: return Parsed.Refused(text("service_error_filter_unreadable").format(raw.toString()))
            val path = Conditions.fieldOf(filter)
                ?: return Parsed.Refused(text("service_error_filter_unreadable").format(filter.toString()))
            val whole = fieldAt(path, fields)
                ?: return Parsed.Refused(text("service_error_filter_unknown_field").format(path, (fields.keys + ID).joinToString(", ")))
            // A part of a date or an instant is a field of its own type, compared as one
            val (part, field) = Conditions.partOf(filter)?.let { name ->
                try { FieldPart.read(name, whole, path, text) } catch (e: IllegalArgumentException) { return Parsed.Refused(e.message!!) }
            } ?: (null to whole)
            val allowed = if (path == ID) ID_OPERATORS else operatorsFor(field)
            val operator = FilterOperator.of(filter.optString(Conditions.OP))
                ?.takeIf { it in allowed }
                ?: return Parsed.Refused(text("service_error_filter_operator").format(
                    path, filter.optString(Conditions.OP), field.type.name,
                    allowed.joinToString(", ") { it.key }
                ))
            val value = when (val right = Conditions.right(filter)) {
                Conditions.Right.None -> null
                is Conditions.Right.Written -> right.value
                is Conditions.Right.NotWritten -> return Parsed.Refused(text("service_error_filter_not_written").format(path, right.raw.toString()))
            }
            // ABSENT and PRESENT take no value, and hold none once read
            val checked = if (operator in PRESENCE && value == null) null else checkValue(field, operator, value)
                ?: return Parsed.Refused(text("service_error_filter_value").format(
                    path, operator.key, value.toString(), text(expectedValueKey(field.type, operator))
                ))
            // A weekday is one of the seven days, written as a week's first day is
            if (part == FieldPart.WEEKDAY && checked is List<*>) checked.firstOrNull { it !in FieldPart.DAYS }?.let {
                return Parsed.Refused(text("field_part_error_day").format(path, it.toString(), FieldPart.DAYS.joinToString(", ")))
            }
            parsed.add(EntryFilter(path, operator, checked, part))
        }
        return Parsed.Ready(parsed)
    }

    /**
     * [value] as the query binds it, or null when it does not suit the field and the condition:
     * a list for BETWEEN (two values) and IN (options, or the things references designate). ABSENT and
     * PRESENT reach here only with a value, which they do not take.
     */
    private fun checkValue(field: FieldDefinition, operator: FilterOperator, value: Any?): Any? = when (operator) {
        FilterOperator.ABSENT, FilterOperator.PRESENT -> null
        FilterOperator.BETWEEN -> (value as? JSONArray)
            ?.takeIf { it.length() == 2 }
            ?.let { pair -> listOf(pair.opt(0), pair.opt(1)).map { single(field.type, it) ?: return null } }
        FilterOperator.IN -> (value as? JSONArray)
            ?.takeIf { it.length() > 0 }
            ?.let { list -> (0 until list.length()).map { (if (field.type == FieldType.REFERENCE) single(field.type, list.opt(it)) else list.opt(it) as? String) ?: return null } }
        FilterOperator.CONTAINS -> (value as? String)?.takeIf { it.isNotEmpty() }
        else -> single(field.type, value)
    }

    /** One value of a comparison, in the form its type stores, or null when it is not one. */
    fun single(type: FieldType, value: Any?): Any? = when (type) {
        FieldType.NUMERIC, FieldType.SCALE -> (value as? Number)?.toDouble()
        FieldType.DURATION, FieldType.DATETIME -> (value as? Number)?.toLong()
        FieldType.DATE -> (value as? String)?.takeIf { DATE_PATTERN.matches(it) }
        FieldType.TIME -> (value as? String)?.takeIf { TIME_PATTERN.matches(it) }
        FieldType.TEXT -> value as? String
        FieldType.BOOLEAN -> value as? Boolean
        // A reference is compared by what it designates; the app, which has no id, is not compared
        FieldType.REFERENCE -> ReferenceTarget.referenceOf(value)?.takeIf { it.id != null }?.thing
        FieldType.CHOICE, FieldType.IMAGE_ZONE, FieldType.RANGE, FieldType.FILE -> null
    }

    /** The key of the string saying what value a condition on a field of [type] takes. */
    fun expectedValueKey(type: FieldType, operator: FilterOperator): String = when (operator) {
        FilterOperator.ABSENT, FilterOperator.PRESENT -> "filter_value_none"
        FilterOperator.IN -> if (type == FieldType.REFERENCE) "filter_value_references" else "filter_value_options"
        FilterOperator.BETWEEN -> "filter_value_pair"
        FilterOperator.CONTAINS -> "filter_value_text"
        else -> when (type) {
            FieldType.NUMERIC, FieldType.SCALE -> "filter_value_number"
            FieldType.DURATION, FieldType.DATETIME -> "filter_value_millis"
            FieldType.DATE -> "filter_value_date"
            FieldType.TIME -> "filter_value_time"
            FieldType.BOOLEAN -> "filter_value_boolean"
            FieldType.REFERENCE -> "filter_value_reference"
            else -> "filter_value_text"
        }
    }

    /**
     * The entries of [toolInstanceId] that pass [filters], in the order of [sort] (EntrySort),
     * newest first where it leaves them equal, [limit] of them from [offset] (no limit when null).
     * A time of day is compared and sorted in the order of the user's day ([calendar]).
     */
    fun select(toolInstanceId: String, filters: List<EntryFilter>, fields: Map<String, FieldDefinition>, limit: Int?, offset: Int, calendar: TimeResolver, sort: List<SortKey> = emptyList(),
               excluded: String? = null): SqlCondition {
        val where = where(toolInstanceId, filters, fields, calendar, excluded)
        val order = sort.map { orderBy(it, fields[it.field]!!, calendar) }
        val paging = if (limit != null) " LIMIT ? OFFSET ?" else ""
        return SqlCondition(
            "SELECT * FROM tool_data WHERE ${where.clause} ORDER BY ${(order.map { it.clause } + "timestamp DESC").joinToString(", ")}$paging",
            where.args + order.flatMap { it.args } + (if (limit != null) listOf(limit, offset) else emptyList())
        )
    }

    /**
     * One key of a sort as SQL: the entries without a value after the others, whatever the
     * direction; a text without its case, a choice by its option's place, an option no longer
     * listed after the listed ones, a time of day in the order of the user's day.
     */
    private fun orderBy(key: SortKey, field: FieldDefinition, calendar: TimeResolver): SqlCondition {
        val (expr, args) = valueExpr(key.field)
        val direction = if (key.ascending) "ASC" else "DESC"
        return when (field.type) {
            FieldType.CHOICE, FieldType.IMAGE_ZONE -> {
                val options = ChoiceSettings.fromConfig(field.config).options
                val cases = options.indices.joinToString(" ") { "WHEN ? THEN $it" }
                val ranked = if (options.isEmpty()) "${options.size}" else "CASE $expr $cases ELSE ${options.size} END"
                SqlCondition("($expr IS NULL), $ranked $direction", args + (if (options.isEmpty()) emptyList() else args + options))
            }
            FieldType.TEXT -> SqlCondition("($expr IS NULL), $expr COLLATE NOCASE $direction", args + args)
            FieldType.TIME -> SqlCondition("($expr IS NULL), ${calendar.minuteOfDaySql(clockMinutes(expr))} $direction", args + List(4) { args }.flatten())
            else -> SqlCondition("($expr IS NULL), $expr $direction", args + args)
        }
    }

    /** How many entries of [toolInstanceId] pass [filters]. */
    fun count(toolInstanceId: String, filters: List<EntryFilter>, fields: Map<String, FieldDefinition>, calendar: TimeResolver, excluded: String? = null): SqlCondition {
        val where = where(toolInstanceId, filters, fields, calendar, excluded)
        return SqlCondition("SELECT COUNT(*) FROM tool_data WHERE ${where.clause}", where.args)
    }

    /**
     * The values [path] holds among the entries of [toolInstanceId], the most frequent first, at
     * most [limit]: what a filter on a text field offers to pick. No answer and empty text are
     * left out.
     */
    fun values(toolInstanceId: String, path: String, limit: Int): SqlCondition {
        val (expr, exprArgs) = valueExpr(path)
        return SqlCondition(
            "SELECT $expr AS value FROM tool_data WHERE tool_instance_id = ? GROUP BY value " +
                "HAVING value IS NOT NULL AND value <> '' ORDER BY COUNT(*) DESC, value LIMIT ?",
            exprArgs + toolInstanceId + limit
        )
    }

    /**
     * A filter on a part of [field] (FieldPart) as SQL, computed row by row in the user's calendar:
     * a weekday by `in` to the days kept, each bound as its number, 1 (Monday) to 7; a time of day
     * in the order of the user's day; a day of the year within the span of two dates (YearlyDays).
     * Its absence is the field's, found as for the whole of it.
     */
    private fun partCondition(filter: EntryFilter, field: FieldDefinition, calendar: TimeResolver): SqlCondition {
        val (expr, args) = valueExpr(filter.field)
        return when (filter.part!!) {
            FieldPart.WEEKDAY -> {
                val read = if (field.type == FieldType.DATE) calendar.weekdayOfDaySql(expr) else calendar.weekdaySql(expr)
                val days = (filter.value as List<*>).map { FieldPart.DAYS.indexOf(it) + 1 }
                SqlCondition("$read IN (${days.joinToString(", ") { "?" }})", args + days)
            }
            FieldPart.MONTH_DAY -> {
                val read = if (field.type == FieldType.DATE) "substr($expr, 6)" else calendar.monthDaySql(expr)
                val (low, high) = (filter.value as? List<*>) ?: listOf(filter.value, filter.value)
                YearlyDays.of(low as String, high as String).sql(read, args)
            }
            FieldPart.TIME -> {
                val read = calendar.minuteOfDaySql(calendar.clockMinutesSql(expr))
                fun bound(v: Any?): Int = calendar.minuteOfDay(v as String)!!
                when (filter.operator) {
                    FilterOperator.BETWEEN -> (filter.value as List<*>).let { (low, high) -> SqlCondition("$read BETWEEN ? AND ?", args + bound(low) + bound(high)) }
                    else -> SqlCondition("$read ${filter.operator.key} ?", args + bound(filter.value))
                }
            }
        }
    }

    /** A time of day [sql] as the clock's minutes from midnight, read four times: « 9:05 » is stored as well as « 09:05 ». */
    private fun clockMinutes(sql: String) = "(CAST(substr($sql, 1, instr($sql, ':') - 1) AS INTEGER) * 60 + CAST(substr($sql, instr($sql, ':') + 1) AS INTEGER))"

    /** A field's value as SQL, with the arguments it binds: a column, or a path read through json_extract. */
    private fun valueExpr(path: String): Pair<String, List<Any>> =
        if (path in COLUMNS) path to emptyList()
        else "json_extract(${path.substringBefore('.', "")}, ?)" to listOf("$.\"${path.substringAfter('.')}\"")

    /** [excluded], an entry left out (ExcludedEntry). */
    private fun where(toolInstanceId: String, filters: List<EntryFilter>, fields: Map<String, FieldDefinition>, calendar: TimeResolver, excluded: String? = null): SqlCondition {
        val conditions = listOf(SqlCondition("tool_instance_id = ?", listOf(toolInstanceId))) +
            listOfNotNull(excluded?.let { SqlCondition("id != ?", listOf(it)) }) +
            filters.map { condition(it, fieldAt(it.field, fields)!!, calendar) }
        return SqlCondition(conditions.joinToString(" AND ") { "(${it.clause})" }, conditions.flatMap { it.args })
    }

    /**
     * One filter as SQL. A path inside data, extra or state reads through json_extract, which
     * gives a JSON true or false as 1 or 0 and a missing key as NULL, like a JSON null: both are
     * "no answer". The key is bound, never written into the SQL.
     */
    private fun condition(filter: EntryFilter, field: FieldDefinition, calendar: TimeResolver): SqlCondition {
        if (filter.part != null && filter.operator !in PRESENCE) return partCondition(filter, field, calendar)
        val container = filter.field.substringBefore('.', "")
        val key = filter.field.substringAfter('.')
        val jsonPath = "$.\"$key\""
        // An empty list is no answer, as a missing key is: no option chosen, no image
        val isList = (field.type == FieldType.CHOICE && ChoiceSettings.fromConfig(field.config).shape.isList) || field.type == FieldType.FILE ||
            (field.type == FieldType.REFERENCE && ReferenceTarget.isMultiple(field.config))

        // The value as SQL, with the arguments it binds itself
        val (expr, exprArgs) = valueExpr(filter.field)

        // A time of day is compared in the order of the user's day, both sides alike: with days
        // starting at 4:00, 1:30 is later than 23:00
        fun bound(v: Any): Any = when {
            field.type == FieldType.TIME -> calendar.minuteOfDay(v as String)!!
            v is Boolean -> if (v) 1 else 0
            else -> v
        }
        val compared = if (field.type == FieldType.TIME) calendar.minuteOfDaySql(clockMinutes(expr)) else expr
        // The minutes of an hour read its value four times, so its arguments come four times too
        val comparedArgs = if (field.type == FieldType.TIME) List(4) { exprArgs }.flatten() else exprArgs

        return when (filter.operator) {
            FilterOperator.ABSENT -> absent(expr, exprArgs, container, jsonPath, field, isList)
            FilterOperator.PRESENT -> absent(expr, exprArgs, container, jsonPath, field, isList)
                .let { SqlCondition("NOT (${it.clause})", it.args) }
            FilterOperator.BETWEEN -> (filter.value as List<*>).let { (low, high) ->
                SqlCondition("$compared BETWEEN ? AND ?", comparedArgs + bound(low!!) + bound(high!!))
            }
            FilterOperator.IN -> {
                val options = filter.value as List<*>
                val placeholders = options.joinToString(", ") { "?" }
                if (field.type == FieldType.REFERENCE) {
                    // One of the references of the list designates one of the things
                    val things = options.map { designates("json_each.value", "$", it as Reference) }
                    SqlCondition(
                        "EXISTS (SELECT 1 FROM json_each($container, ?) WHERE ${things.joinToString(" OR ") { "(${it.clause})" }})",
                        listOf(jsonPath) + things.flatMap { it.args }
                    )
                } else if (isList) {
                    SqlCondition(
                        "EXISTS (SELECT 1 FROM json_each($container, ?) WHERE json_each.value IN ($placeholders))",
                        listOf(jsonPath) + options.map { it as String }
                    )
                } else {
                    SqlCondition("$expr IN ($placeholders)", exprArgs + options.map { it as String })
                }
            }
            // lower() folds ASCII only: "É" and "é" stay apart
            FilterOperator.CONTAINS -> SqlCondition("instr(lower($expr), lower(?)) > 0", exprArgs + (filter.value as String))
            // A unique name is found as uniqueness compares it: the case and the spaces around not counted
            FilterOperator.EQUAL if field.config?.get(CoreFields.UNIQUE) == true ->
                SqlCondition("lower(trim($expr)) = lower(trim(?))", exprArgs + (filter.value as String))
            else -> if (field.type == FieldType.REFERENCE) designates(container, jsonPath, filter.value as Reference) else {
                SqlCondition("$compared ${filter.operator.key} ?", comparedArgs + bound(filter.value!!))
            }
        }
    }

    /**
     * The reference stored in [json] at [at] designates [thing], as SQL: by its id, unique across
     * kinds, and for a view's row by its view and its row too; a thing is none of its rows.
     */
    private fun designates(json: String, at: String, thing: Reference): SqlCondition {
        val same = SqlCondition("json_extract($json, ?) = ?", listOf("$at.id", thing.id!!))
        return if (thing.row == null) SqlCondition("${same.clause} AND json_extract($json, ?) IS NULL", same.args + "$at.row")
        else SqlCondition("${same.clause} AND json_extract($json, ?) = ? AND json_extract($json, ?) = ?", same.args + listOf("$at.view", thing.view!!, "$at.row", thing.row))
    }

    /**
     * The field has no answer: nothing stored, or what a form leaves when emptied, an empty text
     * or an empty list.
     */
    private fun absent(expr: String, args: List<Any>, container: String, jsonPath: String, field: FieldDefinition, isList: Boolean): SqlCondition = when {
        isList -> SqlCondition("COALESCE(json_array_length($container, ?), 0) = 0", listOf(jsonPath))
        field.type == FieldType.TEXT -> SqlCondition("$expr IS NULL OR $expr = ''", args + args)
        else -> SqlCondition("$expr IS NULL", args)
    }
}
