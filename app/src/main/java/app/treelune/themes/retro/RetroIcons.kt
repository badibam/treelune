package app.treelune.themes.retro

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import app.treelune.core.icons.IconImage
import app.treelune.core.icons.IconRaster
import app.treelune.core.icons.IconRenders

/**
 * Any icon in the register's solid pixels (docs/themes/retro.md), whatever pack it comes from:
 * drawn [SUPER] times larger in its box of [RetroGrid.ICON] pixels, then each pixel inked when
 * the icon covers at least [THRESHOLD] of it. Pixelized at the first showing, kept by the core
 * (IconRenders).
 */
internal object RetroIcons {

    /** How many times larger the icon is drawn before each pixel's coverage is measured. */
    private const val SUPER = 8

    /** The coverage over which a pixel is inked: 0.45 kept at the trial of 2026-09-29, 0.30 clogging shapes. */
    private const val THRESHOLD = 0.45f

    /** [icon]'s pixels, [RetroGrid.ICON] square, inked white and opaque on transparent. */
    fun pixels(icon: IconImage): Bitmap = IconRenders.of("retro", icon, RetroGrid.ICON) { pixelized(icon) }

    private fun pixelized(icon: IconImage): Bitmap {
        val box = RetroGrid.ICON
        val side = box * SUPER
        val large = IconRaster.mask(icon, side)
        val alphas = IntArray(side * side).also { large.getPixels(it, 0, side, 0, 0, side, side) }
        val inked = IntArray(box * box) { cell ->
            val x = cell % box
            val y = cell / box
            var sum = 0
            for (dy in 0 until SUPER) for (dx in 0 until SUPER) sum += alphas[(y * SUPER + dy) * side + x * SUPER + dx] ushr 24
            if (sum / (SUPER * SUPER * 255f) >= THRESHOLD) android.graphics.Color.WHITE else android.graphics.Color.TRANSPARENT
        }
        return Bitmap.createBitmap(inked, box, box, Bitmap.Config.ARGB_8888)
    }

    /** [icon]'s pixels [sizePx] square, each covering whole screen pixels when [sizePx] is a multiple of the box. */
    fun raster(icon: IconImage, sizePx: Int): ImageBitmap =
        IconRenders.of("retro_raster", icon, sizePx) { Bitmap.createScaledBitmap(pixels(icon), sizePx, sizePx, false).asImageBitmap() }

    /** [icon]'s pixels as a painter, scaled without smoothing. */
    @Composable
    fun painter(icon: IconImage): Painter = remember(icon) { BitmapPainter(pixels(icon).asImageBitmap(), filterQuality = FilterQuality.None) }
}
