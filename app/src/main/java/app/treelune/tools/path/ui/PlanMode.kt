package app.treelune.tools.path.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import app.treelune.core.tools.LocalToolParts
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.Size
import app.treelune.core.ui.StringListSaver
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.tools.path.PathRows
import app.treelune.tools.path.Stage

/**
 * The plan of the run shown, in place of its diagram (docs/design/path-flow.md, « Les écrans »,
 * D), indented like a table of contents: the edit of the whole, then one line per stage, a group
 * folding its content. Each open group ends with a line « + Week » per kind it may hold, where the
 * stage will be born; a line is dragged within its group only, « Move to… » of its edit taking it
 * elsewhere. A touch on a line edits its stage.
 */
@Composable
internal fun PlanMode(toolInstanceId: String, run: PathShown.Run) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = PathRows.TOOLTYPE, context = context) }
    val writer = rememberPathWriter(toolInstanceId)
    val parts = LocalToolParts.current
    var folded by rememberSaveable(stateSaver = StringListSaver) { mutableStateOf(emptyList()) }
    // The stage being added: its group and its kind, « parent|kind »
    var adding by rememberSaveable { mutableStateOf<String?>(null) }
    var newName by rememberSaveable { mutableStateOf("") }
    val children = run.stages.groupBy { it.parent }

    @Composable
    fun Group(parent: Stage, depth: Int) {
        val content = children[parent.id].orEmpty().sortedBy { it.position }
        UI.ReorderableColumn(
            items = content,
            key = { it.id },
            spacing = UI.Space.XS,
            onMove = { from, to -> writer.write("move_stage", mapOf("stage" to content[from].id, "position" to to)) }
        ) { _, stage ->
            Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                val holds = run.grammar.kind(stage.kind)?.contains.orEmpty().isNotEmpty() || children[stage.id] != null
                val closed = stage.id in folded
                Row(Modifier.fillMaxWidth().padding(start = UI.Space.L * depth), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                    DragHandle()
                    if (holds) UI.ActionButton(action = if (closed) ButtonAction.RIGHT else ButtonAction.DOWN, display = ButtonDisplay.ICON, size = Size.S,
                        onClick = { folded = if (closed) folded - stage.id else folded + stage.id })
                    Box(Modifier.weight(1f).clickable { parts.open(PathParts.edit(stage.id)) }) {
                        UI.Text(listOfNotNull(stage.name, run.state(stage)?.name).joinToString(" · "), TextType.BODY)
                    }
                }
                if (holds && !closed) Group(stage, depth + 1)
            }
        }
        // Where a stage of each kind it holds is born: at its end, at its content's indent
        run.grammar.kind(parent.kind)?.contains.orEmpty().forEach { key ->
            val name = run.grammar.kind(key)?.name ?: key
            Box(Modifier.padding(start = UI.Space.L * depth)) {
                UI.Button(type = ButtonType.DEFAULT, size = Size.S, onClick = { newName = ""; adding = "${parent.id}|$key" }) {
                    UI.Text(s.tool("plan_add").format(name), TextType.LABEL)
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        UI.Button(type = ButtonType.DEFAULT, onClick = { parts.open(PathParts.edit(run.root.id)) }) { UI.Text(s.tool("plan_edit_whole").format(run.root.name), TextType.LABEL) }
        Group(run.root, 0)
    }

    adding?.let { add ->
        val (parent, kind) = add.split("|", limit = 2)
        UI.Dialog(type = DialogType.CREATE, confirmEnabled = newName.isNotBlank(), onCancel = { adding = null }, onConfirm = {
            writer.write("write_plan", mapOf("parent" to parent, "stages" to listOf(mapOf("kind" to kind, "name" to newName.trim()))))
            adding = null
        }) {
            UI.FormField(label = run.grammar.kind(kind)?.name ?: kind, value = newName, onChange = { newName = it }, required = true)
        }
    }
}
