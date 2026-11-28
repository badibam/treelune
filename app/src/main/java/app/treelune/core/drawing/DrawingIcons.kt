package app.treelune.core.drawing

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.icons.IconImage
import app.treelune.core.icons.Icons
import app.treelune.core.themes.CurrentTheme
import kotlin.math.roundToInt

/**
 * The icons of drawings (DrawShape.Icon) as the current theme shows them: each name's raster in
 * the theme (ThemeContract.iconRaster), tinted and drawn on a theme's Canvas. A name that
 * designates no icon draws nothing, the drawing having been made from names the app checked.
 */
class DrawingIcons(private val context: Context) {

    private val images = HashMap<String, IconImage?>()

    /**
     * [icon] in [argb], [side] pixels square around its center: its own size, or the one a theme
     * rounds it to (a pixel theme draws its icons at a whole number of screen pixels per pixel).
     */
    fun draw(scope: DrawScope, icon: DrawShape.Icon, argb: Int, side: Float = icon.size) {
        val image = images.getOrPut(icon.name) { Icons.image(context, icon.name) } ?: return
        val left = (icon.center.x - side / 2).roundToInt()
        val top = (icon.center.y - side / 2).roundToInt()
        val whole = side.roundToInt().coerceAtLeast(1)
        val raster = CurrentTheme.current.iconRaster(image, whole)
        scope.drawImage(raster, dstOffset = IntOffset(left, top), dstSize = IntSize(whole, whole),
            colorFilter = ColorFilter.tint(Color(argb)), filterQuality = FilterQuality.None)
    }
}

/** The icons of drawings for the current theme, kept while it stays the same. */
@Composable
fun rememberDrawingIcons(): DrawingIcons {
    val context = LocalContext.current
    val theme = CurrentTheme.themeId
    return remember(context, theme) { DrawingIcons(context) }
}
