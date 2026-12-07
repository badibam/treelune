package app.treelune.core.ui.selectors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.Strings
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI

/**
 * The tool, routine or Task to copy, chosen through the thing browser as any thing of the app
 * (docs/BRICKS.md, « Thing »): App › zone › the things of [type]'s kind, the zones as the home
 * screen orders them, a zone's things under its groups. Confirm is offered once one is reached;
 * [onConfirm] gets its id.
 */
@Composable
fun DuplicateSelector(type: DuplicateType, onDismiss: () -> Unit, onConfirm: (sourceId: String) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    var path by remember { mutableStateOf(ThingPath()) }
    val reached = path.takeIf { it.kind == type.kind }?.reference?.id
    UI.Dialog(type = DialogType.CONFIRM, confirmEnabled = reached != null, onConfirm = { reached?.let(onConfirm) }, onCancel = onDismiss) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
            UI.Text(type.title(s), TextType.SUBTITLE)
            ThingBrowser(path, { path = it }, ReferenceTarget(setOf(type.kind), emptyList()))
        }
    }
}

/** What is copied: the kind of thing the browser leads to. */
enum class DuplicateType(val kind: ReferenceKind) {
    TOOL(ReferenceKind.TOOL_INSTANCE),
    ROUTINE(ReferenceKind.ROUTINE),
    TASK(ReferenceKind.TASK);

    /** The picker's title; the keys written whole, for check_string_keys.py to read them. */
    fun title(s: app.treelune.core.strings.StringsContext): String = when (this) {
        TOOL -> s.shared("duplicate_selector_title_tool")
        ROUTINE -> s.shared("duplicate_selector_title_routine")
        TASK -> s.shared("duplicate_selector_title_task")
    }
}
