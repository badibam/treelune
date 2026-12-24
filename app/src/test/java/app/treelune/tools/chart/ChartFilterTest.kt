package app.treelune.tools.chart

import app.treelune.core.ai.data.DataCommand
import app.treelune.core.ai.processing.AICommandProcessor
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.utils.AppConfigManager
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * A layer's filter from the AI's config to the rows drawn: over a grid, which no selection
 * filters, two lines each through its own period; a condition on a column there is not refused.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChartFilterTest {

    private val context = RuntimeEnvironment.getApplication()
    private val coordinator = Coordinator(context)

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data!!
    }

    private suspend fun byAi(params: Map<String, Any?>): Pair<Map<String, Any?>?, String?> {
        val read = AICommandProcessor(context).processActionCommands(listOf(DataCommand("c", "CREATE_TOOL", params)))
        read.errors.firstOrNull()?.let { return null to it }
        val command = read.executableCommands.single()
        val result = coordinator.processUserAction("${command.resource}.${command.operation}", command.params)
        return result.data to result.error.takeIf { !result.isSuccess }
    }

    @Test
    fun `two lines over a grid, each through its period`() = runBlocking {
        val zone = ok("zones.create", mapOf("name" to "Body"))["zone_id"] as String
        val weight = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "tracking", "config" to mapOf(
            "name" to "Weight", "type" to "numeric", "value" to mapOf("decimals" to 1), "units" to emptyList<String>())))["tool_instance_id"] as String
        val calendar = AppConfigManager.getDateTimeConfig().getZoneId()
        fun noon(day: Int) = LocalDate.of(2026, 3, day).atTime(12, 0).atZone(calendar)
        // Down two a day for five days, then up one a day
        (1..10).forEach { day -> ok("tool_data.create", mapOf("tool_instance_id" to weight, "name" to "x", "timestamp" to noon(day).toInstant().toEpochMilli(),
            "data" to mapOf("value" to if (day <= 5) 80 - 2 * day else 50 + day))) }

        fun layer(filter: Map<String, Any?>) = mapOf("source" to "grid", "step" to "day",
            "columns" to listOf(mapOf("name" to "kg", "term" to mapOf("reading" to mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to weight)), "field" to "data.value", "reduction" to "AVERAGE")))),
            "transform" to listOf(mapOf("filter" to filter), mapOf("regression" to "kg", "on" to "timestamp")),
            "mark" to mapOf("type" to "line"), "encoding" to mapOf("x" to mapOf("field" to "timestamp"), "y" to mapOf("field" to "kg")))
        fun date(op: String, column: String = "timestamp") = mapOf("left" to mapOf("field" to column), "op" to op, "right" to mapOf("constant" to noon(6).withHour(0).toOffsetDateTime().toString()))
        fun chart(vararg layers: Map<String, Any?>) = mapOf("zone_id" to zone, "tooltype" to "chart", "config" to mapOf("name" to "Two periods", "composition" to "layer",
            "period" to mapOf("start" to noon(1).toOffsetDateTime().toString(), "end" to noon(10).toOffsetDateTime().toString()), "layer" to layers.toList()))

        val (created, error) = byAi(chart(layer(date("<")), layer(date(">="))))
        assertEquals(null, error)
        val config = JSONObject(AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(created!!["tool_instance_id"] as String)!!.config_json)
        val tables = ChartSources(context).tables(ChartSpec.of(config, { it }, { it }), noon(20).toInstant().toEpochMilli())
        assertEquals(listOf(-2.0, 1.0), tables.map { Math.round(it.rows.first().fitted!!.slope!!.amount * 1000) / 1000.0 })

        assertTrue(byAi(chart(layer(date("<", column = "nowhere")))).second!!.contains("nowhere"))
    }
}
