package app.treelune.core.terms

import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.selection.TimeResolver
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.time.ZoneId

/**
 * A value drawn at random in the type of what receives it (docs/BRICKS.md, « Draw »): both bounds
 * reached, nothing between two values the field holds, a time past midnight in the app's day; what
 * a field does not accept refused, never rounded.
 */
class FieldDrawTest {

    private val days = TimeResolver(0L, ZoneId.of("Europe/Paris"), 4, "monday")
    private fun field(type: FieldType, vararg config: Pair<String, Any>) = FieldDefinition("f", "Field", null, type, false, mapOf(*config))
    private fun draw(json: String) = Term.fromJson(JSONObject("""{"draw": $json}"""), "f") { it } as Term.Drawn

    private fun drawn(field: FieldDefinition, json: String): Set<Any> {
        val random = java.util.Random(7)
        return (1..2_000).map { FieldDraw.pick(draw(json), field, days, random) { it } }.toSet()
    }

    private fun refused(why: String, field: FieldDefinition, json: String) {
        try { FieldDraw.read(draw(json), field, days) { it } } catch (e: Draw.Refused) { assertEquals(why, e.message); return }
        fail("$json is not refused")
    }

    @Test
    fun eachType_isDrawnAtItsPrecision_bothBoundsIncluded() {
        assertEquals((1L..6L).toSet(), drawn(field(FieldType.NUMERIC, "decimals" to 0), """{"between": [1, 6]}"""))
        assertEquals(setOf<Any>(0.1, 0.2, 0.3), drawn(field(FieldType.NUMERIC, "decimals" to 1), """{"between": [0.1, 0.3]}"""))
        assertEquals(setOf<Any>(1L, 1.5, 2L), drawn(field(FieldType.SCALE, "min" to 0, "max" to 5, "step" to 0.5), """{"between": [1, 2]}"""))
        assertEquals(setOf<Any>("2026-12-30", "2026-12-31", "2027-01-01"), drawn(field(FieldType.DATE), """{"between": ["2026-12-30", "2027-01-01"]}"""))
        assertEquals((10L..12L).map { it * 60_000 }.toSet(), drawn(field(FieldType.DURATION), """{"between": [600000, 720000]}"""))
    }

    @Test
    fun aStep_isKept() {
        assertEquals(setOf<Any>(600_000L, 900_000L, 1_200_000L), drawn(field(FieldType.DURATION), """{"between": [600000, 1200000], "step": 300000}"""))
        assertEquals(setOf<Any>("08:00", "08:30", "09:00"), drawn(field(FieldType.TIME), """{"between": ["08:00", "09:00"], "step": 1800000}"""))
    }

    @Test
    fun aTime_isOrderedInTheAppsDay_pastMidnight() {
        assertEquals(setOf<Any>("23:00", "23:45", "00:30"), drawn(field(FieldType.TIME), """{"between": ["23:00", "00:30"], "step": 2700000}"""))
        refused("draw_error_order", field(FieldType.TIME), """{"between": ["02:00", "05:00"]}""")
    }

    @Test
    fun anOption_isOneOfTheChoices_aListForAMultipleOne() {
        val options = "options" to ChoiceSettings.storedOptions(listOf("red", "blue", "green"), emptyMap())
        assertEquals(setOf<Any>("red", "blue"), drawn(field(FieldType.CHOICE, options), """{"one_of": ["red", "blue"]}"""))
        assertEquals(setOf<Any>(listOf("red")), drawn(field(FieldType.CHOICE, options, "multiple" to true), """{"one_of": ["red"]}"""))
        refused("draw_error_option_unknown", field(FieldType.CHOICE, options), """{"one_of": ["black"]}""")
    }

    @Test
    fun whatTheFieldDoesNotAccept_isRefused() {
        refused("draw_error_field", field(FieldType.TEXT), """{"between": [1, 6]}""")
        refused("draw_error_step_grain", field(FieldType.NUMERIC, "decimals" to 0), """{"between": [1, 6], "step": 0.5}""")
        refused("draw_error_step_grain", field(FieldType.NUMERIC, "decimals" to 1), """{"between": [1, 6], "step": 0.25}""")
        refused("draw_error_value", field(FieldType.NUMERIC, "decimals" to 0), """{"between": [0.5, 6]}""")
        refused("draw_error_value", field(FieldType.SCALE, "min" to 0, "max" to 5), """{"between": [0, 6]}""")
        refused("draw_error_value", field(FieldType.DATE), """{"between": [1, 6]}""")
        refused("draw_error_order", field(FieldType.NUMERIC, "decimals" to 0), """{"between": [6, 1]}""")
        refused("draw_error_step", field(FieldType.NUMERIC, "decimals" to 0), """{"between": [1, 6], "step": 0}""")
    }

    @Test
    fun itsStoredForm_readsBack() {
        val json = """{"draw":{"between":["08:00","10:00"],"step":300000}}"""
        val term = Term.fromJson(JSONObject(json), "f") { it }
        assertEquals(term, Term.fromJson(term.toJson(), "f") { it })
        assertEquals(JsonUtils.toMap(JSONObject(json)), JsonUtils.toMap(term.toJson().getJSONObject("draw").let { JSONObject().put("draw", it) }))
    }
}
