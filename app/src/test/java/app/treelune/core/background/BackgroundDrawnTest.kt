package app.treelune.core.background

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import app.treelune.core.background.ui.GroundImages
import app.treelune.core.background.ui.GroundPainter
import app.treelune.core.background.ui.GroundSurface
import app.treelune.core.icons.JavaPictureCodec
import app.treelune.core.icons.Pixels
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A background as it is drawn (docs/BACKGROUNDS.md): two images halfway from one to the other cover
 * as plainly as either, the tile never showing through; the middle grey of a tinted part is the
 * thing's colour exactly. Android's plain Application, as for every test drawing natively: the app's
 * opens the database, whose library another sandbox already holds (RetroIconsTest).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackgroundDrawnTest {

    private val context get() = RuntimeEnvironment.getApplication()

    private fun png(r: Int, g: Int, b: Int) = JavaPictureCodec.encode(Pixels(4, 4, IntArray(16) { Pixels.argbOf(255, r, g, b) }))

    /** The middle pixel of a tile whose scene follows the time by [weights], its background alone drawn on nothing. */
    private fun middle(weights: Map<String, Double>, tint: Int?): IntArray = runBlocking {
        Backgrounds.library(context).import(mapOf(
            "scene.json" to """{"id": "plain", "size": [4, 4], "cell": 4, "render": "pixels", "dimensions": [{"name": "time", "values": ["day", "night"]}],
                "layers": [{"name": "ground", "images": [{"file": "day.png", "when": {"time": "day"}}, {"file": "night.png", "when": {"time": "night"}}]}]}""".toByteArray(),
            "day.png" to png(200, 100, 0), "night.png" to png(0, 100, 200), "day.tint.png" to png(128, 128, 128)), replace = true) { it }
        Backgrounds.libraryChanged()
        val background = BackgroundJson.read(JSONObject("""{"scene": "plain", "tile": true, "page": false, "items": [{"layer": "ground"}, "content"], "pieces": []}"""))
        val loaded = Backgrounds.of(context, "zone:z", background, BackgroundState(mapOf("time" to Setting.Mix(weights)), emptyList(), 0L))
        val images = GroundImages.files(context, loaded, page = false, dark = false, tint = tint, sample = 1)
            .mapNotNull { (name, read) -> GroundImages.load(context, read.file, read.sample, read.tint)?.let { name to it } }.toMap()
        val painter = GroundPainter(loaded, images)
        val out = ImageBitmap(8, 8)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(out), Size(8f, 8f)) { painter.draw(this, GroundSurface.TILE, false, 0L, painter.values(0L), 8f) }
        out.asAndroidBitmap().getPixel(4, 4).let { intArrayOf(it ushr 24, it shr 16 and 255, it shr 8 and 255, it and 255) }
    }

    private fun near(expected: List<Int>, actual: IntArray) =
        expected.zip(actual.toList()).forEach { (e, a) -> assertTrue("$expected, not ${actual.toList()}", kotlin.math.abs(e - a) <= 2) }

    @Test
    fun halfwayFromOneImageToTheOther_theTileNeverShowsThrough() {
        near(listOf(255, 200, 100, 0), middle(mapOf("day" to 100.0), null))
        near(listOf(255, 100, 100, 100), middle(mapOf("day" to 50.0, "night" to 50.0), null))
    }

    @Test
    fun theMiddleGreyOfATintedPart_isTheColourItself() {
        near(listOf(255, 47, 158, 143), middle(mapOf("day" to 100.0), 0xFF2F9E8F.toInt()))
    }

    /** A surface of 32 pixels with one piece of [kind] at [at], chosen, outlined in red; its pixels. */
    private fun chosen(kind: String, at: String?): (Int, Int) -> Int = runBlocking {
        val image = if (kind == "frieze") """{"file": "a.png", "part": "middle", "at": "$at"}""" else """{"file": "a.png"}"""
        Backgrounds.library(context).import(mapOf(
            "lot.json" to """{"id": "lot-$kind", "cell": 32, "render": "pixels", "pieces": [{"name": "grass", "kind": "$kind", "images": [$image]}]}""".toByteArray(),
            "a.png" to png(0, 200, 0)), replace = true) { it }
        Backgrounds.libraryChanged()
        val place = at?.let { """, "at": "$it"""" }.orEmpty()
        val background = BackgroundJson.read(JSONObject("""{"tile": true, "page": false, "items": [{"piece": "p1"}, "content"],
            "pieces": [{"id": "p1", "name": "grass", "lot": "lot-$kind", "piece": "grass"$place}]}"""))
        val loaded = Backgrounds.of(context, "zone:z", background, BackgroundState(emptyMap(), emptyList(), 0L))
        val images = GroundImages.files(context, loaded, page = false, dark = false, tint = null, sample = 1)
            .mapNotNull { (name, read) -> GroundImages.load(context, read.file, read.sample, read.tint)?.let { name to it } }.toMap()
        val painter = GroundPainter(loaded, images)
        val out = ImageBitmap(32, 32)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(out), Size(32f, 32f)) {
            painter.draw(this, GroundSurface.TILE, false, 0L, painter.values(0L), 32f, highlight = "grass" to androidx.compose.ui.graphics.Color.Red)
        }
        val drawn = out.asAndroidBitmap()
        return@runBlocking { x: Int, y: Int -> drawn.getPixel(x, y) }
    }

    @Test
    fun aFriezeAndAnAmbianceChosen_areOutlinedAsTheOthers() {
        val red = 0xFFFF0000.toInt()
        // The grass, 4 pixels deep along the bottom: its outline at its top and at the tile's bottom, nothing above
        val frieze = chosen("frieze", "bottom")
        org.junit.Assert.assertEquals(red, frieze(16, 28))
        org.junit.Assert.assertEquals(red, frieze(16, 31))
        org.junit.Assert.assertEquals(0, frieze(16, 10))
        // The ambiance: the whole tile, its middle still the pattern
        val ambiance = chosen("ambiance", null)
        org.junit.Assert.assertEquals(red, ambiance(0, 16))
        org.junit.Assert.assertEquals(red, ambiance(16, 31))
        org.junit.Assert.assertEquals(0xFF00C800.toInt(), ambiance(16, 16))
    }
}
