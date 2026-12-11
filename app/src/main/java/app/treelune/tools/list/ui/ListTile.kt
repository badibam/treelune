package app.treelune.tools.list.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.strings.Strings
import app.treelune.core.fields.toFieldDefinitions
import app.treelune.core.tools.ToolConfigSettings
import app.treelune.core.tools.ToolTile
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.Duration
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.TileLine
import app.treelune.core.ui.components.TileGrid
import app.treelune.core.utils.DataChangeEvent
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.tools.list.DueNotice
import app.treelune.tools.list.ListItem
import app.treelune.tools.list.ListItems
import app.treelune.tools.list.ListToolType
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * A list's tile, its boxes checked and its items added without opening the tool. The summary
 * counts the items left unchecked ("3 restants"), or the late ones in a list with due dates
 * ("2 en retard"), beside a button adding one; the body shows the unchecked items, the late
 * ones first and the others in their order, each with its box, its name and its fields on the
 * lines its tile gives it, by halves by default (TileItem, ItemSpec); all of them when it follows
 * its content. The checked ones stay in the tool.
 */
@Composable
fun rememberListTile(tool: ToolInstance): ToolTile {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val s = remember { Strings.`for`(tool = "list", context = context) }
    val scope = rememberCoroutineScope()
    // The tile is drawn anew with the tool when its config is saved, so it reads the setting here
    val removeWhenChecked = remember(tool.config_json) {
        ToolConfigSettings.read(ListToolType, JSONObject(tool.config_json), context).boolean(ListToolType.REMOVE_WHEN_CHECKED)
    }
    val dueDates = remember(tool.config_json) { ListToolType.hasDueDates(JSONObject(tool.config_json)) }
    val nameInput = remember(tool.config_json) { app.treelune.core.fields.NameLength.read(ListToolType, JSONObject(tool.config_json), context).input }

    val fields = remember(tool.config_json) { JSONObject(tool.config_json).optJSONArray("extra_fields")?.toFieldDefinitions() ?: emptyList() }

    var items by app.treelune.core.ui.rememberShown<app.treelune.core.ui.components.NamedEntries<List<ListItem>>?>("tile:${tool.id}:items") { null }
    var adding by androidx.compose.runtime.saveable.rememberSaveable(tool.id) { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }

    LaunchedEffect(tool.id, version) {
        ListItems.load(coordinator, tool.id)?.let { loaded ->
            app.treelune.core.ui.components.tileReferenceNames(JSONObject(tool.config_json), loaded.map { it.extra }, context, "List tile ${tool.id}")?.let { items = app.treelune.core.ui.components.NamedEntries(loaded, it) }
        }
    }
    LaunchedEffect(tool.id) {
        DataChangeNotifier.changes.collect { event ->
            if (event is DataChangeEvent.ToolDataChanged && event.toolInstanceId == tool.id) version++
        }
    }

    // A refusal is said, as on the list's screen: a box that does not stay checked needs a reason
    fun check(item: ListItem, checked: Boolean) {
        scope.launch {
            val result = ListItems.setChecked(coordinator, item.id, checked, removeWhenChecked)
            if (!result.isSuccess) UI.Toast(result.error ?: s.shared("message_error_simple"), Duration.LONG)
        }
    }

    if (adding) {
        ListAddDialog(
            fields = fields,
            nameInput = nameInput,
            dueDates = dueDates,
            onAdd = { name, extra, dueAt ->
                scope.launch {
                    val result = ListItems.add(coordinator, tool.id, name, extra, dueAt.takeIf { dueDates })
                    // Said once added: from a zone's tile, the list itself is not in sight
                    if (result.isSuccess) {
                        adding = false
                        val listName = app.treelune.core.look.Looks.read(app.treelune.core.tools.ToolConfigSettings.look(
                            requireNotNull(app.treelune.core.tools.ToolTypeManager.getToolType(tool.tooltype)) { "No tool type '${tool.tooltype}'" }), JSONObject(tool.config_json)).name
                        UI.Toast(s.tool("item_added").format(name, listName), Duration.SHORT)
                    } else UI.Toast(result.error ?: s.shared("message_error_simple"), Duration.LONG)
                }
            },
            onCancel = { adding = false }
        )
    }

    return remember(tool.id, removeWhenChecked, dueDates) {
        object : ToolTile {
            // Under its icon: the elements left, none when all are checked
            @Composable
            override fun Value(): String? = items?.entries?.count { !it.isChecked }?.takeIf { it > 0 }?.toString()

            @Composable
            override fun Summary() {
                // Nothing to show until loaded: the tile keeps its header alone meanwhile
                val loaded = items?.entries ?: return
                val left = loaded.count { !it.isChecked }
                val now = System.currentTimeMillis()
                val late = if (dueDates) loaded.count { DueNotice.isLate(it, now) } else 0
                Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        UI.Text(
                            text = when {
                                loaded.isEmpty() -> s.tool("tile_empty")
                                late == 1 -> s.tool("tile_late_one")
                                late > 1 -> s.tool("tile_late_many").format(late.toString())
                                left == 0 -> s.tool("tile_all_checked")
                                left == 1 -> s.tool("tile_left_one")
                                else -> s.tool("tile_left_many").format(left.toString())
                            },
                            type = TextType.BODY,
                            fillMaxWidth = true,
                            textAlign = TextAlign.Center,
                            maxLines = 2
                        )
                    }
                    UI.ActionButton(action = ButtonAction.ADD, display = ButtonDisplay.ICON, size = Size.S, onClick = { adding = true })
                }
            }

            // Its one gesture, add: an item, as the summary's button does

            @Composable
            override fun Gesture(name: String) = app.treelune.core.gestures.GesturePlay(ButtonAction.ADD) { adding = true }

            @Composable
            override fun Body(room: app.treelune.core.look.TileSize.Room) {
                val read = items ?: return
                val loaded = read.entries
                val now = System.currentTimeMillis()
                // In the order of the page, section after section without headers when grouped
                // (EntryGrouping); the late ones first, each part keeping that order: a stable sort
                val config = org.json.JSONObject(tool.config_json)
                val left = app.treelune.core.tools.EntryGrouping.ordered(config, ListItems.shown(loaded).filterNot { it.isChecked },
                    { item -> app.treelune.core.tools.EntryGrouping.field(config)?.let { item.extra[it.name] } }, s::shared)
                    .sortedBy { if (DueNotice.isLate(it, now)) 0 else 1 }
                TileGrid(room, left) { item ->
                    app.treelune.core.ui.components.TileItem(
                        item.name,
                        fields = app.treelune.core.ui.components.tileItemFields(ListToolType, org.json.JSONObject(tool.config_json), item.extra, read.names, context),
                        leading = { UI.Checkbox(checked = item.isChecked, onCheckedChange = { checked -> check(item, checked) }) }
                    )
                }
            }
        }
    }
}
