package app.treelune.tools.path.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.strings.Strings
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.tools.path.PathFit
import app.treelune.tools.path.PathRead
import app.treelune.tools.path.PathRows
import app.treelune.tools.path.RunStatus
import app.treelune.tools.path.Stage

/**
 * The runs (docs/design/path-flow.md, « Les écrans », B): the one running, those that await their
 * validation, those in preparation, ordered by dragging, those done, each with its root's state;
 * one touched is shown. One in preparation or done may be deleted, confirmed.
 */
@Composable
internal fun RunsDialog(toolId: String, shown: PathShown.Run, onShow: (String) -> Unit, onNew: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = PathRows.TOOLTYPE, context = context) }
    val writer = rememberPathWriter(toolId)
    val path = shown.path
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }

    @Composable
    fun Line(root: Stage, handle: (@Composable () -> Unit)? = null) {
        val state = shown.state(root)?.name
        val deletable = root.status() == RunStatus.PREPARED || root.status() == RunStatus.DONE
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
            handle?.invoke()
            Box(Modifier.weight(1f).clickable { onShow(root.id) }) {
                UI.Text(listOfNotNull(root.name, state).joinToString(" · "), if (root.id == shown.root.id) TextType.STRONG else TextType.BODY, fillMaxWidth = true)
            }
            if (deletable) UI.ActionButton(action = ButtonAction.DELETE, display = ButtonDisplay.ICON, size = Size.S, onClick = { deleting = root.id })
        }
    }

    @Composable
    fun Section(status: RunStatus, roots: List<Stage>) {
        if (roots.isEmpty()) return
        UI.Text(status.label(s), TextType.HEADING)
        if (status == RunStatus.PREPARED && roots.size > 1) UI.ReorderableColumn(items = roots, key = { it.id }, spacing = UI.Space.XS,
            onMove = { from, to -> writer.write("move_stage", mapOf("stage" to roots[from].id, "position" to to)) }) { _, root -> Line(root) { DragHandle() } }
        else Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) { roots.forEach { Line(it) } }
    }

    UI.Dialog(type = DialogType.SELECTION, onConfirm = {}, onCancel = onClose) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            Section(RunStatus.RUNNING, listOfNotNull(path.running()))
            Section(RunStatus.AWAITING, path.awaiting())
            Section(RunStatus.PREPARED, path.prepared())
            Section(RunStatus.DONE, path.done())
            UI.Button(type = ButtonType.PRIMARY, onClick = onNew) { UI.Text(s.tool("plan_add").format(path.wholeName()), TextType.LABEL) }
        }
    }
    deleting?.let { id ->
        val root = path.stage(id) ?: return@let
        UI.ConfirmDialog(
            title = s.shared("action_delete"),
            message = deletion(path, root) { s.tool(it) },
            confirmText = s.shared("action_delete"),
            cancelText = s.shared("action_cancel"),
            onConfirm = { deleting = null; writer.write("delete_stage", mapOf("stage" to id)) },
            onDismiss = { deleting = null }
        )
    }
}

/**
 * A new run (docs/design/path-flow.md, « Les écrans », C): its name, and its plan to start from,
 * empty or a copy of another run's, whatever its status; one that no longer holds in the config
 * greyed, with the reason.
 */
@Composable
internal fun NewRunDialog(path: PathRead, onCancel: () -> Unit, onConfirm: (name: String, copy: String?) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = PathRows.TOOLTYPE, context = context) }
    var name by rememberSaveable { mutableStateOf("") }
    var copy by rememberSaveable { mutableStateOf<String?>(null) }

    @Composable
    fun Choice(id: String?, label: String, refusal: String?) {
        Row(Modifier.fillMaxWidth().clickable { if (refusal == null) copy = id else UI.Toast(refusal) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Icon(if (refusal != null) "circle-dashed" else if (copy == id) "circle-dot" else "circle")
            Column(Modifier.weight(1f)) {
                UI.Text(label, if (refusal != null) TextType.CAPTION else TextType.BODY)
                refusal?.let { UI.Text(it, TextType.CAPTION) }
            }
        }
    }

    UI.Dialog(type = DialogType.CREATE, confirmEnabled = name.isNotBlank(), onCancel = onCancel, onConfirm = { onConfirm(name.trim(), copy) }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            UI.Text(s.tool("plan_add").format(path.wholeName()), TextType.SUBTITLE)
            UI.FormField(label = s.shared("label_name"), value = name, onChange = { name = it }, required = true)
            UI.Text(s.tool("new_run_plan"), TextType.SUBTITLE)
            Choice(null, s.tool("new_run_empty"), null)
            (listOfNotNull(path.running()) + path.awaiting() + path.prepared() + path.done()).forEach { root ->
                Choice(root.id, s.tool("new_run_copy").format(root.name, root.status().label(s)), PathFit.copyProblem(path, root) { s.tool(it) })
            }
        }
    }
}
