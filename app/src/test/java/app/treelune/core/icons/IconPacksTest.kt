package app.treelune.core.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Covers the packs the user imports (IconPacks) and the vocabulary they join (IconIndex.merged):
 * an icon's name from its file, a refused SVG said and left out, a line pack restyled and any
 * other laid as drawn, a pixel pack's grid found, a pack.json's word winning, and one search over
 * every pack, Lucide first, a pack's names and categories prefixed by its id.
 */
class IconPacksTest {

    @get:Rule val folder = TemporaryFolder()

    private fun packs() = IconPacks(folder.newFolder("packs"))
    private val lucide = IconIndex.parse(File("src/main/assets/icons/lucide/pack.json").readText())

    private val line = """<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="9"/></svg>"""
    private val filled = """<svg viewBox="0 0 24 24"><path d="M2 2h20v20H2z"/></svg>"""
    private val pixel = """<svg viewBox="0 0 16 16"><path d="M2 2h4v1H2zM2 3h1v4H2z"/><rect x="8" y="8" width="3" height="3"/></svg>"""

    @Test
    fun aZipOfSvgsAlone_namesItsIconsByTheirFiles_andSaysWhatItRefuses() {
        val store = packs()
        val imported = store.import(mapOf("My Barbell.svg" to line, "two-colours.svg" to """<svg viewBox="0 0 24 24"><path d="M0 0h1v1z" fill="#000"/><path d="M2 0h1v1z" fill="red"/></svg>"""), "Gym", replace = false) { it }
        assertEquals("Gym", imported.pack.name)
        assertEquals(1, imported.pack.count)
        assertEquals(listOf("two-colours.svg"), imported.refused.map { it.file })
        assertTrue(imported.pack.restyle)
        assertNull(imported.pack.pixel)
        val index = IconIndex.merged(lucide, store.all())
        val id = imported.pack.id
        assertEquals("$id/my-barbell", index.resolve("$id/my-barbell"))
        assertEquals(id, index.packOf("$id/my-barbell")!!.id)
        assertEquals("""<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="9"/></svg>""", store.svg(id, "my-barbell"))
    }

    @Test
    fun aFilledPack_isLaidAsDrawn_aPixelPackHasItsGrid_aPackJsonsWordWins() {
        val store = packs()
        assertFalse(store.import(mapOf("a.svg" to filled), "Solid", false) { it }.pack.restyle)
        val pixels = store.import(mapOf("a.svg" to pixel), "Pixels", false) { it }.pack
        assertEquals(16, pixels.pixel)
        assertFalse(pixels.restyle)
        val declared = store.import(mapOf("pack.json" to """{"id": "tabler", "name": "Tabler", "credit": "MIT", "restyle": false,
            "icons": [{"name": "barbell", "tags": ["gym", "weight"], "categories": ["sport"]}], "categories": [{"id": "sport", "icon": "barbell"}]}""",
            "icons/barbell.svg" to line), null, false) { it }.pack
        assertEquals("tabler", declared.id)
        assertFalse(declared.restyle)
        // The same id again is refused, unless replaced
        assertThrows(IconPacks.Refused::class.java) { store.import(mapOf("pack.json" to """{"id": "tabler"}""", "x.svg" to line), null, false) { it } }
        assertEquals("tabler", store.import(mapOf("pack.json" to """{"id": "tabler"}""", "x.svg" to line), null, true) { it }.pack.id)
    }

    @Test
    fun oneSearchOverEveryPack_lucideFirst_countedByPack_aPacksCategoriesPrefixed() {
        val store = packs()
        store.import(mapOf("pack.json" to """{"id": "tabler", "name": "Tabler", "icons": [{"name": "barbell", "tags": ["dumbbell"], "categories": ["sport"]}],
            "categories": [{"id": "sport", "icon": "barbell"}]}""", "barbell.svg" to line), null, false) { it }
        val index = IconIndex.merged(lucide, store.all())
        val found = index.search(listOf("dumbbell"), emptyList(), 100)
        assertEquals("lucide", found.matches.first().pack)
        assertEquals("tabler/barbell", found.matches.last().name)
        assertEquals(1, found.countByPack["tabler"])
        assertTrue(index.isCategory("tabler/sport"))
        assertEquals(listOf("tabler/barbell"), index.search(emptyList(), emptyList(), 100, packs = listOf("tabler")).matches.map { it.name })
        // A pack's name is searched without its prefix
        assertEquals("tabler/barbell", index.search(listOf("barbell"), emptyList(), 100, packs = listOf("tabler")).matches.single().name)
    }

    @Test
    fun aRefusedImport_writesNothing_andLeavesThePacksAsTheyWere() {
        val store = packs()
        store.import(mapOf("pack.json" to """{"id": "kept"}""", "a.svg" to line), null, false) { it }
        fun refusal(packJson: String, replace: Boolean = false) =
            assertThrows(IconPacks.Refused::class.java) { store.import(mapOf("pack.json" to packJson, "a.svg" to line), null, replace) { it } }.message
        // Categories as words rather than objects
        assertEquals("icon_pack_error_categories", refusal("""{"id": "ile", "categories": ["nature", "buildings"]}"""))
        assertEquals("icon_pack_error_categories", refusal("""{"id": "ile", "categories": "nature"}"""))
        assertEquals("icon_pack_error_json", refusal("not json"))
        // A pack of the app's, replaced by one that does not read, stays
        assertEquals("icon_pack_error_categories", refusal("""{"id": "kept", "categories": ["nature"]}""", replace = true))
        assertEquals(listOf("kept"), store.all().map { it.packs.single().id })
        assertEquals(listOf("a"), store.all().single().icons.map { it.name })
        // Nothing of the refused ones stands in the way of the corrected file
        assertEquals("ile", store.import(mapOf("pack.json" to """{"id": "ile", "categories": [{"id": "nature", "icon": "a"}]}""", "a.svg" to line), null, false) { it }.pack.id)
    }

    @Test
    fun aPackOf0913_unreadableByItsCategories_isDeleted_theOthersUntouched_itsIdFree() {
        val root = folder.newFolder("old")
        val store = IconPacks(root)
        store.import(mapOf("pack.json" to """{"id": "sound", "icons": [{"name": "a", "categories": ["x"]}], "categories": [{"id": "x", "icon": "a"}]}""", "a.svg" to line), null, false) { it }
        // Icons naming a category the pack does not declare still read: nothing to delete
        store.import(mapOf("pack.json" to """{"id": "loose", "icons": [{"name": "a", "categories": ["y"]}]}""", "a.svg" to line), null, false) { it }
        val before = File(root, "sound/pack.json").readText()
        // As 0.9.13 left them: words, or words among objects
        for (categories in listOf("""["nature", "shapes"]""", """["nature", {"id": "sea", "icon": "b"}]""")) {
            store.import(mapOf("pack.json" to """{"id": "ile"}""", "b.svg" to line), null, false) { it }
            val broken = File(root, "ile/pack.json")
            broken.writeText(org.json.JSONObject(broken.readText()).put("categories", org.json.JSONArray(categories)).toString())
            assertThrows(org.json.JSONException::class.java) { store.all() }
            assertEquals(listOf("ile"), store.deleteUnreadable())
            assertFalse(File(root, "ile").exists())
            assertEquals(setOf("sound", "loose"), store.all().map { it.packs.single().id }.toSet())
            assertTrue(store.deleteUnreadable().isEmpty())
        }
        assertEquals(before, File(root, "sound/pack.json").readText())
    }

    @Test
    fun anImportOfAnIdTaken_saysWhich_andReplacesItOnceAsked() {
        val store = packs()
        val files = mapOf("pack.json" to """{"id": "ile"}""", "a.svg" to line)
        store.import(files, null, false) { it }
        assertEquals("ile", assertThrows(IconPacks.Exists::class.java) { store.import(files, null, false) { it } }.id)
        store.import(mapOf("pack.json" to """{"id": "ile"}""", "b.svg" to line), null, true) { it }
        assertEquals(listOf("b"), store.all().single().icons.map { it.name })
    }

    @Test
    fun anIconRemoved_renamed_restyled_added_andTheLastOneKept() {
        val store = packs()
        val id = store.import(mapOf("a.svg" to line, "b.svg" to line), "P", false) { it }.pack.id
        store.removeIcon(id, "a") { it }
        assertThrows(IconPacks.Refused::class.java) { store.removeIcon(id, "b") { it } }
        store.rename(id, "Renamed") { it }
        store.setRestyle(id, false) { it }
        assertEquals(listOf("bad.svg"), store.addIcons(id, mapOf("c.svg" to line, "bad.svg" to "<html/>")) { it }.map { it.file })
        val pack = store.all().single()
        assertEquals("Renamed", pack.packs.single().name)
        assertFalse(pack.packs.single().restyle)
        assertEquals(listOf("b", "c"), pack.icons.map { it.name })
        store.delete(id)
        assertTrue(store.all().isEmpty())
    }
}
