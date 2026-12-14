package app.treelune.themes

import app.treelune.core.icons.IconImage
import app.treelune.core.icons.IconPicture
import app.treelune.core.icons.Pixels
import app.treelune.core.themes.PaletteMode
import app.treelune.core.themes.TagColor
import app.treelune.themes.eink.EinkTheme
import app.treelune.themes.retro.RetroGrid
import app.treelune.themes.retro.RetroIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers what the themes of one grid or of no colour make of an icon in its own colours: the retro
 * brings it to its pixels when its pack is redrawn and leaves it on its own when it is laid as
 * drawn, however fine; the e-reader shows it in black and white whatever its pack says.
 */
class ThemePicturesTest {

    private val colours = intArrayOf(0xFFE5655A.toInt(), 0xFF2B1F4A.toInt(), 0xFF5FAE58.toInt())
    private fun picture(side: Int) = Pixels(side, side, IntArray(side * side) { colours[(it % side * 7 + it / side * 13) % 3] })
    private fun icon(restyle: Boolean, inPixels: Boolean) = IconImage("pack/hut", null, restyle, picture = IconPicture("pack/hut", emptyMap(), inPixels))

    @Test
    fun theRetro_leavesADrawingLaidAsDrawn_onItsOwnPixels_finerThanItsBox() {
        val drawing = picture(44)
        val laid = RetroIcons.picture(icon(restyle = false, inPixels = true), drawing, 132)
        assertTrue(drawing.enlarged(3).argb.contentEquals(laid.argb))
    }

    @Test
    fun theRetro_redraws_onItsBox_inTheColoursOfThePicture() {
        val laid = RetroIcons.picture(icon(restyle = true, inPixels = false), picture(88), 132)
        assertTrue("whole pixels of the box", laid.madeOf(132 / RetroGrid.ICON))
        assertTrue(laid.argb.all { it ushr 24 == 255 })
        // Smaller than the box, a drawing keeps its own pixels, in its middle
        val small = picture(16)
        val kept = RetroIcons.picture(icon(restyle = true, inPixels = true), small, RetroGrid.ICON)
        assertEquals(small[0, 0], kept[3, 3])
        assertEquals(0, kept[2, 2])
    }

    @Test
    fun theEReader_showsBlackAndWhiteAlone_itsColoursGreysInOrder() {
        listOf(true, false).forEach { restyle ->
            val laid = EinkTheme.pictureRaster(icon(restyle, inPixels = true), picture(44), 132)
            assertTrue(laid.argb.all { it == -1 || it == 0xFF000000.toInt() })
        }
        val red = EinkTheme.pictureTone(TagColor.RED, PaletteMode.LIGHT)
        val yellow = EinkTheme.pictureTone(TagColor.YELLOW, PaletteMode.LIGHT)
        assertTrue(red.red < yellow.red && red.red == red.green)
    }
}
