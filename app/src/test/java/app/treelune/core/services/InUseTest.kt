package app.treelune.core.services

import android.content.Context
import app.treelune.core.ai.database.AIProviderConfigEntity
import app.treelune.core.ai.data.RoutineMessage
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * What docs/AI.md promised of a provider or an identity about to be deleted: an identity's
 * deletion is refused while a zone or a routine names it, the refusal naming them (InUse); a
 * provider is deleted, the routines that call it left without one and turned off, named in the
 * answer, the default needing a successor while others remain.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InUseTest {

    private lateinit var context: Context
    private lateinit var coordinator: Coordinator
    private val database get() = AppDatabase.getDatabase(context)

    @Before
    fun setUp() = runBlocking {
        context = RuntimeEnvironment.getApplication()
        coordinator = Coordinator(context)
        // The database is a singleton shared by the whole run: start from a clean providers table,
        // so a test's "the last provider" is the last one it created.
        database.aiDao().getAllProviderConfigs().forEach { database.aiDao().deleteProviderConfigById(it.id) }
        // Nor a routine of another test, which would call one
        database.aiDao().getAllRoutines().forEach { coordinator.processUserAction("routines.delete", mapOf("routine_id" to it.id)) }
    }

    private suspend fun provider(id: String, name: String, isDefault: Boolean, isFallback: Boolean = false) =
        database.aiDao().insertProviderConfig(AIProviderConfigEntity(id, "claude", name, "{}", isDefault, isFallback, 0, 0))

    private suspend fun zone(name: String): String {
        val created = coordinator.processUserAction("zones.create", mapOf("name" to name))
        assertTrue(created.error, created.isSuccess)
        return created.data!!["zone_id"] as String
    }

    private suspend fun routine(zoneId: String, name: String, providerId: String?, fallbackId: String? = null): String {
        val created = coordinator.processUserAction("routines.create", mapOf(
            "zone_id" to zoneId,
            "name" to name,
            "identity_id" to null,
            "provider_id" to providerId,
            "fallback_provider_id" to fallbackId,
            "is_enabled" to true,
            "message" to listOf(mapOf("type" to RoutineMessage.TEXT, "text" to "Hi"))
        ))
        assertTrue(created.error, created.isSuccess)
        return created.data!!["routine_id"] as String
    }

    @Test
    fun `a provider a routine calls is deleted, the routine left without one and turned off`() = runBlocking {
        provider("claude", "Claude", isDefault = true)
        val routineId = routine(zone("Garden"), "Weekly review", "claude")

        val deleted = coordinator.processUserAction("ai_provider_config.delete", mapOf("provider_id" to "claude"))
        assertTrue(deleted.error, deleted.isSuccess)
        assertEquals(listOf("Weekly review"), deleted.data!!["routines_stopped"])
        assertEquals(null, database.aiDao().getProviderConfig("claude"))
        val routine = database.aiDao().getRoutineById(routineId)!!
        assertEquals(null, routine.providerId)
        assertFalse(routine.isEnabled)
    }

    @Test
    fun `a routine that falls back on a provider deleted only loses its fallback, the settings' gone with it`() = runBlocking {
        provider("alpha", "Alpha", isDefault = true)
        provider("beta", "Beta", isDefault = false, isFallback = true)
        val routineId = routine(zone("Garden"), "Evening", "alpha", "beta")

        val deleted = coordinator.processUserAction("ai_provider_config.delete", mapOf("provider_id" to "beta"))
        assertTrue(deleted.error, deleted.isSuccess)
        assertEquals(emptyList<String>(), deleted.data!!["routines_stopped"])
        val routine = database.aiDao().getRoutineById(routineId)!!
        assertEquals("alpha", routine.providerId)
        assertEquals(null, routine.fallbackProviderId)
        assertTrue(routine.isEnabled)
        assertEquals(null, database.aiDao().getFallbackProviderConfig())
    }

    @Test
    fun `a routine on the settings' choice is on while there is one, and turned off with the last provider`() = runBlocking {
        provider("alpha", "Alpha", isDefault = true)
        val routineId = routine(zone("Garden"), "Morning", null)
        assertEquals(listOf("Morning"), coordinator.processUserAction("ai_provider_config.get", mapOf("provider_id" to "alpha")).data!!["used_by_routines"])

        val deleted = coordinator.processUserAction("ai_provider_config.delete", mapOf("provider_id" to "alpha"))
        assertTrue(deleted.error, deleted.isSuccess)
        assertFalse(database.aiDao().getRoutineById(routineId)!!.isEnabled)

        // Off, and not turned on again without a provider
        assertFalse(coordinator.processUserAction("routines.update", mapOf("routine_id" to routineId, "is_enabled" to true)).isSuccess)
    }

    @Test
    fun `the fallback choice is marked and unmarked, one at most`() = runBlocking {
        provider("alpha", "Alpha", isDefault = true)
        provider("beta", "Beta", isDefault = false)
        assertTrue(coordinator.processUserAction("ai_provider_config.set_fallback", mapOf("provider_id" to "alpha")).isSuccess)
        assertTrue(coordinator.processUserAction("ai_provider_config.set_fallback", mapOf("provider_id" to "beta")).isSuccess)
        assertEquals("beta", database.aiDao().getFallbackProviderConfig()!!.id)
        assertEquals(1, database.aiDao().getAllProviderConfigs().count { it.isFallback })
        assertTrue(coordinator.processUserAction("ai_provider_config.set_fallback", mapOf("provider_id" to null)).isSuccess)
        assertEquals(null, database.aiDao().getFallbackProviderConfig())
    }

    @Test
    fun `a provider nothing names is deleted, the default needing a successor while others remain`() = runBlocking {
        provider("alpha", "Alpha", isDefault = true)
        provider("beta", "Beta", isDefault = false)

        val refused = coordinator.processUserAction("ai_provider_config.delete", mapOf("provider_id" to "alpha"))
        assertFalse(refused.isSuccess)

        val deleted = coordinator.processUserAction("ai_provider_config.delete", mapOf("provider_id" to "alpha", "new_default_id" to "beta"))
        assertTrue(deleted.error, deleted.isSuccess)
        assertEquals("beta", database.aiDao().getDefaultProviderConfig()!!.id)

        // The last one goes without a successor
        val last = coordinator.processUserAction("ai_provider_config.delete", mapOf("provider_id" to "beta"))
        assertTrue(last.error, last.isSuccess)
        assertEquals(null, database.aiDao().getDefaultProviderConfig())
    }

    @Test
    fun `an identity a routine names refuses its deletion, naming it`() = runBlocking {
        val created = coordinator.processUserAction("identities.create", mapOf("name" to "Stan Prokopenko", "language" to "en"))
        assertTrue(created.error, created.isSuccess)
        val identityId = created.data!!["identity_id"] as String

        val zoned = coordinator.processUserAction("zones.create", mapOf("name" to "Art"))
        assertTrue(zoned.error, zoned.isSuccess)
        val zoneId = zoned.data!!["zone_id"] as String
        val routine = coordinator.processUserAction("routines.create", mapOf(
            "zone_id" to zoneId,
            "name" to "Studio",
            "identity_id" to identityId,
            "provider_id" to null,
            "is_enabled" to false,
            "message" to listOf(mapOf("type" to RoutineMessage.TEXT, "text" to "Hi"))
        ))
        assertTrue(routine.error, routine.isSuccess)

        val users = InUse.identity(database, identityId)
        assertEquals(listOf("Studio"), users.routines)

        val refused = coordinator.processUserAction("identities.delete", mapOf("identity_id" to identityId))
        assertFalse(refused.isSuccess)
        assertTrue(refused.error, refused.error!!.contains("Studio"))
    }
}
