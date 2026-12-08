package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * What the v137 migration promises (ReadoutBodyAtV137): a readout's tile that showed its whole
 * sentence, its summary without its name in sight, shows it still, as its body; one with its name
 * in sight keeps its summary, its core.
 */
class ReadoutBodyAtV137Test {

    private val v = ReadoutBodyAtV137
    private fun show(icon: String, with: String, content: String) = JSONObject().put("icon", icon).put("with", with).put("with_place", "beside").put("content", content)

    @Test
    fun withoutItsName_itsSummaryBecomesItsBody() {
        assertEquals("body", v.show(show("alone", "none", "summary"))!!.getString("content"))
        assertEquals("body", v.show(show("none", "none", "summary"))!!.getString("content"))
    }

    @Test
    fun withItsName_orWithoutContent_nothingChanges() {
        assertNull(v.show(show("alone", "name", "summary")))
        assertNull(v.show(show("name_under", "none", "summary")))
        assertNull(v.show(show("value_under", "none", "none")))
    }

    @Test
    fun aZonesPiece_ofAReadout_isBroughtToo_anotherThingsIsNot() {
        val parts = JSONArray()
            .put(JSONObject().put("part", "piece").put("x", 0).put("y", 0).put("width", 2).put("height", 1).put("thing", "r").put("show", show("alone", "none", "summary")))
            .put(JSONObject().put("part", "piece").put("x", 2).put("y", 0).put("width", 2).put("height", 1).put("thing", "t").put("show", show("alone", "none", "summary")))
        val read = JSONArray(v.zoneParts(parts.toString(), setOf("r"))!!)
        assertEquals("body", read.getJSONObject(0).getJSONObject("show").getString("content"))
        assertEquals("summary", read.getJSONObject(1).getJSONObject("show").getString("content"))
    }
}
