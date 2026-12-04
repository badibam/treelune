package app.treelune.tools.path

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
import java.time.LocalDate

/**
 * A Path whose levels read a variable of several windows over the series of a daily variable: the
 * practice of a day in degrees, a day suspended by an entry of another tool left out, the last 7
 * to 90 days counted; each level held at 90 % of the expected. Judged and read within a bound:
 * every rule reads one of the five windows, each window the same days of the series.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PathWindowsJudgeTest {

    private val context = RuntimeEnvironment.getApplication()
    private val coordinator = Coordinator(context)

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        @Suppress("UNCHECKED_CAST")
        return result.data as Map<String, Any?>
    }

    private var names = System.nanoTime() % 1_000_000

    private fun day(offset: Int, edge: String) = mapOf("relative" to mapOf("unit" to "DAY", "offset" to offset, "edge" to edge))

    @Test
    fun `a Path of five windows over a daily series is judged`() = runBlocking {
        val zone = ok("zones.create", mapOf("name" to "Practice"))["zone_id"] as String
        val practice = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "tracking", "config" to mapOf(
            "name" to "Practice", "type" to "numeric", "value" to mapOf("decimals" to 0), "units" to emptyList<String>()
        )))["tool_instance_id"] as String
        val pauses = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "tracking", "config" to mapOf(
            "name" to "Pauses", "type" to "numeric", "value" to mapOf("decimals" to 0), "units" to emptyList<String>(),
            "extra_fields" to listOf(
                mapOf("display_name" to "From", "type" to "DATE"),
                mapOf("display_name" to "To", "type" to "DATE"),
                mapOf("display_name" to "What", "type" to "CHOICE", "config" to mapOf("options" to listOf(mapOf("value" to "All"), mapOf("value" to "Practice"))))
            )
        )))["tool_instance_id"] as String
        val zoneId = AppConfigManager.getDateTimeConfig().getZoneId()
        val today = LocalDate.now(zoneId)
        // Two sessions most days over 180 days, one some days, none every seventh
        for (back in 1..180) {
            val noon = today.minusDays(back.toLong()).atTime(12, 0).atZone(zoneId).toInstant().toEpochMilli()
            val count = when { back % 7 == 0 -> 0; back % 3 == 0 -> 1; else -> 2 }
            repeat(count) { ok("tool_data.create", mapOf("tool_instance_id" to practice, "name" to "Session", "timestamp" to noon + it * 3_600_000L, "data" to mapOf("value" to 1))) }
        }
        ok("tool_data.create", mapOf("tool_instance_id" to pauses, "name" to "Pause", "data" to mapOf("value" to 1),
            "extra" to mapOf("from" to today.minusDays(40).toString(), "to" to today.minusDays(35).toString(), "what" to "All")))
        ok("tool_data.create", mapOf("tool_instance_id" to pauses, "name" to "Pause", "data" to mapOf("value" to 1),
            "extra" to mapOf("from" to today.minusDays(100).toString(), "to" to today.minusDays(98).toString(), "what" to "Practice")))

        fun grouped(atLeast: Int) = mapOf("reading" to mapOf(
            "selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to practice),
                "period" to mapOf("start" to day(0, "START"), "end" to mapOf("relative" to "NOW")),
                "sort" to listOf(mapOf("field" to "timestamp", "direction" to "desc"))),
            "reduction" to "COUNT",
            "group" to mapOf("field" to "timestamp", "unit" to "DAY", "keep" to mapOf("op" to ">=", "right" to mapOf("constant" to atLeast)), "reduction" to "COUNT")
        ))
        val what = mapOf("left" to mapOf("field" to "extra.what"), "op" to "in", "right" to mapOf("constant" to listOf("All", "Practice")))
        fun paused(closed: Boolean) = mapOf("reading" to mapOf(
            "selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to pauses),
                "filters" to listOf(
                    mapOf("left" to mapOf("field" to "extra.from"), "op" to "<=", "right" to mapOf("constant" to day(0, "END"))),
                    if (closed) mapOf("left" to mapOf("field" to "extra.to"), "op" to ">=", "right" to mapOf("constant" to day(0, "START")))
                    else mapOf("left" to mapOf("field" to "extra.to"), "op" to "absent"),
                    what
                ),
                "sort" to listOf(mapOf("field" to "timestamp", "direction" to "desc"))),
            "reduction" to "COUNT"
        ))
        val daily = ok("variables.create", mapOf("zone_id" to zone, "name" to "degrees_${names++}", "label" to "Degrees", "definition" to mapOf(
            "terms" to mapOf("one" to grouped(1), "two" to grouped(2), "paused_closed" to paused(true), "paused_open" to paused(false)),
            "values" to listOf(
                mapOf("key" to "value", "label" to "Degrees", "formula" to "one + two", "field" to mapOf("type" to "NUMERIC", "config" to mapOf("decimals" to 0))),
                mapOf("key" to "paused", "label" to "Paused", "formula" to "paused_closed + paused_open", "field" to mapOf("type" to "NUMERIC", "config" to mapOf("decimals" to 0)))
            ),
            "series" to mapOf("unit" to "DAY")
        )))["variable_id"] as String

        val windows = listOf(7 to 30, 14 to 45, 28 to 60, 60 to 120, 90 to 180)
        val windowed = ok("variables.create", mapOf("zone_id" to zone, "name" to "windows_${names++}", "label" to "Windows", "definition" to mapOf(
            "terms" to windows.associate { (days, back) ->
                "j$days" to mapOf("reading" to mapOf(
                    "selection" to mapOf("target" to mapOf("kind" to "VARIABLE", "id" to daily), "view" to "series",
                        "period" to mapOf("start" to day(-back, "START"), "end" to mapOf("relative" to "NOW")),
                        "filters" to listOf(mapOf("left" to mapOf("field" to "data.paused"), "op" to "=", "right" to mapOf("constant" to 0))),
                        "sort" to listOf(mapOf("field" to "timestamp", "direction" to "desc")),
                        "limit" to days),
                    "field" to "data.value", "reduction" to "SUM"))
            },
            "values" to windows.map { (days, _) ->
                mapOf("key" to "p$days", "label" to "$days days", "formula" to "j$days * 100 / ${days * 2}", "field" to mapOf("type" to "NUMERIC", "config" to mapOf("decimals" to 0)))
            }
        )))["variable_id"] as String

        val held = mapOf("any" to windows.map { (days, _) ->
            mapOf("all" to listOf(
                mapOf("left" to mapOf("self" to "days"), "op" to "=", "right" to mapOf("constant" to days)),
                mapOf("left" to mapOf("variable" to windowed, "value" to "p$days"), "op" to ">=", "right" to mapOf("constant" to 90))
            ))
        })
        val previousHeld = mapOf("reading" to mapOf(
            "selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to "self"), "view" to "stages", "filters" to listOf(
                mapOf("left" to mapOf("field" to "id"), "op" to "in", "right" to mapOf("self" to "previous")),
                mapOf("left" to mapOf("field" to "data.state"), "op" to "in", "right" to mapOf("constant" to listOf("held", "reached")))
            )),
            "reduction" to "COUNT"))
        val path = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to PathRows.TOOLTYPE, "config" to mapOf(
            "name" to "Practice path", "root_kind" to "whole",
            "kinds" to listOf(
                mapOf("key" to "whole", "name" to "Whole", "contains" to listOf("level")),
                mapOf("key" to "level", "name" to "Level",
                    "plan_fields" to listOf(mapOf("name" to "days", "display_name" to "Days", "type" to "NUMERIC", "config" to mapOf("decimals" to 0))),
                    "states" to listOf(
                        mapOf("key" to "held", "name" to "Held", "when" to held),
                        mapOf("key" to "reached", "name" to "Reached", "record" to true, "when" to held),
                        mapOf("key" to "growing", "name" to "Growing", "when" to mapOf("any" to listOf(
                            mapOf("left" to mapOf("self" to "previous"), "op" to "absent"),
                            mapOf("left" to previousHeld, "op" to ">=", "right" to mapOf("constant" to 1))
                        ))),
                        mapOf("key" to "coming", "name" to "Coming")
                    ),
                    "default_state" to "coming")
            )
        )))["tool_instance_id"] as String
        val run = ok("path.prepare", mapOf("tool_instance_id" to path, "name" to "Install"))["run"] as String
        ok("path.write_plan", mapOf("tool_instance_id" to path, "run" to run, "stages" to windows.map { (days, _) ->
            mapOf("key" to "l$days", "kind" to "level", "name" to "Level $days", "fields" to mapOf("days" to days))
        }))
        ok("path.start", mapOf("tool_instance_id" to path, "run" to run))

        // 12.7 s a judge before its replays shared what they compute and the series' days read
        // their pauses at once (2026-12-04, on the computer), 0.6 s after: well under the bound
        repeat(2) {
            val started = System.nanoTime()
            ok("path.judge", mapOf("tool_instance_id" to path))
            val judged = System.nanoTime()
            assertEquals(6, (ok("path.state", mapOf("tool_instance_id" to path))["stages"] as List<*>).size)
            val shown = System.nanoTime()
            assertTrue("judged in ${(judged - started) / 1_000_000} ms", judged - started < 5_000_000_000L)
            assertTrue("read in ${(shown - judged) / 1_000_000} ms", shown - judged < 5_000_000_000L)
        }
    }
}
