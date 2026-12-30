package app.treelune.core.tasks

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * An object gathered while a period is empty (docs/CORE.md, « Tasks », `assemble`): the key of a
 * reading without any entry is left out and named, at every level, the others given; a source
 * deleted still fails the step.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StepAssembleTest {

    private lateinit var context: Context
    private lateinit var coordinator: Coordinator
    private lateinit var zoneId: String
    private lateinit var weightId: String

    @Before
    fun setUp() = runBlocking {
        context = RuntimeEnvironment.getApplication()
        coordinator = Coordinator(context)
        zoneId = ok("zones.create", mapOf("name" to "Evenings"))["zone_id"] as String
        weightId = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "tracking",
            "config" to mapOf("name" to "Weight", "type" to "numeric", "value" to mapOf("decimals" to 1), "units" to listOf("kg"))))["tool_instance_id"] as String
    }

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data!!
    }

    private fun average() = mapOf("value" to mapOf("reading" to mapOf(
        "selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to weightId)), "field" to "data.value", "reduction" to "AVERAGE")))

    private suspend fun task(): String = ok("tasks.create", mapOf("zone_id" to zoneId, "name" to "Prepare", "steps" to listOf(
        mapOf("kind" to TaskSteps.ASSEMBLE, "object" to mapOf(
            "instruction" to mapOf("text" to "calm"),
            "average" to average(),
            "week" to mapOf("object" to mapOf("average" to average(), "note" to mapOf("text" to "n"))))))))["task_id"] as String

    private suspend fun run(taskId: String): TaskRunEntity {
        val dao = AppDatabase.getDatabase(context).taskDao()
        return dao.getRun(TaskRunner.start(context, dao.get(taskId)!!, TaskRun.Trigger.MANUAL, System.currentTimeMillis(), awaited = true))!!
    }

    @Test
    fun aReadingWithoutEntries_leavesItsKeyOut_andSaysIt() = runBlocking {
        val run = run(task())
        assertEquals(run.resultsJson, TaskRun.State.DONE.key, run.state)
        val step = TaskRun.results(run.resultsJson).single()
        assertEquals(mapOf("instruction" to "calm", "week" to mapOf("note" to "n")), step.values[StepObject.OUTPUT])
        assertTrue(step.summary, "average" in step.summary && "week › average" in step.summary)
        assertEquals(null, step.valueOf("average"))
    }

    @Test
    fun withAnEntry_theKeyIsGiven() = runBlocking {
        val taskId = task()
        ok("tool_data.create", mapOf("tool_instance_id" to weightId, "name" to "Me", "timestamp" to System.currentTimeMillis() - 1000,
            "data" to mapOf("value" to 70.0, "unit" to "kg")))
        val step = TaskRun.results(run(taskId).resultsJson).single()
        assertEquals(70.0, (step.valueOf("average") as Number).toDouble(), 0.001)
        assertTrue(step.summary, "average" !in step.summary)
    }

    @Test
    fun aSoundOfAnEntryPointedAt_isSaidByItsNameAndItsLength() = runBlocking {
        val soundsId = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "notes", "config" to mapOf("name" to "Sounds",
            "extra_fields" to listOf(mapOf("display_name" to "Sound", "type" to "FILE", "always_visible" to false, "config" to mapOf("kinds" to listOf("AUDIO"), "max" to 1))))))["tool_instance_id"] as String
        val id = ok("tool_data.create", mapOf("tool_instance_id" to soundsId, "data" to mapOf("content" to "Rain")))["id"] as String
        AppDatabase.getDatabase(context).fileDao().insert(app.treelune.core.files.FileEntity("assembled-rain", null, id, null, "AUDIO", "MP3", "rain.mp3", 10, null, null, 630_000L, null, 0L))
        ok("tool_data.update", mapOf("id" to id, "extra" to mapOf("sound" to listOf("assembled-rain"))))
        val taskId = ok("tasks.create", mapOf("zone_id" to zoneId, "name" to "Point", "steps" to listOf(mapOf("kind" to TaskSteps.ASSEMBLE, "object" to mapOf(
            "sound" to mapOf("pointer" to mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to soundsId)),
                "attach" to mapOf("config" to false, "entries" to true), "rendering" to "readable")))))))["task_id"] as String

        val step = TaskRun.results(run(taskId).resultsJson).single()
        val said = step.valueOf("sound.0.Sound") ?: TaskSteps.ValuePath.at(step.values[StepObject.OUTPUT], "sound.0.Sound")
        assertEquals("rain.mp3 · 10m 30s", said)
    }

    @Test
    fun aSourceDeleted_stillFailsTheStep() = runBlocking {
        val taskId = task()
        // Gone without the app's guard, as a restored part may leave it
        val dao = AppDatabase.getDatabase(context).toolInstanceDao()
        dao.deleteToolInstanceById(weightId)
        val run = run(taskId)
        assertEquals(run.resultsJson, TaskRun.State.FAILED.key, run.state)
    }
}
