package app.treelune.core.ui.selectors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.Strings
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI

/** The selection across a rotation, as PointerSelection writes it. */
private val PointerSelectionSaver: Saver<PointerSelection, String> = Saver(
    save = { it.toJson() },
    restore = { PointerSelection.fromJson(it) }
)

/**
 * The POINTER selector, on one screen (docs/DATA.md, « The pointer »): the selection of entries
 * (SelectionPicker), then once a zone, a tool or an entry is reached the config and the entries to attach,
 * with the sentence that says what will go.
 *
 * @param reference The name of what its relative dates resolve against when the pointer is
 *   replayed later (a routine's starting message: its scheduled time); null in a chat, where
 *   a date is fixed when it is chosen
 * @param offerViews Whether a tool that has views offers them in place of its entries: a Task's
 *   object, which the app renders itself; a message's pointer is read by the AI, as entries
 * @param onConfirm The pointer's stored form, its text written each time the message is read
 */
@Composable
fun PointerSelector(
    reference: String?,
    offerViews: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (config: String) -> Unit
) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }

    var selection by rememberSaveable(stateSaver = PointerSelectionSaver) { mutableStateOf(PointerSelection()) }
    val fields = selection.draft.view.let { view ->
        if (view != null) rememberSourceFields(selection.draft.tool?.let { app.treelune.core.selection.Reference(ReferenceKind.TOOL_INSTANCE, it.id) }, view)
        else rememberToolFields(selection.draft.tool?.id)
    }

    UI.Dialog(
        type = DialogType.CONFIRM,
        confirmEnabled = selection.complete,
        onCancel = onDismiss,
        onConfirm = { onConfirm(selection.pointer().toJson().toString()) }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(UI.Space.L)
        ) {
            UI.Text(text = s.shared("pointer_enrichment_selector_title"), type = TextType.TITLE, fillMaxWidth = true)

            SelectionPicker(selection.draft, { selection = selection.copy(draft = it) }, POINTED, fields, reference, offerFields = true, offerOrder = true, offerViews = offerViews)

            if (selection.complete) {
                Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.L)) {
                    UI.Checkbox(checked = selection.config, onCheckedChange = { selection = selection.copy(config = it) }, label = s.shared("pointer_attach_config"))
                    UI.Checkbox(checked = selection.entries, onCheckedChange = { selection = selection.copy(entries = it) }, label = s.shared("pointer_attach_entries"))
                }
                UI.Text(text = PointerDescription.summary(selection, fields, s), type = TextType.BODY)
            }
        }
    }
}

/** What a pointer designates: a zone, a tool, or one of its entries. */
private val POINTED = ReferenceTarget(setOf(ReferenceKind.ZONE, ReferenceKind.TOOL_INSTANCE, ReferenceKind.ENTRY), emptyList())
