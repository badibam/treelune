package app.treelune.core.ai.enrichments

import app.treelune.core.ai.data.DataCommand
import app.treelune.core.ai.data.EnrichmentType
import app.treelune.core.ai.data.MessageSegment
import app.treelune.core.ai.data.RoutineMessage
import app.treelune.core.ai.data.SystemMessageType
import app.treelune.core.ai.processing.UserCommandProcessor
import app.treelune.core.ai.prompts.CommandExecutor
import app.treelune.core.ai.prompts.toPromptSection
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.Source
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.strings.Strings
import app.treelune.core.utils.AppConfigManager
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * A variable pointed at in a message (docs/DATA.md, « The pointer »): its value at an instant
 * relative to the run, its series over a period, filtered, its definition; durations and dates in
 * ISO 8601; a mention that says how to read it; what a pointer cannot hold refused when written.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VariablePointerTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val s get() = Strings.`for`(context = context)

    /** The run's scheduled time: the 16 September 2026 at 8:00. */
    private val run = at(16, 8)
    private fun at(day: Int, hour: Int) = LocalDateTime.of(2026, 9, day, hour, 0).atZone(AppConfigManager.getDateTimeConfig().getZoneId()).toInstant().toEpochMilli()

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = Coordinator(context).processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data ?: emptyMap()
    }

    private val name = "read_${System.nanoTime() % 1_000_000}"
    private fun day(offset: Int, edge: String) = mapOf("relative" to mapOf("unit" to "DAY", "offset" to offset, "edge" to edge))

    /** The time read each day, a value per day: 1 h on the 13th, none on the 14th, 3 h on the 15th. */
    private suspend fun reading(): String {
        val zone = ok("zones.create", mapOf("name" to "Books"))["zone_id"] as String
        val tool = ok("tools.create", mapOf("zone_id" to zone, "tooltype" to "tracking", "config" to mapOf("name" to "Reading", "type" to "numeric",
            "value" to mapOf("decimals" to 0), "units" to emptyList<String>(),
            "extra_fields" to listOf(mapOf("display_name" to "Time", "type" to "DURATION")))))["tool_instance_id"] as String
        mapOf(at(13, 20) to 1L, at(15, 20) to 3L).forEach { (instant, hours) ->
            ok("tool_data.create", mapOf("tool_instance_id" to tool, "name" to "Read", "timestamp" to instant, "data" to mapOf("value" to 1), "extra" to mapOf("time" to hours * 3_600_000)))
        }
        return ok("variables.create", mapOf("zone_id" to zone, "name" to name, "label" to "Time read", "definition" to mapOf(
            "terms" to mapOf("t" to mapOf("reading" to mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to tool),
                "period" to mapOf("start" to day(0, "START"), "end" to mapOf("relative" to "NOW"))), "field" to "extra.time", "reduction" to "MAX"))),
            "values" to listOf(mapOf("formula" to "t")), "series" to mapOf("unit" to "DAY"))))["variable_id"] as String
    }

    private fun pointer(id: String, selection: Map<String, Any?> = emptyMap(), at: Any? = null, config: Boolean = false, entries: Boolean = true) = JSONObject(buildMap {
        put("selection", mapOf("target" to mapOf("kind" to "VARIABLE", "id" to id)) + selection)
        at?.let { put("at", it) }
        put("attach", mapOf("config" to config, "entries" to entries))
    })

    private fun series(vararg more: Pair<String, Any?>) = mapOf<String, Any?>("view" to "series", "period" to mapOf("start" to day(-3, "START"), "end" to day(-1, "END"))) + more

    /** What the AI receives of [pointer] at the run. */
    private suspend fun sent(pointer: JSONObject): String {
        val commands = EnrichmentProcessor(context, Coordinator(context)).generateCommands(EnrichmentType.POINTER, pointer.toString(), true)
        val made = UserCommandProcessor(context).process(commands, run)
        assertTrue("${made.errors}", made.errors.isEmpty())
        val read = CommandExecutor(context).executeCommands(made.executableCommands, SystemMessageType.DATA_ADDED, Source.USER, "enrichments", null)
        assertTrue("${read.systemMessage.commandResults}", read.systemMessage.commandResults.all { it.error == null })
        return read.promptResults.toPromptSection()
    }

    @Test
    fun itsValue_atAnInstantOfTheRun_andItsDefinition() = runBlocking {
        val id = reading()
        val yesterday = sent(pointer(id, at = day(-1, "END"), config = true))
        assertTrue(yesterday, "\"PT3H\"" in yesterday && "\"at\": \"2026-09-1" in yesterday)
        assertTrue("its definition: $yesterday", "\"formula\"" in yesterday)
        // This morning, nothing read yet: said, never a zero
        val now = sent(pointer(id))
        assertTrue(now, "\"failure\"" in now && "PT" !in now)
    }

    @Test
    fun itsSeries_overAPeriod_filtered() = runBlocking {
        val id = reading()
        val all = sent(pointer(id, series()))
        assertTrue("a day without a value has no row: $all", "\"PT1H\"" in all && "\"PT3H\"" in all && Regex("\"timestamp\": \"2026-09-1").findAll(all).count() == 2)
        assertTrue("what a value means: $all", "Time read" in all)
        assertTrue("the newest first", all.indexOf("PT3H") < all.indexOf("PT1H"))
        val long = sent(pointer(id, series("filters" to listOf(mapOf("left" to mapOf("field" to "data.value"), "op" to ">", "right" to mapOf("constant" to 2 * 3_600_000L))))))
        assertTrue(long, "PT3H" in long && "PT1H" !in long)
        assertFalse("PT1H" in sent(pointer(id, series("limit" to 1))))
    }

    @Test
    fun aMention_saysHowToReadIt_andADeletedOneReadsDeleted() = runBlocking {
        val id = reading()
        val blocks = listOf(pointer(id, at = day(-1, "END"), entries = false), pointer(id, series(), entries = false), pointer("gone"))
            .map { MessageSegment.EnrichmentBlock(EnrichmentType.POINTER, it.toString()) }
        val text = EnrichmentText.load(context, blocks)
        val (value, series, gone) = blocks.map { text.prompt(it) }
        assertTrue(value, name in value && "\"READING\"" in value && "\"at\"" in value)
        assertTrue(series, "\"READING\"" in series && "\"period\"" in series)
        assertTrue(gone, s.shared("pointer_target_deleted") in gone)
        blocks.forEach { assertTrue(text.display(it).isNotBlank()) }
        assertTrue(EnrichmentProcessor(context, Coordinator(context)).generateCommands(EnrichmentType.POINTER, blocks[2].config, true).isEmpty())
    }

    @Test
    fun whatAPointerCannotHold_isRefusedWhenWritten() {
        fun written(pointer: JSONObject) = RoutineMessage.fromBlocks(JSONArray().put(JSONObject().put("type", "pointer").put("pointer", pointer))) { s.shared(it) }
        written(pointer("v"))
        written(pointer("v", series()))
        fun refused(pointer: JSONObject) = assertThrows(IllegalArgumentException::class.java) { written(pointer) }
        refused(pointer("v", mapOf("view" to "series")))
        refused(pointer("v", series(), at = day(0, "END")))
        refused(pointer("v", mapOf("limit" to 3)))
        refused(JSONObject(mapOf("selection" to mapOf("target" to mapOf("kind" to "EVENT", "id" to "e")))))
        assertEquals("now when left out", "NOW", JSONObject(((written(pointer("v")).segments.single()) as MessageSegment.EnrichmentBlock).config).getJSONObject("at").getString("relative"))
    }

    @Test
    fun theAi_isToldWhatReadingDoesNotTake() = runBlocking {
        reading()
        suspend fun errors(params: Map<String, Any?>) = UserCommandProcessor(context).process(listOf(DataCommand("q", "READING", params, true)), run).errors
        val period = mapOf("start" to day(-1, "START"))
        assertEquals(1, errors(mapOf("variable" to name)).size)
        assertEquals(1, errors(mapOf("variable" to name, "at" to listOf(day(0, "END")), "period" to period)).size)
        assertEquals(1, errors(mapOf("variable" to name, "at" to listOf(day(0, "END")), "limit" to 1)).size)
        assertEquals(1, errors(mapOf("variable" to "no_such_name", "period" to period)).size)
        assertEquals(0, errors(mapOf("variable" to name, "period" to period)).size)
    }
}
