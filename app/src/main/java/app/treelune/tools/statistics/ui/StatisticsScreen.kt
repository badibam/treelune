package app.treelune.tools.statistics.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.tools.OpenAt
import app.treelune.core.tools.ToolConfigSettings
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.Duration
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.ButtonRow
import app.treelune.core.ui.pageScroll
import app.treelune.core.ui.rememberShown
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.DateUtils
import app.treelune.core.utils.JsonUtils
import app.treelune.tools.statistics.Answers
import app.treelune.tools.statistics.Followed
import app.treelune.tools.statistics.Kinds
import app.treelune.tools.statistics.LineUnit
import app.treelune.tools.statistics.Lines
import app.treelune.tools.statistics.Question
import app.treelune.tools.statistics.StatisticsToolType
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** Where the tool stands: a question kept ([id]), one asked and not kept ([question] alone), or the form of either ([form]). */
private data class Step(val id: String?, val question: JSONObject?, val form: Boolean, val title: String) {
    fun toJson(): JSONObject = JSONObject().put("form", form).put("title", title).apply { id?.let { put("id", it) }; question?.let { put("question", it) } }

    companion object {
        fun all(json: String): List<Step> = JSONArray(json).let { steps ->
            (0 until steps.length()).map { steps.getJSONObject(it) }.map { Step(it.optString("id").ifEmpty { null }, it.optJSONObject("question"), it.getBoolean("form"), it.optString("title")) }
        }
    }
}

/**
 * A Statistics tool's page (docs/TOOLS.md, « Statistics »): the experiments going on, the questions
 * kept, each with its answer in one line, then the data followed, each touched to start a question
 * from it. Each step shows an answer already: a data's summary, then its link with another, or what
 * goes with it; a link leads to its experiment. Nothing is kept before « Keep ».
 */
@Composable
fun StatisticsScreen(toolInstanceId: String, onNavigateBack: () -> Unit, onConfigureClick: () -> Unit, openAt: OpenAt?) {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val scope = rememberCoroutineScope()
    val s = remember { Strings.`for`(tool = "statistics", context = context) }

    var config by rememberShown<JSONObject?>("page:$toolInstanceId:config") { null }
    var overview by rememberShown<Map<String, Any?>?>("page:$toolInstanceId:overview") { null }
    var offer by remember { mutableStateOf<Offer?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var stepsJson by rememberSaveable { mutableStateOf(JSONArray((openAt as? OpenAt.Entry)?.let { listOf(Step(it.id, null, false, "").toJson()) }.orEmpty()).toString()) }
    val steps = remember(stepsJson) { Step.all(stepsJson) }
    fun go(next: List<Step>) { stepsJson = JSONArray(next.map { it.toJson() }).toString() }
    fun back() = go(steps.dropLast(1))

    LaunchedEffect(toolInstanceId, version) {
        val tool = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to toolInstanceId))
        @Suppress("UNCHECKED_CAST")
        val read = ((tool.data?.get("tool_instance") as? Map<*, *>)?.get("config") as? Map<String, Any?>)?.let { JsonUtils.toJSONObject(it) }
        if (read == null) { problem = tool.error ?: s.shared("tools_loading_config"); return@LaunchedEffect }
        config = read
        try {
            offer = Offer.of(read, context)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            problem = e.message
            return@LaunchedEffect
        }
        val result = coordinator.processUserAction("statistics.overview", mapOf("tool_instance_id" to toolInstanceId))
        if (result.isSuccess) { overview = result.data; problem = null } else problem = result.error
    }
    LaunchedEffect(toolInstanceId) { DataChangeNotifier.changes.collect { event -> if (event.mayChangeReadings()) version++ } }

    /** [question] kept under [title] as the entry [id], or a new one; what is missing said. */
    fun keep(id: String?, question: JSONObject, title: String, before: JSONObject?, then: (String) -> Unit) = scope.launch {
        // A setting no longer there is cleared
        val data = JsonUtils.toMap(question) + before?.keys()?.asSequence()?.filter { !question.has(it) }?.associateWith { null }.orEmpty()
        val result = coordinator.processUserAction(if (id == null) "tool_data.create" else "tool_data.update", buildMap {
            put(if (id == null) "tool_instance_id" else "id", id ?: toolInstanceId)
            put("data", data)
            if (id != null || title.isNotEmpty()) put("name", title.ifEmpty { null })
        })
        if (result.isSuccess) then(id ?: result.data?.get("id") as String) else UI.Toast(result.error ?: s.shared("message_error_simple"), Duration.LONG)
    }

    val step = steps.lastOrNull()
    val offered = offer
    if (step != null) {
        if (offered == null) { Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.L)) { problem?.let { UI.Text(it, TextType.ERROR) } ?: UI.LoadingIndicator() }; return }
        // Each step's page its own: its scroll and what it loaded
        key(steps.size, step.id, step.question?.toString()) {
            if (step.form) QuestionForm(step.question!!, step.title, offered, changing = step.id != null, onBack = { back() }) { question, title ->
                when {
                    // An experiment has no answer to look at first: kept at once
                    step.id != null || question.optString(Question.TYPE) == Question.EXPERIMENT -> keep(step.id, question, title, step.question) { id -> go(steps.dropLast(if (step.id != null) 2 else 1) + Step(id, null, false, "")) }
                    else -> go(steps.dropLast(1) + Step(null, question, false, title))
                }
            }
            else QuestionPage(toolInstanceId, step.id, step.question, step.title, offered, version, s,
                onBack = { back() },
                onGo = { question -> go(steps + Step(null, question, false, "")) },
                onForm = { id, question, title -> go(steps + Step(id, question, true, title)) },
                onKeep = { question, title -> keep(null, question, title, null) { id -> go(steps.dropLast(1) + Step(id, null, false, "")) } })
        }
        androidx.activity.compose.BackHandler(enabled = !step.form) { back() }
        return
    }

    val settings = config?.let { ToolConfigSettings.read(StatisticsToolType, it, context) }
    Column(modifier = Modifier.fillMaxSize().padding(vertical = UI.Space.L).pageScroll(), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
        UI.PageHeader(
            title = settings?.string("name") ?: StatisticsToolType.getDisplayName(context),
            subtitle = StatisticsToolType.pageSubtitle(context, settings?.string("description")),
            icon = settings?.string("icon_name"),
            iconColor = app.treelune.core.themes.IconColor.of(settings?.string(app.treelune.core.themes.IconColor.KEY)),
            leftButton = ButtonAction.BACK, rightButton = ButtonAction.CONFIGURE, onLeftClick = onNavigateBack, onRightClick = onConfigureClick
        )
        problem?.let { UI.Text(it, TextType.ERROR) }
        val read = overview ?: return@Column run { if (problem == null) UI.LoadingIndicator() }
        val questions = maps(read["questions"])
        val (running, kept) = questions.partition { it[Answers.TYPE] == Question.EXPERIMENT && it["status"] in GOING }
        val data = maps(read[Followed.LIST])
        if (data.isEmpty()) {
            UI.Text(s.tool("page_empty"), TextType.BODY)
            UI.Button(type = ButtonType.PRIMARY, onClick = onConfigureClick) { UI.Text(s.tool("page_add_data"), TextType.LABEL) }
        }
        fun open(question: Map<*, *>) = go(listOf(Step(question["id"] as String, null, false, "")))
        if (running.isNotEmpty()) {
            UI.Text(s.tool("page_experiments"), TextType.SUBTITLE)
            running.forEach { OpeningLine(it[Answers.TITLE].toString(), (it[Answers.SHORT] ?: it["error"])?.toString()) { open(it) } }
        }
        if (kept.isNotEmpty()) {
            UI.Text(s.tool("page_questions"), TextType.SUBTITLE)
            kept.forEach { OpeningLine(it[Answers.TITLE].toString(), listOfNotNull(it[Answers.SHORT] ?: it["error"], s.tool("frozen_short").takeIf { _ -> it["frozen"] == true }).joinToString(" · ")) { open(it) } }
        }
        if (data.isNotEmpty()) {
            UI.Text(s.tool("page_data"), TextType.SUBTITLE)
            UI.Text(s.tool("page_data_note"), TextType.CAPTION)
            data.forEach { one ->
                val key = one["key"] as String
                OpeningLine(one["name"].toString(), (one["error"] ?: one[Answers.SHORT])?.toString()) {
                    if (one["error"] != null) onConfigureClick()
                    else go(listOf(Step(null, JSONObject().put(Question.TYPE, Question.SUMMARY).put(Question.B, key)
                        .put(Question.LINES, stored(LineUnit.entries.first { it.key == one[Question.UNIT] }.let { Lines(it, key.takeIf { _ -> !it.isStep }) })), false, "")))
                }
            }
            UI.Button(type = ButtonType.SECONDARY, onClick = {
                go(listOf(Step(null, JSONObject().put(Question.TYPE, Question.LINK).put(Question.LINES, JSONObject().put(Question.UNIT, LineUnit.DAY.key)), true, "")))
            }) { UI.Text(s.tool("page_new"), TextType.LABEL) }
        }
    }
}

/** The statuses of an experiment going on. */
private val GOING = setOf(app.treelune.tools.statistics.Experiments.WAITING, StatisticsToolType.RUNNING)

/** A question's page: its answer, and where it leads. */
@Composable
private fun QuestionPage(toolInstanceId: String, id: String?, asked: JSONObject?, title: String, offer: Offer, version: Int, s: StringsContext,
                         onBack: () -> Unit, onGo: (JSONObject) -> Unit, onForm: (String?, JSONObject, String) -> Unit, onKeep: (JSONObject, String) -> Unit) {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val scope = rememberCoroutineScope()
    var answer by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var stored by remember { mutableStateOf<JSONObject?>(null) }
    var name by remember { mutableStateOf(title) }
    var problem by remember { mutableStateOf<String?>(null) }
    var with by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var abandoning by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(id, asked?.toString(), version) {
        if (id != null) {
            val entry = coordinator.processUserAction("tool_data.get_single", mapOf("entry_id" to id)).data?.get("entry") as? Map<*, *>
            if (entry == null) { onBack(); return@LaunchedEffect }
            stored = JsonUtils.toJSONObject((entry["data"] as Map<*, *>).entries.associate { it.key.toString() to it.value })
            name = entry["name"] as? String ?: ""
        } else stored = asked
        val result = if (id != null) coordinator.processUserAction("statistics.answer", mapOf("tool_instance_id" to toolInstanceId, "id" to id, "drawn" to true))
            else coordinator.processUserAction("statistics.ask", JsonUtils.toMap(asked!!) + mapOf("tool_instance_id" to toolInstanceId, "drawn" to true))
        if (result.isSuccess) { answer = result.data; problem = null } else { answer = null; problem = result.error }
    }
    /** An operation of the tool on this question, its refusal said. */
    fun act(operation: String, then: (Map<String, Any?>) -> Unit = {}) = scope.launch {
        val result = coordinator.processUserAction(operation, if (operation.startsWith("tool_data")) mapOf("id" to id) else mapOf("tool_instance_id" to toolInstanceId, "id" to id))
        if (result.isSuccess) then(result.data.orEmpty()) else UI.Toast(result.error ?: s.shared("message_error_simple"), Duration.LONG)
    }

    Column(modifier = Modifier.fillMaxSize().padding(vertical = UI.Space.L).pageScroll(), verticalArrangement = Arrangement.spacedBy(UI.Space.L)) {
        UI.PageHeader(title = name.ifEmpty { null } ?: answer?.get(Answers.TITLE)?.toString() ?: "", subtitle = stored?.optString(Question.TYPE)?.takeIf { it.isNotEmpty() }?.let { s.tool("type_$it") },
            leftButton = ButtonAction.BACK, onLeftClick = onBack)
        problem?.let { UI.Text(it, TextType.ERROR) }
        val question = stored
        val read = answer
        if (read == null && problem == null) UI.LoadingIndicator()
        val type = question?.optString(Question.TYPE)
        val measured = question?.optString(Question.B)
        val lines = question?.optJSONObject(Question.LINES)
        fun lined(type: String) = JSONObject().put(Question.TYPE, type).put(Question.LINES, lines ?: JSONObject().put(Question.UNIT, LineUnit.DAY.key))
        read?.let {
            (it["timestamp"] as? Number)?.takeIf { _ -> it["frozen"] == true }?.let { at -> UI.Text(s.tool("frozen_at").format(DateUtils.formatFullDateTime(at.toLong())), TextType.CAPTION) }
            AnswerView(it, s) { cause, lag, among -> onGo(lined(Question.LINK).put(Question.A, cause).put(Question.B, measured).put(Question.AMONG, JSONArray(among)).apply { if (lag > 0) put(Question.LAG, lag) }) }
        }
        if (question == null) return@Column

        val status = read?.get("status")
        if (type == Question.EXPERIMENT && status in GOING && question.optString(Question.DRAW_BY) == Question.BY_OCCASION)
            UI.Button(type = ButtonType.PRIMARY, onClick = { act("statistics.draw") { UI.Toast(s.tool("draw_said").format(it["label"], it["number"], it["of"]), Duration.LONG) } }) { UI.Text(s.tool("gesture_draw"), TextType.LABEL) }

        // Where a summary and a link lead
        if (type == Question.SUMMARY) {
            val own = offer.fields[measured]
            // What is looked at is this one when a mean is made of it, else the other
            val others = offer.fields.filter { (key, field) -> key != measured && Kinds.isRead(field) && (own != null && Kinds.isMeasured(own) || Kinds.isMeasured(field)) }
            ButtonRow {
                if (others.isNotEmpty()) UI.Button(type = ButtonType.PRIMARY, onClick = { with = true }) { UI.Text(s.tool("go_with"), TextType.LABEL) }
                if (own != null && Kinds.isMeasured(own) && offer.fields.size > 1) UI.Button(type = ButtonType.DEFAULT, onClick = { onGo(lined(Question.AROUND).put(Question.B, measured)) }) { UI.Text(s.tool("type_around"), TextType.LABEL) }
            }
            if (with && own != null) {
                val calendar = if (lines?.optString(Question.UNIT) == LineUnit.DAY.key && Kinds.isMeasured(own)) Question.CALENDAR.map { it to s.tool("calendar_$it") } else emptyList()
                val options = others.map { (key, field) -> key to field.displayName } + calendar
                UI.Dialog(type = DialogType.SELECTION, onConfirm = {}, onCancel = { with = false }) {
                    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                        UI.Text(s.tool("go_with_title").format(own.displayName), TextType.SUBTITLE)
                        options.forEach { (key, label) ->
                            OpeningLine(label, null) {
                                with = false
                                val looked = if (Kinds.isMeasured(own)) measured to key else key to measured
                                onGo(lined(Question.LINK).put(Question.B, looked.first).put(Question.A, looked.second))
                            }
                        }
                    }
                }
            }
        }
        if (type == Question.LINK && question.optString(Question.A).let { it.isNotEmpty() && it !in Question.CALENDAR && it != Question.SINCE })
            UI.Button(type = ButtonType.DEFAULT, onClick = {
                val cause = offer.fields[question.optString(Question.A)]?.displayName.orEmpty()
                onForm(null, drawnBy(JSONObject().put(Question.TYPE, Question.EXPERIMENT).put(Question.B, measured).put(Question.LABEL_A, cause), Question.BY_DAY, offer), "")
            }) { UI.Text(s.tool("go_experiment"), TextType.LABEL) }

        ButtonRow {
            if (id == null) UI.Button(type = ButtonType.PRIMARY, onClick = { onKeep(question, name) }) { UI.Text(s.tool("keep"), TextType.LABEL) }
            val frozen = read?.get("frozen") == true
            val begun = type == Question.EXPERIMENT && status != app.treelune.tools.statistics.Experiments.WAITING
            if (!frozen && !begun) UI.Button(type = ButtonType.DEFAULT, onClick = { onForm(id, question, name) }) { UI.Text(s.tool("change"), TextType.LABEL) }
            if (id != null) {
                if (type != Question.EXPERIMENT) UI.Button(type = ButtonType.DEFAULT, onClick = { act(if (frozen) "statistics.unfreeze" else "statistics.freeze") }) { UI.Text(s.tool(if (frozen) "unfreeze" else "freeze"), TextType.LABEL) }
                if (type == Question.EXPERIMENT && status in GOING) UI.Button(type = ButtonType.DEFAULT, onClick = { abandoning = true }) { UI.Text(s.tool("abandon"), TextType.LABEL) }
                UI.ActionButton(action = ButtonAction.DELETE, onClick = { deleting = true })
            }
        }
    }
    if (deleting) UI.Dialog(type = DialogType.DANGER, onCancel = { deleting = false }, onConfirm = { deleting = false; act("tool_data.delete") { onBack() } }) { UI.Text(s.tool("delete_confirm"), TextType.BODY) }
    if (abandoning) UI.Dialog(type = DialogType.CONFIRM, onCancel = { abandoning = false }, onConfirm = { abandoning = false; act("statistics.abandon") }) { UI.Text(s.tool("abandon_confirm"), TextType.BODY) }
}
