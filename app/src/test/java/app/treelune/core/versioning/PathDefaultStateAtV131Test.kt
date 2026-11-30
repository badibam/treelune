package app.treelune.core.versioning

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PathDefaultStateAtV131Test {

    private fun kind(states: String) = """{"kinds": [{"key": "k", "states": [$states]}]}"""
    private fun default(states: String) = PathDefaultStateAtV131.config(kind(states))?.let { JSONObject(it).getJSONArray("kinds").getJSONObject(0).getString("default_state") }

    @Test
    fun `the last state without a rule becomes the default`() {
        assertEquals("b", default("""{"key": "a", "manual": true}, {"key": "b"}"""))
        assertEquals("only", default("""{"key": "only"}"""))
    }

    @Test
    fun `a last state noted, recorded or ruled gives none, nor a kind without states`() {
        assertNull(default("""{"key": "a"}, {"key": "b", "manual": true}"""))
        assertNull(default("""{"key": "a", "record": true, "when": {"x": 1}}"""))
        assertNull(default("""{"key": "a", "when": {"x": 1}}"""))
        assertNull(default(""))
        // Already there: left as it is, so running it twice changes nothing
        assertNull(PathDefaultStateAtV131.config(PathDefaultStateAtV131.config(kind("""{"key": "b"}"""))!!))
    }

    @Test
    fun `a backup's Paths alone change`() {
        val data = JSONObject().put("tool_instances", org.json.JSONArray()
            .put(JSONObject().put("tooltype", "path").put("config_json", kind("""{"key": "b"}""")))
            .put(JSONObject().put("tooltype", "list").put("config_json", kind("""{"key": "b"}"""))))
        PathDefaultStateAtV131.backup(data)
        val rows = data.getJSONArray("tool_instances")
        assertEquals(true, rows.getJSONObject(0).getString("config_json").contains("default_state"))
        assertEquals(false, rows.getJSONObject(1).getString("config_json").contains("default_state"))
    }
}
