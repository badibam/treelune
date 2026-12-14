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
 *
 * An icon in its own colours has a [picture] in place of a [shape]: it is never tinted nor traced,
 * and a theme may render it its own way (ThemeContract.pictureRaster).
 */
class IconImage(val name: String, val shape: IconShape?, val restyle: Boolean = true, val pixel: Int? = null, val picture: IconPicture? = null) {

    init { require((shape == null) != (picture == null)) { "The icon '$name' is a drawing or a picture" } }

    /** Whether a theme that traces icons its own way traces this one: a drawing, of a pack every theme redraws. */
    val traced: Boolean get() = restyle && picture == null

    /** The drawing of an icon in one ink: asked of a picture, a mistake of the code. */
    val drawing: IconShape get() = checkNotNull(shape) { "The icon '$name' is a picture, without a drawing" }

    /** The drawing as Compose draws a vector, in black, tinted when laid; built once. */
    val vector: ImageVector by lazy { vectorOf(name, drawing) }

    /**
     * Each layer's path laid on a grid of [GRID] square, the box of the drawing mapped to it, its
     * stroke width scaled with it: what a theme that traces an icon its own way reads (IconStrokes).
     */
    val onGrid: List<Pair<IconShape.Layer, androidx.compose.ui.graphics.Path>> by lazy {
        val scale = GRID / drawing.side
        val matrix = Matrix().apply { setTranslate(-drawing.left, -drawing.top); postScale(scale, scale) }
        drawing.layers.map { layer ->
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

    /** [icon] [sizePx] square, its box filling it; a picture's silhouette, nothing when its file does not read any more. */
    fun mask(icon: IconImage, sizePx: Int): Bitmap {
        icon.picture?.let { picture ->
            // Smoothly, a drawing in pixels too: it fills its room as the other silhouettes beside it do
            return picture.silhouette()?.laid(inPixels = false, sizePx)?.bitmap() ?: Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        }
        val shape = icon.drawing
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scale = sizePx / shape.side
        canvas.scale(scale, scale)
        canvas.translate(-shape.left, -shape.top)
        shape.layers.forEach { layer ->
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
 * when it is drawn; the pixels of an icon in its own colours too, and its renders. No theme keeps
 * its own. Held to a weight, the least recently shown going first: a picture weighs a hundred
 * times a small mask.
 */
object IconRenders {

    /** What they weigh at most, in KB: the icons several screens show at once, in every size and theme met, and more. */
    private const val WEIGHT_KB = 32 * 1024

    /** What a form that is no bitmap (strokes, cut paper) is counted for, in KB. */
    private const val FORM_KB = 32

    private val renders = object : LruCache<String, Any>(WEIGHT_KB) {
        override fun sizeOf(key: String, value: Any): Int = when (value) {
            is Bitmap -> value.byteCount / 1024
            is androidx.compose.ui.graphics.ImageBitmap -> value.width * value.height * 4 / 1024
            is Pixels -> value.argb.size * 4 / 1024
            else -> FORM_KB
        }.coerceAtLeast(1)
    }

    /**
     * The render of [icon] at [size] (pixels, or any whole key the theme sizes by) for [theme],
     * made by [make] the first time.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> of(theme: String, icon: IconImage, size: Int, make: () -> T): T {
        val key = "$theme|${icon.name}|$size"
        return (renders.get(key) as T?) ?: make().also { renders.put(key, it) }
    }

    /** As [of], for what may not be there to make, by the icon's [name]: nothing is kept then. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> find(kind: String, name: String, size: Int, make: () -> T?): T? {
        val key = "$kind|$name|$size"
        return (renders.get(key) as T?) ?: make()?.also { renders.put(key, it) }
    }

    /** Forgets every render: an icon of a pack changed under its name. */
    fun clear() = renders.evictAll()
}
