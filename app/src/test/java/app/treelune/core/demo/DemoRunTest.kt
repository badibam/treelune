package app.treelune.core.demo

import app.treelune.core.ai.data.MessageSender
import app.treelune.core.ai.database.runWaits
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The run a routine of the demo comes with: read as a run of the AI's, waiting for nobody and costing nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DemoRunTest {

    private val run = JSONObject().put("id", "demo-run").put("summary", "Three words added").put("messages", JSONArray()
        .put(JSONObject().put("ai", JSONObject().put("pre_text", "I read the last lesson again.")))
        .put(JSONObject().put("system", JSONObject().put("type", "DATA_ADDED").put("summary", "1 entry read").put("command_results", JSONArray())))
        .put(JSONObject().put("ai", JSONObject().put("pre_text", "The lesson is written.").put("completed", true))))

    @Test
    fun `its messages follow one another, each by who wrote it, without a call made`() {
        val messages = DemoRun.messages(run, emptyList(), 1_000L)
        assertEquals(listOf(MessageSender.AI, MessageSender.SYSTEM, MessageSender.AI), messages.map { it.sender })
        assertTrue(messages.zipWithNext().all { (a, b) -> a.timestamp < b.timestamp })
        assertTrue(messages.all { it.modelId == null && !it.usageUnknown && it.inputTokens + it.outputTokens == 0 })
    }

    @Test
    fun `it is over and seen, nothing waiting on the routine's tile`() {
        assertFalse(DemoRun.session(run, "demo-routine", "Lesson", null, 1_000L).runWaits())
    }

    @Test
    fun `a message that does not read refuses the run`() {
        val broken = JSONObject(run.toString()).put("messages", JSONArray().put(JSONObject().put("ai", JSONObject().put("text", "?"))))
        assertThrows(IllegalStateException::class.java) { DemoRun.messages(broken, emptyList(), 0L) }
    }
}
