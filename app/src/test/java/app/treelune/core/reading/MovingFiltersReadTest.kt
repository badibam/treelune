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
 * A reading at several instants whose filters compare with a relative date reads its entries
 * once, those filters judged at each instant in memory (ReadingService): what it gives is what
 * each instant read alone gives, from the base. Pauses from a day to another, some still open,
 * of two kinds: those covering each day, a day's date and a date and time against the instant.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MovingFiltersReadTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val coordinator get() = Coordinator(context)

    private fun at(day: Int, hour: Int) = LocalDateTime.of(2026, 9, day, hour, 0).atZone(AppConfigManager.getDateTimeConfig().getZoneId()).toInstant().toEpochMilli()

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data!!
    }

    private fun day(offset: Int, edge: String) = mapOf("relative" to mapOf("unit" to "DAY", "offset" to offset, "edge" to edge))

    @Test
    fun `filters on a relative date judged in memory give what each instant reads alone`() = runBlocking<Unit> {
        val zone = ok("zones.create", mapOf("name" to "Seasons"))["zone_id"] as String
        val pauses = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "tracking", "config" to mapOf(
            "name" to "Pauses", "type" to "numeric", "value" to mapOf("decimals" to 0), "units" to emptyList<String>(),
            "extra_fields" to listOf(
                mapOf("display_name" to "From", "type" to "DATE"),
                mapOf("display_name" to "To", "type" to "DATE"),
                mapOf("display_name" to "Noticed", "type" to "DATETIME"),
                mapOf("display_name" to "What", "type" to "CHOICE", "config" to mapOf("options" to listOf(mapOf("value" to "All"), mapOf("value" to "Practice"), mapOf("value" to "Other"))))
            )
        )))["tool_instance_id"] as String
        fun date(d: Int) = "2026-09-%02d".format(d)
        val written = listOf(
            mapOf("from" to date(3), "to" to date(5), "noticed" to at(3, 9), "what" to "All"),
            mapOf("from" to date(4), "to" to date(4), "noticed" to at(4, 22), "what" to "Practice"),
            mapOf("from" to date(6), "noticed" to at(6, 7), "what" to "Practice"),
            mapOf("from" to date(2), "to" to date(8), "noticed" to at(2, 12), "what" to "Other"),
            mapOf("from" to date(9), "what" to "All")
        )
        for (extra in written) ok("tool_data.create", mapOf("tool_instance_id" to pauses, "name" to "Pause", "timestamp" to at(1, 12), "data" to mapOf("value" to 1), "extra" to extra))

        val what = mapOf("left" to mapOf("field" to "extra.what"), "op" to "in", "right" to mapOf("constant" to listOf("All", "Practice")))
        val selections = listOf(
            // Closed and covering the day
            listOf(mapOf("left" to mapOf("field" to "extra.from"), "op" to "<=", "right" to mapOf("constant" to day(0, "END"))),
                mapOf("left" to mapOf("field" to "extra.to"), "op" to ">=", "right" to mapOf("constant" to day(0, "START"))), what),
            // Open since the day or before
            listOf(mapOf("left" to mapOf("field" to "extra.from"), "op" to "<=", "right" to mapOf("constant" to day(0, "END"))),
                mapOf("left" to mapOf("field" to "extra.to"), "op" to "absent"), what),
            // Noticed since the day before
            listOf(mapOf("left" to mapOf("field" to "extra.noticed"), "op" to ">=", "right" to mapOf("constant" to day(-1, "START"))))
        )
        val instants = (1..10).flatMap { listOf(at(it, 8), at(it, 23)) }
        for (filters in selections) {
            val params = mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to pauses), "filters" to filters,
                "sort" to listOf(mapOf("field" to "timestamp", "direction" to "desc"))), "reduction" to "COUNT")
            val together = (ok("readings.read", params + ("at" to instants))["values"] as List<*>).map { ((it as Map<*, *>)["value"] as Number).toInt() }
            val alone = instants.map { (ok("readings.read", params + ("reference" to it))["value"] as Number).toInt() }
            assertEquals(filters.toString(), alone, together)
            assertTrue(filters.toString(), together.any { it > 0 })
        }
    }
}
