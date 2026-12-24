package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * What the v136 migration promises (TileShowAtV136): a thing's parts become the choices that show them, its size one a thing takes; a zone's
 * header its icon and its name, each thing's parts one piece in the box that held them.
 */
class TileShowAtV136Test {

    private val v = TileShowAtV136
    private fun part(kind: String, x: Int, y: Int, w: Int, h: Int, extra: JSONObject.() -> Unit = {}) =
        JSONObject().put("part", kind).put("x", x).put("y", y).put("width", w).put("height", h).apply(extra)
    /** The v136 choices as they were stored: `icon with place content`, and the gesture. */
    private fun show(json: JSONObject) = listOf("icon", "with", "with_place", "content").joinToString(" ") { json.getString(it) } + json.optString("gesture").let { if (it.isEmpty()) "" else " $it" }
    private fun blocks(parts: JSONArray) = (0 until parts.length()).map { parts.getJSONObject(it) }
    private fun cells(part: JSONObject) = "${part.getString("part")}@${part.getInt("x")},${part.getInt("y")} ${part.getInt("width")}x${part.getInt("height")}"

    @Test
    fun aThingsSize_isOneAThingTakes() {
        assertEquals("2x3", v.thingSize("3x3"))
        assertEquals("1x2", v.thingSize("1x4"))
        assertEquals("4xcontent", v.thingSize("4xcontent"))
        assertEquals("2x1", v.thingSize("2x1"))
    }

    @Test
    fun theHeaderSummaryAndBody_becomeTheDefault() {
        val (size, json) = v.thing("4x3", JSONArray(listOf(part("header", 0, 0, 2, 1), part("summary", 2, 0, 2, 1), part("body", 0, 1, 4, 2))), valueSecond = false)
        assertEquals("4x3", size)
        assertEquals("alone name beside summary_body", show(json))
    }

    @Test
    fun aPair_isTheIconWithItsButton_orItsValue_besideOrUnder() {
        val button = show(v.show(listOf(part("pair", 0, 0, 1, 2) { put("gesture", "add") }), valueSecond = false))
        assertEquals("alone action under none add", button)
        val value = show(v.show(listOf(part("pair", 0, 0, 2, 1)), valueSecond = true))
        assertEquals("alone value beside none", value)
    }

    @Test
    fun anIcon_keepsWhatStoodUnderIt_andAPartOutsideTheFrame_isNotRead() {
        val (_, json) = v.thing("1x1", JSONArray(listOf(part("icon", 0, 0, 1, 1) { put("below", "value") }, part("body", 0, 1, 4, 2))), valueSecond = true)
        assertEquals("value_under none beside none", show(json))
    }

    @Test
    fun aZonesHeader_becomesItsTitle_andAThingsParts_onePiece() {
        val parts = v.zone("4x2", JSONArray(listOf(
            part("header", 0, 0, 2, 1),
            part("pair", 2, 0, 2, 1) { put("thing", "t") },
            part("header", 0, 1, 2, 1) { put("thing", "u") },
            part("summary", 2, 1, 2, 1) { put("thing", "u") }
        ))) { false }
        val read = blocks(parts)
        assertEquals(listOf("title@0,0 2x1", "piece@2,0 2x1", "piece@0,1 4x1"), read.map { cells(it) })
        assertEquals("icon_name_beside", read[0].getString("layout"))
        assertEquals("action", read[1].getJSONObject("show").getString("with"))
        assertEquals("summary", read[2].getJSONObject("show").getString("content"))
    }

    @Test
    fun aZonesIconAndName_becomeOneTitle_underWhereTheNameStoodUnder() {
        val read = blocks(v.zone("2x2", JSONArray(listOf(part("icon", 0, 0, 2, 1), part("name", 0, 1, 2, 1)))) { false })
        assertEquals(listOf("title@0,0 2x2"), read.map { cells(it) })
        assertEquals("icon_name_under", read.single().getString("layout"))
    }

    @Test
    fun aRowAtV136_isLeftAsItIs_andAThingsRow_losesItsParts() {
        val row = JSONObject().put("tile_size", "2x1").put("tile_parts", JSONArray(listOf(part("header", 0, 0, 2, 1))).toString())
        v.thingRow(row, "routines")
        assertFalse(row.has("tile_parts"))
        val again = JSONObject(row.toString())
        assertEquals(row.toString(), v.thingRow(again, "routines").toString())
    }
}
