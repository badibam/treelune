package app.treelune.core.versioning

import app.treelune.core.look.TileParts
import app.treelune.core.look.TileShow
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * What the v136 migration promises (TileShowAtV136, docs/design/tile-settings.md, « La migration
 * 136 »): a thing's parts become the choices that show them, its size one a thing takes; a zone's
 * header its icon and its name, each thing's parts one piece in the box that held them.
 */
class TileShowAtV136Test {

    private val v = TileShowAtV136
    private fun part(kind: String, x: Int, y: Int, w: Int, h: Int, extra: JSONObject.() -> Unit = {}) =
        JSONObject().put("part", kind).put("x", x).put("y", y).put("width", w).put("height", h).apply(extra)
    private fun show(json: JSONObject) = TileShow.read(json.toString())!!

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
        assertEquals(TileShow.DEFAULT, show(json))
    }

    @Test
    fun aPair_isTheIconWithItsButton_orItsValue_besideOrUnder() {
        val button = show(v.show(listOf(part("pair", 0, 0, 1, 2) { put("gesture", "add") }), valueSecond = false))
        assertEquals(TileShow.With.SECOND, button.with)
        assertEquals(TileShow.Place.UNDER, button.place)
        assertEquals("add", button.gesture)
        val value = show(v.show(listOf(part("pair", 0, 0, 2, 1)), valueSecond = true))
        assertEquals(TileShow.With.VALUE, value.with)
        assertEquals(TileShow.Place.BESIDE, value.place)
        assertEquals(TileShow.Content.NONE, value.content)
    }

    @Test
    fun anIcon_keepsWhatStoodUnderIt_andAPartOutsideTheFrame_isNotRead() {
        val (_, json) = v.thing("1x1", JSONArray(listOf(part("icon", 0, 0, 1, 1) { put("below", "value") }, part("body", 0, 1, 4, 2))), valueSecond = true)
        val read = show(json)
        assertEquals(TileShow.Icon.VALUE_UNDER, read.icon)
        assertEquals(TileShow.Content.NONE, read.content)
    }

    @Test
    fun aZonesHeader_becomesItsTitle_andAThingsParts_onePiece() {
        val parts = v.zone("4x2", JSONArray(listOf(
            part("header", 0, 0, 2, 1),
            part("pair", 2, 0, 2, 1) { put("thing", "t") },
            part("header", 0, 1, 2, 1) { put("thing", "u") },
            part("summary", 2, 1, 2, 1) { put("thing", "u") }
        ))) { false }
        val read = TileParts.read(parts.toString())
        assertEquals(listOf("title@0,0 2x1", "piece@2,0 2x1", "piece@0,1 4x1"), read.map { "${it.kind.key}@${it.x},${it.y} ${it.width}x${it.height}" })
        assertEquals(TileParts.Layout.ICON_NAME_BESIDE, read[0].layout)
        assertEquals(TileShow.With.SECOND, read[1].show!!.with)
        assertEquals(TileShow.Content.SUMMARY, read[2].show!!.content)
    }

    @Test
    fun aZonesIconAndName_becomeOneTitle_underWhereTheNameStoodUnder() {
        val read = TileParts.read(v.zone("2x2", JSONArray(listOf(part("icon", 0, 0, 2, 1), part("name", 0, 1, 2, 1)))) { false }.toString())
        assertEquals(listOf("title@0,0 2x2"), read.map { "${it.kind.key}@${it.x},${it.y} ${it.width}x${it.height}" })
        assertEquals(TileParts.Layout.ICON_NAME_UNDER, read.single().layout)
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
