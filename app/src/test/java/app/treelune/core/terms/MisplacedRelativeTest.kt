package app.treelune.core.terms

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

/**
 * A relative date written as a filter's side, rather than inside a constant, is refused saying
 * how it is written: the refusal said only that the term could not be read.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MisplacedRelativeTest {
    private val coordinator = Coordinator(RuntimeEnvironment.getApplication())

    @Test
    fun `a relative date written outside a constant is refused, saying where it goes`() = runBlocking {
        val zone = coordinator.processUserAction("zones.create", mapOf("name" to "Z")).data!!["zone_id"] as String
        val tool = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to "tracking", "config" to mapOf(
            "name" to "T", "type" to "numeric", "value" to mapOf("decimals" to 0), "units" to emptyList<String>()))).data!!["tool_instance_id"] as String
        val result = coordinator.processUserAction("variables.create", mapOf("zone_id" to zone, "name" to "misplaced_${System.nanoTime() % 100000}", "label" to "M", "definition" to mapOf(
            "terms" to mapOf("n" to mapOf("reading" to mapOf(
                "selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to tool),
                    "sort" to listOf(mapOf("field" to "timestamp", "direction" to "desc")),
                    "filters" to listOf(mapOf("left" to mapOf("field" to "timestamp"), "op" to ">=",
                        "right" to mapOf("relative" to mapOf("unit" to "DAY", "offset" to 0, "edge" to "START"))))),
                "reduction" to "COUNT"))),
            "values" to listOf(mapOf("formula" to "n"))
        )))
        assertFalse(result.isSuccess)
        assertTrue(result.error, result.error!!.contains("constant"))
    }
}
