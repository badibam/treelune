package app.treelune.core.ai.enrichments

import app.treelune.core.ai.data.EnrichmentType
import app.treelune.core.ai.data.SystemMessageType
import app.treelune.core.ai.processing.AICommandProcessor
import app.treelune.core.ai.processing.UserCommandProcessor
import app.treelune.core.ai.prompts.CommandExecutor
import app.treelune.core.ai.prompts.toPromptSection
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.Source
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.demo.DemoFixture
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A tool's view read by TOOL_DATA (docs/AI.md), as a message's pointer sends it and as the AI asks
 * it, on the demo's deck Ripasso: the answers of a period, their dates as the AI reads them, what
 * each field means beside them; what the view does not take refused, naming what it has.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ViewPointerTest {

    private val deck = "demo-italian-deck"
    private val context get() = RuntimeEnvironment.getApplication()
    private val now = System.currentTimeMillis()

    private suspend fun act(action: String, params: Map<String, Any?>) = Coordinator(context).processUserAction(action, params)

    /** The demo, and two answers given today to a new card. */
    private suspend fun answered() {
        DemoFixture.installed(context)
        val card = (act("study.due", mapOf("tool_instance_id" to deck, "rule" to "ALL")).data!!["cards"] as List<*>).map { it as Map<*, *> }.first { it["kind"] == "new" }
        listOf("AGAIN", "GOOD").forEach {
            assertTrue(act("study.review", mapOf("tool_instance_id" to deck, "source_entry" to card["source_entry"], "direction" to card["direction"], "rating" to it)).isSuccess)
        }
    }

    private fun edge(edge: String) = mapOf("relative" to mapOf("unit" to "DAY", "offset" to 0, "edge" to edge))
    private val today = mapOf("start" to edge("START"), "end" to edge("END"))

    private fun pointer(entries: Boolean) = JSONObject(mapOf(
        "selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to deck), "view" to "reviews", "period" to today,
            "fields" to listOf("timestamp", "data.rating"), "sort" to listOf(mapOf("field" to "timestamp", "direction" to "asc"))),
        "attach" to mapOf("config" to false, "entries" to entries)))

    @Test
    fun aMessagesPointer_sendsTheAnswersOfThePeriod() = runBlocking {
        answered()
        val commands = EnrichmentProcessor(context, Coordinator(context)).generateCommands(EnrichmentType.POINTER, pointer(true).toString(), true)
        assertEquals("no schema of entries it does not send", listOf("TOOL_DATA"), commands.map { it.type })
        val read = CommandExecutor(context).executeCommands(UserCommandProcessor(context).processCommands(commands, now), SystemMessageType.DATA_ADDED, Source.USER, "enrichments", null)
        val text = read.promptResults.toPromptSection()
        assertTrue(text, "\"AGAIN\"" in text && "\"GOOD\"" in text)
        assertTrue("dates in ISO 8601: $text", Regex("\"timestamp\": \"\\d{4}-\\d{2}-\\d{2}T").containsMatchIn(text))
        assertTrue("what a field means: $text", "\"view\": \"reviews\"" in text && "\"data.rating\": " in text)
        assertFalse("a field not kept: $text", "stability" in text)
    }

    @Test
    fun aMention_saysHowToReadTheView() = runBlocking {
        DemoFixture.installed(context)
        val block = app.treelune.core.ai.data.MessageSegment.EnrichmentBlock(EnrichmentType.POINTER, pointer(false).toString())
        val text = EnrichmentText.load(context, listOf(block))
        assertTrue(text.prompt(block), "\"view\":\"reviews\"" in text.prompt(block))
        val label = app.treelune.core.strings.Strings.`for`(tool = "study", context = context).tool("view_reviews")
        assertTrue(text.display(block), label in text.display(block))
    }

    /** What the AI asks: the read's result, or its refusal. */
    private suspend fun asked(params: Map<String, Any?>): app.treelune.core.commands.CommandResult {
        val done = AICommandProcessor(context).processDataCommands(listOf(app.treelune.core.ai.data.DataCommand("q", "TOOL_DATA", mapOf("id" to deck) + params, true)), now)
        assertTrue("${done.errors}", done.errors.isEmpty())
        return done.executableCommands.single().let { act("${it.resource}.${it.operation}", it.params) }
    }

    @Test
    fun theAi_readsAView_filteredSortedAndByPages() = runBlocking {
        answered()
        val all = asked(mapOf("view" to "reviews", "fields" to listOf("id", "data.rating")))
        assertTrue(all.error, all.isSuccess)
        val rows = all.data!!["entries"] as List<*>
        val again = asked(mapOf("view" to "reviews", "fields" to listOf("data.rating"), "filters" to listOf(mapOf("left" to mapOf("field" to "data.rating"), "op" to "in", "right" to mapOf("constant" to listOf("AGAIN"))))))
        val kept = (again.data!!["entries"] as List<*>).map { ((it as Map<*, *>)["data"] as Map<*, *>)["rating"] }
        assertTrue("$kept", kept.isNotEmpty() && kept.all { it == "AGAIN" } && kept.size < rows.size)
        val second = asked(mapOf("view" to "reviews", "fields" to listOf("id", "data.rating"), "limit" to 1, "page" to 2))
        assertEquals(rows.drop(1).take(1), second.data!!["entries"])
        assertEquals(rows.size, (second.data!!["pagination"] as Map<*, *>)["total_entries"])
    }

    @Test
    fun whatTheViewDoesNotTake_isRefused_namingWhatItHas() = runBlocking {
        DemoFixture.installed(context)
        assertTrue(asked(mapOf("view" to "answers", "fields" to listOf("id"))).error.orEmpty().contains("reviews"))
        assertTrue(asked(mapOf("view" to "reviews", "fields" to listOf("data.nothing"))).error.orEmpty().contains("data.rating"))
        assertFalse("a period on cards", asked(mapOf("view" to "cards", "fields" to listOf("id"), "period" to today)).isSuccess)
        assertFalse("running", asked(mapOf("view" to "reviews", "fields" to listOf("id"), "running" to true)).isSuccess)
    }
}
