package app.treelune.tools.study.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.TextFieldValue
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.CustomFieldsInput
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldInput
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FileField
import app.treelune.core.fields.toFieldDefinitions
import app.treelune.core.files.ZonesEditor
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.ComponentState
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.Duration
import app.treelune.core.ui.FieldValuesSaver
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.ButtonRow
import app.treelune.core.ui.pageScroll
import app.treelune.core.utils.JsonUtils
import app.treelune.tools.study.StudyDeck
import app.treelune.tools.study.StudyHoles
import app.treelune.tools.study.StudyQuestions
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** [this] with [key] set to [value], left out when it is null, empty or blank. */
internal fun JSONObject.with(key: String, value: Any?): JSONObject = JSONObject(toString()).apply {
    val empty = value == null || value == "" || (value is JSONObject && value.length() == 0) || (value is JSONArray && value.length() == 0)
    if (empty) remove(key) else put(key, value)
}

/** Files attached to [json] under [key], as its stored form holds them. */
@Composable
internal fun Media(json: JSONObject, key: String, label: String, config: Map<String, Any>, onChange: (JSONObject) -> Unit) {
    val context = LocalContext.current
    FieldInput(FieldDefinition(key, label, null, FieldType.FILE, false, config), FileField.ids(json.opt(key)), { value ->
        onChange(json.with(key, (value as? List<*>)?.let { JSONArray(it) }))
    }, context)
}

/**
 * The page where an entry of questions is written (docs/TOOLS.md, « Study »): its type, chosen when
 * it is new, its title, what it asks, the user's fields. Nothing is written before « Save »; the
 * service says what is missing. A question's answers stay with it, whatever is changed around.
 *
 * @param entryId The entry changed, null for a new one
 */
@Composable
fun StudyEntryEditor(toolInstanceId: String, config: JSONObject, entryId: String?, onDone: () -> Unit) {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val scope = rememberCoroutineScope()
    val s = remember { Strings.`for`(tool = "study", context = context) }

    var name by rememberSaveable { mutableStateOf("") }
    var dataJson by rememberSaveable { mutableStateOf(fresh(StudyQuestions.QUESTIONS).toString()) }
    var extra by rememberSaveable(stateSaver = FieldValuesSaver) { mutableStateOf(emptyMap<String, Any?>()) }
    // As read or as it opened, what leaving is compared with; null until then
    var initial by rememberSaveable { mutableStateOf<String?>(if (entryId == null) fresh(StudyQuestions.QUESTIONS).toString() else null) }
    var answered by rememberSaveable { mutableStateOf(false) }
    var failed by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val fields = remember(config) { config.optJSONArray("extra_fields")?.toFieldDefinitions().orEmpty() }

    fun said() = name + dataJson + JsonUtils.toJSONObject(extra)
    LaunchedEffect(entryId) {
        if (entryId == null || initial != null) return@LaunchedEffect
        val read = coordinator.processUserAction("tool_data.get_single", mapOf("entry_id" to entryId))
        val entry = read.data?.get("entry") as? Map<*, *>
        if (entry == null) { failed = read.error ?: s.shared("message_error_simple"); return@LaunchedEffect }
        fun map(key: String) = (entry[key] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value }.orEmpty()
        name = entry["name"] as? String ?: ""
        dataJson = JsonUtils.toJSONObject(map("data")).toString()
        extra = map("extra")
        answered = (map("state")["reviews"] as? List<*>)?.isNotEmpty() == true
        initial = said()
    }

    val changed = initial != null && (if (entryId == null) name.isNotBlank() || dataJson != initial else said() != initial)
    fun leave() { if (changed) leaving = true else onDone() }
    androidx.activity.compose.BackHandler { leave() }

    fun save(another: Boolean) {
        saving = true
        scope.launch {
            val data = written(JSONObject(dataJson))
            val before = initial?.takeIf { entryId != null }
            val params = buildMap<String, Any?> {
                if (entryId != null) put("id", entryId) else put("tool_instance_id", toolInstanceId)
                // A title emptied goes; a key of data or extra no longer there is cleared
                put("name", name.trim().ifEmpty { null })
                put("data", JsonUtils.toMap(data) + (if (before != null) CLEARED.filter { !data.has(it) }.associateWith { null } else emptyMap()))
                put("extra", fields.associate { it.name to extra[it.name] })
            }.let { if (entryId == null) it.filterValues { v -> v != null } else it }
            val result = coordinator.processUserAction(if (entryId != null) "tool_data.update" else "tool_data.create", params)
            saving = false
            if (!result.isSuccess) { UI.Toast(result.error ?: s.shared("message_error_simple"), Duration.LONG); return@launch }
            if (!another) return@launch onDone()
            // The next one of the same kind, its fields kept: a run of questions shares its subject
            UI.Toast(s.tool("editor_saved"), Duration.SHORT)
            name = ""
            dataJson = fresh(data.optString(StudyQuestions.TYPE)).toString()
            initial = dataJson
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(vertical = UI.Space.L).pageScroll(),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        UI.PageHeader(title = s.tool(if (entryId == null) "editor_new" else "editor_change"), leftButton = ButtonAction.BACK, onLeftClick = { leave() })
        failed?.let { return@Column UI.Text(it, TextType.ERROR) }
        if (initial == null) return@Column UI.LoadingIndicator()
        val data = remember(dataJson) { JSONObject(dataJson) }
        val type = data.optString(StudyQuestions.TYPE)

        if (entryId == null) {
            val labels = StudyQuestions.TYPES.associateWith { s.tool("type_$it") }
            UI.FormSelection(s.tool("field_entry_type"), labels.values.toList(), labels.getValue(type), { label ->
                dataJson = fresh(labels.entries.first { it.value == label }.key).toString()
                initial = dataJson
            }, required = true)
            UI.Text(s.tool("editor_type_$type"), TextType.CAPTION)
        }
        UI.FormField(s.shared("label_title"), name, { name = it }, app.treelune.core.ui.FieldType.TEXT_MEDIUM, required = false)
        val change: (JSONObject) -> Unit = { dataJson = it.toString() }
        when (type) {
            StudyQuestions.QUESTIONS -> QuestionsEditor(data, s, change)
            StudyQuestions.TEXT_HOLES -> TextHolesEditor(data, s, change)
            StudyQuestions.IMAGE_HOLES -> ImageHolesEditor(data, s, change)
        }
        if (fields.isNotEmpty()) UI.Card(type = CardType.DEFAULT) {
            Column(modifier = Modifier.padding(UI.Space.M)) {
                CustomFieldsInput(customFieldsMetadata = fields, values = extra, onValuesChange = { extra = it }, context = context, newEntry = entryId == null)
            }
        }
        UI.FormActions {
            val ready = if (saving) ComponentState.DISABLED else ComponentState.NORMAL
            UI.Button(type = ButtonType.PRIMARY, state = ready, onClick = { save(another = false) }) { UI.Text(s.tool("editor_save"), TextType.LABEL) }
            if (entryId == null) UI.Button(type = ButtonType.SECONDARY, state = ready, onClick = { save(another = true) }) { UI.Text(s.tool("editor_save_another"), TextType.LABEL) }
            else UI.Button(type = ButtonType.DANGER, state = ready, onClick = { deleting = true }) { UI.Text(s.tool("editor_delete"), TextType.LABEL) }
        }
    }

    if (leaving) UI.Dialog(type = DialogType.CONFIRM, onCancel = { leaving = false }, onConfirm = { leaving = false; onDone() }) {
        UI.Text(s.shared("settings_leave_unsaved"), TextType.BODY)
    }
    if (deleting && entryId != null) UI.Dialog(type = DialogType.DANGER, onCancel = { deleting = false }, onConfirm = {
        deleting = false
        scope.launch {
            val result = coordinator.processUserAction("tool_data.delete", mapOf("id" to entryId))
            if (result.isSuccess) onDone() else UI.Toast(result.error ?: s.shared("message_error_simple"), Duration.LONG)
        }
    }) { UI.Text(s.tool(if (answered) "editor_delete_answered" else "editor_delete_confirm"), TextType.BODY) }
}

/** The keys of an entry's data its editor may leave out, cleared then in the entry stored. */
private val CLEARED = listOf(StudyQuestions.CONTEXT, StudyQuestions.OTHERS)

/** What a new entry of [type] starts from. */
private fun fresh(type: String): JSONObject = JSONObject().put(StudyQuestions.TYPE, type).apply {
    when (type) {
        StudyQuestions.QUESTIONS -> put(StudyQuestions.QUESTIONS, JSONArray().put(JSONObject()))
        StudyQuestions.TEXT_HOLES -> put(StudyQuestions.SEGMENTS, JSONArray())
        StudyQuestions.IMAGE_HOLES -> put(StudyQuestions.ZONES, JSONArray())
    }
}

/** [data] as it is sent: the lines left empty in its lists taken out, an option without a text above all. */
private fun written(data: JSONObject): JSONObject {
    if (data.optString(StudyQuestions.TYPE) != StudyQuestions.QUESTIONS) return data
    return data.with(StudyQuestions.QUESTIONS, JSONArray(StudyDeck.objects(data.optJSONArray(StudyQuestions.QUESTIONS)).map { cleaned(it) }))
}

// ---------------------------------------------------------------------------------------------
// A text with holes
// ---------------------------------------------------------------------------------------------

/**
 * A text and the passages of it that are hidden: a word is selected, or the cursor put in it, then
 * « Hide ». Each hole is listed with the other answers it accepts.
 */
@Composable
private fun TextHolesEditor(data: JSONObject, s: StringsContext, onChange: (JSONObject) -> Unit) {
    val holes = StudyHoles.of(data.optJSONArray(StudyQuestions.SEGMENTS))
    var field by remember { mutableStateOf(TextFieldValue(holes.text)) }
    // Changed from outside (a hole taken out, the next entry): the cursor kept where it can stand
    if (field.text != holes.text) field = TextFieldValue(holes.text)
    fun write(next: StudyHoles) = onChange(JSONObject(data.toString()).put(StudyQuestions.SEGMENTS, next.segments()))

    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        // A plain text: a list continued by itself would move the holes' places
        UI.FormField(label = s.tool("field_hole_text"), value = field, onChange = { next ->
            field = next
            if (next.text != holes.text) write(holes.typed(next.text))
        }, fieldType = app.treelune.core.ui.FieldType.TEXT_UNLIMITED, required = true)
        ButtonRow {
            UI.Button(type = ButtonType.SECONDARY, onClick = {
                val range = if (!field.selection.collapsed) field.selection.min to field.selection.max else holes.wordAt(field.selection.start)?.let { it.first to it.last + 1 }
                val next = range?.let { (from, to) -> holes.hidden(from, to) }
                if (next == null || next == holes) UI.Toast(s.tool("hole_nothing"), Duration.SHORT) else write(next)
            }) { UI.Text(s.tool("hole_hide"), TextType.LABEL) }
        }
        if (holes.holes.isEmpty()) UI.Text(s.tool("hole_how"), TextType.CAPTION)
        holes.holes.forEachIndexed { index, hole ->
            key(index, hole.id) {
                UI.Card(type = CardType.DEFAULT) {
                    Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                        UI.Text(holes.answer(hole), TextType.STRONG)
                        Accepted(hole.accepted, s) { next -> write(holes.copy(holes = holes.holes.map { if (it === hole) it.copy(accepted = next) else it })) }
                        UI.Button(type = ButtonType.DEFAULT, size = Size.S, onClick = { write(holes.shown(hole)) }) { UI.Text(s.tool("hole_show"), TextType.LABEL) }
                    }
                }
            }
        }
        Others(data, s, onChange)
    }
}

/** Whether the other holes are hidden while one is asked, one setting for the entry. */
@Composable
private fun Others(data: JSONObject, s: StringsContext, onChange: (JSONObject) -> Unit) = UI.Checkbox(
    checked = StudyQuestions.hidesOthers(data),
    onCheckedChange = { onChange(JSONObject(data.toString()).put(StudyQuestions.OTHERS, if (it) StudyQuestions.HIDDEN else StudyQuestions.SHOWN)) },
    label = s.tool("field_hide_others")
)

// ---------------------------------------------------------------------------------------------
// An image with covered zones
// ---------------------------------------------------------------------------------------------

@Composable
private fun ImageHolesEditor(data: JSONObject, s: StringsContext, onChange: (JSONObject) -> Unit) {
    val zones = StudyDeck.objects(data.optJSONArray(StudyQuestions.ZONES))
    fun write(next: List<JSONObject>) = onChange(JSONObject(data.toString()).put(StudyQuestions.ZONES, JSONArray(next)))
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        Media(data, StudyQuestions.IMAGE, s.tool("field_image"), StudyQuestions.IMAGE_CONFIG, onChange)
        val image = FileField.ids(data.opt(StudyQuestions.IMAGE)).firstOrNull()
        if (image == null) UI.Text(s.shared("image_zone_no_image_yet"), TextType.CAPTION)
        else ZonesEditor(image, zones) { write(it) }
        zones.forEachIndexed { index, zone ->
            key(zone.optString(StudyQuestions.ID)) {
                UI.Card(type = CardType.DEFAULT) {
                    Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                        UI.Text(s.shared("image_zone_number").format(index + 1), TextType.CAPTION)
                        UI.FormField(s.tool("field_zone_answer"), zone.optString(StudyQuestions.ANSWER), { text ->
                            write(zones.toMutableList().also { it[index] = JSONObject(zone.toString()).put(StudyQuestions.ANSWER, text) })
                        }, app.treelune.core.ui.FieldType.TEXT_MEDIUM, required = true)
                        Accepted(StudyDeck.strings(zone.optJSONArray(StudyQuestions.ACCEPTED)), s) { next ->
                            write(zones.toMutableList().also { it[index] = zone.with(StudyQuestions.ACCEPTED, JSONArray(next)) })
                        }
                    }
                }
            }
        }
        Others(data, s, onChange)
    }
}

/** The other answers accepted, typed one after the other, each taken off by a touch on its delete button. */
@Composable
internal fun Accepted(values: List<String>, s: StringsContext, onChange: (List<String>) -> Unit) = Texts(s.tool("field_accepted"), s.tool("accepted_add"), values, onChange)
