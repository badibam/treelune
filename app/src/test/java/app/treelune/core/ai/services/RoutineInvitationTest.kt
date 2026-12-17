package app.treelune.core.ai.services

import app.treelune.core.ai.data.RoutineMessage
import app.treelune.core.ai.data.RoutineSettings
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A routine's invitation to its conversation (RoutineInvitations): it marks the routine until it is
 * opened or ignored, its page reading it, and the occurrence it was for stays, so that the same one
 * does not invite again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoutineInvitationTest {

    private val context = RuntimeEnvironment.getApplication()
    private val coordinator = Coordinator(context)
    private val dao get() = AppDatabase.getDatabase(context).aiDao()

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<*, *> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data ?: emptyMap<String, Any?>()
    }

    @Test
    fun `an invitation waits until it is opened or ignored, its occurrence kept`() = runBlocking {
        val zone = ok("zones.create", mapOf("name" to "Garden"))["zone_id"]
        val id = ok("routines.create", mapOf("zone_id" to zone, "name" to "Sunday", "identity_id" to null, "provider_id" to null, "is_enabled" to false,
            "usage" to RoutineSettings.USAGE_CONVERSATION, "message" to listOf(mapOf("type" to RoutineMessage.TEXT, "text" to "hi"))))["routine_id"] as String
        suspend fun waiting() = (ok("routines.waiting", mapOf("zone_id" to zone))["routines"] as Map<*, *>)[id]
        suspend fun read() = ok("routines.get", mapOf("routine_id" to id))["routine"] as Map<*, *>

        for (answer in listOf("invitation_ignored", "invitation_opened")) {
            dao.setRoutineInvitation(id, 1_000L, waiting = true)
            assertEquals(1, (waiting() as Number).toInt())
            assertEquals(true, read()["invitation_waiting"])
            ok("routines.$answer", mapOf("routine_id" to id))
            assertNull(answer, waiting())
            assertEquals(answer, false, read()["invitation_waiting"])
            assertEquals(answer, 1_000L, (read()["invited_for"] as Number).toLong())
        }
    }
}
