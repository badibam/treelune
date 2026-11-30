package app.treelune.core.versioning

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PathRunsAtV130Test {

    private fun selection(filters: String, view: String = "stages") =
        """{"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "p"}, "view": "$view", "filters": [$filters]}, "field": "data.closed", "reduction": "FIRST"}"""

    @Test
    fun `a reading of stages reads the status where it read whether the run was closed`() {
        fun filters(closed: Boolean) = JSONObject(PathRunsAtV130.json(selection("""{"left": {"field": "data.closed"}, "op": "=", "right": {"constant": $closed}}"""))!!)
        val done = filters(true)
        assertEquals("data.run_status", done.getString("field"))
        val filter = done.getJSONObject("selection").getJSONArray("filters").getJSONObject(0)
        assertEquals("in", filter.getString("op"))
        assertEquals("[\"done\"]", filter.getJSONObject("right").getJSONArray("constant").toString())
        assertEquals("[\"running\",\"awaiting\"]", filters(false).getJSONObject("selection").getJSONArray("filters").getJSONObject(0)
            .getJSONObject("right").getJSONArray("constant").toString())
    }

    @Test
    fun `another view, and a selection without it, stay as they are`() {
        assertNull(PathRunsAtV130.json(selection("""{"left": {"field": "data.closed"}, "op": "=", "right": {"constant": true}}""", view = "cards")))
        assertNull(PathRunsAtV130.json("""{"selection": {"view": "stages", "filters": []}, "field": "data.state"}"""))
    }

    @Test
    fun `a Path's states lose their going back label, a run done keeps the config, one open does not`() {
        val config = """{"name": "P", "root_kind": "k", "link_types": [], "kinds": [{"key": "k", "states": [{"key": "a", "back_label": "Back"}]}]}"""
        val changed = PathRunsAtV130.config("path", config)!!
        assertFalse(changed.contains("back_label"))
        assertNull(PathRunsAtV130.config("list", """{"name": "L"}"""))

        val states = PathRunsAtV130.states(changed, mapOf(
            "done" to """{"kind": "k", "moves": [{"at": 1, "state": "start"}, {"at": 2, "state": "end"}]}""",
            "in" to """{"kind": "k", "parent": "done", "moves": []}""",
            "open" to """{"kind": "k", "moves": [{"at": 1, "state": "start"}]}""",
            "under" to """{"kind": "k", "parent": "open", "moves": []}"""))
        assertEquals(setOf("done", "in"), states.keys)
        val root = JSONObject(states.getValue("done"))
        assertTrue(root.getBoolean("frozen"))
        assertEquals("k", root.getJSONObject("grammar").getString("root_kind"))
        assertFalse(root.getJSONObject("grammar").has("name"))
        assertFalse(JSONObject(states.getValue("in")).has("grammar"))
    }
}
