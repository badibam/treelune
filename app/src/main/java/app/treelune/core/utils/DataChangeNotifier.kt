package app.treelune.core.utils

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Data Change Notifier - singleton for notifying UI of data changes
 *
 * Emits events when data is modified (by AI or by user) so that UI screens
 * can automatically reload their data without manual refresh.
 *
 * Uses SharedFlow instead of StateFlow because:
 * - We want to emit events (actions), not maintain state
 * - Multiple screens can observe the same flow independently
 * - Events are not replayed to new subscribers (no "initial state" needed)
 *
 * Usage in UI screens:
 * ```kotlin
 * LaunchedEffect(Unit) {
 *     DataChangeNotifier.changes.collect { event ->
 *         when (event) {
 *             is DataChangeEvent.ZonesChanged -> reloadZones()
 *             is DataChangeEvent.ToolsChanged -> if (event.zoneId == currentZoneId) reloadTools()
 *             is DataChangeEvent.ToolDataChanged -> if (event.toolInstanceId == currentToolId) reloadData()
 *         }
 *     }
 * }
 * ```
 */
object DataChangeNotifier {

    // SharedFlow for data change events
    // replay = 0: no replay (events are fire-and-forget)
    // extraBufferCapacity = 10: buffer up to 10 events if no active collectors
    private val _changes = MutableSharedFlow<DataChangeEvent>(
        replay = 0,
        extraBufferCapacity = 10
    )
    val changes: SharedFlow<DataChangeEvent> = _changes.asSharedFlow()

    private val writes = java.util.concurrent.atomic.AtomicLong()

    /**
     * How many changes of what a reading reads were told so far (entries, tools, variables, zones,
     * settings): the same number at two moments, nothing was written between them.
     */
    val written: Long get() = writes.get()

    private fun tell(event: DataChangeEvent) {
        when (event) {
            is DataChangeEvent.ToolDataChanged, is DataChangeEvent.ToolsChanged, DataChangeEvent.VariablesChanged,
            DataChangeEvent.ZonesChanged, DataChangeEvent.AppConfigChanged -> writes.incrementAndGet()
            DataChangeEvent.IdentitiesChanged, is DataChangeEvent.TaskRunChanged, is DataChangeEvent.AISessionsChanged, is DataChangeEvent.BackgroundsChanged -> Unit
        }
        _changes.tryEmit(event)
    }

    /**
     * Notify that zones have changed (created, updated, deleted)
     * Triggers MainScreen reload
     */
    fun notifyZonesChanged() {
        LogManager.coordination("DataChangeNotifier: zones changed", "DEBUG")
        tell(DataChangeEvent.ZonesChanged)
    }

    /**
     * Notify that tools in a zone have changed (created, updated, deleted)
     * Triggers ZoneScreen reload for the specific zone
     *
     * @param zoneId ID of the zone whose tools changed
     */
    fun notifyToolsChanged(zoneId: String) {
        LogManager.coordination("DataChangeNotifier: tools changed in zone $zoneId", "DEBUG")
        tell(DataChangeEvent.ToolsChanged(zoneId))
    }

    /**
     * Notify that data in a tool instance has changed (created, updated, deleted)
     * Triggers UsageScreen reload for the specific tool instance
     *
     * @param toolInstanceId ID of the tool instance whose data changed
     * @param zoneId ID of the zone containing the tool (for context)
     */
    fun notifyToolDataChanged(toolInstanceId: String, zoneId: String) {
        LogManager.coordination("DataChangeNotifier: data changed in tool $toolInstanceId (zone $zoneId)", "DEBUG")
        tell(DataChangeEvent.ToolDataChanged(toolInstanceId, zoneId))
    }

    /**
     * Notify that variables have changed (created, updated, deleted). Any of them may read
     * another, in any zone: every screen showing variables rereads them.
     */
    fun notifyVariablesChanged() {
        LogManager.coordination("DataChangeNotifier: variables changed", "DEBUG")
        tell(DataChangeEvent.VariablesChanged)
    }

    /** Notify that the identities have changed (created, updated, imported, deleted): their screens reread them. */
    fun notifyIdentitiesChanged() {
        LogManager.coordination("DataChangeNotifier: identities changed", "DEBUG")
        tell(DataChangeEvent.IdentitiesChanged)
    }

    /**
     * Notify app configuration changed
     * Triggers settings screens reload
     */
    fun notifyAppConfigChanged() {
        LogManager.coordination("DataChangeNotifier: app config changed", "DEBUG")
        tell(DataChangeEvent.AppConfigChanged)
    }

    /** Notify that a Task's run moved on (a step done, a job asked about): its screen reads it again. */
    fun notifyTaskRunChanged(runId: String) {
        LogManager.coordination("DataChangeNotifier: task run $runId changed", "DEBUG")
        tell(DataChangeEvent.TaskRunChanged(runId))
    }

    /** Notify that a background changed (what it holds, its base values, its programs), [owner]'s, or every one when null: the tiles draw it again. */
    fun notifyBackgroundsChanged(owner: String? = null) {
        LogManager.coordination("DataChangeNotifier: background ${owner ?: "all"} changed", "DEBUG")
        tell(DataChangeEvent.BackgroundsChanged(owner))
    }

    /**
     * Notify that AI sessions have changed (created, updated, completed)
     * Triggers RoutineScreen reload for the specific routine or all routines
     *
     * @param routineId ID of the routine whose sessions changed, or null for all routines
     */
    fun notifyAISessionsChanged(routineId: String? = null) {
        LogManager.coordination("DataChangeNotifier: AI sessions changed for routine ${routineId ?: "all"}", "DEBUG")
        tell(DataChangeEvent.AISessionsChanged(routineId))
    }
}

/**
 * Data change events
 * Sealed class for type-safe event handling
 */
sealed class DataChangeEvent {
    /**
     * Zones have changed (any CRUD operation on zones)
     */
    object ZonesChanged : DataChangeEvent()

    /**
     * Tools in a specific zone have changed
     * @param zoneId ID of the zone whose tools changed
     */
    data class ToolsChanged(val zoneId: String) : DataChangeEvent()

    /**
     * Data in a specific tool instance has changed
     * @param toolInstanceId ID of the tool instance whose data changed
     * @param zoneId ID of the zone containing the tool (for context)
     */
    data class ToolDataChanged(val toolInstanceId: String, val zoneId: String) : DataChangeEvent()

    /**
     * App configuration has changed
     */
    object AppConfigChanged : DataChangeEvent()

    /** Variables have changed, in any zone */
    object VariablesChanged : DataChangeEvent()

    /** The identities have changed */
    object IdentitiesChanged : DataChangeEvent()

    /** A background changed, [owner]'s, or every one when null (BackgroundService) */
    data class BackgroundsChanged(val owner: String?) : DataChangeEvent()

    /** A Task's run moved on, between its start and its end, which say ZonesChanged */
    data class TaskRunChanged(val runId: String) : DataChangeEvent()

    /**
     * AI sessions have changed (created, updated, completed)
     * @param routineId ID of the routine whose sessions changed, or null for all routines
     */
    data class AISessionsChanged(val routineId: String?) : DataChangeEvent()

    /**
     * Whether this may change what a reader of other tools shows: a chart, a Path, a Study tool.
     * Such a reader reads again at any of these rather than sorting by what it reads, so that a
     * source it forgot cannot leave it stale.
     */
    fun mayChangeReadings(): Boolean = this is ToolDataChanged || this is ToolsChanged || this == VariablesChanged
}
