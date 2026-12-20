package app.treelune.tools.statistics.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldInput
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.settings.SectionDrawing
import app.treelune.core.fields.settings.SectionForm
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.fields.settings.SettingsForm
import app.treelune.core.selection.TimePoint
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.InstantPicker
import app.treelune.core.ui.pageScroll
import app.treelune.tools.statistics.Kinds
import app.treelune.tools.statistics.LineUnit
import app.treelune.tools.statistics.Lines
import app.treelune.tools.statistics.Question
import app.treelune.tools.statistics.StatisticsToolType
import app.treelune.tools.statistics.Tables
import org.json.JSONObject

/**
 * What a question may be made of in one tool: its data that read, by key, and the lines it may be
 * put over beside the steps.
 */
class Offer(val fields: Map<String, FieldDefinition>, val lines: List<Tables.Offered>) {
    val measured get() = fields.filterValues { Kinds.isMeasured(it) }
    val described get() = fields.filterValues { Kinds.isRead(it) }

    companion object {
        /** @throws IllegalStateException when the tool's data do not read */
        suspend fun of(config: JSONObject, context: Context): Offer = Tables(context, config, System.currentTimeMillis()).let { Offer(it.fields(), it.offered()) }
    }
}

private val LocalOffer = compositionLocalOf<Offer> { error("A question's form is drawn with what its tool offers") }

/** [this] with [key] set to [value], removed when null. */
internal fun JSONObject.set(key: String, value: Any?): JSONObject = JSONObject(toString()).apply { if (value == null) remove(key) else put(key, value) }

/** [lines] as a question stores them. */
internal fun stored(lines: Lines): JSONObject = JSONObject().put(Question.UNIT, lines.unit.key).apply {
    lines.of?.let { put(Question.OF, it) }
    lines.reference?.let { put(Question.REFERENCE, it) }
}

/** One value chosen among [options], each its stored form and its label. */
@Composable
internal fun Choice(label: String, options: List<Pair<String, String>>, chosen: String?, required: Boolean = true, onChoose: (String) -> Unit) {
    UI.FormSelection(label, options.map { it.second }, options.firstOrNull { it.first == chosen }?.second ?: "", { picked -> onChoose(options.first { it.second == picked }.first) }, required = required)
}

private fun names(fields: Map<String, FieldDefinition>) = fields.map { (key, field) -> key to field.displayName }

/** « One line per »: the steps, each tool read or designated by its own name, and what surrounds each entry of one. */
@Composable
private fun LinesChoice(json: JSONObject, only: Set<LineUnit>, s: StringsContext, onChange: (JSONObject) -> Unit) {
    val offer = LocalOffer.current
    val lines = json.optJSONObject(Question.LINES) ?: JSONObject()
    fun with(next: JSONObject) = onChange(json.set(Question.LINES, next))
    val steps = LineUnit.entries.filter { it.isStep }.map { it.key to s.tool("unit_${it.key}") to JSONObject().put(Question.UNIT, it.key) }
    val offered = offer.lines.map { o -> listOf(o.lines.unit.key, o.lines.of, o.lines.reference).joinToString("|") to o.label to stored(o.lines) }
    val around = offer.lines.filter { it.dated }.map { o ->
        "${LineUnit.WINDOW.key}|${o.lines.of}|null" to s.tool("unit_around").format(o.label) to JSONObject().put(Question.UNIT, LineUnit.WINDOW.key).put(Question.OF, o.lines.of)
            .put(Question.FROM, TimePoint.Shift(app.treelune.core.selection.ShiftUnit.HOUR, 0).toJson()).put(Question.UNTIL, TimePoint.Shift(app.treelune.core.selection.ShiftUnit.HOUR, 4).toJson())
    }
    val choices = (steps + offered + around).filter { (_, next) -> LineUnit.entries.first { it.key == next.getString(Question.UNIT) } in only }
    val unit = LineUnit.entries.firstOrNull { it.key == lines.optString(Question.UNIT) }
    val current = if (unit?.isStep == true) unit.key else listOf(lines.optString(Question.UNIT), lines.optString(Question.OF), lines.optString(Question.REFERENCE).ifEmpty { null }).joinToString("|")
    Choice(s.tool("field_lines"), choices.map { it.first }, current) { picked -> with(choices.first { it.first.first == picked }.second) }
    when (unit) {
        LineUnit.DESIGNATED -> choices.firstOrNull { it.first.first == current }?.let { UI.Text(s.tool("designated_once").format(it.first.second), TextType.CAPTION) }
        LineUnit.WINDOW -> {
            WindowInputs(lines, s) { with(it) }
            // The hours the moments are kept in, both or none
            val sliced = lines.has(Question.FROM_TIME) || lines.has(Question.TO_TIME)
            UI.Checkbox(sliced, { on -> with(lines.set(Question.FROM_TIME, "08:00".takeIf { on }).set(Question.TO_TIME, "20:00".takeIf { on })) }, s.tool("window_hours"))
            if (sliced) listOf(Question.FROM_TIME, Question.TO_TIME).forEach { name -> Time(s.tool("field_$name"), lines.optString(name)) { with(lines.set(name, it)) } }
        }
        else -> {}
    }
}

/** The two bounds of a window, each relative to its moment. */
@Composable
private fun WindowInputs(holder: JSONObject, s: StringsContext, onChange: (JSONObject) -> Unit) {
    listOf(Question.FROM, Question.UNTIL).forEach { name ->
        val point = holder.opt(name)?.takeIf { it != JSONObject.NULL }?.let { raw -> try { TimePoint.read(raw, s::shared) } catch (e: IllegalArgumentException) { null } }
            // The moment itself, as the picker of relative dates says it
            .let { if (it == TimePoint.Now) TimePoint.Shift(app.treelune.core.selection.ShiftUnit.HOUR, 0) else it }
        InstantPicker(s.tool("field_window_$name"), point, { onChange(holder.set(name, it?.toJson())) }, FieldType.DATETIME, hasReference = true, required = true, shifts = true, relativeOnly = true)
    }
    UI.Text(s.shared("instant_reference").format(s.tool("reference_moment")), TextType.CAPTION)
}

@Composable
private fun Time(label: String, value: String, onChange: (Any?) -> Unit) =
    FieldInput(FieldDefinition("time", label, null, FieldType.TIME, false, null), value.ifEmpty { null }, onChange, LocalContext.current, required = true)

/** A number data cut in two groups at a value, when asked. */
@Composable
private fun Cut(json: JSONObject, name: String, field: FieldDefinition?, always: Boolean, s: StringsContext, onChange: (JSONObject) -> Unit) {
    if (field == null || !Kinds.isNumber(field)) return
    val cut = always || json.has(name)
    if (!always) UI.Checkbox(cut, { on -> onChange(json.set(name, if (on) first(field) else null)) }, s.tool("cut").format(field.displayName))
    if (cut) FieldInput(field.copy(displayName = s.tool("field_$name")), json.opt(name)?.takeIf { it != JSONObject.NULL }, { onChange(json.set(name, it)) }, LocalContext.current, required = true)
}

/** A first value for a cut, which the user moves. */
private fun first(field: FieldDefinition): Any = when (field.type) {
    FieldType.TIME -> "12:00"
    FieldType.DURATION -> 3_600_000L
    FieldType.SCALE -> ((field.config?.get("min") as? Number)?.toDouble() ?: 0.0) + 1
    else -> 1.0
}

/** The settings of a question of one type, its data chosen by their names among those that fit. */
private class TypeForm(private val type: String) : SectionDrawing {
    @Composable
    override fun Draw(form: SectionForm) {
        val offer = LocalOffer.current
        val s = remember { Strings.`for`(tool = "statistics", context = form.context) }
        val json = form.config
        val change = form::change
        fun key(name: String) = json.optString(name).ifEmpty { null }
        val unit = json.optJSONObject(Question.LINES)?.optString(Question.UNIT)
        val step = LineUnit.entries.firstOrNull { it.key == unit }?.isStep == true
        val calendar = if (unit == LineUnit.DESIGNATED.key) emptyList() else Question.CALENDAR.map { it to s.tool("calendar_$it") }

        @Composable
        fun Lag() = FieldInput(FieldDefinition(Question.LAG, s.tool("field_lag"), null, FieldType.NUMERIC, false, mapOf("min" to 0, "max" to 60, "decimals" to 0)), (json.opt(Question.LAG) as? Number) ?: 0,
            { change(json.set(Question.LAG, (it as? Number)?.toInt()?.takeIf { lag -> lag > 0 })) }, form.context)

        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            when (type) {
                Question.SUMMARY -> Choice(s.tool("field_described"), names(offer.described), key(Question.B)) { change(json.set(Question.B, it)) }
                Question.AROUND -> Choice(s.tool("field_target"), names(offer.measured), key(Question.B)) { change(json.set(Question.B, it)) }
                Question.LINK -> {
                    val measured = key(Question.B)
                    val varies = key(Question.A)
                    Choice(s.tool("field_measured"), names(offer.measured), measured) { change(json.set(Question.B, it)) }
                    Choice(s.tool("field_varies"), names(offer.described).filter { it.first != measured } + calendar + if (calendar.isEmpty()) emptyList() else listOf(Question.SINCE to s.tool("varies_since")), varies) { picked ->
                        // What belonged to the former one leaves with it
                        change(listOf(Question.THRESHOLD, Question.SINCE_DATE, Question.AMONG).fold(json.set(Question.A, picked)) { left, name -> left.set(name, null) }
                            .let { if (picked in Question.CALENDAR) it.set(Question.CONTEXT, null).set(Question.CONTEXT_THRESHOLD, null).set(Question.LAG, null) else it })
                    }
                    if (varies == Question.SINCE) FieldInput(FieldDefinition(Question.SINCE_DATE, s.tool("field_since_date"), null, FieldType.DATE, false, null), key(Question.SINCE_DATE), { change(json.set(Question.SINCE_DATE, it)) }, form.context, required = true)
                    Cut(json, Question.THRESHOLD, offer.fields[varies], false, s, change)
                }
                Question.EXPERIMENT -> {
                    UI.Text(s.tool("experiment_explained"), TextType.CAPTION)
                    Choice(s.tool("field_measured"), names(offer.measured), key(Question.B)) { change(json.set(Question.B, it)) }
                    listOf(Question.LABEL_A to Question.FOLLOWED_A, Question.LABEL_B to Question.FOLLOWED_B).forEach { (label, followed) ->
                        UI.FormField(s.tool("field_$label"), json.optString(label), { change(json.set(label, it.ifEmpty { null })) }, required = true)
                        // The condition is asked for only by who wants its draws followed
                        val on = json.has(followed)
                        UI.Checkbox(on, { change(json.set(followed, if (it) JSONObject() else null)) }, s.tool("follow").format(json.optString(label).ifBlank { "…" }))
                        if (on) form.Nodes(listOf(SettingNode.Condition(followed, s.tool("field_$followed"), s.tool("reference_line"), null, onRow = true)))
                    }
                    val by = listOf(Question.BY_DAY, Question.BY_OCCASION, Question.BY_ELEMENT)
                    val drawBy = key(Question.DRAW_BY) ?: Question.BY_DAY
                    Choice(s.tool("field_draw_by"), by.map { it to s.tool("draw_by_$it") }, drawBy) { picked ->
                        val bare = listOf(Question.LINES, Question.TIME, Question.LAG, Question.FROM, Question.UNTIL, Question.ENDS_ON, Question.DRAWS).fold(json) { left, name -> left.set(name, null) }
                        change(drawnBy(bare, picked, offer))
                    }
                    if (drawBy != Question.BY_ELEMENT) FieldInput(FieldDefinition(Question.DRAWS, s.tool("field_draws"), null, FieldType.NUMERIC, false, mapOf("min" to Question.LEAST_DRAWS, "max" to 1000, "decimals" to 0)),
                        json.opt(Question.DRAWS), { change(json.set(Question.DRAWS, it)) }, form.context, required = true)
                    when (drawBy) {
                        Question.BY_DAY -> { Time(s.tool("field_time"), json.optString(Question.TIME)) { change(json.set(Question.TIME, it)) }; Lag() }
                        Question.BY_OCCASION -> WindowInputs(json, s, change)
                        else -> {
                            LinesChoice(json, setOf(LineUnit.ENTRY, LineUnit.DESIGNATED), s, change)
                            FieldInput(FieldDefinition(Question.ENDS_ON, s.tool("field_ends_on"), null, FieldType.DATE, false, null), key(Question.ENDS_ON), { change(json.set(Question.ENDS_ON, it)) }, form.context, required = true)
                        }
                    }
                }
            }
            if (type != Question.EXPERIMENT) {
                LinesChoice(json, LineUnit.entries.toSet(), s) { next ->
                    val nextStep = LineUnit.entries.first { it.key == next.getJSONObject(Question.LINES).getString(Question.UNIT) }.isStep
                    change(if (nextStep) next else next.set(Question.LAG, null))
                }
                if (type == Question.LINK && key(Question.A) !in Question.CALENDAR) {
                    if (step && key(Question.A) != Question.SINCE) Lag()
                    val context = key(Question.CONTEXT)
                    val none = "" to s.tool("context_none")
                    Choice(s.tool("field_context"), listOf(none) + names(offer.described).filter { it.first != key(Question.A) && it.first != key(Question.B) } + calendar.filter { it.first != Question.DATE }, context ?: "", required = false) { picked ->
                        val bare = json.set(Question.CONTEXT, picked.ifEmpty { null }).set(Question.CONTEXT_THRESHOLD, null)
                        // A number makes groups once cut
                        change(offer.fields[picked]?.takeIf { Kinds.isNumber(it) }?.let { bare.set(Question.CONTEXT_THRESHOLD, first(it)) } ?: bare)
                    }
                    Cut(json, Question.CONTEXT_THRESHOLD, offer.fields[context], true, s, change)
                }
                UI.Checkbox(json.optBoolean(Question.ON_TILE), { change(json.set(Question.ON_TILE, true.takeIf { _ -> it })) }, s.tool("field_on_tile"))
            }
        }
    }
}

/** [json], an experiment, drawn by [by], with what that way starts from. */
internal fun drawnBy(json: JSONObject, by: String, offer: Offer): JSONObject = json.set(Question.DRAW_BY, by).let {
    when (by) {
        Question.BY_DAY -> it.set(Question.DRAWS, 30).set(Question.TIME, "08:00")
        Question.BY_OCCASION -> it.set(Question.DRAWS, 30).set(Question.FROM, TimePoint.Shift(app.treelune.core.selection.ShiftUnit.HOUR, 0).toJson()).set(Question.UNTIL, TimePoint.Shift(app.treelune.core.selection.ShiftUnit.HOUR, 4).toJson())
        else -> it.set(Question.LINES, offer.lines.firstOrNull()?.let { first -> stored(first.lines) })
    }
}

/**
 * The page where a question is written or changed whole: its title, its type, its settings. What it
 * gives is asked or kept by its owner ([onDone]), which says what is missing.
 */
@Composable
internal fun QuestionForm(initial: JSONObject, title: String, offer: Offer, changing: Boolean, onBack: () -> Unit, onDone: (JSONObject, String) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = "statistics", context = context) }
    var json by rememberSaveable { mutableStateOf(initial.toString()) }
    var name by rememberSaveable { mutableStateOf(title) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    fun leave() { if (json != initial.toString() || name != title) leaving = true else onBack() }
    androidx.activity.compose.BackHandler { leave() }
    val nodes = remember { Question.nodes(context) { TypeForm(it) } }
    val rows = remember(offer) { StatisticsToolType.RowsOf(offer.fields) }
    Column(modifier = Modifier.fillMaxSize().padding(vertical = UI.Space.L).pageScroll(), verticalArrangement = Arrangement.spacedBy(UI.Space.L)) {
        UI.PageHeader(title = s.tool(if (changing) "form_change" else "form_new"), leftButton = ButtonAction.BACK, onLeftClick = { leave() })
        UI.FormField(s.shared("label_title"), name, { name = it }, required = false)
        CompositionLocalProvider(LocalOffer provides offer) {
            SettingsForm(nodes, remember(json) { JSONObject(json) }, { next ->
                // A type just chosen starts with lines, or a way to draw
                val type = next.optString(Question.TYPE)
                json = when {
                    type == Question.EXPERIMENT && !next.has(Question.DRAWS) && !next.has(Question.LINES) -> drawnBy(next, next.optString(Question.DRAW_BY).ifEmpty { Question.BY_DAY }, offer)
                    type != Question.EXPERIMENT && !next.has(Question.LINES) -> next.set(Question.LINES, JSONObject().put(Question.UNIT, LineUnit.DAY.key))
                    else -> next
                }.toString()
            }, context, rows = rows)
        }
        UI.FormActions {
            UI.ActionButton(action = ButtonAction.SAVE, onClick = { onDone(JSONObject(json), name.trim()) })
            UI.ActionButton(action = ButtonAction.CANCEL, onClick = { leave() })
        }
    }
    if (leaving) UI.ConfirmDialog(s.shared("dialog_leave_title"), s.shared("dialog_leave_text"), s.shared("dialog_leave_confirm"), s.shared("dialog_leave_stay"), onConfirm = { leaving = false; onBack() }, onDismiss = { leaving = false })
}
