package app.treelune.tools.list.ui

import app.treelune.core.ui.pageScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.commands.CommandResult
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.defaultValues
import app.treelune.core.fields.toFieldDefinitions
import app.treelune.core.strings.Strings
import app.treelune.core.tools.ToolConfigSettings
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.Duration
import app.treelune.core.ui.FieldType
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.utils.DataChangeEvent
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.JsonUtils
import app.treelune.tools.list.ListItem
import app.treelune.tools.list.ListItems
import app.treelune.tools.list.ListToolType
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * The screen of a list: the items left, reordered by their handle, grouped by a field when the
 * config says so (EntryGrouping), each moved within its section; the checked ones below, one
 * section after every group, greyed, in the order they were checked, and a button to uncheck them
 * all. Each « + » adds an item where it lands, through a window: first at the top, last at the
 * bottom, at the head of a section on its header, its field filled. A list set to remove what is
 * checked deletes an item checked.
 *
 * Touching an item's name opens it, for its name and the list's own fields. In a list with due
 * dates, an item shows its due date below its name, marked late once passed while unchecked,
 * and its forms enter it.
 */
@Composable
fun ListScreen(
    toolInstanceId: String,
    onNavigateBack: () -> Unit,
    onConfigureClick: () -> Unit
) {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val s = remember { Strings.`for`(tool = "list", context = context) }
    val scope = rememberCoroutineScope()

    // Reloaded, never saved: the tool's config and its items
    var config by app.treelune.core.ui.rememberShown<JSONObject?>("page:${toolInstanceId}:config") { null }
    var items by app.treelune.core.ui.rememberShown<List<ListItem>?>("page:${toolInstanceId}:items") { null }
    var loadFailed by remember { mutableStateOf(false) }
    var configVersion by remember { mutableIntStateOf(0) }
    var itemsVersion by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // What the user opened: the item open, the place and group of the item being added
    var openItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var addingPosition by rememberSaveable { mutableStateOf<Int?>(null) }
    var addingGroup by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(toolInstanceId, configVersion) {
        val result = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to toolInstanceId))
        if (!result.isSuccess) { loadFailed = true; errorMessage = result.error; return@LaunchedEffect }
        val tool = result.data?.get("tool_instance") as Map<*, *>
        @Suppress("UNCHECKED_CAST")
        config = JsonUtils.toJSONObject(tool["config"] as Map<String, Any?>)
    }
    LaunchedEffect(toolInstanceId, itemsVersion) {
        val loaded = ListItems.load(coordinator, toolInstanceId)
        if (loaded == null) loadFailed = true else items = loaded
    }
    // An item written anywhere, by this screen, its tile or the AI, reloads the items; a config
    // saved reloads the header and the list's own fields
    LaunchedEffect(toolInstanceId) {
        DataChangeNotifier.changes.collect { event ->
            when (event) {
                is DataChangeEvent.ToolDataChanged -> if (event.toolInstanceId == toolInstanceId) itemsVersion++
                is DataChangeEvent.ToolsChanged -> configVersion++
                else -> {}
            }
        }
    }

    errorMessage?.let { message ->
        LaunchedEffect(message) {
            UI.Toast(message, Duration.LONG)
            errorMessage = null
        }
    }

    /** Runs a write, and says why when the service refuses it; the reload follows the change notice. */
    fun write(action: suspend () -> CommandResult, onDone: () -> Unit = {}) {
        scope.launch {
            val result = action()
            if (result.isSuccess) onDone() else errorMessage = result.error ?: s.shared("message_error_simple")
        }
    }

    val loadedConfig = config
    val loadedItems = items
    if (loadedConfig == null || loadedItems == null) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (loadFailed) UI.Text(s.shared("message_error_simple"), TextType.ERROR) else UI.LoadingIndicator()
        }
        return
    }

    val settings = ToolConfigSettings.read(ListToolType, loadedConfig, context)
    val removeWhenChecked = settings.boolean(ListToolType.REMOVE_WHEN_CHECKED)
    val dueDates = settings.boolean(ListToolType.DUE_DATES)
    // An item's name takes the length the config gives it
    val nameInput = app.treelune.core.fields.NameLength.read(ListToolType, loadedConfig, context).input
    // Late is read against the moment drawn: a due date coming is redrawn by the scheduler's mark
    val now = System.currentTimeMillis()
    val fields: List<FieldDefinition> = loadedConfig.optJSONArray("extra_fields")?.toFieldDefinitions() ?: emptyList()
    val shown = ListItems.shown(loadedItems)
    val (checked, left) = shown.partition { it.isChecked }
    val groupField = app.treelune.core.tools.EntryGrouping.field(loadedConfig)
    fun add(position: Int?, group: String? = null) {
        addingPosition = position
        addingGroup = group
        adding = true
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .pageScroll()
            .padding(vertical = UI.Space.L),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        UI.PageHeader(
            title = settings.string("name")!!,
            subtitle = ListToolType.pageSubtitle(context, settings.string("description")),
            icon = settings.string("icon_name")!!,
            iconColor = app.treelune.core.themes.IconColor.of(settings.string(app.treelune.core.themes.IconColor.KEY)),
            leftButton = ButtonAction.BACK,
            rightButton = ButtonAction.CONFIGURE,
            onLeftClick = onNavigateBack,
            onRightClick = onConfigureClick
        )


        // Adding an item first
        UI.ActionButton(action = ButtonAction.ADD, display = ButtonDisplay.ICON, onClick = { add(0) })

        if (shown.isEmpty()) UI.Text(s.tool("list_empty"), TextType.CAPTION)

        // The items left, in the manual order, a section per group when grouped, its header adding
        // an item at its head with its field filled: the position written is the one the service
        // needs to put the item where it was dropped among those of its section
        val sections = groupField?.let { field -> app.treelune.core.tools.EntryGrouping.sections(field, left, { it.extra[field.name] }, s::shared) }
            ?: listOf(app.treelune.core.tools.EntryGrouping.Section(null, "", left))
        sections.forEach { section ->
            val inSection = section.items
            if (groupField != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) { UI.Text(section.title, TextType.SUBTITLE) }
                UI.ActionButton(action = ButtonAction.ADD, display = ButtonDisplay.ICON, size = Size.S,
                    onClick = { add(inSection.first().position, section.option) })
            }
            UI.ReorderableColumn(
                items = inSection,
                key = { it.id },
                spacing = UI.Space.XS,
                onMove = { from, to ->
                    write({ ListItems.move(coordinator, inSection[from], ListItems.positionForMove(inSection, from, to)) })
                }
            ) { _, item ->
                ItemRow(item, loadedConfig, now, onCheck = { write({ ListItems.setChecked(coordinator, item.id, it, removeWhenChecked) }) }, onOpen = { openItemId = item.id }) {
                    DragHandle()
                }
            }
        }

        // The checked items, one section after every group, greyed, in the order they were
        // checked, parted from the others; not reordered
        if (checked.isNotEmpty()) {
            if (left.isNotEmpty()) UI.Divider()
            Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                checked.forEach { item ->
                    ItemRow(item, loadedConfig, now, onCheck = { write({ ListItems.setChecked(coordinator, item.id, it, removeWhenChecked) }) }, onOpen = { openItemId = item.id })
                }
            }
        }

        // Unchecking them all, while some are checked: in a list that removes what is checked,
        // there never are
        if (checked.isNotEmpty()) {
            UI.Button(type = ButtonType.DEFAULT, onClick = { write({ ListItems.uncheckAll(coordinator, checked) }) }) {
                UI.Text(s.tool("action_uncheck_all"), TextType.LABEL)
            }
        }

        // Adding an item last, where it lands
        if (shown.isNotEmpty()) UI.ActionButton(action = ButtonAction.ADD, display = ButtonDisplay.ICON, onClick = { add(null) })
    }

    // The item being added, in a window that adds it and closes
    if (adding) {
        ListAddDialog(
            fields = fields,
            nameInput = nameInput,
            dueDates = dueDates,
            initialExtra = groupField?.let { field -> addingGroup?.let { mapOf(field.name to it) } } ?: emptyMap(),
            onAdd = { name, extra, dueAt ->
                write({ ListItems.add(coordinator, toolInstanceId, name, extra, dueAt.takeIf { dueDates }, addingPosition) }) { adding = false }
            },
            onCancel = { adding = false }
        )
    }

    // The item open is kept by its id and found again in the items loaded, so the dialog comes
    // back after a rotation once they are loaded; an item deleted meanwhile closes it
    val openItem = openItemId?.let { id -> loadedItems.find { it.id == id } }
    if (openItem != null) {
        ListItemDialog(
            item = openItem,
            fields = fields,
            nameInput = nameInput,
            dueDates = dueDates,
            onSave = { name, extra, dueAt -> write({ ListItems.update(coordinator, openItem, name, extra, dueDates, dueAt) }) { openItemId = null } },
            onDelete = { write({ ListItems.delete(coordinator, openItem) }) { openItemId = null } },
            onCancel = { openItemId = null }
        )
    }
    LaunchedEffect(loadedItems, openItemId) {
        if (openItemId != null && loadedItems.none { it.id == openItemId }) openItemId = null
    }
}

/**
 * One item: its box, its name as large as a subtitle and, below it, its due date and, compact,
 * the list's fields it shows; the name opens it, and a long press copies it with its fields. A checked
 * item is told by its box and its place below the others.
 */
@Composable
private fun ItemRow(
    item: ListItem,
    config: JSONObject,
    now: Long,
    onCheck: (Boolean) -> Unit,
    onOpen: () -> Unit,
    trailing: @Composable () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Row(verticalAlignment = Alignment.CenterVertically) {
        UI.Checkbox(checked = item.isChecked, onCheckedChange = onCheck)
        Column(
            modifier = Modifier
                .weight(1f)
                .combinedClickable(
                    onClick = onOpen,
                    onLongClick = { scope.launch { UI.copy(context, app.treelune.core.fields.EntryText.of(listOf(item.name), config, item.extra, context)) } }
                )
                .padding(vertical = UI.Space.S)
        ) {
            UI.Text(item.name, TextType.SUBTITLE)
            DueAtLine(item, now)
            app.treelune.core.fields.CustomFieldsDisplay(ListToolType, config, item.extra, app.treelune.core.fields.FieldsLayout.COMPACT, context, item.computed)
        }
        trailing()
    }
}
