package app.treelune.core.look

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A thing's name and description longer than its form takes: refused when written, whoever writes, rather than stored and shown in error. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LookLengthTest {

    @Test
    fun `a description too long is refused, for a tool, a zone, a variable and a readout`() = runBlocking {
        val coordinator = Coordinator(RuntimeEnvironment.getApplication())
        val zone = coordinator.processUserAction("zones.create", mapOf("name" to "Home")).data!!["zone_id"] as String
        fun writes(description: String): List<Pair<String, Map<String, Any?>>> = listOf(
            "zones.create" to mapOf("name" to "Zone ${description.length}", "description" to description),
            "tools.create" to mapOf("zone_id" to zone, "tooltype" to "notes", "config" to mapOf("name" to "Notes ${description.length}", "description" to description)),
            "variables.create" to mapOf("zone_id" to zone, "name" to "v${description.length}", "label" to "V", "description" to description,
                "definition" to mapOf("values" to listOf(mapOf("key" to "value", "formula" to "1 + 1")))),
            "readouts.create" to mapOf("zone_id" to zone, "name" to "R ${description.length}", "description" to description, "core" to "x", "target" to mapOf("kind" to "APP"))
        )
        writes("d".repeat(250)).forEach { (action, params) -> coordinator.processUserAction(action, params).let { assertTrue("$action: ${it.error}", it.isSuccess) } }
        writes("d".repeat(251)).forEach { (action, params) -> coordinator.processUserAction(action, params).let { assertFalse(action, it.isSuccess) } }
    }
}
