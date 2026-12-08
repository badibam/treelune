package app.treelune.core.tasks

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update

/**
 * A Task (docs/CORE.md, « Tasks »): steps the app runs itself, without an AI, in a zone, shown as a
 * tile of its group's section as a routine is. Its look, its group, its switch, its schedule and
 * what it does about missed runs are its settings (TaskSettings); its steps a list (TaskSteps).
 * It has no access of its own: running it takes using its zone, and an AI writes one only with
 * steps it could take itself (TaskService). Deleted with its zone by the zones service, as a
 * routine is: no foreign key ties it, a cascade the history of writes would not see.
 */
@Entity(tableName = "tasks", indices = [Index(value = ["zone_id"])])
data class TaskEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "zone_id") val zoneId: String,
    val name: String,
    val description: String?,
    @ColumnInfo(name = "icon_name") val iconName: String,
    @ColumnInfo(name = "icon_color") val iconColor: String?,
    val texture: String?,
    @ColumnInfo(name = "tile_size") val tileSize: String,
    /** The parts its tile shows (TileParts), a JSON array */
    @ColumnInfo(name = "tile_parts") val tileParts: String,
    val group: String?,
    @ColumnInfo(name = "grid_x") val gridX: Int,
    @ColumnInfo(name = "grid_y") val gridY: Int,
    @ColumnInfo(name = "is_enabled") val isEnabled: Boolean,
    /** ScheduleConfig as JSON; null for a Task run on demand alone */
    @ColumnInfo(name = "schedule_json") val scheduleJson: String?,
    /** TaskSettings.LIMITED or UNLIMITED with a schedule; null without */
    @ColumnInfo(name = "catch_up") val catchUp: String?,
    @ColumnInfo(name = "catch_up_window") val catchUpWindow: Long?,
    @ColumnInfo(name = "dismiss_older_instances") val dismissOlderInstances: Boolean,
    /** Which of its runs wait for the user once ended (RoutineSettings.NOTIFY_*) */
    @ColumnInfo(name = "notify_end") val notifyEnd: String,
    /** Its steps, TaskSteps' stored form */
    @ColumnInfo(name = "steps_json") val stepsJson: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /** What starts it beside its schedule, Triggers' stored form; null when nothing does */
    @ColumnInfo(name = "triggers_json") val triggersJson: String? = null,
    /** The event a run that ends well emits (EventPoints), its id; null for none */
    @ColumnInfo(name = "emit_event") val emitEvent: String? = null,
    /** Hidden from its page until the page shows its hidden tiles: placed in its section's hidden part, grid_x and grid_y counted there (docs/UI.md, « Hidden tiles »). */
    val hidden: Boolean = false
)

/**
 * One run of a Task: when it was asked and what for (its trigger, the instant its readings
 * resolve against), the step it stands at, what each step done gave, and where it stands. A run
 * waiting on a deferred API keeps the job it follows and when to ask again, and outlives the app.
 */
@Entity(
    tableName = "task_runs",
    foreignKeys = [ForeignKey(entity = TaskEntity::class, parentColumns = ["id"], childColumns = ["task_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["task_id"]), Index(value = ["state"]), Index(value = ["chain_id"])]
)
data class TaskRunEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "task_id") val taskId: String,
    /** TaskRun.Trigger's key: manual, scheduled, ai, entry */
    val trigger: String,
    /** The instant its readings resolve against: its occurrence's for a scheduled run, its start's otherwise */
    @ColumnInfo(name = "scheduled_at") val scheduledAt: Long,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "ended_at") val endedAt: Long?,
    /** TaskRun.State's key */
    val state: String,
    /** The index of the step it runs or waits on; the number of steps once done */
    val step: Int,
    /** What each step reached gave, TaskRun.StepResult's stored form, in their order */
    @ColumnInfo(name = "results_json") val resultsJson: String,
    /** While waiting: the API followed, the job's id, when to ask again, at what pace, until when */
    @ColumnInfo(name = "wait_json") val waitJson: String?,
    /** When the user read its end; null while it waits to be read */
    @ColumnInfo(name = "seen_at") val seenAt: Long?,
    /** The chain it continues (Chains): the id of the run that started it; null for a run that starts its own */
    @ColumnInfo(name = "chain_id") val chainId: String? = null,
    /** What a trigger gave it, TaskRun.Received's stored form; null for a run no trigger started */
    @ColumnInfo(name = "received_json") val receivedJson: String? = null
)

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE zone_id = :zoneId")
    suspend fun getByZone(zoneId: String): List<TaskEntity>

    @Query("SELECT * FROM tasks")
    suspend fun getAll(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun get(id: String): TaskEntity?

    @Insert
    suspend fun insert(task: TaskEntity)

    @Update
    suspend fun update(task: TaskEntity)

    @Query("UPDATE tasks SET grid_x = :gridX, grid_y = :gridY WHERE id = :id")
    suspend fun updatePosition(id: String, gridX: Int, gridY: Int)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun delete(id: String)
    @Query("SELECT * FROM task_runs WHERE id = :id")
    suspend fun getRun(id: String): TaskRunEntity?

    @Query("SELECT * FROM task_runs WHERE task_id = :taskId ORDER BY started_at DESC LIMIT :limit")
    suspend fun getRuns(taskId: String, limit: Int): List<TaskRunEntity>

    @Query("SELECT * FROM task_runs WHERE state IN (:states)")
    suspend fun getRunsIn(states: List<String>): List<TaskRunEntity>

    /** The last run of [taskId] its schedule started, whatever its end: where its next occurrence is searched from. */
    @Query("SELECT * FROM task_runs WHERE task_id = :taskId AND trigger = 'scheduled' ORDER BY scheduled_at DESC LIMIT 1")
    suspend fun getLastScheduledRun(taskId: String): TaskRunEntity?

    /** The oldest run of [taskId] asked while another went on: the next to start. */
    @Query("SELECT * FROM task_runs WHERE task_id = :taskId AND state = 'queued' ORDER BY started_at ASC LIMIT 1")
    suspend fun getNextQueued(taskId: String): TaskRunEntity?

    @Query("SELECT * FROM task_runs WHERE seen_at IS NULL AND ended_at IS NOT NULL")
    suspend fun getUnseenRuns(): List<TaskRunEntity>

    /** The Task runs of the chain [chainId] (Chains): the run it is named after, and those that continue it. */
    @Query("SELECT COUNT(*) FROM task_runs WHERE id = :chainId OR chain_id = :chainId")
    suspend fun countInChain(chainId: String): Int

    @Insert
    suspend fun insertRun(run: TaskRunEntity)

    @Update
    suspend fun updateRun(run: TaskRunEntity)

    @Query("UPDATE task_runs SET seen_at = :at WHERE id = :id AND seen_at IS NULL")
    suspend fun markSeen(id: String, at: Long)

    /** Every run of [taskId] over and not seen yet, seen at [at]; how many. */
    @Query("UPDATE task_runs SET seen_at = :at WHERE task_id = :taskId AND seen_at IS NULL AND ended_at IS NOT NULL")
    suspend fun markAllSeen(taskId: String, at: Long): Int
}
