package app.treelune.tools.path.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.drawing.diagram.DiagramBox
import app.treelune.core.fields.CustomFieldsInput
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FieldValue
import app.treelune.core.fields.ReferenceButtons
import app.treelune.core.readouts.ReadoutComputed
import app.treelune.core.strings.Strings
import app.treelune.core.themes.TagColor
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.ComponentState
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.Duration
import app.treelune.core.ui.FieldValuesSaver
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.ButtonRow
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.DateUtils
import app.treelune.tools.path.Kind
import app.treelune.tools.path.Move
import app.treelune.tools.path.PathRead
import app.treelune.tools.path.PathReplay
import app.treelune.tools.path.PathRows
import app.treelune.tools.path.PathService
import app.treelune.tools.path.RunStatus
import app.treelune.tools.path.Stage
import app.treelune.tools.path.StateRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** What a stage's window shows: the stage read with its Path and its replay now, or why it cannot be. */
private sealed interface WindowShown {
    /**
     * @property refusals Why each manual state of its kind may not be noted now (its `note_if`), by key; absent when it may
     */
    data class Found(val path: PathRead, val stage: Stage, val kind: Kind, val outcome: PathReplay.Outcome, val status: RunStatus, val refusals: Map<String, String>,
                     val readout: ReadoutComputed?) : WindowShown
    data object Gone : WindowShown
    data class Problem(val message: String) : WindowShown
}

private suspend fun window(context: android.content.Context, toolId: String, stageId: String): WindowShown = try { app.treelune.core.reading.ReadingScope.around {
    val path = PathRead.of(context, toolId)
    val stage = path?.stage(stageId)
    val kind = stage?.let { path.kindOf(it) }
    when {
        path == null || stage == null -> WindowShown.Gone
        kind == null -> WindowShown.Problem(Strings.`for`(tool = PathRows.TOOLTYPE, context = context).tool("path_problem_kind").format(stage.kind))
        else -> {
            val now = System.currentTimeMillis()
            val status = path.stage(stage.run)?.status() ?: RunStatus.DONE
            val open = status == RunStatus.RUNNING || status == RunStatus.AWAITING
            val service = PathService(context)
            val refusals = if (!open) emptyMap() else kind.states.filter { it.manual }.mapNotNull { state -> service.refuseNote(path, stage, state, now)?.let { state.key to it } }.toMap()
            val outcome = path.replay(now)
            WindowShown.Found(path, stage, kind, outcome, status, refusals, path.readouts(listOf(stage), outcome, now)[stage.id])
        }
    }
} } catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: IllegalStateException) {
    WindowShown.Problem(e.message ?: "")
}

/**
 * A stage's window (docs/TOOLS.md, « Path », E), opened by a touch on its box: its
 * name, its plan's fields and those already filled, read, a reference by a button opening what it designates; its states; « Fill in », which turns its
 * fields to fill into inputs; « Details », its history and its links, both ways, each opening the
 * other stage's window; « Unfold » or « Fold » for a stage that holds others, for the visit.
 * Nothing of the plan is written here.
 *
 * @param onOpen Opens another stage's window in its place
 * @param folded Whether the stage is drawn folded now; null for one that holds nothing
 * @param onFold Unfolds it, or folds it, for the time the page stays
 */
@Composable
internal fun StageDialog(toolInstanceId: String, stageId: String, onOpen: (String) -> Unit, onClose: () -> Unit,
                         folded: Boolean? = null, onFold: () -> Unit = {}) = key(stageId) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = PathRows.TOOLTYPE, context = context) }
    val writer = rememberPathWriter(toolInstanceId)
    var shown by remember { mutableStateOf<WindowShown?>(null) }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(version) { shown = window(context, toolInstanceId, stageId) }
    LaunchedEffect(Unit) { DataChangeNotifier.changes.collect { event -> if (event.mayChangeReadings()) version++ } }
    // The fields to fill while they are written; null while they are read
    var filling by rememberSaveable { mutableStateOf(false) }
    var filled by rememberSaveable(stateSaver = FieldValuesSaver) { mutableStateOf(emptyMap()) }
    var details by rememberSaveable { mutableStateOf(false) }
    if (shown == WindowShown.Gone) LaunchedEffect(Unit) { onClose() }

    val found = shown as? WindowShown.Found
    UI.Dialog(
        type = if (filling) DialogType.EDIT else DialogType.INFO,
        onCancel = { if (filling) filling = false else onClose() },
        onConfirm = {
            if (!filling) onClose()
            // A field emptied is removed, as update_stage merges
            else writer.write("update_stage", mapOf("stage" to stageId, "fields" to found?.kind?.fillFields.orEmpty().associate { it.name to filled[it.name] })) { filling = false; version++ }
        }
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            when (val current = shown) {
                null -> UI.LoadingIndicator()
                WindowShown.Gone -> Unit
                is WindowShown.Problem -> UI.Text(current.message, TextType.ERROR)
                is WindowShown.Found -> {
                    val stage = current.stage
                    val kind = current.kind
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                        (stage.icon ?: kind.icon)?.let { UI.Icon(it) }
                        Column(Modifier.weight(1f)) {
                            UI.Text(stage.name, TextType.SUBTITLE)
                            // Its kind named from two kinds of stage on, and the whole's
                            val grammar = current.path.grammarOf(stage.run)
                            if (stage.isRoot || grammar.kinds.count { it.key != grammar.rootKind } >= 2) UI.Text(kind.name, TextType.CAPTION)
                        }
                    }
                    // Its kind's readout, in its state's colour: never a colour of its own
                    current.readout?.let { readout ->
                        val color = state(current.path, current.outcome, stage)?.paint?.color?.let { name -> TagColor.entries.firstOrNull { it.name == name } }
                        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                            if (readout.core.isNotBlank()) UI.Text(readout.core, TextType.BODY)
                            readout.gauge?.let { UI.Gauge(it.toFloat(), color) }
                            (readout.failures.map { it["message"].toString() } + listOfNotNull(readout.gaugeFailure)).forEach { UI.Text(it, TextType.CAPTION) }
                        }
                    }

                    @Composable
                    fun Read(fields: List<FieldDefinition>) = fields.filter { stage.fields[it.name] != null }.forEach { field ->
                        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                            UI.Text(field.displayName, TextType.CAPTION)
                            // What it designates opens over the Path; the window stays, for the state to note on coming back
                            if (field.type == FieldType.REFERENCE) ReferenceButtons(stage.fields[field.name], context)
                            else FieldValue(field, stage.fields[field.name], context)
                        }
                    }
                    Read(kind.planFields)
                    if (filling) CustomFieldsInput(customFieldsMetadata = kind.fillFields, values = filled, onValuesChange = { filled = it }, context = context)
                    else Read(kind.fillFields)

                    if (!filling) {
                        States(current, toolInstanceId, writer) { version++ }
                        val open = current.status == RunStatus.RUNNING || current.status == RunStatus.AWAITING
                        ButtonRow {
                            if (open && kind.fillFields.isNotEmpty()) UI.Button(type = ButtonType.DEFAULT, onClick = {
                                filled = kind.fillFields.associate { it.name to stage.fields[it.name] }.filterValues { it != null }
                                filling = true
                            }) { UI.Text(s.tool("window_fill"), TextType.LABEL) }
                            UI.Button(type = ButtonType.DEFAULT, onClick = { details = !details }) { UI.Text(s.tool("window_details"), TextType.LABEL) }
                            folded?.let { UI.Button(type = ButtonType.DEFAULT, onClick = onFold) { UI.Text(s.tool(if (it) "window_unfold" else "window_fold"), TextType.LABEL) } }
                        }
                        if (details) Details(current, onOpen)
                    }
                }
            }
        }
    }
}

/**
 * The stage's state, the one the app concludes, and what makes it so; its last note beside it when
 * the state is not that note's; then a button per state noted by hand, in the kind's order, greyed
 * with its reason while it may not be noted. A touch writes one more move, always: the state is
 * taken back by noting another, a slip by « Undo » in the message that says it.
 */
@Composable
private fun States(shown: WindowShown.Found, toolId: String, writer: PathWriter, onWritten: () -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = PathRows.TOOLTYPE, context = context) }
    val stage = shown.stage
    val state = shown.outcome.states[stage.id]
    val rule = state?.state?.let { shown.kind.state(it) }
    val last = state?.lastMove
    if (shown.kind.states.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        if (shown.status != RunStatus.PREPARED) {
            UI.Text(s.tool("window_state"), TextType.CAPTION)
            if (rule == null) UI.Text(s.tool("window_state_none"), TextType.BODY) else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                DiagramBox(stateNode(rule))
                val since = state.since?.let { DateUtils.formatFullDateTime(it) } ?: ""
                val how = when (state.by) {
                    PathReplay.ActiveBy.MOVE -> s.tool(if (state.byEffect) "window_by_effect" else if (rule.manual) "window_by_note" else "window_by_record").format(since)
                    PathReplay.ActiveBy.RULE -> s.tool("window_by_rule")
                    PathReplay.ActiveBy.DEFAULT -> s.tool("window_by_default")
                    null -> null
                }
                how?.let { Box(Modifier.weight(1f)) { UI.Text(it, TextType.CAPTION) } }
            }
            if (last != null && state.by != PathReplay.ActiveBy.MOVE && state.state != last.state)
                UI.Text(s.tool("window_last_note").format(shown.kind.state(last.state)?.name ?: last.state, DateUtils.formatFullDateTime(last.at)), TextType.CAPTION)
        }
        if (shown.status == RunStatus.DONE) {
            UI.Text(s.tool("sheet_closed"), TextType.CAPTION)
            return@Column
        }
        val notable = shown.kind.states.filter { it.manual }
        if (notable.isEmpty()) return@Column
        UI.Text(s.tool("window_note"), TextType.CAPTION)
        // Noting is what the window is for: its buttons primary, set apart from Fill and Details below
        ButtonRow {
            notable.forEach { noted ->
                val refusal = if (shown.status == RunStatus.PREPARED) s.tool("path_error_prepared").format(shown.path.stage(stage.run)?.name ?: "") else shown.refusals[noted.key]
                UI.Button(type = ButtonType.PRIMARY, state = if (refusal == null) ComponentState.NORMAL else ComponentState.DISABLED, refusal = refusal,
                    onClick = { writer.write("note", mapOf("stage" to stage.id, "state" to noted.key)) { result ->
                        sayNoted(context, toolId, stage.id, noted, result["step_id"] as? String)
                        onWritten()
                    } }) { UI.Text(noted.name, TextType.LABEL) }
            }
        }
    }
}

/** What outlives the window: the message of a note, its « Undo ». */
private val noteScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

/** [noted] said, with the stage's state when it is another, and « Undo », which undoes the step [step] of the history of writes. */
private fun sayNoted(context: android.content.Context, toolId: String, stageId: String, noted: StateRule, step: String?) {
    noteScope.launch {
        val s = Strings.`for`(tool = PathRows.TOOLTYPE, context = context)
        val found = window(context, toolId, stageId) as? WindowShown.Found
        val state = found?.outcome?.states?.get(stageId)?.state
        val said = if (found == null || state == noted.key) s.tool("window_noted").format(noted.name)
            else s.tool("window_noted_state").format(noted.name, state?.let { found.kind.state(it)?.name ?: it } ?: s.tool("window_state_none"))
        UI.Toast(said, Duration.LONG, s.shared("history_undo").takeIf { step != null }) {
            noteScope.launch {
                val undone = Coordinator(context).processUserAction("history.undo", mapOf("id" to step))
                if (!undone.isSuccess) UI.Toast(undone.error ?: s.shared("service_error_operation_failed"), Duration.LONG)
            }
        }
    }
}

/** Its links, read both ways, each opening the window of the stage at its other end; then its history, the latest first. */
@Composable
private fun Details(shown: WindowShown.Found, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = PathRows.TOOLTYPE, context = context) }
    val stage = shown.stage
    val grammar = shown.path.grammarOf(stage.run)
    val links = links(shown.path, stage)
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        if (links.isNotEmpty()) UI.Text(s.tool("param_links"), TextType.HEADING)
        links.forEach { (type, leaving, other) ->
            val name = grammar.linkTypes.firstOrNull { it.key == type }?.name ?: type
            Box(Modifier.fillMaxWidth().clickable { onOpen(other.id) }) { UI.Text(s.tool(if (leaving) "link_to" else "link_from").format(name, other.name), TextType.BODY) }
        }
        val virtual = shown.outcome.virtual[stage.id].orEmpty()
        val moves = (stage.moves.map { it to false } + virtual.map { it to true }).sortedByDescending { it.first.at }
        if (moves.isNotEmpty()) UI.Text(s.tool("sheet_history"), TextType.HEADING)
        moves.forEach { (move, byEffect) ->
            val name = when (move.state) {
                Move.START -> s.tool("sheet_move_start")
                Move.END -> s.tool("sheet_move_end")
                else -> shown.kind.state(move.state)?.name ?: move.state
            }
            UI.Text("${DateUtils.formatFullDateTime(move.at)} · $name${if (byEffect) " · ${s.tool("sheet_by_effect")}" else ""}", TextType.BODY)
            move.note?.let { UI.Text(it, TextType.CAPTION) }
        }
        if (links.isEmpty() && moves.isEmpty()) UI.Text(s.tool("window_details_none"), TextType.CAPTION)
    }
}

/** The links of [stage], those arriving on it then those leaving it: the type, whether it leaves, the stage at its other end. */
internal fun links(path: PathRead, stage: Stage): List<Triple<String, Boolean, Stage>> =
    stage.links.mapNotNull { link -> path.stage(link.from)?.let { Triple(link.type, false, it) } } +
        path.stages.filter { it.run == stage.run }.flatMap { other -> other.links.filter { it.from == stage.id }.map { Triple(it.type, true, other) } }
