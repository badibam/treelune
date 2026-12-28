package app.treelune.tools.chart

import app.treelune.core.drawing.DrawColor
import app.treelune.core.drawing.DrawPoint
import app.treelune.core.drawing.DrawRect
import app.treelune.core.drawing.DrawShape
import app.treelune.core.drawing.Drawing
import app.treelune.core.drawing.InkLevel
import app.treelune.core.drawing.PathStep
import app.treelune.core.drawing.SymbolShape
import app.treelune.core.drawing.TextAnchor
import app.treelune.core.drawing.TextBaseline
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.selection.TimeResolver
import app.treelune.core.themes.TagColor
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * How the texts of a chart read and measure: the app's formats for values, the theme's type for
 * their size. Given by whoever draws, so the layout makes room for what will be written.
 */
interface ChartText {
    /** The width in pixels [text] takes. */
    fun width(text: String): Float

    /** The height in pixels of a line of text. */
    val height: Float

    /** [value] as its field shows it: « 72,5 kg », « 1 h 30 », an option's label. */
    fun value(field: FieldDefinition, value: Any): String

    /** A graduation of a time axis at [instant], the axis stepping by [step]. */
    fun instant(instant: Long, step: ChartTicks.CalendarStep): String

    /** A number with [decimals] decimals, as the app writes numbers. */
    fun number(value: Double, decimals: Int): String

    /** The shared string of [key], for what the bricks a chart holds say (a condition that does not read). */
    fun shared(key: String): String

    /** The chart tool's string of [key], for what the drawing writes of its own (« % », a share). */
    fun own(key: String): String
}

/**
 * How much of a chart is drawn, by the cells a tile leaves its drawing ([of]): whole, as on its
 * screen; medium, its axes with their graduations, without titles or legend; small, the lines of
 * its axes alone. Medium and small, its marks are made simpler over the same period: no point on a
 * line, which is smoothed where its values are too close to be told apart, bars joined where they
 * are thin, a cloud's points smaller and pale, no text on the marks.
 */
enum class ChartDetail {
    WHOLE, MEDIUM, SMALL;

    companion object {
        /** What a drawing of [width] cells by [rows] shows, [rows] null for as tall as it needs. */
        fun of(width: Int, rows: Int?): ChartDetail = when {
            rows == null -> WHOLE
            width < app.treelune.core.look.TileSize.FULL || rows <= 1 -> SMALL
            rows == 2 -> MEDIUM
            else -> WHOLE
        }
    }
}

/**
 * The sizes of a chart's drawing, in pixels. [unit] is the screen pixels one pixel of the theme's
 * drawings takes (ThemeContract.drawingUnit): a bar's width is a whole number of them.
 */
data class ChartMetrics(val density: Float, val unit: Float = 1f) {
    fun dp(value: Float) = value * density

    /**
     * [from]..[to] across a bar, its width a whole number of units (one at least) and its start on
     * one, about the same middle: bars of one width in floats are drawn equal, which rounding
     * each side apart would not give.
     */
    fun across(from: Float, to: Float): Pair<Float, Float> {
        val width = (Math.round((to - from) / unit).coerceAtLeast(1)) * unit
        val start = Math.round(((from + to) / 2 - width / 2) / unit) * unit
        return start to start + width
    }
    val gap get() = dp(4f)
    val tickLength get() = dp(4f)
    val cellGap get() = dp(16f)
    val strokeWidth get() = dp(2f)
    val axisWidth get() = dp(1f)
    val swatch get() = dp(12f)
    val beyond get() = dp(8f)
    val minBar get() = dp(2f)
    val maxBar get() = dp(28f)
    val tickMark get() = dp(14f)
    val holeWidth get() = dp(10f)
    val slop get() = dp(24f)
    val minCell get() = dp(160f)
    /** Nearer than this, two marks of a small chart read as one: its bars join. */
    val tight get() = dp(6f)
    /** How far a small chart's line looks around each of its values to smooth it (Smoothing): further apart than three times this, they stay as they are. */
    val smoothing get() = dp(5f)

    /** The least height of a view in a tile, under which the last views are left out. */
    fun minView(detail: ChartDetail) = dp(when (detail) {
        ChartDetail.WHOLE -> 110f
        ChartDetail.MEDIUM -> 72f
        ChartDetail.SMALL -> 40f
    })

    /** The height of a small view [width] pixels wide: wide enough to read, never taller than a phone holds. */
    fun cellHeight(width: Float) = (width * 0.62f).coerceIn(minCell, dp(300f))
}

/**
 * Lays out a chart (ChartSpec) over the tables its layers read, [width] pixels wide: the drawing
 * its theme draws (Drawing), written once here, and what a touch finds on it. Nothing here reads data or knows a screen: the tables come in whole, the
 * sizes of texts from [text].
 *
 * @param calendar The app's calendar, against the instant the chart is shown at: its days and
 *        weeks lay out a time axis, and a condition's relative dates resolve against it
 */
class ChartSceneBuilder(
    private val metrics: ChartMetrics,
    private val text: ChartText,
    private val calendar: TimeResolver
) {
    private val shapes = mutableListOf<DrawShape>()
    private val hits = mutableListOf<Hit>()
    private val legends = LinkedHashMap<String, Legend>()
    private lateinit var colors: ColorScales

    /** A layer with its table, and its place among every layer of the chart. */
    private data class Bound(val layer: Layer, val table: ChartTable, val index: Int)

    /** What one small view draws: its layers, and its title for a facet or a repeat. */
    private data class Cell(val title: String?, val layers: List<Bound>)

    /** How much is drawn, for the build under way. */
    private var detail = ChartDetail.WHOLE

    /** The part of the horizontal axes that shows, for the build under way. */
    private var window = ChartWindow()

    /** The shapes laid so far, parted where some are cut at the sides of their plot; the last ones are in [shapes]. */
    private val laid = mutableListOf<Pair<List<DrawShape>, Pair<Float, Float>?>>()
    private val plots = mutableListOf<DrawRect>()

    /**
     * @param spec The chart
     * @param tables The table of each layer, in the order of ChartSpec.layers
     * @param period The displayed period's instants, a side absent without limit
     * @param detail How much of it is drawn
     * @param height The height the drawing fills, or null for the one it needs; required once [bounded]
     * @param bounded Whether the drawing keeps to [height], as a tile does and a page that scrolls
     *        does not: as many views as stand in it, then how many are left out; always, medium or
     *        small. A whole chart whose legend would leave its views too little is drawn medium
     * @param window The part of the horizontal axes that shows: their scale is stretched, their
     *        graduations finer; the vertical ones stay as they are for the whole
     */
    fun build(spec: ChartSpec, tables: List<ChartTable>, period: Pair<Long?, Long?>, width: Float,
              detail: ChartDetail = ChartDetail.WHOLE, height: Float? = null, window: ChartWindow = ChartWindow(),
              bounded: Boolean = detail != ChartDetail.WHOLE): ChartLayout {
        require(tables.size == spec.layers.size) { "a table per layer" }
        require(!bounded || height != null) { "a bounded chart is drawn at the height it is given" }
        require(bounded || detail == ChartDetail.WHOLE) { "a small chart is bounded" }
        shapes.clear(); hits.clear(); legends.clear(); laid.clear(); plots.clear()
        this.detail = detail
        this.window = window
        periodStart = period.first?.toDouble()
        periodEnd = period.second?.toDouble()
        val bound = spec.layers.zip(tables).mapIndexed { i, (layer, table) -> Bound(layer, table, i) }
        colors = ColorScales(bound)

        if (bounded && height!! - legendsHeight(width) < metrics.minView(ChartDetail.WHOLE)) this.detail = this.detail.coerceAtLeast(ChartDetail.MEDIUM)
        val whole = this.detail == ChartDetail.WHOLE

        // Untitled and one under the other, but in a whole chart
        val all = cellsOf(spec.composition, bound).let { cells -> if (whole) cells else cells.map { it.copy(title = null) } }
        val columns = if (!whole) 1 else when (val c = spec.composition) {
            is Composition.Single -> 1
            is Composition.Concat -> when (c.direction) {
                ConcatDirection.VERTICAL -> 1
                ConcatDirection.HORIZONTAL -> all.size
                ConcatDirection.WRAP -> c.columns ?: 1
            }
            is Composition.Facet -> c.columns ?: 1
            is Composition.Repeat -> c.columns ?: 1
        }.coerceIn(1, all.size.coerceAtLeast(1))
            // Fewer where a view would be too narrow to read, six lines of text wide at least
            .coerceAtMost(((width + metrics.cellGap) / (text.height * 6 + metrics.cellGap)).toInt().coerceAtLeast(1))
        val cellWidth = (width - metrics.cellGap * (columns - 1)) / columns
        val titleHeight = if (all.any { it.title != null }) text.height + metrics.gap * 2 else 0f
        val viewGap = if (whole) metrics.cellGap else metrics.gap * 2
        // What the views share, the legends under them
        val room = height?.let { it - if (whole) legendsHeight(width) else 0f }
        val moreHeight = text.height + metrics.gap
        fun rowsIn(space: Float) = ((space + viewGap) / (metrics.minView(this.detail) + titleHeight + viewGap)).toInt().coerceAtLeast(1)
        val cells = if (!bounded || rowsIn(room!!) * columns >= all.size) all else all.take(rowsIn(room - moreHeight) * columns)
        val more = all.size - cells.size
        val rows = (cells.size + columns - 1) / columns
        val cellHeight = if (room == null) metrics.cellHeight(if (columns == 1) cellWidth else width)
            else ((room - (if (more > 0) moreHeight else 0f) - viewGap * (rows - 1)) / rows - titleHeight).coerceAtLeast(if (bounded) 0f else metrics.minCell)
        // A facet's views share their scales, those left out too: its categories compare across them
        val shared = if (spec.composition is Composition.Facet) all.flatMap { it.layers } else null

        var bottom = 0f
        cells.forEachIndexed { i, cell ->
            val left = (i % columns) * (cellWidth + metrics.cellGap)
            val top = (i / columns) * (cellHeight + titleHeight + viewGap)
            cell.title?.let {
                shapes.add(DrawShape.Label(it, DrawPoint(left + cellWidth / 2, top + metrics.gap), TextAnchor.MIDDLE, TextBaseline.TOP, DrawColor.Ink(InkLevel.STRONG)))
            }
            val rect = DrawRect(left, top + titleHeight, left + cellWidth, top + titleHeight + cellHeight)
            if (cell.layers.all { it.layer.mark.type == MarkType.ARC || (it.layer.mark.type == MarkType.TEXT && it.layer.channel(Channel.THETA) != null) }) {
                drawArcs(cell, rect)
            } else {
                drawCartesian(cell, rect, shared)
            }
            bottom = max(bottom, rect.bottom)
        }
        if (more > 0) {
            shapes.add(DrawShape.Label(text.shared("tile_more").format(more), DrawPoint(width, bottom + metrics.gap), TextAnchor.END, TextBaseline.TOP, DrawColor.Ink(InkLevel.MEDIUM)))
            bottom += moreHeight
        }
        val total = if (whole) drawLegends(bottom + metrics.cellGap, width) else bottom
        laid.add(shapes.toList() to null)
        val pieces = laid.map { (drawn, clip) -> ChartPiece(Drawing(width, total, drawn), clip) }
        return ChartLayout(Drawing(width, total, laid.flatMap { it.first }), hits.toList(), pieces, plots.toList())
    }

    /**
     * Lays the marks [draw] adds over [plot]. Once the chart is enlarged, they make a piece of their
     * own, cut at the plot's sides, and what stands wholly beyond them is neither drawn nor touched.
     */
    private fun marksOver(plot: DrawRect, draw: () -> Unit) {
        if (window.whole) return draw()
        laid.add(shapes.toList() to null)
        shapes.clear()
        val before = hits.size
        draw()
        laid.add(shapes.filterNot { beside(it, plot) } to (plot.left to plot.right))
        shapes.clear()
        val found = hits.drop(before)
        while (hits.size > before) hits.removeAt(hits.lastIndex)
        found.forEach { hit ->
            val area = hit.area
            when {
                area != null -> if (area.right > plot.left && area.left < plot.right) {
                    hits.add(hit.copy(area = area.copy(left = max(area.left, plot.left), right = min(area.right, plot.right))))
                }
                hit.point != null && hit.point.x in plot.left..plot.right -> hits.add(hit)
            }
        }
    }

    /** Whether [shape] stands wholly beside [plot]; a path, which may cross it, never does. */
    private fun beside(shape: DrawShape, plot: DrawRect): Boolean {
        fun out(left: Float, right: Float) = right < plot.left || left > plot.right
        return when (shape) {
            is DrawShape.Box -> out(shape.rect.left, shape.rect.right)
            is DrawShape.Symbol -> out(shape.center.x - shape.size, shape.center.x + shape.size)
            is DrawShape.Segment -> out(min(shape.from.x, shape.to.x), max(shape.from.x, shape.to.x))
            is DrawShape.Arrowhead -> out(shape.at.x - shape.size, shape.at.x + shape.size)
            is DrawShape.Label -> text.width(shape.text).let { out(shape.at.x - it, shape.at.x + it) }
            else -> false
        }
    }

    // ---------------------------------------------------------------------------------------
    // Composition
    // ---------------------------------------------------------------------------------------

    private fun cellsOf(composition: Composition, bound: List<Bound>): List<Cell> = when (composition) {
        is Composition.Single -> listOf(Cell(null, bound))
        is Composition.Concat -> {
            var next = 0
            composition.children.map { view -> Cell(view.title, view.layers.map { bound[next++] }) }
        }
        is Composition.Facet -> {
            val field = composition.field
            val holding = bound.filter { field in it.table.columns }
            val definition = holding.firstOrNull()?.table?.columns?.get(field)
            val raw = LinkedHashMap<String, Any>()
            holding.forEach { b -> b.table.rows.forEach { row -> row.value(field)?.let { v -> ChartValues.category(v)?.let { raw.putIfAbsent(it, v) } } } }
            ChartValues.categories(raw.keys.toList(), definition, null, ordered = false).map { category ->
                Cell(
                    title = definition?.let { text.value(it, raw.getValue(category)) } ?: category,
                    layers = bound.map { b ->
                        if (field !in b.table.columns) b
                        else b.copy(table = b.table.copy(rows = b.table.rows.filter { ChartValues.category(it.value(field)) == category }))
                    }
                )
            }
        }
        is Composition.Repeat -> composition.fields.map { field ->
            Cell(
                title = bound.firstNotNullOfOrNull { it.table.columns[field] }?.let { title(it) } ?: field,
                layers = bound.map { b ->
                    b.copy(layer = b.layer.copy(encoding = b.layer.encoding.mapValues { (_, def) -> if (def.field == ChartKeys.REPEAT) def.copy(field = field) else def }))
                }
            )
        }
    }

    // ---------------------------------------------------------------------------------------
    // Cartesian views
    // ---------------------------------------------------------------------------------------

    /** Where a row stands on one axis, before any scale: a number, or a category. */
    private sealed interface Pos {
        data class Num(val value: Double) : Pos
        data class Cat(val key: String) : Pos
    }

    /** How an axis is scaled. */
    private enum class AxisKind { LINEAR, TIME, BAND }

    /**
     * A row ready to draw: its places on both axes, a stacked or ranged value's two ends, the
     * failure it carries if a field it draws could not be read.
     */
    private data class Placed(
        val row: Row,
        val x: Pos?, val x2: Double?,
        val y: Pos?, val y2: Double?,
        /** The ends of the value along the value axis once stacked or ranged; null for a plain value */
        val from: Double?, val to: Double?,
        val failure: Cell.Failed?
    )

    /** A layer read against its channels: its measures, its side, its rows placed. */
    private inner class Prepared(val bound: Bound) {
        val layer get() = bound.layer
        val table get() = bound.table
        val xDef = layer.channel(Channel.X)
        val yDef = layer.channel(Channel.Y)
        val xField = xDef?.field?.let { table.columns[it] }
        val yField = yDef?.field?.let { table.columns[it] }
        val xMeasure = xDef?.let { it.type ?: xField?.let(ChartValues::measureOf) }
        val yMeasure = yDef?.let { it.type ?: yField?.let(ChartValues::measureOf) }
        val side = yDef?.axis?.orient ?: Orient.LEFT

        /** Bars and areas on a band or time axis stand up; on a band y against a quantity they lie down. */
        val horizontal = (layer.mark.type == MarkType.BAR || layer.mark.type == MarkType.AREA) &&
            isBand(yMeasure) && xMeasure == Measure.QUANTITATIVE

        /** The channel whose value a bar or an area stacks: y standing, x lying. */
        val valueDef get() = if (horizontal) xDef else yDef
        val stack: Stack = when {
            layer.mark.type != MarkType.BAR && layer.mark.type != MarkType.AREA -> Stack.NONE
            else -> valueDef?.stack ?: Stack.NONE
        }

        val rows: List<Placed> = place()

        private fun pos(def: ChannelDef?, field: FieldDefinition?, measure: Measure?, row: Row): Pos? {
            val name = def?.field ?: return null
            val value = row.value(name) ?: return null
            return if (isBand(measure)) ChartValues.category(value)?.let { Pos.Cat(it) }
            else ChartValues.place(row, name, field ?: return null, def.bandPosition, calendar)?.let { Pos.Num(it) }
        }

        private fun place(): List<Placed> {
            val used = layer.encoding.values.mapNotNull { it.field }.toSet()
            val placed = table.rows.map { row ->
                // A real failure before an absence of entries, which a line would pass over
                val failures = used.mapNotNull { row.failure(it) }
                val failure = failures.firstOrNull { !it.noEntry } ?: failures.firstOrNull()
                val x2 = layer.channel(Channel.X2)?.field?.let { f -> table.columns[f]?.let { ChartValues.number(it, row.value(f), calendar) } }
                    ?: xField?.let { ChartValues.end(it, xDef?.field?.let(row::value)) }
                val y2 = layer.channel(Channel.Y2)?.field?.let { f -> table.columns[f]?.let { ChartValues.number(it, row.value(f), calendar) } }
                    ?: yField?.let { ChartValues.end(it, yDef?.field?.let(row::value)) }
                Placed(row, pos(xDef, xField, xMeasure, row), x2, pos(yDef, yField, yMeasure, row), y2, null, null, failure)
            }
            return if (stack == Stack.NONE) placed.map { p ->
                // A bar or an area rises from zero; a range spans its two ends
                val value = (if (horizontal) p.x else p.y) as? Pos.Num
                val end = if (horizontal) p.x2 else p.y2
                when {
                    value == null -> p
                    end != null -> p.copy(from = value.value, to = end)
                    layer.mark.type == MarkType.BAR || layer.mark.type == MarkType.AREA -> p.copy(from = 0.0, to = value.value)
                    else -> p
                }
            } else stacked(placed)
        }

        /**
         * Values piled along the value axis at each place of the other: positive ones up from
         * zero, negative ones down, in the order of the series (the order channel, else the
         * colors' order); normalized, each place sums to 1.
         */
        private fun stacked(placed: List<Placed>): List<Placed> {
            val orderField = layer.channel(Channel.ORDER)?.field
            fun place(p: Placed): Any? = when (val at = if (horizontal) p.y else p.x) {
                is Pos.Cat -> at.key
                is Pos.Num -> p.row.span?.first ?: at.value
                null -> ""
            }
            val result = placed.toMutableList()
            placed.indices.groupBy { place(placed[it]) }.values.forEach { group ->
                val ordered = group.sortedWith(compareBy<Int> { i ->
                    orderField?.let { f -> table.columns[f]?.let { ChartValues.number(it, placed[i].row.value(f), calendar) } } ?: 0.0
                }.thenBy { i -> colors.rank(layer, placed[i].row) })
                val total = ordered.sumOf { i -> abs(((if (horizontal) placed[i].x else placed[i].y) as? Pos.Num)?.value ?: 0.0) }
                var up = 0.0
                var down = 0.0
                ordered.forEach { i ->
                    val raw = ((if (horizontal) placed[i].x else placed[i].y) as? Pos.Num)?.value ?: return@forEach
                    val value = if (stack == Stack.NORMALIZE) (if (total == 0.0) 0.0 else raw / total) else raw
                    result[i] = if (value >= 0) placed[i].copy(from = up, to = up + value).also { up += value }
                    else placed[i].copy(from = down + value, to = down).also { down += value }
                }
            }
            return result
        }
    }

    private fun isBand(measure: Measure?) = measure == Measure.NOMINAL || measure == Measure.ORDINAL

    /** An axis's scale once laid out, with its graduations. */
    private inner class Axis(val kind: AxisKind, val field: FieldDefinition?, val normalized: Boolean) {
        var linear: LinearScale? = null
        var band: BandScale? = null
        var ticks: List<Tick> = emptyList()
        var fixed: Pair<Double, Double>? = null
        val rawCategories = LinkedHashMap<String, Any>()

        fun position(pos: Pos?): Float? = when (pos) {
            null -> band?.let { b -> b.center(b.categories.firstOrNull() ?: return null) }
            is Pos.Num -> linear?.position(pos.value)
            is Pos.Cat -> band?.center(pos.key)
        }

        fun number(value: Double): Float? = linear?.position(value)

        /** Whether [value] stands inside fixed bounds; always, without any. */
        fun inside(value: Double) = fixed?.let { (lo, hi) -> value >= min(lo, hi) - 1e-9 && value <= max(lo, hi) + 1e-9 } ?: true

        /**
         * For [value] past fixed bounds, the pixel of the bound it passes, and whether that bound
         * lies toward the start of the pixels (the top of a vertical axis, reversed or not).
         */
        fun edge(value: Double): Pair<Float, Boolean>? {
            val (lo, hi) = fixed ?: return null
            val bound = if (value > max(lo, hi)) max(lo, hi) else min(lo, hi)
            val other = if (bound == max(lo, hi)) min(lo, hi) else max(lo, hi)
            val at = number(bound) ?: return null
            return at to (at < (number(other) ?: at))
        }
    }

    private fun drawCartesian(cell: Cell, rect: DrawRect, shared: List<Bound>?) {
        val prepared = cell.layers.map { Prepared(it) }
        val sharedPrepared = shared?.map { Prepared(it) } ?: prepared
        val sides = listOf(Orient.LEFT, Orient.RIGHT).filter { side -> prepared.any { it.side == side && it.yDef != null } || (side == Orient.LEFT && prepared.none { it.yDef != null }) }

        // The axes' kinds and fields: the first layer that says
        val xKind = kindOf(prepared.map { it.xMeasure })
        val xField = prepared.firstNotNullOfOrNull { it.xField }
        val yKinds = sides.associateWith { side -> kindOf(prepared.filter { it.side == side }.map { it.yMeasure }) }

        // Room: titles over the plot, graduations beside and under it; a small chart has neither, a medium one no titles
        val graduated = detail != ChartDetail.SMALL
        val titled = detail == ChartDetail.WHOLE
        val yTitles = sides.associateWith { side -> prepared.firstOrNull { it.side == side && it.yField != null }?.takeIf { titled }?.let { yTitle(it) } }
        val top = rect.top + (if (yTitles.values.any { it != null }) text.height + metrics.gap * 2 else metrics.gap)
        val xTitle = xField?.takeIf { xKind != AxisKind.TIME && titled }?.let { xTitleOf(prepared) }
        val bottom = rect.bottom - (if (graduated) text.height + metrics.tickLength + metrics.gap else metrics.gap) - (if (xTitle != null) text.height + metrics.gap else 0f)

        val yAxes = sides.associateWith { side ->
            val layers = sharedPrepared.filter { it.side == side || (it.yDef == null && side == Orient.LEFT) }
            axis(layers, vertical = true, kind = yKinds.getValue(side), start = bottom, end = top)
        }
        val margins = if (!graduated) emptyMap() else sides.associateWith { side ->
            val axis = yAxes.getValue(side)
            (axis.ticks.maxOfOrNull { text.width(it.label) } ?: 0f) + metrics.tickLength + metrics.gap * 2
        }
        val left = rect.left + (margins[Orient.LEFT] ?: metrics.gap)
        val right = rect.right - (margins[Orient.RIGHT] ?: metrics.gap * 2)
        val xAxis = axis(sharedPrepared, vertical = false, kind = xKind, start = left, end = right).let { whole ->
            // Enlarged over the values the whole axis covers, so that nothing jumps when it begins
            if (window.whole) whole else axis(sharedPrepared, vertical = false, kind = xKind, start = left, end = right, enlarged = whole)
        }
        val plot = DrawRect(left, top, right, bottom)
        plots.add(plot)

        // Behind the marks: the grid
        if (graduated) yAxes.forEach { (side, axis) ->
            val grid = prepared.firstOrNull { it.side == side }?.yDef?.axis?.grid ?: (side == Orient.LEFT && axis.kind != AxisKind.BAND)
            if (grid) axis.ticks.forEach { tick -> axis.number(tick.value)?.let { y ->
                shapes.add(DrawShape.Segment(DrawPoint(plot.left, y), DrawPoint(plot.right, y), DrawColor.Ink(InkLevel.FAINT), metrics.axisWidth, null))
            } }
        }
        if (graduated && prepared.firstOrNull()?.xDef?.axis?.grid == true) xAxis.ticks.forEach { tick -> xAxis.number(tick.value)?.let { x ->
            shapes.add(DrawShape.Segment(DrawPoint(x, plot.top), DrawPoint(x, plot.bottom), DrawColor.Ink(InkLevel.FAINT), metrics.axisWidth, null))
        } }

        // The marks, layer over layer, then the holes over them
        marksOver(plot) {
            prepared.filter { drawn(it.layer, cell) }.forEach { p ->
                val yAxis = yAxes[p.side] ?: yAxes.values.first()
                drawLayer(p, xAxis, yAxis, plot)
            }
            prepared.forEach { p -> drawHoles(p, xAxis, plot) }
        }

        // The axes over everything, their lines alone in a small chart
        shapes.add(DrawShape.Segment(DrawPoint(plot.left, plot.bottom), DrawPoint(plot.right, plot.bottom), DrawColor.Ink(InkLevel.MEDIUM), metrics.axisWidth, null))
        if (graduated) xAxis.ticks.forEach { tick ->
            val x = (if (xAxis.kind == AxisKind.BAND) xAxis.band?.center(categoryOf(xAxis, tick)) else xAxis.number(tick.value)) ?: return@forEach
            shapes.add(DrawShape.Segment(DrawPoint(x, plot.bottom), DrawPoint(x, plot.bottom + metrics.tickLength), DrawColor.Ink(InkLevel.MEDIUM), metrics.axisWidth, null))
            shapes.add(DrawShape.Label(tick.label, DrawPoint(x, plot.bottom + metrics.tickLength + metrics.gap), TextAnchor.MIDDLE, TextBaseline.TOP, DrawColor.Ink(InkLevel.MEDIUM)))
        }
        xTitle?.let {
            shapes.add(DrawShape.Label(it, DrawPoint((plot.left + plot.right) / 2, rect.bottom), TextAnchor.MIDDLE, TextBaseline.BOTTOM, DrawColor.Ink(InkLevel.STRONG)))
        }
        yAxes.forEach { (side, axis) ->
            val x = if (side == Orient.LEFT) plot.left else plot.right
            val outward = if (side == Orient.LEFT) -1 else 1
            shapes.add(DrawShape.Segment(DrawPoint(x, plot.top), DrawPoint(x, plot.bottom), DrawColor.Ink(InkLevel.MEDIUM), metrics.axisWidth, null))
            if (graduated) axis.ticks.forEach { tick ->
                val y = (if (axis.kind == AxisKind.BAND) axis.band?.center(categoryOf(axis, tick)) else axis.number(tick.value)) ?: return@forEach
                shapes.add(DrawShape.Segment(DrawPoint(x, y), DrawPoint(x + outward * metrics.tickLength, y), DrawColor.Ink(InkLevel.MEDIUM), metrics.axisWidth, null))
                shapes.add(DrawShape.Label(tick.label, DrawPoint(x + outward * (metrics.tickLength + metrics.gap), y),
                    if (side == Orient.LEFT) TextAnchor.END else TextAnchor.START, TextBaseline.MIDDLE, DrawColor.Ink(InkLevel.MEDIUM)))
            }
            yTitles[side]?.let { title ->
                shapes.add(DrawShape.Label(title, DrawPoint(if (side == Orient.LEFT) rect.left else rect.right, rect.top + metrics.gap),
                    if (side == Orient.LEFT) TextAnchor.START else TextAnchor.END, TextBaseline.TOP, DrawColor.Ink(InkLevel.STRONG)))
            }
        }
    }

    /** Whether [layer] is drawn in [cell]: a medium or a small chart leaves out the texts written over other marks. */
    private fun drawn(layer: Layer, cell: Cell): Boolean =
        detail == ChartDetail.WHOLE || layer.mark.type != MarkType.TEXT || cell.layers.all { it.layer.mark.type == MarkType.TEXT }

    /** A band axis's graduation carries its category as its value's index. */
    private fun categoryOf(axis: Axis, tick: Tick): String = axis.band?.categories?.getOrNull(tick.value.toInt()) ?: ""

    private fun kindOf(measures: List<Measure?>): AxisKind = when {
        measures.any { it == Measure.TEMPORAL } -> AxisKind.TIME
        measures.any { isBand(it) } -> AxisKind.BAND
        measures.any { it == Measure.QUANTITATIVE } -> AxisKind.LINEAR
        else -> AxisKind.BAND
    }

    /** An axis's title: its column's name with its unit, « Poids (kg) »; a share once normalized. */
    private fun yTitle(p: Prepared): String? {
        val field = p.yField ?: return null
        return if (p.stack == Stack.NORMALIZE && !p.horizontal) text.own("axis_share").format(field.displayName) else title(field)
    }

    private fun xTitleOf(prepared: List<Prepared>): String? {
        val p = prepared.firstOrNull { it.xField != null } ?: return null
        return if (p.stack == Stack.NORMALIZE && p.horizontal) text.own("axis_share").format(p.xField!!.displayName) else title(p.xField!!)
    }

    private fun title(field: FieldDefinition): String =
        (field.config?.get("unit") as? String)?.takeIf { it.isNotBlank() }?.let { "${field.displayName} ($it)" } ?: field.displayName

    /**
     * The scale of one axis from [start] to [end] pixels over the values [layers] put on it:
     * their categories in order, or their extent — the displayed period on a time axis, zero
     * included when the scale says so (Vega-Lite's default), fixed bounds when given, rounded to
     * graduations when nice.
     *
     * Its graduations: one per 40 dp on a vertical axis, 72 dp on a horizontal one. A horizontal axis's labels stand side by side, and grow with the size step
     * and Android's text size when the axis does not: as long as two neighbours would touch, the
     * axis is laid again with one graduation less, down to one.
     *
     * With [enlarged], the same axis whole, only the window's part of it stands between [start] and
     * [end]: its values and its categories are kept, the scale stretched beyond both.
     */
    private fun axis(layers: List<Prepared>, vertical: Boolean, kind: AxisKind, start: Float, end: Float, enlarged: Axis? = null): Axis {
        var count = ((abs(end - start)) / metrics.dp(if (vertical) 40f else 72f)).toInt().coerceAtLeast(2)
        while (true) {
            val axis = axisWith(layers, vertical, kind, start, end, count, enlarged)
            if (vertical || count <= 1 || labelsApart(axis)) return axis
            count--
        }
    }

    /** Whether no two neighbouring labels of a horizontal [axis] touch, centred under their graduations. */
    private fun labelsApart(axis: Axis): Boolean {
        val placed = axis.ticks.mapNotNull { tick ->
            val x = (if (axis.kind == AxisKind.BAND) axis.band?.center(categoryOf(axis, tick)) else axis.number(tick.value)) ?: return@mapNotNull null
            x to text.width(tick.label)
        }.sortedBy { it.first }
        return placed.zipWithNext().all { (a, b) -> b.first - a.first >= (a.second + b.second) / 2 + metrics.gap }
    }

    /** [axis] with [count] graduations at most. */
    private fun axisWith(layers: List<Prepared>, vertical: Boolean, kind: AxisKind, start: Float, end: Float, count: Int, enlarged: Axis?): Axis {
        // The pixels the whole axis takes, past both ends of what shows once enlarged
        val stretched = if (enlarged == null) end - start else (end - start) / window.span
        val first = if (enlarged == null) start else start - window.from * stretched
        val last = first + stretched
        fun defOf(p: Prepared) = if (vertical) p.yDef else p.xDef
        fun measureOf(p: Prepared) = if (vertical) p.yMeasure else p.xMeasure
        fun fieldOf(p: Prepared) = if (vertical) p.yField else p.xField
        val onAxis = layers.filter { defOf(it) != null }
        val field = onAxis.firstNotNullOfOrNull { fieldOf(it) }
        val normalized = onAxis.any { it.stack == Stack.NORMALIZE && it.horizontal != vertical }
        val axis = Axis(kind, field, normalized)
        val scale = onAxis.firstOrNull()?.let { defOf(it) }?.scale ?: ScaleDef()

        when (kind) {
            AxisKind.BAND -> {
                onAxis.forEach { p ->
                    val name = defOf(p)?.field ?: return@forEach
                    p.table.rows.forEach { row -> row.value(name)?.let { v -> ChartValues.category(v)?.let { axis.rawCategories.putIfAbsent(it, v) } } }
                }
                val ordered = onAxis.any { measureOf(it) == Measure.ORDINAL }
                val categories = ChartValues.categories(axis.rawCategories.keys.toList(), field, scale.domain, ordered).ifEmpty { listOf("") }
                val shown = if (scale.reverse) categories.reversed() else categories
                // Vertical bands read from the top down
                axis.band = if (vertical) BandScale(shown, end, start) else BandScale(shown, first, last)
                // A band's graduation holds its category's place among the bands
                axis.ticks = shown.mapIndexed { i, key ->
                    Tick(i.toDouble(), axis.rawCategories[key]?.let { raw -> field?.let { text.value(it, raw) } ?: key } ?: key)
                }.let { ticks ->
                    // Enlarged, thinned over what shows, by each category's own place: moved, the same ones keep their graduation
                    if (enlarged == null) thin(ticks, if (vertical) count * 2 else count)
                    else thin(ticks, ceil(count / window.span).toInt()).filter { axis.band!!.center(categoryOf(axis, it))!! in start..end }
                }
            }
            AxisKind.TIME, AxisKind.LINEAR -> {
                val values = onAxis.flatMap { p ->
                    p.rows.flatMap { placed ->
                        val stackedHere = p.horizontal != vertical
                        val ends = if (stackedHere) listOfNotNull(placed.from, placed.to) else emptyList()
                        val pos = ((if (vertical) placed.y else placed.x) as? Pos.Num)?.value
                        val second = if (vertical) placed.y2 else placed.x2
                        val span = if (!vertical) placed.row.span?.let { listOf(it.first.toDouble(), it.second.toDouble()) } ?: emptyList() else emptyList()
                        (if (ends.isNotEmpty()) ends else listOfNotNull(pos, second)) + span
                    }
                }
                val periodBounds = if (kind == AxisKind.TIME && !vertical) listOfNotNull(periodStart, periodEnd) else emptyList()
                val fixed = scale.domain?.mapNotNull { (it as? Number)?.toDouble() }?.takeIf { it.size == 2 }
                val zero = (scale.zero ?: (kind == AxisKind.LINEAR)) && kind == AxisKind.LINEAR
                var lo = (values + periodBounds + (if (zero) listOf(0.0) else emptyList())).minOrNull() ?: 0.0
                var hi = (values + periodBounds + (if (zero) listOf(0.0) else emptyList())).maxOrNull() ?: 1.0
                if (normalized) { lo = min(lo, 0.0); hi = max(hi, 1.0) }
                if (fixed != null) { lo = fixed[0]; hi = fixed[1]; axis.fixed = lo to hi }
                val whole = enlarged?.linear
                if (whole != null) {
                    // The graduations of what shows alone, over the scale of the whole
                    axis.linear = LinearScale(whole.min, whole.max, first, last, scale.reverse)
                    val (from, to) = if (scale.reverse) 1 - window.to to 1 - window.from else window.from to window.to
                    val low = whole.min + (whole.max - whole.min) * from
                    val high = whole.min + (whole.max - whole.min) * to
                    axis.ticks = if (kind == AxisKind.TIME) timeTicks(low, high, count) else numberTicks(low, high, count, field, normalized)
                    return axis
                }
                if (lo == hi) { lo -= if (lo == 0.0) 0.0 else abs(lo) * 0.1; hi += if (hi == 0.0) 1.0 else abs(hi) * 0.1 }
                axis.ticks = if (kind == AxisKind.TIME) timeTicks(lo, hi, count) else numberTicks(lo, hi, count, field, normalized)
                // A medium or a small chart rounds its scale as the opened one does, whatever few graduations it has room for
                val rounding = if (detail == ChartDetail.WHOLE || kind == AxisKind.TIME) axis.ticks else numberTicks(lo, hi, OPENED_GRADUATIONS, field, normalized)
                if (kind == AxisKind.LINEAR && scale.nice && fixed == null && rounding.size >= 2) {
                    val step = rounding[1].value - rounding[0].value
                    val (nlo, nhi) = ChartTicks.nice(lo, hi, step)
                    lo = nlo; hi = nhi
                    axis.ticks = numberTicks(lo, hi, count, field, normalized)
                }
                axis.linear = LinearScale(lo, hi, start, end, scale.reverse)
            }
        }
        return axis
    }

    /** Every other graduation, and so on, until they are no more than [count]. */
    private fun thin(ticks: List<Tick>, count: Int): List<Tick> {
        if (ticks.size <= count) return ticks
        val every = (ticks.size + count - 1) / count
        return ticks.filterIndexed { i, _ -> i % every == 0 }
    }

    /** The displayed period, which a time axis spans whatever its rows. */
    private var periodStart: Double? = null
    private var periodEnd: Double? = null

    private fun timeTicks(lo: Double, hi: Double, count: Int): List<Tick> {
        val step = ChartTicks.calendarStep(lo.toLong(), hi.toLong(), count)
        return ChartTicks.calendar(lo.toLong(), hi.toLong(), step, calendar).map { Tick(it.toDouble(), text.instant(it, step)) }
    }

    /** Graduations of a quantity, written as its field writes it: durations as durations, hours as hours, shares as percents. */
    private fun numberTicks(lo: Double, hi: Double, count: Int, field: FieldDefinition?, normalized: Boolean): List<Tick> {
        if (normalized) return ChartTicks.multiples(lo, hi, ChartTicks.numberStep(lo, hi, count.coerceAtMost(5)))
            .map { Tick(it, text.own("percent").format(text.number(it * 100, 0))) }
        return when (field?.type) {
            FieldType.DURATION -> {
                val step = ChartTicks.roundStep(hi - lo, count, ChartTicks.DURATION_STEPS).toDouble()
                ChartTicks.multiples(lo, hi, step).map { Tick(it, text.value(field, it.toLong())) }
            }
            FieldType.TIME -> {
                val step = ChartTicks.roundStep(hi - lo, count, ChartTicks.CLOCK_STEPS).toDouble()
                ChartTicks.multiples(lo, hi, step).map { m ->
                    val minutes = ((m.toLong() % 1440) + 1440) % 1440
                    Tick(m, text.value(field, "%02d:%02d".format(minutes / 60, minutes % 60)))
                }
            }
            else -> {
                val step = ChartTicks.numberStep(lo, hi, count)
                ChartTicks.multiples(lo, hi, step).map { Tick(it, text.number(it, ChartTicks.decimals(step))) }
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Marks
    // ---------------------------------------------------------------------------------------

    private fun drawLayer(p: Prepared, xAxis: Axis, yAxis: Axis, plot: DrawRect) {
        when (p.layer.mark.type) {
            MarkType.LINE, MarkType.AREA -> if (p.horizontal) drawBars(p, xAxis, yAxis, plot) else drawSeries(p, xAxis, yAxis, plot)
            MarkType.BAR, MarkType.RECT -> drawBars(p, xAxis, yAxis, plot)
            MarkType.POINT, MarkType.TEXT, MarkType.TICK -> drawPoints(p, xAxis, yAxis, plot)
            MarkType.ARC -> Unit
        }
    }

    /** Whether marks [step] apart are joined, no gap left between them: too thin for one in a medium or a small chart. */
    private fun joined(step: Float) = detail != ChartDetail.WHOLE && step < metrics.tight

    /** [from]..[to] each on a unit, so that what ends there and what starts there touch; a unit wide at least. */
    private fun touching(from: Float, to: Float): Pair<Float, Float> {
        val start = Math.round(from / metrics.unit) * metrics.unit
        return start to (Math.round(to / metrics.unit) * metrics.unit).coerceAtLeast(start + metrics.unit)
    }

    /** The width of a bar standing at an instant with no step of its own: the room between its neighbours. */
    private fun freeWidth(positions: List<Float>): Float {
        val gaps = positions.distinct().sorted().zipWithNext { a, b -> b - a }.filter { it > 0 }
        gaps.minOrNull()?.takeIf { joined(it) }?.let { return it.coerceAtLeast(metrics.dp(1f)) }
        return ((gaps.minOrNull() ?: metrics.maxBar) * 0.8f).coerceIn(metrics.minBar, metrics.maxBar)
    }

    /**
     * Where a row stands along an axis as an extent: its band, its step's span, or its point
     * widened to [free]. A [cell] of a grid of colours touches its neighbours in a medium or a small chart.
     */
    private fun extent(axis: Axis, pos: Pos?, second: Double?, span: Pair<Long, Long>?, free: Float, cell: Boolean = false): Pair<Float, Float>? = when {
        axis.kind == AxisKind.BAND -> {
            val band = axis.band ?: return null
            val key = (pos as? Pos.Cat)?.key ?: band.categories.firstOrNull() ?: return null
            band.bandStart(key)?.let {
                if (joined(if (cell) 0f else band.step)) (it - band.step * band.padding).let { start -> touching(start, start + band.step) }
                else metrics.across(it, it + band.bandwidth)
            }
        }
        span != null && axis.kind == AxisKind.TIME -> {
            val a = axis.number(span.first.toDouble()) ?: return null
            val b = axis.number((span.second + 1).toDouble()) ?: return null
            val inset = min(abs(b - a) * 0.1f, metrics.dp(2f))
            if (joined(if (cell) 0f else abs(b - a))) touching(min(a, b), max(a, b)) else metrics.across(min(a, b) + inset, max(a, b) - inset)
        }
        second != null && pos is Pos.Num -> {
            val a = axis.number(pos.value) ?: return null
            val b = axis.number(second) ?: return null
            min(a, b) to max(a, b)
        }
        pos is Pos.Num -> axis.number(pos.value)?.let { metrics.across(it - free / 2, it + free / 2) }
        else -> null
    }

    private fun drawBars(p: Prepared, xAxis: Axis, yAxis: Axis, plot: DrawRect) {
        val base = if (p.horizontal) xAxis else yAxis
        val cross = if (p.horizontal) yAxis else xAxis
        val cell = p.layer.mark.type == MarkType.RECT
        val free = freeWidth(p.rows.mapNotNull { r -> ((if (p.horizontal) r.y else r.x) as? Pos.Num)?.let { cross.number(it.value) } })
        p.rows.forEach { r ->
            if (r.failure != null) return@forEach
            val across = extent(cross, if (p.horizontal) r.y else r.x, if (p.horizontal) null else r.x2.takeIf { cell }, r.row.span, free, cell) ?: return@forEach
            val along: Pair<Float, Float> = if (r.from != null && r.to != null) {
                // The value passing fixed bounds is marked at the edge; a base below them starts at the edge
                if (!base.inside(r.to)) { beyond(p, r, base, across); return@forEach }
                val from = base.fixed?.let { (lo, hi) -> r.from.coerceIn(min(lo, hi), max(lo, hi)) } ?: r.from
                val a = base.number(from); val b = base.number(r.to)
                if (a == null || b == null) return@forEach
                min(a, b) to max(a, b)
            } else {
                // A rect on two bands, or on a band and a point
                extent(base, if (p.horizontal) r.x else r.y, if (p.horizontal) r.x2 else r.y2, null, free, cell) ?: return@forEach
            }
            val rect = if (p.horizontal) DrawRect(along.first, across.first, along.second, across.second)
                else DrawRect(across.first, along.first, across.second, along.second)
            shapes.add(DrawShape.Box(rect, colorOf(p, r.row), opacityOf(p, r.row)))
            hits.add(Hit(r.row, p.table.columns, area = rect))
        }
    }

    /** A value past fixed bounds: a mark at the edge it passes, never the value drawn against the edge. */
    private fun beyond(p: Prepared, r: Placed, base: Axis, across: Pair<Float, Float>) {
        val (edge, towardStart) = base.edge(r.to ?: return) ?: return
        val center = (across.first + across.second) / 2
        mark(p, r, if (p.horizontal) DrawPoint(edge, center) else DrawPoint(center, edge), towardStart)
    }

    /** The mark of a value past fixed bounds at [at], pointing [up], touched like the value. */
    private fun mark(p: Prepared, r: Placed, at: DrawPoint, up: Boolean) {
        shapes.add(DrawShape.Arrowhead(at, up, metrics.beyond, colorOf(p, r.row)))
        hits.add(Hit(r.row, p.table.columns, point = at))
    }

    /**
     * Lines and areas: a series per color, detail and dash, in the order of the horizontal axis. A
     * step without any entry is passed over, its neighbours joined; a value that failed otherwise
     * or an empty one breaks the series. Medium or small, a line is smoothed (Smoothing) where a
     * value between two others means something — not in stairs, nor along categories, nor fitted
     * already —, and bears no point but a value alone between two breaks, which no line would show.
     */
    private fun drawSeries(p: Prepared, xAxis: Axis, yAxis: Axis, plot: DrawRect) {
        val bySeries = p.rows.groupBy { colors.seriesKey(p.layer, it.row) }
        bySeries.values.sortedBy { rows -> colors.rank(p.layer, rows.first().row) }.forEach { rows ->
            val sorted = rows.sortedBy { r -> xAxis.position(r.x) ?: Float.MAX_VALUE }
            val runs = mutableListOf<MutableList<Pair<DrawPoint, Placed>>>()
            var current = mutableListOf<Pair<DrawPoint, Placed>>()
            val baselines = mutableListOf<MutableList<DrawPoint>>()
            var baseline = mutableListOf<DrawPoint>()
            fun cut() {
                if (current.isNotEmpty()) { runs.add(current); baselines.add(baseline) }
                current = mutableListOf(); baseline = mutableListOf()
            }
            sorted.forEach { r ->
                if (r.failure?.noEntry == true) return@forEach
                val x = xAxis.position(r.x)
                val value = r.to ?: (r.y as? Pos.Num)?.value
                if (r.failure != null || x == null || value == null) { cut(); return@forEach }
                // A fitted line leaves the fixed bounds without a mark: it has no value past them
                if (r.row.fitted != null && !((r.x as? Pos.Num)?.let { xAxis.inside(it.value) } ?: true && yAxis.inside(value))) { cut(); return@forEach }
                if (!yAxis.inside(value)) {
                    cut()
                    yAxis.edge(value)?.let { (edge, up) -> mark(p, r, DrawPoint(x, edge), up) }
                    return@forEach
                }
                val y = (if (r.y is Pos.Cat) yAxis.position(r.y) else yAxis.number(value)) ?: return@forEach
                current.add(DrawPoint(x, y) to r)
                val from = r.from ?: yAxis.linear?.let { max(it.min, min(it.max, 0.0)) } ?: 0.0
                baseline.add(DrawPoint(x, yAxis.number(from) ?: plot.bottom))
            }
            cut()
            runs.forEachIndexed { i, run ->
                val first = run.first().second.row
                val simpler = detail != ChartDetail.WHOLE && first.fitted == null
                val smooth = simpler && xAxis.kind != AxisKind.BAND && yAxis.kind != AxisKind.BAND && p.layer.mark.interpolate != Interpolate.STEP_AFTER
                fun shown(points: List<DrawPoint>) = if (smooth) Smoothing.of(points, metrics.smoothing).map { it.copy(y = it.y.coerceIn(plot.top, plot.bottom)) } else points
                val points = shown(run.map { it.first })
                val color = colorOf(p, first)
                if (p.layer.mark.type == MarkType.AREA) {
                    val steps = path(points, p.layer.mark.interpolate).toMutableList()
                    val back = shown(baselines[i]).reversed()
                    steps.addAll(path(back, p.layer.mark.interpolate).drop(1).let { rest -> listOf<PathStep>(PathStep.LineTo(back.first())) + rest })
                    steps.add(PathStep.Close)
                    shapes.add(DrawShape.Path(steps, color, opacityOf(p, first, default = 0.7f), 0f, null, filled = true))
                } else {
                    shapes.add(DrawShape.Path(path(points, p.layer.mark.interpolate), color, opacityOf(p, first),
                        p.layer.mark.strokeWidth?.let { metrics.dp(it) } ?: metrics.strokeWidth, dashOf(p, first), filled = false))
                }
                run.forEach { (point, r) ->
                    if (if (simpler) run.size == 1 else p.layer.mark.point && r.row.fitted == null) {
                        shapes.add(DrawShape.Symbol(point, metrics.dp(6f), SymbolShape.CIRCLE, colorOf(p, r.row), opacityOf(p, r.row), filled = true))
                    }
                    hits.add(Hit(r.row, p.table.columns, point = point))
                }
            }
        }
    }

    /** The steps drawing a line through [points]: straight, in stairs, or smoothed without overshooting. */
    private fun path(points: List<DrawPoint>, interpolate: Interpolate): List<PathStep> {
        if (points.isEmpty()) return emptyList()
        val steps = mutableListOf<PathStep>(PathStep.MoveTo(points.first()))
        when (interpolate) {
            Interpolate.LINEAR -> points.drop(1).forEach { steps.add(PathStep.LineTo(it)) }
            Interpolate.STEP_AFTER -> points.zipWithNext { a, b ->
                steps.add(PathStep.LineTo(DrawPoint(b.x, a.y)))
                steps.add(PathStep.LineTo(b))
            }
            Interpolate.MONOTONE -> steps.addAll(Monotone.curve(points))
        }
        return steps
    }

    private fun drawPoints(p: Prepared, xAxis: Axis, yAxis: Axis, plot: DrawRect) {
        val sizeDef = p.layer.channel(Channel.SIZE)
        val sizeField = sizeDef?.field?.let { p.table.columns[it] }
        val sizes = sizeField?.let { f -> p.table.rows.mapNotNull { ChartValues.number(f, it.value(sizeDef.field!!), calendar) } }
        p.rows.forEach { r ->
            if (r.failure != null) return@forEach
            val x = xAxis.position(r.x) ?: return@forEach
            val value = (r.y as? Pos.Num)?.value
            if (value != null && !yAxis.inside(value)) {
                yAxis.edge(value)?.let { (edge, up) -> mark(p, r, DrawPoint(x, edge), up) }
                return@forEach
            }
            val y = yAxis.position(r.y) ?: ((plot.top + plot.bottom) / 2)
            val point = DrawPoint(x, y)
            val color = colorOf(p, r.row)
            val opacity = opacityOf(p, r.row)
            when (p.layer.mark.type) {
                MarkType.POINT -> {
                    // Vega-Lite's size is an area in square pixels, 30 by default
                    val area = conditioned(p, Channel.SIZE, r.row) as? Float
                        ?: sizeField?.let { f -> ChartValues.number(f, r.row.value(sizeDef.field!!), calendar)?.let { v -> scaled(v, sizes!!, 20f, 400f) } }
                        ?: (sizeDef?.value as? Float) ?: p.layer.mark.size ?: 30f
                    val shape = shapeOf(p, r.row)
                    // Medium or small, smaller and pale: where they pile up, the cloud darkens
                    if (detail == ChartDetail.WHOLE) shapes.add(DrawShape.Symbol(point, metrics.dp(sqrt(area)), shape.symbol, color, opacity, p.layer.mark.filled ?: false))
                    else shapes.add(DrawShape.Symbol(point, metrics.dp((sqrt(area) * 0.6f).coerceAtLeast(2f)), shape.symbol, color, opacity * 0.5f, filled = true))
                }
                MarkType.TEXT -> {
                    val textDef = p.layer.channel(Channel.TEXT)
                    val raw = textDef?.field?.let { r.row.value(it) } ?: return@forEach
                    val shown = p.table.columns[textDef.field]?.let { text.value(it, raw) } ?: raw.toString()
                    shapes.add(DrawShape.Label(shown, point, TextAnchor.MIDDLE, TextBaseline.MIDDLE, color))
                }
                MarkType.TICK -> {
                    // Across the band it stands on, or short and level against two quantities
                    val vertical = yAxis.kind == AxisKind.BAND && xAxis.kind != AxisKind.BAND
                    val half = (if (vertical) yAxis.band?.bandwidth else xAxis.band?.bandwidth)?.let { it * 0.4f } ?: (metrics.tickMark / 2)
                    val width = p.layer.mark.strokeWidth?.let { metrics.dp(it) } ?: metrics.strokeWidth
                    shapes.add(if (vertical) DrawShape.Segment(DrawPoint(x, y - half), DrawPoint(x, y + half), color, width, null)
                        else DrawShape.Segment(DrawPoint(x - half, y), DrawPoint(x + half, y), color, width, null))
                }
                else -> Unit
            }
            hits.add(Hit(r.row, p.table.columns, point = point))
        }
    }

    /** [value] placed between [from] and [to] as it stands among [values]. */
    private fun scaled(value: Double, values: List<Double>, from: Float, to: Float): Float {
        val lo = values.minOrNull() ?: return from
        val hi = values.maxOrNull() ?: return to
        return if (hi == lo) (from + to) / 2 else (from + (to - from) * ((value - lo) / (hi - lo))).toFloat()
    }

    /**
     * A hole per row that could not be read, across the plot at its place, touched for its cause;
     * none for a step without entries on a line or an area, which passes over it (drawSeries).
     */
    private fun drawHoles(p: Prepared, xAxis: Axis, plot: DrawRect) {
        val passesOver = p.layer.mark.type == MarkType.LINE || p.layer.mark.type == MarkType.AREA
        p.rows.filter { it.failure != null && !(passesOver && it.failure.noEntry) }.forEach { r ->
            val (a, b) = extent(xAxis, r.x, null, r.row.span, metrics.holeWidth) ?: return@forEach
            val rect = DrawRect(a, plot.top, b, plot.bottom)
            shapes.add(DrawShape.Box(rect, DrawColor.Ink(InkLevel.MEDIUM), missing = true))
            hits.add(Hit(r.row, p.table.columns, area = rect))
        }
    }

    // ---------------------------------------------------------------------------------------
    // Arcs
    // ---------------------------------------------------------------------------------------

    /** Slices of a whole: the theta of each row piled round the circle, in the colors' order. */
    private fun drawArcs(cell: Cell, rect: DrawRect) {
        val center = DrawPoint((rect.left + rect.right) / 2, (rect.top + rect.bottom) / 2)
        val outer = min(rect.right - rect.left, rect.bottom - rect.top) / 2 - metrics.gap * 2
        cell.layers.filter { drawn(it.layer, cell) }.forEach { b ->
            val p = Prepared(b)
            val theta = b.layer.channel(Channel.THETA)?.field ?: return@forEach
            val thetaField = b.table.columns[theta] ?: return@forEach
            val radiusDef = b.layer.channel(Channel.RADIUS)
            val radiusField = radiusDef?.field?.let { b.table.columns[it] }
            val rows = b.table.rows.filter { it.failure(theta) == null }
                .sortedBy { colors.rank(b.layer, it) }
            val values = rows.map { ChartValues.number(thetaField, it.value(theta), calendar)?.coerceAtLeast(0.0) ?: 0.0 }
            val total = values.sum().takeIf { it > 0 } ?: return@forEach
            val radii = radiusField?.let { f -> rows.map { ChartValues.number(f, it.value(radiusDef.field!!), calendar) ?: 0.0 } }
            val maxRadius = radii?.maxOrNull()?.takeIf { it > 0 }
            var angle = 0f
            rows.forEachIndexed { i, row ->
                val sweep = (values[i] / total * 360).toFloat()
                val r = if (radii != null && maxRadius != null) (outer * sqrt(radii[i] / maxRadius)).toFloat() else outer
                val middle = Math.toRadians((angle + sweep / 2).toDouble())
                if (b.layer.mark.type == MarkType.ARC) {
                    shapes.add(DrawShape.Arc(center, 0f, r, angle, sweep, colorOf(p, row), opacityOf(p, row)))
                    val at = DrawPoint(center.x + (r * 0.6f * kotlin.math.sin(middle)).toFloat(), center.y - (r * 0.6f * kotlin.math.cos(middle)).toFloat())
                    hits.add(Hit(row, b.table.columns, point = at))
                } else {
                    val raw = b.layer.channel(Channel.TEXT)?.field?.let { row.value(it) }
                    val shown = raw?.let { v -> b.table.columns[b.layer.channel(Channel.TEXT)!!.field]?.let { text.value(it, v) } ?: v.toString() }
                    if (shown != null) {
                        val at = DrawPoint(center.x + (r * 0.75f * kotlin.math.sin(middle)).toFloat(), center.y - (r * 0.75f * kotlin.math.cos(middle)).toFloat())
                        shapes.add(DrawShape.Label(shown, at, TextAnchor.MIDDLE, TextBaseline.MIDDLE, DrawColor.Ink(InkLevel.STRONG)))
                    }
                }
                angle += sweep
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Colors, styles, conditions
    // ---------------------------------------------------------------------------------------

    /** The colors of the chart: each field colored keeps one color per category across every layer and view. */
    private inner class ColorScales(bound: List<Bound>) {
        private val categorical = HashMap<String, Map<String, TagColor>>()
        private val orders = HashMap<String, List<String>>()
        private val raw = HashMap<String, LinkedHashMap<String, Any>>()
        private val quantities = HashMap<String, Pair<Double, Double>>()

        init {
            bound.forEach { b ->
                val def = b.layer.channel(Channel.COLOR) ?: return@forEach
                val name = def.field ?: return@forEach
                val field = b.table.columns[name] ?: return@forEach
                val measure = def.type ?: ChartValues.measureOf(field)
                if (isBand(measure)) {
                    val seen = raw.getOrPut(name) { LinkedHashMap() }
                    b.table.rows.forEach { row -> row.value(name)?.let { v -> ChartValues.category(v)?.let { seen.putIfAbsent(it, v) } } }
                    val order = ChartValues.categories(seen.keys.toList(), field, def.scale.domain, measure == Measure.ORDINAL)
                    val optionColors = app.treelune.core.fields.ChoiceSettings.fromConfig(field.config).colors.takeIf { field.type.hasOptions } ?: emptyMap()
                    orders[name] = order
                    categorical[name] = order.mapIndexed { i, key -> key to (def.scale.range?.getOrNull(i) ?: optionColors[key] ?: PALETTE[i % PALETTE.size]) }.toMap()
                } else {
                    val values = b.table.rows.mapNotNull { ChartValues.number(field, it.value(name), calendar) }
                    if (values.isNotEmpty()) {
                        val (lo, hi) = quantities[name] ?: (values.min() to values.max())
                        quantities[name] = min(lo, values.min()) to max(hi, values.max())
                    }
                }
            }
            bound.forEach { b ->
                listOf(Channel.SHAPE, Channel.STROKE_DASH).forEach { channel ->
                    val def = b.layer.channel(channel) ?: return@forEach
                    val name = def.field ?: return@forEach
                    val field = b.table.columns[name] ?: return@forEach
                    val seen = raw.getOrPut(name) { LinkedHashMap() }
                    b.table.rows.forEach { row -> row.value(name)?.let { v -> ChartValues.category(v)?.let { seen.putIfAbsent(it, v) } } }
                    orders[name] = ChartValues.categories(seen.keys.toList(), field, def.scale.domain, false)
                }
            }
            // Once every layer has given its categories, a legend per field shown
            bound.forEach { b ->
                listOf(Channel.COLOR, Channel.SHAPE, Channel.STROKE_DASH).forEach { channel ->
                    val def = b.layer.channel(channel)?.takeIf { it.legend } ?: return@forEach
                    val name = def.field ?: return@forEach
                    val field = b.table.columns[name] ?: return@forEach
                    legendOf(b, def, name, field, if (channel == Channel.COLOR) def.type ?: ChartValues.measureOf(field) else Measure.NOMINAL, channel)
                }
            }
        }

        fun categories(field: String): List<String> = orders[field] ?: emptyList()
        fun color(field: String, category: String): TagColor? = categorical[field]?.get(category)
        fun quantity(field: String): Pair<Double, Double>? = quantities[field]
        fun rawOf(field: String, category: String): Any? = raw[field]?.get(category)

        /** A row's series in [layer]: the categories of its color, detail and dash. */
        fun seriesKey(layer: Layer, row: Row): String =
            listOf(Channel.COLOR, Channel.DETAIL, Channel.STROKE_DASH).joinToString("|") { c ->
                layer.channel(c)?.field?.let { ChartValues.category(row.value(it)) } ?: ""
            }

        /** Where a row's series comes in [layer]: its color's place among the colors, the uncolored last. */
        fun rank(layer: Layer, row: Row): Int {
            val field = layer.channel(Channel.COLOR)?.field ?: return Int.MAX_VALUE
            return ChartValues.category(row.value(field))?.let { categories(field).indexOf(it) }?.takeIf { it >= 0 } ?: Int.MAX_VALUE
        }
    }

    /** A legend at the bottom: a title, and a sample and a text per category or per end of a quantity. */
    private data class Legend(val title: String, val items: List<Pair<LegendSample, String>>)

    private sealed interface LegendSample {
        data class Square(val color: DrawColor) : LegendSample
        data class Line(val color: DrawColor, val dash: List<Float>?) : LegendSample
        data class Symbol(val color: DrawColor, val shape: Shape) : LegendSample
    }

    private fun ColorScales.legendOf(b: Bound, def: ChannelDef, name: String, field: FieldDefinition, measure: Measure, channel: Channel = Channel.COLOR) {
        val key = "${channel.key}:$name"
        if (key in legends) return
        val base = DrawColor.Palette(PALETTE[b.index % PALETTE.size])
        val items = if (channel == Channel.COLOR && !isBand(measure)) {
            val (lo, hi) = quantity(name) ?: return
            val (from, to) = ramp(def)
            listOf(LegendSample.Square(DrawColor.Mix(from, to, 0f)) to text.value(field, number(field, lo)),
                LegendSample.Square(DrawColor.Mix(from, to, 1f)) to text.value(field, number(field, hi)))
        } else categories(name).mapIndexed { i, category ->
            val label = rawOf(name, category)?.let { text.value(field, it) } ?: category
            val color = if (channel == Channel.COLOR) DrawColor.Palette(color(name, category) ?: PALETTE[i % PALETTE.size]) else base
            val sample = when {
                channel == Channel.SHAPE -> LegendSample.Symbol(color, Shape.entries[i % Shape.entries.size])
                channel == Channel.STROKE_DASH -> LegendSample.Line(color, DASHES[i % DASHES.size])
                b.layer.mark.type == MarkType.LINE -> LegendSample.Line(color, null)
                b.layer.mark.type == MarkType.POINT -> LegendSample.Symbol(color, b.layer.mark.shape ?: Shape.CIRCLE)
                else -> LegendSample.Square(color)
            }
            sample to label
        }
        legends[key] = Legend(title(field), items)
    }

    /** A number back in the stored form of [field], for its format: a duration's milliseconds are whole. */
    private fun number(field: FieldDefinition, value: Double): Any = when (field.type) {
        FieldType.DURATION, FieldType.DATETIME -> value.toLong()
        else -> value
    }

    private fun ramp(def: ChannelDef): Pair<TagColor, TagColor> =
        (def.scale.range?.getOrNull(0) ?: TagColor.GREY) to (def.scale.range?.getOrNull(1) ?: TagColor.BLUE)

    /** The height the legends take under the views, their gap included: laid once for their size alone. */
    private fun legendsHeight(width: Float): Float {
        val before = shapes.size
        val height = drawLegends(metrics.cellGap, width)
        while (shapes.size > before) shapes.removeAt(shapes.lastIndex)
        return height
    }

    /** The legends in rows at [top], wrapping at [width]; the height of the whole chart. */
    private fun drawLegends(top: Float, width: Float): Float {
        if (legends.isEmpty()) return top - metrics.cellGap
        var y = top
        val lineHeight = max(text.height, metrics.swatch) + metrics.gap
        legends.values.forEach { legend ->
            var x = 0f
            fun place(itemWidth: Float): DrawPoint {
                if (x > 0 && x + itemWidth > width) { x = 0f; y += lineHeight }
                return DrawPoint(x, y).also { x += itemWidth + metrics.gap * 3 }
            }
            val titleWidth = text.width(legend.title)
            val at = place(titleWidth)
            shapes.add(DrawShape.Label(legend.title, DrawPoint(at.x, at.y + lineHeight / 2), TextAnchor.START, TextBaseline.MIDDLE, DrawColor.Ink(InkLevel.STRONG)))
            legend.items.forEach { (sample, label) ->
                val itemAt = place(metrics.swatch + metrics.gap + text.width(label))
                val middle = itemAt.y + lineHeight / 2
                val s = metrics.swatch
                shapes.add(when (sample) {
                    is LegendSample.Square -> DrawShape.Box(DrawRect(itemAt.x, middle - s / 2, itemAt.x + s, middle + s / 2), sample.color, 1f)
                    is LegendSample.Line -> DrawShape.Segment(DrawPoint(itemAt.x, middle), DrawPoint(itemAt.x + s, middle), sample.color, metrics.strokeWidth, sample.dash?.map { metrics.dp(it) })
                    is LegendSample.Symbol -> DrawShape.Symbol(DrawPoint(itemAt.x + s / 2, middle), s * 0.8f, sample.shape.symbol, sample.color, 1f, true)
                })
                shapes.add(DrawShape.Label(label, DrawPoint(itemAt.x + s + metrics.gap, middle), TextAnchor.START, TextBaseline.MIDDLE, DrawColor.Ink(InkLevel.MEDIUM)))
            }
            y += lineHeight
        }
        return y
    }

    /** A row's color: its condition's when it holds, its category's, its quantity's, the value written, or its layer's own. */
    private fun colorOf(p: Prepared, row: Row): DrawColor {
        (conditioned(p, Channel.COLOR, row) as? TagColor)?.let { return DrawColor.Palette(it) }
        val def = p.layer.channel(Channel.COLOR)
        val name = def?.field
        if (name != null) {
            val field = p.table.columns[name]
            val measure = def.type ?: field?.let(ChartValues::measureOf)
            if (isBand(measure)) {
                val category = ChartValues.category(row.value(name))
                category?.let { colors.color(name, it) }?.let { return DrawColor.Palette(it) }
            } else if (field != null) {
                val value = ChartValues.number(field, row.value(name), calendar)
                val range = colors.quantity(name)
                if (value != null && range != null) {
                    val (from, to) = ramp(def)
                    val t = if (range.second == range.first) 1f else ((value - range.first) / (range.second - range.first)).toFloat()
                    return DrawColor.Mix(from, to, t)
                }
            }
        }
        (def?.value as? TagColor)?.let { return DrawColor.Palette(it) }
        return DrawColor.Palette(PALETTE[p.bound.index % PALETTE.size])
    }

    private fun opacityOf(p: Prepared, row: Row, default: Float = 1f): Float {
        (conditioned(p, Channel.OPACITY, row) as? Float)?.let { return it.coerceIn(0f, 1f) }
        val def = p.layer.channel(Channel.OPACITY)
        def?.field?.let { name ->
            val field = p.table.columns[name] ?: return@let
            val values = p.table.rows.mapNotNull { ChartValues.number(field, it.value(name), calendar) }
            ChartValues.number(field, row.value(name), calendar)?.let { return scaled(it, values, 0.25f, 1f) }
        }
        (def?.value as? Float)?.let { return it.coerceIn(0f, 1f) }
        return p.layer.mark.opacity?.coerceIn(0f, 1f) ?: default
    }

    private fun shapeOf(p: Prepared, row: Row): Shape {
        (conditioned(p, Channel.SHAPE, row) as? Shape)?.let { return it }
        val def = p.layer.channel(Channel.SHAPE)
        def?.field?.let { name ->
            val category = ChartValues.category(row.value(name)) ?: return@let
            val i = colors.categories(name).indexOf(category)
            if (i >= 0) return Shape.entries[i % Shape.entries.size]
        }
        return (def?.value as? Shape) ?: p.layer.mark.shape ?: Shape.CIRCLE
    }

    private fun dashOf(p: Prepared, row: Row): List<Float>? {
        val def = p.layer.channel(Channel.STROKE_DASH)
        def?.field?.let { name ->
            val category = ChartValues.category(row.value(name)) ?: return@let
            val i = colors.categories(name).indexOf(category)
            if (i >= 0) return DASHES[i % DASHES.size]?.map { metrics.dp(it) }
        }
        return p.layer.mark.strokeDash?.map { metrics.dp(it) }
    }

    /**
     * The value [channel]'s condition gives [row] when it holds on it, null otherwise: the
     * Condition brick, its fields the row's columns. A condition that cannot be judged (a value
     * missing) does not hold.
     */
    private fun conditioned(p: Prepared, channel: Channel, row: Row): Any? {
        val condition = p.layer.channel(channel)?.condition ?: return null
        return if (ChartConditions.holds(condition.test, row, p.table.columns, calendar, text::shared)) condition.value else null
    }

    companion object {
        /** About how many graduations a quantity has on the chart's own screen, upright on a phone. */
        private const val OPENED_GRADUATIONS = 4

        /** The palette's names a chart colors its series with, in turn, the most distinct first. */
        val PALETTE = listOf(TagColor.BLUE, TagColor.ORANGE, TagColor.GREEN, TagColor.PURPLE, TagColor.RED, TagColor.TEAL, TagColor.PINK, TagColor.YELLOW, TagColor.SKY, TagColor.BROWN, TagColor.LIME, TagColor.GREY)

        /** The dashes a strokeDash channel gives its categories in turn, in dp; the first solid. */
        val DASHES: List<List<Float>?> = listOf(null, listOf(6f, 4f), listOf(2f, 3f), listOf(8f, 3f, 2f, 3f))
    }
}

/**
 * A curve through points that never overshoots them (monotone cubic interpolation,
 * Fritsch–Carlson): a smoothed line that does not invent a peak between two measures.
 */
internal object Monotone {
    fun curve(points: List<DrawPoint>): List<PathStep> {
        val n = points.size
        if (n < 3) return points.drop(1).map { PathStep.LineTo(it) }
        val dx = (0 until n - 1).map { points[it + 1].x - points[it].x }
        val slopes = (0 until n - 1).map { if (dx[it] == 0f) 0f else (points[it + 1].y - points[it].y) / dx[it] }
        val tangents = FloatArray(n)
        tangents[0] = slopes[0]
        tangents[n - 1] = slopes[n - 2]
        for (i in 1 until n - 1) {
            tangents[i] = if (slopes[i - 1] * slopes[i] <= 0) 0f else (slopes[i - 1] + slopes[i]) / 2
        }
        for (i in 0 until n - 1) {
            if (slopes[i] == 0f) { tangents[i] = 0f; tangents[i + 1] = 0f; continue }
            val a = tangents[i] / slopes[i]
            val b = tangents[i + 1] / slopes[i]
            val h = a * a + b * b
            if (h > 9) {
                val t = 3 / sqrt(h)
                tangents[i] = t * a * slopes[i]
                tangents[i + 1] = t * b * slopes[i]
            }
        }
        return (0 until n - 1).map { i ->
            val p0 = points[i]; val p1 = points[i + 1]; val h = dx[i] / 3
            PathStep.CubicTo(DrawPoint(p0.x + h, p0.y + tangents[i] * h), DrawPoint(p1.x - h, p1.y - tangents[i + 1] * h), p1)
        }
    }
}

/**
 * A line made calmer, for a chart too small to tell its values apart: each point is moved up or
 * down onto the straight line that best follows those around it, the nearer the more they weigh.
 * How far it looks is a distance on the drawing, so the smoothing follows the room by itself:
 * points far apart stay where they are, points close together melt into their trend.
 */
internal object Smoothing {
    /** [points], in the order of their x, each followed with those within three times [reach] of it. */
    fun of(points: List<DrawPoint>, reach: Float): List<DrawPoint> {
        var first = 0
        return points.map { point ->
            while (point.x - points[first].x > reach * 3) first++
            var weights = 0.0; var xs = 0.0; var xxs = 0.0; var ys = 0.0; var xys = 0.0
            var i = first
            while (i < points.size && points[i].x - point.x <= reach * 3) {
                val x = ((points[i].x - point.x) / reach).toDouble()
                val y = (points[i].y - point.y).toDouble()
                val weight = kotlin.math.exp(-x * x / 2)
                weights += weight; xs += weight * x; xxs += weight * x * x; ys += weight * y; xys += weight * x * y
                i++
            }
            val spread = weights * xxs - xs * xs
            // Alone, or all at one x: no slope to follow
            val y = if (spread < 1e-6) ys / weights else (xxs * ys - xs * xys) / spread
            point.copy(y = (point.y + y).toFloat())
        }
    }
}
