package app.treelune.core.tasks

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.triggers.Triggers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A time of day placed in the app's day of an instant, as a step's input (docs/CORE.md, « Tasks »,
 * `{"day_at"}`): an evening noted with the hour a window closed, without a date, gives an entry
 * dated that hour on the evening's day, or the day before's; a time missing fails the step unless
 * a condition skips it; a time that is no time, or a day that is no moment of the run, is refused
 * when the Task is written.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StepDayAtTest {

    private lateinit var context: Context
    private lateinit var coordinator: Coordinator
    private lateinit var zoneId: String
    private lateinit var eveningId: String
    private lateinit var logId: String

    @Before
    fun setUp() = runBlocking {
        context = RuntimeEnvironment.getApplication()
        coordinator = Coordinator(context)
        zoneId = ok("zones.create", mapOf("name" to "Health"))["zone_id"] as String
        eveningId = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "notes", "config" to mapOf("name" to "Evening",
            "extra_fields" to listOf(mapOf("display_name" to "Closed", "type" to "TIME", "always_visible" to false)))))["tool_instance_id"] as String
        logId = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "notes", "config" to mapOf("name" to "Log")))["tool_instance_id"] as String
    }

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data!!
    }

    private val onEvening get() = mapOf(
        "kind" to Triggers.ENTRY_WRITTEN, "writes" to listOf("created"),
        "entries" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to eveningId), "filters" to emptyList<Any>())
    )

    /** The hour the window closed, placed in the day of the evening's date, [offset] days away. */
    private fun closed(offset: Int? = null) = mapOf(TaskSteps.DAY_AT to mapOf(
        TaskSteps.TIME to mapOf("received" to mapOf("field" to "extra.closed")),
        TaskSteps.FROM to mapOf("received" to mapOf("field" to "timestamp"))
    ) + (offset?.let { mapOf(TaskSteps.OFFSET to it) } ?: emptyMap()))

    private fun log(timestamp: Map<String, Any?>, vararg conditions: Map<String, Any?>) = mapOf(
        "kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to logId,
        "values" to mapOf("data.content" to mapOf("constant" to "closed"), "timestamp" to timestamp)
    ) + (if (conditions.isEmpty()) emptyMap() else mapOf(StepConditions.WHEN to conditions.toList()))

    private suspend fun task(vararg steps: Map<String, Any?>): String =
        ok("tasks.create", mapOf("zone_id" to zoneId, "name" to "File", "triggers" to listOf(onEvening), "steps" to steps.toList()))["task_id"] as String

    private val zone get() = app.treelune.core.utils.AppConfigManager.getDateTimeConfig().getZoneId()

    /** September [day], 2026, at [hour]:[minute] in the app's zone. */
    private fun at(day: Int, hour: Int, minute: Int) = java.time.LocalDateTime.of(2026, 9, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private suspend fun evening(closed: String?) {
        ok("tool_data.create", mapOf("tool_instance_id" to eveningId, "data" to mapOf("content" to "evening"), "timestamp" to at(15, 12, 0)) +
            (closed?.let { mapOf("extra" to mapOf("closed" to it)) } ?: emptyMap()))
    }

    private suspend fun logged(): List<Long> =
        (ok("tool_data.get", mapOf("tool_instance_id" to logId))["entries"] as List<*>).map { ((it as Map<*, *>)["timestamp"] as Number).toLong() }

    private suspend fun ended(taskId: String): TaskRunEntity {
        repeat(100) {
            val run = AppDatabase.getDatabase(context).taskDao().getRuns(taskId, 10).singleOrNull()
            if (run != null && TaskRun.State.of(run.state).ended) return run
            delay(50)
        }
        error("no run of $taskId ended")
    }

    @Test
    fun aTimeWithoutADate_datesTheEntry_onTheDayOfTheInstantReceived() = runBlocking {
        val taskId = task(log(closed()))
        evening("19:30")

        assertEquals(TaskRun.State.DONE.key, ended(taskId).state)
        assertEquals(listOf(at(15, 19, 30)), logged())
    }

    @Test
    fun anOffset_placesTheTime_soManyDaysAway() = runBlocking {
        val taskId = task(log(closed(offset = -1)))
        evening("19:30")

        assertEquals(TaskRun.State.DONE.key, ended(taskId).state)
        assertEquals(listOf(at(14, 19, 30)), logged())
    }

    @Test
    fun aTimeMissing_failsTheStep_unlessAConditionSkipsIt() = runBlocking {
        val failing = task(log(closed()))
        evening(null)
        assertEquals(TaskRun.State.FAILED.key, ended(failing).state)

        ok("tasks.delete", mapOf("task_id" to failing))
        val skipping = task(log(closed(), mapOf("left" to mapOf("received" to mapOf("field" to "extra.closed")), "op" to "present")))
        evening(null)
        assertTrue(TaskRun.results(ended(skipping).resultsJson).single().skipped != null)
        assertTrue(logged().isEmpty())
    }

    @Test
    fun aTimeThatIsNoTime_orADayThatIsNoMomentOfTheRun_isRefused() = runBlocking {
        fun create(placed: Map<String, Any?>) = runBlocking {
            coordinator.processUserAction("tasks.create", mapOf("zone_id" to zoneId, "name" to "File", "triggers" to listOf(onEvening),
                "steps" to listOf(log(mapOf(TaskSteps.DAY_AT to placed)))))
        }
        val from = mapOf("received" to mapOf("field" to "timestamp"))
        assertFalse(create(mapOf(TaskSteps.TIME to mapOf("received" to mapOf("field" to "timestamp")), TaskSteps.FROM to from)).isSuccess)
        assertFalse(create(mapOf(TaskSteps.TIME to mapOf("constant" to "7 pm"), TaskSteps.FROM to from)).isSuccess)
        assertFalse(create(mapOf(TaskSteps.TIME to mapOf("constant" to "19:00"), TaskSteps.FROM to mapOf("constant" to 0))).isSuccess)
        assertFalse(create(mapOf(TaskSteps.TIME to mapOf("constant" to "19:00"), TaskSteps.FROM to from, TaskSteps.OFFSET to 1.5)).isSuccess)
        assertTrue(create(mapOf(TaskSteps.TIME to mapOf("constant" to "19:00"), TaskSteps.FROM to from)).isSuccess)
    }
}
