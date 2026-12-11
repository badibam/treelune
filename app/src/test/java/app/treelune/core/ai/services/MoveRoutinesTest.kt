package app.treelune.core.ai.services

import app.treelune.core.ai.data.RoutineMessage
import app.treelune.core.ai.database.AIProviderConfigEntity
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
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
 * Routines moved from a provider's page (ai_provider_config.move_routines): those that name it,
 * listed with their roles, moved to another provider or to the settings' choice, each keeping its
 * role; a routine that does not name it refuses the whole; one step of the history, undone at once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MoveRoutinesTest {

    private val context = RuntimeEnvironment.getApplication()
    private val coordinator = Coordinator(context)
    private val dao get() = AppDatabase.getDatabase(context).aiDao()

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        @Suppress("UNCHECKED_CAST")
        return (result.data ?: emptyMap<String, Any?>()) as Map<String, Any?>
    }

    @Test
    fun `routines naming a provider moved to another, each keeping its role, all or none, undone at once`() = runBlocking {
        dao.getAllProviderConfigs().forEach { dao.deleteProviderConfigById(it.id) }
        dao.insertProviderConfig(AIProviderConfigEntity("old", "claude", "Old", "{}", true, false, 0, 0))
        dao.insertProviderConfig(AIProviderConfigEntity("new", "openai", "New", "{}", false, false, 0, 0))
        val zone = ok("zones.create", mapOf("name" to "Garden"))["zone_id"]
        suspend fun routine(name: String, provider: String?, fallback: String?) = ok("routines.create", mapOf(
            "zone_id" to zone, "name" to name, "identity_id" to null, "provider_id" to provider, "fallback_provider_id" to fallback, "is_enabled" to false,
            "message" to listOf(mapOf("type" to RoutineMessage.TEXT, "text" to "hi"))))["routine_id"] as String
        val first = routine("Morning", "old", null)
        val fallback = routine("Evening", null, "old")
        val settings = routine("Noon", null, null)

        // Listed with their roles, the one following the settings left out
        val calling = (ok("ai_provider_config.get", mapOf("provider_id" to "old"))["calling_routines"] as List<*>).map { it as Map<*, *> }
        assertEquals(listOf("Evening", "Morning"), calling.map { it["name"] })
        assertEquals(true, calling.first { it["id"] == first }["first_choice"])
        assertEquals(true, calling.first { it["id"] == fallback }["fallback"])

        // One that does not name it refuses the whole
        assertFalse(coordinator.processUserAction("ai_provider_config.move_routines",
            mapOf("provider_id" to "old", "routine_ids" to listOf(first, settings), "to" to "new")).isSuccess)
        assertEquals("old", dao.getRoutineById(first)!!.providerId)

        assertEquals(2, (ok("ai_provider_config.move_routines", mapOf("provider_id" to "old", "routine_ids" to listOf(first, fallback), "to" to "new"))["moved"] as Number).toInt())
        assertEquals("new", dao.getRoutineById(first)!!.providerId)
        assertNull(dao.getRoutineById(first)!!.fallbackProviderId)
        assertNull(dao.getRoutineById(fallback)!!.providerId)
        assertEquals("new", dao.getRoutineById(fallback)!!.fallbackProviderId)

        // One step, undone at once
        @Suppress("UNCHECKED_CAST")
        val step = (ok("history.list", mapOf("limit" to 1))["steps"] as List<Map<String, Any?>>).single()["id"]
        ok("history.undo", mapOf("id" to step))
        assertEquals("old", dao.getRoutineById(first)!!.providerId)
        assertEquals("old", dao.getRoutineById(fallback)!!.fallbackProviderId)

        // To the settings' choice
        ok("ai_provider_config.move_routines", mapOf("provider_id" to "old", "routine_ids" to listOf(first), "to" to null))
        assertNull(dao.getRoutineById(first)!!.providerId)
    }
}
