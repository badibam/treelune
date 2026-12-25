package app.treelune.core.ui.selectors

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.selection.EntryPeriod
import app.treelune.core.selection.EntrySelection
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.strings.Strings
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import org.json.JSONObject

/** What a selection setting reads: the entries of a tool. */
private val ENTRIES = ReferenceTarget(setOf(ReferenceKind.TOOL_INSTANCE), emptyList())

/** The selection being edited across a rotation, null before the stored one is named. */
private val DraftSaver: Saver<SelectionDraft?, String> = Saver(
    save = { it?.toJson()?.toString() ?: "" },
    restore = { saved -> saved.takeIf { it.isNotEmpty() }?.let { SelectionDraft.fromJson(JSONObject(it)) } }
)

/**
 * A selection of a tool's entries as a setting (SettingNode.Selection): the tool, the conditions
 * on its entries and the fields kept, by SelectionPicker; its period is the config's own,
 * given elsewhere, unless [offerPeriod] (the entries a Task's step sends an API); its order and
 * its count unless not [ordered] (a trigger's entry written); the fields kept unless not
 * [offerFields] (entries read whole). [selection] is its stored form,
 * null while none is set.
 *
 * @param offerViews Whether a tool that has views offers them in place of its entries (a chart's layer)
 * @param offerViewFields Whether the fields kept of a view are chosen too (an API's list), rather than all of them
 * @param reference The name of the instant the filters' relative dates resolve against
 */
@Composable
fun SelectionSetting(label: String, selection: JSONObject?, reference: String, onChange: (JSONObject?) -> Unit, offerPeriod: Boolean = false, ordered: Boolean = true, offerFields: Boolean = true, offerViews: Boolean = false, offerViewFields: Boolean = false) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }

    // The stored selection, its tool and zone named as they are now; a tool deleted since starts over
    var draft by rememberSaveable(stateSaver = DraftSaver) { mutableStateOf<SelectionDraft?>(null) }
    val own = LocalSelfTool.current
    LaunchedEffect(Unit) {
        if (draft != null) return@LaunchedEffect
        val stored = selection?.takeIf { it.has("target") }?.let { EntrySelection.fromJson(it) { key -> s.shared(key) } }
        draft = stored?.takeIf { it.target.id == app.treelune.core.terms.Term.SELF_TOOL }?.let { SelectionDraft.ofSelf(it.view, own?.view(it.view)?.label ?: "", it) } ?: stored?.target?.id?.let { toolPath(it, context) }?.let { SelectionDraft.of(stored, it) } ?: SelectionDraft()
    }

    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
        UI.Text(text = label, type = TextType.SUBTITLE)
        val current = draft ?: return@Column UI.LoadingIndicator()
        SelectionPicker(current, { next ->
            draft = next
            // Only a tool's entries make a selection here; until one is reached, none is set
            onChange(if (next.level == ReferenceKind.TOOL_INSTANCE) (if (offerPeriod) next else next.copy(period = EntryPeriod())).let { if (ordered) it else it.copy(sort = emptyList(), limit = null) }.selection().toJson() else null)
        }, ENTRIES, if (current.isSelf) own?.view(current.view)?.fields.orEmpty() else if (current.view != null) rememberSourceFields(current.tool?.let { app.treelune.core.selection.Reference(ReferenceKind.TOOL_INSTANCE, it.id) }, current.view) else rememberToolFields(current.tool?.id), reference, offerFields = offerFields && (current.view == null || offerViewFields), offerViews = offerViews, offerPeriod = offerPeriod, offerOrder = ordered)
    }
}
