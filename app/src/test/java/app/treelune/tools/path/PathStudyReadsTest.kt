package app.treelune.tools.path

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.reading.ReadingScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * A Path whose stages each count the cards of their own session in one Study tool: a judge reads
 * the cards once, whatever the number of stages (ReadingScope, a view's rows), and never from
 * before a write. Counted in reads, by the line each logs, not in time.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PathStudyReadsTest {

    private val coordinator = Coordinator(RuntimeEnvironment.getApplication())

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data.orEmpty()
    }

    /** How many times [block] reads the Study tool [study] whole. */
    private suspend fun reads(study: String, block: suspend () -> Unit): Int {
        ShadowLog.clear()
        block()
        return ShadowLog.getLogs().count { it.msg?.contains("Study: tool $study read in") == true }
    }

    @Test
    fun `the cards are read once for all the stages, and again after a write`() = runBlocking {
        val sessions = listOf("S1", "S2", "S3")
        val zone = ok("zones.create", mapOf("name" to "Lessons"))["zone_id"] as String
        val study = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "study", "config" to mapOf(
            "name" to "Cards", "content" to "written", "new_per_day" to 20, "reviews_per_day" to 200, "desired_retention" to 0.9,
            "extra_fields" to listOf(mapOf("display_name" to "Session", "type" to "TEXT", "config" to mapOf("length" to "SHORT"))),
            "filter_fields" to listOf("extra.session")
        )))["tool_instance_id"] as String
        val cards = sessions.associateWith { session ->
            ok("tool_data.create", mapOf("tool_instance_id" to study, "name" to session, "extra" to mapOf("session" to session),
                "data" to mapOf("type" to "questions", "questions" to listOf(mapOf("text" to "Which valve?", "answer" to "Mitral",
                    "field" to mapOf("type" to "TEXT", "config" to mapOf("length" to "SHORT"))))))) ["id"] as String
        }
        suspend fun answer(session: String) {
            val id = cards.getValue(session)
            val data = (ok("tool_data.get_single", mapOf("entry_id" to id))["entry"] as Map<*, *>)["data"] as Map<*, *>
            val item = ((data["questions"] as List<*>).single() as Map<*, *>)["id"]
            ok("study.review", mapOf("tool_instance_id" to study, "entry" to id, "item" to item, "answer" to "Mitral", "rating" to "GOOD"))
        }

        fun count(field: String, op: String, value: Any) = mapOf("left" to mapOf("reading" to mapOf("selection" to mapOf(
            "target" to mapOf("kind" to "TOOL_INSTANCE", "id" to study), "view" to "cards", "filters" to listOf(
                mapOf("left" to mapOf("field" to "data.groups"), "op" to "contains", "right" to mapOf("self" to "session")),
                mapOf("left" to mapOf("field" to field), "op" to op, "right" to mapOf("constant" to value))
            )), "reduction" to "COUNT")), "op" to ">=", "right" to mapOf("constant" to 1))
        val path = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to mapOf(
            "name" to "Course", "root_kind" to "whole", "kinds" to listOf(
                mapOf("key" to "whole", "name" to "Whole", "contains" to listOf("lesson")),
                mapOf("key" to "lesson", "name" to "Lesson",
                    "plan_fields" to listOf(mapOf("name" to "session", "display_name" to "Session", "type" to "TEXT", "config" to mapOf("length" to "SHORT"))),
                    "states" to listOf(
                        mapOf("key" to "won", "name" to "Won", "when" to mapOf("all" to listOf(
                            count("data.new", "=", false), count("data.last_rating", "in", listOf("HARD", "GOOD", "EASY"))))),
                        mapOf("key" to "todo", "name" to "To do")), "default_state" to "todo")
            ))))["tool_instance_id"] as String
        val run = ok("path.prepare", mapOf("tool_instance_id" to path, "name" to "Year"))["run"] as String
        ok("path.write_plan", mapOf("tool_instance_id" to path, "run" to run, "stages" to sessions.map {
            mapOf("kind" to "lesson", "name" to it, "fields" to mapOf("session" to it))
        }))
        ok("path.start", mapOf("tool_instance_id" to path, "run" to run))

        suspend fun won(): Set<Any?> {
            val state = ok("path.state", mapOf("tool_instance_id" to path))
            assertEquals(emptyList<Any>(), state["problems"])
            return (state["stages"] as List<*>).map { it as Map<*, *> }.filter { (it["data"] as Map<*, *>)["state"] == "won" }.map { it["name"] }.toSet()
        }
        answer("S1")
        assertEquals(1, reads(study) { ok("path.judge", mapOf("tool_instance_id" to path)) })
        assertEquals(1, reads(study) { assertEquals(setOf("S1"), won()) })

        // Inside one piece of work: shared until something is written, read again after
        ReadingScope.around {
            val now = System.currentTimeMillis()
            suspend fun started() = (ok("readings.read", mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to study), "view" to "cards",
                "filters" to listOf(mapOf("left" to mapOf("field" to "data.new"), "op" to "=", "right" to mapOf("constant" to false))),
                "sort" to listOf(mapOf("field" to "timestamp", "direction" to "desc"))),
                "reduction" to "COUNT", "reference" to now))["value"] as Number).toInt()
            assertEquals(1, reads(study) { repeat(2) { assertEquals(1, started()) } })
            answer("S2")
            assertEquals(2, started())
        }
        assertEquals(setOf("S1", "S2"), won())

        // A card already seen, answered again: its journal alone changes, and the Path is judged all the same
        assertEquals(1, reads(study) { answer("S1") })
    }
}
