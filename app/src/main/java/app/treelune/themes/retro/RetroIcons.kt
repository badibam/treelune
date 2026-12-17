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
import app.treelune.core.icons.Pixels
import app.treelune.core.icons.bitmap

/**
 * Any icon in the register's solid pixels (docs/themes/retro.md), whatever pack it comes from, but
 * a pack laid as drawn (a pixel pack's own pixels centred in the box when they fit):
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
        // A pixel icon that fits keeps its own pixels, at the register's unit, centred in the box
        icon.pixel?.takeIf { it <= box }?.let { grid ->
            val own = IconRaster.mask(icon, grid)
            return Bitmap.createBitmap(box, box, Bitmap.Config.ARGB_8888).also { out ->
                android.graphics.Canvas(out).drawBitmap(own, ((box - grid) / 2).toFloat(), ((box - grid) / 2).toFloat(), null)
            }
        }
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

    /**
     * The pixel of contour around [icon]'s pixels, on the same grid: every pixel that touches one
     * of the icon, by a side or a corner, inked; the icon's own left out. Kept by the core as the
     * icon is, drawn under it in the surface's colour where the icon stands over a background.
     */
    fun contour(icon: IconImage): Bitmap = IconRenders.of("retro_contour", icon, RetroGrid.ICON) {
        val box = RetroGrid.ICON
        val own = IntArray(box * box).also { pixels(icon).getPixels(it, 0, box, 0, 0, box, box) }
        fun inked(x: Int, y: Int) = x in 0 until box && y in 0 until box && (own[y * box + x] ushr 24) > 0
        val ring = IntArray(box * box) { cell ->
            val x = cell % box
            val y = cell / box
            if (inked(x, y)) android.graphics.Color.TRANSPARENT
            else if ((-1..1).any { dy -> (-1..1).any { dx -> inked(x + dx, y + dy) } }) android.graphics.Color.WHITE else android.graphics.Color.TRANSPARENT
        }
        Bitmap.createBitmap(ring, box, box, Bitmap.Config.ARGB_8888)
    }

    /** [icon]'s pixels [sizePx] square, each covering whole screen pixels when [sizePx] is a multiple of the box. */
    fun raster(icon: IconImage, sizePx: Int): ImageBitmap =
        IconRenders.of("retro_raster", icon, sizePx) {
            // A picture's plain shape: faded where it is dark, the threshold would pierce it
            icon.picture?.let { picture -> return@of (picture.silhouette(plain = true)?.let { picture(icon, it, sizePx) } ?: Pixels(sizePx, sizePx, IntArray(sizePx * sizePx))).bitmap().asImageBitmap() }
            if (!icon.restyle && icon.pixel == null) IconRaster.mask(icon, sizePx).asImageBitmap()
            else Bitmap.createScaledBitmap(pixels(icon), sizePx, sizePx, false).asImageBitmap()
        }

    /**
     * [picture], the one of [icon], an icon in its own colours, [sizePx] square: on the box's
     * pixels, its colours kept, when its pack is redrawn, one drawn in fewer pixels than the box
     * keeping them; as it is drawn otherwise, a drawing in pixels on its own grid (Pixels.laid).
     */
    fun picture(icon: IconImage, picture: Pixels, sizePx: Int): Pixels {
        val inPixels = checkNotNull(icon.picture).inPixels
        if (!icon.restyle) return picture.laid(inPixels, sizePx)
        val box = RetroGrid.ICON
        val grid = if (inPixels && picture.side <= box) picture.squared(box) else picture.toGrid(box, THRESHOLD)
        return grid.laid(true, sizePx)
    }

    /**
     * The contour of [icon], an icon in its own colours laid at [sizePx] in [mode]: one pixel of its
     * own drawing thick, of the box's for a smooth one, in the surface's colour once tinted; null
     * when its file does not read. Larger than the icon by that pixel on every side.
     */
    fun contour(icon: IconImage, mode: app.treelune.core.themes.PaletteMode, sizePx: Int): ImageBitmap? = IconRenders.find("retro_picture_contour|$mode", icon.name, sizePx) {
        val own = checkNotNull(icon.picture)
        own.of(mode, null)?.let { picture ->
            val unit = if (!icon.restyle && own.inPixels && picture.side <= sizePx) sizePx / picture.side else sizePx / RetroGrid.ICON
            picture(icon, picture, sizePx).contour(unit.coerceAtLeast(1)).bitmap().asImageBitmap()
        }
    }

    /**
     * [icon]'s pixels as a painter, scaled without smoothing; an icon of a pack every theme lays
     * as drawn (IconImage.restyle), and not of pixels, as it is drawn.
     */
    @Composable
    fun painter(icon: IconImage): Painter =
        if (icon.picture != null || (!icon.restyle && icon.pixel == null)) app.treelune.core.icons.Icons.painter(icon)
        else remember(icon) { BitmapPainter(pixels(icon).asImageBitmap(), filterQuality = FilterQuality.None) }
}
