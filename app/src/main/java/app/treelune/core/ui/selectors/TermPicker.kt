package app.treelune.core.ui.selectors

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldInput
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.reading.Reduction
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.StringsContext
import app.treelune.core.terms.Draw
import app.treelune.core.terms.Term
import app.treelune.core.ui.UI
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject

/**
 * The Terme brick's selector (docs/BRICKS.md): a constant, a variable, a reading, or a value of
 * the element the context computes for, offered under its name (« Cette étape ») when [where]
 * declares one; [term] in its stored form (Term). The constant is entered as [constantField], the type the context reads it as
 * (a number in a formula, the field on the other side of a condition); a variable is designated
 * as a thing, reached in its zone. A file's term (a FILE [constantField]) is a fixed value, the
 * files added or copied once from another entry, or a field of one entry followed, read again at
 * each use: its reading is that field, reached through the browser.
 *
 * @param kinds The kinds the context takes (a chart's grid reads, and has no constant); a term
 *   of none yet starts as the first of them. A value drawn at random (DRAW) is offered only where
 *   the context names it and [constantField]'s type is one that can be drawn (FieldDraw)
 * @param instants Whether a constant may also be a relative date, placed against the context's
 *   reference ([where]'s): a variable's formula, which subtracts instants (« bedtime − 22:00 of
 *   the day read »)
 * @param row The fields of the thing judged, by path, a side of a condition may name
 *   (`{"field": path}`): a row's (a chart's layer, a readout's colour), offered first; null where
 *   there is none. A condition's side, never a term: Condition.Side.Field
 * @param parts Whether a date or an instant of [row] may be read by a part of it (FieldPart)
 */
@Composable
fun TermPicker(term: JSONObject, constantField: FieldDefinition, onChange: (JSONObject) -> Unit, s: StringsContext, where: ReadingContext,
               kinds: Set<Term.Kind> = Term.Kind.entries.toSet() - Term.Kind.DRAW, instants: Boolean = false,
               row: Map<String, FieldDefinition>? = null, parts: Boolean = false) {
    val context = LocalContext.current
    val file = constantField.type == FieldType.FILE
    val self = where.self?.takeIf { Term.Kind.SELF in kinds && !file }
    val offered = listOfNotNull((FIELD to s.shared("condition_kind_field")).takeIf { !row.isNullOrEmpty() }) +
        (listOf(READING to s.shared(if (file) "term_follow_field" else "variable_term_reading"), CONSTANT to s.shared("variable_term_constant"), VARIABLE to s.shared("variable_term_variable"), DRAW to s.shared("variable_term_draw"))
        .filter { (key, _) -> key != DRAW || app.treelune.core.terms.FieldDraw.takes(constantField) }
        .filter { (key, _) -> kinds.any { it.key == key } } + listOfNotNull(self?.let { SELF to it.name }))
    val kind = offered.firstOrNull { term.has(it.first) }?.first ?: if (kinds.contains(Term.Kind.CONSTANT)) CONSTANT else offered.first().first
    if (offered.size > 1) UI.FormSelection(label = s.shared("variable_term_kind"), options = offered.map { it.second }, selected = offered.first { it.first == kind }.second, onSelect = { label ->
        onChange(fresh(offered.first { it.second == label }.first, constantField))
    }, required = true)
    // A term of none of the kinds offered yet shows as the one it starts as, written once chosen
    val shown = if (term.has(kind)) term else fresh(kind, constantField)
    when (kind) {
        CONSTANT -> if (instants) NumberOrInstant(shown, constantField, s, where, onChange) else FieldInput(
            constantField.copy(displayName = s.shared("variable_value")),
            JsonUtils.toValue(shown.opt(CONSTANT)?.takeIf { it != JSONObject.NULL }),
            { value -> onChange(if (value == null) JSONObject().put(CONSTANT, JSONObject.NULL) else Term.Constant(value).toJson()) },
            context, required = true
        )
        VARIABLE -> VariableValuePicker(shown, s, onChange)
        SELF -> SelfValuePicker(shown, self!!, s, onChange)
        DRAW -> DrawPicker(shown.getJSONObject(DRAW), constantField, s) { onChange(JSONObject().put(DRAW, it)) }
        FIELD -> RowFieldPicker(shown, row!!, parts, s, onChange)
        else -> if (file) FollowedField(shown.getJSONObject(READING), constantField, s) { onChange(JSONObject().put(READING, it)) }
            else ReadingPicker(shown.getJSONObject(READING), s, where) { onChange(JSONObject().put(READING, it)) }
    }
}

/**
 * A constant of a formula, a number or a relative date (TimePoint), [term] in its stored form:
 * the date placed against [where]'s reference, its kinds those of a bound, a time of the app's
 * day included (« the same day at 22:00 »).
 */
@Composable
private fun NumberOrInstant(term: JSONObject, number: FieldDefinition, s: StringsContext, where: ReadingContext, onChange: (JSONObject) -> Unit) {
    val context = LocalContext.current
    val value = JsonUtils.toValue(term.opt(CONSTANT)?.takeIf { it != JSONObject.NULL })
    val instant = app.treelune.core.selection.TimePoint.isRelative(value)
    val kinds = listOf(false to s.shared("variable_constant_number"), true to s.shared("variable_constant_instant"))
    UI.FormSelection(label = s.shared("variable_constant_kind"), options = kinds.map { it.second }, selected = kinds.first { it.first == instant }.second, onSelect = { label ->
        val chosen = kinds.first { it.second == label }.first
        if (chosen != instant) onChange(Term.Constant(if (chosen) JsonUtils.toValue(app.treelune.core.selection.TimePoint.Relative(
            app.treelune.core.selection.PeriodType.DAY, 0, app.treelune.core.selection.Edge.START).toJson())!! else 0).toJson())
    }, required = true)
    if (instant) {
        UI.Text(text = s.shared("instant_reference").format(where.reference), type = app.treelune.core.ui.TextType.CAPTION)
        app.treelune.core.ui.components.InstantPicker(
            label = "",
            value = app.treelune.core.selection.TimePoint.read(value!!) { s.shared(it) },
            onChange = { point -> point?.let { onChange(Term.Constant(JsonUtils.toValue(it.toJson())!!).toJson()) } },
            precision = FieldType.DATETIME,
            hasReference = true,
            required = true,
            relativeOnly = true
        )
    } else FieldInput(number.copy(displayName = s.shared("variable_value")), value, { v -> onChange(Term.Constant(v ?: 0).toJson()) }, context, required = true)
}

/**
 * A field of one entry a file's term follows, [reading] in its stored form: what it follows,
 * named as it is now or said deleted (references.names), and the button that picks another among
 * the file fields of a single file of the kinds [value] takes.
 */
@Composable
private fun FollowedField(reading: JSONObject, value: FieldDefinition, s: StringsContext, onChange: (JSONObject) -> Unit) {
    val context = LocalContext.current
    var picking by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val followed = reading.optJSONObject("selection")?.optJSONObject("target")?.let { target ->
        app.treelune.core.selection.Reference.fromJson(target).takeIf { it.kind == ReferenceKind.ENTRY }
            ?.let { it.copy(field = reading.optString("field").takeIf { f -> f.isNotEmpty() }) }
    }
    var name by androidx.compose.runtime.remember(followed) { androidx.compose.runtime.mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(followed) {
        name = followed?.takeIf { it.field != null }?.let { reference ->
            try {
                when (val named = app.treelune.core.fields.loadReferenceNames(listOf(reference), context)[reference]) {
                    is app.treelune.core.fields.ReferenceName.Named -> s.shared("term_follows").format(named.name)
                    else -> s.shared("term_source_deleted")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                app.treelune.core.utils.LogManager.ui("FollowedField: ${e.message}", "ERROR")
                null
            }
        }
    }
    name?.let { UI.Text(it, app.treelune.core.ui.TextType.BODY) }
    UI.ActionButton(action = app.treelune.core.ui.ButtonAction.SELECT, onClick = { picking = true })
    if (picking) {
        val takes = app.treelune.core.fields.FileField.kinds(value.config)
        EntryFieldPicker(
            title = s.shared("term_follow_pick"),
            accepts = { it.type == FieldType.FILE && Reduction.forField(it).isNotEmpty() && app.treelune.core.fields.FileField.kinds(it.config).all { kind -> kind in takes } },
            onDismiss = { picking = false },
            onPick = { picked ->
                picking = false
                onChange(JSONObject()
                    .put("selection", JSONObject().put("target", app.treelune.core.selection.Reference(ReferenceKind.ENTRY, picked.id).toJson()))
                    .put("field", picked.field)
                    .put("reduction", Reduction.FIRST.name))
            }
        )
    }
}

/**
 * A variable's value as a term (`{"variable": id, "value": key}`): the variable, then, for one of
 * several values, which of them; a variable of one value names its only one as soon as it is chosen.
 */
@Composable
internal fun VariableValuePicker(term: JSONObject, s: StringsContext, onChange: (JSONObject) -> Unit) {
    val context = LocalContext.current
    val id = term.optString(VARIABLE).takeIf { it.isNotEmpty() }
    // The values of the variable chosen, key to label, in their order
    var values by androidx.compose.runtime.remember(id) { androidx.compose.runtime.mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(id) {
        if (id == null) return@LaunchedEffect
        val result = app.treelune.core.coordinator.Coordinator(context).processUserAction("variables.get", mapOf("variable_id" to id))
        val variable = result.data?.get("variable") as? Map<*, *> ?: return@LaunchedEffect
        values = (((variable["definition"] as? Map<*, *>)?.get(app.treelune.core.variables.VariableDefinition.VALUES)) as? List<*>).orEmpty()
            .filterIsInstance<Map<*, *>>().mapNotNull { v -> (v["key"] as? String)?.let { it to ((v["label"] as? String) ?: it) } }
        // One value: named at once
        values.singleOrNull()?.let { (key, _) -> if (term.optString(Term.VARIABLE_VALUE) != key) onChange(JSONObject().put(VARIABLE, id).put(Term.VARIABLE_VALUE, key)) }
    }
    FieldInput(
        FieldDefinition(VARIABLE, s.shared("variable_term_variable"), null, FieldType.REFERENCE, false,
            mapOf(ReferenceTarget.TARGET to mapOf(ReferenceTarget.KINDS to listOf(ReferenceKind.VARIABLE.name)))),
        id?.let { mapOf("kind" to ReferenceKind.VARIABLE.name, "id" to it) },
        { value -> onChange(JSONObject().put(VARIABLE, ReferenceTarget.referenceOf(value)?.id ?: "")) },
        context, required = true
    )
    if (id != null && values.size > 1) UI.FormSelection(
        label = s.shared("variable_term_value"),
        options = values.map { it.second },
        selected = values.firstOrNull { it.first == term.optString(Term.VARIABLE_VALUE) }?.second ?: "",
        onSelect = { label -> values.firstOrNull { it.second == label }?.let { (key, _) -> onChange(JSONObject().put(VARIABLE, id).put(Term.VARIABLE_VALUE, key)) } },
        required = true
    )
}

/**
 * A value of the element as a term (`{"self": key, "type"?}`): one of those [keys] declares, by
 * the name the screen gives it; none chosen yet, the first.
 */
@Composable
internal fun SelfValuePicker(term: JSONObject, keys: app.treelune.core.terms.SelfTerms.SelfKeys, s: StringsContext, onChange: (JSONObject) -> Unit) {
    if (keys.keys.isEmpty()) return
    val current = Term.Self(term.optString(SELF), term.optString(Term.SELF_TYPE).takeIf { it.isNotEmpty() })
    val chosen = keys.keys.firstOrNull { it.first == current } ?: keys.keys.first()
    // Shown as chosen, written as chosen
    if (chosen.first != current) androidx.compose.runtime.SideEffect { onChange(chosen.first.toJson()) }
    UI.FormSelection(
        label = s.shared("variable_term_self_value"),
        options = keys.keys.map { it.second.displayName },
        selected = chosen.second.displayName,
        onSelect = { label -> keys.keys.firstOrNull { it.second.displayName == label }?.let { onChange(it.first.toJson()) } },
        required = true
    )
}

/**
 * A field of the thing judged as a side (`{"field": path, "part"?}`), one of [row]; a date or an
 * instant read whole, or with [parts] by its weekday or its time of day (FieldPart).
 */
@Composable
private fun RowFieldPicker(side: JSONObject, row: Map<String, FieldDefinition>, parts: Boolean, s: StringsContext, onChange: (JSONObject) -> Unit) {
    val path = side.optString(FIELD).takeIf { it.isNotEmpty() }
    val part = side.optString(app.treelune.core.fields.FieldPart.KEY).takeIf { it.isNotEmpty() }
    FieldPicker(
        label = s.shared("pointer_filter_field"),
        fields = row,
        selected = path?.let { FieldPick.Path(it) },
        onSelect = { pick -> onChange(JSONObject().put(FIELD, (pick as FieldPick.Path).path)) }
    )
    val whole = path?.let { row[it] } ?: return
    val offered = if (parts) app.treelune.core.fields.FieldPart.offeredBy(whole.type) else emptyList()
    if (offered.isEmpty()) return
    val labels = listOf(s.shared("filter_part_whole")) + offered.map { s.shared("filter_part_${it.name.lowercase()}") }
    UI.FormSelection(
        label = s.shared("filter_part"),
        options = labels,
        selected = labels[part?.let { name -> offered.indexOfFirst { it.name == name } + 1 } ?: 0],
        onSelect = { label ->
            val chosen = offered.getOrNull(labels.indexOf(label) - 1)
            onChange(JSONObject().put(FIELD, path).apply { chosen?.let { put(app.treelune.core.fields.FieldPart.KEY, it.name) } })
        },
        required = true
    )
}

/**
 * A value drawn at random for [field] (FieldDraw), [draw] in its stored form: two values entered as
 * the field enters its own, both included, and a step if one is wanted; or the options drawn among,
 * ticked. It is drawn at each run, which the line under it says.
 */
@Composable
private fun DrawPicker(draw: JSONObject, asked: FieldDefinition, s: StringsContext, onChange: (JSONObject) -> Unit) {
    val field = app.treelune.core.fields.ImageZoneField.asChoice(asked) { s.shared(it) }
    val context = LocalContext.current
    if (field.type.hasOptions) {
        val choice = app.treelune.core.fields.ChoiceSettings.fromConfig(field.config)
        val picked = draw.optJSONArray(Draw.ONE_OF)?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty()
        choice.options.forEach { option ->
            UI.Checkbox(checked = option in picked, onCheckedChange = { on ->
                // In the order of the options; the last one ticked stays
                val next = choice.options.filter { if (it == option) on else it in picked }
                if (next.isNotEmpty()) onChange(JSONObject().put(Draw.ONE_OF, org.json.JSONArray(next)))
            }, label = choice.labelOf(option))
        }
    } else {
        fun bound(i: Int): Any? = JsonUtils.toValue(draw.optJSONArray(Draw.BETWEEN)?.opt(i)?.takeIf { it != JSONObject.NULL })
        fun with(change: JSONObject.() -> Unit) = onChange(JSONObject(draw.toString()).apply(change))
        listOf("background_draw_from", "background_draw_to").forEachIndexed { i, label ->
            FieldInput(field.copy(displayName = s.shared(label)), bound(i), { value ->
                with { put(Draw.BETWEEN, org.json.JSONArray().apply { (0..1).forEach { put(it, (if (it == i) value else bound(it)) ?: JSONObject.NULL) } }) }
            }, context, required = true)
        }
        FieldInput(stepField(field, s.shared("background_draw_step")), JsonUtils.toValue(draw.opt(Draw.STEP)), { value ->
            with { if (value == null) remove(Draw.STEP) else put(Draw.STEP, value) }
        }, context)
    }
    UI.Text(s.shared("draw_each_run"), app.treelune.core.ui.TextType.CAPTION)
}

/** What the step of a draw for [field] is entered as: a duration where its values are times, days for a date, a number as precise as its own otherwise. */
private fun stepField(field: FieldDefinition, label: String): FieldDefinition {
    val config: Map<String, Any> = when {
        field.type == FieldType.DURATION -> field.config.orEmpty()
        app.treelune.core.terms.FieldDraw.stepsInTime(field.type) -> mapOf(app.treelune.core.fields.DurationUnits.KEY to app.treelune.core.fields.DurationUnits.HOUR_MINUTE.name)
        field.type == FieldType.SCALE -> mapOf("decimals" to app.treelune.core.ui.SliderSteps.decimals(0.0, (field.config?.get("step") as? Number)?.toDouble() ?: 1.0))
        field.type == FieldType.DATE -> mapOf("decimals" to 0)
        else -> mapOf("decimals" to ((field.config?.get("decimals") as? Number) ?: 0))
    }
    return FieldDefinition("step", label, null, if (app.treelune.core.terms.FieldDraw.stepsInTime(field.type)) FieldType.DURATION else FieldType.NUMERIC, false, config)
}

/** A term of [kind] with nothing chosen yet, for a value of [field]: a draw among every option of a choice, over a whole scale. */
private fun fresh(kind: String, field: FieldDefinition): JSONObject = when (kind) {
    DRAW -> JSONObject().put(DRAW, when (field.type) {
        FieldType.CHOICE, FieldType.IMAGE_ZONE -> JSONObject().put(Draw.ONE_OF, org.json.JSONArray(app.treelune.core.terms.FieldDraw.options(field)))
        FieldType.SCALE -> JSONObject().put(Draw.BETWEEN, org.json.JSONArray().put(field.config?.get("min") ?: 0).put(field.config?.get("max") ?: 10))
        else -> JSONObject().put(Draw.BETWEEN, org.json.JSONArray().put(JSONObject.NULL).put(JSONObject.NULL))
    })
    READING -> JSONObject().put(READING, JSONObject().put("selection", JSONObject()).put("reduction", Reduction.COUNT.name))
    VARIABLE -> JSONObject().put(VARIABLE, "")
    SELF -> JSONObject().put(SELF, "")
    FIELD -> JSONObject().put(FIELD, "")
    else -> JSONObject().put(CONSTANT, JSONObject.NULL)
}

private const val READING = "reading"
private const val DRAW = Term.DRAW
private const val FIELD = app.treelune.core.conditions.Conditions.FIELD
private const val CONSTANT = "constant"
private const val VARIABLE = "variable"
private val SELF = Term.SELF
