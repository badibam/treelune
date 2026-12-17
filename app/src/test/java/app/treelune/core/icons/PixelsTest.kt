package app.treelune.core.icons

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers what an icon in its own colours promises of its pixels (docs/ICON_PACK.md): the tinted
 * part's middle grey is the colour itself, its shades and its opacity are the author's, a drawing
 * in pixels stays whole at every size, a smooth picture on the retro's grid keeps its colours
 * unmixed with what is transparent, and the e-reader's dots are black and white alone.
 */
class PixelsTest {

    private val red = 0xFFC94A4A.toInt()
    private fun grey(v: Int, a: Int = 255) = Pixels.argbOf(a, v, v, v)
    private fun one(c: Int) = Pixels(1, 1, intArrayOf(c))
    private fun near(expected: Int, actual: Int, by: Int = 2) = (0..24 step 8).forEach { s ->
        assertTrue("%08x is not near %08x".format(actual, expected), kotlin.math.abs((expected ushr s and 255) - (actual ushr s and 255)) <= by)
    }

    @Test
    fun theMiddleGrey_isTheColour_aLighterOneGoesToWhite_aDarkerOneToBlack() {
        val blue = one(0xFF0000FF.toInt())
        near(red, blue.tinted(one(grey(128)), red)[0, 0])
        assertEquals(0xFFFFFFFF.toInt(), blue.tinted(one(grey(255)), red)[0, 0])
        assertEquals(0xFF000000.toInt(), blue.tinted(one(grey(0)), red)[0, 0])
        val lit = Pixels.luminance(blue.tinted(one(grey(190)), red)[0, 0])
        val shaded = Pixels.luminance(blue.tinted(one(grey(70)), red)[0, 0])
        assertTrue(shaded < Pixels.luminance(red) && Pixels.luminance(red) < lit)
    }

    @Test
    fun thePartsOpacity_isHowMuchItCovers() {
        val base = one(0xFF0000FF.toInt())
        assertEquals(base[0, 0], base.tinted(one(grey(128, 0)), red)[0, 0])
        near(0xFF652588.toInt() or 0, base.tinted(one(grey(128, 128)), red)[0, 0], 30)
        // Where the picture is empty, the part alone shows
        near(red, one(0).tinted(one(grey(128)), red)[0, 0])
        assertEquals(0, one(0).tinted(one(0), red)[0, 0])
    }

    @Test
    fun aDrawingInPixels_isLaidWhole_atTheLargestMultipleThatHolds() {
        val drawing = Pixels(3, 3, IntArray(9) { if (it % 2 == 0) red else 0 })
        val laid = drawing.laid(true, 11)
        assertEquals(11, laid.side)
        // Three screen pixels to each of its own, a margin of one around
        assertEquals(0, laid[0, 0])
        for (y in 1..9) for (x in 1..9) assertEquals(drawing[(x - 1) / 3, (y - 1) / 3], laid[x, y])
    }

    @Test
    fun anEnlargedDrawing_isFoundAndBroughtBack() {
        val drawing = Pixels(8, 8, IntArray(64) { if ((it * 7) % 3 == 0) red else grey(it) })
        val file = drawing.enlarged(5)
        assertTrue(file.madeOf(5))
        assertFalse(file.madeOf(4))
        assertArrayEquals(drawing.argb, file.oneOf(5).argb)
    }

    @Test
    fun aPictureResized_keepsItsProportions_andTakesNoColourFromWhatIsTransparent() {
        // Red beside transparent green: the edge fades, it never turns green
        val picture = Pixels(40, 20, IntArray(800) { if (it % 40 < 20) red else 0x0000FF00 })
        val small = picture.resized(10)
        assertEquals(10 to 5, small.width to small.height)
        small.argb.filter { it ushr 24 > 0 }.forEach { near(red or (0xFF shl 24), it or (0xFF shl 24)) }
        assertEquals(60, picture.resized(60).side)
    }

    @Test
    fun onTheGrid_aPixelIsTheMeanOfWhatItCovers_emptyUnderTheThreshold() {
        val picture = Pixels(4, 4, IntArray(16) { i -> when { i % 4 < 2 -> red; i == 2 -> red; else -> 0 } })
        val grid = picture.toGrid(2, 0.45f)
        assertEquals(red, grid[0, 0])
        assertEquals("a quarter covered", 0, grid[1, 0])
    }

    @Test
    fun dots_areBlackOrWhite_asManyWhiteAsItIsLight() {
        fun whites(v: Int) = Pixels(16, 16, IntArray(256) { grey(v) }).dotted().argb.also { all -> assertTrue(all.all { it == -1 || it == 0xFF000000.toInt() }) }.count { it == -1 }
        assertEquals(0, whites(0))
        assertEquals(256, whites(255))
        assertTrue(whites(90) < whites(128) && whites(128) < whites(170))
        assertEquals(0, one(grey(200, 60)).dotted()[0, 0])
    }

    @Test
    fun theSilhouette_fadesWhatIsDark_theShapeDoesNot() {
        assertEquals(255, one(grey(255)).silhouette()[0, 0] ushr 24)
        assertEquals(64, one(grey(0)).silhouette()[0, 0] ushr 24)
        assertEquals(-1, one(grey(0)).shape()[0, 0])
        assertEquals(0x80FFFFFF.toInt(), one(grey(0, 128)).shape()[0, 0])
    }

    @Test
    fun aContour_goesAroundTheWholeShape_cornersIncluded_pastItsOwnEdges() {
        val dot = Pixels(2, 1, intArrayOf(Pixels.argbOf(255, 10, 20, 30), 0))
        val ring = dot.contour(2)
        assertEquals(6 to 5, ring.width to ring.height)
        val rows = (0 until ring.height).map { y -> (0 until ring.width).joinToString("") { x -> if (ring.argb[y * ring.width + x] ushr 24 == 255) "#" else "." } }
        assertEquals(List(5) { "#####." }, rows)
    }
}
