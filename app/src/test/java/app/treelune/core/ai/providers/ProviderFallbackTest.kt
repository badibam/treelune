package app.treelune.core.ai.providers

import android.content.Context
import app.treelune.core.ai.data.SessionType
import app.treelune.core.ai.database.AIProviderConfigEntity
import app.treelune.core.ai.database.AISessionEntity
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What takes a routine's run over, and when (docs/AI.md, « Who calls what »). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProviderFallbackTest {

    @Test
    fun `taken on a refusal, a setting that cannot work and a second empty answer, never otherwise`() {
        val taken = AIFailure.entries.filter { ProviderFallback.takesOver(it, emptyAgain = false) }
        assertEquals(listOf(AIFailure.REFUSED, AIFailure.CONFIG), taken)
        assertEquals(listOf(AIFailure.REFUSED, AIFailure.EMPTY, AIFailure.CONFIG), AIFailure.entries.filter { ProviderFallback.takesOver(it, emptyAgain = true) })
    }

    @Test
    fun `a routine's own before the settings', none when it is the first choice itself`() {
        assertEquals("own", ProviderFallback.of("first", "own", "settings"))
        assertEquals("settings", ProviderFallback.of("first", null, "settings"))
        assertEquals(null, ProviderFallback.of("first", null, null))
        assertEquals(null, ProviderFallback.of("first", "first", "settings"))
        assertEquals(null, ProviderFallback.of("first", null, "first"))
    }

    @Test
    fun `a run goes over once, for the rest of it, a conversation never`() = runBlocking {
        val context: Context = RuntimeEnvironment.getApplication()
        val dao = AppDatabase.getDatabase(context).aiDao()
        val coordinator = Coordinator(context)
        dao.getAllProviderConfigs().forEach { dao.deleteProviderConfigById(it.id) }
        dao.insertProviderConfig(AIProviderConfigEntity("first", "claude", "First", "{}", true, false, 0, 0))
        dao.insertProviderConfig(AIProviderConfigEntity("second", "openai", "Second", "{}", false, true, 0, 0))
        suspend fun session(id: String, type: SessionType) = dao.insertSession(AISessionEntity(id = id, name = "S", type = type, routineId = null, scheduledExecutionTime = null,
            providerId = "first", fallbackProviderId = "second", providerSessionId = "", createdAt = 0, lastActivity = 0, isActive = false))
        session("run", SessionType.ROUTINE_RUN)
        session("chat", SessionType.CHAT)

        val taken = coordinator.processUserAction("ai_sessions.take_fallback", mapOf("session_id" to "run"))
        assertTrue(taken.error, taken.isSuccess)
        assertEquals("First", taken.data!!["first_name"])
        assertEquals("Second", taken.data!!["provider_name"])
        assertEquals("second", dao.getSession("run")!!.providerId)

        assertFalse(coordinator.processUserAction("ai_sessions.take_fallback", mapOf("session_id" to "run")).isSuccess)
        assertFalse(coordinator.processUserAction("ai_sessions.take_fallback", mapOf("session_id" to "chat")).isSuccess)
    }
}
