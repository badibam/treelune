package app.treelune.core.icons

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * An icon of the vocabulary as every theme receives it: its stored [name] (Lucide's without a
 * prefix, a pack's `pack/name`) and its drawing ([shape]), from which each theme renders it its
 * own way (ThemeContract.Icon) when its pack is [restyle]d; otherwise laid as it is drawn, the
 * theme giving it its colour alone, a [pixel] icon at a whole multiple of its grid without
 * smoothing. What a render costs is kept by the core (IconRenders), never by a theme.
 */
class IconImage(val name: String, val shape: IconShape, val restyle: Boolean = true, val pixel: Int? = null) {

    /** The drawing as Compose draws a vector, in black, tinted when laid; built once. */
    val vector: ImageVector by lazy { vectorOf(name, shape) }

    /**
     * Each layer's path laid on a grid of [GRID] square, the box of the drawing mapped to it, its
     * stroke width scaled with it: what a theme that traces an icon its own way reads (IconStrokes).
     */
    val onGrid: List<Pair<IconShape.Layer, androidx.compose.ui.graphics.Path>> by lazy {
        val scale = GRID / shape.side
        val matrix = Matrix().apply { setTranslate(-shape.left, -shape.top); postScale(scale, scale) }
        shape.layers.map { layer ->
            val path = PathParser().parsePathString(layer.pathData).toPath()
            path.asAndroidPath().transform(matrix)
            layer.copy(stroke = layer.stroke?.times(scale)) to path
        }
    }

    override fun equals(other: Any?): Boolean = other is IconImage && other.name == name
    override fun hashCode(): Int = name.hashCode()

    companion object {
        /** The grid the themes that trace icons work on: Lucide's, 24 units square. */
        const val GRID = 24f

        private fun vectorOf(name: String, shape: IconShape): ImageVector {
            val builder = ImageVector.Builder(name, 24.dp, 24.dp, shape.side, shape.side)
            builder.addGroup(translationX = -shape.left, translationY = -shape.top)
            shape.layers.forEach { layer ->
                val ink = SolidColor(Color.Black)
                builder.addPath(
                    pathData = PathParser().parsePathString(layer.pathData).toNodes(),
                    pathFillType = if (layer.evenOdd) PathFillType.EvenOdd else PathFillType.NonZero,
                    fill = if (layer.filled) ink else null,
                    fillAlpha = layer.opacity,
                    stroke = if (layer.stroke != null) ink else null,
                    strokeAlpha = layer.opacity,
                    strokeLineWidth = layer.stroke ?: 0f,
                    strokeLineCap = when (layer.cap) { IconShape.Cap.ROUND -> StrokeCap.Round; IconShape.Cap.SQUARE -> StrokeCap.Square; IconShape.Cap.BUTT -> StrokeCap.Butt },
                    strokeLineJoin = when (layer.join) { IconShape.Join.ROUND -> StrokeJoin.Round; IconShape.Join.BEVEL -> StrokeJoin.Bevel; IconShape.Join.MITER -> StrokeJoin.Miter }
                )
            }
            builder.clearGroup()
            return builder.build()
        }
    }
}

/**
 * An icon drawn as a bitmap by Android's Canvas, antialiased: the ink white and opaque on
 * transparent, to be tinted as it is laid — the status bar's silhouette, a widget's icon, a
 * pixel theme's measure of coverage.
 */
object IconRaster {

    /** [icon] [sizePx] square, its box filling it. */
    fun mask(icon: IconImage, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scale = sizePx / icon.shape.side
        canvas.scale(scale, scale)
        canvas.translate(-icon.shape.left, -icon.shape.top)
        icon.shape.layers.forEach { layer ->
            val path = PathParser().parsePathString(layer.pathData).toPath().asAndroidPath()
            path.fillType = if (layer.evenOdd) android.graphics.Path.FillType.EVEN_ODD else android.graphics.Path.FillType.WINDING
            val alpha = (layer.opacity * 255).toInt().coerceIn(0, 255)
            if (layer.filled) canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; this.alpha = alpha; style = Paint.Style.FILL })
            layer.stroke?.let { width ->
                canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                    this.alpha = alpha
                    style = Paint.Style.STROKE
                    strokeWidth = width
                    strokeCap = when (layer.cap) { IconShape.Cap.ROUND -> Paint.Cap.ROUND; IconShape.Cap.SQUARE -> Paint.Cap.SQUARE; IconShape.Cap.BUTT -> Paint.Cap.BUTT }
                    strokeJoin = when (layer.join) { IconShape.Join.ROUND -> Paint.Join.ROUND; IconShape.Join.BEVEL -> Paint.Join.BEVEL; IconShape.Join.MITER -> Paint.Join.MITER }
                })
            }
        }
        return bitmap
    }
}

/**
 * What rendering an icon costs, kept once for the whole app: a theme's transformed form of an
 * icon (a pixel grid, an ink mask, a cut of paper), by theme, icon and size, the colour put on
 * when it is drawn. No theme keeps its own.
 */
object IconRenders {

    /** The icons several screens show at once, in every size and theme met, and more. */
    private const val SIZE = 1024

    private val renders = LruCache<String, Any>(SIZE)

    /**
     * The render of [icon] at [size] (pixels, or any whole key the theme sizes by) for [theme],
     * made by [make] the first time.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> of(theme: String, icon: IconImage, size: Int, make: () -> T): T {
        val key = "$theme|${icon.name}|$size"
        return (renders.get(key) as T?) ?: make().also { renders.put(key, it) }
    }

    /** Forgets every render: an icon of a pack changed under its name. */
    fun clear() = renders.evictAll()
}
