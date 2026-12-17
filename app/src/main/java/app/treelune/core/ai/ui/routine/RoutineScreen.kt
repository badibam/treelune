package app.treelune.core.ai.ui.routine

import app.treelune.core.selection.PeriodType
import app.treelune.core.ui.pageScroll
import app.treelune.core.selection.Period
import app.treelune.core.selection.normalizeTimestampWithConfig
import app.treelune.core.selection.getPeriodEndTimestamp
import app.treelune.core.ui.NullablePeriodSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.ai.data.SessionType
import app.treelune.core.ai.domain.Phase
import app.treelune.core.ai.orchestration.AIOrchestrator
import app.treelune.core.commands.CommandStatus
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.strings.Strings
import app.treelune.core.ui.*
import app.treelune.core.ui.components.*
import app.treelune.core.utils.AppConfigManager
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.DataChangeEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * RoutineScreen - A routine's page: what its tile does, then its execution history
 *
 * Shows:
 * - Routine name in header
 * - Its invitation to a conversation while it waits, to open or to ignore
 * - Its state, its switch and its buttons, whatever its tile's mode shows of them (RoutineTile):
 *   run it (cancel while queued), a conversation with its message, its settings, its message to edit
 * - Filters: period type + limit + refresh
 * - Period selector (if not ALL)
 * - List of ExecutionCard with pagination
 * - Real-time updates via DataChangeNotifier and AIOrchestrator.currentState
 *
 * Navigation:
 * - BACK button returns to previous screen
 * - VIEW button on ExecutionCard navigates to detail screen
 *
 * Usage: opened by a routine's tile, or its history button
 */
@Composable
fun RoutineScreen(
    routineId: String,
    onName: (String) -> Unit,
    onNavigateBack: () -> Unit,
    onNavigateToExecution: (sessionId: String) -> Unit
) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val coordinator = remember { Coordinator(context) }
    val scope = rememberCoroutineScope()

    // States
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Routine metadata (simple data, not full Routine object)
    var routineName by app.treelune.core.ui.rememberShown<String?>("page:routine:$routineId:name") { null }
    // The routine itself, for what its tile does, and as the service gives it, for its conditions' judgements
    var routine by app.treelune.core.ui.rememberShown<app.treelune.core.ai.data.Routine?>("page:routine:$routineId:routine") { null }
    var routineMap by app.treelune.core.ui.rememberShown<Map<String, Any>?>("page:routine:$routineId:map") { null }
    val actions = rememberRoutineActions { errorMessage = it }

    // Execution list
    var sessions by app.treelune.core.ui.rememberShown<List<ExecutionSummary>>("page:routine:$routineId:sessions") { emptyList() }
    var currentPage by rememberSaveable { mutableStateOf(1) }
    var totalPages by app.treelune.core.ui.rememberShown("page:routine:$routineId:pages") { 1 }
    var totalEntries by remember { mutableStateOf(0) }
    // Its runs that wait, on every page and in every period
    var waitingRuns by remember { mutableStateOf(0) }

    // Filters
    var periodFilter by rememberSaveable { mutableStateOf(PeriodFilterType.ALL) }
    var currentPeriod by rememberSaveable(stateSaver = NullablePeriodSaver) { mutableStateOf<Period?>(null) }
    var entriesLimit by rememberSaveable { mutableStateOf(25) }
    var refreshTrigger by remember { mutableStateOf(0) }

    // Helper to create Period for current time
    fun createCurrentPeriod(periodType: PeriodType): Period {
        return Period(
            timestamp = normalizeTimestampWithConfig(
                timestamp = System.currentTimeMillis(),
                type = periodType
            ),
            type = periodType
        )
    }

    // Initialize currentPeriod with DAY by default
    LaunchedEffect(Unit) {
        if (currentPeriod == null) currentPeriod = createCurrentPeriod(PeriodType.DAY)
    }

    // Load routine metadata and next execution
    suspend fun loadRoutineMetadata() {
        // Load routine
        val result = withContext(Dispatchers.IO) {
            coordinator.processUserAction("routines.get", mapOf("routine_id" to routineId))
        }

        // Update states (automatically on Main thread from LaunchedEffect)
        if (result.status == CommandStatus.SUCCESS) {
            val data = result.data
            if (data != null) {
                // Service returns data under "routine" key
                @Suppress("UNCHECKED_CAST")
                val found = data["routine"] as? Map<String, Any>
                if (found != null) {
                    routineName = found["name"] as? String
                    // The routine's place named by it, for the breadcrumb
                    routineName?.let(onName)
                    routine = app.treelune.core.ai.data.Routine.fromResult(found)
                    routineMap = found
                } else {
                    errorMessage = s.shared("error_routine_load_failed")
                }
            } else {
                errorMessage = s.shared("error_routine_load_failed")
            }
        } else {
            errorMessage = result.error ?: s.shared("error_routine_load_failed")
        }
    }

    // Load execution sessions
    suspend fun loadSessions() {
        isLoading = true
        errorMessage = null

        withContext(Dispatchers.IO) {
            // Calculate period boundaries if not ALL
            val startTime: Long? = if (periodFilter != PeriodFilterType.ALL && currentPeriod != null) {
                currentPeriod!!.timestamp
            } else null

            val endTime: Long? = if (periodFilter != PeriodFilterType.ALL && currentPeriod != null) {
                getPeriodEndTimestamp(currentPeriod!!)
            } else null

            // Build params
            val params = mutableMapOf<String, Any>(
                "routine_id" to routineId,
                "limit" to entriesLimit,
                "page" to currentPage
            )
            if (startTime != null) params["start_time"] = startTime
            if (endTime != null) params["end_time"] = endTime

            // Call service
            val result = coordinator.processUserAction("ai_sessions.list_sessions_for_routine", params)

            if (result.status == CommandStatus.SUCCESS) {
                val data = result.data
                if (data != null) {
                    // Parse sessions
                    @Suppress("UNCHECKED_CAST")
                    val sessionsList = data["sessions"] as? List<Map<String, Any>> ?: emptyList()

                    sessions = sessionsList.map { sessionMap ->
                        // Parse tokens JSON
                        // Parse phase
                        val phaseStr = sessionMap["phase"] as? String ?: "IDLE"
                        val phase = try {
                            Phase.valueOf(phaseStr)
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Phase.IDLE
                        }

                        // Calculate duration
                        val createdAtValue = sessionMap["created_at"] as? Long ?: 0L
                        val lastActivity = sessionMap["last_activity"] as? Long ?: createdAtValue
                        val duration = lastActivity - createdAtValue

                        ExecutionSummary(
                            sessionId = sessionMap["id"] as String,
                            // A run started by hand or by a trigger was planned for nothing: its card says what started it
                            scheduledExecutionTime = (sessionMap["scheduled_execution_time"] as? Long)
                                .takeIf { sessionMap["triggered_by"] == app.treelune.core.ai.data.ExecutionTrigger.SCHEDULED.name },
                            trigger = (sessionMap["triggered_by"] as? String)?.let { name ->
                                app.treelune.core.ai.data.ExecutionTrigger.entries.firstOrNull { it.name == name }
                            },
                            createdAt = createdAtValue,
                            phase = phase,
                            endReason = sessionMap["end_reason"] as? String,
                            duration = duration,
                            totalRoundtrips = sessionMap["total_roundtrips"] as? Int ?: 0,
                            totalTokens = sessionMap["total_tokens"] as? Int ?: 0,
                            cost = sessionMap["total_cost"] as? Double ?: 0.0,
                            costIsLowerBound = sessionMap["cost_is_lower_bound"] as? Boolean ?: false,
                            summary = sessionMap["summary"] as? String,
                            waits = sessionMap["waits"] as Boolean
                        )
                    }

                    waitingRuns = (data["waiting"] as Number).toInt()

                    // Parse pagination
                    @Suppress("UNCHECKED_CAST")
                    val pagination = data["pagination"] as? Map<String, Any>
                    if (pagination != null) {
                        currentPage = pagination["current_page"] as? Int ?: 1
                        totalPages = pagination["total_pages"] as? Int ?: 1
                        totalEntries = pagination["total_entries"] as? Int ?: 0
                    }
                }
            } else {
                errorMessage = result.error ?: s.shared("error_load_failed")
                sessions = emptyList()
            }
        }

        isLoading = false

        // After loading, check if current page is now invalid (happens after deletion)
        // If we're on a page that no longer exists, go back to the last valid page
        if (totalPages > 0 && currentPage > totalPages) {
            currentPage = totalPages
            // Reload will trigger automatically via LaunchedEffect on currentPage change
        }
    }

    // Back to the first page when a filter changes
    OnChangedEffect("$periodFilter|$currentPeriod|$entriesLimit") { currentPage = 1 }

    // Load routine metadata on first load, and again when a routine changes (switched, renamed)
    LaunchedEffect(routineId) {
        loadRoutineMetadata()
        DataChangeNotifier.changes.collect { event ->
            // Its invitation made or answered comes with the sessions' changes
            if (event is DataChangeEvent.ZonesChanged ||
                event is DataChangeEvent.AISessionsChanged && (event.routineId == null || event.routineId == routineId)) loadRoutineMetadata()
        }
    }

    // Load sessions when filters/pagination change
    LaunchedEffect(routineId, periodFilter, currentPeriod, entriesLimit, currentPage, refreshTrigger) {
        if (currentPeriod != null || periodFilter == PeriodFilterType.ALL) {
            loadSessions()
        }
    }

    // Real-time updates - Listen to DataChangeNotifier for session changes
    LaunchedEffect(routineId) {
        DataChangeNotifier.changes.collect { event ->
            when (event) {
                is DataChangeEvent.AISessionsChanged -> {
                    if (event.routineId == null || event.routineId == routineId) {
                        refreshTrigger++
                    }
                }
                else -> {} // Ignore other events
            }
        }
    }

    // Real-time updates - Observe current AI state for active session highlighting
    val aiState by AIOrchestrator.currentState.collectAsState()

    // Show error toast
    LaunchedEffect(errorMessage) {
        if (errorMessage != null) {
            UI.Toast(errorMessage!!)
            errorMessage = null
        }
    }

    // UI
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pageScroll()
            .padding(vertical = UI.Space.L),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        // Header
        // Its config behind the gear, once the routine is read
        UI.PageHeader(
            title = routineName ?: s.shared("tools_loading"),
            subtitle = s.shared("routine_display_name"),
            leftButton = ButtonAction.BACK,
            rightButton = if (routine != null) ButtonAction.CONFIGURE else null,
            onLeftClick = onNavigateBack,
            onRightClick = { routine?.let { actions.configure(it) } }
        )

        // What its tile's mark says when an invitation waits, and the two ways to answer it
        routine?.takeIf { routineMap?.get("invitation_waiting") == true }?.let { routine ->
            InvitationCard(routine, (routineMap?.get("invited_for") as? Number)?.toLong(), actions, s)
        }

        // What its tile does, all of it whatever its tile's mode: its state and switch, its
        // buttons but the one to this page, which is its history
        routine?.let { routine ->
            val state = rememberRoutineState(routine)
            UI.Card(type = CardType.DEFAULT) {
                Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                    RoutineStateLine(routine, state, actions, withProblem = true)
                    app.treelune.core.triggers.ui.ConditionJudgementLines(app.treelune.core.triggers.ui.ConditionJudgementLine.list(routineMap?.get("condition_judgements")))
                    RoutineButtons(routine, state, actions, toPage = false)
                }
            }
        }

        // Filters row
        Row(
            horizontalArrangement = Arrangement.spacedBy(UI.Space.L),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            // Period filter dropdown
            Box(modifier = Modifier.weight(1f)) {
                UI.FormSelection(
                    required = false,
                    label = "",
                    options = listOf(
                        s.shared("period_all"),
                        s.shared("period_hour"),
                        s.shared("period_day"),
                        s.shared("period_week"),
                        s.shared("period_month"),
                        s.shared("period_year")
                    ),
                    selected = when (periodFilter) {
                        PeriodFilterType.ALL -> s.shared("period_all")
                        PeriodFilterType.HOUR -> s.shared("period_hour")
                        PeriodFilterType.DAY -> s.shared("period_day")
                        PeriodFilterType.WEEK -> s.shared("period_week")
                        PeriodFilterType.MONTH -> s.shared("period_month")
                        PeriodFilterType.YEAR -> s.shared("period_year")
                    },
                    onSelect = { selection ->
                        periodFilter = when (selection) {
                            s.shared("period_all") -> PeriodFilterType.ALL
                            s.shared("period_hour") -> PeriodFilterType.HOUR
                            s.shared("period_day") -> PeriodFilterType.DAY
                            s.shared("period_week") -> PeriodFilterType.WEEK
                            s.shared("period_month") -> PeriodFilterType.MONTH
                            s.shared("period_year") -> PeriodFilterType.YEAR
                            else -> PeriodFilterType.DAY
                        }
                        // Update current period when filter changes
                        if (periodFilter != PeriodFilterType.ALL) {
                            currentPeriod = when (periodFilter) {
                                PeriodFilterType.HOUR -> createCurrentPeriod(PeriodType.HOUR)
                                PeriodFilterType.DAY -> createCurrentPeriod(PeriodType.DAY)
                                PeriodFilterType.WEEK -> createCurrentPeriod(PeriodType.WEEK)
                                PeriodFilterType.MONTH -> createCurrentPeriod(PeriodType.MONTH)
                                PeriodFilterType.YEAR -> createCurrentPeriod(PeriodType.YEAR)
                                PeriodFilterType.ALL -> createCurrentPeriod(PeriodType.DAY) // Fallback
                            }
                        }
                        // Force reload when period type changes
                        scope.launch { loadSessions() }
                    }
                )
            }

            // Entries limit dropdown
            Box(modifier = Modifier.weight(1f)) {
                UI.FormSelection(
                    required = false,
                    label = "",
                    options = listOf("10", "25", "100", "250", "1000"),
                    selected = entriesLimit.toString(),
                    onSelect = { selection ->
                        entriesLimit = selection.toInt()
                        // Force reload when limit changes
                        scope.launch { loadSessions() }
                    }
                )
            }

            // Refresh button
            Box(contentAlignment = Alignment.Center) {
                if (!isLoading) {
                    UI.ActionButton(
                        action = ButtonAction.REFRESH,
                        display = ButtonDisplay.ICON,
                        onClick = { scope.launch { loadSessions() } }
                    )
                } else {
                    UI.CenteredText("...", TextType.BODY)
                }
            }
        }

        // Period selector (hidden for ALL filter)
        if (periodFilter != PeriodFilterType.ALL && currentPeriod != null) {
            SinglePeriodSelector(
                period = currentPeriod!!,
                onPeriodChange = { newPeriod ->
                    currentPeriod = newPeriod
                    // Force reload even if period value is the same (user navigated away and back)
                    scope.launch { loadSessions() }
                }
            )
        }

        // Loading state
        if (isLoading && sessions.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(UI.Space.L),
                contentAlignment = Alignment.Center
            ) {
                UI.CenteredText(s.shared("tools_loading"), TextType.BODY)
            }
        }

        // Empty state
        if (!isLoading && sessions.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(UI.Space.L),
                contentAlignment = Alignment.Center
            ) {
                UI.CenteredText(s.shared("routine_no_executions"), TextType.BODY)
            }
        }

        // Several runs waiting: seen at once, without opening each
        if (waitingRuns >= 2) {
            UI.Button(type = ButtonType.DEFAULT, onClick = {
                scope.launch {
                    val result = coordinator.processUserAction("ai_sessions.seen_all", mapOf("routine_id" to routineId))
                    if (result.status == CommandStatus.SUCCESS) UI.Toast(s.shared("runs_marked_seen").format((result.data?.get("seen") as Number).toInt()))
                    else errorMessage = result.error ?: s.shared("message_error_simple")
                }
            }) { UI.Text(s.shared("runs_mark_all_seen").format(waitingRuns), TextType.LABEL) }
        }

        // Execution list
        if (sessions.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(UI.Space.M)
            ) {
                sessions.forEach { session ->
                    // Check if this session is currently active
                    val isActive = aiState.sessionType == SessionType.ROUTINE_RUN &&
                                   aiState.sessionId == session.sessionId

                    // If active, use live phase from aiState for real-time updates
                    val livePhase = if (isActive) aiState.phase else null

                    ExecutionCard(
                        sessionId = session.sessionId,
                        scheduledExecutionTime = session.scheduledExecutionTime,
                        trigger = session.trigger,
                        createdAt = session.createdAt,
                        phase = session.phase,
                        endReason = session.endReason,
                        duration = session.duration,
                        totalRoundtrips = session.totalRoundtrips,
                        totalTokens = session.totalTokens,
                        cost = session.cost,
                        costIsLowerBound = session.costIsLowerBound,
                        livePhase = livePhase,
                        summary = session.summary,
                        waits = session.waits,
                        onSeen = {
                            scope.launch {
                                val result = coordinator.processUserAction("ai_sessions.seen", mapOf("session_id" to session.sessionId))
                                if (result.status != CommandStatus.SUCCESS) errorMessage = result.error ?: s.shared("message_error_simple")
                            }
                        },
                        onViewClick = { onNavigateToExecution(session.sessionId) }
                    )
                }

                // Pagination
                if (totalPages > 1) {
                    UI.Pagination(
                        currentPage = currentPage,
                        totalPages = totalPages,
                        onPageChange = { newPage -> currentPage = newPage }
                    )
                }
            }
        }
    }
}

/**
 * Data class for execution summary display
 */
data class ExecutionSummary(
    val sessionId: String,
    val scheduledExecutionTime: Long?,
    val trigger: app.treelune.core.ai.data.ExecutionTrigger?, // What started it; null on a run older than the column
    val createdAt: Long,
    val phase: Phase,
    val endReason: String?,
    val duration: Long,
    val totalRoundtrips: Int,
    val totalTokens: Int,
    val cost: Double,
    val costIsLowerBound: Boolean, // Some calls have an unknown cost: cost only covers the others
    val summary: String?,          // What its AI said of the run (RunEnd)
    val waits: Boolean             // Over and not yet read (docs/AI.md, « Summary of the run »)
)

/**
 * The invitation of [routine] that waits (RoutineInvitations): open its conversation, or ignore it.
 * Its time is said for a routine that its schedule alone starts: [invitedFor] is the last planned
 * occurrence, which an invitation made by a trigger leaves as it was.
 */
@Composable
private fun InvitationCard(routine: app.treelune.core.ai.data.Routine, invitedFor: Long?, actions: RoutineActions, s: app.treelune.core.strings.StringsContext) {
    val planned = invitedFor?.takeIf { routine.schedule != null && routine.triggers == 0 }
    UI.Card(type = CardType.DEFAULT) {
        Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            UI.Text(
                if (planned == null) s.shared("routine_invitation_waits")
                else s.shared("routine_invitation_waits_since").format(app.treelune.core.utils.DateUtils.format(planned, "EEE d MMM"), app.treelune.core.utils.DateUtils.formatTimeForDisplay(planned)),
                TextType.BODY
            )
            ButtonRow {
                UI.Button(type = ButtonType.PRIMARY, onClick = { actions.chat(routine) }) { UI.Text(s.shared("routine_invitation_open"), TextType.LABEL) }
                UI.Button(type = ButtonType.DEFAULT, onClick = { actions.ignoreInvitation(routine) }) { UI.Text(s.shared("routine_invitation_ignore"), TextType.LABEL) }
            }
        }
    }
}
