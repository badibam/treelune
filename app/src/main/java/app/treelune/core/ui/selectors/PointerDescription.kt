package app.treelune.core.ui.selectors

import app.treelune.core.conditions.Conditions
import app.treelune.core.ai.enrichments.PointerConfig
import app.treelune.core.ai.enrichments.PointerPlace
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.Durations
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FilterOperator
import app.treelune.core.selection.Edge
import app.treelune.core.selection.EntryPeriod
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.selection.TimePoint
import app.treelune.core.strings.StringsContext
import app.treelune.core.selection.RelativePeriod
import app.treelune.core.ui.components.generateRelativePeriodLabel
import app.treelune.core.utils.AppConfigManager
import app.treelune.core.utils.DateTimeConverter
import app.treelune.core.utils.DateUtils
import org.json.JSONArray
import org.json.JSONObject

/**
 * A pointer in words: the sentence under the selector's boxes that says what will go, the text
 * of its block in a message, and what the AI reads of it. The last two are written from the
 * stored pointer each time a message is read (EnrichmentText).
 */
object PointerDescription {

    /** The label of a condition. */
    fun operator(op: FilterOperator, s: StringsContext): String = s.shared("filter_op_${op.name.lowercase()}")

    private fun isDate(field: FieldDefinition) = field.type == FieldType.DATE || field.type == FieldType.DATETIME

    /** A stored value of [field] as text. */
    fun value(asked: FieldDefinition, value: Any?, s: StringsContext): String = valueOf(app.treelune.core.fields.ImageZoneField.asChoice(asked) { s.shared(it) }, value, s)

    private fun valueOf(field: FieldDefinition, value: Any?, s: StringsContext): String = when {
        value == null -> s.shared("label_no_value")
        value is List<*> && field.type.hasOptions -> {
            val choice = ChoiceSettings.fromConfig(field.config)
            value.joinToString(", ") { choice.labelOf(it.toString()) }
        }
        field.type.hasOptions -> ChoiceSettings.fromConfig(field.config).labelOf(value.toString())
        // A date resolved at each send: now, or a side of a period relative to it
        isDate(field) && TimePoint.isRelative(value) -> relative(TimePoint.read(value) { s.shared(it) }, s)
        field.type == FieldType.DURATION && value is Number -> Durations.format(value.toLong(), field.config, s)
        field.type == FieldType.DATETIME && value is Number -> DateUtils.formatFullDateTime(value.toLong())
        field.type == FieldType.BOOLEAN -> s.shared(if (value == true) "label_yes" else "label_no")
        field.type == FieldType.TEXT -> s.shared("quoted").format(value)
        value is Double && value % 1.0 == 0.0 -> value.toLong().toString()
        else -> value.toString()
    }

    /** One filter: "Duration < 6 h", "Place is one of Home, Work", "Mood no answer". */
    fun filter(filter: JSONObject, fields: Map<String, FieldDefinition>, s: StringsContext, self: app.treelune.core.terms.SelfTerms.SelfKeys? = null): String {
        val path = Conditions.fieldOf(filter) ?: ""
        // A part of a date is named and shown as a field of its own: « Date › day of the week is one of Sunday »
        val field = try { Conditions.leftField(filter, fields) { s.shared(it) } } catch (e: IllegalArgumentException) { null }
        val op = FilterOperator.of(filter.optString(Conditions.OP))
        val label = field?.displayName ?: path
        // A value of the element judged, named as the screen names it
        (filter.optJSONObject(Conditions.RIGHT))?.takeIf { it.has(app.treelune.core.terms.Term.SELF) }?.let { json ->
            val term = app.treelune.core.terms.Term.Self(json.optString(app.treelune.core.terms.Term.SELF), json.optString(app.treelune.core.terms.Term.SELF_TYPE).takeIf { it.isNotEmpty() })
            val name = self?.fieldOf(term)?.displayName ?: term.key
            return "$label ${op?.let { operator(it, s) } ?: filter.optString(Conditions.OP)} ${listOfNotNull(self?.name, name).joinToString(" ${s.shared("settings_path_separator")} ")}"
        }
        val right = Conditions.right(filter)
        if (field == null || op == null || right is Conditions.Right.NotWritten) return "$label ${filter.optString(Conditions.OP)} ${filter.opt(Conditions.RIGHT) ?: ""}".trim()
        val raw = (right as? Conditions.Right.Written)?.value
        return when (op) {
            FilterOperator.ABSENT, FilterOperator.PRESENT -> "$label ${operator(op, s)}"
            FilterOperator.BETWEEN -> {
                val bounds = raw as? JSONArray
                val low = bounds?.opt(0)?.let { value(field, it, s) } ?: "?"
                val high = bounds?.opt(1)?.let { value(field, it, s) } ?: "?"
                s.shared("filter_between").format(label, low, high)
            }
            FilterOperator.IN -> "$label ${operator(op, s)} ${value(field, (raw as? JSONArray)?.let { a -> (0 until a.length()).map { a.get(it) } }, s)}"
            else -> dateBound(field, op, raw, s)?.let { "$label $it" } ?: "$label ${operator(op, s)} ${value(field, raw, s)}"
        }
    }

    /**
     * The period in words, or null when it has no bound. A relative bound says which side of its
     * period: "between the start of “2 days before” and the end of “the same day”". Now and a
     * date are said as they are.
     */
    fun period(period: EntryPeriod, s: StringsContext): String? {
        val start = period.start?.let { relative(it, s) }
        val end = period.end?.let { relative(it, s) }
        return when {
            start != null && end != null -> s.shared("ai_enrichment_pointer_period_range").format(start, end)
            start != null -> s.shared("filter_date_from").format(start)
            end != null -> s.shared("filter_date_until").format(end)
            else -> null
        }
    }

    /** One side of a period named by [label]: its start, or its end. */
    private fun side(label: String, end: Boolean, s: StringsContext): String =
        s.shared(if (end) "period_bound_end" else "period_bound_start").format(label.replaceFirstChar { it.lowercase() })

    /**
     * A date in words: the reference itself ("the moment itself": a date resolved later is one
     * with a reference), the side of the period a relative one stands on, or a fixed one as it
     * reads ("15/09/2026 08:00" for milliseconds, the day as stored otherwise).
     */
    private fun relative(point: TimePoint, s: StringsContext): String = when (point) {
        TimePoint.Now -> s.shared("instant_mode_reference").lowercase()
        is TimePoint.Relative -> side(generateRelativePeriodLabel(RelativePeriod(point.offset, point.unit), s), point.edge == Edge.END, s)
        is TimePoint.Shift -> app.treelune.core.ui.components.shiftLabel(point, s).replaceFirstChar { it.lowercase() }
        is TimePoint.DayTime -> app.treelune.core.ui.components.dayTimeLabel(point, s).replaceFirstChar { it.lowercase() }
        is TimePoint.Fixed -> (point.value as? Number)?.let { DateUtils.formatFullDateTime(it.toLong()) } ?: point.value.toString()
    }

    /** A date filter's bound in words ("since the start of “yesterday”"), or null when the filter is not one. */
    private fun dateBound(field: FieldDefinition, op: FilterOperator, raw: Any?, s: StringsContext): String? {
        val key = when (op) {
            FilterOperator.GREATER_OR_EQUAL -> "filter_date_from"
            FilterOperator.LESS -> "filter_date_before"
            FilterOperator.GREATER -> "filter_date_after"
            FilterOperator.LESS_OR_EQUAL -> "filter_date_until"
            else -> return null
        }
        if (!isDate(field) || raw == null) return null
        return s.shared(key).format(value(field, raw, s))
    }

    /** What narrows the entries, in words: the period, then each condition, then the fields kept. */
    fun narrowing(draft: SelectionDraft, fields: Map<String, FieldDefinition>, s: StringsContext, self: app.treelune.core.terms.SelfTerms.SelfKeys? = null): List<String> = buildList {
        period(draft.period, s)?.let { add(it) }
        for (i in 0 until draft.filters.length()) add(filter(draft.filters.getJSONObject(i), fields, s, self))
        draft.fields?.let { kept -> add(s.shared("pointer_part_fields").format(fieldLabels(fields).let { labels -> kept.joinToString(", ") { labels[it] ?: it } })) }
    }

    /** The name of the place the selection reached, an entry's tool for its config. */
    private fun targetName(draft: SelectionDraft): String = draft.tool?.name ?: draft.variable?.name ?: draft.zone?.name ?: ""

    /**
     * The sentence that says what the pointer will send: a mention alone, a mention of the
     * entries narrowed (which the AI may then read), or what is attached.
     */
    fun summary(selection: PointerSelection, fields: Map<String, FieldDefinition>, s: StringsContext): String {
        val name = targetName(selection.draft)
        val narrowing = narrowing(selection.draft, fields, s)
        // A variable: its value at the instant, or its values over the period, and its definition
        if (selection.draft.level == ReferenceKind.VARIABLE) {
            val value = selection.at?.let { s.shared("pointer_part_value").format(name, relative(it, s)) }
                ?: (listOf(s.shared("pointer_part_values").format(name)) + narrowing).joinToString(", ")
            return if (!selection.config && !selection.entries) s.shared("pointer_summary_mention_entries").format(value)
                else s.shared("pointer_summary_attached").format(listOfNotNull(
                    s.shared("pointer_part_definition").format(name).takeIf { selection.config }, value.takeIf { selection.entries }).joinToString(" ; "))
        }
        val entries = selection.draft.entry?.let { s.shared("pointer_part_entry").format(it.name) }
            ?: (listOf(s.shared("pointer_part_entries").format(name)) + narrowing).joinToString(", ")
        return when {
            !selection.config && !selection.entries && narrowing.isEmpty() -> s.shared("pointer_summary_mention")
            !selection.config && !selection.entries -> s.shared("pointer_summary_mention_entries").format(entries)
            else -> s.shared("pointer_summary_attached").format(listOfNotNull(
                s.shared("pointer_part_config").format(name).takeIf { selection.config },
                entries.takeIf { selection.entries }
            ).joinToString(" ; "))
        }
    }

    /**
     * The text of a pointer's block: the kind and the name of its target as it is now ([place],
     * null once deleted, a tool with its type), then what goes with it and what narrows it.
     */
    fun block(pointer: PointerConfig, place: PointerPlace?, s: StringsContext): String {
        val kind = s.shared(when (pointer.target.kind) {
            ReferenceKind.TOOL_INSTANCE -> "ai_enrichment_pointer_tool"
            ReferenceKind.ENTRY -> "ai_enrichment_pointer_entry"
            ReferenceKind.VARIABLE -> "ai_enrichment_pointer_variable"
            else -> "ai_enrichment_pointer_zone"
        })
        val name = when {
            place == null -> s.shared("pointer_target_deleted")
            place.typeName != null -> "${place.name} (${place.typeName})"
            else -> place.name
        }
        if (pointer.target.kind == ReferenceKind.VARIABLE) return listOfNotNull(
            "$kind : $name",
            s.shared("ai_enrichment_pointer_context_definition").takeIf { pointer.config },
            if (pointer.isValue) s.shared(if (pointer.entries) "ai_enrichment_pointer_value" else "ai_enrichment_pointer_value_mention").format(relative(pointer.at!!, s))
                else s.shared(if (pointer.entries) "ai_enrichment_pointer_series" else "ai_enrichment_pointer_series_mention").format(period(pointer.selection.period, s) ?: ""),
            s.shared("ai_values_filtered").takeIf { pointer.selection.filters.length() > 0 }
        ).joinToString(", ")
        return listOfNotNull(
            "$kind : $name",
            pointer.selection.view?.let { place?.views?.get(it) ?: it },
            s.shared("ai_enrichment_pointer_context_config").takeIf { pointer.config },
            s.shared("ai_enrichment_pointer_context_data").takeIf { pointer.entries },
            s.shared("ai_period_filtered").takeIf { !pointer.selection.period.isEmpty },
            s.shared("ai_values_filtered").takeIf { pointer.selection.filters.length() > 0 }
        ).joinToString(", ")
    }

    /**
     * What the AI reads of a pointer: the block's text with the target's id, and, for entries
     * narrowed but not attached, how to read them, for the AI to run if it needs to: a tool's
     * query, or a zone's period, to read each of its tools with. [fields] are the tool's, which
     * say how each filter's value is written for the AI.
     */
    fun prompt(pointer: PointerConfig, place: PointerPlace?, fields: Map<String, FieldDefinition>, s: StringsContext): String {
        val base = "${block(pointer, place, s)} (id = ${pointer.target.id})"
        if (place == null || !pointer.isMention || !(pointer.narrowed || pointer.isValue)) return base
        val zone = AppConfigManager.getDateTimeConfig().getZoneId()
        // Instants and durations as the AI writes them, ISO 8601, by the type of their field;
        // a relative date is written as it is stored
        fun model(type: FieldType?, value: Any?): Any? = when {
            value is JSONArray -> JSONArray((0 until value.length()).map { model(type, value.get(it)) })
            value is Number && type == FieldType.DATETIME -> DateTimeConverter.timestampToISO(value.toLong(), zone)
            value is Number && type == FieldType.DURATION -> java.time.Duration.ofMillis(value.toLong()).toString()
            else -> value
        }
        val selection = pointer.selection
        val period = selection.period.toJson().let { json ->
            JSONObject().apply { for (key in json.keys()) put(key, model(FieldType.DATETIME, json.get(key))) }
        }
        if (pointer.target.kind == ReferenceKind.ZONE) return "$base — ${s.shared("pointer_prompt_zone_period").format(period.toString())}"
        val filters = JSONArray((0 until selection.filters.length()).map { i ->
            val filter = selection.filters.getJSONObject(i)
            val path = Conditions.fieldOf(filter)
            // A part of a date (a weekday, a time of day) is written as stored, never as an instant
            val type = if (Conditions.partOf(filter) != null) null else fields[path]?.type ?: FieldType.DATETIME.takeIf { path == "timestamp" }
            Conditions.withValues(filter) { model(type, it) }
        })
        if (pointer.target.kind == ReferenceKind.VARIABLE) {
            val reading = JSONObject(pointer.reading(place.name))
            if (pointer.isValue) reading.put("at", JSONArray().put(model(FieldType.DATETIME, pointer.at!!.toJson())))
            else {
                reading.put("period", period)
                if (filters.length() > 0) reading.put("filters", filters)
            }
            return "$base — ${s.shared("pointer_prompt_reading").format(JSONObject().put("type", "READING").put("params", reading).toString())}"
        }
        val query = JSONObject().put("type", "TOOL_DATA").put("params", JSONObject().apply {
            put("id", pointer.target.id)
            selection.view?.let { put("view", it) }
            if (period.length() > 0) put("period", period)
            if (filters.length() > 0) put("filters", filters)
            selection.fields?.let { put("fields", JSONArray((listOf("id") + it).distinct())) }
        })
        return "$base — ${s.shared("pointer_prompt_query").format(query.toString())}"
    }
}
