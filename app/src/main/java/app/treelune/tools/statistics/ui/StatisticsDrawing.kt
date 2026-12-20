package app.treelune.tools.statistics.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import app.treelune.core.drawing.DrawColor
import app.treelune.core.drawing.DrawPoint
import app.treelune.core.drawing.DrawRect
import app.treelune.core.drawing.DrawShape
import app.treelune.core.drawing.Drawing
import app.treelune.core.drawing.InkLevel
import app.treelune.core.drawing.SymbolShape
import app.treelune.core.drawing.TextAnchor
import app.treelune.core.drawing.TextBaseline
import app.treelune.core.themes.TagColor
import app.treelune.core.ui.UI
import app.treelune.tools.statistics.Answers

/** The texts of a drawing measured: the width of one, the height of a line. */
internal class Measured(val height: Float, val width: (String) -> Float)

/**
 * The drawings of a question's answer, laid out as shapes of the core the theme draws: a link's
 * points, one per line, in columns or as a cloud with its line; a histogram's bars.
 */
internal object StatisticsScene {

    private val POINT = DrawColor.Palette(TagColor.BLUE)
    private val GRID = DrawColor.Ink(InkLevel.FAINT)
    private val TEXT = DrawColor.Ink(InkLevel.MEDIUM)
    private val MAIN = DrawColor.Ink(InkLevel.STRONG)

    /** The height of a drawing beside its width. */
    private const val SHAPE = 0.62f

    private fun numbers(value: Any?): List<Double> = (value as? List<*>).orEmpty().map { (it as Number).toDouble() }
    private fun marks(value: Any?): List<Pair<Double, String>> = (value as? List<*>).orEmpty().map { it as List<*> }.map { (it[0] as Number).toDouble() to it[1].toString() }

    /** [drawing], as an answer gives it, [width] pixels wide; [dp] the pixels of one dp. */
    fun of(drawing: Map<*, *>, width: Float, dp: Float, text: Measured): Drawing {
        val points = (drawing[Answers.POINTS] as? List<*>).orEmpty().map { numbers(it) }
        val up = marks(drawing["up"])
        val columns = (drawing["columns"] as? List<*>)?.map { it as Map<*, *> }
        val height = width * SHAPE
        val left = (up.maxOfOrNull { text.width(it.second) } ?: 0f) + 8 * dp
        val bottom = height - text.height - 8 * dp
        val top = text.height / 2 + 2 * dp
        val shapes = mutableListOf<DrawShape>()

        val heights = points.map { it[1] } + up.map { it.first }
        val low = heights.min()
        val high = heights.max()
        fun y(value: Double): Float = if (high == low) (top + bottom) / 2 else (bottom - (value - low) / (high - low) * (bottom - top)).toFloat()
        up.forEach { (at, label) ->
            shapes += DrawShape.Segment(DrawPoint(left, y(at)), DrawPoint(width, y(at)), GRID, dp, null)
            shapes += DrawShape.Label(label, DrawPoint(left - 6 * dp, y(at)), TextAnchor.END, TextBaseline.MIDDLE, TEXT)
        }
        fun point(x: Float, value: Double) = DrawShape.Symbol(DrawPoint(x, y(value)), 7 * dp, SymbolShape.CIRCLE, POINT, 0.55f, true)

        if (columns != null) {
            val room = (width - left) / columns.size
            fun middle(column: Int) = left + room * (column + 0.5f)
            val places = IntArray(columns.size)
            points.forEach { (column, value) ->
                // Beside one another rather than one over the other, always at the same places
                val shift = SPREAD[places[column.toInt()]++ % SPREAD.size]
                shapes += point(middle(column.toInt()) + shift * room * 0.5f, value)
            }
            columns.forEachIndexed { i, column ->
                val mean = y((column["mean"] as Number).toDouble())
                shapes += DrawShape.Segment(DrawPoint(middle(i) - room * 0.36f, mean), DrawPoint(middle(i) + room * 0.36f, mean), MAIN, 2.5f * dp, null)
                shapes += DrawShape.Label(cut(column[Answers.LABEL].toString(), room - 4 * dp, text), DrawPoint(middle(i), height), TextAnchor.MIDDLE, TextBaseline.BOTTOM, TEXT)
            }
        } else {
            val from = points.minOf { it[0] }
            val to = points.maxOf { it[0] }
            val margin = 6 * dp
            fun x(value: Double): Float = if (to == from) (left + width) / 2 else (left + margin + (value - from) / (to - from) * (width - left - 2 * margin)).toFloat()
            points.forEach { (across, value) -> shapes += point(x(across), value) }
            (drawing[Answers.LINE] as? List<*>)?.map { numbers(it) }?.let { (start, end) ->
                shapes += DrawShape.Segment(DrawPoint(x(start[0]), y(start[1].coerceIn(low, high))), DrawPoint(x(end[0]), y(end[1].coerceIn(low, high))), MAIN, 2 * dp, null)
            }
            var taken = Float.NEGATIVE_INFINITY
            marks(drawing["across"]).forEach { (at, label) ->
                // Kept whole within the drawing, and left out over the one before
                val half = text.width(label) / 2
                val place = x(at).coerceIn(left + half, maxOf(left + half, width - half))
                if (place - half > taken) {
                    shapes += DrawShape.Label(label, DrawPoint(place, height), TextAnchor.MIDDLE, TextBaseline.BOTTOM, TEXT)
                    taken = place + half + 4 * dp
                }
            }
        }
        return Drawing(width, height, shapes)
    }

    /** A histogram of [bars], each how many it counts and what it is called under it. */
    fun histogram(bars: List<Pair<Int, String>>, width: Float, dp: Float, text: Measured): Drawing {
        val height = width * 0.45f
        val top = text.height + 4 * dp
        val bottom = height - text.height - 6 * dp
        val room = width / bars.size
        val most = bars.maxOf { it.first }.coerceAtLeast(1)
        val shapes = mutableListOf<DrawShape>()
        var taken = Float.NEGATIVE_INFINITY
        bars.forEachIndexed { i, (count, label) ->
            val middle = room * (i + 0.5f)
            val peak = bottom - (bottom - top) * count / most
            if (count > 0) {
                shapes += DrawShape.Box(DrawRect(room * i + dp, peak, room * (i + 1) - dp, bottom), POINT)
                if (text.width(count.toString()) <= room) shapes += DrawShape.Label(count.toString(), DrawPoint(middle, peak - 2 * dp), TextAnchor.MIDDLE, TextBaseline.BOTTOM, TEXT)
            }
            val half = text.width(label) / 2
            val place = middle.coerceIn(minOf(half, width / 2), maxOf(width - half, width / 2))
            if (place - half > taken) {
                shapes += DrawShape.Label(label, DrawPoint(place, height), TextAnchor.MIDDLE, TextBaseline.BOTTOM, TEXT)
                taken = place + half + 4 * dp
            }
        }
        shapes += DrawShape.Segment(DrawPoint(0f, bottom), DrawPoint(width, bottom), GRID, dp, null)
        return Drawing(width, height, shapes)
    }

    /** [label] cut to [room]. */
    private fun cut(label: String, room: Float, text: Measured): String {
        if (text.width(label) <= room) return label
        var kept = label
        while (kept.isNotEmpty() && text.width("$kept…") > room) kept = kept.dropLast(1)
        return "${kept.trimEnd()}…"
    }

    /** Where the points of a column stand beside its middle, one after another. */
    private val SPREAD = floatArrayOf(0f, -0.45f, 0.45f, -0.2f, 0.2f, -0.65f, 0.65f, -0.33f, 0.33f, -0.1f, 0.1f, -0.55f, 0.55f)
}

@Composable
private fun Drawn(key: Any, make: (Float, Float, Measured) -> Drawing) {
    val density = LocalDensity.current.density
    val style = UI.drawingTextStyle()
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth.toFloat()
        val drawing = remember(key, width, density, style) {
            make(width, density, Measured(measurer.measure("Ag", style).size.height.toFloat()) { measurer.measure(it, style).size.width.toFloat() })
        }
        UI.Drawing(drawing)
    }
}

/** The drawing of a link, as its answer gives it. */
@Composable
internal fun LinkDrawing(drawing: Map<*, *>) = Drawn(drawing) { width, dp, text -> StatisticsScene.of(drawing, width, dp, text) }

/** A histogram, as a summary gives its bars. */
@Composable
internal fun Histogram(bars: List<Map<*, *>>) = Drawn(bars) { width, dp, text ->
    StatisticsScene.histogram(bars.map { (it[Answers.LINES] as Number).toInt() to it[Answers.LABEL].toString() }, width, dp, text)
}
