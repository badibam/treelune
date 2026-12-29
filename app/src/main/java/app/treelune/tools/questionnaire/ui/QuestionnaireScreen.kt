package app.treelune.tools.questionnaire.ui

import app.treelune.core.ui.components.ButtonRow
import app.treelune.core.ui.pageScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.commands.CommandResult
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.CustomFieldsDisplay
import app.treelune.core.fields.CustomFieldsInput
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldInput
import app.treelune.core.fields.FieldsLayout
import app.treelune.core.fields.toFieldDefinitions
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.tools.ToolConfigSettings
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.ComponentState
import app.treelune.core.ui.CardType
import app.treelune.core.ui.Duration
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.rememberWorkScope
import app.treelune.core.utils.DataChangeEvent
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.FormatUtils
import app.treelune.core.utils.JsonUtils
import app.treelune.tools.questionnaire.PendingAnswers
import app.treelune.tools.questionnaire.QuestionnaireToolType
import org.json.JSONObject

/** An entry as the screen lists it: its answers and where it stands. */
data class QuestionnaireEntry(val id: String, val timestamp: Long, val status: String, val answers: Map<String, Any?>)

/**
 * A questionnaire's screen (docs/TOOLS.md, « Questionnaire »), in two tabs, always
 * there, the first open: « To fill », its label counting the entries waiting, lists them oldest
 * first, with « Ignore all », then « Fill in now » and « With the AI »;
 * « History », newest first, each entry with its title and state, touching one opens it, its
 * answers changed there. An entry's title is the questionnaire's name and the moment it is about,
 * relative, never stored. [openEntryId], an entry asked for elsewhere (a Chart's point): passed
 * when it is to fill, opened as from the history otherwise. [fillNow], a passing on demand opened at
 * once (the tile in icons, nothing waiting).
 */
@Composable
fun QuestionnaireScreen(toolInstanceId: String, onNavigateBack: () -> Unit, onConfigureClick: () -> Unit, openEntryId: String? = null, fillNow: Boolean = false) {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val s = remember { Strings.`for`(tool = "questionnaire", context = context) }
    val scope = rememberWorkScope()

    var config by app.treelune.core.ui.rememberShown<JSONObject?>("page:${toolInstanceId}:config") { null }
    var entries by app.treelune.core.ui.rememberShown<List<QuestionnaireEntry>?>("page:${toolInstanceId}:entries") { null }
    var version by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    // The passing under way: "" on demand, an entry's id when planned; null when none
    var passing by rememberSaveable { mutableStateOf<String?>(if (fillNow) "" else null) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    // The entry asked for, opened once the entries are read and its status known
    var asked by rememberSaveable { mutableStateOf(openEntryId) }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(toolInstanceId, version) {
        val tool = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to toolInstanceId))
        @Suppress("UNCHECKED_CAST")
        config = ((tool.data?.get("tool_instance") as? Map<*, *>)?.get("config") as? Map<String, Any?>)?.let { JsonUtils.toJSONObject(it) }
        if (config == null) { errorMessage = tool.error; return@LaunchedEffect }
        val result = coordinator.processUserAction("tool_data.get", mapOf("tool_instance_id" to toolInstanceId))
        if (!result.isSuccess) { errorMessage = result.error; return@LaunchedEffect }
        entries = (result.data?.get("entries") as? List<*> ?: emptyList<Any>()).filterIsInstance<Map<*, *>>().map { e ->
            QuestionnaireEntry(
                id = e["id"] as String,
                timestamp = (e["timestamp"] as Number).toLong(),
                status = (e["state"] as? Map<*, *>)?.get(QuestionnaireToolType.STATUS) as? String ?: "",
                answers = (e["extra"] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()
            )
        }
    }
    LaunchedEffect(toolInstanceId) {
        DataChangeNotifier.changes.collect { event ->
            when (event) {
                // A passing holds its own answers: the list is read again once it is left
                is DataChangeEvent.ToolDataChanged -> if (event.toolInstanceId == toolInstanceId && passing == null) version++
                is DataChangeEvent.ToolsChanged -> version++
                else -> {}
            }
        }
    }
    errorMessage?.let { message -> LaunchedEffect(message) { UI.Toast(message, Duration.LONG); errorMessage = null } }

    fun write(action: suspend () -> CommandResult, onDone: () -> Unit = {}) {
        scope.launch {
            val result = action()
            if (result.isSuccess) { onDone(); version++ } else errorMessage = result.error ?: s.shared("message_error_simple")
        }
    }

    val loadedConfig = config
    val loaded = entries
    if (loadedConfig == null || loaded == null) return app.treelune.core.ui.components.ToolPageLoading()
    val settings = ToolConfigSettings.read(QuestionnaireToolType, loadedConfig, context)
    val name = settings.string("name")!!
    val questions: List<FieldDefinition> = loadedConfig.optJSONArray("extra_fields")?.toFieldDefinitions() ?: emptyList()
    fun title(entry: QuestionnaireEntry) = "$name · ${FormatUtils.formatRelativeTimePast(entry.timestamp, context)}"

    asked?.let { id ->
        LaunchedEffect(id) {
            val entry = loaded.find { it.id == id }
            if (entry?.status == QuestionnaireToolType.Status.TO_FILL) passing = id else if (entry != null) openId = id
            asked = null
        }
    }

    val current = passing
    if (current != null) {
        val entry = loaded.find { it.id == current }
        // The judge's own dispatcher: one runs its operations one at a time, and the next question
        // would wait for the writes of the answers before it
        val judge = remember { Coordinator(context) }
        val saves = remember(current) {
            PendingAnswers { answers -> coordinator.processUserAction("tool_data.update", mapOf("id" to current, "extra" to answers)) }
        }
        Passing(name, loadedConfig, questions, entry, s, scope,
            onCancel = {
                passing = null
                scope.launch {
                    saves.flush()?.let { errorMessage = it.error ?: s.shared("message_error_simple") }
                    version++
                }
            },
            onError = { errorMessage = it },
            // Judged on the answers held here, planned or on demand: those just given may not be stored yet
            next = { answers, startedAt, after ->
                judge.processUserAction("questionnaire.next", buildMap {
                    put("tool_instance_id", toolInstanceId)
                    after?.let { put("after", it) }
                    put("answers", answers)
                    if (entry != null) put("id", entry.id) else put(app.treelune.core.tools.PlannedTime.KEY, startedAt)
                })
            },
            save = { answers ->
                if (entry != null) {
                    saves.put(answers)
                    scope.launch { saves.flush()?.let { errorMessage = it.error ?: s.shared("message_error_simple") } }
                }
            },
            onFinish = { answers, startedAt ->
                // Every answer stored before the entry is filled; one that cannot be keeps the passing open
                val result = if (entry != null) saves.flush() ?: coordinator.processUserAction("questionnaire.complete", mapOf("tool_instance_id" to toolInstanceId, "id" to entry.id))
                else coordinator.processUserAction("tool_data.create", mapOf(
                    "tool_instance_id" to toolInstanceId,
                    // The moment its conditions were judged at, which the answers are about
                    "timestamp" to startedAt,
                    "data" to emptyMap<String, Any>(),
                    "extra" to answers,
                    // The status alone: the tool type sets the rest (QuestionnaireToolType.START)
                    "state" to mapOf(QuestionnaireToolType.STATUS to QuestionnaireToolType.Status.FILLED)
                ))
                if (result.isSuccess) { passing = null; version++ } else errorMessage = result.error ?: s.shared("message_error_simple")
            }
        )
        return
    }

    val toFill = loaded.filter { it.status == QuestionnaireToolType.Status.TO_FILL }.sortedBy { it.timestamp }
    val history = loaded.filter { it.status != QuestionnaireToolType.Status.TO_FILL }.sortedByDescending { it.timestamp }

    Column(
        modifier = Modifier.fillMaxSize().pageScroll().padding(vertical = UI.Space.L),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        UI.PageHeader(
            title = name,
            subtitle = QuestionnaireToolType.pageSubtitle(context, settings.string("description")),
            icon = settings.string("icon_name"),
            iconColor = app.treelune.core.themes.IconColor.of(settings.string(app.treelune.core.themes.IconColor.KEY)),
            leftButton = ButtonAction.BACK,
            rightButton = ButtonAction.CONFIGURE,
            onLeftClick = { if (openId != null) openId = null else onNavigateBack() },
            onRightClick = onConfigureClick
        )

        val open = openId?.let { id -> loaded.find { it.id == id } }
        if (open != null) {
            EntryView(open, title(open), loadedConfig, questions, s) { answers ->
                write({
                    val saved = coordinator.processUserAction("tool_data.update", mapOf("id" to open.id, "extra" to answers))
                    // An ignored or expired entry answered afterwards is filled: what listens to the
                    // questionnaire's filled entries (a routine, a Task) then starts as for any other
                    val answered = open.status == QuestionnaireToolType.Status.IGNORED || open.status == QuestionnaireToolType.Status.EXPIRED
                    if (saved.isSuccess && answered) coordinator.processUserAction("questionnaire.complete", mapOf("tool_instance_id" to toolInstanceId, "id" to open.id))
                    else saved
                })
            }
            return@Column
        }

        UI.Tabs(
            labels = listOf(
                if (toFill.isEmpty()) s.tool("tab_to_fill_none") else s.tool("tab_to_fill").format(toFill.size),
                s.tool("history")
            ),
            selected = tab,
            onSelect = { tab = it }
        )

        when (tab) {
            0 -> {
                if (toFill.isEmpty()) UI.Text(s.tool("to_fill_empty"), TextType.CAPTION)
                else UI.Button(type = ButtonType.DEFAULT, onClick = {
                    write({ coordinator.processUserAction("questionnaire.ignore_all", mapOf("tool_instance_id" to toolInstanceId)) })
                }) { UI.Text(s.tool("action_ignore_all"), TextType.LABEL) }
                toFill.forEach { entry ->
                    UI.Card(type = CardType.DEFAULT) {
                        Column(modifier = Modifier.padding(UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                            UI.Text(title(entry), TextType.BODY)
                            ButtonRow {
                                UI.Button(type = ButtonType.PRIMARY, onClick = { passing = entry.id }) { UI.Text(s.tool("action_fill"), TextType.LABEL) }
                                UI.Button(type = ButtonType.DEFAULT, onClick = {
                                    write({ coordinator.processUserAction("questionnaire.ignore", mapOf("tool_instance_id" to toolInstanceId, "id" to entry.id)) })
                                }) { UI.Text(s.tool("action_ignore"), TextType.LABEL) }
                            }
                        }
                    }
                }
                ButtonRow {
                    UI.Button(type = ButtonType.PRIMARY, onClick = { passing = "" }) { UI.Text(s.tool("action_fill_now"), TextType.LABEL) }
                }
            }
            else -> {
                if (history.isEmpty()) UI.Text(s.tool("history_empty"), TextType.CAPTION)
                history.forEach { entry ->
                    Row(modifier = Modifier.fillMaxWidth().clickable { openId = entry.id }.padding(vertical = UI.Space.XS), horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                        UI.Text(title(entry), TextType.BODY)
                        UI.Text(s.tool("status_${entry.status}"), TextType.CAPTION)
                    }
                }
            }
        }
    }
}

/**
 * The passing, one question per screen: « Next » hands the answer to be saved, without waiting
 * for it, and asks the judge which
 * question comes next (`questionnaire.next`), the questions whose condition does not hold skipped;
 * a question passed stays without an answer. « Previous » goes back through the questions asked,
 * never to one skipped. A gauge shows how far in the list the passing is. After the last question
 * asked, the answers given are read again before « Finish », which waits for the mandatory questions
 * left without an answer: they are named there, a touch going back to one. Planned, each answer is saved as it is given ([save], null erasing one) and the passing
 * starts at the first question asked without one; on demand, the answers stay here until the end
 * ([onFinish]), judged as of the moment the passing started.
 */
@Composable
private fun Passing(
    name: String,
    config: JSONObject,
    questions: List<FieldDefinition>,
    entry: QuestionnaireEntry?,
    s: StringsContext,
    scope: app.treelune.core.ui.WorkScope,
    onCancel: () -> Unit,
    onError: (String) -> Unit,
    next: suspend (answers: Map<String, Any?>, startedAt: Long, after: String?) -> CommandResult,
    save: (Map<String, Any?>) -> Unit,
    onFinish: suspend (answers: Map<String, Any?>, startedAt: Long) -> Unit
) {
    val context = LocalContext.current
    val startedAt by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    // What was answered or typed; a question's default value joins it once the question is passed
    var answers by rememberSaveable(stateSaver = app.treelune.core.ui.FieldValuesSaver) { mutableStateOf(entry?.answers.orEmpty()) }
    // The question shown, null before the first judgement and once over; those asked before it
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    var before by rememberSaveable { mutableStateOf(listOf<String>()) }
    var over by rememberSaveable { mutableStateOf(false) }
    // Once over, the mandatory questions asked and left without an answer
    var missing by rememberSaveable { mutableStateOf(listOf<String>()) }
    // The first question cannot be told (a broken condition): said in the page, nothing else to show
    var stuck by remember { mutableStateOf<String?>(null) }

    fun given() = answers.filterValues { it != null }

    /** Moves on from the question [after], from the start for null; the question shown stays when the judge fails. */
    suspend fun advance(after: String?) {
        val result = next(given(), startedAt, after)
        if (!result.isSuccess) {
            val message = result.error ?: s.shared("message_error_simple")
            if (after == null) stuck = message else onError(message)
            return
        }
        val following = result.data?.get("next") as? String
        val erased = (result.data?.get("erased") as? List<*>).orEmpty().map { it.toString() }
        if (erased.isNotEmpty()) save(erased.associateWith { null })
        val place = if (following == null) questions.size else questions.indexOfFirst { it.name == following }
        if (after == null) {
            answers = answers - erased.toSet()
            // Resumed: those before it that hold an answer were asked
            before = questions.take(place).map { it.name }.filter { answers[it] != null }
        } else {
            // Those passed over were skipped, what was typed there without being saved dropped too
            answers = answers - questions.subList(questions.indexOfFirst { it.name == after } + 1, place).map { it.name }.toSet()
            before = before + after
        }
        asked = following
        missing = (result.data?.get("missing") as? List<*>).orEmpty().map { it.toString() }
        over = following == null
    }

    fun run(action: suspend () -> Unit) {
        scope.launchAlone { action() }
    }

    LaunchedEffect(Unit) { if (asked == null && !over && questions.isNotEmpty()) advance(null) }

    val question = questions.firstOrNull { it.name == asked }
    val previous: @Composable () -> Unit = {
        if (before.isNotEmpty()) UI.Button(type = ButtonType.SECONDARY, onClick = {
            asked = before.last(); before = before.dropLast(1); over = false
        }) { UI.Text(s.tool("action_previous"), TextType.LABEL) }
    }
    Column(modifier = Modifier.fillMaxSize().pageScroll().padding(vertical = UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.L)) {
        UI.PageHeader(title = name, leftButton = ButtonAction.BACK, onLeftClick = onCancel)
        // What is behind in the list, skipped questions included: full once over
        if (question != null || over) UI.Gauge(if (question == null) 1f else questions.indexOf(question).toFloat() / questions.size)
        val failure = stuck
        when {
            questions.isEmpty() -> UI.Text(s.tool("no_question"), TextType.CAPTION)
            failure != null -> UI.Text(failure, TextType.BODY)
            question != null -> {
                question.description?.let { UI.Text(it, TextType.CAPTION) }
                if (app.treelune.tools.questionnaire.QuestionnaireJudge.required(question)) UI.Text(s.tool("passing_required"), TextType.CAPTION)
                val value = if (question.name in answers) answers[question.name] else question.defaultValue
                key(question.name) { FieldInput(question, value, { answers = answers + (question.name to it) }, context, required = false) }
                ButtonRow {
                    previous()
                    UI.Button(type = ButtonType.PRIMARY, onClick = {
                        run {
                            answers = answers + (question.name to value)
                            save(mapOf(question.name to value))
                            advance(question.name)
                        }
                    }) { UI.Text(s.tool("action_next"), TextType.LABEL) }
                }
            }
            over -> {
                when {
                    before.isEmpty() -> UI.Text(s.tool("passing_nothing_asked"), TextType.BODY)
                    given().isEmpty() -> UI.Text(s.tool("passing_no_answer"), TextType.BODY)
                    else -> CustomFieldsDisplay(QuestionnaireToolType, config, given(), FieldsLayout.EXPANDED, context)
                }
                if (missing.isNotEmpty()) {
                    UI.Text(s.tool("passing_missing"), TextType.SUBTITLE)
                    questions.filter { it.name in missing }.forEach { lacking ->
                        // Back to it as « Previous » would, the questions asked before it alone behind
                        UI.Button(type = ButtonType.DEFAULT, onClick = {
                            asked = lacking.name; before = before.takeWhile { it != lacking.name }; over = false
                        }) { UI.Text(lacking.displayName, TextType.BODY) }
                    }
                }
                ButtonRow {
                    previous()
                    // On demand, a passing that asked nothing leaves nothing to keep
                    if (entry != null || before.isNotEmpty()) UI.Button(type = ButtonType.PRIMARY,
                        state = if (missing.isEmpty()) ComponentState.NORMAL else ComponentState.DISABLED, onClick = { run { onFinish(given(), startedAt) } }) {
                        UI.Text(s.tool("action_finish"), TextType.LABEL)
                    }
                }
            }
            else -> UI.LoadingIndicator()
        }
    }
}

/** An entry read, every answer in full, and changed in place. */
@Composable
private fun EntryView(entry: QuestionnaireEntry, title: String, config: JSONObject, questions: List<FieldDefinition>, s: StringsContext, onSave: (Map<String, Any?>) -> Unit) {
    val context = LocalContext.current
    var editing by rememberSaveable(entry.id) { mutableStateOf(false) }
    var draft by rememberSaveable(entry.id, stateSaver = app.treelune.core.ui.FieldValuesSaver) { mutableStateOf(entry.answers) }
    UI.Text(title, TextType.SUBTITLE)
    UI.Text(s.tool("status_${entry.status}"), TextType.CAPTION)
    if (!editing) {
        // Above the answers: many answers keep it in reach
        UI.Button(type = ButtonType.PRIMARY, onClick = { draft = entry.answers; editing = true }) { UI.Text(s.tool("action_edit"), TextType.LABEL) }
        CustomFieldsDisplay(QuestionnaireToolType, config, entry.answers, FieldsLayout.EXPANDED, context)
    } else {
        CustomFieldsInput(customFieldsMetadata = questions, values = draft, onValuesChange = { draft = it }, context = context)
        app.treelune.core.ui.components.ButtonRow {
            UI.Button(type = ButtonType.PRIMARY, onClick = { onSave(questions.associate { it.name to draft[it.name] }); editing = false }) { UI.Text(s.shared("action_save"), TextType.LABEL) }
            UI.Button(type = ButtonType.SECONDARY, onClick = { editing = false }) { UI.Text(s.shared("action_cancel"), TextType.LABEL) }
        }
    }
}
