package app.treelune.tools.chart

import app.treelune.core.drawing.DrawPoint
import app.treelune.core.drawing.DrawRect
import app.treelune.core.drawing.Drawing
import app.treelune.core.fields.FieldDefinition
import kotlin.math.hypot

/**
 * The part of a chart's horizontal axis that shows, from 0 (its start) to 1 (its end): the whole
 * of it, or less once enlarged. Pure: each step gives the next one, always inside the axis.
 */
data class ChartWindow(val from: Float = 0f, val to: Float = 1f) {
    val span: Float get() = to - from
    val whole: Boolean get() = from <= 0f && to >= 1f

    /** Enlarged [factor] times (less than 1 to go back) about what stands at [at], from 0 to 1 across what shows, which stays under the fingers. */
    fun zoomed(factor: Float, at: Float): ChartWindow {
        val next = (span / factor).coerceIn(MIN_SPAN, 1f)
        return starting(from + at * (span - next), next)
    }

    /** Moved by [by] of what shows, towards the end when positive; stopped at the axis's ends. */
    fun moved(by: Float): ChartWindow = starting(from + by * span, span)

    private fun starting(start: Float, span: Float): ChartWindow {
        val from = start.coerceIn(0f, 1f - span)
        return ChartWindow(from, from + span)
    }

    companion object {
        /** A hundredth of the axis: three or four days of a year. */
        const val MIN_SPAN = 0.01f
    }
}

/** One drawing of a chart, over those before it; [clip], the pixels across it keeps to, null for all. */
data class ChartPiece(val drawing: Drawing, val clip: Pair<Float, Float>? = null)

/**
 * A chart laid out (ChartSceneBuilder): the drawing the theme draws, and what a touch finds on it.
 *
 * @property drawing Every shape of it
 * @property hits The rows the shapes stand for, the topmost last
 * @property pieces What is drawn, in order: the drawing alone, or, once enlarged (ChartWindow), the
 *   marks of each view apart, cut at the sides of its plot
 * @property plots Where the marks of each view with axes stand; none for a chart in slices
 */
data class ChartLayout(val drawing: Drawing, val hits: List<Hit>, val pieces: List<ChartPiece> = listOf(ChartPiece(drawing)), val plots: List<DrawRect> = emptyList()) {

    /**
     * What stands at ([x], [y]): the topmost shape holding it, or else the nearest point within
     * [slop] pixels; null when nothing does.
     */
    fun hitAt(x: Float, y: Float, slop: Float): Hit? {
        hits.lastOrNull { it.area != null && it.area.contains(x, y) }?.let { return it }
        return hits.filter { it.point != null }
            .map { it to hypot(it.point!!.x - x, it.point.y - y) }
            .filter { it.second <= slop }
            .minByOrNull { it.second }?.first
    }
}

/**
 * What a touch on a shape finds: the row of a layer's table it stands for, with the table's
 * columns to show it. [area] for a shape with a surface, [point] for a point found by nearness.
 */
data class Hit(val row: Row, val columns: Map<String, FieldDefinition>, val area: DrawRect? = null, val point: DrawPoint? = null)
