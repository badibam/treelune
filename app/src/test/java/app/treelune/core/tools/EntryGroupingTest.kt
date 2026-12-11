package app.treelune.core.tools

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.utils.JsonUtils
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
 * Entries grouped by a single choice field (EntryGrouping): a section per option in the order of
 * the options, an empty one hidden, those without a value last; the field kept a single choice
 * while it groups, its removal or its turning multiple refused at the config's saving.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EntryGroupingTest {

    private val context = RuntimeEnvironment.getApplication()
    private val coordinator = Coordinator(context)

    private fun aisle(multiple: Boolean = false) = mapOf("name" to "aisle", "display_name" to "Aisle", "type" to "CHOICE",
        "config" to mapOf("options" to ChoiceSettings.storedOptions(listOf("fruit", "dairy", "bakery"))) + (if (multiple) mapOf("multiple" to true) else emptyMap()))

    @Test
    fun `sections in the order of the options, empty ones hidden, those without a value last, in their order`() {
        val config = JsonUtils.toJSONObject(mapOf("extra_fields" to listOf(aisle()), EntryGrouping.KEY to "aisle"))
        val field = EntryGrouping.field(config)!!
        val items = listOf("milk" to "dairy", "bread" to null, "apple" to "fruit", "cheese" to "dairy", "cake" to "gone")
        val sections = EntryGrouping.sections(field, items, { it.second }, { "Without %1\$s" })
        assertEquals(listOf("fruit", "dairy", null), sections.map { it.option })
        assertEquals(listOf("apple", "milk", "cheese", "bread", "cake"), sections.flatMap { it.items }.map { it.first })
        assertEquals("Without Aisle", sections.last().title)
        // A multiple choice groups nothing
        assertEquals(null, EntryGrouping.field(JsonUtils.toJSONObject(mapOf("extra_fields" to listOf(aisle(multiple = true)), EntryGrouping.KEY to "aisle"))))
    }

    @Test
    fun `the field grouping a list cannot be removed nor turned multiple`() = runBlocking {
        val zone = coordinator.processUserAction("zones.create", mapOf("name" to "Home")).data!!["zone_id"]
        val config = mapOf("name" to "Shopping", "extra_fields" to listOf(aisle()), EntryGrouping.KEY to "aisle")
        val tool = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to "list", "config" to config))
        assertTrue(tool.error, tool.isSuccess)
        val id = tool.data!!["tool_instance_id"]
        assertFalse(coordinator.processUserAction("tools.update", mapOf("tool_instance_id" to id, "config" to config + ("extra_fields" to emptyList<Any>()))).isSuccess)
        assertFalse(coordinator.processUserAction("tools.update", mapOf("tool_instance_id" to id, "config" to config + ("extra_fields" to listOf(aisle(multiple = true))))).isSuccess)
        // Without grouping first, both pass
        val ungrouped = coordinator.processUserAction("tools.update", mapOf("tool_instance_id" to id, "config" to (config - EntryGrouping.KEY) + ("extra_fields" to emptyList<Any>())))
        assertTrue(ungrouped.error, ungrouped.isSuccess)
    }
}
