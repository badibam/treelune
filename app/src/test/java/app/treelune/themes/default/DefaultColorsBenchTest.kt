package app.treelune.themes.default

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import app.treelune.core.themes.PaletteMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The default theme's bench page (bench/colors.html) draws the theme's colours, written out in its
 * script: they are the theme's own. A colour changed in DefaultTheme and not there would show on
 * the bench a look the app no longer has.
 */
class DefaultColorsBenchTest {

    private val page = File("src/main/java/app/treelune/themes/default/bench/colors.html").readText()

    /** The roles the page's LIGHT or DARK object names, with their "#rrggbb". */
    private fun pageColors(name: String): Map<String, String> {
        val body = Regex("""const $name = \{(.*?)\};""", RegexOption.DOT_MATCHES_ALL).find(page)?.groupValues?.get(1)
            ?: error("no $name in colors.html")
        return Regex("""(\w+): "(#[0-9A-Fa-f]{6})"""").findAll(body).associate { it.groupValues[1] to it.groupValues[2].uppercase() }
    }

    private fun hex(scheme: ColorScheme, role: String): String {
        // A Color getter's name is mangled ("getPrimary-0d7_KjU"): the role, then a dash
        val name = "get${role.replaceFirstChar { c -> c.uppercase() }}"
        val getter = ColorScheme::class.java.methods.first { (it.name == name || it.name.startsWith("$name-")) && it.parameterCount == 0 }
        val packed = (getter.invoke(scheme) as Long).toULong()
        return "#%06X".format(androidx.compose.ui.graphics.Color(packed).toArgb() and 0xFFFFFF)
    }

    @Test
    fun `the page's colours are the theme's`() {
        for ((name, mode) in listOf("LIGHT" to PaletteMode.LIGHT, "DARK" to PaletteMode.DARK)) {
            val scheme = DefaultTheme.getColorScheme(mode, 0)
            for ((role, colour) in pageColors(name)) assertEquals("$name $role", hex(scheme, role), colour)
        }
    }

    @Test
    fun `the page's item icons are the theme's`() {
        fun hex(c: androidx.compose.ui.graphics.Color) = "#%06X".format(c.toArgb() and 0xFFFFFF)
        for ((name, mode) in listOf("LIGHT" to PaletteMode.LIGHT, "DARK" to PaletteMode.DARK)) {
            val body = Regex("""$name: \{(.*?)\}""", RegexOption.DOT_MATCHES_ALL).find(page.substringAfter("const ITEM_ICONS"))?.groupValues?.get(1)
                ?: error("no ITEM_ICONS.$name in colors.html")
            val shown = Regex("""(\w+): \["(#\w{6})", "(#\w{6})"\]""").findAll(body)
                .associate { it.groupValues[1] to listOf(it.groupValues[2].uppercase(), it.groupValues[3].uppercase()) }
            assertEquals(app.treelune.core.themes.IconColor.NAMES, shown.keys.toList())
            for ((colour, pair) in shown) {
                val tag = app.treelune.core.themes.TagColor.valueOf(colour)
                val pale = hex(DefaultTheme.getTagColor(tag, mode))
                val deep = hex(DefaultTheme.itemIconDeepTone(tag, mode))
                // A pale badge and a deep ink in the light palette, the other way round in the dark one
                assertEquals("$name $colour", if (mode == PaletteMode.DARK) listOf(deep, pale) else listOf(pale, deep), pair)
            }
        }
    }

    /** A gauge's fill (DefaultTheme.Gauge): every named colour has one, grey included, held to 3 on the surface. */
    @Test
    fun `a gauge has a tone in every colour`() {
        for (mode in listOf(PaletteMode.LIGHT, PaletteMode.DARK)) {
            val surface = DefaultTheme.getColorScheme(mode, 0).surface.luminance()
            app.treelune.core.themes.TagColor.entries.forEach { tag ->
                val tone = (if (mode == PaletteMode.DARK) DefaultTheme.getTagColor(tag, mode) else DefaultTheme.itemIconDeepTone(tag, mode)).luminance()
                val ratio = (maxOf(tone, surface) + 0.05f) / (minOf(tone, surface) + 0.05f)
                assertTrue("$mode $tag: $ratio", ratio >= 3f)
            }
        }
    }

    @Test
    fun `the page's chart series are the drawing's`() {
        val series = Regex("""const SERIES = \{ LIGHT: \["(#\w{6})", "(#\w{6})"\], DARK: \["(#\w{6})", "(#\w{6})"\] \};""").find(page)
            ?.groupValues?.drop(1) ?: error("no SERIES in colors.html")
        fun hex(c: androidx.compose.ui.graphics.Color) = "#%06X".format(c.toArgb() and 0xFFFFFF)
        val tags = listOf(app.treelune.core.themes.TagColor.BLUE, app.treelune.core.themes.TagColor.ORANGE)
        val expected = listOf(false, true).flatMap { dark -> tags.map { hex(DefaultDrawing.color(it, dark)) } }
        assertEquals(expected, series.map { it.uppercase() })
    }
}
