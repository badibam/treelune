package app.treelune.core.readouts

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The readouts (docs/DATA.md, « Readouts »): a sentence whose named values are read when it is shown,
 * coloured by the first of its conditions that holds, which may signal; its values, its sentence,
 * its conditions and its target checked when written.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReadoutsTest {

    private lateinit var context: Context
    private lateinit var coordinator: Coordinator
    private lateinit var zoneId: String
    private lateinit var waterId: String

    @Before
    fun setUp() = runBlocking {
        context = RuntimeEnvironment.getApplication()
        coordinator = Coordinator(context)
        zoneId = ok("zones.create", mapOf("name" to "Body"))["zone_id"] as String
        waterId = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "tracking", "config" to mapOf(
            "name" to "Water", "type" to "numeric", "value" to mapOf("decimals" to 0), "units" to listOf("glass")
        )))["tool_instance_id"] as String
    }

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data!!
    }

    private suspend fun refused(action: String, params: Map<String, Any?>): String {
        val result = coordinator.processUserAction(action, params)
        assertFalse("$action should be refused", result.isSuccess)
        return result.error ?: ""
    }

    private val today = mapOf("start" to mapOf("relative" to mapOf("unit" to "DAY", "offset" to 0, "edge" to "START")), "end" to mapOf("relative" to "NOW"))

    /** Glasses of water today against two expected, red with a signal under them, green from them on. */
    private fun water(extra: Map<String, Any?> = emptyMap()): Map<String, Any?> = mapOf(
        "zone_id" to zoneId,
        "name" to "Water today",
        "core" to "{done} / {expected}",
        "text" to "Water: {}",
        "values" to listOf(
            mapOf("name" to "done", "value" to mapOf("reading" to mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to waterId), "period" to today), "reduction" to "COUNT"))),
            mapOf("name" to "expected", "value" to mapOf("constant" to 2))
        ),
        "target" to mapOf("kind" to "TOOL_INSTANCE", "id" to waterId),
        "colors" to listOf(
            mapOf("when" to mapOf("left" to mapOf("field" to "done"), "op" to "<", "right" to mapOf("field" to "expected")), "color" to "RED", "signal" to true),
            mapOf("when" to mapOf("left" to mapOf("field" to "done"), "op" to ">=", "right" to mapOf("field" to "expected")), "color" to "GREEN")
        ),
        "places" to listOf("zone_head", "home_head")
    ) + extra

    private suspend fun read(id: String) = ok("readouts.read", mapOf("readout_id" to id))

    private suspend fun glass() = ok("tool_data.create", mapOf("tool_instance_id" to waterId, "name" to "Glass", "data" to mapOf("value" to 1, "unit" to "glass")))

    @Test
    fun itsSentence_writesItsValues_andTheFirstColourThatHolds() = runBlocking {
        val id = ok("readouts.create", water())["readout_id"] as String
        val empty = read(id)
        assertEquals("Water: 0 / 2", empty["text"])
        assertEquals("0 / 2", empty["core"])
        assertEquals("RED", empty["color"])
        assertEquals(true, empty["signal"])

        glass(); glass()
        val full = read(id)
        assertEquals("Water: 2 / 2", full["text"])
        assertEquals("GREEN", full["color"])
        assertEquals(false, full["signal"])
    }

    @Test
    fun noConditionHolding_leavesItWithoutColour() = runBlocking {
        val id = ok("readouts.create", water(mapOf("colors" to listOf(
            mapOf("when" to mapOf("left" to mapOf("field" to "done"), "op" to ">", "right" to mapOf("constant" to 5)), "color" to "BLUE")
        ))))["readout_id"] as String
        val shown = read(id)
        assertEquals(null, shown["color"])
        assertEquals(false, shown["signal"])
    }

    @Test
    fun itsSettings_areKept_andUpdatedOneByOne() = runBlocking {
        val id = ok("readouts.create", water())["readout_id"] as String
        ok("readouts.update", mapOf("readout_id" to id, "text" to "{done} glasses"))
        val settings = (ok("readouts.get", mapOf("readout_id" to id))["readout"] as Map<*, *>)["settings"] as Map<*, *>
        assertEquals("{done} glasses", settings["text"])
        assertEquals(listOf("zone_head", "home_head"), settings["places"])
        assertEquals("Water today", settings["name"])
        assertEquals("0 glasses", read(id)["text"])
    }

    @Test
    fun withoutASentence_itsCoreShowsEverywhere() = runBlocking {
        val id = ok("readouts.create", water() - "text")["readout_id"] as String
        val shown = read(id)
        assertEquals("0 / 2", shown["core"])
        assertEquals("0 / 2", shown["text"])
    }

    @Test
    fun aCorePlacingItself_isRefused(): Unit = runBlocking {
        refused("readouts.create", water(mapOf("core" to "{done} {}")))
    }

    @Test
    fun aSentenceNamingNoValue_isRefused() = runBlocking {
        val error = refused("readouts.create", water(mapOf("text" to "Water: {drunk}")))
        assertTrue(error, error.contains("drunk"))
    }

    @Test
    fun twoValuesOfOneName_areRefused() = runBlocking {
        val error = refused("readouts.create", water(mapOf("values" to listOf(
            mapOf("name" to "done", "value" to mapOf("constant" to 1)),
            mapOf("name" to "done", "value" to mapOf("constant" to 2))
        ), "text" to "{done}", "colors" to emptyList<Any>())))
        assertTrue(error, error.contains("done"))
    }

    @Test
    fun aColourComparingNoValue_isRefused(): Unit = runBlocking {
        refused("readouts.create", water(mapOf("colors" to listOf(
            mapOf("when" to mapOf("left" to mapOf("field" to "drunk"), "op" to "<", "right" to mapOf("constant" to 2)), "color" to "RED")
        ))))
    }

    @Test
    fun itsGauge_isTheRatioOfItsValues_boundedFullAndEmpty() = runBlocking {
        val id = ok("readouts.create", water(mapOf("gauge" to "done / expected")))["readout_id"] as String
        assertEquals(0.0, read(id)["gauge"])
        glass()
        assertEquals(0.5, read(id)["gauge"])
        glass(); glass()
        assertEquals(1.0, read(id)["gauge"])
        // What is left, emptying as it goes
        ok("readouts.update", mapOf("readout_id" to id, "gauge" to "1 - done / expected"))
        assertEquals(0.0, read(id)["gauge"])
    }

    @Test
    fun withoutAGauge_itGivesNone() = runBlocking {
        val id = ok("readouts.create", water())["readout_id"] as String
        val shown = read(id)
        assertFalse(shown.containsKey("gauge"))
        assertFalse(shown.containsKey("gauge_failure"))
    }

    @Test
    fun aGaugeDividingByZero_saysWhy_withoutAValue() = runBlocking {
        val id = ok("readouts.create", water(mapOf("gauge" to "expected / done")))["readout_id"] as String
        val shown = read(id)
        assertFalse(shown.containsKey("gauge"))
        assertTrue(shown["gauge_failure"].toString(), (shown["gauge_failure"] as String).isNotEmpty())
    }

    @Test
    fun aGaugeAlone_standsWithoutACore(): Unit = runBlocking {
        val id = ok("readouts.create", water(mapOf("gauge" to "done / expected")) - "core" - "text")["readout_id"] as String
        assertEquals(0.0, read(id)["gauge"])
        // Neither a core nor a gauge, or a sentence without a core, is refused
        refused("readouts.create", water() - "core" - "text")
        refused("readouts.create", water(mapOf("gauge" to "done / expected")) - "core")
    }

    @Test
    fun aGaugeNamingNoValue_isRefused() = runBlocking {
        val error = refused("readouts.create", water(mapOf("gauge" to "drunk / expected")))
        assertTrue(error, error.contains("drunk"))
    }

    @Test
    fun aGaugeThatDoesNotRead_isRefused(): Unit = runBlocking {
        refused("readouts.create", water(mapOf("gauge" to "done / (expected")))
    }

    @Test
    fun aColourCombiningComparisons_holdsAsItsCombinationSays(): Unit = runBlocking {
        // Orange while some is drunk but not all: done > 0 and done < expected
        val id = ok("readouts.create", water(mapOf("colors" to listOf(
            mapOf("when" to mapOf("all" to listOf(
                mapOf("left" to mapOf("field" to "done"), "op" to ">", "right" to mapOf("constant" to 0)),
                mapOf("left" to mapOf("field" to "done"), "op" to "<", "right" to mapOf("field" to "expected"))
            )), "color" to "ORANGE")
        ))))["readout_id"] as String
        assertEquals(null, read(id)["color"])
        glass()
        assertEquals("ORANGE", read(id)["color"])
        glass()
        assertEquals(null, read(id)["color"])
        // A combination without parts is refused
        refused("readouts.create", water(mapOf("colors" to listOf(mapOf("when" to mapOf("any" to emptyList<Any>()), "color" to "RED")))))
    }

    @Test
    fun withoutATarget_itIsRefused(): Unit = runBlocking {
        refused("readouts.create", water() - "target")
    }

    @Test
    fun itsTile_standsInItsSection_andLeavesWithIt() = runBlocking {
        val id = ok("readouts.create", water())["readout_id"] as String
        val listed = ok("readouts.list", mapOf("zone_id" to zoneId))["readouts"] as List<*>
        assertEquals(listOf(id), listed.map { (it as Map<*, *>)["id"] })
        assertEquals(listOf(waterId), (listed.single() as Map<*, *>)["tools_read"])
        ok("readouts.delete", mapOf("readout_id" to id))
        assertTrue((ok("readouts.list", mapOf("zone_id" to zoneId))["readouts"] as List<*>).isEmpty())
    }

    @Test
    fun aPart_namesWhatItsValuesReadAndWhatItOpens() {
        val settings = org.json.JSONObject(app.treelune.core.utils.JsonUtils.toJSONObject(water() - "zone_id").toString())
            .put("values", org.json.JSONArray().put(org.json.JSONObject().put("name", "goal").put("value", org.json.JSONObject().put("variable", "var-1").put("value", "value"))))
        assertEquals(setOf(waterId, "var-1"), app.treelune.core.backup.BackupPart.readoutNames(settings))
    }

    @Test
    fun aSentenceBefore110_becomesItsCore() {
        val migrated = org.json.JSONObject(app.treelune.core.versioning.ReadoutCoreAtV110.settings("""{"text": "Water: {done}", "values": []}""")!!)
        assertEquals("Water: {done}", migrated.getString("core"))
        assertFalse(migrated.has("text"))
        assertEquals(null, app.treelune.core.versioning.ReadoutCoreAtV110.settings(migrated.toString()))
    }

    @Test
    fun aGroupRenamed_isRenamedInItsReadouts_andNotRemovedWhileOneHoldsIt() = runBlocking<Unit> {
        ok("zones.update", mapOf("zone_id" to zoneId, "tool_groups" to listOf("Drinks")))
        val id = ok("readouts.create", water(mapOf("group" to "Drinks")))["readout_id"] as String
        suspend fun group() = app.treelune.core.database.AppDatabase.getDatabase(context).readoutDao().get(id)!!.group

        ok("zones.update", mapOf("zone_id" to zoneId, "tool_groups" to listOf("Hydration"), "renames" to mapOf("tool_groups" to mapOf("Drinks" to "Hydration"))))
        assertEquals("Hydration", group())

        val error = refused("zones.update", mapOf("zone_id" to zoneId, "tool_groups" to emptyList<String>()))
        assertTrue(error, "Water today" in error)
        assertEquals("Hydration", group())
    }

    /** Grey is a readout's to take, though no icon's: a practice set aside shows it. */
    @Test
    fun `a readout may be grey`() = runBlocking {
        val id = ok("readouts.create", water(mapOf("colors" to listOf(
            mapOf("when" to mapOf("left" to mapOf("field" to "done"), "op" to "<", "right" to mapOf("constant" to 5)), "color" to "GREY")
        ))))["readout_id"] as String
        assertEquals("GREY", ok("readouts.read", mapOf("readout_id" to id))["color"])
        refused("readouts.create", water(mapOf("icon_color" to "GREY")))
        Unit
    }
}
