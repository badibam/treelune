package app.treelune.core.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.icons.IconIndex
import app.treelune.core.icons.Icons
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.*
import kotlinx.coroutines.launch

/**
 * Settings › Interface › Icons (docs/reference.md, « Icons »): the packs of the vocabulary, Lucide
 * built in and always there, then each pack imported, its name, its count, its credit, whether
 * every theme restyles it; an import from a `.zip` or SVGs chosen together, named at once, its
 * refused files said; a pack renamed, added to, its icons removed one by one, deleted. A deletion
 * names first what employs what it takes away (icons.uses), then asks.
 */
@Composable
fun IconPacksScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val scope = rememberCoroutineScope()
    val coordinator = remember { Coordinator(context) }
    // Read again after each change of a pack
    var version by remember { mutableIntStateOf(0) }
    val packs = remember(version) { Icons.index(context).packs }

    // Files picked, waiting for their pack's name; the pack they go to when adding
    var picked by remember { mutableStateOf<List<String>?>(null) }
    var adding by remember { mutableStateOf<String?>(null) }
    // What an import or an addition refused, said once it is done
    var refused by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    // An import refused because its pack is already there: its id, and the import to ask again
    var replacing by remember { mutableStateOf<Pair<String, Map<String, Any>>?>(null) }
    var renaming by remember { mutableStateOf<IconIndex.Pack?>(null) }
    var browsing by remember { mutableStateOf<IconIndex.Pack?>(null) }
    // A deletion asked: what it takes, the users said, and what deletes it
    var deleting by remember { mutableStateOf<Triple<String, String, suspend () -> Unit>?>(null) }

    suspend fun run(operation: String, params: Map<String, Any>): Map<String, Any?>? {
        val result = coordinator.processUserAction("icons.$operation", params)
        version++
        if (!result.isSuccess) { UI.Toast(result.error ?: s.shared("error_operation_failed"), Duration.LONG); return null }
        return result.data
    }
    fun refusedOf(data: Map<String, Any?>?) = (data?.get("refused") as? List<*>).orEmpty().mapNotNull { it as? Map<*, *> }
        .map { "${it["file"]}" to "${it["reason"]}" }.takeIf { it.isNotEmpty() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val names = uris.map { it.toString() }
        val pack = adding
        adding = null
        if (pack == null) picked = names
        else scope.launch { refused = refusedOf(run("add_icons", mapOf("pack_id" to pack, "uris" to names))) }
    }
    val types = arrayOf("application/zip", "image/svg+xml", "application/octet-stream")

    /** What a deletion of [label] would take from the things that employ it, then the confirmation. */
    fun askDeletion(label: String, uses: Map<String, Any>, delete: suspend () -> Unit) = scope.launch {
        val data = run("uses", uses) ?: return@launch
        val named = listOf("zones", "tools", "variables", "readouts", "tasks", "routines", "identities").mapNotNull { kind ->
            (data[kind] as? List<*>)?.takeIf { it.isNotEmpty() }?.let { s.shared("icon_uses_$kind").format(it.joinToString(", ")) }
        }
        deleting = Triple(label, if (named.isEmpty()) s.shared("icon_uses_none") else s.shared("icon_uses_some").format(named.joinToString(" ; ")), delete)
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = UI.Space.L),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        UI.PageHeader(title = s.shared("settings_icons"), subtitle = s.shared("settings_icons_description"), leftButton = ButtonAction.BACK, onLeftClick = onBack)
        UI.FormActions {
            UI.Button(type = ButtonType.PRIMARY, onClick = { picker.launch(types) }) { UI.Text(s.shared("icon_pack_import"), TextType.BODY) }
        }
        packs.forEach { pack ->
            UI.Card(type = CardType.DEFAULT) {
                Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.M)) {
                        Icons.index(context).icons.firstOrNull { it.pack == pack.id }?.let { UI.Icon(iconName = it.name, size = 28.dp) }
                        Box(modifier = Modifier.weight(1f)) { UI.Text(pack.name, TextType.SUBTITLE) }
                        UI.Text(s.shared("icon_pack_count").format(pack.count), TextType.CAPTION)
                    }
                    if (pack.credit.isNotBlank()) UI.Text(pack.credit, TextType.CAPTION)
                    if (pack.id == IconIndex.LUCIDE) UI.Text(s.shared("icon_pack_builtin"), TextType.CAPTION)
                    else {
                        pack.pixel?.let { UI.Text(s.shared("icon_pack_pixel").format(it), TextType.CAPTION) }
                        UI.Switch(checked = pack.restyle, onCheckedChange = { on -> scope.launch { run("set_restyle", mapOf("pack_id" to pack.id, "restyle" to on)) } },
                            label = s.shared("icon_pack_restyle"))
                        app.treelune.core.ui.components.ButtonRow {
                            UI.Button(type = ButtonType.DEFAULT, onClick = { browsing = pack }) { UI.Text(s.shared("icon_pack_icons"), TextType.LABEL) }
                            UI.Button(type = ButtonType.DEFAULT, onClick = { adding = pack.id; picker.launch(types) }) { UI.Text(s.shared("icon_pack_add"), TextType.LABEL) }
                            UI.Button(type = ButtonType.DEFAULT, onClick = { renaming = pack }) { UI.Text(s.shared("icon_pack_rename"), TextType.LABEL) }
                            UI.ActionButton(action = ButtonAction.DELETE, onClick = {
                                askDeletion(pack.name, mapOf("pack_id" to pack.id)) { run("delete_pack", mapOf("pack_id" to pack.id)) }
                            })
                        }
                    }
                }
            }
        }
    }

    picked?.let { uris ->
        NameDialog(s.shared("icon_pack_name"), "", s, onDismiss = { picked = null }) { name ->
            picked = null
            scope.launch {
                val params = mapOf<String, Any>("uris" to uris, "name" to name)
                val result = coordinator.processUserAction("icons.import_pack", params)
                version++
                val existing = result.data?.get("existing_pack") as? String
                when {
                    result.isSuccess -> refused = refusedOf(result.data)
                    existing != null -> replacing = existing to params
                    else -> UI.Toast(result.error ?: s.shared("error_operation_failed"), Duration.LONG)
                }
            }
        }
    }
    replacing?.let { (id, params) ->
        UI.Dialog(type = DialogType.CONFIRM, onConfirm = {
            replacing = null
            scope.launch { run("import_pack", params + ("replace" to true))?.let { refused = refusedOf(it) } }
        }, onCancel = { replacing = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                UI.Text(s.shared("icon_pack_replace_title").format(id), TextType.SUBTITLE)
                UI.Text(s.shared("icon_pack_replace_text"), TextType.BODY)
            }
        }
    }
    renaming?.let { pack ->
        NameDialog(s.shared("icon_pack_name"), pack.name, s, onDismiss = { renaming = null }) { name ->
            renaming = null
            scope.launch { run("rename_pack", mapOf("pack_id" to pack.id, "name" to name)) }
        }
    }
    browsing?.let { pack ->
        UI.Dialog(type = DialogType.SELECTION, onConfirm = {}, onCancel = { browsing = null }) {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                UI.Text(pack.name, TextType.SUBTITLE)
                UI.Text(s.shared("icon_pack_icons_hint"), TextType.CAPTION)
                Icons.index(context).icons.filter { it.pack == pack.id }.forEach { icon ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(UI.Space.M)) {
                        UI.Icon(iconName = icon.name, size = 28.dp)
                        Box(modifier = Modifier.weight(1f)) { UI.Text(icon.name.substringAfter('/'), TextType.BODY) }
                        UI.ActionButton(action = ButtonAction.DELETE, onClick = {
                            askDeletion(icon.name.substringAfter('/'), mapOf("icon_name" to icon.name)) { run("remove_icon", mapOf("icon_name" to icon.name)) }
                        })
                    }
                }
            }
        }
    }
    deleting?.let { (label, uses, delete) ->
        UI.Dialog(type = DialogType.DANGER, onConfirm = { deleting = null; scope.launch { delete() } }, onCancel = { deleting = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                UI.Text(s.shared("icon_delete_title").format(label), TextType.SUBTITLE)
                UI.Text(uses, TextType.BODY)
            }
        }
    }
    refused?.let { files ->
        UI.Dialog(type = DialogType.INFO, onConfirm = { refused = null }, onCancel = { refused = null }) {
            Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                UI.Text(s.shared("icon_pack_refused").format(files.size), TextType.SUBTITLE)
                files.forEach { (file, reason) -> UI.Text("$file : $reason", TextType.BODY) }
            }
        }
    }
}

/** A name asked for, starting from [initial]; confirmed only when it is not blank. */
@Composable
private fun NameDialog(label: String, initial: String, s: StringsContext, onDismiss: () -> Unit, onName: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    UI.Dialog(type = DialogType.CONFIRM, onConfirm = { onName(name.trim()) }, onCancel = onDismiss, confirmEnabled = name.isNotBlank()) {
        UI.FormField(label = label, value = name, onChange = { name = it }, required = true)
    }
}
