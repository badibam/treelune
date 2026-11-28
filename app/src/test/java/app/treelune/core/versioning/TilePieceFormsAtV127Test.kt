package app.treelune.core.versioning

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Covers the v127 move: a piece's summary becomes its form, a pair holding the gesture of its thing. */
class TilePieceFormsAtV127Test {

    @Test
    fun aTrackingReceivesItsFirstShortcutsPlus_whenItHasOne() {
        fun of(config: String) = TilePieceFormsAtV127.gestureOfTool("tracking", config)
        assertEquals("shortcut_add", of("""{"type": "numeric", "items": [{"name": "Coffee"}]}"""))
        assertEquals("free_entry", of("""{"type": "numeric", "items": []}"""))
        assertEquals("free_entry", of("""{"type": "boolean", "items": [{"name": "Coffee"}]}"""))
    }

    @Test
    fun aBackupsZones_takeTheNewForm_orderKept() {
        val data = JSONObject("""{
            "tool_instances": [{"id": "n", "tooltype": "notes", "config_json": "{}"}, {"id": "g", "tooltype": "goal", "config_json": "{}"}],
            "tasks": [{"id": "t"}],
            "zones": [{"id": "z", "tile_pieces": "[{\"id\":\"n\",\"summary\":true},{\"id\":\"g\",\"summary\":true},{\"id\":\"t\",\"summary\":false}]"}, {"id": "y", "tile_pieces": null}]
        }""")
        TilePieceFormsAtV127.backup(data)
        val zones = data.getJSONArray("zones")
        val pieces = app.treelune.core.look.TilePieces.read(zones.getJSONObject(0).getString("tile_pieces"))
        assertEquals(listOf("n pair add", "g pair null", "t icon null"), pieces.map { "${it.id} ${it.form.key} ${it.gesture}" })
        assertEquals(true, zones.getJSONObject(1).isNull("tile_pieces"))
        assertNull(TilePieceFormsAtV127.pieces(null, emptyMap()))
    }
}
