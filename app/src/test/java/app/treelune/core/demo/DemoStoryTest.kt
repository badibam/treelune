package app.treelune.core.demo

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.tasks.TaskRun
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * What the demo promises its visitor, on the demo as installed: every tile shows what it is set
 * to, Camille's plan stands as it is told, and three hours recorded in Hours lighten the running
 * without any AI (docs/design/demo.md).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DemoStoryTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val coordinator = Coordinator(context)

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data!!
    }

    private suspend fun readout(id: String) = ok("readouts.read", mapOf("readout_id" to id))

    @Test
    fun `every tile shows all it is set to show`() = runBlocking {
        DemoFixture.installed(context)
        for (zone in listOf("demo-course", "demo-work", "demo-kitchen")) {
            fun left(value: Any?): List<String> = when (value) {
                is Map<*, *> -> (value["not_shown"]?.let { listOf("${value["id"]}: $it") } ?: emptyList()) + value.values.flatMap { left(it) }
                is List<*> -> value.flatMap { left(it) }
                else -> emptyList()
            }
            assertEquals(emptyList<String>(), left(ok("zones.contents", mapOf("zone_id" to zone))))
        }
    }

    @Test
    fun `the plan's weeks are held, missed and paused as told, this one under way`() = runBlocking {
        DemoFixture.installed(context)
        @Suppress("UNCHECKED_CAST")
        val stages = (ok("path.state", mapOf("tool_instance_id" to "demo-course-plan"))["stages"] as List<Map<String, Any?>>)
            .associate { it["id"] as String to (it["data"] as Map<*, *>)["state"] }
        val expected = listOf("held", "short", "held", "paused", "held", "held", "current") + List(5) { "coming" }
        assertEquals(expected, (1..12).map { stages["demo-e-plan-$it"] })
    }

    @Test
    fun `three hours of work recorded lighten the running, which turns green`() = runBlocking {
        DemoFixture.installed(context)
        // The conditions judged as at the scheduler's tick: a demo restored from its backup has none judged yet
        app.treelune.core.triggers.ConditionTriggers.dispatch(context, null)
        val before = readout("demo-readout-course")
        assertEquals("18 / 25 km", before["core"])
        assertEquals("ORANGE", before["color"])

        ok("tool_data.create", mapOf("tool_instance_id" to "demo-work-hours", "name" to "Studio Brume", "data" to mapOf("value" to 3 * 3_600_000L)))
        val dao = AppDatabase.getDatabase(context).taskDao()
        repeat(200) { if (dao.getRuns("demo-t-busy-week", 5).any { TaskRun.State.of(it.state).ended }) return@repeat; delay(25) }
        val run = dao.getRuns("demo-t-busy-week", 5).single()
        assertEquals(TaskRun.State.DONE.key, run.state)

        val after = readout("demo-readout-course")
        assertEquals("18 / 15 km", after["core"])
        assertEquals("GREEN", after["color"])
    }

    @Test
    fun `a shortcut touched records its food, and its calories are eaten today`() = runBlocking {
        DemoFixture.installed(context)
        suspend fun eaten() = (readout("demo-readout-kitchen")["core"] as String).filter { it.isDigit() || it == '/' }.substringBefore('/').toInt()
        val before = eaten()
        // What the shortcut Bread, 90 g writes: 260 kcal for 100 g
        ok("tool_data.create", mapOf("tool_instance_id" to "demo-kitchen-meals", "name" to "Bread", "data" to mapOf("value" to 90, "unit" to "g"),
            "extra" to mapOf("food" to mapOf("kind" to "ENTRY", "id" to "demo-food-bread"))))
        assertEquals(before + 234, eaten())
    }
}
