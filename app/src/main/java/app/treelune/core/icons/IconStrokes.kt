package app.treelune.core.icons

import android.graphics.PathMeasure
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath

/**
 * An icon's drawing as strokes, for a theme that traces an icon its own way rather than showing
 * its even stroke (docs/themes/ink.md, line 9): each contour of each path walked along its
 * length, a point every [IconDrawing.step] units of the grid of 24 the icon is laid on
 * (IconImage.onGrid), and the paths it fills, kept whole. Read once per icon, kept by the core
 * (IconRenders).
 */
object IconStrokes {

    /** The units between two points of a stroke, on the icon's grid of 24. */
    const val STEP = 0.08f

    /** The strokes of [icon], read once and kept. */
    fun of(icon: IconImage): IconDrawing = IconRenders.of("strokes", icon, 0) { read(icon) }

    private fun read(icon: IconImage): IconDrawing {
        val strokes = mutableListOf<IconStroke>()
        val fills = mutableListOf<Path>()
        icon.onGrid.forEach { (layer, path) ->
            strokes += walk(path, STEP)
            if (layer.filled) fills += path
        }
        return IconDrawing(strokes, fills, STEP)
    }

    /**
     * Each contour of [path] as a stroke, its points every [step] along it: an icon's, or any
     * drawing a theme traces the same way (a rule, a ring).
     */
    fun walk(path: Path, step: Float): List<IconStroke> {
        val out = mutableListOf<IconStroke>()
        val measure = PathMeasure(path.asAndroidPath(), false)
        val at = FloatArray(2)
        do {
            val length = measure.length
            if (length <= 0f) continue
            val count = (length / step).toInt() + 1
            val points = FloatArray(count * 2)
            for (i in 0 until count) {
                measure.getPosTan(minOf(i * step, length), at, null)
                points[i * 2] = at[0]
                points[i * 2 + 1] = at[1]
            }
            out += IconStroke(points, measure.isClosed)
        } while (measure.nextContour())
        return out
    }

}

/**
 * An icon's drawing: its strokes, each a list of points on the grid of 24, [step] units apart,
 * and the paths it fills whole.
 */
class IconDrawing(val strokes: List<IconStroke>, val fills: List<Path>, val step: Float)

/**
 * One contour of an icon: x and y of each point in turn, and whether it closes on itself. A dot,
 * which an icon draws as a stroke of almost no length (the « ? »'s, 146 icons of Lucide), is one point.
 */
class IconStroke(val points: FloatArray, val closed: Boolean) {
    val size: Int get() = points.size / 2

    /** The line through its points, to trace with round ends; a dot's goes on by a hair, a path of one point drawing nothing. */
    fun path(): Path = Path().apply {
        moveTo(points[0], points[1])
        for (i in 1 until size) lineTo(points[i * 2], points[i * 2 + 1])
        if (size == 1) lineTo(points[0] + DOT, points[1])
        if (closed) close()
    }

    private companion object {
        /** The length of a dot, on the grid of 24, as Lucide writes it. */
        const val DOT = 0.01f
    }
}
