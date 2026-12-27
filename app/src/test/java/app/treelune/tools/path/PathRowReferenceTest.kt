package app.treelune.tools.path

import app.treelune.core.ai.data.ExecutableCommand
import app.treelune.core.ai.data.SystemMessageType
import app.treelune.core.ai.prompts.CommandExecutor
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.Source
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.navigation.openThing
import app.treelune.core.tools.OpenAt
import app.treelune.core.tools.ToolRequests
import app.treelune.tools.study.StudyShortcuts
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A stage whose plan names a Study tool's shortcut, a row of a view: written by write_plan, kept
 * whole, read by the AI with the shortcut's current name, and opened on the shortcut by what its
 * window's button « Open … » calls; a row its view does not give is refused.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PathRowReferenceTest {

    private val context = RuntimeEnvironment.getApplication()
    private val coordinator = Coordinator(context)

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data.orEmpty()
    }

    @Test
    fun `a stage designates a shortcut, read by its name and opened on it`() = runBlocking {
        val zone = ok("zones.create", mapOf("name" to "Lessons"))["zone_id"] as String
        val study = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "study", "config" to mapOf(
            "name" to "Cards", "content" to "written", "new_per_day" to 20, "reviews_per_day" to 200, "desired_retention" to 0.9,
            "extra_fields" to listOf(mapOf("display_name" to "Theme", "type" to "TEXT", "config" to mapOf("length" to "SHORT"))),
            "filter_fields" to listOf("extra.theme"),
            "shortcuts" to listOf(mapOf("name" to "Travel", "values" to mapOf("extra.theme" to listOf("travel"))))
        )))["tool_instance_id"] as String
        val config = (ok("tools.get", mapOf("tool_instance_id" to study))["tool_instance"] as Map<*, *>)["config"] as Map<*, *>
        val shortcut = ((config["shortcuts"] as List<*>).single() as Map<*, *>)["id"] as String

        val path = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to mapOf(
            "name" to "Course", "root_kind" to "whole", "kinds" to listOf(
                mapOf("key" to "whole", "name" to "Whole", "contains" to listOf("lesson")),
                mapOf("key" to "lesson", "name" to "Lesson", "plan_fields" to listOf(
                    mapOf("name" to "review", "display_name" to "Review", "type" to "REFERENCE", "config" to mapOf("target" to mapOf("kinds" to listOf("ROW"))))
                ))
            ))))["tool_instance_id"] as String
        val run = ok("path.prepare", mapOf("tool_instance_id" to path, "name" to "Year"))["run"] as String
        fun plan(row: Map<String, String>) = mapOf("tool_instance_id" to path, "parent" to run,
            "stages" to listOf(mapOf("key" to "l1", "kind" to "lesson", "name" to "Lesson 1", "fields" to mapOf("review" to row))))
        val value = mapOf("kind" to "ROW", "id" to study, "view" to StudyShortcuts.NAME, "row" to shortcut)

        // On screen: the tool among its zone's, then its views, then the shortcut, searched by its name;
        // a Path's bricks being entries, they are not offered as rows
        suspend fun choices(vararg params: Pair<String, Any?>) = ok("references.choices", mapOf("kinds" to listOf("ROW"), *params))
        fun Map<String, Any?>.of(key: String, value: String = "id") = (get(key) as List<*>).map { (it as Map<*, *>)[value] }
        assertTrue(study in choices("zone_id" to zone).of("tool_instances"))
        assertEquals(listOf("cards", "reviews", "shortcuts"), choices("tool_instance_id" to study).of("views"))
        assertEquals(listOf(PathRows.MOVES), choices("tool_instance_id" to path).of("views"))
        assertEquals(listOf(shortcut), choices("tool_instance_id" to study, "view" to "shortcuts", "query" to "trav").of("rows"))
        assertEquals(listOf("Travel"), choices("tool_instance_id" to study, "view" to "shortcuts").of("rows", "name"))
        assertEquals(emptyList<Any?>(), choices("tool_instance_id" to study, "view" to "shortcuts", "query" to "zzz").of("rows"))

        // A row its view does not give, and one without its view, are refused
        assertFalse(coordinator.processUserAction("path.write_plan", plan(value + ("row" to "s_gone"))).isSuccess)
        assertFalse(coordinator.processUserAction("path.write_plan", plan(value - "view")).isSuccess)

        val stage = (ok("path.write_plan", plan(value))["ids"] as Map<*, *>)["l1"] as String
        val stored = ((ok("tool_data.get_single", mapOf("entry_id" to stage))["entry"] as Map<*, *>)["data"] as Map<*, *>)["review"]
        assertEquals(value, stored)

        // Read by the AI: whole, with the shortcut's name
        val read = CommandExecutor(context).executeCommands(
            commands = listOf(ExecutableCommand("tool_data", "get", mapOf("tool_instance_id" to path))),
            messageType = SystemMessageType.DATA_ADDED,
            origin = Source.EXTERNAL
        ).promptResults.joinToString("\n") { it.formattedData }
        for (part in listOf("\"view\": \"shortcuts\"", "\"row\": \"$shortcut\"", "\"name\": \"Travel\"")) assertTrue(read, read.contains(part))

        // The button « Open … »: the Study tool, on the shortcut
        val asked = async(start = CoroutineStart.UNDISPATCHED) { ToolRequests.requests.first() }
        openThing(ReferenceTarget.referenceOf(stored)!!, context)
        assertEquals(study to OpenAt.Row(StudyShortcuts.NAME, shortcut), withTimeout(5_000) { asked.await() })
    }
}
