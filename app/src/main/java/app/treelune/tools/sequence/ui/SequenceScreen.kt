package app.treelune.tools.sequence.ui

import app.treelune.core.markup.ui.MarkupText
import app.treelune.core.ui.pageScroll
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.CustomFieldsInput
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldInput
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.toFieldDefinitions
import app.treelune.core.files.IMAGE_LARGE_HEIGHT
import app.treelune.core.files.IMAGE_SMALL_HEIGHT
import app.treelune.core.files.ImageThumbnail
import app.treelune.core.files.ImageViewer
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.tools.ToolConfigSettings
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.Size
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.Duration
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.rememberWorkScope
import app.treelune.core.utils.DataChangeEvent
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.DateTimeFormatter
import app.treelune.core.utils.FormatUtils
import app.treelune.core.utils.JsonUtils
import app.treelune.tools.sequence.PlannedStep
import app.treelune.tools.sequence.SequencePlan
import app.treelune.tools.sequence.SequenceLive
import app.treelune.tools.sequence.SequenceRun
import app.treelune.tools.sequence.SequenceService
import app.treelune.tools.sequence.SequenceSteps
import app.treelune.tools.sequence.SequenceToolType
import app.treelune.tools.sequence.SequenceVariants
import app.treelune.tools.sequence.Step
import app.treelune.tools.sequence.StepEnd
import app.treelune.tools.sequence.StepLength
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** An entry as the screen and the tile list it. */
data class SequenceEntry(
    val id: String,
    val timestamp: Long,
    val status: String,
    val duration: Long?,
    val stepsDone: Int?,
    val stepsSkipped: Int?,
    val stepsNotDone: Int?,
    val run: SequenceRun?,
    /** The steps it keeps once over, null for one finished before they were kept */
    val steps: List<SequenceSteps.Kept>? = null,
    /** The values of the user's fields */
    val extra: Map<String, Any?> = emptyMap(),
    /** The background files chosen for it, its own links */
    val background: List<String> = emptyList(),
    /** The background's volume chosen at launch */
    val backgroundVolume: Int? = null,
    /** The program it played, by its id; null for a session of another variant */
    val program: String? = null,
    /** Whether it was planned before it was started: abandoned, it waits again */
    val wasPlanned: Boolean = false
) {
    /** The steps of the session, once it is over: done, skipped and not reached together. */
    val stepsTotal: Int? get() = if (stepsDone != null && stepsSkipped != null && stepsNotDone != null) stepsDone + stepsSkipped + stepsNotDone else null
}

/** The entries of a tool, as tool_data.get gives them. */
internal fun sequenceEntries(result: Map<String, Any?>?): List<SequenceEntry> =
    (result?.get("entries") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map { e ->
        val state = e["state"] as? Map<*, *>
        val data = e["data"] as? Map<*, *>
        fun count(key: String) = (data?.get(key) as? Number)?.toInt()
        SequenceEntry(
            id = e["id"] as String,
            timestamp = (e["timestamp"] as Number).toLong(),
            status = state?.get(SequenceToolType.STATUS) as? String ?: "",
            duration = (data?.get(SequenceToolType.DURATION) as? Number)?.toLong(),
            stepsDone = count(SequenceToolType.STEPS_DONE),
            stepsSkipped = count(SequenceToolType.STEPS_SKIPPED),
            stepsNotDone = count(SequenceToolType.STEPS_NOT_DONE),
            run = (state?.get(SequenceToolType.RUN) as? String)?.takeIf { it.isNotEmpty() && state[SequenceToolType.STATUS] == SequenceToolType.Status.RUNNING }
                ?.let { SequenceRun.fromJson(JSONObject(it)) },
            steps = SequenceSteps.read(data?.get(SequenceToolType.KEPT_STEPS) as? String),
            extra = (e["extra"] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value } ?: emptyMap(),
            background = app.treelune.core.fields.FileField.ids(data?.get(SequenceToolType.BACKGROUND)),
            backgroundVolume = count(SequenceToolType.BACKGROUND_VOLUME),
            program = (data?.get(SequenceToolType.PROGRAM) as? String)?.takeIf { it.isNotEmpty() },
            wasPlanned = state?.get(app.treelune.core.tools.PlannedTime.KEY) != null
        )
    }

/** [entries] with the run [change] made in the entry it changed; a session over is left to the reading of its entry. */
internal fun withRun(entries: List<SequenceEntry>, change: SequenceLive.Change): List<SequenceEntry> {
    val step = change.step as? Step.Running ?: return entries
    return entries.map { if (it.id == change.id) it.copy(run = step.run) else it }
}

/** A clock reading: « 1:05 », « 1:02:03 » past the hour. */
internal fun clockText(ms: Long): String {
    val seconds = (ms + 999) / 1000
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val sec = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** What the current step's clock shows: the timer's time left, the overtime after it, or the stopwatch. */
internal fun stepClock(run: SequenceRun, now: Long): String {
    val remaining = run.remaining(now)
    return when {
        run.elapsed(now) < 0 -> clockText(-run.elapsed(now))
        remaining == null -> clockText(run.elapsed(now))
        remaining >= 0 -> clockText(remaining)
        else -> "+" + clockText(-remaining)
    }
}

/** The rounds of the blocks around a step: « Intervals 2 / 8 ». */
internal fun roundsText(step: PlannedStep): String = SequenceSteps.roundsOf(step).orEmpty()

/**
 * A session's screen (docs/TOOLS.md, « Session (Sequence) »).
 *
 * Without a session running: « Start » (saying since when a planned one waited), the planned
 * sessions with « Done », « Ignore » and « Ignore all », the run read one line per step, the
 * blocks indented, or the timer's length, then the history. « Start » and « Done » first ask what
 * the variant asks (LaunchDialog). During a session: the step large, its round, its clock, its
 * instruction, the next step small, the gestures. A session recorded as running that no service
 * runs was stopped with the app: resume or stop. A session over waits for « Finish the session »,
 * under the user's fields.
 */
@Composable
fun SequenceScreen(toolInstanceId: String, onNavigateBack: () -> Unit, onConfigureClick: () -> Unit, openAt: app.treelune.core.tools.OpenAt? = null) {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val s = remember { Strings.`for`(tool = "sequence", context = context) }
    val scope = rememberWorkScope()

    var config by app.treelune.core.ui.rememberShown<JSONObject?>("page:${toolInstanceId}:config") { null }
    var entries by app.treelune.core.ui.rememberShown<List<SequenceEntry>?>("page:${toolInstanceId}:entries") { null }
    var version by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val live by SequenceLive.running.collectAsState()
    // A session of the history opened, to read and correct: one the screen was opened on, first
    var openId by rememberSaveable { mutableStateOf((openAt as? app.treelune.core.tools.OpenAt.Entry)?.id) }
    // A row of what it plays the screen was opened on (SequencePlayable), its launch window opened on it once
    var openRow by rememberSaveable { mutableStateOf((openAt as? app.treelune.core.tools.OpenAt.Row)?.takeIf { it.view == app.treelune.tools.sequence.SequencePlayable.NAME }?.row) }

    LaunchedEffect(toolInstanceId, version) {
        val tool = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to toolInstanceId))
        @Suppress("UNCHECKED_CAST")
        config = ((tool.data?.get("tool_instance") as? Map<*, *>)?.get("config") as? Map<String, Any?>)?.let { JsonUtils.toJSONObject(it) }
        if (config == null) { errorMessage = tool.error; return@LaunchedEffect }
        // The whole history, read off the screen's thread, which draws the session running meanwhile
        val (result, read) = withContext(Dispatchers.Default) {
            coordinator.processUserAction("tool_data.get", mapOf("tool_instance_id" to toolInstanceId)).let { it to sequenceEntries(it.data) }
        }
        if (!result.isSuccess) { errorMessage = result.error; return@LaunchedEffect }
        entries = read
    }
    // The session running, shown as each gesture and each step passed leaves it: the reading above,
    // of the whole history, comes after
    LaunchedEffect(toolInstanceId) {
        SequenceLive.changes.collect { change -> entries = entries?.let { withRun(it, change) } }
    }
    LaunchedEffect(toolInstanceId) {
        DataChangeNotifier.changes.collect { event ->
            when (event) {
                is DataChangeEvent.ToolDataChanged -> if (event.toolInstanceId == toolInstanceId) version++
                is DataChangeEvent.ToolsChanged -> version++
                else -> {}
            }
        }
    }
    errorMessage?.let { message -> LaunchedEffect(message) { UI.Toast(message, Duration.LONG); errorMessage = null } }

    fun call(operation: String, params: Map<String, Any?> = emptyMap(), onDone: () -> Unit = {}) {
        scope.launch {
            val result = coordinator.processUserAction("sequence.$operation", mapOf("tool_instance_id" to toolInstanceId) + params)
            if (result.isSuccess) { onDone(); version++ } else errorMessage = result.error ?: s.shared("message_error_simple")
        }
    }

    // A session deleted from the history: its screen reads again by the change the deletion tells (DataChangeNotifier)
    fun delete(id: String) {
        scope.launch {
            val result = coordinator.processUserAction("tool_data.delete", mapOf("id" to id))
            if (!result.isSuccess) errorMessage = result.error ?: s.shared("message_error_simple")
        }
    }

    val loadedConfig = config
    val loaded = entries
    if (loadedConfig == null || loaded == null) return app.treelune.core.ui.components.ToolPageLoading()
    val settings = ToolConfigSettings.read(SequenceToolType, loadedConfig, context)
    val name = settings.string("name")!!
    val running = loaded.firstOrNull { it.run != null }
    val toFinish = loaded.firstOrNull { it.status == SequenceToolType.Status.TO_FINISH }
    val fields = loadedConfig.optJSONArray("extra_fields")?.toFieldDefinitions() ?: emptyList()

    Column(
        modifier = Modifier.fillMaxSize().pageScroll().padding(vertical = UI.Space.L),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        UI.PageHeader(
            title = name,
            subtitle = SequenceToolType.pageSubtitle(context, settings.string("description")),
            icon = settings.string("icon_name"),
            iconColor = app.treelune.core.themes.IconColor.of(settings.string(app.treelune.core.themes.IconColor.KEY)),
            leftButton = ButtonAction.BACK,
            rightButton = ButtonAction.CONFIGURE,
            onLeftClick = { if (openId != null) openId = null else onNavigateBack() },
            onRightClick = onConfigureClick
        )
        val open = openId?.let { id -> loaded.find { it.id == id && it.stepsTotal != null } }
        when {
            // The fields its program asks, and any holding a value already (SequenceVariants.ASKED_FIELDS)
            open != null -> SessionView(open, app.treelune.tools.sequence.SequenceVariants.shownFields(loadedConfig, open.program, fields, open.extra), s) { params -> call(SequenceService.CORRECT, mapOf("id" to open.id) + params) { openId = null } }
            running != null && live == running.id -> Running(running, running.run!!, s, onSeek = { to -> call(SequenceService.SEEK, mapOf("id" to running.id, "position" to to)) }) { op -> call(op, mapOf("id" to running.id)) }
            running != null -> Interrupted(s,
                onResume = { call(SequenceService.RESUME_INTERRUPTED, mapOf("id" to running.id)) },
                onStop = { call(SequenceService.STOP, mapOf("id" to running.id)) })
            toFinish != null -> Closing(toFinish, app.treelune.tools.sequence.SequenceVariants.shownFields(loadedConfig, toFinish.program, fields, toFinish.extra), s,
                onAbandon = { call(SequenceService.ABANDON, mapOf("id" to toFinish.id)) }) { extra -> call(SequenceService.FINISH, mapOf("id" to toFinish.id, "extra" to extra)) }
            else -> Idle(loadedConfig, loaded, s, ::call, onOpen = { openId = it }, onDelete = ::delete, openRow = openRow, onRowOpened = { openRow = null })
        }
    }
}

/** A session running: its step large, the next small, the gestures; the screen kept on while shown. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Running(entry: SequenceEntry, run: SequenceRun, s: StringsContext, onSeek: (Long) -> Unit, gesture: (String) -> Unit) {
    val id = entry.id
    val view = LocalView.current
    // Its controls are what the screen is for while it runs: the chat's button stays away
    app.treelune.core.ui.HideChatButton()
    DisposableEffect(id) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(id) {
        while (true) { now = System.currentTimeMillis(); delay(TICK) }
    }
    val step = run.current
    val leadIn = run.elapsed(now) < 0
    val video = step.media?.takeIf { it.isVideo }
    val withBackground = entry.background.isNotEmpty()
    // The video over the whole screen, from step to step as long as each has one
    var full by rememberSaveable(id) { mutableStateOf(false) }
    // Whether the video is wider than tall, known once it is read: it then opens on its side
    var wide by rememberSaveable(id) { mutableStateOf(false) }
    LaunchedEffect(video == null) { if (video == null) full = false }

    // A session of one step has no course to place it in
    if (run.steps.size > 1) UI.Text(s.tool("running_position").format(run.position + 1, run.steps.size), TextType.CAPTION)
    UI.Card(type = CardType.DEFAULT) {
        Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            if (leadIn) UI.Text(s.tool("running_get_ready"), TextType.CAPTION)
            UI.Text(step.name, TextType.TITLE)
            if (step.rounds.isNotEmpty()) UI.Text(roundsText(step), TextType.SUBTITLE)
            UI.Text(stepClock(run, now), TextType.TITLE)
            if (run.isPaused) UI.Text(s.tool("running_paused"), TextType.WARNING)
            else if (run.held) UI.Text(s.tool("running_held"), TextType.CAPTION)
            step.instruction?.let { MarkupText(it, icons = false, selectable = false) }
            // Where its files were read from, or that what it followed is gone
            step.source?.let { UI.Text(it, TextType.CAPTION) }
            if (video != null) {
                // One player at a time: the page's gives way to the whole screen's
                val height = Modifier.fillMaxWidth().height(IMAGE_LARGE_HEIGHT)
                if (full) Box(height) else StepVideo(video, run, now, withBackground, height, onWide = { wide = it })
                UI.ActionButton(action = ButtonAction.FULL_SCREEN, display = ButtonDisplay.ICON, size = Size.S) { full = true }
            } else if (step.media != null) UI.Icon("audio-lines", contentDescription = s.tool("field_step_media"))
            StepSeek(run, now, s, onSeek)
            if (step.images.isNotEmpty()) StepImages(step.images)
        }
    }
    if (full && video != null) FullStepVideo(video, run, now, withBackground, wide, s, onSeek, gesture) { full = false }
    run.next?.let { UI.Text(s.tool("running_next").format(app.treelune.tools.sequence.SequenceSteps.lineOf(it)), TextType.CAPTION) }
    if (entry.background.isNotEmpty()) BackgroundVolume(entry, s)

    UI.Button(type = ButtonType.PRIMARY, onClick = { gesture(SequenceService.DONE) }) { UI.Text(s.tool("action_done"), TextType.LABEL) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        if (run.isPaused) UI.Button(type = ButtonType.SECONDARY, onClick = { gesture(SequenceService.RESUME) }) { UI.Text(s.tool("action_resume"), TextType.LABEL) }
        else UI.Button(type = ButtonType.SECONDARY, onClick = { gesture(SequenceService.PAUSE) }) { UI.Text(s.tool("action_pause"), TextType.LABEL) }
        // Skipping the only step is stopping
        if (run.steps.size > 1) UI.Button(type = ButtonType.DEFAULT, onClick = { gesture(SequenceService.SKIP) }) { UI.Text(s.tool("action_skip"), TextType.LABEL) }
        if (run.position > 0) UI.Button(type = ButtonType.DEFAULT, onClick = { gesture(SequenceService.BACK) }) { UI.Text(s.tool("action_back"), TextType.LABEL) }
        UI.Button(type = ButtonType.DEFAULT, onClick = { gesture(SequenceService.RESTART) }) { UI.Text(s.tool("action_restart"), TextType.LABEL) }
        if (app.treelune.tools.sequence.SequenceGestures.canExtend(step)) UI.Button(type = ButtonType.DEFAULT, onClick = { gesture(SequenceService.EXTEND) }) { UI.Text(s.tool("action_extend"), TextType.LABEL) }
    }
    UI.ActionButton(action = ButtonAction.STOP, requireConfirmation = true, confirmMessage = s.tool("confirm_stop")) { gesture(SequenceService.STOP) }
}

/**
 * A session over that waits for « Finish the session »: its length and its steps, the user's
 * fields to fill, and two buttons: the one that sets it done or stopped as its steps say, and,
 * confirmed, the one that abandons it, as if it had never been started.
 */
@Composable
private fun Closing(entry: SequenceEntry, fields: List<FieldDefinition>, s: StringsContext, onAbandon: () -> Unit, onFinish: (Map<String, Any?>) -> Unit) {
    val context = LocalContext.current
    var values by rememberSaveable(entry.id, stateSaver = app.treelune.core.ui.FieldValuesSaver) { mutableStateOf(entry.extra) }
    UI.Text(s.tool("closing_title"), TextType.SUBTITLE)
    UI.Text(listOfNotNull(
        entry.duration?.let { clockText(it) },
        stepsText(entry, s)
    ).joinToString(" · "), TextType.BODY)
    // Its fields filled for the first time: their default values proposed where they are empty
    if (fields.isNotEmpty()) CustomFieldsInput(customFieldsMetadata = fields, values = values, onValuesChange = { values = it }, context = context, newEntry = true)
    var abandoning by rememberSaveable(entry.id) { mutableStateOf(false) }
    app.treelune.core.ui.components.ButtonRow {
        UI.Button(type = ButtonType.PRIMARY, onClick = { onFinish(fields.associate { it.name to values[it.name] }) }) { UI.Text(s.tool("action_finish"), TextType.LABEL) }
        UI.Button(type = ButtonType.DANGER, onClick = { abandoning = true }) { UI.Text(s.tool("action_abandon"), TextType.LABEL) }
    }
    // It goes with this view, once the session is abandoned
    if (abandoning) UI.ConfirmDialog(
        title = s.tool("abandon_title"),
        message = s.tool(if (entry.wasPlanned) "abandon_planned" else "abandon_deleted"),
        confirmText = s.tool("action_abandon"),
        onConfirm = onAbandon,
        onDismiss = { abandoning = false }
    )
}

/** Whether [step] has more to show than its line: an instruction, images, a sound or a video. */
internal fun hasDetail(step: PlannedStep): Boolean = step.instruction != null || step.images.isNotEmpty() || step.terms?.media != null

/**
 * What [step] holds beyond its line, before the session plays it: its instruction, its sound or
 * video (said, played only in the session), its images as the session shows them.
 */
@Composable
internal fun StepDetail(step: PlannedStep, s: StringsContext) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = UI.Space.XS), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        step.instruction?.let { MarkupText(it, icons = false, selectable = false) }
        if (step.terms?.media != null) Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
            UI.Icon("audio-lines")
            UI.Text(s.tool("field_step_media"), TextType.CAPTION)
        }
        if (step.images.isNotEmpty()) StepImages(step.images)
    }
}

/**
 * A step's images during the session: the first large, the others small under it; a touched one
 * opens whole, the others a swipe away.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StepImages(ids: List<String>) {
    var open by rememberSaveable(ids) { mutableStateOf<Int?>(null) }
    ImageThumbnail(ids.first(), Modifier.fillMaxWidth(), height = IMAGE_LARGE_HEIGHT, onClick = { open = 0 })
    if (ids.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        ids.drop(1).forEachIndexed { i, id -> ImageThumbnail(id, height = IMAGE_SMALL_HEIGHT, onClick = { open = i + 1 }) }
    }
    open?.let { start -> ImageViewer(ids, start) { open = null } }
}

/** A session the app stopped mid-way: resumed, its step starting again, or stopped. */
@Composable
private fun Interrupted(s: StringsContext, onResume: () -> Unit, onStop: () -> Unit) {
    UI.Text(s.tool("interrupted"), TextType.BODY)
    app.treelune.core.ui.components.ButtonRow {
        UI.Button(type = ButtonType.PRIMARY, onClick = onResume) { UI.Text(s.tool("action_resume_interrupted"), TextType.LABEL) }
        UI.Button(type = ButtonType.SECONDARY, onClick = onStop) { UI.Text(s.tool("action_stop"), TextType.LABEL) }
    }
}

/**
 * No session running: start one, the planned ones (done without the app, or ignored), the run,
 * the history, a session of which opens to be corrected and is deleted from its line, one ignored
 * or expired, which does not open, included.
 */
@Composable
private fun Idle(config: JSONObject, entries: List<SequenceEntry>, s: StringsContext, call: (String, Map<String, Any?>, () -> Unit) -> Unit, onOpen: (String) -> Unit, onDelete: (String) -> Unit,
                 openRow: String? = null, onRowOpened: () -> Unit = {}) {
    val context = LocalContext.current
    val planned = entries.filter { it.status == SequenceToolType.Status.PLANNED }.sortedByDescending { it.timestamp }
    val history = entries.filter { it.status != SequenceToolType.Status.PLANNED && it.status != SequenceToolType.Status.TO_FINISH }.sortedByDescending { it.timestamp }

    val variant = SequenceVariants.of(config)
    // What the question opened for: starting, or a planned session done, by its id
    var asking by rememberSaveable { mutableStateOf<String?>(null) }
    fun launch(operation: String, params: Map<String, Any?>) {
        // A session done without the app played no background: only starting one offers it
        val asks = if (operation == SequenceService.START) SequenceVariants.asksAtLaunch(config) else variant != SequenceVariants.STEPS
        if (!asks) call(operation, params) {} else asking = params["id"] as? String ?: SequenceService.START
    }
    // Opened on a row of what it plays: its launch window, on that program or that entry; a session of
    // steps, which asks nothing, never starts from a navigation and shows its page
    var startAt by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(openRow) {
        if (openRow == null) return@LaunchedEffect
        if (SequenceVariants.asksAtLaunch(config) && variant != SequenceVariants.STEPS) { startAt = openRow; asking = SequenceService.START }
        onRowOpened()
    }
    asking?.let { forWhat ->
        LaunchDialog(config, history, s, withBackground = forWhat == SequenceService.START, opened = startAt.takeIf { forWhat == SequenceService.START }, onAnswer = { answer ->
            val close = { startAt = null; asking = null }
            if (forWhat == SequenceService.START) call(SequenceService.START, answer, close) else call(SequenceService.COMPLETE, answer + ("id" to forWhat), close)
        }, onCancel = { asking = null; startAt = null })
    }

    planned.firstOrNull()?.let { UI.Text(s.tool("planned_waiting").format(FormatUtils.formatRelativeTimePast(it.timestamp, context)), TextType.CAPTION) }
    UI.Button(type = ButtonType.PRIMARY, onClick = { launch(SequenceService.START, emptyMap()) }) { UI.Text(s.tool("action_start"), TextType.LABEL) }

    if (planned.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            UI.Text(s.tool("planned_count").format(planned.size), TextType.SUBTITLE)
            UI.Button(type = ButtonType.DEFAULT, onClick = { call(SequenceService.IGNORE_ALL, emptyMap()) {} }) { UI.Text(s.tool("action_ignore_all"), TextType.LABEL) }
        }
        planned.forEach { entry ->
            // The date across the width, its buttons under it
            UI.Text(DateTimeFormatter.formatForDisplay(entry.timestamp, context), TextType.BODY)
            app.treelune.core.ui.components.ButtonRow {
                UI.Button(type = ButtonType.SECONDARY, onClick = { launch(SequenceService.COMPLETE, mapOf("id" to entry.id)) }) { UI.Text(s.tool("action_mark_done"), TextType.LABEL) }
                UI.Button(type = ButtonType.DEFAULT, onClick = { call(SequenceService.IGNORE, mapOf("id" to entry.id)) {} }) { UI.Text(s.tool("action_ignore"), TextType.LABEL) }
            }
        }
    }

    when (variant) {
        SequenceVariants.STEPS -> {
            UI.Text(s.tool("field_steps"), TextType.SUBTITLE)
            StepLines(config.optJSONArray(SequencePlan.STEPS), depth = 0, s)
        }
        SequenceVariants.PROGRAMS -> {
            UI.Text(s.tool("field_programs"), TextType.SUBTITLE)
            SequenceVariants.programs(config).forEach { UI.Text(it.optString(SequenceVariants.PROGRAM_NAME), TextType.BODY) }
        }
        SequenceVariants.TIMER -> UI.Text(s.tool("timer_proposed").format(clockText(config.optLong(SequenceVariants.TIMER_DURATION, SequenceVariants.DEFAULT_TIMER))), TextType.CAPTION)
    }

    UI.Text(s.tool("history"), TextType.SUBTITLE)
    if (history.isEmpty()) UI.Text(s.tool("history_empty"), TextType.CAPTION)
    history.forEach { entry ->
        val opens = entry.stepsTotal != null
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f).then(if (opens) Modifier.clickable { onOpen(entry.id) } else Modifier).padding(vertical = UI.Space.XS)) {
                UI.Text(historyLine(entry, config, s, context), TextType.BODY)
            }
            UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S, requireConfirmation = true, onClick = { onDelete(entry.id) })
        }
    }
}

/** How far a session went, « 3 of 5 steps »; nothing for one of a single step, whose state says it. */
internal fun stepsText(entry: SequenceEntry, s: StringsContext): String? =
    if (entry.stepsDone != null && entry.stepsTotal != null && entry.stepsTotal!! > 1) s.tool("steps_of").format(entry.stepsDone, entry.stepsTotal) else null

/** One history line: when, its state, how long, how far. */
/**
 * A session over, on one line: when, its program by its name in [config] (none once the program
 * is gone, its steps keeping theirs), how it ended, how long, its steps.
 */
internal fun historyLine(entry: SequenceEntry, config: JSONObject, s: StringsContext, context: Context): String = listOfNotNull(
    DateTimeFormatter.formatForDisplay(entry.timestamp, context),
    entry.program?.let { SequenceVariants.program(config, it)?.optString(SequenceVariants.PROGRAM_NAME) },
    s.tool("status_${entry.status}"),
    entry.duration?.let { clockText(it) },
    stepsText(entry, s)
).joinToString(" · ")

/**
 * The run as the config writes it: one line per step, its end, its first image small at its end;
 * a block « × N », its steps indented. A step with something more to show unfolds under its line
 * when touched, folds back at the next touch, several open at once (StepDetail).
 */
@Composable
private fun StepLines(elements: JSONArray?, depth: Int, s: StringsContext) {
    if (elements == null) return
    for (i in 0 until elements.length()) {
        val element = elements.getJSONObject(i)
        val indent = Modifier.padding(start = UI.Space.L * depth)
        val isBlock = depth < SequencePlan.MAX_DEPTH && element.optString(SequencePlan.KIND) == SequencePlan.KIND_BLOCK
        if (isBlock) {
            Box(modifier = indent) { UI.Text("${element.optString(SequencePlan.NAME)} × ${element.optInt(SequencePlan.REPEAT, 1)}", TextType.STRONG) }
            StepLines(element.optJSONArray(SequencePlan.STEPS), depth + 1, s)
        } else {
            val length = runCatching { StepLength.of(element.optString(SequencePlan.LENGTH)) }.getOrNull()
            val byHand = !element.optBoolean(SequencePlan.AUTO_NEXT, false)
            val how = when (length) {
                StepLength.NONE -> s.tool("end_manual")
                StepLength.FIXED -> clockText(element.optLong(SequencePlan.DURATION)) + if (byHand) " · " + s.tool("end_then_manual_short") else ""
                StepLength.MEDIA -> s.tool("length_media") + if (byHand) " · " + s.tool("end_then_manual_short") else ""
                null -> ""
            }
            val step = remember(element.toString()) { SequencePlan.stepOf(element) }
            var open by rememberSaveable(depth, i, element.toString()) { mutableStateOf(false) }
            val unfolds = hasDetail(step)
            Row(modifier = indent.fillMaxWidth().then(if (unfolds) Modifier.clickable { open = !open } else Modifier),
                horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) { UI.Text(listOf(element.optString(SequencePlan.NAME), how).filter { it.isNotEmpty() }.joinToString(" · "), TextType.BODY) }
                // Its first image at the end of its line while folded; unfolded, all of them under it
                if (!open) step.images.firstOrNull()?.let { ImageThumbnail(it, height = IMAGE_SMALL_HEIGHT) }
                if (unfolds) UI.Icon(if (open) "chevron-up" else "chevron-down")
            }
            if (open) Box(modifier = indent.fillMaxWidth()) { StepDetail(step, s) }
        }
    }
}

/**
 * A session over, read and corrected: its time, its length, and its steps, each with its state
 * for one that keeps them, their counts for one that does not; its state following them as the
 * service sets it (SequenceSteps, SequenceCorrection); then the user's fields.
 */
@Composable
private fun SessionView(entry: SequenceEntry, fields: List<FieldDefinition>, s: StringsContext, onSave: (Map<String, Any?>) -> Unit) {
    val context = LocalContext.current
    var at by rememberSaveable(entry.id) { mutableStateOf<Any?>(entry.timestamp) }
    var duration by rememberSaveable(entry.id) { mutableStateOf<Any?>(entry.duration) }
    var values by rememberSaveable(entry.id, stateSaver = app.treelune.core.ui.FieldValuesSaver) { mutableStateOf(entry.extra) }
    val userFields: @Composable () -> Unit = {
        if (fields.isNotEmpty()) CustomFieldsInput(customFieldsMetadata = fields, values = values, onValuesChange = { values = it }, context = context)
    }
    val extra = { mapOf("extra" to fields.associate { it.name to values[it.name] }) }
    if (entry.background.isNotEmpty()) {
        UI.Text(s.tool("field_background"), TextType.LABEL)
        app.treelune.core.fields.FieldValue(backgroundFilesField(s), entry.background, context)
    }
    entry.steps?.let { kept ->
        KeptStepsView(kept, at, { at = it }, duration, { duration = it }, s, entry.id, userFields) { onSave(it + extra()) }
        return
    }
    var done by rememberSaveable(entry.id) { mutableStateOf<Any?>(entry.stepsDone) }
    var skipped by rememberSaveable(entry.id) { mutableStateOf<Any?>(entry.stepsSkipped) }
    var notDone by rememberSaveable(entry.id) { mutableStateOf<Any?>(entry.stepsNotDone) }
    val count = mapOf("min" to 0, "decimals" to 0)
    fun field(name: String, type: FieldType, config: Map<String, Any>? = null) = FieldDefinition(name, s.tool("field_$name"), null, type, false, config)
    val notReached = (notDone as? Number)?.toInt() ?: 0
    UI.Text(s.tool("status_${if (notReached == 0) SequenceToolType.Status.DONE else SequenceToolType.Status.STOPPED}"), TextType.SUBTITLE)
    FieldInput(field("when", FieldType.DATETIME), at, { at = it }, context, required = true)
    FieldInput(field(SequenceToolType.DURATION, FieldType.DURATION, SequenceToolType.SESSION_UNITS), duration, { duration = it }, context)
    FieldInput(field(SequenceToolType.STEPS_DONE, FieldType.NUMERIC, count), done, { done = it }, context, required = true)
    FieldInput(field(SequenceToolType.STEPS_SKIPPED, FieldType.NUMERIC, count), skipped, { skipped = it }, context, required = true)
    FieldInput(field(SequenceToolType.STEPS_NOT_DONE, FieldType.NUMERIC, count), notDone, { notDone = it }, context, required = true)
    UI.Text(s.tool("correct_total").format(entry.stepsTotal ?: 0), TextType.CAPTION)
    userFields()
    UI.Button(type = ButtonType.PRIMARY, onClick = {
        onSave(mapOf(
            "timestamp" to at,
            SequenceToolType.DURATION to duration,
            SequenceToolType.STEPS_DONE to done,
            SequenceToolType.STEPS_SKIPPED to skipped,
            SequenceToolType.STEPS_NOT_DONE to notDone
        ) + extra())
    }) { UI.Text(s.shared("action_save"), TextType.LABEL) }
}

/**
 * A session that keeps its steps, corrected step by step: each step's name and time, and its
 * state to choose; the counts follow from them; then [userFields].
 */
@Composable
private fun KeptStepsView(
    kept: List<SequenceSteps.Kept>,
    at: Any?, onAt: (Any?) -> Unit,
    duration: Any?, onDuration: (Any?) -> Unit,
    s: StringsContext, id: String,
    userFields: @Composable () -> Unit,
    onSave: (Map<String, Any?>) -> Unit
) {
    val context = LocalContext.current
    // The states, one a step, joined to be kept across a recreation
    var statuses by rememberSaveable(id) { mutableStateOf(kept.joinToString(",") { it.status }) }
    val chosen = statuses.split(",")
    fun field(name: String, type: FieldType, config: Map<String, Any>? = null) = FieldDefinition(name, s.tool("field_$name"), null, type, false, config)
    val state = FieldDefinition("status", s.tool("field_step_status"), null, FieldType.CHOICE, false,
        mapOf("options" to app.treelune.core.fields.ChoiceSettings.storedOptions(SequenceSteps.STATUSES, SequenceSteps.STATUSES.associateWith { s.tool("step_status_$it") })))
    val counts = SequenceSteps.counts(kept.mapIndexed { i, step -> step.copy(status = chosen.getOrElse(i) { step.status }) })
    UI.Text(s.tool("status_${counts.status}"), TextType.SUBTITLE)
    FieldInput(field("when", FieldType.DATETIME), at, onAt, context, required = true)
    FieldInput(field(SequenceToolType.DURATION, FieldType.DURATION, SequenceToolType.SESSION_UNITS), duration, onDuration, context)
    // One line a step: its name, its round, its time beside the one planned, as the label of its state
    kept.forEachIndexed { i, step ->
        val time = step.time?.let { done -> step.planned?.let { s.tool("kept_time_of").format(clockText(done), clockText(it)) } ?: clockText(done) }
        FieldInput(state.copy(name = "status_$i", displayName = listOfNotNull(step.name, step.rounds, step.source, time).joinToString(" · ")),
            chosen.getOrElse(i) { step.status }, { value ->
                val status = value as? String ?: return@FieldInput
                statuses = chosen.mapIndexed { j, current -> if (j == i) status else current }.joinToString(",")
            }, context)
    }
    userFields()
    UI.Button(type = ButtonType.PRIMARY, onClick = {
        onSave(mapOf("timestamp" to at, SequenceToolType.DURATION to duration, SequenceToolType.STEP_STATUSES to chosen))
    }) { UI.Text(s.shared("action_save"), TextType.LABEL) }
}

/** How often the clock on screen is redrawn. */
private const val TICK = 250L
