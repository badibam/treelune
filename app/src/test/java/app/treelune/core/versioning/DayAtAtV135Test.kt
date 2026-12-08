package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DayAtAtV135Test {

    @Test
    fun `today_at(t) becomes day_at(t, now()), its argument kept as written, each call of the formula`() {
        assertEquals("bedtime - day_at({var:abc.bedtime}, now())", DayAtAtV135.formula("bedtime - today_at({var:abc.bedtime})"))
        assertEquals("min(day_at(a, now()), day_at((b), now()))", DayAtAtV135.formula("min(today_at(a), today_at((b)))"))
    }

    @Test
    fun `a name that only ends in today_at, and a formula without it, stay as they are`() {
        assertEquals("not_today_at(a) + x", DayAtAtV135.formula("not_today_at(a) + x"))
        assertEquals("now() - meal", DayAtAtV135.formula("now() - meal"))
        assertEquals("today_at(a", DayAtAtV135.formula("today_at(a"))
    }

    @Test
    fun `a variable's formula values are rewritten, its constants and a definition without today_at left alone`() {
        val definition = JSONObject().put("terms", JSONObject()).put("values", JSONArray()
            .put(JSONObject().put("key", "late").put("formula", "bedtime - today_at({var:abc.bedtime})"))
            .put(JSONObject().put("key", "bedtime").put("constant", "22:00")))
        val after = JSONObject(DayAtAtV135.definition(definition.toString())!!)
        assertEquals("bedtime - day_at({var:abc.bedtime}, now())", after.getJSONArray("values").getJSONObject(0).getString("formula"))
        assertEquals("22:00", after.getJSONArray("values").getJSONObject(1).getString("constant"))
        assertNull(DayAtAtV135.definition(JSONObject().put("values", JSONArray().put(JSONObject().put("key", "v").put("formula", "a + 1"))).toString()))
    }

    @Test
    fun `a backup's variables are rewritten in place`() {
        val definition = JSONObject().put("values", JSONArray().put(JSONObject().put("key", "value").put("formula", "x - today_at(t)")))
        val data = JSONObject().put("variables", JSONArray().put(JSONObject().put("id", "v1").put("definition_json", definition.toString())))
        DayAtAtV135.backup(data)
        val stored = JSONObject(data.getJSONArray("variables").getJSONObject(0).getString("definition_json"))
        assertEquals("x - day_at(t, now())", stored.getJSONArray("values").getJSONObject(0).getString("formula"))
    }
}
