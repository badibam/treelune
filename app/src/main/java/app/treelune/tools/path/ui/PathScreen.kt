package app.treelune.tools.path.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.drawing.diagram.DiagramBox
import app.treelune.core.drawing.diagram.DiagramFill
import app.treelune.core.drawing.diagram.DiagramNode
import app.treelune.core.drawing.diagram.DiagramShape
import app.treelune.core.drawing.diagram.DiagramTouch
import app.treelune.core.drawing.diagram.DiagramView
import app.treelune.core.strings.Strings
import app.treelune.core.themes.TagColor
import app.treelune.core.tools.OpenAt
import app.treelune.core.tools.ToolConfigSettings
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.ComponentState
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.ButtonRow
import app.treelune.core.ui.pageScroll
import app.treelune.core.ui.rememberShown
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.tools.path.PathRows
import app.treelune.tools.path.PathToolType
import app.treelune.tools.path.RunStatus

/**
 * A Path's page (docs/design/path-flow.md, « Les écrans »): the run shown, named in a box of its
 * own above its diagram, with its status and its state, the list of the runs beside it; the
 * diagram, a touch on a box opening the stage's window; then what its status allows. In plan mode,
 * the plan in place of the diagram, « Done » coming back.
 */
@Composable
fun PathScreen(toolInstanceId: String, onNavigateBack: () -> Unit, onConfigureClick: () -> Unit, openAt: OpenAt?) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = PathRows.TOOLTYPE, context = context) }
    val writer = rememberPathWriter(toolInstanceId)
    var runId by rememberSaveable { mutableStateOf<String?>(null) }
    var planning by rememberSaveable { mutableStateOf(false) }
    // The stage whose window is open, the list of the runs, the window of a new one
    var window by rememberSaveable { mutableStateOf<String?>(null) }
    var listing by rememberSaveable { mutableStateOf(false) }
    var preparing by rememberSaveable { mutableStateOf(false) }
    // The bricks the visit unfolded or folded against what their states say, for the time the page stays (docs/design/path-folding.md)
    var unfoldedHere by rememberSaveable(runId) { mutableStateOf(listOf<String>()) }
    var foldedHere by rememberSaveable(runId) { mutableStateOf(listOf<String>()) }
    var read by rememberShown<PathShown?>("page:$toolInstanceId:run:$runId") { null }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(toolInstanceId, runId, version) { read = shown(context, toolInstanceId, runId) }
    LaunchedEffect(toolInstanceId) { DataChangeNotifier.changes.collect { event -> if (event.mayChangeReadings()) version++ } }
    // A stage named from outside (a notification) opens its window, once, on its run
    var opened by rememberSaveable { mutableStateOf(false) }
    (openAt as? OpenAt.Entry)?.let { entry ->
        val path = (read as? PathShown.Run)?.path
        if (!opened && path != null) LaunchedEffect(entry.id) { opened = true; path.stage(entry.id)?.let { runId = it.run; window = it.id } }
    }
    val scroll = rememberScrollState()

    Column(Modifier.fillMaxSize().padding(vertical = UI.Space.L).pageScroll(scroll), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
        val path = (read as? PathShown.Run)?.path ?: (read as? PathShown.NoRun)?.path
        val settings = path?.let { ToolConfigSettings.read(PathToolType, it.config, context) }
        UI.PageHeader(
            title = settings?.string("name") ?: PathToolType.getDisplayName(context),
            subtitle = PathToolType.pageSubtitle(context, settings?.string("description")),
            icon = settings?.string("icon_name"),
            leftButton = ButtonAction.BACK,
            rightButton = ButtonAction.CONFIGURE,
            onLeftClick = onNavigateBack,
            onRightClick = onConfigureClick
        )
        // The phone's back leaves the plan mode first: registered after the header's own, it comes before it
        androidx.activity.compose.BackHandler(enabled = planning) { planning = false }
        when (val current = read) {
            null -> UI.LoadingIndicator()
            is PathShown.Problem -> UI.Text(current.message, TextType.ERROR)
            is PathShown.NoRun -> {
                UI.Text(s.tool("screen_no_run"), TextType.CAPTION)
                UI.Button(type = ButtonType.PRIMARY, onClick = { preparing = true }) { UI.Text(s.tool("plan_add").format(current.path.wholeName()), TextType.LABEL) }
            }
            is PathShown.Run -> {
                // The other runs that await their validation
                current.path.awaiting().filter { it.id != current.root.id }.forEach { root -> Awaiting(current, root, { runId = root.id }, { writer.write("validate", mapOf("run" to root.id)) }) }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { RunBox(current, Modifier.clickable { window = current.root.id }) }
                    UI.ActionButton(action = ButtonAction.VIEW, display = ButtonDisplay.ICON, icon = "list", onClick = { listing = true })
                }
                if (planning && current.status != RunStatus.DONE) PlanMode(toolInstanceId, current)
                else if (current.diagram.spec.nodes.isEmpty()) UI.Text(s.tool("screen_plan_empty"), TextType.CAPTION)
                else DiagramView(current.diagram, folded = current.diagram.spec.foldedAtFirst - unfoldedHere.toSet() + foldedHere, pageScroll = scroll, onTouch = { touch ->
                    when (touch) {
                        is DiagramTouch.Box -> window = touch.node.id
                        is DiagramTouch.Group -> window = touch.id
                        // One end of a cut arrow: the view scrolls to the other
                        is DiagramTouch.Ref -> Unit
                    }
                })
                current.outcome.problems.forEach { UI.Text(it.message, TextType.ERROR) }
                RunActions(current, planning, onPlan = { planning = it }, writer)
            }
        }
    }

    val run = read as? PathShown.Run
    window?.let { id ->
        run?.let {
            // Unfolded or folded by hand, from its window, only a brick that holds others
            val spec = it.diagram.spec
            val folded = if (id in spec.holders) id in spec.foldedAtFirst && id !in unfoldedHere || id in foldedHere else null
            StageDialog(toolInstanceId, id, onOpen = { window = it }, onClose = { window = null }, folded = folded, onFold = {
                if (folded == true) { foldedHere = foldedHere - id; if (id in spec.foldedAtFirst) unfoldedHere = unfoldedHere + id }
                else { unfoldedHere = unfoldedHere - id; if (id !in spec.foldedAtFirst) foldedHere = foldedHere + id }
                window = null
            })
        }
    }
    if (listing && run != null) RunsDialog(toolInstanceId, run, onShow = { runId = it; planning = false; listing = false }, onNew = { listing = false; preparing = true }, onClose = { listing = false })
    (run?.path ?: (read as? PathShown.NoRun)?.path)?.let { path ->
        // Made, it opens on its plan
        if (preparing) NewRunDialog(path, onCancel = { preparing = false }, onConfirm = { name, copy ->
            preparing = false
            writer.write("prepare", mapOf("name" to name, "copy" to copy)) { data -> runId = data["run"] as? String; planning = true }
        })
    }
}

/** The run in a box of its own: « Cycle - Les bases », its status then its state on its second line, in its state's colour. */
@Composable
private fun RunBox(run: PathShown.Run, modifier: Modifier) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = PathRows.TOOLTYPE, context = context) }
    val kind = run.grammar.kind(run.root.kind)
    val state = run.state(run.root)
    val readout = run.readouts[run.root.id]
    val line = listOfNotNull(run.status.label(s), state?.name, readout?.core?.takeIf { it.isNotBlank() }).joinToString(" · ")
    DiagramBox(DiagramNode(
        id = run.root.id,
        label = listOfNotNull(kind?.name, run.root.name).distinct().joinToString(" - "),
        shape = DiagramShape.ROUNDED, thing = null,
        color = state?.paint?.color?.let { name -> TagColor.entries.firstOrNull { it.name == name } },
        icon = run.root.icon ?: kind?.icon,
        fill = if (state?.paint?.fill == true) DiagramFill.FULL else DiagramFill.OUTLINE,
        faded = state?.paint?.faded == true,
        readout = line,
        gauge = readout?.gauge?.toFloat()
    ), modifier)
}

/** A run that awaits its validation: its state now, « View », « Validate » freezing it as it stands. */
@Composable
private fun Awaiting(shown: PathShown.Run, root: app.treelune.tools.path.Stage, onView: () -> Unit, onValidate: () -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = PathRows.TOOLTYPE, context = context) }
    UI.Card(type = CardType.DEFAULT) {
        Column(Modifier.padding(UI.Space.L), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            val state = shown.state(root)?.name
            UI.Text(if (state == null) s.tool("notification_awaiting").format(root.name) else s.tool("notification_awaiting_state").format(root.name, state), TextType.BODY)
            ButtonRow {
                UI.Button(type = ButtonType.PRIMARY, onClick = onValidate) { UI.Text(s.tool("screen_validate"), TextType.LABEL) }
                UI.Button(type = ButtonType.DEFAULT, onClick = onView) { UI.Text(s.tool("screen_view_run"), TextType.LABEL) }
            }
        }
    }
}

/** What the run's status allows: its plan, then starting it, stopping it or validating its end; nothing once it is done. */
@Composable
private fun RunActions(run: PathShown.Run, planning: Boolean, onPlan: (Boolean) -> Unit, writer: PathWriter) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = PathRows.TOOLTYPE, context = context) }
    if (run.status == RunStatus.DONE) return
    if (planning) return UI.Button(type = ButtonType.PRIMARY, onClick = { onPlan(false) }) { UI.Text(s.tool("plan_done"), TextType.LABEL) }
    val running = run.path.running()
    val of = mapOf("run" to run.root.id)
    val state = run.state(run.root)?.name
    ButtonRow {
        UI.Button(type = ButtonType.DEFAULT, onClick = { onPlan(true) }) { UI.Text(s.tool("plan_title"), TextType.LABEL) }
        when (run.status) {
            RunStatus.PREPARED -> UI.Button(type = ButtonType.PRIMARY, state = if (running != null) ComponentState.DISABLED else ComponentState.NORMAL,
                refusal = running?.let { s.tool("path_error_running").format(it.name) }, onClick = { writer.write("start", of) }) { UI.Text(s.tool("screen_start"), TextType.LABEL) }
            RunStatus.RUNNING -> UI.ActionButton(action = ButtonAction.STOP, requireConfirmation = true,
                confirmMessage = if (state == null) s.tool("screen_stop_confirm").format(run.root.name) else s.tool("screen_stop_confirm_state").format(run.root.name, state),
                onClick = { writer.write("stop", of) })
            RunStatus.AWAITING -> UI.Button(type = ButtonType.PRIMARY, onClick = { writer.write("validate", of) }) { UI.Text(s.tool("screen_validate"), TextType.LABEL) }
            RunStatus.DONE -> Unit
        }
    }
    // Why it cannot start, said without a touch
    if (run.status == RunStatus.PREPARED && running != null) UI.Text(s.tool("path_error_running").format(running.name), TextType.CAPTION)
}
