package app.treelune.tools.path

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.utils.JsonUtils
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A Path whose rules read what is computed from them (docs/DATA.md, « Variables »): refused when it is
 * written, from the Path's side and from the variable's, the loop named; one already stored stops
 * and is said, never run without end. What is no loop stays taken: the Path's entries, its own
 * bricks, a `record` rule reading them through a variable.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PathReadLoopTest {

    private val context = RuntimeEnvironment.getApplication()
    private val coordinator = Coordinator(context)
    private val database get() = AppDatabase.getDatabase(context)
    private val made = mutableListOf<String>()

    /** Names are unique in the app, whose database the tests share. */
    private val mark = System.nanoTime() % 1_000_000

    /** A loop stored here would be judged by the tests after. */
    @After
    fun clear() = runBlocking { made.forEach { coordinator.processUserAction("zones.delete", mapOf("zone_id" to it)) } }

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data.orEmpty()
    }

    private suspend fun zone() = (ok("zones.create", mapOf("name" to "Links"))["zone_id"] as String).also { made += it }

    /** How many rows of the [view] of the Path [path], or of its entries without one, as a term. */
    private fun count(path: String, view: String? = "stages") =
        """{"reading": {"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "$path"}${view?.let { """, "view": "$it"""" } ?: ""}}, "reduction": "COUNT"}}"""

    /** A Path's config, its one brick's state « Held » given by [rule], written once by the judge when [record]. */
    private fun config(name: String, rule: String, record: Boolean = false) = JsonUtils.toMap(JSONObject("""{"name": "$name", "root_kind": "course", "kinds": [
        {"name": "Course", "key": "course", "states": [{"key": "held", "name": "Held", "record": $record, "when": $rule}, {"key": "ongoing", "name": "Ongoing"}], "default_state": "ongoing"}]}"""))

    private fun atLeastOne(term: String) = """{"left": $term, "op": ">=", "right": {"constant": 1}}"""
    private fun reads(variable: String) = atLeastOne("""{"variable": "$variable", "value": "value"}""")
    private val never = """{"left": {"self": "name"}, "op": "=", "right": {"constant": "never"}}"""

    private suspend fun path(zone: String, name: String, rule: String) =
        ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to config(name, rule)))["tool_instance_id"] as String

    private suspend fun update(path: String, config: Map<String, Any?>) = coordinator.processUserAction("tools.update", mapOf("tool_instance_id" to path, "config" to config))

    private fun computed(term: String) = JsonUtils.toMap(JSONObject("""{"terms": {"n": $term}, "values": [{"formula": "n"}]}"""))

    private suspend fun variable(zone: String, name: String, definition: Map<String, Any?>) =
        ok("variables.create", mapOf("zone_id" to zone, "name" to "${name}_$mark", "label" to name, "definition" to definition))["variable_id"] as String

    private val constant = JsonUtils.toMap(JSONObject("""{"terms": {}, "values": [{"constant": 1, "field": {"type": "NUMERIC", "config": {"decimals": 0}}}]}"""))

    private suspend fun start(path: String) {
        val run = ok("path.prepare", mapOf("tool_instance_id" to path, "name" to "One"))["run"]
        ok("path.start", mapOf("tool_instance_id" to path, "run" to run))
    }

    @Test
    fun `the loop is refused from the Path's side and from the variable's, named`() = runBlocking {
        val zone = zone()
        val path = path(zone, "Ties", never)
        val sap = variable(zone, "sap", computed(count(path)))
        // Through a second variable, in its formula
        val twice = variable(zone, "twice", JsonUtils.toMap(JSONObject("""{"terms": {}, "values": [{"formula": "sap_$mark * 2"}]}""")))
        for (read in listOf(sap, twice)) {
            val refused = update(path, config("Ties", reads(read)))
            assertFalse(refused.isSuccess)
            assertTrue(refused.error, "Ties → " in refused.error!! && "sap_$mark → Ties" in refused.error!!)
        }

        val free = variable(zone, "free", constant)
        assertTrue(update(path, config("Ties", reads(free))).let { it.error ?: "" }, update(path, config("Ties", reads(free))).isSuccess)
        val refused = coordinator.processUserAction("variables.update", mapOf("variable_id" to free, "definition" to computed(count(path, "moves"))))
        assertFalse(refused.isSuccess)
        assertTrue(refused.error, "free_$mark → Ties → free_$mark" in refused.error!!)
    }

    @Test
    fun `two Paths whose rules read each other are refused`() = runBlocking {
        val zone = zone()
        val first = path(zone, "First", never)
        path(zone, "Second", atLeastOne(count(first))).let { second ->
            val refused = update(first, config("First", atLeastOne(count(second))))
            assertFalse(refused.isSuccess)
            assertTrue(refused.error, "First → Second → First" in refused.error!!)
        }
    }

    @Test
    fun `entries, own bricks and a record rule are no loop`() = runBlocking {
        val zone = zone()
        val path = path(zone, "Ties", never)
        val entries = variable(zone, "entries", computed(count(path, null)))
        for (config in listOf(config("Ties", reads(entries)), config("Ties", atLeastOne(count(path))), config("Ties", atLeastOne(count("self"))))) {
            val taken = update(path, config)
            assertTrue(taken.error, taken.isSuccess)
        }
        // Judged by the judge alone, on the bricks as the view gives them: it holds, and is written
        val bricks = variable(zone, "bricks", computed(count(path)))
        val taken = update(path, config("Ties", reads(bricks), record = true))
        assertTrue(taken.error, taken.isSuccess)
        start(path)
        val state = ok("path.state", mapOf("tool_instance_id" to path))
        assertEquals(emptyList<Any>(), state["problems"])
        assertEquals("held", (((state["stages"] as List<*>).single() as Map<*, *>)["data"] as Map<*, *>)["state"])
    }

    @Test
    fun `a loop already stored stops and is said, whoever reads it`() = runBlocking<Unit> {
        val zone = zone()
        val path = path(zone, "Ties", never)
        start(path)
        val sap = variable(zone, "sap", computed(count(path)))
        // As a backup brings it back, checked by no one
        val tool = database.toolInstanceDao().getToolInstanceById(path)!!
        database.toolInstanceDao().updateToolInstance(tool.copy(config_json = JSONObject(tool.config_json).put("kinds", JsonUtils.toJSONObject(config("Ties", reads(sap))).getJSONArray("kinds")).toString()))

        withTimeout(60_000) {
            val state = ok("path.state", mapOf("tool_instance_id" to path))
            assertTrue(state["problems"].toString(), "Ties" in state["problems"].toString())
            assertTrue(coordinator.processUserAction("path.judge", mapOf("tool_instance_id" to path)).isSuccess)
            // Never a count of bricks whose states are not known
            val read = coordinator.processUserAction("variables.evaluate", mapOf("variable_id" to sap, "at" to listOf(System.currentTimeMillis())))
            assertFalse(read.data.toString(), read.isSuccess)
            assertTrue(read.error, "Ties" in read.error!!)
        }
        // Mended from the Path itself
        val mended = update(path, config("Ties", never))
        assertTrue(mended.error, mended.isSuccess)
        assertTrue(coordinator.processUserAction("variables.evaluate", mapOf("variable_id" to sap, "at" to listOf(System.currentTimeMillis()))).isSuccess)
    }
}
