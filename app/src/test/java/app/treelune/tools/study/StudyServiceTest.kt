package app.treelune.tools.study

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.tools.study.ui.SessionState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * What docs/TOOLS.md, « Study » promises of the answers, through the dispatcher as a screen calls
 * it: for the lines of another tool, on the demo's Ripasso, an entry made at the first answer, its
 * journal the tool's alone, undone from the last answer, the entry gone with it; for questions
 * written here, an ordinary entry, judged by the app, its answers kept whatever is corrected
 * around them, a report lifted by the correction, a question removed taking its own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StudyServiceTest {

    private val deck = "demo-italian-deck"
    private val context get() = RuntimeEnvironment.getApplication()

    private suspend fun act(operation: String, params: Map<String, Any?>) = Coordinator(context).processUserAction(operation, params)

    private suspend fun done(operation: String, params: Map<String, Any?>): Map<String, Any?> =
        act(operation, params).let { assertTrue("$operation: ${it.error}", it.isSuccess); it.data.orEmpty() }

    private suspend fun entry(id: String) = done("tool_data.get_single", mapOf("entry_id" to id))["entry"] as Map<*, *>

    private fun reviews(entry: Map<*, *>) = ((entry["state"] as? Map<*, *>)?.get("reviews") as? List<*>).orEmpty().map { it as Map<*, *> }

    @Test
    fun `a line's answers make its entry, written by the tool alone and undone from the last`() = runBlocking {
        app.treelune.core.demo.DemoFixture.installed(context)
        val counts = done("study.counts", mapOf("tool_instance_id" to deck))
        val series = (counts["series"] as List<*>).map { it as Map<*, *> }.single()
        val tiles = (series["values"] as List<*>).map { it as Map<*, *> }
        assertEquals(setOf("food", "home", "travel"), tiles.map { it["value"] }.toSet())
        assertTrue(tiles.none { it["label"] == it["value"] })

        // The cards, with their faces: the Italian word first on the front of d_it
        val due = done("study.due", mapOf("tool_instance_id" to deck, "rule" to "ALL"))
        val cards = (due["cards"] as List<*>).map { it as Map<*, *> }
        val asked = cards.first { it["direction"] == "d_it" }
        val front = (asked["front"] as List<*>).map { it as Map<*, *> }
        assertEquals("name", front.first()["field"])
        assertTrue((asked["source_entry"] as String).endsWith(front.first()["value"] as String))

        // One never answered
        val card = cards.first { it["kind"] == "new" }
        val line = card["source_entry"] as String
        val direction = card["direction"] as String
        val designated = mapOf("tool_instance_id" to deck, "source_entry" to line, "direction" to direction)
        val first = done("study.review", designated + ("rating" to "AGAIN"))
        val second = done("study.review", designated + ("rating" to "GOOD"))
        val id = first["id"] as String
        assertEquals("one entry a card", id, second["id"])
        assertEquals(listOf("AGAIN", "GOOD"), reviews(entry(id)).map { it["rating"] })
        assertEquals("GOOD", (entry(id)["state"] as Map<*, *>)["last_rating"])

        // An ordinary write of the entry or of its journal is refused
        val written = act("tool_data.create", mapOf("tool_instance_id" to deck,
            "data" to mapOf("source_entry" to mapOf("kind" to "ENTRY", "id" to line), "direction" to direction)))
        assertFalse("an ordinary write of a line's entry", written.isSuccess)
        assertFalse("the journal rewritten", act("tool_data.update", mapOf("id" to id, "state" to mapOf("reviews" to emptyList<Any>()))).isSuccess)

        done("study.undo", designated)
        assertEquals(listOf("AGAIN"), reviews(entry(id)).map { it["rating"] })
        done("study.undo", designated)
        assertFalse("the line is new again", act("tool_data.get_single", mapOf("entry_id" to id)).isSuccess)
        assertFalse(act("study.undo", designated).isSuccess)

        assertFalse(act("study.review", designated + ("rating" to "PERFECT")).isSuccess)
        assertFalse(act("study.review", designated + mapOf("source_entry" to "demo-food-oats", "rating" to "GOOD")).isSuccess)

        // The tile's dot counts the cards due over the whole tool
        val waiting = done("tools.waiting", mapOf("zone_id" to "demo-italian"))
        assertEquals((counts["due"] as Number).toInt(), ((waiting["tools"] as Map<*, *>)[deck] as Number).toInt())
    }

    private suspend fun tool(rhythm: String? = null): String = done("tools.create", mapOf("zone_id" to "demo-italian", "tooltype" to "study", "config" to mapOf(
        "name" to "Cardiology", "content" to "written", "new_per_day" to 20, "reviews_per_day" to 200, "desired_retention" to 0.9,
        "rhythm" to (rhythm ?: "automatic"),
        "extra_fields" to listOf(mapOf("display_name" to "Rank", "type" to "TEXT", "config" to mapOf("length" to "SHORT")))
    )))["tool_instance_id"] as String

    private fun choices(text: String) = mapOf("text" to text, "answer" to listOf("a", "d"), "scoring" to "by_errors",
        "field" to mapOf("type" to "CHOICE", "config" to mapOf("multiple" to true, "options" to listOf("a", "b", "c", "d").map { mapOf("value" to it, "label" to "Option $it") })))

    private fun short(text: String, answer: String) = mapOf("text" to text, "answer" to answer, "field" to mapOf("type" to "TEXT", "config" to mapOf("length" to "SHORT")))

    private fun items(entry: Map<*, *>) = ((entry["data"] as Map<*, *>)["questions"] as List<*>).map { it as Map<*, *> }

    @Test
    fun `questions written here are judged, kept, reported and corrected`() = runBlocking {
        app.treelune.core.demo.DemoFixture.installed(context)
        val tool = tool()
        val id = done("tool_data.create", mapOf("tool_instance_id" to tool, "name" to "Heart failure",
            "data" to mapOf("type" to "questions", "questions" to listOf(choices("Which signs?"), short("Which valve?", "Mitral"))), "extra" to mapOf("rank" to "A")))["id"] as String
        val (signs, valve) = items(entry(id)).map { it["id"] as String }
        fun on(item: String) = mapOf("tool_instance_id" to tool, "entry" to id, "item" to item)
        assertEquals(2, (done("study.counts", mapOf("tool_instance_id" to tool))["new"] as Number).toInt())

        // Right in part: to review again, its points counted
        val part = done("study.review", on(signs) + ("answer" to listOf("a")))
        assertEquals("AGAIN", part["rating"])
        assertEquals(0.5, (part["points"] as Number).toDouble(), 0.0)
        assertFalse("a wrong answer rated easy", act("study.review", on(signs) + mapOf("answer" to listOf("a"), "rating" to "EASY")).isSuccess)
        assertFalse("a right answer without its rating", act("study.review", on(valve) + ("answer" to "mitral")).isSuccess)
        assertEquals(true, done("study.review", on(valve) + mapOf("answer" to " MITRAL ", "rating" to "GOOD"))["right"])
        assertEquals(true, done("study.review", on(valve) + mapOf("answer" to "mitrale", "rating" to "HARD", "was_right" to true))["right"])
        done("study.accept", on(valve) + ("answer" to "mitrale"))
        assertEquals(listOf("mitrale"), items(entry(id)).last()["accepted"])

        // Reported, then corrected without its ids: the answers stay with it, the report goes
        done("study.report", on(signs) + ("note" to "b is debatable"))
        assertEquals(true, (entry(id)["state"] as Map<*, *>)["reported"])
        assertFalse("a reported question answered", act("study.review", on(signs) + ("answer" to listOf("a"))).isSuccess)
        assertEquals(1, (done("study.counts", mapOf("tool_instance_id" to tool))["reported"] as Number).toInt())
        done("tool_data.update", mapOf("id" to id, "data" to mapOf("questions" to listOf(choices("Which signs?") + ("answer" to listOf("a", "b")), short("Which valve?", "Mitral")))))
        val corrected = entry(id)
        assertEquals(listOf(signs, valve), items(corrected).map { it["id"] })
        assertEquals(3, reviews(corrected).size)
        assertEquals(null, (corrected["state"] as Map<*, *>)["reports"])

        // A question removed takes its answers along
        done("tool_data.update", mapOf("id" to id, "data" to mapOf("questions" to listOf(items(corrected).last()))))
        assertEquals(setOf(valve), reviews(entry(id)).map { it["item"] }.toSet())

        // One row per answer, dated
        val read = done("readings.read", mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to tool), "view" to "reviews",
            "filters" to listOf(mapOf("left" to mapOf("field" to "data.rating"), "op" to "in", "right" to mapOf("constant" to listOf("GOOD", "HARD")))),
            "sort" to listOf(mapOf("field" to "timestamp", "direction" to "desc"))), "reduction" to "COUNT", "reference" to System.currentTimeMillis()))
        assertEquals(2, (read["value"] as Number).toInt())
    }

    @Test
    fun `in the manual rhythm a session is done again at will, and its last attempt read`() = runBlocking {
        app.treelune.core.demo.DemoFixture.installed(context)
        val tool = tool("manual")
        val id = done("tool_data.create", mapOf("tool_instance_id" to tool, "data" to mapOf("type" to "questions", "questions" to listOf(
            short("Which valve?", "Mitral"), mapOf("text" to "Why?", "back" to mapOf("text" to "Because"))))))["id"] as String
        val (valve, why) = items(entry(id)).map { it["id"] as String }
        fun on(item: String) = mapOf("tool_instance_id" to tool, "entry" to id, "item" to item)
        suspend fun counts() = done("study.counts", mapOf("tool_instance_id" to tool)).let { c -> listOf("due", "cards", "passed").map { (c[it] as Number).toInt() } }
        suspend fun session(options: SessionState.Options = SessionState.Options()) = SessionState.started(done("study.due", mapOf("tool_instance_id" to tool)), options, 0L)
        assertEquals(listOf(0, 2, 0), counts())

        // Right as the app judges it: no one is asked how easy it was
        assertEquals("GOOD", done("study.review", on(valve) + ("answer" to "mitral"))["rating"])
        assertFalse("rated by the person alone", act("study.review", on(why)).isSuccess)
        done("study.review", on(why) + ("rating" to "AGAIN"))
        assertEquals("a failed card is not due", listOf(0, 2, 1), counts())

        // Both cards asked again at once, once each, the failed one not coming back
        var session = session()
        assertEquals(2, session.total)
        session = session.rated(Fsrs.Rating.AGAIN, null, 1L).rated(Fsrs.Rating.GOOD, null, 2L)
        assertTrue(session.over)
        assertEquals(1 to 2, session.passed)

        // The last attempt alone counts
        done("study.review", on(valve) + ("answer" to "aortic"))
        assertEquals(listOf(0, 2, 0), counts())

        // Nothing due in the view either, until the rhythm is automatic: the memory was kept all along
        suspend fun due() = (done("readings.read", mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to tool), "view" to "cards",
            "filters" to listOf(mapOf("left" to mapOf("field" to "data.due"), "op" to "=", "right" to mapOf("constant" to true))),
            "sort" to listOf(mapOf("field" to "timestamp", "direction" to "desc"))),
            "reduction" to "COUNT", "reference" to System.currentTimeMillis()))["value"] as Number).toInt()
        assertEquals(0, due())
        @Suppress("UNCHECKED_CAST")
        val config = (done("tools.get", mapOf("tool_instance_id" to tool))["tool_instance"] as Map<*, *>)["config"] as Map<String, Any?>
        done("tools.update", mapOf("tool_instance_id" to tool, "config" to config + ("rhythm" to "automatic")))
        assertEquals(2, due())
        assertEquals(3, reviews(entry(id)).size)
    }

    @Test
    fun `a question that cannot be reviewed is refused, saying why`() = runBlocking {
        app.treelune.core.demo.DemoFixture.installed(context)
        val tool = tool()
        suspend fun refused(data: Map<String, Any?>) = act("tool_data.create", mapOf("tool_instance_id" to tool, "data" to data)).let { assertFalse("written: $data", it.isSuccess); it.error!! }
        fun one(question: Map<String, Any?>) = mapOf("type" to "questions", "questions" to listOf(question))
        refused(one(mapOf("text" to "Nothing to find")))
        refused(one(choices("An answer not offered") + ("answer" to listOf("z"))))
        refused(one(choices("Says three to tick, two are right") + ("pick" to 3)))
        refused(one(short("No answer", "") - "answer"))
        refused(one(short("A setting of another form", "x") + ("pick" to 1)))
        refused(mapOf("type" to "text_holes", "segments" to listOf(mapOf("text" to "No hole at all"))))
        refused(mapOf("type" to "poem"))
        // What a person alone or the app writes: never the journal
        assertFalse(act("tool_data.create", mapOf("tool_instance_id" to tool, "data" to one(short("Q", "a")), "state" to mapOf("reviews" to emptyList<Any>()))).isSuccess)
    }
}
