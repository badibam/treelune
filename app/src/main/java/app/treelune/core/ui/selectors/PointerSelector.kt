package app.treelune.core.ui.selectors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.fields.FieldType
import app.treelune.core.selection.Edge
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.selection.TimePoint
import app.treelune.core.strings.Strings
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.InstantPicker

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
 * @param variables Whether a variable may be pointed at, by its value at an instant or its series:
 *   a message to the AI takes one, a Task's assembled object does not
 * @param onConfirm The pointer's stored form, its text written each time the message is read
 */
@Composable
fun PointerSelector(
    reference: String?,
    onDismiss: () -> Unit,
    variables: Boolean = true,
    onConfirm: (config: String) -> Unit
) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }

    var selection by rememberSaveable(stateSaver = PointerSelectionSaver) { mutableStateOf(PointerSelection()) }
    val variable = selection.draft.variable?.id
    val series = variable != null && selection.at == null
    val fields = selection.draft.view.let { view ->
        if (variable != null) rememberSourceFields(app.treelune.core.selection.Reference(ReferenceKind.VARIABLE, variable).takeIf { series }, app.treelune.core.views.Views.SERIES)
        else if (view != null) rememberSourceFields(selection.draft.tool?.let { app.treelune.core.selection.Reference(ReferenceKind.TOOL_INSTANCE, it.id) }, view)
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

            SelectionPicker(selection.draft, { selection = selection.with(it) }, if (variables) POINTED else POINTED_ENTRIES, fields, reference, offerFields = true,
                emptyPeriod = s.shared("pointer_series_start").takeIf { series }, offerOrder = true, offerViews = true,
                ofVariable = { VariableRead(variable!!, selection.at, reference) { selection = selection.copy(at = it) }; series })

            if (selection.complete) {
                Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.L)) {
                    UI.Checkbox(checked = selection.config, onCheckedChange = { selection = selection.copy(config = it) }, label = s.shared(if (variable != null) "pointer_attach_definition" else "pointer_attach_config"))
                    UI.Checkbox(checked = selection.entries, onCheckedChange = { selection = selection.copy(entries = it) }, label = s.shared(if (variable == null) "pointer_attach_entries" else if (series) "pointer_attach_values" else "pointer_attach_value"))
                }
                UI.Text(text = PointerDescription.summary(selection, fields, s), type = TextType.BODY)
            }
        }
    }
}

/**
 * What is read of the variable [variableId]: its value at an instant ([at]), or for one with a
 * series, its values over a period, [at] then null.
 */
@Composable
private fun VariableRead(variableId: String, at: TimePoint?, reference: String?, onChange: (TimePoint?) -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    var hasSeries by remember(variableId) { mutableStateOf(false) }
    LaunchedEffect(variableId) {
        hasSeries = app.treelune.core.database.AppDatabase.getDatabase(context).variableDao().getById(variableId)
            ?.let { org.json.JSONObject(it.definitionJson).has(app.treelune.core.variables.VariableDefinition.SERIES) } == true
    }
    if (hasSeries || at == null) {
        val labels = listOf(s.shared("pointer_variable_value"), s.shared("pointer_variable_series"))
        UI.FormSelection(label = s.shared("selection_read"), options = labels, selected = labels[if (at == null) 1 else 0],
            onSelect = { label -> onChange(if (label == labels[1]) null else at ?: TimePoint.Now) }, required = true)
    }
    if (at == null) return
    reference?.let { UI.Text(text = s.shared("instant_reference").format(it), type = TextType.CAPTION) }
    InstantPicker(label = s.shared("pointer_variable_at"), value = at, onChange = { point -> point?.let(onChange) }, precision = FieldType.DATETIME,
        hasReference = reference != null, edge = Edge.END, required = true)
}

/** What a pointer designates: a zone, a tool, one of its entries, or a variable. */
private val POINTED = ReferenceTarget(app.treelune.core.ai.enrichments.PointerConfig.TARGETS, emptyList())

/** The same where a variable is not taken. */
private val POINTED_ENTRIES = ReferenceTarget(POINTED.kinds - ReferenceKind.VARIABLE, emptyList())
