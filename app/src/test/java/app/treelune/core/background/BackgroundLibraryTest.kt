package app.treelune.core.background

import app.treelune.core.icons.JavaPictureCodec
import app.treelune.core.icons.Pixels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Covers the library of scenes and lots (BackgroundLibrary, BackgroundSpecs): a scene read with its
 * dimensions and layers, its images of its layers' sizes, companions included; a lot's pieces by
 * kind; what is refused said, the library left as it was; an id taken refused unless replaced.
 */
class BackgroundLibraryTest {

    @get:Rule val folder = TemporaryFolder()

    private fun png(width: Int, height: Int) = JavaPictureCodec.encode(Pixels(width, height, IntArray(width * height) { Pixels.argbOf(255, 10, 20, 30) }))

    private val sceneJson = """{"id": "Lake", "name": "Lake", "description": "A boat near the bottom.", "size": [40, 80], "cell": 20, "render": "pixels",
        "dimensions": [{"name": "time", "values": ["day", "night"]}],
        "layers": [
          {"name": "sky", "images": [{"file": "sky-day.png", "when": {"time": "day"}}, {"file": "sky-night.png", "when": {"time": "night"}}]},
          {"name": "boat", "place": [10, 60, 6, 3], "frames": 2, "fps": 4, "images": [{"file": "boat.png"}]}
        ], "content_above": "sky"}"""

    private val lotJson = """{"id": "halloween", "cell": 20, "pieces": [
          {"name": "web", "kind": "corner", "images": [{"file": "web-tl.png", "at": "top_left"}, {"file": "web-tr.png", "at": "top_right"}]},
          {"name": "ghost", "kind": "free", "x": 0, "images": [{"file": "ghost.png"}]},
          {"name": "vine", "kind": "frieze", "images": [{"file": "vine.png", "at": "top"}]}
        ]}"""

    private fun sceneFiles() = mapOf(
        "lake/scene.json" to sceneJson.toByteArray(),
        "lake/sky-day.png" to png(40, 80), "lake/sky-day.dark.png" to png(40, 80),
        "lake/sky-night.png" to png(40, 80), "lake/boat.png" to png(12, 3), "lake/notes.txt" to "x".toByteArray()
    )

    private fun lotFiles() = mapOf("lot.json" to lotJson.toByteArray(), "web-tl.png" to png(8, 8), "web-tr.png" to png(8, 8), "ghost.png" to png(10, 12), "vine.png" to png(6, 4))

    @Test
    fun aScene_isReadWithItsDimensionsAndLayers_andKeepsOnlyWhatItNames() {
        val library = BackgroundLibrary(folder.newFolder("bg"))
        val imported = library.import(sceneFiles(), replace = false) { it }
        val scene = imported.scene!!
        assertEquals("lake", scene.id)
        assertEquals(Render.PIXELS, scene.render)
        assertEquals("day", scene.dimensions.single().start)
        assertEquals("A boat near the bottom.", scene.description)
        assertEquals(Rect(10, 60, 6, 3), scene.layers[1].place)
        assertEquals("sky", scene.contentAbove)
        assertNotNull(library.sceneFile("lake", "sky-day.dark.png"))
        assertNull(library.sceneFile("lake", "notes.txt"))
        assertEquals(listOf("lake"), library.scenes { it }.map { it.id })
    }

    @Test
    fun anImageOfAnotherSize_isRefused_andNothingIsWritten() {
        val library = BackgroundLibrary(folder.newFolder("bg"))
        val wrong = sceneFiles() + ("lake/boat.png" to png(6, 3))
        val refused = assertThrows(BackgroundRefused::class.java) { library.import(wrong, replace = false) { it } }
        assertEquals("background_error_image_size", refused.message)
        val darkWrong = sceneFiles() + ("lake/sky-day.dark.png" to png(40, 40))
        assertThrows(BackgroundRefused::class.java) { library.import(darkWrong, replace = false) { it } }
        assertTrue(library.scenes { it }.isEmpty())
    }

    @Test
    fun aValueOrADimensionNotDeclared_isRefused() {
        val unknown = sceneJson.replace("\"when\": {\"time\": \"night\"}", "\"when\": {\"time\": \"dusk\"}")
        assertThrows(BackgroundRefused::class.java) { BackgroundSpecs.scene(unknown) { it } }
        val noDimension = sceneJson.replace("\"when\": {\"time\": \"night\"}", "\"when\": {\"season\": \"winter\"}")
        assertThrows(BackgroundRefused::class.java) { BackgroundSpecs.scene(noDimension) { it } }
    }

    @Test
    fun aLot_givesItsPiecesByKind_aFriezeItsMiddle_aFreePieceItsPlace() {
        val library = BackgroundLibrary(folder.newFolder("bg"))
        val lot = library.import(lotFiles(), replace = false) { it }.lot!!
        assertEquals(listOf(Spot.TOP_LEFT, Spot.TOP_RIGHT), lot.pieces[0].spots)
        assertEquals(0.0, lot.pieces[1].x, 0.0)
        assertNull(lot.description)
        assertEquals(50.0, lot.pieces[1].y, 0.0)
        assertEquals(FriezePart.MIDDLE, lot.pieces[2].images.single().part)
        val cornerWithoutAt = lotJson.replace(", \"at\": \"top_right\"", "")
        assertThrows(BackgroundRefused::class.java) { BackgroundSpecs.lot(cornerWithoutAt) { it } }
    }

    @Test
    fun anIdTaken_isRefused_unlessReplaced() {
        val library = BackgroundLibrary(folder.newFolder("bg"))
        library.import(sceneFiles(), replace = false) { it }
        assertThrows(BackgroundLibrary.Exists::class.java) { library.import(sceneFiles(), replace = false) { it } }
        library.import(sceneFiles(), replace = true) { it }
        assertEquals(1, library.scenes { it }.size)
    }
}
