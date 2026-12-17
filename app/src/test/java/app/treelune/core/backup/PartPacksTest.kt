package app.treelune.core.backup

import app.treelune.core.backup.PartElement.Kind
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a part promises of the icon packs (docs/DATA.md, « A part of the app »): they are listed
 * beside the zones, none ticked by default, a pack ticked going whole; a thing whose icon is a
 * pack's names it, a link that only warns; a selection written before the packs still reads.
 */
class PartPacksTest {

    private val pack = JSONObject().put("id", "tabler").put("files", JSONObject()
        .put("pack.json", JSONObject().put("id", "tabler").put("name", "Tabler").toString())
        .put("barbell.svg", "<svg viewBox=\"0 0 24 24\"><path d=\"M0 0h1v1z\"/></svg>"))

    private fun backup(): JSONObject = JSONObject()
        .put("metadata", JSONObject().put("export_version", 90))
        .put("data", JSONObject()
            .put("zones", JSONArray().put(JSONObject().put("id", "z1").put("name", "Sport").put("icon_name", "tabler/barbell")))
            .put("tool_instances", JSONArray().put(JSONObject().put("id", "t1").put("zone_id", "z1").put("tooltype", "note").put("grid_x", 0).put("grid_y", 0)
                .put("config_json", JSONObject().put("name", "Squats").put("icon_name", "tabler/barbell").toString())))
            .put("icon_packs", JSONArray().put(pack)))

    @Test
    fun `a thing using a pack's icon names it, a link that warns, kept when the pack is ticked`() {
        val selection = PartSelection(setOf("z1"), mapOf("t1" to false), emptySet(), emptySet(), emptySet())
        val left = PartLinks.of(backup(), selection)
        assertEquals(setOf(PartLink(PartElement(Kind.ZONE, "z1"), PartElement(Kind.PACK, "tabler")), PartLink(PartElement(Kind.TOOL, "t1"), PartElement(Kind.PACK, "tabler"))), left)
        assertTrue(left.none { it.blocking })
        assertEquals("Tabler", PartLinks.name(backup(), PartElement(Kind.PACK, "tabler")))
        assertTrue(PartLinks.of(backup(), selection.copy(packs = setOf("tabler"))).isEmpty())
    }

    @Test
    fun `the tree lists the packs, a pack ticked goes whole, none unticked`() {
        val tree = PartTree.of(backup())
        assertEquals(listOf("Tabler"), tree.packs.map { it.name })
        assertEquals(tree.packs, PartTree.read(tree.toJson()).packs)
        val none = BackupPart.cut(backup(), PartSelection(setOf("z1"), emptyMap(), emptySet(), emptySet(), emptySet()), emptyList()) { "Zone" }
        assertEquals(0, none.getJSONObject("data").getJSONArray("icon_packs").length())
        val whole = BackupPart.cut(backup(), PartSelection(setOf("z1"), emptyMap(), emptySet(), emptySet(), emptySet(), packs = setOf("tabler")), emptyList()) { "Zone" }
        assertEquals(pack.toString(), whole.getJSONObject("data").getJSONArray("icon_packs").getJSONObject(0).toString())
    }

    @Test
    fun `a selection written before the packs reads, without any`() {
        val stored = PartSelection(setOf("z1"), emptyMap(), emptySet(), emptySet(), emptySet()).toJson().apply { remove("icon_packs") }
        assertFalse(PartSelection.read(stored).packs.isNotEmpty())
    }

    @Test
    fun `a zone ticked or unticked leaves the packs and the scenes ticked as they are`() {
        val tree = PartTree.of(backup())
        val ticked = PartSelection(emptySet(), emptyMap(), emptySet(), emptySet(), emptySet(), packs = setOf("tabler"), backgrounds = setOf("scene/lake"))
        val on = app.treelune.core.ui.exports.Ticks.zone(ticked, tree, tree.zones.first(), true)
        assertEquals(setOf("tabler") to setOf("scene/lake"), on.packs to on.backgrounds)
        assertEquals(ticked, app.treelune.core.ui.exports.Ticks.zone(on, tree, tree.zones.first(), false))
    }
}
