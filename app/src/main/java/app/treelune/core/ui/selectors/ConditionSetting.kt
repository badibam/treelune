package app.treelune.core.ui.selectors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.conditions.Conditions
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.EntryFilters
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FilterOperator
import app.treelune.core.reading.Reduction
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.utils.JsonUtils
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Condition brick's selector, as a setting (SettingNode.Condition): its left side, the
 * operators its type takes, then the side or two on the right, each picked among what the context
 * offers (TermPicker) — a field of the thing judged ([row]), a constant entered as the left side's
 * field, a variable, a reading, a value of the element ([where]'s `self`) — [kinds] the terms it
 * takes. One selector for a condition judged once (a trigger, a Path's rule) and for one put on
 * each row (a chart's layer, a readout's colour: [row] and constants alone), each writing the
 * form its context reads.
 *
 * With [entered], the condition is put on that value, entered in each entry: its left side is not
 * chosen, the app writes it.
 *
 * @param condition Its stored form, null while none is set
 * @param row The fields of the thing judged, by path; a side on the right names those of the left
 *   side's type alone, the left one left out
 * @param parts Whether a date or an instant of [row] may be read by a part of it (FieldPart)
 */
@Composable
fun ConditionSetting(
    label: String,
    condition: JSONObject?,
    entered: FieldDefinition?,
    onChange: (JSONObject) -> Unit,
    s: StringsContext,
    where: ReadingContext,
    kinds: Set<app.treelune.core.terms.Term.Kind> = app.treelune.core.terms.Term.Kind.entries.toSet() - app.treelune.core.terms.Term.Kind.DRAW,
    row: Map<String, FieldDefinition>? = null,
    parts: Boolean = false
) {
    val current = condition ?: JSONObject()
    // A left side not chosen yet: a field of the thing judged where there is one, a count otherwise
    val left = current.optJSONObject(Conditions.LEFT)?.takeIf { entered == null }
        ?: if (!row.isNullOrEmpty()) JSONObject().put(Conditions.FIELD, "")
        else JSONObject().put("reading", JSONObject().put("selection", JSONObject()).put("reduction", Reduction.COUNT.name))
    fun with(change: JSONObject.() -> Unit) = onChange(JSONObject(current.toString()).apply(change))

    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        UI.Text(text = label, type = TextType.SUBTITLE)
        if (entered == null) {
            // A constant has no type of its own to compare by: never on the left
            TermPicker(left, remember { FieldDefinition("left", label, null, FieldType.NUMERIC, false, null) }, { term ->
                // Another left side is another type: its operator and right side start over
                onChange(JSONObject().put(Conditions.LEFT, term))
            }, s, where, kinds = kinds - app.treelune.core.terms.Term.Kind.CONSTANT, row = row, parts = parts)
        }
        val field = entered ?: rememberTermField(left, where.self, row, s) ?: return@Column

        val ops = EntryFilters.operatorsFor(field).toList()
        val op = FilterOperator.of(current.optString(Conditions.OP))?.takeIf { it in ops }
        UI.FormSelection(
            label = s.shared("pointer_filter_condition"),
            options = ops.map { PointerDescription.operator(it, s) },
            selected = op?.let { PointerDescription.operator(it, s) } ?: "",
            onSelect = { text ->
                val next = ops.first { PointerDescription.operator(it, s) == text }
                with {
                    put(Conditions.OP, next.key)
                    if (entered == null) put(Conditions.LEFT, left)
                    // The right side keeps its shape when the new operator takes the same
                    when (next) {
                        FilterOperator.ABSENT, FilterOperator.PRESENT -> remove(Conditions.RIGHT)
                        FilterOperator.BETWEEN -> if (opt(Conditions.RIGHT) !is JSONArray) put(Conditions.RIGHT, JSONArray().put(constant()).put(constant()))
                        else -> if (opt(Conditions.RIGHT) !is JSONObject) put(Conditions.RIGHT, constant())
                    }
                }
            },
            required = true
        )
        val constantField = field.copy(displayName = s.shared("variable_value"))
        // The fields a side on the right may name: those of the left side's type, the left one left out
        val leftPath = left.optString(Conditions.FIELD).takeIf { it.isNotEmpty() && !left.has(app.treelune.core.fields.FieldPart.KEY) }
        val others = row?.filter { (path, other) -> path != leftPath && other.type == field.type }
        when (val right = current.opt(Conditions.RIGHT)) {
            is JSONObject -> TermPicker(right, constantField, { term -> with { put(Conditions.RIGHT, term) } }, s, where, kinds = kinds, row = others)
            is JSONArray -> (0 until right.length()).forEach { i ->
                UI.Text(text = s.shared(if (i == 0) "filter_low" else "filter_high"), type = TextType.LABEL)
                TermPicker(right.optJSONObject(i) ?: constant(), constantField, { term ->
                    with { put(Conditions.RIGHT, JSONArray(right.toString()).put(i, term)) }
                }, s, where, kinds = kinds, row = others)
            }
            else -> Unit
        }
    }
}

private fun constant() = JSONObject().put(Conditions.CONSTANT, JSONObject.NULL)

/**
 * The field [term] reads values of, which a condition compares them as: a reading's field (a
 * count is a number), a variable's, a value of the element the one [self] declares; null for a constant, which has no type of its own, and while
 * it is read.
 */
@Composable
fun rememberTermField(term: JSONObject, self: app.treelune.core.terms.SelfTerms.SelfKeys? = null,
                      row: Map<String, FieldDefinition>? = null, s: StringsContext? = null): FieldDefinition? {
    val context = LocalContext.current
    val reading = term.optJSONObject("reading")
    // A tool's entries, or a view's rows (a variable's series)
    val selection = reading?.optJSONObject("selection")
    val source = selection?.optJSONObject("target")?.takeIf { it.optString("id").isNotEmpty() }?.let {
        try { app.treelune.core.selection.Reference.fromJson(it) } catch (e: Exception) { null }
    }
    val fields = rememberSourceFields(source, selection?.optString("view")?.takeIf { it.isNotEmpty() })
    val variableId = term.optString("variable").takeIf { it.isNotEmpty() }
    var variableField by remember(variableId, term.optString(app.treelune.core.terms.Term.VARIABLE_VALUE)) { mutableStateOf<FieldDefinition?>(null) }
    LaunchedEffect(variableId, term.optString(app.treelune.core.terms.Term.VARIABLE_VALUE)) {
        if (variableId == null) return@LaunchedEffect
        val result = Coordinator(context).processUserAction("variables.get", mapOf("variable_id" to variableId))
        if (!result.isSuccess) return@LaunchedEffect
        val definition = ((result.data?.get("variable") as? Map<*, *>)?.get("definition") as? Map<*, *>)?.let { JsonUtils.toJSONObject(it.entries.associate { e -> e.key.toString() to e.value }) }
        // The field of the value the term reads
        val values = definition?.optJSONArray(app.treelune.core.variables.VariableDefinition.VALUES)
        val declared = values?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.firstOrNull { it.optString("key") == term.optString(app.treelune.core.terms.Term.VARIABLE_VALUE) } }?.optJSONObject("field")
        // A formula whose type is deduced reads numbers
        variableField = FieldDefinition(variableId, variableId, null,
            declared?.optString("type")?.let { t -> FieldType.entries.firstOrNull { it.name == t } } ?: FieldType.NUMERIC, false,
            declared?.optJSONObject("config")?.let { JsonUtils.toMap(it).mapValues { v -> v.value!! } })
    }
    return when {
        // A field of the thing judged, or a part of it read as a field of its own type
        term.has(Conditions.FIELD) -> term.optString(Conditions.FIELD).takeIf { it.isNotEmpty() }?.let { path ->
            val whole = row?.get(path) ?: return@let null
            val part = term.optString(app.treelune.core.fields.FieldPart.KEY).takeIf { it.isNotEmpty() } ?: return@let whole
            runCatching { app.treelune.core.fields.FieldPart.read(part, whole, path) { k -> s?.shared(k) ?: k }.second }.getOrNull()
        }
        term.has(app.treelune.core.terms.Term.SELF) -> self?.fieldOf(app.treelune.core.terms.Term.Self(term.optString(app.treelune.core.terms.Term.SELF),
            term.optString(app.treelune.core.terms.Term.SELF_TYPE).takeIf { it.isNotEmpty() }))
        reading != null -> reading.optString("field").takeIf { it.isNotEmpty() }?.let { fields[it] }
            ?: FieldDefinition("count", "count", null, FieldType.NUMERIC, false, mapOf("decimals" to 0)).takeIf { !reading.has("field") }
        variableId != null -> variableField
        else -> null
    }
}

/**
 * A condition that may combine comparisons (Conditions: `all`, `any`), as a setting: a list of
 * comparisons joined one way, « all true » or « at least one », each drawn by [comparison], one
 * added or taken away; one comparison alone is stored as it is, never wrapped. A combination
 * nested deeper (the AI's, or the JSON's) is said, not drawn: the screen joins one list one way
 * (TODO, « Une Condition imbriquée à l'écran »).
 *
 * @param comparison Draws one comparison, its stored form null while none is set
 */
@Composable
fun CombinedConditionSetting(
    label: String,
    condition: JSONObject?,
    onChange: (JSONObject) -> Unit,
    s: StringsContext,
    comparison: @Composable (label: String, part: JSONObject?, onPart: (JSONObject) -> Unit) -> Unit
) {
    val current = condition ?: JSONObject()
    val parts = Conditions.parts(current)
    if (parts == null && !Conditions.isCombined(current)) {
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            comparison(label, condition, onChange)
            if (condition != null) UI.Button(type = app.treelune.core.ui.ButtonType.DEFAULT, onClick = {
                onChange(JSONObject().put(Conditions.ALL, JSONArray().put(JSONObject(current.toString())).put(JSONObject())))
            }) { UI.Text(text = s.shared("condition_add"), type = TextType.BODY) }
        }
        return
    }
    val list = parts.orEmpty()
    // Deeper than one list: said, left to the AI
    if (list.any { Conditions.isCombined(it) }) {
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(text = label, type = TextType.SUBTITLE)
            UI.Text(text = s.shared("condition_nested"), type = TextType.CAPTION)
        }
        return
    }
    val join = if (current.has(Conditions.ANY)) Conditions.ANY else Conditions.ALL
    fun store(next: List<JSONObject>, key: String = join) =
        onChange(if (next.size == 1) next.single() else JSONObject().put(key, JSONArray(next.map { JSONObject(it.toString()) })))
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        UI.Text(text = label, type = TextType.SUBTITLE)
        val joins = listOf(Conditions.ALL, Conditions.ANY)
        val names = joins.map { s.shared("condition_join_$it") }
        UI.FormSelection(
            label = s.shared("condition_join"),
            options = names,
            selected = names[joins.indexOf(join)],
            onSelect = { name -> store(list, joins[names.indexOf(name)]) },
            required = true
        )
        list.forEachIndexed { i, part ->
            comparison(s.shared("condition_part").format(i + 1), part.takeIf { it.length() > 0 }) { next ->
                store(list.toMutableList().also { it[i] = next })
            }
            UI.Button(type = app.treelune.core.ui.ButtonType.DEFAULT, onClick = { store(list.filterIndexed { j, _ -> j != i }) }) {
                UI.Text(text = s.shared("condition_remove"), type = TextType.BODY)
            }
        }
        UI.Button(type = app.treelune.core.ui.ButtonType.DEFAULT, onClick = { store(list + JSONObject()) }) {
            UI.Text(text = s.shared("condition_add"), type = TextType.BODY)
        }
    }
}
