package app.treelune.themes.retro

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import app.treelune.R
import app.treelune.core.themes.CurrentTheme
import kotlin.math.roundToInt

/**
 * The retro theme's grid: one drawing pixel of the font, blown up by a whole number of screen
 * pixels. That is the register's one hard rule (pixel-ui): a fractional factor makes pixels of
 * unequal widths.
 *
 * Everything the theme lays out is counted in drawing pixels and in cells, the cell being the
 * font's box across (eleven pixels): frames and panels fall on whole cells. The vertical of a line
 * of text is free, as long as it is whole pixels. The spaces between pieces and the margins keep
 * the length they have at the first size step ([steady]): the size steps enlarge what is read and
 * touched, not the air around it.
 */
@Immutable
class RetroGrid(
    /** Screen pixels per drawing pixel: a whole number. */
    val scale: Int,
    private val density: Density,
    /** The scale at the first size step, which the spaces keep the length of. */
    private val base: Int = scale,
) {
    /** [pixels] drawing pixels, as screen pixels. */
    fun px(pixels: Int): Int = pixels * scale

    /** [pixels] drawing pixels, as the length Compose lays out with. */
    fun dp(pixels: Int): Dp = with(density) { (pixels * scale).toDp() }

    /** [count] cells. */
    fun cells(count: Int): Dp = dp(count * CELL)

    /**
     * [count] cells as long as at the first size step, in the whole drawing pixels nearest at
     * this one: a space, which the size steps leave as it is. One pixel at least.
     */
    fun steady(count: Int): Dp = dp((count * CELL * base / scale.toFloat()).roundToInt().coerceAtLeast(1))

    /**
     * The page's margin on each side of a screen [screenWidthPx] wide, in screen pixels: what is
     * left of it once the page is cut in whole cells, two drawing pixels at least.
     */
    fun edgePx(screenWidthPx: Int): Int {
        val columns = ((screenWidthPx - 2 * px(EDGE_MIN)) / cellPx).coerceAtLeast(0)
        return (screenWidthPx - columns * cellPx) / 2
    }

    /** The cell, in screen pixels. */
    val cellPx: Int get() = px(CELL)

    /** The whole number of cells nearest [points] dp: a size the finger asks for, on the cells. */
    private fun cellsNear(points: Float): Int = (points * density.density / cellPx).roundToInt()

    /**
     * The rows of anything a finger takes — a field, a button, a choice, a row of a list — and
     * the side of an icon button: the cells nearest 48 dp, the target Android asks for.
     */
    val touch: Int get() = cellsNear(TOUCH_DP).coerceAtLeast(3)

    /** The side of the button floating over a screen: the cells nearest 56 dp. */
    val floating: Int get() = cellsNear(FLOATING_DP).coerceAtLeast(touch)

    /** Ordinary text: the regular weight, the ink of the surface it is on. */
    val text: TextStyle = style(FontWeight.Normal)

    /** The thin weight: the register's secondary ink, a one-pixel stroke against the regular's two. */
    val thin: TextStyle = style(FontWeight.Thin)

    private fun style(weight: FontWeight) = TextStyle(
        fontFamily = Cartouche,
        fontWeight = weight,
        // Through toSp, which divides by the font scale as well as the density: the system's
        // text size is ignored, since at 1.3 a drawing pixel would land on 3.9 screen pixels.
        // The app enlarges by whole steps of the scale instead (CurrentTheme.sizeStep).
        fontSize = with(density) { px(EM).toSp() },
        lineHeight = with(density) { px(LINE).toSp() },
        // The row of air under a line goes at its bottom and is dropped after the last one: a
        // single line measures the font's fourteen rows, so a button holds in two frame rows
        // (four of border, fourteen of box, four of border).
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Top, LineHeightStyle.Trim.LastLineBottom),
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )

    companion object {
        /** The cell: the font's box across, eleven drawing pixels, and a frame piece's height. */
        const val CELL = 11

        /** A line of text's pitch: the font's fourteen rows and one of air (cartouche-font). */
        const val LINE = 15

        /** From the top of a line's box to its baseline: accents and capitals, twelve rows. */
        const val ASCENT = 12

        /** The em: 1024 units at 64 per drawing pixel. */
        const val EM = 16

        /** A frame's border, in drawing pixels: the font's pieces are cut to it. */
        const val BORDER = 4

        /** Between two rows of the tile grid, in drawing pixels (RetroTheme.gridRowGapPx). */
        const val ROW_GAP = 10

        /** The least a page leaves on each side of the screen, in drawing pixels. */
        const val EDGE_MIN = 2

        /** An icon's box, the register's second size: two cells. */
        const val ICON = 22

        /**
         * The screen pixels per pixel of a small icon's drawing, beside a tile's icon drawn at
         * [zoneUnit] on a grid of [scale]. A readout takes the text's pixel, one under the tile's
         * icon at least; a piece two thirds of the tile's icon, never under a readout. On a unit
         * of 1 nothing is smaller: they all stay at 1.
         */
        fun smallIconUnit(kind: app.treelune.core.themes.SmallIcon, zoneUnit: Int, scale: Int): Int {
            val readout = minOf(scale, zoneUnit - 1).coerceAtLeast(1)
            return when (kind) {
                app.treelune.core.themes.SmallIcon.READOUT -> readout
                app.treelune.core.themes.SmallIcon.PIECE -> maxOf((zoneUnit * 2f / 3).roundToInt(), readout).coerceAtMost(zoneUnit)
            }
        }

        /** A finger's target, in dp. */
        const val TOUCH_DP = 48f

        /** A floating button's side, in dp. */
        const val FLOATING_DP = 56f
    }
}

/**
 * The grid of this screen: one less than the density rounded, which puts a capital near 8.5 dp
 * (30 screen pixels at a density of 3.5), moved up by the size steps the user chose. At least
 * one pixel per drawing pixel.
 */
@Composable
fun retroGrid(): RetroGrid {
    val density = LocalDensity.current
    val step = CurrentTheme.sizeStep
    return remember(density, step) {
        val base = (density.density.roundToInt() - 1).coerceAtLeast(1)
        RetroGrid((base + step).coerceAtLeast(1), density, base)
    }
}

/** The grid one screen pixel up from [retroGrid]'s, for the one text a size above the rest. */
@Composable
fun retroGridUp(): RetroGrid {
    val density = LocalDensity.current
    val grid = retroGrid()
    return remember(density, grid.scale) { RetroGrid(grid.scale + 1, density) }
}

/**
 * Cartouche's two weights and the Regular's italic, its pixels slanted on the grid, embedded
 * (res/font, checked against the font's project).
 */
val Cartouche = FontFamily(
    Font(R.font.cartouche_thin, FontWeight.Thin),
    Font(R.font.cartouche_regular, FontWeight.Normal),
    Font(R.font.cartouche_italic, FontWeight.Normal, FontStyle.Italic),
)

/**
 * Where something is drawn: on the screen's ground, or inside a frame, whose panel has its own
 * ground and inks. A frame provides [PANEL] to its content; outside any frame one is on the screen.
 */
enum class RetroSurface { SCREEN, PANEL }

val LocalRetroSurface = compositionLocalOf { RetroSurface.SCREEN }

/** The current palette's colours. */
val retroColors: RetroColors
    @Composable @ReadOnlyComposable get() = RetroPalettes.colors(CurrentTheme.paletteMode, CurrentTheme.hueShift)

/** The colours of the surface one is drawing on. */
val retroSurface: Surface
    @Composable @ReadOnlyComposable get() = retroColors.let {
        if (LocalRetroSurface.current == RetroSurface.PANEL) it.panel else it.screen
    }

