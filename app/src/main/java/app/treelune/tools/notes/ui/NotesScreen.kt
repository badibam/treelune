package app.treelune.tools.notes.ui

import androidx.compose.runtime.saveable.rememberSaveable
import app.treelune.core.ui.pageScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import app.treelune.core.ui.*
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.executeWithLoading
import app.treelune.core.coordinator.mapSingleData
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.strings.Strings
import app.treelune.core.utils.LogManager
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.DataChangeEvent
import app.treelune.tools.notes.ui.components.NoteCard
import app.treelune.tools.notes.ui.components.EditNoteDialog
import kotlinx.coroutines.launch
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject

/**
 * Data class for note entries
 */
data class NoteEntry(
    val id: String,
    val title: String?, // The entry's name; shown only while the tool's notes take titles
    val content: String,
    val timestamp: Long,
    val position: Int = 0,
    val extra: Map<String, Any?> = emptyMap(),
    /** What its computed fields give (ComputedFields.shown) */
    val computed: Map<String, Any?> = emptyMap()
)

/**
 * Main usage screen for Notes tool instance
 * Displays notes in adaptive grid layout with inline creation
 */
@Composable
fun NotesScreen(
    toolInstanceId: String,
    zoneName: String,
    onNavigateBack: () -> Unit,
    onConfigureClick: () -> Unit = {},
    openAt: app.treelune.core.tools.OpenAt? = null
) {
    LogManager.ui("NotesScreen called with toolInstanceId: $toolInstanceId")

    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val s = remember { Strings.`for`(tool = "notes", context = context) }
    val coroutineScope = rememberCoroutineScope()

    // State
    var toolInstance by app.treelune.core.ui.rememberShown<Map<String, Any>?>("page:${toolInstanceId}:toolInstance") { null }
    var notes by app.treelune.core.ui.rememberShown<List<NoteEntry>>("page:${toolInstanceId}:notes") { emptyList() }
    var isLoading by remember { mutableStateOf(true) }
    var notesLoaded by app.treelune.core.ui.rememberShown("page:${toolInstanceId}:notes_loaded") { false }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var refreshTrigger by remember { mutableIntStateOf(0) }
    var contextMenuNoteId by remember { mutableStateOf<String?>(null) }

    // Dialog states
    var showNoteDialog by rememberSaveable { mutableStateOf(false) }
    // The note being edited is kept by id and resolved from the loaded notes, so the dialog
    // survives a rotation. null = creation mode
    var dialogNoteId by rememberSaveable { mutableStateOf<String?>(null) }
    val dialogNote = dialogNoteId?.let { id -> notes.find { it.id == id } }
    var dialogPosition by rememberSaveable { mutableStateOf<Int?>(null) }
    // The group a new note is added to, its field filled with it (EntryGrouping); null for none
    var dialogGroup by rememberSaveable { mutableStateOf<String?>(null) }

    // Load tool instance data
    LaunchedEffect(toolInstanceId) {
        coordinator.executeWithLoading(
            operation = "tools.get",
            params = mapOf("tool_instance_id" to toolInstanceId),
            onLoading = { isLoading = it },
            onError = { error -> errorMessage = error }
        )?.let { result ->
            toolInstance = result.mapSingleData("tool_instance") { map -> map }
        }
    }

    // Load notes data
    LaunchedEffect(toolInstance, refreshTrigger) {
        if (toolInstance != null) {
            val params = mapOf(
                "tool_instance_id" to toolInstanceId,
                "limit" to 100
            )

            val result = coordinator.processUserAction("tool_data.get", params + (app.treelune.core.fields.ComputedFields.KEY to true))

            if (result?.isSuccess == true) {
                val entriesData = result.data?.get("entries") as? List<*> ?: emptyList<Any>()
                val entries = entriesData.mapNotNull { entry ->
                    try {
                        val map = entry as? Map<*, *> ?: return@mapNotNull null
                        val id = map["id"] as? String ?: return@mapNotNull null
                        // Milliseconds from the service, as stored
                        val timestamp = (map["timestamp"] as? Number)?.toLong() ?: return@mapNotNull null

                        // The service hands out an object; the string form stays at the database edge.
                        @Suppress("UNCHECKED_CAST")
                        val parsedData = (map["data"] as? Map<String, Any>) ?: emptyMap()

                        val content = parsedData["content"] as? String ?: ""
                        val title = (map["name"] as? String)?.takeIf { it.isNotBlank() }
                        @Suppress("UNCHECKED_CAST")
                        val state = (map["state"] as? Map<String, Any>) ?: emptyMap()
                        val position = (state["position"] as? Number)?.toInt() ?: 0

                        // Custom fields come from their own column, not from the data object
                        @Suppress("UNCHECKED_CAST")
                        val customFields = (map["extra"] as? Map<String, Any?>) ?: emptyMap()

                        LogManager.ui("Parsing note: id=$id, timestamp=$timestamp, content=$content, position=$position, customFields=${customFields.size}")
                        NoteEntry(id, title, content, timestamp, position, customFields, app.treelune.core.fields.ComputedFields.shown(map))
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        LogManager.ui("Error parsing note entry: ${e.message}", "ERROR")
                        null
                    }
                }

                notes = entries.sortedWith(compareBy<NoteEntry> { it.position }.thenBy { it.timestamp })
                LogManager.ui("Loaded ${notes.size} notes")
                notesLoaded = true
            } else {
                notes = emptyList()
                LogManager.ui("No notes found or error loading notes")
            }
        }
    }

    // Observe data changes and refresh notes automatically
    LaunchedEffect(toolInstanceId) {
        DataChangeNotifier.changes.collect { event ->
            when (event) {
                is DataChangeEvent.ToolDataChanged -> {
                    // Only refresh if the change affects this tool instance
                    if (event.toolInstanceId == toolInstanceId) {
                        refreshTrigger++
                    }
                }
                else -> {} // Ignore other events
            }
        }
    }

    // Parse configuration
    val config = remember(toolInstance) {
        JsonUtils.toJSONObject(toolInstance?.get("config") as? Map<String, Any?> ?: emptyMap())
    }
    val titles = remember(config) { toolInstance != null && app.treelune.tools.notes.NotesToolType.hasTitles(config, context) }
    // The field its notes are grouped by, none by default
    val groupField = remember(config) { app.treelune.core.tools.EntryGrouping.field(config) }

    // Helper functions for dialog management
    fun openEditDialog(note: NoteEntry) {
        contextMenuNoteId = null // Close any open menu
        dialogNoteId = note.id
        dialogPosition = null
        showNoteDialog = true
    }

    fun openCreateDialog(position: Int, group: String? = null) {
        contextMenuNoteId = null // Close any open menu
        dialogNoteId = null // null = creation mode
        dialogPosition = position
        dialogGroup = group
        showNoteDialog = true
    }

    // What the tile asked to open, once: a new note last, or a note once the notes are loaded.
    // Kept across recreation, so the dialog is not opened again over one the user closed.
    var openHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openAt, notes, notesLoaded) {
        if (openHandled || !notesLoaded) return@LaunchedEffect
        when (openAt) {
            app.treelune.core.tools.OpenAt.New -> openCreateDialog((notes.maxOfOrNull { it.position } ?: -1) + 1)
            is app.treelune.core.tools.OpenAt.Entry -> openEditDialog(notes.find { it.id == openAt.id } ?: return@LaunchedEffect)
            // No view of its own: its screen as usual
            is app.treelune.core.tools.OpenAt.Row, null -> Unit
        }
        openHandled = true
    }

    // Error message display
    errorMessage?.let { message ->
        LaunchedEffect(message) {
            UI.Toast(message, Duration.LONG)
            errorMessage = null
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Scrollable content (header + cards)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .pageScroll()
                .padding(vertical = UI.Space.L)
        ) {
            // Coming back, what it showed stays while it reads again (Shown)
            if (isLoading && toolInstance == null) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    UI.Text(s.shared("tools_loading"), TextType.BODY)
                }
            } else if (toolInstance != null) {
                // Tool header (now scrollable)
                val settings = app.treelune.core.tools.ToolConfigSettings.read(app.treelune.tools.notes.NotesToolType, config, context)
                val toolName = settings.string("name")!!
                val toolDescription = settings.string("description").orEmpty()

                Column(
                    modifier = Modifier
                ) {
                    UI.PageHeader(
                        title = toolName,
                        subtitle = app.treelune.tools.notes.NotesToolType.pageSubtitle(context, toolDescription),
                        icon = settings.string("icon_name")!!,
                        iconColor = app.treelune.core.themes.IconColor.of(settings.string(app.treelune.core.themes.IconColor.KEY)),
                        leftButton = ButtonAction.BACK,
                        rightButton = ButtonAction.CONFIGURE,
                        onLeftClick = onNavigateBack,
                        onRightClick = onConfigureClick
                    )
                }

                Spacer(modifier = Modifier.height(UI.Space.L))

                // The button adding a note first, the notes, then the one adding a note last:
                // each « + » where the note it adds lands; one alone while there is none. In the
                // page, not floating: the chat's button floats at the bottom right (ChatButton)
                UI.ActionButton(action = ButtonAction.ADD, display = ButtonDisplay.ICON, onClick = { openCreateDialog(0) })
                if (notes.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(UI.Space.L))
                    // Grouped, a section per option, its header adding a note at its head with
                    // its field filled; otherwise one section without a header
                    val sections = groupField?.let { field ->
                        app.treelune.core.tools.EntryGrouping.sections(field, notes, { it.extra[field.name] }, s::shared)
                    } ?: listOf(app.treelune.core.tools.EntryGrouping.Section(null, "", notes))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
                    ) {
                        sections.forEach { section ->
                            val inSection = section.items
                            if (groupField != null) Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.weight(1f)) { UI.Text(section.title, TextType.SUBTITLE) }
                                UI.ActionButton(action = ButtonAction.ADD, display = ButtonDisplay.ICON, size = Size.S,
                                    onClick = { openCreateDialog(inSection.first().position, section.option) })
                            }
                            // The service keeps the order: a note written at the position of
                            // another goes before it, so a note moved up takes the position of the
                            // one it lands on, and a note moved down the position after it; moved
                            // within its section alone. The data change notification reloads the list.
                            UI.ReorderableColumn(
                                items = inSection,
                                key = { it.id },
                                spacing = UI.Space.L,
                                onMove = { from, to ->
                                    val note = inSection[from]
                                    val position = if (to < from) inSection[to].position else inSection[to].position + 1
                                    coroutineScope.launch { moveNote(coordinator, note, position) }
                                }
                            ) { _, note ->
                                NoteCard(
                                    note = note,
                                    toolInstanceId = toolInstanceId,
                                    config = config,
                                    titles = titles,
                                    showContextMenu = contextMenuNoteId == note.id,
                                    contextMenuNoteId = contextMenuNoteId,
                                    onNoteClick = { openEditDialog(note) },
                                    onContextMenuChanged = { showMenu ->
                                        contextMenuNoteId = if (showMenu) note.id else null
                                    },
                                    dragHandle = { DragBar(null) },
                                    // In its group, as the note it goes above
                                    onAddAbove = {
                                        openCreateDialog(note.position, groupField?.let { note.extra[it.name]?.toString() })
                                    },
                                    onDelete = {
                                        coroutineScope.launch {
                                            deleteNote(coordinator, note.id) { refreshTrigger++ }
                                        }
                                    }
                                )
                            }
                        }

                        UI.ActionButton(
                            action = ButtonAction.ADD,
                            display = ButtonDisplay.ICON,
                            onClick = { openCreateDialog((notes.maxOfOrNull { it.position } ?: -1) + 1) }
                        )
                    }
                }
            }
        }

        // Edit/Create Note Dialog
        EditNoteDialog(
            isVisible = showNoteDialog,
            toolInstanceId = toolInstanceId,
            isCreating = dialogNote == null,
            insertPosition = dialogPosition,
            titles = titles,
            initialTitle = dialogNote?.title ?: "",
            initialContent = dialogNote?.content ?: "",
            initialNoteId = dialogNote?.id,
            initialCustomFields = dialogNote?.extra ?: groupField?.let { field -> dialogGroup?.let { mapOf(field.name to it) } } ?: emptyMap(),
            onConfirm = { title, content, position, customFields ->
                val result = if (dialogNote == null) {
                    // Create new note
                    createNote(coordinator, toolInstanceId, title, content, position ?: 0, customFields) {
                        refreshTrigger++
                        showNoteDialog = false
                    }
                } else {
                    // Update existing note
                    updateNote(coordinator, dialogNote!!, title, content, customFields) { updatedNote ->
                        notes = notes.map { if (it.id == updatedNote.id) updatedNote else it }
                        showNoteDialog = false
                    }
                }
                // The service's refusal, said in the dialog that stays open
                if (result.isSuccess) null else result.error ?: s.shared("message_error_simple")
            },
            onCancel = {
                showNoteDialog = false
                dialogNoteId = null
                dialogPosition = null
                dialogGroup = null
            }
        )
    }

}

/**
 * Move a note to [position]; the service moves the others around it
 */
private suspend fun moveNote(coordinator: Coordinator, note: NoteEntry, position: Int) {
    coordinator.processUserAction("tool_data.update", mapOf(
        "id" to note.id,
        "state" to JSONObject().apply { put("position", position) }
    ))
}

/**
 * Create a new note; [title] null or empty gives it no name. The service's result is returned.
 */
private suspend fun createNote(
    coordinator: Coordinator,
    toolInstanceId: String,
    title: String?,
    content: String,
    position: Int,
    customFields: Map<String, Any?>,
    onSuccess: () -> Unit
): app.treelune.core.commands.CommandResult {
    val params = mutableMapOf<String, Any>(
        "tool_instance_id" to toolInstanceId,
        "tooltype" to "notes",
        "timestamp" to System.currentTimeMillis(),
        "data" to JSONObject().apply {
            put("content", content.trim())
        },
        "state" to JSONObject().apply {
            put("position", position)
        }
    )

    // A name is never empty: a title left empty is no name at all
    title?.takeIf { it.isNotEmpty() }?.let { params["name"] = it }

    // Add custom fields if any
    if (customFields.isNotEmpty()) {
        params["extra"] = JSONObject(customFields)
    }

    val result = coordinator.processUserAction("tool_data.create", params)
    if (result.isSuccess) {
        onSuccess()
    }
    return result
}

/**
 * Update an existing note. [title] is null when the notes take no title, its name then left as
 * it is; a title emptied clears it. The service's result is returned.
 */
private suspend fun updateNote(
    coordinator: Coordinator,
    note: NoteEntry,
    title: String?,
    newContent: String,
    customFields: Map<String, Any?>,
    onSuccess: (NoteEntry) -> Unit
): app.treelune.core.commands.CommandResult {
    val params = mutableMapOf<String, Any>(
        "id" to note.id,
        "data" to JSONObject().apply {
            put("content", newContent.trim())
        }
    )

    title?.let { params["name"] = it.ifEmpty { JSONObject.NULL } }

    // The user's fields, those emptied sent as null to be cleared
    params["extra"] = app.treelune.core.fields.extraForUpdate(note.extra, customFields)

    val result = coordinator.processUserAction("tool_data.update", params)
    if (result.isSuccess) {
        val updatedNote = note.copy(title = if (title == null) note.title else title.ifEmpty { null }, content = newContent.trim(), extra = customFields)
        onSuccess(updatedNote)
    }
    return result
}

/**
 * Delete a note
 */
private suspend fun deleteNote(
    coordinator: Coordinator,
    noteId: String,
    onSuccess: () -> Unit
) {
    val params = mapOf("id" to noteId)
    val result = coordinator.processUserAction("tool_data.delete", params)
    if (result?.isSuccess == true) {
        onSuccess()
    }
}