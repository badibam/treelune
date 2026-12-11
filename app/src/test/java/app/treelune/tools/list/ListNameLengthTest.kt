package app.treelune.tools.list

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.NameLength
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The length of a List's items, set in its config as a Records tool's names (NameLength): short
 * by default, an item longer than its length refused; shortened, the longer items cut to it,
 * the change agreed to first.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ListNameLengthTest {

    private val context = RuntimeEnvironment.getApplication()
    private val coordinator = Coordinator(context)

    @Test
    fun `an item as long as the config allows, cut once the length is shortened and the change agreed to`() = runBlocking {
        val zone = coordinator.processUserAction("zones.create", mapOf("name" to "Home")).data!!["zone_id"]
        val sentence = "Call the plumber about the leak under the kitchen sink, and ask whether the old pipes should be replaced this winter"
        assertTrue(sentence.length in 61..250)

        // Short by default: the sentence is refused
        val short = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to "list", "config" to mapOf("name" to "Chores")))
        val shortId = short.data!!["tool_instance_id"]
        assertFalse(coordinator.processUserAction("tool_data.create", mapOf("tool_instance_id" to shortId, "name" to sentence)).isSuccess)

        val config = mapOf("name" to "Chores", NameLength.KEY to "MEDIUM")
        val tool = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to "list", "config" to config))
        assertTrue(tool.error, tool.isSuccess)
        val toolId = tool.data!!["tool_instance_id"]
        val item = coordinator.processUserAction("tool_data.create", mapOf("tool_instance_id" to toolId, "name" to sentence))
        assertTrue(item.error, item.isSuccess)

        // Shortened: refused until agreed to, the names to cut counted
        val shorter = config + (NameLength.KEY to "SHORT")
        val asked = coordinator.processUserAction("tools.update", mapOf("tool_instance_id" to toolId, "config" to shorter))
        assertFalse(asked.isSuccess)
        assertEquals(1, ((asked.data?.get("migration") as? Map<*, *>)?.get("names_cut") as? Number)?.toInt())
        val agreed = coordinator.processUserAction("tools.update", mapOf("tool_instance_id" to toolId, "config" to shorter, "confirm_migration" to true))
        assertTrue(agreed.error, agreed.isSuccess)
        val read = coordinator.processUserAction("tool_data.get_single", mapOf("entry_id" to item.data!!["id"]))
        val name = ((read.data!!["entry"] as Map<*, *>)["name"] as String)
        assertTrue(name, name.length <= 60 && sentence.startsWith(name))
    }
}
