package app.treelune.core.fields.settings

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parts of a config written alone by where they stand, the rest left as it is, all or none. */
class ConfigChangesTest {

    private val config = JSONObject("""{"name": "Course", "texture": "DOTS", "kinds": [
        {"key": "run", "name": "Run"},
        {"key": "level", "name": "Level", "states": [{"key": "reached", "name": "Reached", "when": {"right": {"constant": 5}}}, {"key": "coming"}], "effects": [{"on": 1}]}],
        "nodes": [{"id": "a/b", "label": "A"}], "twins": [{"name": "x"}, {"name": "x"}]}""")

    /** The key of a refusal, with its values, in place of its text. */
    private val shared: (String) -> String = { "$it %1\$s".let { t -> if (it.endsWith("_path")) "$t %2\$s %3\$s" else t } }

    private fun apply(vararg changes: String) = ConfigChanges.apply(config, JSONArray(changes.map { JSONObject(it) }), shared)
    private fun changed(vararg changes: String) = (apply(*changes) as ConfigChanges.Applied.Config)
    private fun refused(vararg changes: String) = (apply(*changes) as ConfigChanges.Applied.Refused).message
    private fun states(config: JSONObject) = ElementKeys.objects(config.getJSONArray("kinds").getJSONObject(1).getJSONArray("states")).map { it.getString("key") }

    @Test
    fun `a value deep in the config, a setting added, one taken out, the rest as it was and the config given untouched`() {
        val before = config.toString()
        val next = changed("""{"path": ["kinds", "level", "states", "reached", "when"], "value": {"right": {"constant": 8}}}""",
            """{"path": ["description"], "value": "New"}""", """{"path": ["texture"], "remove": true}""")
        val reached = next.config.getJSONArray("kinds").getJSONObject(1).getJSONArray("states").getJSONObject(0)
        assertEquals(8, reached.getJSONObject("when").getJSONObject("right").getInt("constant"))
        assertEquals("Reached", reached.getString("name"))
        assertEquals("New", next.config.getString("description"))
        assertFalse(next.config.has("texture"))
        assertEquals("Course", next.config.getString("name"))
        assertEquals(before, config.toString())
        assertEquals(listOf("kinds", 1, "states", 0, "when"), next.places[0])
        assertNull(next.places[2])
        assertEquals("New", ConfigChanges.at(next.config, next.places[1]!!))
    }

    @Test
    fun `an element replaced keeps what names it, added last or before another, in a list not written yet too, or taken out`() {
        val replaced = changed("""{"path": ["nodes", "a/b"], "value": {"label": "B"}}""").config.getJSONArray("nodes").getJSONObject(0)
        assertEquals("a/b" to "B", replaced.getString("id") to replaced.getString("label"))
        val added = changed("""{"path": ["kinds", "level", "states"], "add": {"key": "held"}, "before": "coming"}""", """{"path": ["kinds", "level", "states"], "add": {"key": "last"}}""")
        assertEquals(listOf("reached", "held", "coming", "last"), states(added.config))
        assertEquals(listOf<Any>("kinds", 1, "states", 1), added.places[0])
        assertEquals(1, changed("""{"path": ["marks"], "add": {"key": "late"}}""").config.getJSONArray("marks").length())
        assertEquals(listOf("coming"), states(changed("""{"path": ["kinds", "level", "states", "reached"], "remove": true}""").config))
    }

    @Test
    fun `a path that leads nowhere is refused with what there is, and nothing is applied`() {
        assertEquals("service_error_config_change_path levels [\"kinds\"] run, level", refused("""{"path": ["description"], "value": "x"}""", """{"path": ["kinds", "levels", "name"], "value": "x"}"""))
        assertTrue(refused("""{"path": ["kinds", "new"], "value": {}}""").startsWith("service_error_config_change_path new"))
        assertTrue(refused("""{"path": ["gone"], "remove": true}""").startsWith("service_error_config_change_path gone"))
        assertTrue(refused("""{"path": ["kinds", "level", "effects", "0"], "remove": true}""").startsWith("service_error_config_change_unnamed"))
        assertTrue(refused("""{"path": ["twins", "x"], "remove": true}""").startsWith("service_error_config_change_several"))
        assertTrue(refused("""{"path": ["name"], "add": "x"}""").startsWith("service_error_config_change_list"))
    }

    @Test
    fun `a change says one thing, a value null never taking out`() {
        for (change in listOf("""{"path": [], "value": 1}""", """{"path": ["kinds", 1], "value": 1}""", """{"path": ["name"]}""", """{"path": ["name"], "value": null}""",
            """{"path": ["name"], "value": "x", "remove": true}""", """{"path": ["name"], "remove": false}""", """{"path": ["name"], "value": "x", "before": "y"}""")) {
            assertTrue(change, refused(change).startsWith("service_error_config_change_form"))
        }
        assertTrue(ConfigChanges.apply(config, JSONArray(), shared) is ConfigChanges.Applied.Refused)
    }

    @Test
    fun `the paths of an outline all lead where they say`() {
        val outline = ConfigChanges.outline(JSONObject(config.toString()).put("long", JSONObject().put("text", "x".repeat(500))))
        assertTrue(outline.any { it["path"] == listOf("long", "text") })
        outline.filter { (it["path"] as List<*>).first() != "long" }.forEach { assertTrue(ConfigChanges.find(config, JSONArray(it["path"] as List<*>), shared) is ConfigChanges.Found.Value) }
    }
}
