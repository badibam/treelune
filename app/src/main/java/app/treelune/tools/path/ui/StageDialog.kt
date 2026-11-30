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
import app.treelune.core.drawing.diagram.DiagramBox
import app.treelune.core.fields.CustomFieldsInput
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldValue
import app.treelune.core.readouts.ReadoutComputed
import app.treelune.core.strings.Strings
import app.treelune.core.themes.TagColor
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.DialogType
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

/** What a stage's window shows: the stage read with its Path and its replay now, or why it cannot be. */
private sealed interface WindowShown {
    /**
     * @property refusals Why each manual state of its kind may not be noted now (its `note_if`), by key; absent when it may
     * @property before The state it goes back to when its last move is undone; null for none
     */
    data class Found(val path: PathRead, val stage: Stage, val kind: Kind, val outcome: PathReplay.Outcome, val status: RunStatus, val refusals: Map<String, String>,
                     val before: String?, val readout: ReadoutComputed?) : WindowShown
    data object Gone : WindowShown
    data class Problem(val message: String) : WindowShown
}

private suspend fun window(context: android.content.Context, toolId: String, stageId: String): WindowShown = try {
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
            val last = stage.moves.lastOrNull { it.state != Move.START && it.state != Move.END }
            val before = if (!open || last == null) null
                else path.replayWith(now) { if (it.id == stage.id) it.copy(moves = it.moves - last) else it }.states[stage.id]?.state?.let { kind.state(it)?.name }
            WindowShown.Found(path, stage, kind, outcome, status, refusals, before, path.readouts(listOf(stage), outcome, now)[stage.id])
        }
    }
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: IllegalStateException) {
    WindowShown.Problem(e.message ?: "")
}

/**
 * A stage's window (docs/design/path-flow.md, « Les écrans », E), opened by a touch on its box: its
 * name, its plan's fields and those already filled, read; its states; « Fill in », which turns its
 * fields to fill into inputs; « Details », its history and its links, both ways, each opening the
 * other stage's window. Nothing of the plan is written here.
 *
 * @param onOpen Opens another stage's window in its place
 */
@Composable
internal fun StageDialog(toolInstanceId: String, stageId: String, onOpen: (String) -> Unit, onClose: () -> Unit) = key(stageId) {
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
                        kind.icon?.let { UI.Icon(it) }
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
                            FieldValue(field, stage.fields[field.name], context)
                        }
                    }
                    Read(kind.planFields)
                    if (filling) CustomFieldsInput(customFieldsMetadata = kind.fillFields, values = filled, onValuesChange = { filled = it }, context = context)
                    else Read(kind.fillFields)

                    if (!filling) {
                        States(current, writer) { version++ }
                        val open = current.status == RunStatus.RUNNING || current.status == RunStatus.AWAITING
                        ButtonRow {
                            if (open && kind.fillFields.isNotEmpty()) UI.Button(type = ButtonType.DEFAULT, onClick = {
                                filled = kind.fillFields.associate { it.name to stage.fields[it.name] }.filterValues { it != null }
                                filling = true
                            }) { UI.Text(s.tool("window_fill"), TextType.LABEL) }
                            UI.Button(type = ButtonType.DEFAULT, onClick = { details = !details }) { UI.Text(s.tool("window_details"), TextType.LABEL) }
                        }
                        if (details) Details(current, onOpen)
                    }
                }
            }
        }
    }
}

/**
 * The states of the stage's kind, in its order, which is the priority. Two signs that never mix:
 * the ring is what is noted — there when the state is noted by hand, full once it is, dashed while
 * it is refused —; the frame and « current » are the state the stage is in. A touch on an empty
 * ring notes; on a full one, it offers to undo, saying the state it goes back to, or to note again.
 */
@Composable
private fun States(shown: WindowShown.Found, writer: PathWriter, onWritten: () -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = PathRows.TOOLTYPE, context = context) }
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    val stage = shown.stage
    val state = shown.outcome.states[stage.id]
    val last = state?.lastMove
    val open = shown.status == RunStatus.RUNNING || shown.status == RunStatus.AWAITING

    fun note(key: String) = writer.write("note", mapOf("stage" to stage.id, "state" to key)) { asked = null; onWritten() }

    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        shown.kind.states.forEach { rule ->
            val now = state?.state == rule.key
            val noted = last?.state == rule.key && rule.byMove
            val auto = noted && state.byEffect
            val refusal = shown.refusals[rule.key]

            fun touched() {
                when {
                    shown.status == RunStatus.PREPARED -> UI.Toast(s.tool("path_error_prepared").format(shown.path.stage(stage.run)?.name ?: ""))
                    !open -> Unit
                    auto -> UI.Toast(s.tool("window_auto_touch"))
                    noted -> asked = if (asked == rule.key) null else rule.key
                    refusal != null -> UI.Toast(refusal)
                    else -> note(rule.key)
                }
            }

            @Composable
            fun Line() = Row(
                Modifier.fillMaxWidth().then(if (rule.manual) Modifier.clickable { touched() } else Modifier).padding(UI.Space.XS),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.S)
            ) {
                Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                    if (rule.manual) UI.Icon(when {
                        noted -> "circle-dot"
                        refusal != null -> "circle-dashed"
                        else -> "circle"
                    })
                }
                Box(Modifier.weight(1f)) { DiagramBox(stateNode(rule)) }
                Column(horizontalAlignment = Alignment.End) {
                    if (now) UI.Text(s.tool("window_current"), TextType.STRONG, fillMaxWidth = false)
                    if (noted && last != null) UI.Text(if (auto) s.tool("window_auto") else DateUtils.formatFullDateTime(last.at), TextType.CAPTION, fillMaxWidth = false)
                }
            }
            if (now) UI.Card(type = CardType.DEFAULT, highlight = true) { Line() } else Line()
            if (asked == rule.key && noted && !auto) Column(Modifier.padding(start = UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                UI.Text(shown.before?.let { s.tool("window_undo_to").format(it) } ?: s.tool("window_undo_to_none"), TextType.CAPTION)
                ButtonRow {
                    UI.Button(type = ButtonType.DEFAULT, onClick = { writer.write("unnote", mapOf("stage" to stage.id)) { asked = null; onWritten() } }) { UI.Text(s.tool("window_undo"), TextType.LABEL) }
                    UI.Button(type = ButtonType.DEFAULT, onClick = { note(rule.key) }) { UI.Text(s.tool("window_again"), TextType.LABEL) }
                }
            }
        }
        if (shown.kind.states.isNotEmpty() && shown.status == RunStatus.DONE) UI.Text(s.tool("sheet_closed"), TextType.CAPTION)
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
