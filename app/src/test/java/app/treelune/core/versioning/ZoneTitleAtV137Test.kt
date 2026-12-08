package app.treelune.core.versioning

import app.treelune.core.look.TileParts
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What ZoneTitleAtV137 promises: a zone's icon and name laid at v136 become one title, its description goes, its pieces stay. */
class ZoneTitleAtV137Test {

    private fun block(kind: String, x: Int, y: Int, w: Int, h: Int) = JSONObject().put("part", kind).put("x", x).put("y", y).put("width", w).put("height", h)
    private fun piece(x: Int, y: Int) = block("piece", x, y, 1, 1).put("thing", "t").put("show", JSONObject().put("icon", "alone"))

    @Test
    fun itsIconAndName_becomeOneTitle_itsDescriptionGoes_itsPiecesStay() {
        val parts = JSONArray(listOf(block("icon", 0, 0, 1, 1), block("name", 1, 0, 2, 1), block("description", 0, 1, 4, 1), piece(3, 0)))
        val read = TileParts.read(ZoneTitleAtV137.zoneParts(parts.toString()))
        assertEquals(listOf("title@0,0 3x1", "piece@3,0 1x1"), read.map { "${it.kind.key}@${it.x},${it.y} ${it.width}x${it.height}" })
        assertEquals(TileParts.Layout.ICON_NAME_BESIDE, read[0].layout)
    }

    @Test
    fun aPieceTheTitleCovers_goesUnder() {
        val parts = JSONArray(listOf(block("icon", 0, 0, 1, 1), piece(1, 0), block("name", 2, 0, 2, 1)))
        val read = TileParts.read(ZoneTitleAtV137.zoneParts(parts.toString()))
        assertEquals(listOf("title@0,0 4x1", "piece@0,1 1x1"), read.map { "${it.kind.key}@${it.x},${it.y} ${it.width}x${it.height}" })
    }

    @Test
    fun aTitleAlready_isLeftAsItIs() {
        assertNull(ZoneTitleAtV137.zoneParts(JSONArray(listOf(block("title", 0, 0, 4, 1).put("layout", "icon"))).toString()))
    }
}
