package app.treelune.core.ui.selectors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.conditions.Conditions
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.EntryFilters
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldInput
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FilterOperator
import app.treelune.core.selection.EntryPeriod
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.PeriodPicker
import app.treelune.core.utils.JsonUtils
import app.treelune.core.utils.LogManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Condition brick's selector (docs/BRICKS.md), for a condition put on each entry of a tool: a
 * field on the left (FieldPicker), the operators its type takes (EntryFilters.operatorsFor), and
 * the value entered with the field's own input. A date field is given a period instead, with the
 * period picker: its start and its end, relative to [reference] when the context has one. A text
 * field also offers the values its entries hold, the most frequent first. A date or an instant may
 * be read whole or by a part of it (FieldPart): its weekday, chosen among the days, or its time of
 * day, each then compared as a field of that type, or its day of the year, given a period as a
 * whole date is, both its bounds set (« tomorrow », « the next 7 days »). A number or a duration
 * compared may be compared with a variable or a reading instead (TermPicker), read once where the
 * entries are read (FilterTerms).
 *
 * [draft] is the condition being written, in its stored form (Conditions), or for a period
 * `{"left": {"field"}, "period"}`; [conditions] turns it into the conditions it stands for.
 *
 * @param fields The tool's fields a condition may name, by path
 */
@Composable
fun ConditionPicker(
    toolInstanceId: String,
    fields: Map<String, FieldDefinition>,
    draft: JSONObject,
    onDraft: (JSONObject) -> Unit,
    reference: String?,
    s: StringsContext
) {
    val path = Conditions.fieldOf(draft)
    val whole = path?.let { fields[it] }
    // A part of a date is a field of its own type, the rest of the picker working on it
    val part = Conditions.partOf(draft)
    val field = whole?.let { w -> part?.let { name -> runCatching { app.treelune.core.fields.FieldPart.read(name, w, path) { k -> s.shared(k) }.second }.getOrNull() } ?: w }
    val op = FilterOperator.of(draft.optString(Conditions.OP))
    val isDate = field?.type == FieldType.DATE || field?.type == FieldType.DATETIME
    val period = draft.optJSONObject(PERIOD)?.let { EntryPeriod.fromJson(it) { key -> s.shared(key) } }
    // The value as written so far: a pair of bounds keeps the one set while the other is not
    val value: Any? = when (val right = draft.opt(Conditions.RIGHT)) {
        is JSONArray -> JSONArray((0 until right.length()).map { (right.opt(it) as? JSONObject)?.opt(Conditions.CONSTANT) ?: JSONObject.NULL })
        is JSONObject -> right.opt(Conditions.CONSTANT)?.takeIf { it != JSONObject.NULL }
        else -> null
    }

    FieldPicker(
        label = s.shared("pointer_filter_field"),
        // Computed at each read, no query can filter on them
        fields = fields.filterKeys { !it.startsWith("${app.treelune.core.fields.ComputedFields.KEY}.") },
        selected = path?.let { FieldPick.Path(it) },
        onSelect = { pick -> onDraft(JSONObject().put(Conditions.LEFT, JSONObject().put(Conditions.FIELD, (pick as FieldPick.Path).path))) }
    )
    if (whole == null || field == null) return

    // What is read of a date or an instant: the whole of it, its weekday, its time of day
    val parts = app.treelune.core.fields.FieldPart.offeredBy(whole.type)
    if (parts.isNotEmpty()) {
        val partLabels = listOf(s.shared("filter_part_whole")) + parts.map { s.shared("filter_part_${it.name.lowercase()}") }
        UI.FormSelection(
            label = s.shared("filter_part"),
            options = partLabels,
            selected = partLabels[part?.let { name -> parts.indexOfFirst { it.name == name } + 1 } ?: 0],
            onSelect = { label ->
                val chosen = parts.getOrNull(partLabels.indexOf(label) - 1)
                onDraft(JSONObject().put(Conditions.LEFT, JSONObject().put(Conditions.FIELD, path).apply { chosen?.let { put(app.treelune.core.fields.FieldPart.KEY, it.name) } }))
            },
            required = true
        )
    }

    // A date takes a period, or no answer, or an answer
    val ops = if (isDate) listOf(FilterOperator.ABSENT, FilterOperator.PRESENT) else EntryFilters.operatorsFor(field).toList()
    val periodLabel = s.shared("filter_op_period")
    val labels = (if (isDate) listOf(periodLabel) else emptyList()) + ops.map { PointerDescription.operator(it, s) }
    UI.FormSelection(
        label = s.shared("pointer_filter_condition"),
        options = labels,
        selected = when {
            period != null -> periodLabel
            else -> op?.let { PointerDescription.operator(it, s) } ?: ""
        },
        onSelect = { label ->
            onDraft(
                if (label == periodLabel) Conditions.onField(path, "", null, part).apply { remove(Conditions.OP) }.put(PERIOD, EntryPeriod().toJson())
                else Conditions.onField(path, ops.first { PointerDescription.operator(it, s) == label }.key, null, part)
            )
        },
        required = true
    )
    if (period != null) {
        // Another field starts a new period: the pickers keep no mode of the one before
        key(path) {
            PeriodPicker(period, { next -> onDraft(JSONObject(draft.toString()).put(PERIOD, next.toJson())) }, field.type, reference)
        }
        return
    }
    // Where the tool being configured reads itself, the value may be one of the element judged
    val own = LocalSelfTool.current?.keys?.let { keys -> keys.copy(keys = keys.keys.filter { (_, of) -> comparable(field, of) }) }?.takeIf { it.keys.isNotEmpty() && op != null && op in SELF_OPERATORS }
    val reads = op != null && readsTerm(field, op)
    val compared = draft.optJSONObject(Conditions.RIGHT)
    if (own != null && !reads) {
        val labels = listOf(s.shared("variable_term_constant"), own.name)
        val bySelf = compared?.has(app.treelune.core.terms.Term.SELF) == true
        UI.FormSelection(label = s.shared("variable_term_kind"), options = labels, selected = labels[if (bySelf) 1 else 0], onSelect = { label ->
            onDraft(JSONObject(draft.toString()).apply { if (label == own.name) put(Conditions.RIGHT, JSONObject().put(app.treelune.core.terms.Term.SELF, "")) else remove(Conditions.RIGHT) })
        }, required = true)
        if (bySelf) return SelfValuePicker(compared!!, own, s) { term -> onDraft(JSONObject(draft.toString()).put(Conditions.RIGHT, term)) }
    }
    if (reads) {
        // A value written, a variable or a reading
        TermPicker(draft.optJSONObject(Conditions.RIGHT) ?: JSONObject(), field,
            { term -> onDraft(JSONObject(draft.toString()).put(Conditions.RIGHT, term)) }, s, ReadingContext(reference ?: "", perEntry = false, self = own))
    } else if (op != null) {
        fun setValue(next: Any?) = onDraft(Conditions.onField(path, op.key, next, part))
        ValueInput(field, op, value, ::setValue)
        if (field.type == FieldType.TEXT && (op == FilterOperator.CONTAINS || op == FilterOperator.EQUAL)) {
            PresentValues(toolInstanceId, path, ::setValue)
        }
    }
}

/**
 * The conditions [draft] stands for once complete and valid against [fields]: one, or for a
 * period one per bound set; null while it is not.
 */
fun conditions(draft: JSONObject, fields: Map<String, FieldDefinition>, text: (String) -> String): JSONArray? {
    val path = Conditions.fieldOf(draft) ?: return null
    draft.optJSONObject(PERIOD)?.let { json ->
        return periodConditions(path, EntryPeriod.fromJson(json, text), Conditions.partOf(draft)).takeIf { it.length() > 0 }
    }
    val op = FilterOperator.of(draft.optString(Conditions.OP)) ?: return null
    val single = JSONArray().put(draft)
    // A variable or a reading is read where the entries are: whole once it reads as a term
    val right = draft.optJSONObject(Conditions.RIGHT)
    if (right != null && right.has(app.treelune.core.terms.Term.SELF)) return single.takeIf { op in SELF_OPERATORS && right.optString(app.treelune.core.terms.Term.SELF).isNotEmpty() }
    if (right != null && !right.has(Conditions.CONSTANT)) {
        val field = try { Conditions.leftField(draft, fields, text) } catch (e: IllegalArgumentException) { null } ?: return null
        if (!readsTerm(field, op)) return null
        return single.takeIf {
            try {
                val term = app.treelune.core.terms.Term.fromJson(right, path, text)
                term !is app.treelune.core.terms.Term.Reading || term.selection.target.id != null
            } catch (e: IllegalArgumentException) {
                false
            }
        }
    }
    return single.takeIf { EntryFilters.parse(it, fields, text) is EntryFilters.Parsed.Ready }
}

/** The comparisons a value of the element judged may stand in: all that take one value, or a list of them. */
private val SELF_OPERATORS = setOf(FilterOperator.LESS, FilterOperator.LESS_OR_EQUAL, FilterOperator.EQUAL, FilterOperator.GREATER_OR_EQUAL, FilterOperator.GREATER, FilterOperator.IN)

/** Whether [field] may be compared with [other], a value of the element judged: of its type, a number with a number. */
private fun comparable(field: FieldDefinition, other: FieldDefinition): Boolean {
    val numbers = setOf(FieldType.NUMERIC, FieldType.SCALE)
    return field.type == other.type || (field.type in numbers && other.type in numbers)
}

/** The comparisons a variable or a reading may stand in: of one value, on a number or a duration. */
private val TERM_OPERATORS = setOf(FilterOperator.LESS, FilterOperator.LESS_OR_EQUAL, FilterOperator.EQUAL, FilterOperator.GREATER_OR_EQUAL, FilterOperator.GREATER)

/** Whether [field] compared by [op] may be compared with a variable or a reading. */
private fun readsTerm(field: FieldDefinition, op: FilterOperator): Boolean =
    op in TERM_OPERATORS && field.type in setOf(FieldType.NUMERIC, FieldType.SCALE, FieldType.DURATION)

/** The key of a date field's period in the condition being written. */
private const val PERIOD = "period"

/**
 * A period on the date field [path] as conditions: ">=" its start and "<=" its end, each only when
 * set; on its day of the year ([part]), one `between` both, none until both are set.
 */
internal fun periodConditions(path: String, period: EntryPeriod, part: String? = null): JSONArray = JSONArray().apply {
    if (part != null) {
        val start = period.start ?: return@apply
        val end = period.end ?: return@apply
        put(Conditions.onField(path, Conditions.BETWEEN, JSONArray().put(start.toJson()).put(end.toJson()), part))
        return@apply
    }
    period.start?.let { put(Conditions.onField(path, ">=", it.toJson())) }
    period.end?.let { put(Conditions.onField(path, "<=", it.toJson())) }
}

/** The values [path] holds among the tool's entries, each a button that picks it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresentValues(toolInstanceId: String, path: String, onPick: (String) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    // null while they are read; a read that fails says so
    var values by remember(path) { mutableStateOf<List<String>?>(null) }
    var failed by remember(path) { mutableStateOf(false) }
    LaunchedEffect(toolInstanceId, path) {
        val result = Coordinator(context).processUserAction("tool_data.values", mapOf("tool_instance_id" to toolInstanceId, "field" to path))
        if (result.isSuccess) {
            values = (result.data?.get("values") as? List<*>)?.map { it.toString() } ?: emptyList()
        } else {
            LogManager.ui("ConditionPicker: values of $path not read: ${result.error}", "ERROR")
            failed = true
        }
    }
    when {
        failed -> UI.Text(text = s.shared("error_loading_options"), type = TextType.CAPTION)
        !values.isNullOrEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
            UI.Text(text = s.shared("pointer_filter_present_values"), type = TextType.CAPTION)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(UI.Space.XS), verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                values!!.forEach { value ->
                    UI.Button(type = ButtonType.DEFAULT, size = Size.S, onClick = { onPick(value) }) {
                        UI.Text(text = value, type = TextType.CAPTION)
                    }
                }
            }
        }
    }
}

/**
 * The written value of a condition, entered as its field is: none for "no answer" and
 * "answered", two for a range, the options to tick for a choice. [value] is as Conditions.right
 * gives it: a JSONArray of the two bounds for BETWEEN, of the options for IN.
 */
@Composable
private fun ValueInput(asked: FieldDefinition, op: FilterOperator, value: Any?, onChange: (Any?) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    // A zone of an image is picked by its name, as an option
    val field = app.treelune.core.fields.ImageZoneField.asChoice(asked) { s.shared(it) }
    when {
        op == FilterOperator.ABSENT || op == FilterOperator.PRESENT -> Unit
        // The references one of which an entry holds, chosen as the field's own are
        op == FilterOperator.IN && field.type == FieldType.REFERENCE -> FieldInput(field, JsonUtils.toValue(value), onChange, context, required = true)
        op == FilterOperator.IN -> {
            val choice = ChoiceSettings.fromConfig(field.config)
            val ticked = (value as? JSONArray)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
            choice.options.forEach { option ->
                UI.Checkbox(
                    checked = option in ticked,
                    onCheckedChange = { on -> onChange((if (on) ticked + option else ticked - option).takeIf { it.isNotEmpty() }) },
                    label = choice.labelOf(option)
                )
            }
        }
        op == FilterOperator.BETWEEN -> {
            val bounds = value as? JSONArray ?: JSONArray().put(JSONObject.NULL).put(JSONObject.NULL)
            fun bound(i: Int) = JsonUtils.toValue(bounds.opt(i).takeIf { it != JSONObject.NULL })
            FieldInput(field.copy(displayName = s.shared("filter_low")), bound(0), { onChange(listOf(it, bound(1))) }, context, required = true)
            FieldInput(field.copy(displayName = s.shared("filter_high")), bound(1), { onChange(listOf(bound(0), it)) }, context, required = true)
        }
        op == FilterOperator.CONTAINS -> UI.FormField(
            label = s.shared("filter_value"),
            value = value as? String ?: "",
            onChange = { onChange(it.takeIf { t -> t.isNotEmpty() }) },
            required = true
        )
        field.type == FieldType.BOOLEAN -> UI.BooleanField(
            label = field.displayName,
            value = value as? Boolean,
            onValueChange = onChange,
            required = true
        )
        else -> FieldInput(field, JsonUtils.toValue(value), onChange, context, required = true)
    }
}
