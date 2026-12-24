package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * What the v134 migration promises (TilePartsAtV134): the size in width × height alone, and every tile showing what it showed, laid in
 * parts; a zone's pieces become parts of its things where its tile showed them, those it did not
 * show outside its frame.
 */
class TilePartsAtV134Test {

    private val v = TilePartsAtV134
    /** A v134 part as it was stored: the app no longer reads a thing's parts, nor a zone's of that form. */
    private data class P(val kind: String, val x: Int, val y: Int, val w: Int, val h: Int, val grows: Boolean, val below: String, val gesture: String?, val thing: String?)
    private fun parts(array: JSONArray) = (0 until array.length()).map { array.getJSONObject(it) }.map { o ->
        P(o.getString("part"), o.getInt("x"), o.getInt("y"), o.getInt("width"), o.getInt("height"), o.optBoolean("grows", false),
            o.optString("below").ifEmpty { "none" }, o.optString("gesture").takeIf { it.isNotEmpty() }, o.optString("thing").takeIf { it.isNotEmpty() })
    }
    private fun p(kind: String, x: Int, y: Int, w: Int, h: Int, grows: Boolean = false, below: String = "none", gesture: String? = null, thing: String? = null) =
        P(kind, x, y, w, h, grows, below, gesture, thing)

    @Test
    fun theSize_losesItsFormInIcons() {
        assertEquals("1x1", v.size("icon"))
        assertEquals("2x1", v.size("icons_2x1"))
        assertEquals("1x3", v.size("icons_1x3"))
        assertEquals("4xcontent", v.size("4xcontent"))
    }

    @Test
    fun aThingsTile_showsWhatItShowed() {
        val tool = v.tool("notes")
        assertEquals(listOf(p("icon", 0, 0, 1, 1)), parts(v.thingParts("icon", tool)))
        assertEquals(listOf(p("pair", 0, 0, 1, 2)), parts(v.thingParts("icons_1x2", tool)))
        // A type without a second cell, its icon alone across the pair's cells
        assertEquals(listOf(p("icon", 0, 0, 2, 1)), parts(v.thingParts("icons_2x1", v.tool("chart"))))
        assertEquals(listOf(p("header", 0, 0, 2, 1), p("summary", 2, 0, 2, 1), p("body", 0, 1, 4, 3)), parts(v.thingParts("4x4", tool)))
        assertEquals(listOf(p("header", 0, 0, 2, 1), p("summary", 0, 1, 2, 1)), parts(v.thingParts("2x2", tool)))
        assertEquals(listOf(p("header", 0, 0, 2, 1), p("summary", 2, 0, 2, 1), p("body", 0, 1, 4, 1, grows = true)), parts(v.thingParts("4xcontent", tool)))
        // A Path's summary beside its header only; a schema without one; a readout without a body
        assertEquals(listOf(p("header", 0, 0, 2, 1), p("body", 0, 1, 2, 2)), parts(v.thingParts("2x3", v.tool("path"))))
        assertEquals(listOf(p("header", 0, 0, 4, 1), p("body", 0, 1, 4, 2)), parts(v.thingParts("4x3", v.tool("schema"))))
        assertEquals(listOf(p("header", 0, 0, 2, 1), p("summary", 2, 0, 2, 1)), parts(v.thingParts("4x3", v.READOUT)))
        // A variable of several values: its header across the row, its values in its body
        assertEquals(listOf(p("header", 0, 0, 4, 1), p("body", 0, 1, 4, 1)), parts(v.thingParts("4x2", v.variable("""{"values": [{}, {}]}"""))))
    }

    @Test
    fun aZoneInIcons_laysItsPiecesAlongItsStrip_whatDidNotHoldOutside() {
        val things = mapOf("n" to v.tool("notes"), "c" to v.tool("chart"), "r" to v.READOUT, "t" to v.TASK)
        val pieces = """[{"id": "n", "form": "pair", "gesture": "add"}, {"id": "r", "form": "pair"}, {"id": "t", "form": "acts", "gesture": "start"}, {"id": "c", "form": "pair"}]"""
        val laid = parts(v.zoneParts("icons_1x4", pieces, false) { things.getValue(it) })
        assertEquals(listOf(
            p("icon", 0, 0, 1, 1),
            p("pair", 0, 1, 1, 2, gesture = "add", thing = "n"),
            // A readout's pair, its core under its icon in one cell
            p("icon", 0, 3, 1, 1, below = "value", thing = "r"),
            // No room left: outside, under the frame
            p("icon", 0, 4, 1, 1, gesture = "start", thing = "t"),
            p("icon", 0, 5, 1, 1, thing = "c")
        ), laid)
    }

    @Test
    fun aZoneInText_laysItsHeader_thenItsPiecesUnderIt() {
        val things = mapOf("a" to v.tool("notes"), "b" to v.tool("notes"))
        val pieces = """[{"id": "a", "form": "pair", "gesture": "add"}, {"id": "b", "form": "icon"}]"""
        assertEquals(listOf(
            p("header", 0, 0, 4, 1),
            p("header", 0, 1, 2, 1, thing = "a"), p("summary", 2, 1, 2, 1, thing = "a"),
            p("header", 0, 2, 2, 1, thing = "b")
        ), parts(v.zoneParts("4x3", pieces, false) { things.getValue(it) }))
        // In icons 4 wide, the pieces start beside the header
        assertEquals(listOf(p("header", 0, 0, 2, 1), p("pair", 2, 0, 2, 1, gesture = "add", thing = "a")),
            parts(v.zoneParts("4x1", """[{"id": "a", "form": "pair", "gesture": "add"}]""", true) { things.getValue(it) }))
        // Without a piece, its header over the whole tile
        assertEquals(listOf(p("header", 0, 0, 2, 2)), parts(v.zoneParts("2x2", null, false) { v.UNKNOWN }))
    }

    @Test
    fun aBackup_isBroughtToV134_itsZonesPiecesNamingTheirThings() {
        val data = JSONObject("""{
            "tool_instances": [{"id": "n", "tooltype": "notes", "config_json": "{\"name\":\"N\",\"tile_size\":\"icon\"}"}],
            "variables": [{"id": "v", "tile_size": "icons_2x1", "definition_json": "{\"values\": [{}]}"}],
            "routines": [], "tasks": [], "readouts": [],
            "zones": [{"id": "z", "tile_size": "icons_1x2", "tile_pieces": "[{\"id\":\"v\",\"form\":\"pair\"}]", "tile_pieces_icons": false}]
        }""")
        v.backup(data)
        val config = JSONObject(data.getJSONArray("tool_instances").getJSONObject(0).getString("config_json"))
        assertEquals("1x1", config.getString("tile_size"))
        assertEquals(listOf(p("icon", 0, 0, 1, 1)), parts(config.getJSONArray("tile_parts")))
        assertEquals(listOf(p("pair", 0, 0, 2, 1)), parts(JSONArray(data.getJSONArray("variables").getJSONObject(0).getString("tile_parts"))))
        val zone = data.getJSONArray("zones").getJSONObject(0)
        assertEquals("1x2", zone.getString("tile_size"))
        assertEquals(listOf(p("icon", 0, 0, 1, 1), p("icon", 0, 1, 1, 1, below = "value", thing = "v")), parts(JSONArray(zone.getString("tile_parts"))))
        assertFalse(zone.has("tile_pieces") || zone.has("tile_pieces_icons"))
    }
}
