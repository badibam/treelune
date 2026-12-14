package app.treelune.core.themes

import app.treelune.themes.blueprint.BlueprintPalettes
import app.treelune.themes.cosy.CosyPalettes
import app.treelune.themes.metro.MetroPalettes
import app.treelune.themes.paper.PaperPalettes
import app.treelune.themes.retro.RetroPalettes
import app.treelune.themes.swiss.SwissPalettes
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Covers the named colours as each theme derives them (NamedTones): any two of a theme stand
 * apart, and a yellow is light enough to be one, where a lightness common to all made it a brown.
 */
class NamedTonesTest {

    /** Each theme's named colours in a mode, as its icons, marks and drawings show them. */
    private fun tones(mode: PaletteMode): Map<String, (TagColor) -> Lch> = mapOf(
        "retro" to RetroPalettes.colors(mode, 0)::drawing,
        "retro tags" to RetroPalettes.colors(mode, 0)::tag,
        "cosy" to CosyPalettes.colors(mode, 0)::tag,
        "swiss" to SwissPalettes.colors(mode, 0)::tag,
        "metro" to MetroPalettes.colors(mode, 0)::line,
        "paper" to PaperPalettes.colors(mode, 0)::colour,
        "blueprint" to BlueprintPalettes.colors(mode, 0)::crayon,
    )

    /** How far apart two colours look, in OKLab. */
    private fun apart(a: Lch, b: Lch): Float {
        fun ab(c: Lch) = (c.h * Math.PI / 180).let { c.c * cos(it).toFloat() to c.c * sin(it).toFloat() }
        val (a1, b1) = ab(a)
        val (a2, b2) = ab(b)
        return sqrt((a.l - b.l) * (a.l - b.l) + hypot(a1 - a2, b1 - b2).let { it * it })
    }

    @Test
    fun `any two names of a theme stand apart`() {
        for (mode in PaletteMode.entries) for ((theme, tone) in tones(mode)) {
            for (a in TagColor.entries) for (b in TagColor.entries) if (a < b) {
                val distance = apart(tone(a), tone(b))
                assertTrue("$theme $mode: $a and $b, $distance", distance >= APART)
            }
        }
    }

    @Test
    fun `a yellow is lighter than the colours around it, never a brown`() {
        for (mode in PaletteMode.entries) for ((theme, tone) in tones(mode)) {
            val yellow = tone(TagColor.YELLOW)
            assertTrue("$theme $mode", yellow.l > tone(TagColor.ORANGE).l && yellow.l > tone(TagColor.GREEN).l && yellow.l > tone(TagColor.BROWN).l + 0.05f)
        }
    }

    companion object {
        /** The least two names may differ by. */
        private const val APART = 0.03f

        /**
         * The contrast a named colour keeps with its ground, or the word written on it with it. Under
         * the 3 asked of a graphic, by choice: at 3 on a light page, a yellow is a brown.
         */
        const val SEEN = 1.2f
    }
}
