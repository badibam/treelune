package app.treelune.tools.chart

import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.themes.TagColor
import app.treelune.core.drawing.DrawColor
import app.treelune.core.drawing.DrawShape
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * A chart laid out: stacked bars pile at each step, a value that could not be read is a hole
 * touched for its cause, a value past fixed bounds is marked at the edge, a pie's slices share
 * the circle; every mark is found again by a touch.
 */
class ChartSceneBuilderTest {

    private val zone = ZoneId.of("Europe/Paris")
    private fun day(d: Int) = LocalDateTime.of(2026, 9, d, 0, 0).atZone(zone).toInstant().toEpochMilli()

    private val text = object : ChartText {
        override fun width(text: String) = text.length * 7f
        override val height = 14f
        override fun value(field: FieldDefinition, value: Any) = value.toString()
        override fun instant(instant: Long, step: ChartTicks.CalendarStep) = instant.toString()
        override fun number(value: Double, decimals: Int) = "%.${decimals}f".format(value)
        override fun shared(key: String) = "$key %1\$s"
        override fun own(key: String) = "$key %1\$s"
    }

    private fun builder() = ChartSceneBuilder(ChartMetrics(1f), text, app.treelune.core.selection.TimeResolver(day(30), zone, 0, "monday"))
    private val timestamp = FieldDefinition("timestamp", "Day", null, FieldType.DATETIME, false, null)
    private fun numeric(name: String) = FieldDefinition(name, name, null, FieldType.NUMERIC, false, null)
    private val period = """"period": {"start": 0}"""

    private fun spec(layers: String) = ChartSpec.of(JSONObject("""{$period, "layer": [$layers]}"""), { it }, { it })

    /** Three days, each a step: two columns folded into kinds. */
    private fun kcal(failedOn: Int? = null) = ChartTable(
        mapOf("timestamp" to timestamp, "kind" to FieldDefinition("kind", "Kind", null, FieldType.CHOICE, false,
            mapOf("options" to listOf(mapOf("value" to "food"), mapOf("value" to "empty")))), "kcal" to numeric("kcal")),
        (1..3).flatMap { d ->
            val span = day(d) to day(d + 1) - 1
            listOf(
                Row(mapOf("timestamp" to Cell.Value(day(d)), "kind" to Cell.Value("food"),
                    "kcal" to if (d == failedOn) Cell.Failed("no entry", listOf("e$d")) else Cell.Value(1500.0)), span),
                Row(mapOf("timestamp" to Cell.Value(day(d)), "kind" to Cell.Value("empty"), "kcal" to Cell.Value(300.0)), span)
            )
        }
    )

    private val stackedBars = """{"source": "grid", "step": "day", "columns": [{"name": "a", "term": {"variable": "v", "value": "value"}}],
        "mark": {"type": "bar"}, "encoding": {"x": {"field": "timestamp"}, "y": {"field": "kcal", "stack": "zero"},
        "color": {"field": "kind", "scale": {"range": ["GREEN", "RED"]}}}}"""

    /** The marks: shapes in a color of the palette, the theme's inks being axes and texts. */
    private fun marks(layout: ChartLayout) = layout.drawing.shapes.filter { shape ->
        val color = when (shape) {
            is DrawShape.Box -> shape.color.takeIf { !shape.missing }
            is DrawShape.Path -> shape.color
            is DrawShape.Symbol -> shape.color
            is DrawShape.Arc -> shape.color
            else -> null
        }
        color is DrawColor.Palette || color is DrawColor.Mix
    }
    private fun labels(layout: ChartLayout) = layout.drawing.shapes.filterIsInstance<DrawShape.Label>().map { it.text }

    @Test
    fun `stacked bars pile at each step, each category in its color`() {
        val scene = builder().build(spec(stackedBars), listOf(kcal()), day(1) to day(4) - 1, 400f)
        // The bars, and the legend's two squares after them
        val bars = marks(scene).filterIsInstance<DrawShape.Box>().take(6)
        assertEquals(8, marks(scene).filterIsInstance<DrawShape.Box>().size)
        val (food, empty) = bars.take(2)
        assertEquals(DrawColor.Palette(TagColor.GREEN), food.color)
        assertEquals(DrawColor.Palette(TagColor.RED), empty.color)
        // The second sits on the first: its bottom is the first's top
        assertEquals(food.rect.top, empty.rect.bottom, 0.01f)
        assertEquals(food.rect.left, empty.rect.left, 0.01f)
        // Food's 1500 is five times empty's 300
        assertEquals(5f, (food.rect.bottom - food.rect.top) / (empty.rect.bottom - empty.rect.top), 0.01f)
        // Its legend names both kinds
        assertEquals(1, labels(scene).count { it == "food" })
        assertEquals(1, labels(scene).count { it == "empty" })
        // A touch on a bar finds its row
        val hit = scene.hitAt((food.rect.left + food.rect.right) / 2, (food.rect.top + food.rect.bottom) / 2, 24f)
        assertEquals("food", hit!!.row.value("kind"))
    }

    @Test
    fun `a point at the middle of its step stands over the middle of its bar, at its start without bandPosition`() {
        val table = ChartTable(mapOf("timestamp" to timestamp, "kcal" to numeric("kcal")),
            (1..3).map { d -> Row(mapOf("timestamp" to Cell.Value(day(d)), "kcal" to Cell.Value(1500.0)), day(d) to day(d + 1) - 1) })
        fun layers(band: String) = """{"source": "grid", "step": "day", "columns": [{"name": "a", "term": {"variable": "v", "value": "value"}}],
            "mark": {"type": "bar"}, "encoding": {"x": {"field": "timestamp", "type": "temporal"}, "y": {"field": "kcal"}, "color": {"value": "GREEN"}}},
            {"source": "grid", "step": "day", "columns": [{"name": "a", "term": {"variable": "v", "value": "value"}}],
            "mark": {"type": "point"}, "encoding": {"x": {"field": "timestamp", "type": "temporal"$band}, "y": {"field": "kcal"}, "color": {"value": "RED"}}}"""
        fun placed(band: String): Pair<List<DrawShape.Box>, List<DrawShape.Symbol>> {
            val marks = marks(builder().build(spec(layers(band)), listOf(table, table), day(1) to day(4) - 1, 400f))
            return marks.filterIsInstance<DrawShape.Box>() to marks.filterIsInstance<DrawShape.Symbol>()
        }
        val (bars, middle) = placed(""", "bandPosition": 0.5""")
        bars.zip(middle).forEach { (bar, point) -> assertEquals((bar.rect.left + bar.rect.right) / 2, point.center.x, 1f) }
        // Without it, at the step's start: halfway between the middles of the day before and its own
        val (_, start) = placed("")
        (1 until start.size).forEach { i -> assertEquals((middle[i - 1].center.x + middle[i].center.x) / 2, start[i].center.x, 1f) }
    }

    @Test
    fun `a condition's today is the user's day, still the day before past midnight`() {
        // Shown on the 3rd at 1:00, days starting at 4:00: today began on the 2nd at 4:00
        val calendar = app.treelune.core.selection.TimeResolver(day(3) + 3_600_000L, zone, 4, "monday")
        val builder = ChartSceneBuilder(ChartMetrics(1f), text, calendar)
        val table = ChartTable(mapOf("timestamp" to timestamp, "kcal" to numeric("kcal")),
            listOf(1, 2).map { d -> Row(mapOf("timestamp" to Cell.Value(day(d) + 12 * 3_600_000L), "kcal" to Cell.Value(1500.0)), day(d) to day(d + 1) - 1) })
        val today = """{"constant": {"relative": {"unit": "DAY", "offset": 0, "edge": "START"}}}"""
        val layer = """{"source": "grid", "step": "day", "columns": [{"name": "a", "term": {"variable": "v", "value": "value"}}],
            "mark": {"type": "bar"}, "encoding": {"x": {"field": "timestamp"}, "y": {"field": "kcal"},
            "color": {"value": "GREEN", "condition": {"test": {"left": {"field": "timestamp"}, "op": ">=", "right": $today}, "value": "RED"}}}}"""
        val bars = marks(builder.build(spec(layer), listOf(table), day(1) to day(3) - 1, 400f)).filterIsInstance<DrawShape.Box>()
        assertEquals(listOf(DrawColor.Palette(TagColor.GREEN), DrawColor.Palette(TagColor.RED)), bars.sortedBy { it.rect.left }.map { it.color })
    }

    @Test
    fun `a value that could not be read is a hole, touched for its cause`() {
        val scene = builder().build(spec(stackedBars), listOf(kcal(failedOn = 2)), day(1) to day(4) - 1, 400f)
        val hole = scene.drawing.shapes.filterIsInstance<DrawShape.Box>().single { it.missing }
        val hit = scene.hitAt((hole.rect.left + hole.rect.right) / 2, hole.rect.top + 2, 24f)
        assertEquals("no entry", hit!!.row.failure("kcal")!!.message)
        // Not drawn as a bar: five of the six remain, beside the legend's two squares
        assertEquals(7, marks(scene).filterIsInstance<DrawShape.Box>().size)
    }

    @Test
    fun `a value past fixed bounds is marked at the edge it passes, not drawn against it`() {
        val weight = ChartTable(mapOf("timestamp" to timestamp, "w" to numeric("w")), listOf(
            Row(mapOf("timestamp" to Cell.Value(day(1)), "w" to Cell.Value(72.0))),
            Row(mapOf("timestamp" to Cell.Value(day(2)), "w" to Cell.Value(95.0))),
            Row(mapOf("timestamp" to Cell.Value(day(3)), "w" to Cell.Value(71.0)))
        ))
        val layer = """{"source": "entries", "selection": {"target": {"kind": "TOOL_INSTANCE", "id": "t"}}, "mark": {"type": "point"},
            "encoding": {"x": {"field": "timestamp"}, "y": {"field": "w", "scale": {"domain": [60, 80]}}}}"""
        val scene = builder().build(spec(layer), listOf(weight), day(1) to day(3), 400f)
        assertEquals(2, marks(scene).filterIsInstance<DrawShape.Symbol>().size)
        val beyond = scene.drawing.shapes.filterIsInstance<DrawShape.Arrowhead>().single()
        assertTrue(beyond.up)
        // The bound passed: the top of the plot, where 80 stands
        val top = scene.drawing.shapes.filterIsInstance<DrawShape.Label>().single { it.text == "80" }.at.y
        assertEquals(top, beyond.at.y, 0.01f)
    }

    @Test
    fun `a line breaks where a value is missing`() {
        val table = ChartTable(mapOf("timestamp" to timestamp, "w" to numeric("w")), (1..5).map { d ->
            Row(mapOf("timestamp" to Cell.Value(day(d)), "w" to Cell.Value(if (d == 3) null else 70.0 + d)))
        })
        val layer = """{"source": "entries", "selection": {"target": {"kind": "TOOL_INSTANCE", "id": "t"}}, "mark": {"type": "line"},
            "encoding": {"x": {"field": "timestamp"}, "y": {"field": "w", "scale": {"zero": false}}}}"""
        val scene = builder().build(spec(layer), listOf(table), day(1) to day(5), 400f)
        assertEquals(2, marks(scene).filterIsInstance<DrawShape.Path>().size)
    }

    @Test
    fun `a line passes over a step without entries, and breaks on a value that failed otherwise`() {
        fun scene(failed: Cell.Failed): ChartLayout {
            val table = ChartTable(mapOf("timestamp" to timestamp, "w" to numeric("w")), (1..5).map { d ->
                Row(mapOf("timestamp" to Cell.Value(day(d)), "w" to if (d == 3) failed else Cell.Value(70.0 + d)))
            })
            val layer = """{"source": "grid", "step": "day", "columns": [{"name": "w", "term": {"variable": "v", "value": "value"}}], "mark": {"type": "line", "point": true},
                "encoding": {"x": {"field": "timestamp"}, "y": {"field": "w", "scale": {"zero": false}}}}"""
            return builder().build(spec(layer), listOf(table), day(1) to day(5), 400f)
        }
        val passedOver = scene(Cell.Failed("no entry", emptyList(), noEntry = true))
        val joined = marks(passedOver)
        assertEquals(1, joined.filterIsInstance<DrawShape.Path>().size)
        // No point and no hole stand on the step passed over
        assertEquals(4, joined.filterIsInstance<DrawShape.Symbol>().size)
        assertTrue(passedOver.drawing.shapes.filterIsInstance<DrawShape.Box>().none { it.missing })
        val failed = scene(Cell.Failed("no value", listOf("e3")))
        assertEquals(2, marks(failed).filterIsInstance<DrawShape.Path>().size)
        assertEquals(1, failed.drawing.shapes.filterIsInstance<DrawShape.Box>().count { it.missing })
    }

    @Test
    fun `a pie's slices share the circle in the colors' order`() {
        val table = ChartTable(mapOf("macro" to FieldDefinition("macro", "Macro", null, FieldType.TEXT, false, null), "g" to numeric("g")), listOf(
            Row(mapOf("macro" to Cell.Value("prot"), "g" to Cell.Value(100.0))),
            Row(mapOf("macro" to Cell.Value("carb"), "g" to Cell.Value(300.0)))
        ))
        val layer = """{"source": "entries", "selection": {"target": {"kind": "TOOL_INSTANCE", "id": "t"}}, "mark": {"type": "arc"},
            "encoding": {"theta": {"field": "g"}, "color": {"field": "macro"}}}"""
        val scene = builder().build(spec(layer), listOf(table), null to null, 400f)
        val arcs = marks(scene).filterIsInstance<DrawShape.Arc>()
        assertEquals(listOf(90f, 270f), arcs.map { it.sweep })
        assertEquals(90f, arcs[1].start, 0.01f)
        assertNotNull(scene.hitAt(arcs[0].center.x + 30f, arcs[0].center.y - 60f, 40f))
        assertNull(scene.hitAt(0f, scene.drawing.height, 1f))
    }

    private fun axisLines(layout: ChartLayout) = layout.drawing.shapes.filterIsInstance<DrawShape.Segment>().filter { it.color == DrawColor.Ink(app.treelune.core.drawing.InkLevel.MEDIUM) }

    @Test
    fun `what a chart shows follows the cells its drawing has`() {
        assertEquals(ChartDetail.SMALL, ChartDetail.of(2, 2))
        assertEquals(ChartDetail.SMALL, ChartDetail.of(3, 5))
        assertEquals(ChartDetail.SMALL, ChartDetail.of(4, 1))
        assertEquals(ChartDetail.MEDIUM, ChartDetail.of(4, 2))
        assertEquals(ChartDetail.WHOLE, ChartDetail.of(4, 3))
        assertEquals(ChartDetail.WHOLE, ChartDetail.of(4, null))
    }

    @Test
    fun `a small chart draws its marks and the lines of its axes, not a word`() {
        val layout = builder().build(spec(stackedBars), listOf(kcal()), day(1) to day(4) - 1, 400f, ChartDetail.SMALL, height = 60f)
        assertEquals(60f, layout.drawing.height, 0.01f)
        assertEquals(6, marks(layout).filterIsInstance<DrawShape.Box>().size)
        assertTrue(labels(layout).isEmpty())
        // One under, one beside, and no graduation on them
        assertEquals(2, axisLines(layout).size)
    }

    @Test
    fun `a medium chart keeps the figures of its axes, without titles nor legend`() {
        val layout = builder().build(spec(stackedBars), listOf(kcal()), day(1) to day(4) - 1, 400f, ChartDetail.MEDIUM, height = 180f)
        assertTrue("food" !in labels(layout) && "kcal" !in labels(layout))
        assertTrue(left(layout).size in 2..5)
        assertTrue(layout.drawing.shapes.filterIsInstance<DrawShape.Label>().any { it.anchor == app.treelune.core.drawing.TextAnchor.MIDDLE })
    }

    @Test
    fun `a tile holds as many views as stand in it, and says how many are left out`() {
        val views = ChartSpec.of(JSONObject("""{$period, "composition": "vconcat", "vconcat": [${listOf("A", "B", "C", "D").joinToString { """{"title": "$it", "layer": [$stackedBars]}""" }}]}"""), { it }, { it })
        fun small(height: Float) = builder().build(views, List(4) { kcal() }, day(1) to day(4) - 1, 200f, ChartDetail.SMALL, height = height)
        assertEquals(4, small(200f).plots.size)
        assertTrue(labels(small(200f)).isEmpty())
        val cut = small(120f)
        assertEquals(2, cut.plots.size)
        assertEquals(listOf("tile_more 2"), labels(cut))
        assertEquals(120f, cut.drawing.height, 0.01f)
        // Whole in a tile of a set size: nothing past its height either
        val whole = builder().build(views, List(4) { kcal() }, day(1) to day(4) - 1, 400f, height = 320f, bounded = true)
        assertEquals(320f, whole.drawing.height, 0.01f)
        assertTrue(whole.plots.size in 1..3 && "A" in labels(whole) && "food" in labels(whole))
    }

    /** A weight a day, zigzagging by [swing] about 70. */
    private fun weights(days: Int, swing: Double, missing: Set<Int> = emptySet()) = ChartTable(mapOf("timestamp" to timestamp, "w" to numeric("w")), (0 until days).map { d ->
        Row(mapOf("timestamp" to Cell.Value(day(1) + d * 86_400_000L), "w" to Cell.Value(if (d in missing) null else 70.0 + if (d % 2 == 0) swing else -swing)))
    })
    private fun weightLine(mark: String) = """{"source": "entries", "selection": {"target": {"kind": "TOOL_INSTANCE", "id": "t"}}, "mark": $mark,
        "encoding": {"x": {"field": "timestamp"}, "y": {"field": "w", "scale": {"domain": [60, 80]}}}}"""

    /** The heights a line passes through. */
    private fun heights(layout: ChartLayout) = marks(layout).filterIsInstance<DrawShape.Path>().single().steps.mapNotNull {
        when (it) { is app.treelune.core.drawing.PathStep.MoveTo -> it.to.y; is app.treelune.core.drawing.PathStep.LineTo -> it.to.y; else -> null }
    }
    private fun swing(layout: ChartLayout) = heights(layout).drop(3).dropLast(3).let { it.max() - it.min() }

    @Test
    fun `a small line has no point, is smoothed where its values crowd, and stays as it is where they do not`() {
        fun drawn(days: Int, detail: ChartDetail, mark: String = """{"type": "line", "point": true}""") =
            builder().build(spec(weightLine(mark)), listOf(weights(days, 5.0)), day(1) to day(1) + days * 86_400_000L, 200f, detail, height = 200f)
        assertTrue(marks(drawn(60, ChartDetail.SMALL)).none { it is DrawShape.Symbol })
        assertTrue("60 values still zigzag", swing(drawn(60, ChartDetail.SMALL)) < 10f)
        val week = drawn(8, ChartDetail.SMALL)
        assertEquals("8 values moved", week.plots.single().let { (it.bottom - it.top) / 2 }, swing(week), 0.5f)
        // In stairs, nothing between two levels: never smoothed
        assertTrue(swing(drawn(60, ChartDetail.SMALL, """{"type": "line", "interpolate": "step-after"}""")) > 50f)
        // Opened, every value and its point
        assertEquals(60, marks(builder().build(spec(weightLine("""{"type": "line", "point": true}""")), listOf(weights(60, 5.0)), day(1) to day(1) + 60 * 86_400_000L, 200f)).count { it is DrawShape.Symbol })
    }

    @Test
    fun `a value alone between two breaks keeps its point in a small line`() {
        val layout = builder().build(spec(weightLine("""{"type": "line"}""")), listOf(weights(9, 0.0, missing = setOf(3, 5))), day(1) to day(10), 200f, ChartDetail.SMALL, height = 100f)
        assertEquals(1, marks(layout).count { it is DrawShape.Symbol })
    }

    @Test
    fun `thin bars join in a small chart, and part again with room`() {
        fun gaps(width: Float) = marks(builder().build(spec(monthBars), listOf(month), day(1) to day(30) - 1, width, ChartDetail.SMALL, height = 100f))
            .filterIsInstance<DrawShape.Box>().also { assertEquals(29, it.size) }.zipWithNext { a, b -> b.rect.left - a.rect.right }
        assertTrue(gaps(120f).all { it == 0f })
        assertTrue(gaps(400f).all { it > 0f })
    }

    @Test
    fun `a small cloud keeps all its points, smaller and paler`() {
        fun points(detail: ChartDetail) = marks(builder().build(spec(weightLine("""{"type": "point"}""")), listOf(weights(30, 5.0)), day(1) to day(30), 200f, detail,
            height = 150f)).filterIsInstance<DrawShape.Symbol>()
        val small = points(ChartDetail.SMALL)
        val whole = points(ChartDetail.WHOLE)
        assertEquals(whole.size, small.size)
        assertTrue(small.first().size < whole.first().size && small.first().opacity < whole.first().opacity)
    }

    @Test
    fun `texts over other marks go in a small chart, and stay where they are all there is`() {
        val texts = weightLine("""{"type": "text"}""").replace(""""x":""", """"text": {"field": "w"}, "x":""")
        fun small(vararg layers: String) = labels(builder().build(spec(layers.joinToString()), layers.map { weights(4, 1.0) }, day(1) to day(5), 200f, ChartDetail.SMALL, height = 100f))
        assertTrue(small(weightLine("""{"type": "line"}"""), texts).isEmpty())
        assertEquals(4, small(texts).size)
    }

    @Test
    fun `the dates under the axis never touch, however wide their labels`() {
        // A label is an instant's 13 figures, 91 px: one graduation per 72 px would overlap them
        val table = ChartTable(mapOf("timestamp" to timestamp, "kcal" to numeric("kcal")),
            (1..29).map { d -> Row(mapOf("timestamp" to Cell.Value(day(d)), "kcal" to Cell.Value(1500.0)), day(d) to day(d + 1) - 1) })
        val layer = """{"source": "grid", "step": "day", "columns": [{"name": "a", "term": {"variable": "v", "value": "value"}}],
            "mark": {"type": "bar"}, "encoding": {"x": {"field": "timestamp"}, "y": {"field": "kcal"}}}"""
        val scene = builder().build(spec(layer), listOf(table), day(1) to day(30) - 1, 400f)
        val dates = scene.drawing.shapes.filterIsInstance<DrawShape.Label>()
            .filter { it.anchor == app.treelune.core.drawing.TextAnchor.MIDDLE && it.text.toLongOrNull() != null }
            .sortedBy { it.at.x }
        assertTrue(dates.size >= 2)
        dates.zipWithNext().forEach { (a, b) ->
            assertTrue("${a.text} at ${a.at.x} touches ${b.text} at ${b.at.x}", b.at.x - a.at.x >= (text.width(a.text) + text.width(b.text)) / 2)
        }
    }

    /** Twenty-nine days, a bar each, their amounts growing. */
    private val month = ChartTable(mapOf("timestamp" to timestamp, "kcal" to numeric("kcal")),
        (1..29).map { d -> Row(mapOf("timestamp" to Cell.Value(day(d)), "kcal" to Cell.Value(100.0 * d)), day(d) to day(d + 1) - 1) })
    private val monthBars = """{"source": "grid", "step": "day", "columns": [{"name": "a", "term": {"variable": "v", "value": "value"}}],
        "mark": {"type": "bar"}, "encoding": {"x": {"field": "timestamp"}, "y": {"field": "kcal"}}}"""

    private fun monthly(window: ChartWindow, height: Float? = null) =
        builder().build(spec(monthBars), listOf(month), day(1) to day(30) - 1, 400f, height = height, window = window)

    private fun left(layout: ChartLayout) = layout.drawing.shapes.filterIsInstance<DrawShape.Label>()
        .filter { it.anchor == app.treelune.core.drawing.TextAnchor.END }.map { it.text to it.at.y }

    @Test
    fun `enlarged, only the days that show are drawn, wider, on the same vertical axis`() {
        val whole = monthly(ChartWindow())
        val close = monthly(ChartWindow(0.5f, 0.75f))
        val bars = marks(close).filterIsInstance<DrawShape.Box>()
        assertTrue("${bars.size} bars", bars.size in 7..9)
        assertTrue(bars[1].rect.let { it.right - it.left } > 3 * marks(whole).filterIsInstance<DrawShape.Box>()[1].rect.let { it.right - it.left })
        assertEquals("the vertical axis moved", left(whole), left(close))
    }

    @Test
    fun `enlarged, the marks are cut at the plot's sides, in the drawing and under the finger`() {
        val close = monthly(ChartWindow(0.51f, 0.74f))
        val plot = close.plots.single()
        val cut = close.pieces.single { it.clip != null }
        assertEquals(plot.left to plot.right, cut.clip)
        assertTrue("a mark outside the piece that is cut", close.pieces.filter { it.clip == null }.none { piece -> piece.drawing.shapes.any { it is DrawShape.Box } })
        assertTrue(close.hits.isNotEmpty() && close.hits.all { it.area!!.left >= plot.left && it.area!!.right <= plot.right })
        // Whole, one drawing as ever
        assertEquals(1, monthly(ChartWindow()).pieces.size)
    }

    @Test
    fun `enlarged, its dates are those of what shows`() {
        val close = monthly(ChartWindow(0.5f, 0.75f))
        val plot = close.plots.single()
        val dates = close.drawing.shapes.filterIsInstance<DrawShape.Label>().filter { it.text.toLongOrNull()?.let { t -> t > day(1) } == true && it.anchor == app.treelune.core.drawing.TextAnchor.MIDDLE }
        assertTrue(dates.isNotEmpty() && dates.all { it.at.x in plot.left - 0.5f..plot.right + 0.5f })
    }

    @Test
    fun `categories enlarged keep to the plot too`() {
        val table = ChartTable(mapOf("kind" to FieldDefinition("kind", "Kind", null, FieldType.TEXT, false, null), "kcal" to numeric("kcal")),
            (1..20).map { Row(mapOf("kind" to Cell.Value("k$it"), "kcal" to Cell.Value(10.0 * it)), null) })
        val layer = """{"source": "grid", "step": "day", "columns": [{"name": "a", "term": {"variable": "v", "value": "value"}}],
            "mark": {"type": "bar"}, "encoding": {"x": {"field": "kind"}, "y": {"field": "kcal"}}}"""
        val close = builder().build(spec(layer), listOf(table), day(1) to day(4) - 1, 400f, window = ChartWindow(0f, 0.25f))
        assertEquals(5, marks(close).filterIsInstance<DrawShape.Box>().size)
        assertTrue("k20" !in labels(close) && labels(close).any { it.startsWith("k") && it.drop(1).toIntOrNull() in 1..5 })
    }

    @Test
    fun `a whole chart fills the height it is given, its legend included`() {
        val filled = builder().build(spec(stackedBars), listOf(kcal()), day(1) to day(4) - 1, 400f, height = 700f)
        assertEquals(700f, filled.drawing.height, 1f)
        assertTrue("food" in labels(filled))
    }

    @Test
    fun `views side by side go under one another where they would be too narrow`() {
        val views = ChartSpec.of(JSONObject("""{$period, "composition": "hconcat", "hconcat": [{"title": "A", "layer": [$stackedBars]}, {"title": "B", "layer": [$stackedBars]}]}"""), { it }, { it })
        fun titles(width: Float) = builder().build(views, listOf(kcal(), kcal()), day(1) to day(4) - 1, width).drawing.shapes.filterIsInstance<DrawShape.Label>().filter { it.text == "A" || it.text == "B" }.map { it.at.y }
        assertEquals("side by side", 1, titles(360f).distinct().size)
        assertEquals("one under the other", 2, titles(150f).distinct().size)
    }
}
