package app.treelune.tools.tracking.ui

import app.treelune.core.ui.components.Beside
import app.treelune.core.ui.components.SideBySide
import app.treelune.core.ui.NullablePeriodSaver
import androidx.compose.runtime.saveable.rememberSaveable
import app.treelune.core.utils.LogManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.ui.*
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.tools.tracking.ui.components.TrackingEntryDialog
import app.treelune.tools.tracking.ui.components.TrackingEntryDraft
import app.treelune.tools.tracking.TrackingConfig
import app.treelune.tools.tracking.TrackingToolType
import app.treelune.core.fields.FieldContainer
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldValue
import app.treelune.core.fields.RunningDurations
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.strings.Strings
import app.treelune.core.utils.DateUtils
import app.treelune.core.ui.components.PeriodFilterType
import app.treelune.core.selection.Period
import app.treelune.core.selection.PeriodType
import app.treelune.core.ui.components.SinglePeriodSelector
import app.treelune.core.selection.normalizeTimestampWithConfig
import app.treelune.core.selection.getPeriodEndTimestamp
import kotlinx.coroutines.launch
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject
import java.util.*

/**
 * Creates current period with normalization according to configuration
 */
private fun createCurrentPeriod(type: PeriodType): Period {
    val now = System.currentTimeMillis()
    val normalizedTimestamp = normalizeTimestampWithConfig(now, type)
    return Period(normalizedTimestamp, type)
}

/**
 * The history of a Tracking tool: its entries over a chosen period, one card each, newest first,
 * each one edited or deleted from its card.
 */
@Composable
fun TrackingHistory(
    toolInstanceId: String,
    refreshTrigger: Int = 0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val coordinator = remember { Coordinator(context) }
    val s = remember { Strings.`for`(tool = "tracking", context = context) }
    
    // State
    // What each entry's computed fields give (ComputedFields.shown), by its id, beside the rows as stored
    var computed by app.treelune.core.ui.rememberShown<Map<String, Map<String, Any?>>>("page:${toolInstanceId}:computed") { emptyMap() }
    var trackingData by app.treelune.core.ui.rememberShown<List<ToolDataEntity>>("page:${toolInstanceId}:history") { emptyList() }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showEditDialog by rememberSaveable { mutableStateOf(false) }
    // The entry being edited is kept by id and resolved from the loaded data, so the edit
    // dialog survives a rotation
    var editingEntryId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingEntry = editingEntryId?.let { id -> trackingData.find { it.id == id } }
    
    // New filter system state
    var periodFilter by rememberSaveable { mutableStateOf(PeriodFilterType.DAY) }
    var currentPeriod by rememberSaveable(stateSaver = NullablePeriodSaver) { mutableStateOf<Period?>(null) }
    var entriesLimit by rememberSaveable { mutableStateOf(100) }
    
    // Pagination state
    var currentPage by rememberSaveable { mutableStateOf(1) }
    var totalEntries by remember { mutableStateOf(0) }
    var totalPages by remember { mutableStateOf(1) }
    
    // Tool instance config: the value's field and the user's fields are read from it
    var toolConfig by remember { mutableStateOf<JSONObject?>(null) }
    val valueField = remember(toolConfig) {
        toolConfig?.let { config -> TrackingToolType.getEntryFields(config, context).data.firstOrNull { it.definition.name == "value" }?.definition }
    }

    // Load tool instance config once
    LaunchedEffect(toolInstanceId) {
        val configResult = coordinator.processUserAction("tools.get", mapOf(
            "tool_instance_id" to toolInstanceId
        ))

        if (configResult.isSuccess) {
            val toolData = configResult.data?.get("tool_instance") as? Map<*, *>
            toolData?.let { data ->
                val configJson = JsonUtils.toJSONObject(data["config"] as? Map<String, Any?> ?: emptyMap())
                try {
                    toolConfig = configJson
                    LogManager.tracking("TrackingHistory - Loaded tool config")
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LogManager.tracking("Error parsing tool config: ${e.message}", "ERROR")
                }
            }
        }
    }

    // Load data. Run only by the LaunchedEffect below: a change of filter, page or refresh
    // cancels the load in flight, so two loads never race and flash the list in turn
    val loadData: suspend () -> Unit = {
        run {
            isLoading = true
            errorMessage = null
            
            try {
                // Prepare parameters according to period filter
                val params = mutableMapOf<String, Any>(
                    "tool_instance_id" to toolInstanceId,
                    "limit" to entriesLimit,
                    "page" to currentPage
                )
                
                // The period as a filter on timestamp, from its first millisecond to its last:
                // worked out in the app's timezone by the period functions, so a day lasts 23
                // or 25 hours when the clocks change instead of a fixed 24.
                if (periodFilter != PeriodFilterType.ALL) {
                    val period = currentPeriod!!
                    params["filters"] = listOf(
                        app.treelune.core.conditions.Conditions.onField("timestamp", ">=", period.timestamp),
                        app.treelune.core.conditions.Conditions.onField("timestamp", "<=", getPeriodEndTimestamp(period))
                    )
                }
                
                val result = coordinator.processUserAction("tool_data.get", params + (app.treelune.core.fields.ComputedFields.KEY to true))
                
                when {
                    result.isSuccess -> {
                        val entriesData = result.data?.get("entries") as? List<*> ?: emptyList<Any>()
                        val paginationData = result.data?.get("pagination") as? Map<*, *>
                        
                        // Update pagination data
                        paginationData?.let { pagination ->
                            totalPages = (pagination["total_pages"] as? Number)?.toInt() ?: 1
                            totalEntries = (pagination["total_entries"] as? Number)?.toInt() ?: 0
                            currentPage = (pagination["current_page"] as? Number)?.toInt() ?: 1
                        }
                        
                        computed = entriesData.filterIsInstance<Map<*, *>>().associate { (it["id"] as? String ?: "") to app.treelune.core.fields.ComputedFields.shown(it) }
                        trackingData = entriesData.mapNotNull { entryMap ->
                            if (entryMap is Map<*, *>) {
                                try {
                                    val entryId = entryMap["id"] as? String ?: ""
                                    
                                    // Milliseconds from the service, as stored. An entry
                                    // without one is skipped rather than shown at the present
                                    // moment, which would read as an entry recorded just now.
                                    val timestamp = (entryMap["timestamp"] as? Number)?.toLong()
                                        ?: return@mapNotNull null
                                    LogManager.tracking("Entry ${entryMap["id"]}: timestamp=$timestamp (${app.treelune.core.utils.DateTimeFormatter.formatForDisplay(timestamp, context)})")
                                    ToolDataEntity(
                                        id = entryId,
                                        toolInstanceId = entryMap["tool_instance_id"] as? String ?: "",
                                        tooltype = entryMap["tooltype"] as? String ?: "tracking",
                                        timestamp = timestamp,
                                        name = entryMap["name"] as? String,
                                        data = (entryMap["data"] as? Map<*, *>)?.let {
                                            JsonUtils.toJSONObject(it.entries.associate { (k, v) -> k.toString() to v }).toString()
                                        } ?: "{}",
                                        createdAt = (entryMap["created_at"] as? Number)?.toLong() ?: 0L,
                                        updatedAt = (entryMap["updated_at"] as? Number)?.toLong() ?: 0L,
                                        extra = (entryMap["extra"] as? Map<*, *>)?.let {
                                            JsonUtils.toJSONObject(it.entries.associate { (k, v) -> k.toString() to v }).toString()
                                        },
                                        state = (entryMap["state"] as? Map<*, *>)?.let {
                                            JsonUtils.toJSONObject(it.entries.associate { (k, v) -> k.toString() to v }).toString()
                                        }
                                    )
                                } catch (e: Exception) {
                                    LogManager.tracking("Failed to map entry", "ERROR", e)
                                    null
                                }
                            } else null
                        }
                    }
                    else -> {
                        errorMessage = result.error ?: s.shared("tools_error_loading")
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e // A newer load took over: not an error
            } catch (e: Exception) {
                errorMessage = s.shared("message_error").format(e.message ?: "")
            } finally {
                isLoading = false
            }
        }
    }
    
    // Update entry: its name, moment, value and unit, and the user's fields
    val updateEntry = { entryId: String, before: Map<String, Any?>, draft: TrackingEntryDraft ->
        scope.launch {
            try {
                val params = mutableMapOf<String, Any>(
                    "id" to entryId,
                    "name" to draft.name,
                    "timestamp" to draft.timestamp,
                    "data" to TrackingConfig.entryData(draft.value, draft.unit),
                    "extra" to app.treelune.core.fields.extraForUpdate(before, draft.extra)
                )
                val result = coordinator.processUserAction("tool_data.update", params)

                when {
                    result.isSuccess -> {
                        UI.Toast(s.tool("usage_entry_updated"), Duration.SHORT)
                        // The data change notification reloads the list
                    }
                    else -> {
                        UI.Toast(result.error ?: s.tool("error_entry_update"), Duration.LONG)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                UI.Toast(s.shared("message_error").format(e.message ?: ""), Duration.LONG)
            }
        }
    }
    
    // Delete entry
    val deleteEntry = { entryId: String ->
        scope.launch {
            try {
                val result = coordinator.processUserAction(
                    "tool_data.delete",
                    mapOf(
                        "tooltype" to "tracking",
                        "operation" to "delete",
                        "id" to entryId
                    )
                )
                
                when {
                    result.isSuccess -> {
                        UI.Toast(s.tool("usage_entry_deleted"), Duration.SHORT)
                        trackingData = trackingData.filter { it.id != entryId }
                    }
                    else -> {
                        UI.Toast(result.error ?: s.tool("error_entry_deletion"), Duration.LONG)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                UI.Toast(s.shared("message_error").format(e.message ?: ""), Duration.LONG)
            }
        }
    }
    
    // Initialize currentPeriod when first loaded
    if (currentPeriod == null) {
        currentPeriod = Period.now(PeriodType.DAY)
    }
    
    // Back to the first page when a filter changes
    OnChangedEffect("$periodFilter|$currentPeriod|$entriesLimit") { currentPage = 1 }
    
    // Load data on composition and when filters or pagination change
    var reloadCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(toolInstanceId, periodFilter, currentPeriod, entriesLimit, currentPage, refreshTrigger, reloadCount) {
        loadData()
    }
    
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        // Level 1: Global filters
        Row(
            horizontalArrangement = Arrangement.spacedBy(UI.Space.L),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            val periods = listOf(s.shared("period_all"), s.shared("period_hour"), s.shared("period_day"), s.shared("period_week"), s.shared("period_month"), s.shared("period_year"))
            val limits = listOf("10", "25", "100", "250", "1000")
            // Period filter dropdown
            SideBySide(modifier = Modifier.weight(1f), items = listOf(Beside(periods) {
                UI.FormSelection(
                    required = false,
                    label = "",
                    options = periods,
                    selected = when(periodFilter) {
                        PeriodFilterType.ALL -> s.shared("period_all")
                        PeriodFilterType.HOUR -> s.shared("period_hour")
                        PeriodFilterType.DAY -> s.shared("period_day")
                        PeriodFilterType.WEEK -> s.shared("period_week")
                        PeriodFilterType.MONTH -> s.shared("period_month")
                        PeriodFilterType.YEAR -> s.shared("period_year")
                    },
                    onSelect = { selection ->
                        periodFilter = when(selection) {
                            s.shared("period_all") -> PeriodFilterType.ALL
                            s.shared("period_hour") -> PeriodFilterType.HOUR
                            s.shared("period_day") -> PeriodFilterType.DAY
                            s.shared("period_week") -> PeriodFilterType.WEEK
                            s.shared("period_month") -> PeriodFilterType.MONTH
                            s.shared("period_year") -> PeriodFilterType.YEAR
                            else -> PeriodFilterType.DAY
                        }
                        // Update current period when filter changes
                        currentPeriod = when(periodFilter) {
                            PeriodFilterType.ALL -> createCurrentPeriod(PeriodType.DAY) // Default for ALL
                            PeriodFilterType.HOUR -> createCurrentPeriod(PeriodType.HOUR)
                            PeriodFilterType.DAY -> createCurrentPeriod(PeriodType.DAY)
                            PeriodFilterType.WEEK -> createCurrentPeriod(PeriodType.WEEK)
                            PeriodFilterType.MONTH -> createCurrentPeriod(PeriodType.MONTH)
                            PeriodFilterType.YEAR -> createCurrentPeriod(PeriodType.YEAR)
                        }
                    }
                )
            }, Beside(limits) {
                // Entries limit dropdown
                UI.FormSelection(
                    required = false,
                    label = "",
                    options = limits,
                    selected = entriesLimit.toString(),
                    onSelect = { selection -> 
                        entriesLimit = selection.toInt()
                    }
                )
            }))
            
            // Refresh button
            Box(contentAlignment = Alignment.Center) {
                // Stays in place while loading, only disabled: swapping it for a marker made
                // the row jump twice on every load
                UI.ActionButton(
                    action = ButtonAction.REFRESH,
                    display = ButtonDisplay.ICON,
                    enabled = !isLoading,
                    onClick = { reloadCount++ }
                )
            }
        }
        
        // Level 2: Period selector (hidden for ALL filter)
        if (periodFilter != PeriodFilterType.ALL) {
            SinglePeriodSelector(
                period = currentPeriod!!,
                onPeriodChange = { newPeriod ->
                    currentPeriod = newPeriod
                }
            )
        }
        
        // Error message
        if (errorMessage != null) {
            UI.Card(type = CardType.DEFAULT) {
                UI.Text(errorMessage!!, TextType.BODY)
            }
        }
        
        // Loading state
        if (isLoading && trackingData.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                UI.CenteredText(s.shared("tools_loading"), TextType.BODY)
            }
        }
        
        // Empty state
        if (!isLoading && trackingData.isEmpty() && errorMessage == null) {
            UI.Card(type = CardType.DEFAULT) {
                UI.Text(s.tool("usage_no_entries"), TextType.BODY)
            }
        }
        
        // One card per entry, not scrollable on its own (the page scrolls)
        Column(
            verticalArrangement = Arrangement.spacedBy(UI.Space.M)
        ) {
            trackingData.forEach { entry ->
                TrackingHistoryCard(
                    entry = entry,
                    computed = computed[entry.id].orEmpty(),
                    valueField = valueField,
                    config = toolConfig,
                    onEdit = {
                        editingEntryId = entry.id
                        showEditDialog = true
                    },
                    onDelete = { deleteEntry(entry.id) }
                )
            }
            
            // Pagination controls
            if (trackingData.isNotEmpty() && totalPages > 1) {
                Spacer(modifier = Modifier.height(UI.Space.S))
                UI.Pagination(
                    currentPage = currentPage,
                    totalPages = totalPages,
                    onPageChange = { newPage -> currentPage = newPage }
                )
            }
        }
        
        // Edit dialog
        if (showEditDialog && editingEntry != null && toolConfig != null) {
            val entry = editingEntry!!
            val data = JSONObject(entry.data)
            TrackingEntryDialog(
                config = toolConfig!!,
                title = s.tool("usage_dialog_edit_entry"),
                dialogType = DialogType.EDIT,
                initial = TrackingEntryDraft(
                    name = entry.name ?: "",
                    timestamp = entry.timestamp ?: System.currentTimeMillis(),
                    value = data.opt("value")?.let { if (it is org.json.JSONArray) JsonUtils.toList(it) else it },
                    unit = data.optString("unit").takeIf { it.isNotEmpty() },
                    extra = entry.extra?.let { JsonUtils.toMap(JSONObject(it)) } ?: emptyMap()
                ),
                nameEditable = true,
                offerShortcut = false,
                onConfirm = { draft ->
                    updateEntry(entry.id, entry.extra?.let { JsonUtils.toMap(JSONObject(it)) } ?: emptyMap(), draft)
                    showEditDialog = false
                    editingEntryId = null
                },
                onCancel = {
                    showEditDialog = false
                    editingEntryId = null
                }
            )
        }

    }
}

/**
 * One entry of the history as a card: its name and its value drawn by the value's field type,
 * with its unit (a running stopwatch shows the time so far); its moment, small; the user's fields;
 * then edit and delete. Every text wraps across the card's whole width, never cut.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackingHistoryCard(
    entry: ToolDataEntity,
    computed: Map<String, Any?>,
    valueField: FieldDefinition?,
    config: JSONObject?,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val data = remember(entry.data) { JSONObject(entry.data) }
    UI.Card(type = CardType.DEFAULT) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(UI.Space.M),
            verticalArrangement = Arrangement.spacedBy(UI.Space.XS)
        ) {
            // The name, then the value on the same line while it fits, below it otherwise
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(UI.Space.S),
                verticalArrangement = Arrangement.spacedBy(UI.Space.XS),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                entry.name?.takeIf { it.isNotBlank() }?.let { UI.Text(text = it, type = TextType.SUBTITLE) }
                if (valueField != null) {
                    val state = entry.state?.let { JSONObject(it) }
                    val stored = data.opt("value")?.let { if (it is org.json.JSONArray) JsonUtils.toList(it) else it }
                    val isRunning = RunningDurations.startedAt(state, FieldContainer.DATA, "value") != null
                    val shown = if (isRunning) {
                        RunningDurations.currentValue((stored as? Number)?.toLong(), state, FieldContainer.DATA, "value", System.currentTimeMillis())
                    } else stored
                    FieldValue(valueField, shown, context)
                    data.optString("unit").takeIf { it.isNotEmpty() }?.let { UI.Text(it, TextType.CAPTION) }
                    if (isRunning) UI.Text(Strings.`for`(tool = "tracking", context = context).tool("usage_timer_running"), TextType.CAPTION)
                }
            }

            UI.Text(
                text = app.treelune.core.utils.DateTimeFormatter.formatForDisplay(entry.timestamp ?: entry.createdAt, context),
                type = TextType.CAPTION
            )

            if (config != null) {
                app.treelune.core.fields.CustomFieldsDisplay(
                    toolType = TrackingToolType,
                    config = config,
                    values = entry.extra?.let { JsonUtils.toMap(JSONObject(it)) } ?: emptyMap(),
                    layout = app.treelune.core.fields.FieldsLayout.COMPACT,
                    context = context,
                    computed = computed
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(UI.Space.S, Alignment.End)
            ) {
                UI.ActionButton(action = ButtonAction.EDIT, display = ButtonDisplay.ICON, size = Size.S, onClick = onEdit)
                UI.ActionButton(
                    action = ButtonAction.DELETE,
                    display = ButtonDisplay.ICON,
                    size = Size.S,
                    requireConfirmation = true,
                    onClick = onDelete
                )
            }
        }
    }
}
