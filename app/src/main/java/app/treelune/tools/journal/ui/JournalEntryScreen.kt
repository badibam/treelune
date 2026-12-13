package app.treelune.tools.journal.ui

import androidx.activity.compose.BackHandler
import app.treelune.core.ui.pageScroll
import app.treelune.core.markup.ui.MarkupText
import app.treelune.core.tools.BaseSchemas
import app.treelune.core.ui.FieldValuesSaver
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.ui.*
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.utils.JsonUtils
import app.treelune.core.strings.Strings
import app.treelune.core.utils.LogManager
import app.treelune.core.utils.DateUtils
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.validation.SchemaValidator
import app.treelune.core.validation.ValidationResult
import app.treelune.core.fields.CustomFieldsInput
import app.treelune.core.fields.CustomFieldsDisplay
import app.treelune.tools.journal.utils.DateFormatUtils
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONArray

/**
 * Screen for viewing and editing a single journal entry
 *
 * Features:
 * - Consultation mode (readonly) with Edit button
 * - Edition mode with editable fields
 * - Date/time picker
 * - Title field
 * - Content field
 * - Cancel before the first save = auto-delete entry; cancel after it = reload the stored entry
 */
@Composable
fun JournalEntryScreen(
    entryId: String,
    toolInstanceId: String,
    isCreating: Boolean,  // true = entry just created with default values
    onNavigateBack: () -> Unit
) {
    LogManager.ui("JournalEntryScreen called - entryId=$entryId, isCreating=$isCreating")

    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val s = remember { Strings.`for`(tool = "journal", context = context) }
    val coroutineScope = rememberCoroutineScope()

    // UI states (temporary, don't survive rotation)
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    // Entry data states (survive rotation)
    var isEditing by rememberSaveable { mutableStateOf(isCreating) } // Start in edit mode if creating
    // True until the first save. isCreating is fixed for the screen's life, so it cannot say
    // whether a cancel discards a whole new entry or only the edits of a saved one.
    var isUnsaved by rememberSaveable { mutableStateOf(isCreating) }
    var title by rememberSaveable { mutableStateOf("") }
    var content by rememberSaveable { mutableStateOf("") }
    var timestamp by rememberSaveable { mutableStateOf(System.currentTimeMillis()) }

    // Custom fields values state (definitions loaded automatically by CustomFieldsInput/Display)
    var customFieldsValues by rememberSaveable(stateSaver = FieldValuesSaver) { mutableStateOf<Map<String, Any?>>(emptyMap()) }
    // The user's fields as stored, for a save to clear those emptied since
    // What its computed fields give (ComputedFields.shown), as the entry was last read
    var computed by remember { mutableStateOf<Map<String, Any?>>(emptyMap()) }
    var storedCustomFields by rememberSaveable(stateSaver = FieldValuesSaver) { mutableStateOf<Map<String, Any?>>(emptyMap()) }

    // The tool's config, reloaded, never saved: how the user's fields show
    var toolConfig by remember { mutableStateOf<org.json.JSONObject?>(null) }
    LaunchedEffect(toolInstanceId) {
        val result = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to toolInstanceId))
        if (!result.isSuccess) { errorMessage = result.error ?: s.shared("message_error_simple"); return@LaunchedEffect }
        @Suppress("UNCHECKED_CAST")
        toolConfig = JsonUtils.toJSONObject((result.data?.get("tool_instance") as Map<*, *>)["config"] as Map<String, Any?>)
    }

    // Date/time picker states
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }

    // Validation state
    var validationResult by remember { mutableStateOf(ValidationResult.success()) }

    // Reads the stored entry into the form: on opening, and on cancel to drop the edits
    suspend fun loadEntry(): Boolean {
        // Nothing is touched unless the read succeeds: a failed reload on cancel must leave
        // the open form as it was, since it can still be saved
        var loaded = false
        LogManager.ui("Loading journal entry: $entryId")
        val params = mapOf(
            "entry_id" to entryId
        )

        val result = coordinator.processUserAction("tool_data.get_single", params + (app.treelune.core.fields.ComputedFields.KEY to true))

        if (result?.isSuccess == true) {
            val entryData = result.data?.get("entry") as? Map<*, *>
            entryData?.let { data ->
                title = data["name"] as? String ?: ""
                // Milliseconds from the service, as stored. An entry with none keeps the
                // present moment, which is what a new entry starts from anyway.
                timestamp = (data["timestamp"] as? Number)?.toLong() ?: System.currentTimeMillis()

                // The service hands out an object; the string form stays at the database edge.
                @Suppress("UNCHECKED_CAST")
                val parsedData = (data["data"] as? Map<String, Any>) ?: emptyMap()

                content = parsedData["content"] as? String ?: ""

                // Load custom fields values
                @Suppress("UNCHECKED_CAST")
                customFieldsValues = (data["extra"] as? Map<String, Any?>) ?: emptyMap()
                storedCustomFields = customFieldsValues
                computed = app.treelune.core.fields.ComputedFields.shown(data)
                LogManager.ui("Loaded ${customFieldsValues.size} custom field values")

                LogManager.ui("Successfully loaded entry: title=$title")
                loaded = true
            }
        } else {
            errorMessage = s.tool("error_entry_load")
        }
        return loaded
    }

    // Load entry if not creating; a new entry starts from the current time
    val entryLoad = rememberLoadOnce(entryId, isCreating) {
        LogManager.ui("Loading entry: entryId=$entryId, isCreating=$isCreating")
        if (isCreating) {
            timestamp = System.currentTimeMillis()
            true
        } else {
            loadEntry()
        }
    }

    // Error message display
    errorMessage?.let { message ->
        LaunchedEffect(message) {
            UI.Toast(message, Duration.LONG)
            errorMessage = null
        }
    }

    // Validation function
    fun validateForm() {
        val toolType = ToolTypeManager.getToolType("journal")
        if (toolType != null) {
            // Build data structure like service expects
            // CRITICAL: data field is required by schema, and content must be present (even if empty)
            // to prevent SchemaValidator from filtering out the entire data map when it's empty
            val entryData = mutableMapOf<String, Any>(
                "tool_instance_id" to toolInstanceId,
                "tooltype" to "journal",
                "name" to title,
                "timestamp" to timestamp,
                "data" to mapOf(
                    "content" to content  // Always include content, even if empty string
                )
            )

            // Add custom fields if any (for validation)
            // A field left empty is null, not given: taken out, as the service does
            if (customFieldsValues.isNotEmpty()) {
                entryData["extra"] = app.treelune.core.utils.JsonNulls.withoutNullKeys(customFieldsValues)
            }

            LogManager.ui("Journal validation - entryData: $entryData")

            // Get schema WITH toolInstanceId to include custom fields definitions. A tool whose
            // custom fields cannot be read fails here, and says why rather than crash the screen.
            validationResult = try {
                SchemaValidator.validate(BaseSchemas.entrySchema(toolType, toolInstanceId, context), entryData, context)
            } catch (e: IllegalStateException) {
                ValidationResult.error(e.message ?: "Journal data schema unavailable")
            }

            LogManager.ui("Journal validation result: isValid=${validationResult.isValid}")
            if (!validationResult.isValid) {
                LogManager.ui("Journal validation error: ${validationResult.errorMessage}")
            }
        } else {
            validationResult = ValidationResult.error("Tool type 'journal' not found")
        }
    }

    // Save function
    val handleSave = {
        // Validate before saving
        validateForm()

        if (validationResult.isValid) {
            coroutineScope.launch {
                isSaving = true
                try {
                    val params = mutableMapOf<String, Any>(
                        "id" to entryId,
                        "tool_instance_id" to toolInstanceId,
                        "name" to title,
                        "timestamp" to timestamp,
                        "data" to JSONObject().apply {
                            put("content", content)
                        }
                    )

                    // The user's fields, those emptied sent as null to be cleared
                    params["extra"] = app.treelune.core.fields.extraForUpdate(storedCustomFields, customFieldsValues)

                    val result = coordinator.processUserAction("tool_data.update", params)
                    if (result?.isSuccess == true) {
                        LogManager.ui("Successfully saved journal entry")
                        // Back to consultation mode; the entry now exists as saved
                        storedCustomFields = customFieldsValues.filterValues { it != null }
                        isUnsaved = false
                        isEditing = false
                    } else {
                        errorMessage = s.tool("error_entry_save")
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LogManager.ui("Error during save: ${e.message}", "ERROR")
                    errorMessage = s.tool("error_entry_save")
                } finally {
                    isSaving = false
                }
            }
        } else {
            // Validation failed, show error
            errorMessage = validationResult.errorMessage ?: s.shared("message_validation_error_simple")
        }
    }

    // Cancel function
    val handleCancel = {
        if (isUnsaved) {
            // Delete entry automatically if cancelling creation
            coroutineScope.launch {
                val params = mapOf("id" to entryId)
                coordinator.processUserAction("tool_data.delete", params)
                LogManager.ui("Deleted journal entry on cancel: $entryId")
                onNavigateBack()
            }
        } else {
            // Back to consultation with what is stored, not what was typed. If the entry
            // cannot be read, the form stays open rather than showing the abandoned input.
            coroutineScope.launch {
                if (loadEntry()) isEditing = false
            }
        }
    }

    // The phone's Back as the arrow: while editing, it cancels, rather than leaving a new entry empty behind
    BackHandler(enabled = isEditing) { handleCancel() }

    // Early return for loading state
    if (entryLoad == LoadState.LOADING) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = UI.Space.L)
        ) {
            UI.Text(s.tool("loading_entry"), TextType.BODY)
        }
        return
    }

    // Main content
    Column(
        modifier = Modifier
            .fillMaxSize()
            // Opened in the tool's place, under the chat's button: its buttons stay out from under it
            .pageScroll()
            .padding(vertical = UI.Space.L),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        // Header (no right button - EDIT moved to bottom actions)
        UI.PageHeader(
            // A new entry is named by the button that opens it, an entry changed by « Edit »
            title = if (isCreating && isEditing) s.tool("tile_write") else if (isEditing) s.shared("action_edit") else title.ifBlank { s.tool("placeholder_untitled") },
            leftButton = ButtonAction.BACK,
            // While editing, Back is Cancel: a new entry never saved is deleted, a changed one read again
            onLeftClick = { if (isEditing) handleCancel() else onNavigateBack() }
        )

        if (isEditing) {
            // Edit mode: separate cards for each field

            // Date/time field
            UI.Card(type = CardType.DEFAULT) {
                Column(
                    modifier = Modifier.padding(UI.Space.L),
                    verticalArrangement = Arrangement.spacedBy(UI.Space.S)
                ) {
                    UI.Text(
                        text = s.tool("label_date_time"),
                        type = TextType.SUBTITLE
                    )

                    val formattedDate = remember(timestamp) {
                        DateFormatUtils.formatJournalDate(timestamp, context)
                    }

                    // Editable date/time (clickable to open pickers)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDatePicker = true }
                    ) {
                        UI.Text(
                            text = formattedDate,
                            type = TextType.BODY
                        )
                    }
                }
            }

            // Title field
            UI.Card(type = CardType.DEFAULT) {
                Column(
                    modifier = Modifier.padding(UI.Space.L),
                    verticalArrangement = Arrangement.spacedBy(UI.Space.S)
                ) {
                    UI.FormField(
                        label = s.shared(app.treelune.core.fields.CoreFields.TITLE_LABEL),
                        value = title,
                        onChange = { title = it },
                        fieldType = FieldType.TEXT,
                        required = true
                    )
                }
            }

            // Content field
            UI.Card(type = CardType.DEFAULT) {
                Column(
                    modifier = Modifier.padding(UI.Space.L),
                    verticalArrangement = Arrangement.spacedBy(UI.Space.S)
                ) {
                    UI.FormField(
                        label = s.tool("label_content"),
                        value = content,
                        onChange = { content = it },
                        fieldType = FieldType.TEXT_UNLIMITED,
                        required = false
                    )
                }
            }

            // Custom fields input (if any custom fields defined)
            // Custom fields (definitions loaded automatically from toolInstanceId)
            UI.Card(type = CardType.DEFAULT) {
                Column(
                    modifier = Modifier.padding(UI.Space.L),
                    verticalArrangement = Arrangement.spacedBy(UI.Space.S)
                ) {
                    CustomFieldsInput(
                        toolInstanceId = toolInstanceId,
                        values = customFieldsValues,
                        onValuesChange = { newValues ->
                            customFieldsValues = newValues
                            LogManager.ui("Custom fields values updated")
                        },
                        context = context,
                        newEntry = isCreating
                    )
                }
            }

            // Form actions
            UI.FormActions {
                UI.ActionButton(
                    action = ButtonAction.SAVE,
                    enabled = entryLoad == LoadState.LOADED,
                    onClick = { handleSave() }
                )

                UI.ActionButton(
                    action = ButtonAction.CANCEL,
                    onClick = { handleCancel() }
                )
            }
        } else {
            // Its gestures above it, under the page's title: a long entry keeps them in reach (back to top brings them back)
            app.treelune.core.ui.components.ButtonRow(align = Alignment.End) {
                // The entry as text: its date, its title, its content, then the user's fields
                UI.ActionButton(
                    action = ButtonAction.COPY,
                    display = ButtonDisplay.LABEL,
                    onClick = {
                        coroutineScope.launch {
                            UI.copy(context, app.treelune.core.fields.EntryText.of(
                                listOf(DateFormatUtils.formatJournalDate(timestamp, context), title, content), toolConfig, customFieldsValues, context))
                        }
                    }
                )

                UI.ActionButton(
                    action = ButtonAction.EDIT,
                    display = ButtonDisplay.LABEL,
                    onClick = { isEditing = true }
                )

                UI.ActionButton(
                    action = ButtonAction.DELETE,
                    display = ButtonDisplay.LABEL,
                    requireConfirmation = true,
                    confirmMessage = s.tool("confirm_delete_entry"),
                    onClick = {
                        coroutineScope.launch {
                            val params = mapOf("id" to entryId)
                            val result = coordinator.processUserAction("tool_data.delete", params)
                            if (result?.isSuccess == true) {
                                LogManager.ui("Successfully deleted journal entry: $entryId")
                                onNavigateBack()
                            } else {
                                errorMessage = s.tool("error_entry_delete")
                            }
                        }
                    }
                )
            }
            // Consultation mode: single card with all content (like JournalCard but full content)
            UI.Card(type = CardType.DEFAULT) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(UI.Space.L),
                    verticalArrangement = Arrangement.spacedBy(UI.Space.S)
                ) {
                    // Date/time
                    val formattedDate = remember(timestamp) {
                        DateFormatUtils.formatJournalDate(timestamp, context)
                    }
                    UI.Text(
                        text = formattedDate,
                        type = TextType.CAPTION
                    )

                    // Title and content, written by the user: a part of them can be selected
                    UI.Text(
                        text = title.ifBlank { s.tool("placeholder_untitled") },
                        type = TextType.SUBTITLE,
                        selectable = title.isNotBlank()
                    )

                    // Full content (no truncation), drawn from its markup
                    MarkupText(content, icons = false)

                    // Custom fields display (if any)
                    // Custom fields display (definitions loaded automatically from toolInstanceId)
                    Spacer(modifier = Modifier.height(UI.Space.L))
                    toolConfig?.let { config ->
                        CustomFieldsDisplay(
                            toolType = app.treelune.tools.journal.JournalToolType,
                            config = config,
                            values = customFieldsValues,
                            layout = app.treelune.core.fields.FieldsLayout.EXPANDED,
                            context = context,
                            computed = computed
                        )
                    }
                }
            }

        }
    }

    // Date picker dialog
    if (showDatePicker) {
        val currentDate = DateUtils.formatDateForDisplay(timestamp)
        UI.DatePicker(
            selectedDate = currentDate,
            today = DateUtils.calendarToday(),
            onDateSelected = { newDate ->
                // Update date part of timestamp, keep time part
                val currentTime = DateUtils.formatTimeForDisplay(timestamp)
                // Both halves were produced by DateUtils a line ago. If they cannot be read
                // back, the entry keeps the moment it had rather than jumping to now.
                DateUtils.combineDateTime(newDate, currentTime)?.let { timestamp = it }
                showDatePicker = false
                showTimePicker = true // Chain to time picker
            },
            onDismiss = { showDatePicker = false }
        )
    }

    // Time picker dialog
    if (showTimePicker) {
        val currentTime = DateUtils.formatTimeForDisplay(timestamp)
        UI.TimePicker(
            selectedTime = currentTime,
            onTimeSelected = { newTime ->
                // Update time part of timestamp, keep date part
                val currentDate = DateUtils.formatDateForDisplay(timestamp)
                DateUtils.combineDateTime(currentDate, newTime)?.let { timestamp = it }
                showTimePicker = false
            },
            onDismiss = { showTimePicker = false }
        )
    }
}
