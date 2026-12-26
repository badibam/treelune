package app.treelune.tools.study

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What designates a shortcut (StudyShortcuts), on the demo's deck: its id given at its creation, still its own once renamed; deleted, it reads so. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StudyShortcutsTest {

    private val deck = "demo-italian-deck"

    @Test
    fun `a shortcut is referenced by its id, renamed or not, and deleted with it`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        app.treelune.core.demo.DemoFixture.installed(context)
        suspend fun done(operation: String, params: Map<String, Any?>): Map<String, Any?> =
            Coordinator(context).processUserAction(operation, params).let { assertTrue("$operation: ${it.error}", it.isSuccess); it.data.orEmpty() }
        suspend fun config() = (done("tools.get", mapOf("tool_instance_id" to deck))["tool_instance"] as Map<*, *>)["config"] as Map<*, *>
        suspend fun keep(shortcuts: List<Map<*, *>>) = done("tools.update", mapOf("tool_instance_id" to deck, "config" to config() + ("shortcuts" to shortcuts)))
        suspend fun named() = (done("references.names", mapOf("references" to listOf(mapOf("kind" to "ROW", "id" to deck, "view" to "shortcuts", "row" to "s_voyage"))))["references"] as List<*>).single() as Map<*, *>

        keep(listOf(mapOf("name" to "Voyage", "values" to mapOf("extra.theme" to listOf("travel")))))
        assertEquals("Voyage", named()["name"])
        val stored = (config()["shortcuts"] as List<*>).single() as Map<*, *>
        assertEquals("s_voyage", stored["id"])
        keep(listOf(stored + ("name" to "Vacances")))
        assertEquals("Vacances", named()["name"])
        keep(emptyList())
        assertEquals(true, named()["deleted"])
    }
}
