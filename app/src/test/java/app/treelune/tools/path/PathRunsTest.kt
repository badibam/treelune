package app.treelune.tools.path

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A Path's runs (docs/design/path-flow.md): prepared then started, one running at a time, copied
 * whatever their status, deleted once lived no more; a run done keeps its config; what a config
 * change refuses and asks to confirm.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PathRunsTest {

    private val context = RuntimeEnvironment.getApplication()
    private val coordinator = Coordinator(context)

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        @Suppress("UNCHECKED_CAST")
        return result.data as Map<String, Any?>
    }

    private suspend fun refused(action: String, params: Map<String, Any?>): String {
        val result = coordinator.processUserAction(action, params)
        assertFalse("$action passed", result.isSuccess)
        return result.error!!
    }

    private fun json(text: String): Map<String, Any?> = app.treelune.core.utils.JsonUtils.toMap(JSONObject(text))

    /** A cycle of weeks of sessions; [session] the states of a session, [extra] more of the config, [weekHolds] what a week contains. */
    private fun config(session: String = DONE_TODO, extra: String = "", weekHolds: String = "\"session\"", kinds: String = "") = json("""{"name": "Drawing", "root_kind": "cycle",
        "link_types": [{"key": "needs", "name": "Needs"}], $extra "kinds": [
        {"name": "Cycle", "key": "cycle", "contains": ["week"]},
        {"name": "Week", "key": "week", "contains": [$weekHolds], "plan_fields": [{"name": "aim", "display_name": "Aim", "type": "TEXT", "config": {"length": "SHORT"}}],
         "fill_fields": [{"name": "word", "display_name": "Word", "type": "TEXT", "config": {"length": "SHORT"}}]},
        {"name": "Session", "key": "session", "states": [$session]${if ("\"todo\"" in session) ", \"default_state\": \"todo\"" else ""}}$kinds]}""")

    private suspend fun path(config: Map<String, Any?> = config()): String {
        val zone = ok("zones.create", mapOf("name" to "Z"))["zone_id"] as String
        return ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to config))["tool_instance_id"] as String
    }

    private suspend fun prepare(path: String, name: String, copy: String? = null): String =
        ok("path.prepare", mapOf("tool_instance_id" to path, "name" to name, "copy" to copy))["run"] as String

    private suspend fun plan(path: String, run: String): Map<*, *> = ok("path.write_plan", mapOf("tool_instance_id" to path, "parent" to run, "stages" to listOf(
        mapOf("key" to "w", "kind" to "week", "name" to "Week 1", "fields" to mapOf("aim" to "Lines", "word" to "Good")),
        mapOf("key" to "a", "under" to "w", "kind" to "session", "name" to "A"),
        mapOf("key" to "b", "under" to "w", "kind" to "session", "name" to "B", "links" to listOf(mapOf("from" to "a", "type" to "needs"))))))["ids"] as Map<*, *>

    private suspend fun read(path: String) = PathRead.of(context, path)!!

    @Test
    fun `runs are prepared and started, one running at a time, the next one opening by default`() = runBlocking {
        val path = path()
        assertTrue(refused("path.start", mapOf("tool_instance_id" to path)).isNotEmpty())
        val first = prepare(path, "First")
        val second = prepare(path, "Second")
        assertEquals(listOf(first, second), read(path).prepared().map { it.id })
        // The plan of a run prepared is written before it starts; nothing is noted there
        val ids = plan(path, second)
        refused("path.note", mapOf("tool_instance_id" to path, "stage" to ids["a"], "state" to "done"))
        // Ordered by hand, the first of them starts
        ok("path.move_stage", mapOf("tool_instance_id" to path, "stage" to second, "position" to 0))
        assertEquals(second, ok("path.start", mapOf("tool_instance_id" to path))["run"])
        assertEquals(RunStatus.RUNNING, read(path).stage(second)!!.status())
        assertTrue(refused("path.start", mapOf("tool_instance_id" to path, "run" to first)).contains("Second"))
        assertEquals(RunStatus.RUNNING, read(path).stage(second)!!.status())

        // Stopped, another starts
        ok("path.stop", mapOf("tool_instance_id" to path))
        ok("path.start", mapOf("tool_instance_id" to path, "run" to first))
        assertEquals(first, read(path).running()!!.id)
        assertTrue(refused("path.start", mapOf("tool_instance_id" to path, "run" to second)).contains("First"))
    }

    @Test
    fun `a plan is copied from a run of any status, without its moves nor its fields to fill, its links between the copies`() = runBlocking {
        val path = path()
        val run = prepare(path, "First")
        val ids = plan(path, run)
        ok("path.start", mapOf("tool_instance_id" to path))
        ok("path.note", mapOf("tool_instance_id" to path, "stage" to ids["a"], "state" to "done"))
        suspend fun check(copy: String) {
            val stages = read(path).stages.filter { it.run == copy }
            assertEquals(listOf("A", "B", "Week 1"), stages.filter { !it.isRoot }.map { it.name }.sorted())
            assertEquals(mapOf("aim" to "Lines"), stages.single { it.name == "Week 1" }.fields)
            assertTrue(stages.all { it.moves.isEmpty() })
            assertEquals(stages.single { it.name == "A" }.id, stages.single { it.name == "B" }.links.single().from)
        }
        val running = prepare(path, "From the one running", run)
        check(running)
        check(prepare(path, "From one prepared", running))
        ok("path.stop", mapOf("tool_instance_id" to path))
        check(prepare(path, "From one done", run))
    }

    @Test
    fun `a run prepared or done is deleted, one running is stopped first`() = runBlocking {
        val path = path()
        val run = prepare(path, "First")
        val ids = plan(path, run)
        ok("path.start", mapOf("tool_instance_id" to path))
        assertTrue(refused("path.delete_stage", mapOf("tool_instance_id" to path, "stage" to run)).contains("First"))
        ok("path.stop", mapOf("tool_instance_id" to path))
        // What a run done holds stays whole
        refused("path.delete_stage", mapOf("tool_instance_id" to path, "stage" to ids["a"]))
        ok("path.delete_stage", mapOf("tool_instance_id" to path, "stage" to run))
        assertTrue(read(path).stages.isEmpty())
        val other = prepare(path, "Second")
        ok("path.delete_stage", mapOf("tool_instance_id" to path, "stage" to other))
        assertTrue(read(path).stages.isEmpty())
    }

    @Test
    fun `the links leaving a stage are written where they arrive, those arriving on it untouched`() = runBlocking {
        val path = path()
        val ids = plan(path, prepare(path, "First"))
        ok("path.update_stage", mapOf("tool_instance_id" to path, "stage" to ids["b"], "links" to emptyList<Any>(), "links_to" to listOf(mapOf("to" to ids["a"], "type" to "needs"))))
        assertEquals(Link(ids["b"] as String, "needs"), read(path).stage(ids["a"] as String)!!.links.single())
        assertTrue(read(path).stage(ids["b"] as String)!!.links.isEmpty())
        ok("path.update_stage", mapOf("tool_instance_id" to path, "stage" to ids["b"], "links_to" to emptyList<Any>()))
        assertTrue(read(path).stage(ids["a"] as String)!!.links.isEmpty())
    }

    @Test
    fun `a run that opens by itself takes the next one prepared, none prepared opening nothing`() = runBlocking {
        val chained = config(extra = "\"run_opens\": \"chained\", \"next_plan\": \"prepared\", \"run_lasts\": 2000,")
        val path = path(chained)
        val first = prepare(path, "First")
        val second = prepare(path, "Second")
        ok("path.start", mapOf("tool_instance_id" to path))
        Thread.sleep(2100)
        ok("path.judge", mapOf("tool_instance_id" to path))
        assertEquals(RunStatus.DONE, read(path).stage(first)!!.status())
        assertEquals(RunStatus.RUNNING, read(path).stage(second)!!.status())
        Thread.sleep(2100)
        ok("path.judge", mapOf("tool_instance_id" to path))
        assertEquals(RunStatus.DONE, read(path).stage(second)!!.status())
        assertNull(read(path).running())
        assertEquals(2, read(path).stages.count { it.isRoot })
    }

    @Test
    fun `a config change cannot take away what an open run uses, and asks for what runs done lose`() = runBlocking {
        val path = path()
        val run = prepare(path, "First")
        val ids = plan(path, run)
        suspend fun change(config: Map<String, Any?>, confirm: Boolean = false) = coordinator.processUserAction("tools.update",
            mapOf("tool_instance_id" to path, "config" to config, "confirm_migration" to confirm))

        // A kind emptied of what stands in it, in a run prepared: refused, the place said
        val less = change(config(weekHolds = ""), confirm = true)
        assertFalse(less.isSuccess)
        assertTrue(less.error, less.error!!.contains("First"))

        ok("path.start", mapOf("tool_instance_id" to path))
        // A state in no history goes; once noted, it stays
        val other = "{\"key\": \"fini\", \"name\": \"Fini\", \"manual\": true}, {\"key\": \"todo\", \"name\": \"To do\"}"
        ok("path.note", mapOf("tool_instance_id" to path, "stage" to ids["a"], "state" to "done"))
        assertTrue(change(config(session = other), confirm = true).error!!.contains("First"))

        // A rule that changes a state in an open run: asked for, its effect said, then written
        val reversed = "{\"key\": \"late\", \"name\": \"Late\", \"when\": {\"left\": {\"self\": \"position\"}, \"op\": \">\", \"right\": {\"constant\": 0}}}, $DONE_TODO"
        val asked = change(config(session = reversed))
        assertFalse(asked.isSuccess)
        assertTrue(asked.error, asked.error!!.contains("Late"))
        assertTrue(change(config(session = reversed), confirm = true).isSuccess)

        // Done, the run keeps its config: the kind goes once the loss of its copies is agreed to, and it still shows
        ok("path.stop", mapOf("tool_instance_id" to path))
        val bare = json("""{"name": "Drawing", "root_kind": "cycle", "kinds": [{"name": "Cycle", "key": "cycle"}]}""")
        assertFalse(change(bare).isSuccess)
        val done = change(bare, confirm = true)
        assertTrue(done.error, done.isSuccess)
        val after = read(path)
        assertEquals("Session", after.kindOf(after.stage(ids["a"] as String)!!)!!.name)
        assertEquals("done", after.stage(ids["a"] as String)!!.finalState)
        assertNotNull(PathFit.copyProblem(after, after.stage(run)!!) { it })
        refused("path.prepare", mapOf("tool_instance_id" to path, "copy" to run))
        assertEquals(mapOf("aim" to "Lines", "word" to "Good"), after.stages.single { it.name == "Week 1" }.fields)
    }

    private companion object {
        const val DONE_TODO = """{"key": "done", "name": "Done", "manual": true}, {"key": "todo", "name": "To do"}"""
    }
}
