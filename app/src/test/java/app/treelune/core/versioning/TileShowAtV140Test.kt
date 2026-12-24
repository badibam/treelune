package app.treelune.core.versioning

import app.treelune.core.look.TileLay
import app.treelune.core.look.TileOffer
import app.treelune.core.look.TileShow
import app.treelune.core.tools.TileSummary
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the v140 migration promises (TileShowAtV140): a tile's ticked choices are what it drew at
 * its size, the buttons of its summary become its own, and all of it holds.
 */
class TileShowAtV140Test {

    private val v = TileShowAtV140
    private fun former(icon: String, with: String, place: String, content: String, gesture: String? = null) =
        JSONObject().put("icon", icon).put("with", with).put("with_place", place).put("content", content).apply { gesture?.let { put("gesture", it) } }
    private fun said(show: JSONObject?) = TileShow.short(TileShow.read(show!!.toString())!!)
    private val default = former("alone", "name", "beside", "summary_body")

    @Test
    fun aTile_ticksWhatItShowed_notAllItAskedFor() {
        assertEquals("icon,name beside", said(v.show(default, "2x1", v.tool("structured"))))
        assertEquals("icon,name,summary buttons=add beside", said(v.show(default, "4x1", v.tool("list"))))
        assertEquals("icon,name,summary,body buttons=add beside", said(v.show(default, "4x3", v.tool("notes"))))
        assertEquals("icon,name,body beside", said(v.show(default, "2x2", v.tool("chart"))))
        assertEquals("summary buttons=start beside", said(v.show(former("none", "none", "beside", "summary_body"), "2x1", v.tool("sequence"))))
        assertEquals("icon buttons=start beside", said(v.show(former("alone", "action", "beside", "summary"), "2x1", v.tool("sequence"))))
        assertEquals("icon beside", said(v.show(former("none", "none", "beside", "none"), "2x1", v.tool("notes"))))
    }

    @Test
    fun oneCellWide_itsIconAlone_orItsButtonOrItsValueUnderIt() {
        assertEquals("icon beside", said(v.show(default, "1x1", v.tool("notes"))))
        assertEquals("icon buttons=add under", said(v.show(default, "1x2", v.tool("notes"))))
        assertEquals("icon,value under", said(v.show(default, "1x2", v.tool("messages"))))
        assertEquals("icon beside", said(v.show(default, "1x2", v.tool("chart"))))
    }

    @Test
    fun aSecondButton_isTickedOnlyWhereTheSummaryHadTheRoom() {
        assertEquals("icon,name,summary buttons=repeat_last beside", said(v.show(default, "4x1", v.tool("tracking"))))
        assertEquals("icon,summary buttons=repeat_last,edit_last beside", said(v.show(former("alone", "none", "beside", "summary"), "4x1", v.tool("tracking"))))
        assertEquals("summary buttons=start,chat beside", said(v.show(former("none", "none", "beside", "summary"), "4x1", v.routine("alone_or_conversation"))))
        assertEquals("icon,name,body buttons=start beside", said(v.show(former("alone", "name", "beside", "body"), "4x2", v.TASK)))
    }

    @Test
    fun whateverATileShowed_itStillShowsAtItsSize() {
        val things = listOf("list", "notes", "agenda", "questionnaire", "sequence", "tracking", "messages", "chart", "schema").associateWith { v.tool(it) } +
            mapOf("task" to v.TASK, "routine" to v.routine("alone_or_conversation"), "variable" to v.VALUED)
        val sizes = listOf("1x1", "1x2", "2x1", "2x2", "2x3", "2x4", "4x1", "4x2", "4x3", "4x5", "4xcontent", "1x3", "1x4", "3x1", "3x2", "3x3")
        for ((name, thing) in things) for (size in sizes) for (piece in listOf(false, true)) {
            // A thing's tile takes no such size, a piece's block never follows its content
            if (if (piece) size == "4xcontent" else size in setOf("1x3", "1x4", "3x1", "3x2", "3x3")) continue
            val offer = TileOffer(if (!thing.summary) TileSummary.NONE else if (thing.bodyFirst) TileSummary.BODY_FIRST else TileSummary.SUMMARY_FIRST, true, thing.value, thing.button)
            val (w, h) = size.split("x").let { it[0].toInt() to it[1].toIntOrNull() }
            for (icon in listOf("none", "alone", "name_under", "value_under")) for (with in listOf("none", "name", "value", "action")) for (place in listOf("beside", "under")) for (content in listOf("none", "summary", "body", "summary_body")) {
                val show = TileShow.read(v.show(former(icon, with, place, content), size, thing, piece)!!.toString())!!
                val at = "$name $size piece=$piece $icon $with $place $content -> ${TileShow.short(show)}"
                assertNull(at, TileShow.check(show, offer))
                assertEquals(at, emptyList<String>(), TileLay.lay(show, w, h, offer, piece).left)
            }
        }
    }

    @Test
    fun aBackup_isBroughtToV140_itsZonesPiecesByTheirThing_andTwiceChangesNothing() {
        val piece = JSONObject().put("part", "piece").put("x", 0).put("y", 1).put("width", 4).put("height", 1).put("thing", "t").put("show", former("alone", "name", "beside", "summary"))
        val data = JSONObject()
            .put("tool_instances", JSONArray().put(JSONObject().put("id", "t").put("tooltype", "list")
                .put("config_json", JSONObject().put("tile_size", "2x1").put("tile_show", former("alone", "action", "beside", "none", "add")).toString())))
            .put("routines", JSONArray().put(JSONObject().put("id", "r").put("usage", "conversation_or_alone").put("tile_size", "4x3").put("tile_show", former("none", "none", "beside", "summary_body").toString())))
            .put("zones", JSONArray().put(JSONObject().put("id", "z").put("tile_parts", JSONArray().put(piece).toString())))
        v.backup(data)
        val config = JSONObject(data.getJSONArray("tool_instances").getJSONObject(0).getString("config_json"))
        assertEquals("icon buttons=add beside", said(config.getJSONObject("tile_show")))
        assertEquals("summary,body buttons=start,run beside", said(JSONObject(data.getJSONArray("routines").getJSONObject(0).getString("tile_show"))))
        assertEquals("icon,name,summary buttons=add beside", said(JSONArray(data.getJSONArray("zones").getJSONObject(0).getString("tile_parts")).getJSONObject(0).getJSONObject("show")))
        val once = data.toString()
        v.backup(data)
        assertEquals(once, data.toString())
    }

    @Test
    fun aVariablesValueChosen_isKeptWhereItShows() {
        val shown = v.show(former("value_under", "none", "beside", "none").put("value", "week"), "1x1", v.VALUED, piece = true)!!
        assertEquals("week", shown.getString("value"))
        assertFalse(v.show(former("alone", "none", "beside", "none").put("value", "week"), "1x1", v.VALUED, piece = true)!!.has("value"))
        assertTrue(shown.getJSONArray("show").toString().contains("value"))
    }
}
