package app.treelune.core.tasks

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.utils.JsonUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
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
 * A value drawn at random as a step's input (docs/CORE.md, « Tasks », `{"draw"}`): written in the
 * entry and kept by the run's result, the same one; refused where nothing is drawn, a text or a
 * condition; its bounds and its step read in ISO 8601 facing the AI.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StepDrawTest {

    private lateinit var context: Context
    private lateinit var coordinator: Coordinator
    private lateinit var zoneId: String
    private lateinit var toolId: String

    @Before
    fun setUp() = runBlocking {
        context = RuntimeEnvironment.getApplication()
        coordinator = Coordinator(context)
        zoneId = ok("zones.create", mapOf("name" to "Games"))["zone_id"] as String
        toolId = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "notes", "config" to mapOf("name" to "Rolls", "extra_fields" to listOf(
            mapOf("display_name" to "Dice", "type" to "NUMERIC", "always_visible" to false, "config" to mapOf("decimals" to 0)),
            mapOf("display_name" to "Pause", "type" to "DURATION", "always_visible" to false)))))["tool_instance_id"] as String
    }

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data!!
    }

    private fun draw(min: Any, max: Any, step: Any? = null) = mapOf("draw" to mapOf("between" to listOf(min, max)) + (step?.let { mapOf("step" to it) } ?: emptyMap()))

    private fun entry(vararg values: Pair<String, Any>) = mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to toolId,
        "values" to mapOf<String, Any>("data.content" to mapOf("constant" to "roll")) + values)

    private suspend fun create(vararg steps: Map<String, Any?>) =
        coordinator.processUserAction("tasks.create", mapOf("zone_id" to zoneId, "name" to "Roll", "steps" to steps.toList()))

    private suspend fun ended(taskId: String): TaskRunEntity {
        repeat(100) {
            val run = AppDatabase.getDatabase(context).taskDao().getRuns(taskId, 10).singleOrNull()
            if (run != null && TaskRun.State.of(run.state).ended) return run
            delay(50)
        }
        error("no run of $taskId ended")
    }

    @Test
    fun whatIsDrawn_isWritten_andTheRunKeepsIt() = runBlocking {
        val created = create(entry("extra.dice" to draw(1, 6)))
        assertTrue(created.error, created.isSuccess)
        val taskId = created.data!!["task_id"] as String
        ok("tasks.run", mapOf("task_id" to taskId))
        val run = ended(taskId)
        assertEquals(run.resultsJson, TaskRun.State.DONE.key, run.state)

        val written = ((ok("tool_data.get", mapOf("tool_instance_id" to toolId))["entries"] as List<*>).single() as Map<*, *>)["extra"] as Map<*, *>
        val dice = (written["dice"] as Number).toInt()
        assertTrue(dice in 1..6)
        assertEquals(mapOf("Dice" to dice.toString()), TaskRun.results(run.resultsJson).single().drawn)
    }

    @Test
    fun aDraw_isRefused_whereNothingIsDrawn() = runBlocking {
        assertFalse(create(entry("name" to draw(1, 6))).isSuccess)
        assertFalse(create(entry("extra.dice" to draw(1, 6, 0.5))).isSuccess)
        val reading = mapOf("reading" to mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to toolId)), "reduction" to "COUNT"))
        assertFalse(create(entry() + (StepConditions.WHEN to listOf(mapOf("left" to reading, "op" to ">", "right" to draw(1, 6))))).isSuccess)
        assertTrue(create(entry() + (StepConditions.WHEN to listOf(mapOf("left" to reading, "op" to ">", "right" to mapOf("constant" to 1))))).isSuccess)
        // Placed in a day, the time may be drawn, the day never
        fun placed(time: Any, from: Any) = entry("timestamp" to mapOf(TaskSteps.DAY_AT to mapOf(TaskSteps.TIME to time, TaskSteps.FROM to from)))
        val now = mapOf("reading" to mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to toolId)), "field" to "timestamp", "reduction" to "FIRST"))
        create(placed(draw("08:00", "10:00"), now)).let { assertTrue(it.error, it.isSuccess) }
        assertFalse(create(placed(draw("08:00", "10:00"), draw(0, 1))).isSuccess)
    }

    @Test
    fun facingTheAi_itsBoundsAndItsStep_areInIso8601() = runBlocking {
        val written = JSONArray(listOf(JSONObject(entry("extra.pause" to draw("PT10M", "PT30M", "PT5M")))))
        val stored = TaskSchemas.stepsToStored(written, emptyList(), context)
        fun pause(steps: JSONArray) = steps.getJSONObject(0).getJSONObject("values").getJSONObject("extra.pause").getJSONObject("draw")
        assertEquals(JsonUtils.toMap(JSONObject("""{"between": [600000, 1800000], "step": 300000}""")).toString(), JsonUtils.toMap(pause(stored)).toString())
        assertEquals(JsonUtils.toMap(JSONObject("""{"between": ["PT10M", "PT30M"], "step": "PT5M"}""")).toString(), JsonUtils.toMap(pause(TaskSchemas.stepsToModel(stored, emptyList(), context))).toString())
    }
}
