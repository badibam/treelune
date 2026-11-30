package app.treelune.themes.retro

import app.treelune.core.icons.IconImage
import app.treelune.core.icons.IconShape
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Covers the retro's pixelization at run time (RetroIcons), with Android's own drawing: any
 * icon laid in the box of 22, a pixel inked when the icon covers at least 45 % of it.
 *
 * Native graphics give this test a sandbox of its own, and a native library loads in one class
 * loader only: it starts Android's plain Application, the app's opening the database, whose SQLite
 * the other tests' sandbox already holds.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class)
class RetroIconsTest {

    private fun icon(name: String, svg: String) = IconImage(name, IconShape.parse(svg) { it })

    private fun inked(icon: IconImage): List<String> {
        val pixels = RetroIcons.pixels(icon)
        return (0 until RetroGrid.ICON).map { y -> (0 until RetroGrid.ICON).joinToString("") { x -> if (pixels.getPixel(x, y) ushr 24 > 0) "#" else "." } }
    }

    @Test
    fun theLeftHalfFilled_inksTheLeftHalfOfTheBox() {
        val rows = inked(icon("test/half", """<svg viewBox="0 0 24 24"><rect width="12" height="24"/></svg>"""))
        rows.forEach { assertEquals("#".repeat(11) + ".".repeat(11), it) }
    }

    @Test
    fun aBarCoveringUnderTheThreshold_inksNothing_overIt_inksItsRow() {
        // 24 units over 22 pixels: a bar of 0.4 pixel covers 40 % of its row, one of 0.5 pixel half of it
        val thin = inked(icon("test/thin", """<svg viewBox="0 0 22 22"><rect y="10" width="22" height="0.4"/></svg>"""))
        assertEquals(".".repeat(22), thin[10])
        val half = inked(icon("test/half-row", """<svg viewBox="0 0 22 22"><rect y="10" width="22" height="0.5"/></svg>"""))
        assertEquals("#".repeat(22), half[10])
    }
}
