package app.treelune.tools.study.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.fields.FieldConfigValidator
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldInput
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FileField
import app.treelune.core.fields.ImageZone
import app.treelune.core.fields.ImageZoneField
import app.treelune.core.fields.settings.SettingDefaults
import app.treelune.core.files.ZonesEditor
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.utils.JsonUtils
import app.treelune.tools.study.StudyDeck
import app.treelune.tools.study.StudyQuestions
import app.treelune.tools.study.StudyQuestions.Form
import org.json.JSONArray
import org.json.JSONObject

/** The forms a written question may take, in the order offered. */
private val FORMS = listOf(Form.CHOICES, Form.CHOICE, Form.RECALL, Form.SHORT_TEXT, Form.FREE_TEXT, Form.NUMBER, Form.SCALE, Form.ORDER, Form.PAIRS, Form.IMAGE_ZONE)

/** The config a scale, a number starts from. */
private const val SCALE_MAX = 10

/** The questions of an entry and what they share, each on its card; « + question » adds one. */
@Composable
internal fun QuestionsEditor(data: JSONObject, s: StringsContext, onChange: (JSONObject) -> Unit) {
    val questions = StudyDeck.objects(data.optJSONArray(StudyQuestions.QUESTIONS))
    fun write(next: List<JSONObject>) = onChange(JSONObject(data.toString()).put(StudyQuestions.QUESTIONS, JSONArray(next)))
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
        Optional(s.tool("editor_add_context"), s.tool("field_context"), data.optJSONObject(StudyQuestions.CONTEXT), s) { onChange(data.with(StudyQuestions.CONTEXT, it)) }
        questions.forEachIndexed { index, question ->
            key(index) {
                UI.Card(type = CardType.DEFAULT) {
                    Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                        if (questions.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.weight(1f)) { UI.Text(s.tool("editor_question").format(index + 1), TextType.SUBTITLE) }
                            UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S, onClick = { write(questions.filterIndexed { i, _ -> i != index }) })
                        }
                        QuestionEditor(question, s) { changed -> write(questions.toMutableList().also { it[index] = changed }) }
                    }
                }
            }
        }
        UI.Button(type = ButtonType.DEFAULT, onClick = { write(questions + JSONObject()) }) { UI.Text(s.tool("editor_add_question"), TextType.LABEL) }
    }
}

/** A text and its media that may not be there: a button adds them, emptied they go. */
@Composable
private fun Optional(add: String, label: String, json: JSONObject?, s: StringsContext, onChange: (JSONObject?) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    if (json == null && !open) return UI.Button(type = ButtonType.DEFAULT, size = Size.S, onClick = { open = true }) { UI.Text(add, TextType.LABEL) }
    val shown = json ?: JSONObject()
    UI.FormField(label, shown.optString(StudyQuestions.TEXT), { onChange(shown.with(StudyQuestions.TEXT, it)) }, app.treelune.core.ui.FieldType.TEXT_UNLIMITED, required = false)
    Media(shown, StudyQuestions.MEDIA, s.tool("field_media"), StudyQuestions.MEDIA_CONFIG) { onChange(it) }
}

@Composable
private fun QuestionEditor(question: JSONObject, s: StringsContext, onChange: (JSONObject) -> Unit) {
    UI.FormField(s.tool("field_statement"), question.optString(StudyQuestions.TEXT), { onChange(question.with(StudyQuestions.TEXT, it)) },
        app.treelune.core.ui.FieldType.TEXT_UNLIMITED, required = true)
    Media(question, StudyQuestions.MEDIA, s.tool("field_media"), StudyQuestions.MEDIA_CONFIG, onChange)
    val form = StudyQuestions.formOf(question)
    val labels = FORMS.associateWith { s.tool("form_${it.name.lowercase()}") }
    UI.FormSelection(s.tool("field_form"), labels.values.toList(), form?.let { labels[it] }.orEmpty(), { label ->
        val next = labels.entries.first { it.value == label }.key
        if (next != form) onChange(formed(question, next))
    }, required = true)
    when (form) {
        null -> {}
        Form.RECALL -> {
            val back = question.getJSONObject(StudyQuestions.BACK)
            // Kept even when emptied: it is what makes the question one with nothing to fill in
            fun write(next: JSONObject) = onChange(JSONObject(question.toString()).put(StudyQuestions.BACK, next))
            UI.FormField(s.tool("field_back_text"), back.optString(StudyQuestions.TEXT), { write(back.with(StudyQuestions.TEXT, it)) }, app.treelune.core.ui.FieldType.TEXT_UNLIMITED, required = true)
            Media(back, StudyQuestions.MEDIA, s.tool("field_media"), StudyQuestions.MEDIA_CONFIG) { write(it) }
        }
        Form.CHOICE, Form.CHOICES -> OptionsEditor(question, several = form == Form.CHOICES, s = s, onChange = onChange)
        Form.ORDER -> OrderEditor(question, s, onChange)
        Form.PAIRS -> PairsEditor(question, s, onChange)
        Form.IMAGE_ZONE -> ZoneEditor(question, s, onChange)
        Form.SHORT_TEXT -> {
            UI.FormField(s.tool("field_answer"), question.optString(StudyQuestions.ANSWER), { onChange(question.with(StudyQuestions.ANSWER, it)) }, required = true)
            Accepted(StudyDeck.strings(question.optJSONArray(StudyQuestions.ACCEPTED)), s) { onChange(question.with(StudyQuestions.ACCEPTED, JSONArray(it))) }
        }
        Form.FREE_TEXT -> UI.FormField(s.tool("field_model_answer"), question.optString(StudyQuestions.ANSWER), { onChange(question.with(StudyQuestions.ANSWER, it)) },
            app.treelune.core.ui.FieldType.TEXT_UNLIMITED, required = true)
        else -> ValueEditor(question, form, s, onChange)
    }
    Optional(s.tool("editor_add_explanation"), s.tool("field_explanation"), question.optJSONObject(StudyQuestions.EXPLANATION), s) { onChange(question.with(StudyQuestions.EXPLANATION, it)) }
}

/** What only one way of answering holds: gone when it changes. */
private val OF_FORM = listOf(StudyQuestions.FIELD, StudyQuestions.ANSWER, StudyQuestions.ACCEPTED, StudyQuestions.TOLERANCE, StudyQuestions.SCORING,
    StudyQuestions.PICK, StudyQuestions.OPTION_NOTES, StudyQuestions.PAIRS, StudyQuestions.EXTRA_RIGHT, StudyQuestions.BACK)

private fun option(): JSONObject = JSONObject().put("value", SettingDefaults.newId()).put("label", "")

/** [question] answered by [form], its options kept from one choice to another. */
private fun formed(question: JSONObject, form: Form): JSONObject {
    val choices = setOf(Form.CHOICE, Form.CHOICES, Form.ORDER)
    val options = options(question).takeIf { StudyQuestions.formOf(question) in choices && it.isNotEmpty() } ?: List(if (form == Form.ORDER) 3 else 5) { option() }
    val next = JSONObject(question.toString()).apply { OF_FORM.forEach { remove(it) } }
    fun field(type: FieldType, config: JSONObject) = next.put(StudyQuestions.FIELD, JSONObject().put(StudyQuestions.TYPE, type.name).put(StudyQuestions.CONFIG, config))
    when (form) {
        Form.RECALL -> next.put(StudyQuestions.BACK, JSONObject())
        Form.SHORT_TEXT -> field(FieldType.TEXT, JSONObject().put("length", "SHORT"))
        Form.FREE_TEXT -> field(FieldType.TEXT, JSONObject().put("length", "UNLIMITED"))
        Form.NUMBER -> field(FieldType.NUMERIC, JSONObject().put("decimals", 0))
        Form.SCALE -> field(FieldType.SCALE, JSONObject().put("min", 0).put("max", SCALE_MAX).put("step", 1))
        Form.CHOICE -> field(FieldType.CHOICE, JSONObject().put("options", JSONArray(options)))
        Form.CHOICES -> field(FieldType.CHOICE, JSONObject().put("options", JSONArray(options)).put("multiple", true))
        Form.ORDER -> {
            field(FieldType.CHOICE, JSONObject().put("options", JSONArray(options)).put("ordered", true))
            next.put(StudyQuestions.ANSWER, JSONArray(options.map { it.optString("value") }))
        }
        Form.PAIRS -> next.put(StudyQuestions.PAIRS, JSONArray(List(3) { JSONObject().put(StudyQuestions.LEFT, "").put(StudyQuestions.RIGHT, "") }))
        Form.IMAGE_ZONE -> field(FieldType.IMAGE_ZONE, JSONObject().put(ImageZoneField.ZONES, JSONArray()).put(ImageZoneField.SHOW_ZONES, false))
        Form.HOLE, Form.COVER -> error("a written question is no hole")
    }
    return next
}

private fun config(question: JSONObject): JSONObject = question.optJSONObject(StudyQuestions.FIELD)?.optJSONObject(StudyQuestions.CONFIG) ?: JSONObject()

private fun options(question: JSONObject): List<JSONObject> = StudyDeck.objects(config(question).optJSONArray("options"))

/** [question] with its field's config [config]. */
private fun JSONObject.configured(config: JSONObject): JSONObject = JSONObject(toString()).apply { getJSONObject(StudyQuestions.FIELD).put(StudyQuestions.CONFIG, config) }

/** [question] as it is sent: the options, the pairs and the texts left empty taken out, with what named them. */
internal fun cleaned(question: JSONObject): JSONObject {
    val done = JSONObject(question.toString())
    if (done.has(StudyQuestions.PAIRS)) done.put(StudyQuestions.PAIRS, JSONArray(StudyDeck.objects(done.optJSONArray(StudyQuestions.PAIRS))
        .filter { it.optString(StudyQuestions.LEFT).isNotBlank() || it.optString(StudyQuestions.RIGHT).isNotBlank() }))
    val kept = options(done).filter { it.optString("label").isNotBlank() || (it.optString("label").isEmpty() && !it.has("label")) }
    if (!config(done).has("options")) return done
    val values = kept.map { it.optString("value") }.toSet()
    val next = done.configured(config(done).put("options", JSONArray(kept)))
    (next.opt(StudyQuestions.ANSWER) as? JSONArray)?.let { next.put(StudyQuestions.ANSWER, JSONArray(StudyDeck.strings(it).filter { v -> v in values })) }
    next.optJSONArray(StudyQuestions.OPTION_NOTES)?.let { notes ->
        return next.with(StudyQuestions.OPTION_NOTES, JSONArray(StudyDeck.objects(notes).filter { it.optString(StudyQuestions.OPTION) in values }))
    }
    return next
}

/** The options of a choice, the right ones ticked, each with the explanation shown at its correction; then how several are counted. */
@Composable
private fun OptionsEditor(question: JSONObject, several: Boolean, s: StringsContext, onChange: (JSONObject) -> Unit) {
    val config = config(question)
    val options = options(question)
    val right = if (several) StudyDeck.strings(question.optJSONArray(StudyQuestions.ANSWER)) else listOfNotNull(question.optString(StudyQuestions.ANSWER).takeIf { it.isNotEmpty() })
    val notes = StudyDeck.objects(question.optJSONArray(StudyQuestions.OPTION_NOTES))
    fun write(next: List<JSONObject>) = onChange(question.configured(JSONObject(config.toString()).put("options", JSONArray(next))))
    UI.Text(s.tool(if (several) "editor_options_several" else "editor_options_one"), TextType.CAPTION)
    options.forEachIndexed { index, option ->
        val value = option.optString("value")
        key(value) {
            Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                    Box(modifier = Modifier.weight(1f)) {
                        // An option written without a label shows its value
                        UI.FormField(s.tool("editor_option").format(index + 1), if (option.has("label")) option.optString("label") else value, { text ->
                            write(options.toMutableList().also { it[index] = JSONObject(option.toString()).put("label", text) })
                        }, app.treelune.core.ui.FieldType.TEXT_LONG, required = false)
                    }
                    UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S, onClick = {
                        val next = question.configured(JSONObject(config.toString()).put("options", JSONArray(options.filterIndexed { i, _ -> i != index })))
                            .with(StudyQuestions.OPTION_NOTES, JSONArray(notes.filter { it.optString(StudyQuestions.OPTION) != value }))
                        onChange(next.with(StudyQuestions.ANSWER, if (several) JSONArray(right - value) else right.firstOrNull { it != value }))
                    })
                }
                UI.Checkbox(checked = value in right, label = s.tool("editor_right"), onCheckedChange = { on ->
                    onChange(question.with(StudyQuestions.ANSWER, when {
                        !several -> value.takeIf { on }
                        else -> JSONArray(options.map { it.optString("value") }.filter { if (it == value) on else it in right })
                    }))
                })
                OptionNote(notes.firstOrNull { it.optString(StudyQuestions.OPTION) == value }, s) { note ->
                    onChange(question.with(StudyQuestions.OPTION_NOTES, JSONArray(notes.filter { it.optString(StudyQuestions.OPTION) != value } +
                        listOfNotNull(note?.put(StudyQuestions.OPTION, value)))))
                }
                UI.Divider()
            }
        }
    }
    UI.ActionButton(action = ButtonAction.ADD, display = ButtonDisplay.ICON, size = Size.S, onClick = { write(options + option()) })
    if (several) {
        UI.Checkbox(checked = question.optString(StudyQuestions.SCORING) == StudyQuestions.BY_ERRORS, label = s.tool("scoring_by_errors"), onCheckedChange = {
            onChange(question.with(StudyQuestions.SCORING, StudyQuestions.BY_ERRORS.takeIf { _ -> it }))
        })
        UI.Checkbox(checked = question.has(StudyQuestions.PICK), label = s.tool("editor_pick").format(right.size), onCheckedChange = {
            onChange(question.with(StudyQuestions.PICK, right.size.takeIf { n -> it && n > 0 }))
        })
        // The number said follows the options ticked
        if (question.has(StudyQuestions.PICK) && question.optInt(StudyQuestions.PICK) != right.size)
            androidx.compose.runtime.LaunchedEffect(right.size) { onChange(question.with(StudyQuestions.PICK, right.size.takeIf { it > 0 })) }
    }
}

/** An option's explanation, opened by a button until it holds something. */
@Composable
private fun OptionNote(note: JSONObject?, s: StringsContext, onChange: (JSONObject?) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    if (note == null && !open) return UI.Button(type = ButtonType.DEFAULT, size = Size.S, onClick = { open = true }) { UI.Text(s.tool("editor_add_explanation"), TextType.LABEL) }
    val shown = note ?: JSONObject()
    fun write(next: JSONObject) = onChange(next.takeIf { it.optString(StudyQuestions.EXPLANATION).isNotBlank() || it.has(StudyQuestions.MEDIA) })
    UI.FormField(s.tool("field_option_explanation"), shown.optString(StudyQuestions.EXPLANATION), { write(shown.with(StudyQuestions.EXPLANATION, it)) },
        app.treelune.core.ui.FieldType.TEXT_UNLIMITED, required = false)
    Media(shown, StudyQuestions.MEDIA, s.tool("field_media"), StudyQuestions.MEDIA_CONFIG) { write(it) }
}

/** The elements of an order, written in the right one and moved by their handle. */
@Composable
private fun OrderEditor(question: JSONObject, s: StringsContext, onChange: (JSONObject) -> Unit) {
    val config = config(question)
    val byValue = options(question).associateBy { it.optString("value") }
    // In the right order, which the answer says
    val options = StudyDeck.strings(question.optJSONArray(StudyQuestions.ANSWER)).mapNotNull { byValue[it] }.let { it + byValue.values.filter { o -> o !in it } }
    fun write(next: List<JSONObject>) = onChange(question.configured(JSONObject(config.toString()).put("options", JSONArray(next)))
        .put(StudyQuestions.ANSWER, JSONArray(next.map { it.optString("value") })))
    UI.Text(s.tool("editor_order"), TextType.CAPTION)
    UI.ReorderableColumn(items = options, key = { it.optString("value") }, spacing = UI.Space.S,
        onMove = { from, to -> write(options.toMutableList().apply { add(to, removeAt(from)) }) }) { index, option ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            Box(modifier = Modifier.weight(1f)) {
                UI.FormField(s.tool("editor_rank").format(index + 1), if (option.has("label")) option.optString("label") else option.optString("value"), { text ->
                    write(options.toMutableList().also { it[index] = JSONObject(option.toString()).put("label", text) })
                }, app.treelune.core.ui.FieldType.TEXT_LONG, required = false)
            }
            DragHandle()
            UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S, onClick = { write(options.filterIndexed { i, _ -> i != index }) })
        }
    }
    UI.ActionButton(action = ButtonAction.ADD, display = ButtonDisplay.ICON, size = Size.S, onClick = { write(options + option()) })
}

/** The pairs to put back together, and the elements in excess on the right, which no pair uses. */
@Composable
private fun PairsEditor(question: JSONObject, s: StringsContext, onChange: (JSONObject) -> Unit) {
    val pairs = StudyDeck.objects(question.optJSONArray(StudyQuestions.PAIRS))
    fun write(next: List<JSONObject>) = onChange(JSONObject(question.toString()).put(StudyQuestions.PAIRS, JSONArray(next)))
    pairs.forEachIndexed { index, pair ->
        key(index) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                listOf(StudyQuestions.LEFT, StudyQuestions.RIGHT).forEach { side ->
                    Box(modifier = Modifier.weight(1f)) {
                        UI.FormField(s.tool("field_$side"), pair.optString(side), { text ->
                            write(pairs.toMutableList().also { it[index] = JSONObject(pair.toString()).put(side, text) })
                        }, app.treelune.core.ui.FieldType.TEXT_MEDIUM, required = true)
                    }
                }
                UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S, onClick = { write(pairs.filterIndexed { i, _ -> i != index }) })
            }
        }
    }
    UI.ActionButton(action = ButtonAction.ADD, display = ButtonDisplay.ICON, size = Size.S, onClick = { write(pairs + JSONObject().put(StudyQuestions.LEFT, "").put(StudyQuestions.RIGHT, "")) })
    Texts(s.tool("field_extra_right"), s.tool("extra_right_add"), StudyDeck.strings(question.optJSONArray(StudyQuestions.EXTRA_RIGHT))) { onChange(question.with(StudyQuestions.EXTRA_RIGHT, JSONArray(it))) }
}

/** The image, its zones drawn on it, and which one is right. */
@Composable
private fun ZoneEditor(question: JSONObject, s: StringsContext, onChange: (JSONObject) -> Unit) {
    val config = config(question)
    val zones = StudyDeck.objects(config.optJSONArray(ImageZoneField.ZONES))
    fun write(next: JSONObject) = onChange(question.configured(next))
    Media(config, ImageZoneField.IMAGE, s.tool("field_image"), StudyQuestions.IMAGE_CONFIG) { write(it) }
    val image = FileField.ids(config.opt(ImageZoneField.IMAGE)).firstOrNull() ?: return UI.Text(s.shared("image_zone_no_image_yet"), TextType.CAPTION)
    ZonesEditor(image, zones) { next ->
        // A zone drawn has no name yet; its number stands for one until it is given
        val named = next.mapIndexed { i, zone -> if (zone.has(ImageZoneField.LABEL)) zone else zone.put(ImageZoneField.LABEL, s.shared("image_zone_number").format(i + 1)) }
        val changed = question.configured(JSONObject(config.toString()).put(ImageZoneField.ZONES, JSONArray(named)))
        onChange(if (named.any { it.optString(ImageZone.ID) == question.optString(StudyQuestions.ANSWER) }) changed else changed.with(StudyQuestions.ANSWER, null))
    }
    zones.forEachIndexed { index, zone ->
        val id = zone.optString(ImageZone.ID)
        key(id) {
            UI.FormField(s.shared("image_zone_number").format(index + 1), zone.optString(ImageZoneField.LABEL), { text ->
                write(JSONObject(config.toString()).put(ImageZoneField.ZONES, JSONArray(zones.toMutableList().also { it[index] = JSONObject(zone.toString()).put(ImageZoneField.LABEL, text) })))
            }, required = true)
            UI.Checkbox(checked = question.optString(StudyQuestions.ANSWER) == id, label = s.tool("editor_right_zone"), onCheckedChange = { onChange(question.with(StudyQuestions.ANSWER, id.takeIf { _ -> it })) })
        }
    }
    UI.Checkbox(checked = config.optBoolean(ImageZoneField.SHOW_ZONES, true), label = s.shared("field_config_show_zones"), onCheckedChange = { write(JSONObject(config.toString()).put(ImageZoneField.SHOW_ZONES, it)) })
}

/** A number or a scale: its settings, the right answer entered as it will be, and for a number the gap accepted. */
@Composable
private fun ValueEditor(question: JSONObject, form: Form, s: StringsContext, onChange: (JSONObject) -> Unit) {
    val context = LocalContext.current
    val config = config(question)
    @Composable
    fun Setting(key: String, label: String, whole: Boolean = false) = FieldInput(
        FieldDefinition(key, label, null, FieldType.NUMERIC, false, mapOf("decimals" to if (whole) 0 else 6)), JsonUtils.toValue(config.opt(key)),
        { value -> onChange(question.configured(config.with(key, value))) }, context, required = form == Form.SCALE || whole)
    if (form == Form.NUMBER) {
        Setting("decimals", s.shared("field_config_decimals"), whole = true)
        UI.FormField(s.shared("field_config_unit"), config.optString("unit"), { onChange(question.configured(config.with("unit", it))) }, required = false)
    } else {
        Setting("min", s.shared("field_config_min"))
        Setting("max", s.shared("field_config_max"))
        Setting("step", s.shared("field_config_step"))
    }
    // Drawn once its settings hold: a scale without its bounds shows none
    val field = remember(config.toString()) { StudyQuestions.fieldOf(question, s.tool("field_answer"))?.takeIf { FieldConfigValidator.configRefusal(it, context) == null } } ?: return
    FieldInput(field, JsonUtils.toValue(question.opt(StudyQuestions.ANSWER)), { onChange(question.with(StudyQuestions.ANSWER, it)) }, context, required = true)
    if (form == Form.NUMBER) FieldInput(FieldDefinition(StudyQuestions.TOLERANCE, s.tool("field_tolerance"), null, FieldType.NUMERIC, false, mapOf("decimals" to 6)),
        JsonUtils.toValue(question.opt(StudyQuestions.TOLERANCE)), { onChange(question.with(StudyQuestions.TOLERANCE, it)) }, context)
}

/** A list of short texts: those there, each with its delete button, and a field whose button adds one. */
@Composable
internal fun Texts(label: String, add: String, values: List<String>, onChange: (List<String>) -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        if (values.isNotEmpty()) UI.Text(label, TextType.CAPTION)
        values.forEach { value ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) { UI.Text(value, TextType.BODY) }
                UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S, onClick = { onChange(values - value) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            Box(modifier = Modifier.weight(1f)) { UI.FormField(add, typed, { typed = it }, app.treelune.core.ui.FieldType.TEXT_MEDIUM, required = false) }
            UI.ActionButton(action = ButtonAction.ADD, display = ButtonDisplay.ICON, size = Size.S, onClick = {
                val text = typed.trim()
                if (text.isNotEmpty() && text !in values) onChange(values + text)
                typed = ""
            })
        }
    }
}
