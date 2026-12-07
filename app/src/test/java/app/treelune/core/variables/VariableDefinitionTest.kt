package app.treelune.core.variables

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * A variable's time of day: written as its field stores it, « 22:00 », read back the same; never
 * computed by a formula, never held by a series.
 */
class VariableDefinitionTest {

    private fun read(json: String) = VariableDefinition.fromJson(JSONObject(json), "expected") { it }

    private val time = """{"type": "TIME"}"""

    @Test
    fun `a time of day reads from its stored form and writes back the same`() {
        val definition = read("""{"values": [{"key": "bedtime", "field": $time, "constant": "22:00"}]}""")
        assertEquals(VariableDefinition.Expression.Constant(22 * 3_600_000.0), definition.values.single().expression)
        assertEquals("22:00", definition.toJson().getJSONArray("values").getJSONObject(0).get("constant"))
    }

    @Test
    fun `a time of day is written, never computed nor held by a series, and reads as HH mm`() {
        listOf(
            """{"values": [{"key": "bedtime", "field": $time, "constant": 22}]}""",
            """{"values": [{"key": "bedtime", "field": $time, "constant": "10pm"}]}""",
            """{"values": [{"key": "bedtime", "field": $time, "formula": "x"}], "terms": {}}""",
            """{"values": [{"key": "bedtime", "field": $time, "constant": "22:00"}], "series": {"unit": "DAY"}}"""
        ).forEach { json -> assertThrows(json, IllegalArgumentException::class.java) { read(json) } }
    }
}
