package app.treelune.core.reading

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.utils.AppConfigManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * A selection with a limit read at several instants reads its entries once (SharedRead): each
 * instant keeps the first of its own period, after the filters and in the order, as it does read
 * alone, from the base.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LimitedReadsTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val coordinator get() = Coordinator(context)

    private fun at(day: Int, hour: Int) = LocalDateTime.of(2026, 9, day, hour, 0).atZone(AppConfigManager.getDateTimeConfig().getZoneId()).toInstant().toEpochMilli()

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data!!
    }

    private fun day(offset: Int, edge: String) = mapOf("relative" to mapOf("unit" to "DAY", "offset" to offset, "edge" to edge))
    private val now = mapOf("relative" to "NOW")
    private fun by(field: String) = listOf(mapOf("field" to field, "direction" to "desc"))
    private fun filter(field: String, op: String, right: Any) = mapOf("left" to mapOf("field" to field), "op" to op, "right" to mapOf("constant" to right))

    /** The same reading at [instants] together and one by one, which must agree; its values. */
    private suspend fun same(name: String, reading: Map<String, Any?>, instants: List<Long>): List<Any?> {
        val together = (ok("readings.read", reading + ("at" to instants))["values"] as List<*>).map { (it as Map<*, *>)["value"] }
        val alone = instants.map { ok("readings.read", reading + ("reference" to it))["value"] }
        assertEquals(name, alone.map { it.toString() }, together.map { it.toString() })
        assertTrue(name, together.filterNotNull().toSet().size > 1)
        return together
    }

    @Test
    fun `the first entries of each instant, filtered and ordered, are those it reads alone`() = runBlocking<Unit> {
        val zone = ok("zones.create", mapOf("name" to "Walks"))["zone_id"] as String
        val walks = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "tracking", "config" to mapOf(
            "name" to "Walks", "type" to "numeric", "value" to mapOf("decimals" to 0), "units" to emptyList<String>(),
            "extra_fields" to listOf(mapOf("display_name" to "Seen", "type" to "DATETIME"))
        )))["tool_instance_id"] as String
        for (d in 1..12) if (d != 7) for (h in listOf(8, 13, 19)) ok("tool_data.create", mapOf("tool_instance_id" to walks, "name" to if ((d + h) % 2 == 0) "Forest" else "Town",
            "timestamp" to at(d, h), "data" to mapOf("value" to (d * 17 + h * 5) % 40), "extra" to mapOf("seen" to at(d, h))))

        fun reading(period: Map<String, Any?>, limit: Int, sort: String, vararg filters: Map<String, Any?>) = mapOf(
            "selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to walks), "period" to period, "limit" to limit, "sort" to by(sort), "filters" to filters.toList()),
            "field" to "data.value", "reduction" to "SUM")
        val today = mapOf("start" to day(0, "START"), "end" to now)
        val week = mapOf("start" to day(-7, "START"), "end" to now)
        val many = (1..12).flatMap { listOf(at(it, 10), at(it, 22)) }
        same("the last of the day", reading(today, 1, "timestamp"), many)
        same("the two greatest of the week", reading(week, 2, "data.value"), many)
        same("the last in the forest", reading(week, 1, "timestamp", filter("name", "=", "Forest")), many)
        same("the last seen before the day", reading(week, 1, "timestamp", filter("extra.seen", "<", day(0, "START"))), many)
        same("the last ever, many instants", reading(mapOf("end" to now), 1, "timestamp"), many)
        same("the last ever, few instants", reading(mapOf("end" to now), 1, "timestamp"), many.take(4))

        // A formula per entry, whose entries the variables read themselves
        val variable = ok("variables.create", mapOf("zone_id" to zone, "name" to "last_two", "label" to "Last two", "definition" to mapOf(
            "terms" to mapOf("walks" to mapOf("reading" to mapOf("selection" to reading(week, 2, "timestamp")["selection"], "per_entry" to "value × 2", "reduction" to "SUM"))),
            "values" to listOf(mapOf("formula" to "walks", "field" to mapOf("type" to "NUMERIC", "config" to mapOf("decimals" to 0))))
        )))["variable_id"] as String
        suspend fun values(at: List<Long>) = ((ok("variables.evaluate", mapOf("variable_id" to variable, "at" to at))["results"] as List<*>).single() as Map<*, *>)["values"] as List<*>
        assertEquals(many.map { values(listOf(it)).single() }, values(many))
    }

    @Test
    fun `an order that follows the instant, by a computed field, is made at each`() = runBlocking<Unit> {
        val zone = ok("zones.create", mapOf("name" to "Garden"))["zone_id"] as String
        val plants = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "structured", "config" to mapOf("name" to "Plants",
            "extra_fields" to listOf(mapOf("display_name" to "Speed", "type" to "NUMERIC", "config" to mapOf("decimals" to 0)), mapOf("display_name" to "Sown", "type" to "DATE")),
            "computed_fields" to listOf(mapOf("display_name" to "Height", "formula" to "speed × days(sown, now())", "type" to "NUMERIC", "config" to mapOf("decimals" to 0)))
        )))["tool_instance_id"] as String
        for ((speed, sown) in listOf(1 to "2026-08-01", 10 to "2026-09-01")) ok("tool_data.create", mapOf("tool_instance_id" to plants, "name" to "Plant $speed",
            "data" to emptyMap<String, Any>(), "extra" to mapOf("speed" to speed, "sown" to sown)))
        val selection = mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to plants), "sort" to by("computed.height"))
        val reading = mapOf("field" to "extra.speed", "reduction" to "FIRST")
        for (limit in listOf(emptyMap(), mapOf("limit" to 1))) {
            val first = same("the tallest, $limit", reading + ("selection" to selection + limit), listOf(at(2, 12), at(25, 12)))
            assertEquals(listOf(1, 10), first.map { (it as Number).toInt() })
            // Entries without a date, in an order that does not move: the same at each instant, read once
            val fastest = ok("readings.read", reading + ("selection" to selection + limit + ("sort" to by("extra.speed"))) + ("at" to (1..12).map { at(it, 12) }))["values"] as List<*>
            assertEquals(List(12) { 10 }, fastest.map { ((it as Map<*, *>)["value"] as? Number)?.toInt() })
        }
    }
}
