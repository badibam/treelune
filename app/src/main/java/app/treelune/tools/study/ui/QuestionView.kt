package app.treelune.tools.study.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldInput
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FileField
import app.treelune.core.fields.ImageZone
import app.treelune.core.fields.ImageZoneField
import app.treelune.core.fields.formatValue
import app.treelune.core.files.FileListView
import app.treelune.core.files.ZoneLook
import app.treelune.core.files.ZonesImage
import app.treelune.core.markup.ui.MarkupText
import app.treelune.core.strings.StringsContext
import app.treelune.core.themes.TagColor
import app.treelune.core.ui.Emphasis
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.utils.JsonUtils
import app.treelune.tools.study.StudyDeck
import app.treelune.tools.study.StudyJudge
import app.treelune.tools.study.StudyQuestions
import app.treelune.tools.study.StudyQuestions.Form
import org.json.JSONObject

/** Past so many options, a search narrows them. */
private const val SEARCHED_OPTIONS = 15

/** What was said beside a question: its text in the app's markup, then its media, the first large. */
@Composable
internal fun Said(json: JSONObject?) {
    if (json == null) return
    json.optString(StudyQuestions.TEXT).takeIf { it.isNotBlank() }?.let { MarkupText(it, icons = false, selectable = false) }
    FileField.ids(json.opt(StudyQuestions.MEDIA)).takeIf { it.isNotEmpty() }?.let { FileListView(it, large = true) }
}

/**
 * A question written here, asked: what it shares with its entry's others, its own text and media,
 * then what is filled in. Nothing of it knows of the session around it.
 *
 * @param seed What the order of the options drawn depends on
 */
@Composable
internal fun QuestionAsked(question: SessionState.Asked.Question, answer: Any?, seed: Long, s: StringsContext, onAnswer: (Any?) -> Unit) {
    val context = LocalContext.current
    val (data, item) = question.data to question.item
    val label = s.tool("session_your_answer")
    Statement(question, s, corrected = false)
    when (item.form) {
        Form.RECALL -> {}
        Form.HOLE, Form.COVER -> FieldInput(shortAnswer(label), answer, onAnswer, context)
        Form.CHOICE, Form.CHOICES -> {
            val field = item.field(label)!!
            val choice = ChoiceSettings.fromConfig(field.config)
            val several = item.form == Form.CHOICES
            val chosen = if (several) (answer as? List<*>).orEmpty().map { it.toString() } else listOfNotNull(answer as? String)
            val pick = item.json.optInt(StudyQuestions.PICK, 0)
            if (several) UI.Text(if (pick > 0) s.tool("session_pick").format(pick) else s.tool("session_several"), TextType.CAPTION)
            var search by rememberSaveable(item.id) { mutableStateOf("") }
            val searched = choice.options.size > SEARCHED_OPTIONS
            if (searched) UI.FormField(s.tool("session_search"), search, { search = it }, app.treelune.core.ui.FieldType.SEARCH, required = false)
            choice.options.filter { !searched || it in chosen || choice.labelOf(it).contains(search.trim(), ignoreCase = true) }.forEach { option ->
                key(option) {
                    UI.Checkbox(checked = option in chosen, label = choice.labelOf(option), onCheckedChange = { on ->
                        onAnswer(when {
                            !several -> option.takeIf { on }
                            on -> choice.options.filter { it in chosen || it == option }
                            else -> (chosen - option).ifEmpty { null }
                        })
                    })
                }
            }
        }
        Form.ORDER -> {
            // Never shown in the right order, which the field would take as it is
            val field = remember(item.id, seed) {
                val stored = item.field(label)!!
                val choice = ChoiceSettings.fromConfig(stored.config)
                val right = StudyDeck.strings(item.json.optJSONArray(StudyQuestions.ANSWER))
                val mixed = StudyJudge.shuffled(right, kotlin.random.Random(seed + item.id.hashCode()))
                stored.copy(config = stored.config.orEmpty() + ("options" to ChoiceSettings.storedOptions(mixed, choice.labels)))
            }
            FieldInput(field, answer, onAnswer, context)
        }
        Form.PAIRS -> {
            val lefts = StudyDeck.objects(item.json.optJSONArray(StudyQuestions.PAIRS)).map { it.optString(StudyQuestions.LEFT) }
            val rights = remember(item.id, seed) { StudyQuestions.rights(item.json).shuffled(kotlin.random.Random(seed + item.id.hashCode())) }
            val given = (answer as? List<*>)?.map { it?.toString() } ?: List(lefts.size) { null }
            lefts.forEachIndexed { index, left ->
                UI.FormSelection(label = left, options = rights, selected = given.getOrNull(index).orEmpty(), required = false, onSelect = { right ->
                    onAnswer(List(lefts.size) { if (it == index) right else given.getOrNull(it) ?: "" })
                })
            }
        }
        else -> FieldInput(item.field(label)!!, answer, onAnswer, context)
    }
}

private fun shortAnswer(label: String) = FieldDefinition(StudyQuestions.ANSWER, label, null, FieldType.TEXT, false, mapOf("length" to "MEDIUM"))

/**
 * A question written here, corrected: what it asked, each option ticked rightly, wrongly or
 * forgotten with its explanation, the answer given beside the right one, then the explanation.
 *
 * @param right Whether the answer stands as right, null when the person rates themself
 */
@Composable
internal fun QuestionCorrected(question: SessionState.Asked.Question, answer: Any?, right: Boolean?, s: StringsContext) {
    val item = question.item
    val context = LocalContext.current
    Statement(question, s, corrected = true, right = right, answer = answer)
    right?.let { UI.Tag(s.tool(if (it) "session_right" else "session_wrong"), if (it) TagColor.GREEN else TagColor.RED) }
    when (item.form) {
        Form.RECALL -> Said(item.json.optJSONObject(StudyQuestions.BACK))
        Form.CHOICE, Form.CHOICES -> {
            val choice = ChoiceSettings.fromConfig(item.field()!!.config)
            val expected = values(item.json.opt(StudyQuestions.ANSWER))
            val given = values(JsonUtils.toJSONValue(answer))
            val notes = StudyDeck.objects(item.json.optJSONArray(StudyQuestions.OPTION_NOTES)).associateBy { it.optString(StudyQuestions.OPTION) }
            choice.options.forEach { option ->
                OptionCorrected(choice.labelOf(option), ticked = option in given, expected = option in expected, note = notes[option], s = s)
            }
        }
        Form.PAIRS -> {
            val given = values(JsonUtils.toJSONValue(answer))
            StudyDeck.objects(item.json.optJSONArray(StudyQuestions.PAIRS)).forEachIndexed { index, pair ->
                val expected = pair.optString(StudyQuestions.RIGHT)
                Given(pair.optString(StudyQuestions.LEFT), given.getOrNull(index).orEmpty(), expected, given.getOrNull(index) == expected, s)
            }
        }
        // The zones say it on the image
        Form.IMAGE_ZONE -> {}
        Form.HOLE, Form.COVER, Form.SHORT_TEXT -> Given(null, answer?.toString().orEmpty(), item.accepted.joinToString(" / "), right == true, s)
        else -> {
            val field = item.field()!!
            val expected = JsonUtils.toValue(item.json.opt(StudyQuestions.ANSWER))
            if (item.form == Form.FREE_TEXT) {
                answer?.toString()?.takeIf { it.isNotBlank() }?.let { UI.Text(s.tool("session_your_answer"), TextType.CAPTION); MarkupText(it, icons = false, selectable = false) }
                UI.Text(s.tool("session_the_answer"), TextType.CAPTION)
                MarkupText(expected.toString(), icons = false, selectable = false)
            } else Given(null, answer?.let { field.formatValue(it, context) }.orEmpty(), field.formatValue(expected, context), right == true, s)
        }
    }
    item.json.optJSONObject(StudyQuestions.EXPLANATION)?.let {
        UI.Divider()
        Said(it)
    }
}

private fun values(value: Any?): List<String> = when (value) {
    null, JSONObject.NULL -> emptyList()
    is org.json.JSONArray -> (0 until value.length()).map { value.opt(it).toString() }
    else -> listOf(value.toString())
}

/** The answer given, beside the right one when they differ. */
@Composable
private fun Given(title: String?, given: String, expected: String, right: Boolean, s: StringsContext) {
    title?.let { UI.Text(it, TextType.STRONG) }
    if (!right && given.isNotBlank()) UI.Text(s.tool("session_given").format(given), TextType.BODY)
    UI.Text(s.tool("session_expected").format(expected), if (right) TextType.BODY else TextType.STRONG)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionCorrected(label: String, ticked: Boolean, expected: Boolean, note: JSONObject?, s: StringsContext) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = UI.Space.XS), verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalArrangement = Arrangement.Center) {
            UI.Text(label, if (expected) TextType.STRONG else TextType.BODY, fillMaxWidth = false)
            when {
                ticked && expected -> UI.Tag(s.tool("option_right"), TagColor.GREEN)
                ticked -> UI.Tag(s.tool("option_wrong"), TagColor.RED)
                expected -> UI.Tag(s.tool("option_forgotten"), TagColor.ORANGE)
            }
        }
        note?.let {
            it.optString(StudyQuestions.EXPLANATION).takeIf { t -> t.isNotBlank() }?.let { text -> MarkupText(text, icons = false, type = TextType.CAPTION, selectable = false) }
            FileField.ids(it.opt(StudyQuestions.MEDIA)).takeIf { ids -> ids.isNotEmpty() }?.let { ids -> FileListView(ids, large = false) }
        }
    }
}

/** What a question says before it is answered, and once it is: the text with its holes, the image with its zones, or the statement under what it shares. */
@Composable
private fun Statement(question: SessionState.Asked.Question, s: StringsContext, corrected: Boolean, right: Boolean? = null, answer: Any? = null) {
    val (data, item) = question.data to question.item
    // A title would give the answer of a question that asks it; it names the context once corrected
    if (corrected) question.name?.let { UI.Text(it, TextType.CAPTION) }
    val hides = StudyQuestions.hidesOthers(data)
    when (item.form) {
        Form.HOLE -> {
            val strong = UI.emphasis(Emphasis.BOLD)
            UI.Text(buildAnnotatedString {
                StudyDeck.objects(data.optJSONArray(StudyQuestions.SEGMENTS)).forEach { segment ->
                    val asked = segment.optString(StudyQuestions.ID) == item.id
                    when {
                        !segment.has(StudyQuestions.ANSWER) -> append(segment.optString(StudyQuestions.TEXT))
                        asked -> withStyle(strong) { append(if (corrected) segment.optString(StudyQuestions.ANSWER) else s.tool("hole_asked")) }
                        hides && !corrected -> append(s.tool("hole_hidden"))
                        else -> append(segment.optString(StudyQuestions.ANSWER))
                    }
                }
            }, TextType.BODY)
        }
        Form.COVER -> FileField.ids(data.opt(StudyQuestions.IMAGE)).firstOrNull()?.let { image ->
            val zones = ImageZone.listOf(data.optJSONArray(StudyQuestions.ZONES))
            ZonesImage(image, zones, look = { zone ->
                when {
                    zone.id == item.id -> if (!corrected) ZoneLook.HIGHLIGHTED else if (right == false) ZoneLook.WRONG else ZoneLook.RIGHT
                    hides && !corrected -> ZoneLook.COVERED
                    else -> ZoneLook.INVISIBLE
                }
            })
            if (!corrected) UI.Text(s.tool("session_cover"), TextType.BODY)
        }
        else -> {
            Said(data.optJSONObject(StudyQuestions.CONTEXT))
            MarkupText(item.json.optString(StudyQuestions.TEXT), icons = false, type = if (data.has(StudyQuestions.CONTEXT)) TextType.STRONG else TextType.BODY, selectable = false)
            FileField.ids(item.json.opt(StudyQuestions.MEDIA)).takeIf { it.isNotEmpty() }?.let { FileListView(it, large = true) }
            if (corrected && item.form == Form.IMAGE_ZONE) {
                val config = item.field()!!.config
                ImageZoneField.image(config)?.let { image ->
                    val expected = item.json.optString(StudyQuestions.ANSWER)
                    ZonesImage(image, ImageZoneField.zones(config), look = { zone ->
                        if (zone.id == expected) ZoneLook.RIGHT else if (zone.id == answer) ZoneLook.WRONG else ZoneLook.INVISIBLE
                    })
                    UI.Text(s.tool("session_expected").format(ImageZoneField.labels(config)[expected] ?: expected), TextType.STRONG)
                }
            }
        }
    }
}

/**
 * One face of a line of another tool: its first field large, the question or the answer; the others
 * smaller, as details, without their labels. Each value shows as its field type shows it; an empty
 * one does not show — the first field of a front is never empty, a line without it making no card.
 * A field gone from the source since the session started is an error, never a value shown blind.
 */
@Composable
internal fun Face(values: List<Pair<String, Any?>>, fields: Map<String, FieldDefinition>, s: StringsContext) {
    val context = LocalContext.current
    values.forEachIndexed { index, (path, value) ->
        val field = fields[path] ?: return@forEachIndexed UI.Text(s.tool("error_field_gone_session"), TextType.ERROR)
        if (value == null) return@forEachIndexed
        // A file is seen or heard, whichever face it heads; a text heads it large, a long one with its marks read
        if (index == 0 && with(app.treelune.core.fields.TextLength.fromString(field.config?.get("length") as? String)) { field.type == FieldType.TEXT && formatted && !json }) MarkupText(value.toString(), icons = false, type = TextType.TITLE, selectable = false, align = androidx.compose.ui.text.style.TextAlign.Center)
        else if (index == 0 && field.type != FieldType.FILE) UI.Text(field.formatValue(value, context), TextType.TITLE, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        else app.treelune.core.fields.FieldValue(field, value, context)
    }
}
