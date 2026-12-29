package app.treelune.tools.sequence

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.tools.PlannedTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A session abandoned leaves things as if it had never been started (docs/TOOLS.md, « Session (Sequence) »). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SequenceAbandonTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val coordinator get() = Coordinator(context)

    private suspend fun ok(operation: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(operation, params)
        assertNull("$operation: ${result.error}", result.error)
        return result.data.orEmpty()
    }

    private suspend fun tool(): String {
        val zone = ok("zones.create", mapOf("name" to "Body"))["zone_id"] as String
        return ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "sequence",
            "config" to mapOf("name" to "Timer", SequenceVariants.VARIANT to SequenceVariants.TIMER, SequenceVariants.TIMER_DURATION to 60_000L)))["tool_instance_id"] as String
    }

    private suspend fun entry(id: String): ToolDataEntity? = AppDatabase.getDatabase(context).toolDataDao().getById(id)

    /** Stopped, then abandoned; no test leaves a session under way, which would hold the others' (one in the app). */
    private suspend fun abandoned(id: String) {
        ok("sequence.stop", mapOf("id" to id))
        ok("sequence.abandon", mapOf("id" to id))
    }

    @Test
    fun `one that was not planned is deleted, and another may start`() = runBlocking {
        val tool = tool()
        val id = ok("sequence.start", mapOf("tool_instance_id" to tool))["id"] as String
        assertFalse("running, it is stopped first", coordinator.processUserAction("sequence.abandon", mapOf("id" to id)).status == app.treelune.core.commands.CommandStatus.SUCCESS)
        abandoned(id)
        assertNull(entry(id))
        abandoned(ok("sequence.start", mapOf("tool_instance_id" to tool))["id"] as String)
    }

    @Test
    fun `a planned one waits again at its planned time, as it was`() = runBlocking {
        val tool = tool()
        val id = ok("sequence.plan", mapOf("tool_instance_id" to tool))["id"] as String
        val before = entry(id)!!
        // Started later than planned: its date moves, and comes back
        delay(20)
        assertEquals(id, ok("sequence.start", mapOf("tool_instance_id" to tool))["id"])
        assertTrue(entry(id)!!.timestamp!! > before.timestamp!!)
        abandoned(id)
        val after = entry(id)!!
        assertEquals(before.timestamp, after.timestamp)
        assertEquals(JSONObject(before.data).toString(), JSONObject(after.data).toString())
        assertEquals(JSONObject(before.state!!).toString(), JSONObject(after.state!!).toString())
        assertFalse(JSONObject(after.state!!).has(PlannedTime.KEY))
        assertEquals("the same one starts again", id, ok("sequence.start", mapOf("tool_instance_id" to tool))["id"])
        abandoned(id)
    }
}
