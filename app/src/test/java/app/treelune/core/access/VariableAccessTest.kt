package app.treelune.core.access

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.Source
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A variable under a mask (docs/AI.md, « Levels »): read by the zone it lives in alone, so that its
 * result is shared without the entries of another zone it is computed from.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VariableAccessTest {

    @Test
    fun aVariableOfAZoneReached_givesItsResult_notTheEntriesItReads() = runBlocking {
        val coordinator = Coordinator(RuntimeEnvironment.getApplication())
        suspend fun ok(action: String, params: Map<String, Any?>) = coordinator.processUserAction(action, params).let { assertTrue("$action: ${it.error}", it.isSuccess); it.data.orEmpty() }
        val kitchen = ok("zones.create", mapOf("name" to "Kitchen"))["zone_id"] as String
        val health = ok("zones.create", mapOf("name" to "Health"))["zone_id"] as String
        val tool = ok("tools.create", mapOf("zone_id" to health, "tooltype" to "tracking", "config" to mapOf("name" to "Weight", "type" to "numeric",
            "value" to mapOf("decimals" to 0), "units" to emptyList<String>())))["tool_instance_id"] as String
        ok("tool_data.create", mapOf("tool_instance_id" to tool, "name" to "Weight", "timestamp" to 1_000L, "data" to mapOf("value" to 72)))
        suspend fun variable(zone: String): String = "v_${System.nanoTime() % 1_000_000_000}".also { name ->
            ok("variables.create", mapOf("zone_id" to zone, "name" to name, "label" to name, "definition" to mapOf(
                "terms" to mapOf("w" to mapOf("reading" to mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to tool)), "field" to "data.value", "reduction" to "MAX"))),
                "values" to listOf(mapOf("formula" to "w")))))
        }
        val shared = variable(kitchen)
        val kept = variable(health)

        val scope = AccessScope(AccessMask(listOf(AccessGrant(Reference(ReferenceKind.ZONE, kitchen), AccessLevel.READ))), "a routine")
        withContext(scope) {
            suspend fun read(variable: String) = coordinator.process(Source.AI, "readings.read", mapOf("variable" to variable, "at" to listOf(2_000L)))
            for (asked in listOf(shared, "$shared.value")) {
                val result = read(asked)
                assertTrue("$asked: ${result.error}", result.isSuccess)
                val value = ((result.data!!["results"] as List<*>).single() as Map<*, *>)["values"] as List<*>
                assertEquals(72.0, ((value.single() as Map<*, *>)["value"] as Number).toDouble(), 0.0)
            }
            assertFalse("a variable of a zone out of reach", read(kept).isSuccess)
            assertFalse("the entries it reads", coordinator.process(Source.AI, "tool_data.get", mapOf("tool_instance_id" to tool)).isSuccess)
        }
    }
}
