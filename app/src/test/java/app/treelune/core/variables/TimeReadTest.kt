package app.treelune.core.variables

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.utils.AppConfigManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * A time of day read from entries: a variable's TIME value made of one term alone reading a TIME
 * field with FIRST, the latest entry up to the instant read, so that an expectation changed judges
 * no day before again; another variable placing it in a day by day_at(); any other formula giving
 * a time, or another reduction of a time, refused.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TimeReadTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val coordinator get() = Coordinator(context)

    private fun at(day: Int, hour: Int, minute: Int = 0) = LocalDateTime.of(2026, 9, day, hour, minute).atZone(AppConfigManager.getDateTimeConfig().getZoneId()).toInstant().toEpochMilli()

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data!!
    }

    @Test
    fun `an expected bedtime read dated, placed in each day by another variable`() = runBlocking<Unit> {
        val zone = ok("zones.create", mapOf("name" to "Seasons"))["zone_id"] as String
        val expectations = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "notes", "config" to mapOf("name" to "Expectations",
            "extra_fields" to listOf(mapOf("name" to "bedtime", "display_name" to "Bedtime", "type" to "TIME")))))["tool_instance_id"] as String
        ok("tool_data.create", mapOf("tool_instance_id" to expectations, "timestamp" to at(1, 9), "data" to mapOf("content" to "Summer"), "extra" to mapOf("bedtime" to "23:00")))
        ok("tool_data.create", mapOf("tool_instance_id" to expectations, "timestamp" to at(10, 9), "data" to mapOf("content" to "Autumn"), "extra" to mapOf("bedtime" to "22:00")))

        fun read(reduction: String) = mapOf("reading" to mapOf(
            "selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to expectations),
                "period" to mapOf("start" to mapOf("relative" to mapOf("unit" to "YEAR", "offset" to -10, "edge" to "START")), "end" to mapOf("relative" to "NOW"))),
            "field" to "extra.bedtime", "reduction" to reduction))
        suspend fun create(name: String, formula: String, field: Map<String, Any?>? = null, reduction: String = "FIRST") = coordinator.processUserAction("variables.create", mapOf(
            "zone_id" to zone, "name" to name, "label" to name, "definition" to mapOf("terms" to mapOf("bedtime_read" to read(reduction)),
                "values" to listOf(mapOf("formula" to formula) + (field?.let { mapOf("field" to it) } ?: emptyMap())))))

        // One term alone, its field TIME deduced
        val expected = create("expected", "bedtime_read")
        assertTrue(expected.error, expected.isSuccess)
        val id = expected.data!!["variable_id"] as String
        fun values(result: Map<String, Any?>) = (((result["results"] as List<*>).single() as Map<*, *>)["values"] as List<*>).map { (it as Map<*, *>)["value"] }
        // Read in early September, the summer's; later, the autumn's
        assertEquals(listOf("23:00", "22:00"), values(ok("variables.evaluate", mapOf("variable_id" to id, "at" to listOf(at(5, 12), at(12, 12))))))

        // Placed in a day by another variable: how late past the bedtime expected that day
        val late = coordinator.processUserAction("variables.create", mapOf("zone_id" to zone, "name" to "late", "label" to "Late", "definition" to mapOf(
            "values" to listOf(mapOf("formula" to "now() - day_at(expected, now())", "field" to mapOf("type" to "DURATION"))))))
        assertTrue(late.error, late.isSuccess)
        val lateId = late.data!!["variable_id"] as String
        assertEquals(listOf(30 * 60_000L, 30 * 60_000L), values(ok("variables.evaluate", mapOf("variable_id" to lateId, "at" to listOf(at(5, 23, 30), at(12, 22, 30))))).map { (it as Number).toLong() })

        // A time in a calculation, a time given as a number, a time read otherwise than by FIRST: refused
        assertFalse(create("doubled", "bedtime_read + bedtime_read").isSuccess)
        assertFalse(create("as_number", "bedtime_read", mapOf("type" to "NUMERIC", "config" to mapOf("decimals" to 0))).isSuccess)
        assertFalse(create("latest", "bedtime_read", reduction = "MAX").isSuccess)
    }

    @Test
    fun `an age and the days left, from dates without a time, in a formula and in each entry`() = runBlocking<Unit> {
        val zone = ok("zones.create", mapOf("name" to "People"))["zone_id"] as String
        val sheets = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "notes", "config" to mapOf("name" to "Sheets", "extra_fields" to listOf(
            mapOf("name" to "born", "display_name" to "Born", "type" to "DATE"),
            mapOf("name" to "weight", "display_name" to "Weight", "type" to "NUMERIC", "config" to mapOf("decimals" to 0))))))["tool_instance_id"] as String
        ok("tool_data.create", mapOf("tool_instance_id" to sheets, "timestamp" to at(1, 9), "data" to mapOf("content" to "Someone"), "extra" to mapOf("born" to "1990-09-16", "weight" to 70)))
        val selection = mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to sheets))
        suspend fun create(name: String, formula: String, reading: Map<String, Any?>) = coordinator.processUserAction("variables.create", mapOf("zone_id" to zone, "name" to name, "label" to name,
            "definition" to mapOf("terms" to mapOf("read" to mapOf("reading" to mapOf("selection" to selection) + reading)), "values" to listOf(mapOf("formula" to formula, "field" to mapOf("type" to "NUMERIC", "config" to mapOf("decimals" to 0)))))))
        val born = mapOf("field" to "extra.born", "reduction" to "FIRST")
        suspend fun values(result: app.treelune.core.commands.CommandResult): List<Int> {
            assertTrue(result.error, result.isSuccess)
            val read = ok("variables.evaluate", mapOf("variable_id" to result.data!!["variable_id"], "at" to listOf(at(15, 12), at(16, 12))))
            return (((read["results"] as List<*>).single() as Map<*, *>)["values"] as List<*>).map { ((it as Map<*, *>)["value"] as Number).toInt() }
        }
        assertEquals(listOf(35, 36), values(create("age", "years(read, now())", born)))
        assertEquals(listOf(35, 36), values(create("oldest", "read", mapOf("per_entry" to "years(born, now())", "reduction" to "MAX"))))
        // A day in a calculation, and a number taken for a date: refused
        assertFalse(create("since", "now() - read", born).isSuccess)
        assertFalse(create("wrong", "read", mapOf("per_entry" to "years(weight, now())", "reduction" to "MAX")).isSuccess)
    }
}
