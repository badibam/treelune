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
        for (zone in listOf("demo-italian", "demo-course", "demo-kitchen", "demo-balcony", "demo-work", "demo-me")) {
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

    @Test
    fun `the evening filled is filed, its night and its mood each in its tool, at its date`() = runBlocking {
        DemoFixture.installed(context)
        val dao = AppDatabase.getDatabase(context).toolDataDao()
        val waiting = dao.getById("demo-e-evening-waiting")!!
        ok("tool_data.update", mapOf("id" to waiting.id, "extra" to mapOf("night" to 4, "screen" to "21:30", "mood" to 5)))
        ok("questionnaire.complete", mapOf("id" to waiting.id))
        val tasks = AppDatabase.getDatabase(context).taskDao()
        repeat(200) { if (tasks.getRuns("demo-t-evening", 5).any { TaskRun.State.of(it.state).ended }) return@repeat; delay(25) }
        assertEquals(TaskRun.State.DONE.key, tasks.getRuns("demo-t-evening", 5).single().state)
        val mood = dao.getByToolInstance("demo-me-mood").maxBy { it.timestamp!! }
        assertEquals(waiting.timestamp, mood.timestamp)
        val night = dao.getByToolInstance("demo-me-nights").maxBy { it.timestamp!! }
        assertEquals("the evening before, at 23:00", 22 * 3_600_000L, waiting.timestamp!! - night.timestamp!!)
        assertEquals("21:30", org.json.JSONObject(night.extra!!).getString("screen"))
    }

    @Test
    fun `a screen off early goes with a good night, clearly, a run does not`() = runBlocking {
        DemoFixture.installed(context)
        suspend fun clear(id: String) = ok("statistics.answer", mapOf("tool_instance_id" to "demo-me-links", "id" to id))["clear"]
        assertEquals(true, clear("demo-e-link-screen"))
        assertEquals(false, clear("demo-e-link-run"))
    }

    @Test
    fun `Giulia's lesson already made reads whole, its routine off`() = runBlocking {
        DemoFixture.installed(context)
        val messages = AppDatabase.getDatabase(context).aiDao().getMessagesForSession("demo-run-lesson")
        assertEquals("the instruction, then five messages", 5, messages.count { it.aiMessageJson != null || it.systemMessageJson != null })
        val lessons = AppDatabase.getDatabase(context).toolDataDao().getByToolInstance("demo-italian-lessons")
        assertEquals(5, lessons.size)
    }

    @Test
    fun `a stopwatch running and a meal without its food leave the totals readable`() = runBlocking {
        DemoFixture.installed(context)
        val started = ok("tool_data.create", mapOf("tool_instance_id" to "demo-work-hours", "name" to "Studio Brume", "data" to emptyMap<String, Any>()))["id"] as String
        ok("tool_data.start_duration", mapOf("id" to started, "container" to "data", "field" to "value"))
        ok("tool_data.create", mapOf("tool_instance_id" to "demo-kitchen-meals", "name" to "Soup", "data" to mapOf("value" to 300, "unit" to "g")))
        for (id in listOf("demo-readout-work", "demo-readout-kitchen")) assertEquals(id, emptyList<Any>(), readout(id)["failures"])
    }
}
