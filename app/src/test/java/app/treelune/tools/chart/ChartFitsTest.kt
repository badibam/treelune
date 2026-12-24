package app.treelune.tools.chart

import app.treelune.core.drawing.DrawColor
import app.treelune.core.drawing.DrawShape
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fitting.FitResult
import app.treelune.core.selection.TimeResolver
import app.treelune.core.themes.TagColor
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * The line fitted to a chart's points: one per category, prolonged as far as asked with the axis
 * following, its pace read by a length of time that suits the points, the lines not drawn said,
 * and on the config, the layer the form adds, already filled in.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChartFitsTest {

    private val zone = ZoneId.of("Europe/Paris")
    private fun day(d: Int) = LocalDateTime.of(2026, 9, 1, 0, 0).plusDays(d - 1L).atZone(zone).toInstant().toEpochMilli()
    private val calendar = TimeResolver(day(30), zone, 0, "monday")
    private val text = object : ChartText {
        override fun width(text: String) = text.length * 7f
        override val height = 14f
        override fun value(field: FieldDefinition, value: Any) = value.toString()
        override fun instant(instant: Long, step: ChartTicks.CalendarStep) = instant.toString()
        override fun number(value: Double, decimals: Int) = "%.${decimals}f".format(value)
        override fun shared(key: String) = key
        override fun own(key: String) = key
    }

    private fun field(name: String, type: FieldType, config: Map<String, Any>? = null) = FieldDefinition(name, name, null, type, false, config)
    private val columns = mapOf("timestamp" to field("timestamp", FieldType.DATETIME), "kg" to field("kg", FieldType.NUMERIC, mapOf("decimals" to 1, "unit" to "kg")),
        "who" to field("who", FieldType.TEXT), "date" to field("date", FieldType.DATE), "mood" to field("mood", FieldType.SCALE, mapOf("min" to 1, "max" to 5)))
    private fun row(d: Int, kg: Double?, who: String = "a") = Row(mapOf("timestamp" to Cell.Value(day(d)), "kg" to Cell.Value(kg), "who" to Cell.Value(who)))
    private fun fitted(rows: List<Row>, fit: Transform.Fit, band: Float? = null, facet: String? = null) = ChartFits.fitted(ChartTable(columns, rows), fit, band, facet, calendar)
    private val straight = Transform.Fit("kg", "timestamp")

    private val selection = """"source": "entries", "selection": {"target": {"kind": "TOOL_INSTANCE", "id": "t"}}"""
    private fun points(color: String = "") = """{$selection, "mark": {"type": "point"}, "encoding": {"x": {"field": "timestamp"}, "y": {"field": "kg", "scale": {"zero": false}}$color}}"""
    private fun config(vararg layers: String) = JSONObject("""{"period": {"start": 0}, "layer": [${layers.joinToString()}]}""")
    private fun spec(config: JSONObject) = ChartSpec.of(config, { it }, { "$it %1\$s %2\$s %3\$s" })

    @Test
    fun `a line goes from the first point to the last, or as far as asked`() {
        val rows = (1..10).map { row(it, 80 - 0.1 * it) } + row(11, null)
        val places = fitted(rows, straight).rows.map { it.fitted!! }
        assertEquals(day(1).toDouble(), places.first().x, 1.0)
        assertEquals(day(10).toDouble(), places.last().x, 1.0)
        assertEquals(79.0, places.last().y, 1e-6)
        val until = fitted(rows, straight.copy(extentDate = app.treelune.core.selection.TimePoint.Fixed(day(21)))).rows.last()
        assertEquals(77.9, until.value("kg") as Double, 1e-6)
        // Three months after the moment the chart is shown
        val shift = app.treelune.core.selection.TimePoint.Shift(app.treelune.core.selection.ShiftUnit.MONTH, 3)
        assertEquals(calendar.instant(shift), fitted(rows, straight.copy(extentDate = shift)).rows.last().value("timestamp"))
    }

    @Test
    fun `each category has its line, the ones short of points are named`() {
        val table = fitted((1..5).map { row(it, 80.0 + it) } + (1..2).map { row(it, 60.0, "b") }, straight.copy(groupby = listOf("who")))
        assertEquals(setOf("a"), table.rows.map { it.value("who") }.toSet())
        assertEquals(listOf(MissingLine(mapOf("who" to "b"), "timestamp", "kg", FitResult.TooFew(3))), table.missing)
        // A small view per category parts the lines too, without a groupby
        assertTrue("who" in fitted((1..5).map { row(it, 80.0) }, straight, facet = "who").columns)
        // No entry at all: the line waits, once
        assertEquals(listOf(FitResult.TooFew(3)), fitted(emptyList(), straight).missing.map { it.why })
    }

    @Test
    fun `a pace reads by the day, the week or the month as the points cover more time`() {
        fun slope(days: Int) = fitted((0..4).map { row(1 + it * days / 4, 80 - 0.01 * (it * days / 4)) }, straight).rows.first().fitted!!.slope!!
        assertEquals(SlopeUnit.DAY, slope(12).per)
        assertEquals(SlopeUnit.WEEK, slope(120).per)
        assertEquals(-0.07, slope(120).amount, 1e-4)
        assertEquals(SlopeUnit.MONTH, slope(800).per)
        assertEquals(SlopeUnit.YEAR, slope(4400).per)
        assertNull(fitted((1..5).map { row(it, it.toDouble()) }, straight.copy(method = app.treelune.core.fitting.FitMethod.QUAD)).rows.first().fitted!!.slope)
        assertEquals(listOf(3, 2, 1, 0, 0), listOf(0.034, 0.3, 1.2, 12.0, 340.0).map(ChartFits::slopeDecimals).let { listOf(it[0], it[1], it[2], it[3], it[4]) })
    }

    @Test
    fun `a line over a grid stands where its points do in their step`() {
        val rows = (1..4).map { d -> row(d, 80.0 + d).copy(span = day(d) to day(d + 1) - 1) }
        assertEquals(day(1) + 43_200_000.0, fitted(rows, straight, band = 0.5f).rows.first().fitted!!.x, 1.0)
    }

    @Test
    fun `the drawing follows the line past the period shown, in its color, and leaves fixed bounds without a mark`() {
        val table = ChartTable(columns, (1..10).map { row(it, 70.0 + it) })
        fun draw(scale: String): ChartLayout {
            val line = """{$selection, "transform": [{"regression": "kg", "on": "timestamp", "extent_date": ${day(40)}}], "mark": {"type": "line", "point": true},
                "encoding": {"x": {"field": "timestamp"}, "y": {"field": "kg", "scale": $scale}, "color": {"value": "RED"}}}"""
            val spec = spec(config(line))
            val fitted = ChartFits.fitted(table, spec.layers.single().fit!!, null, null, calendar)
            return ChartSceneBuilder(ChartMetrics(1f), text, calendar).build(spec, listOf(fitted), day(1) to day(10), 400f)
        }
        val free = draw("""{"zero": false}""")
        val path = free.drawing.shapes.filterIsInstance<DrawShape.Path>().single()
        assertEquals(DrawColor.Palette(TagColor.RED), path.color)
        assertTrue(free.drawing.shapes.filterIsInstance<DrawShape.Symbol>().isEmpty())
        // A touch on its end reads the line there
        assertEquals(110.0, free.hits.last().row.value("kg") as Double, 0.01)
        val bounded = draw("""{"domain": [70, 85]}""")
        assertEquals(1, bounded.drawing.shapes.filterIsInstance<DrawShape.Path>().size)
        assertTrue(bounded.drawing.shapes.filterIsInstance<DrawShape.Arrowhead>().isEmpty())
    }

    @Test
    fun `the line added over points takes their rows, their axes and their color`() {
        val root = config(points(), points(""", "color": {"field": "who", "condition": {"test": {}, "value": "RED"}}"""))
        assertTrue(ChartLines.takesLine(root.getJSONArray("layer").getJSONObject(0), columns))
        val (plain, at) = ChartLines.withLine(root, listOf("layer", 0), columns, "Line")
        assertEquals(2, at)
        val line = spec(plain).layers[2]
        assertEquals(Transform.Fit("kg", "timestamp"), line.fit)
        assertEquals(MarkType.LINE, line.mark.type)
        assertEquals(false, line.channel(Channel.Y)!!.scale.zero)
        // The points have no color written: the one their place gives them, which the line's own place would change
        assertEquals(ChartSceneBuilder.PALETTE[0], line.channel(Channel.COLOR)!!.value)
        val (colored, _) = ChartLines.withLine(root, listOf("layer", 1), columns, "Line")
        val perCategory = spec(colored).layers[2]
        assertEquals(listOf("who"), perCategory.fit!!.groupby)
        assertEquals("who", perCategory.channel(Channel.COLOR)!!.field)
        assertNull(perCategory.channel(Channel.COLOR)!!.condition)
        // The root given is left as it was
        assertEquals(2, root.getJSONArray("layer").length())
    }

    @Test
    fun `a line is offered over points alone, and says when its filters are no longer theirs`() {
        fun layer(json: String) = JSONObject(json)
        assertTrue(!ChartLines.takesLine(layer(points().replace("\"point\"", "\"arc\"")), columns))
        assertTrue(!ChartLines.takesLine(layer(points().replace("\"kg\"", "\"who\"")), columns))
        val (root, at) = ChartLines.withLine(config(points()), listOf("layer", 0), columns, "Line")
        assertTrue(!ChartLines.takesLine(root.getJSONArray("layer").getJSONObject(at), columns))
        assertTrue(!ChartLines.apartFromPoints(root, listOf("layer", at)))
        val filter = JSONObject("""{"left": {"field": "data.kg"}, "op": ">", "right": {"constant": 50}}""")
        root.getJSONArray("layer").getJSONObject(0).getJSONObject("selection").put("filters", org.json.JSONArray().put(filter))
        assertTrue(ChartLines.apartFromPoints(root, listOf("layer", at)))
    }

    @Test
    fun `a line goes through the points chosen for it, without being apart from them`() {
        val (root, at) = ChartLines.withLine(config(points()), listOf("layer", 0), columns, "Line")
        val since = JSONObject("""{"left": {"field": "timestamp"}, "op": ">=", "right": {"constant": ${day(6)}}}""")
        val chosen = ChartLines.withFilter(root.getJSONArray("layer").getJSONObject(at), since)
        val transforms = spec(config(chosen.toString())).layers.single().transforms
        assertEquals(since.toString(), (transforms.first() as Transform.Filter).test.toString())
        assertEquals(straight, transforms.last())
        assertEquals(since.toString(), ChartLines.filterOf(chosen).toString())
        root.getJSONArray("layer").put(at, chosen)
        assertTrue(!ChartLines.apartFromPoints(root, listOf("layer", at)))
        // Changed, one filter still; taken away, all the points again
        assertEquals(2, ChartLines.withFilter(chosen, JSONObject(since.toString()).put("op", "<")).getJSONArray("transform").length())
        assertEquals(1, ChartLines.withFilter(chosen, null).getJSONArray("transform").length())

        // On the points themselves, the same setting: after what makes their rows, nothing left once taken away
        val folded = JSONObject(points()).put("transform", org.json.JSONArray("""[{"fold": ["kg", "mood"]}]"""))
        val drawn = ChartLines.withFilter(folded, since)
        assertEquals(listOf("fold", "filter"), (0..1).map { drawn.getJSONArray("transform").getJSONObject(it).keys().next() })
        assertEquals(since.toString(), ChartLines.filterOf(drawn).toString())
        assertEquals(folded.toString(), ChartLines.withFilter(drawn, null).toString())
        assertTrue(!ChartLines.withFilter(ChartLines.withFilter(JSONObject(points()), since), null).has("transform"))

        // Down ten a day, then up one: the line since the sixth day knows nothing of the fall; a row without a date is left out
        val rows = (1..5).map { row(it, 100.0 - 10 * it) } + (6..10).map { row(it, 50.0 + it) } + Row(mapOf("timestamp" to Cell.Value(null), "kg" to Cell.Value(0.0)))
        val kept = ChartTable(columns, rows).filtered(transforms.first() as Transform.Filter, calendar) { it }
        assertEquals(5, kept.rows.size)
        val slope = ChartFits.fitted(kept, straight, null, null, calendar).rows.first().fitted!!.slope!!
        assertEquals(1.0, slope.amount, 1e-6)
        assertEquals(SlopeUnit.DAY, slope.per)
    }

    @Test
    fun `a method changed keeps what it joins and drops what the former one alone took`() {
        val poly = JSONObject("""{"regression": "kg", "on": "timestamp", "method": "poly", "order": 4, "extent_date": 5}""")
        val smooth = ChartLines.withMethod(poly, app.treelune.core.fitting.FitMethod.LOESS)
        assertEquals(setOf("loess", "on"), smooth.keys().asSequence().toSet())
        val back = ChartLines.withMethod(smooth.put("bandwidth", 0.5), app.treelune.core.fitting.FitMethod.EXP)
        assertEquals(setOf("regression", "on", "method"), back.keys().asSequence().toSet())
        assertEquals("kg", back.getString("regression"))
    }

    @Test
    fun `what a line cannot go through is refused`() {
        val check = ChartCheck(RuntimeEnvironment.getApplication())
        fun refused(transform: String, x: String = "timestamp", y: String = "kg", mark: String = "line"): String? {
            val layer = spec(config("""{$selection, "transform": [$transform], "mark": {"type": "$mark"}, "encoding": {"x": {"field": "$x"}, "y": {"field": "$y"}}}""")).layers.single()
            return check.fitted(layer, layer.fit!!, columns)
        }
        assertNull(refused("""{"regression": "kg", "on": "timestamp", "extent_date": {"relative": "NOW"}}"""))
        assertNull(refused("""{"regression": "kg", "on": "mood", "method": "log", "extent": 9}""", x = "mood"))
        listOf(
            refused("""{"regression": "kg", "on": "timestamp", "method": "log"}"""),
            refused("""{"regression": "kg", "on": "date", "method": "pow"}""", x = "date"),
            refused("""{"regression": "who", "on": "timestamp"}""", y = "who"),
            refused("""{"regression": "kg", "on": "who"}""", x = "who"),
            refused("""{"regression": "kg", "on": "timestamp"}""", mark = "point"),
            refused("""{"regression": "kg", "on": "timestamp"}""", x = "kg", y = "timestamp"),
            refused("""{"loess": "kg", "on": "timestamp", "extent_date": {"relative": "NOW"}}"""),
            refused("""{"regression": "kg", "on": "timestamp", "extent": 9}"""),
            refused("""{"regression": "kg", "on": "mood", "extent_date": {"relative": "NOW"}}""", x = "mood")
        ).forEachIndexed { i, refusal -> assertTrue("case $i is taken", !refusal.isNullOrBlank()) }
        // Two transforms in one, or a degree past those there are, do not read
        listOf("""{"regression": "kg", "loess": "kg", "on": "timestamp"}""", """{"regression": "kg", "on": "timestamp", "method": "poly", "order": 9}""", """{"regression": "kg"}""")
            .forEach { transform -> org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { refused(transform) } }
    }
}
