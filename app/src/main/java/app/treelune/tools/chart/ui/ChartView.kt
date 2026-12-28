package app.treelune.tools.chart.ui

import android.content.Context
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import app.treelune.core.coordinator.Coordinator
import app.treelune.tools.chart.Cell
import app.treelune.tools.chart.ChartFits
import app.treelune.tools.chart.FittedSlope
import app.treelune.tools.chart.ChartDetail
import app.treelune.tools.chart.ChartMetrics
import app.treelune.tools.chart.ChartSceneBuilder
import app.treelune.tools.chart.ChartSpec
import app.treelune.tools.chart.ChartTable
import app.treelune.tools.chart.ChartText
import app.treelune.tools.chart.ChartTicks
import app.treelune.tools.chart.ChartWindow
import app.treelune.tools.chart.Hit
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.FieldValue
import app.treelune.core.fields.NumericPrecision
import app.treelune.core.fields.formatValue
import app.treelune.core.strings.Strings
import app.treelune.core.tools.ToolRequests
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.utils.DateUtils
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlinx.coroutines.launch

/**
 * A chart on a screen or a tile: laid out at the width it is given (ChartSceneBuilder), its texts
 * measured in the theme's style for drawings, drawn by the theme (UI.Drawing). On a screen, a
 * touch hands back what it found, or null beside every mark; on a tile ([onTap] null) the touch
 * is the tile's, which opens the tool.
 *
 * @param tables The table of each layer, in the order of ChartSpec.layers
 * @param period The displayed period's instants, resolved at [now]
 * @param detail How much of the chart is drawn
 * @param bounded Whether it keeps to the height given, filling it, as in a tile of a set size;
 *        otherwise as tall as it needs, whole only
 */
@Composable
fun ChartView(spec: ChartSpec, tables: List<ChartTable>, period: Pair<Long?, Long?>, now: Long, onTap: ((Hit?) -> Unit)?,
              modifier: Modifier = Modifier, detail: ChartDetail = ChartDetail.WHOLE, bounded: Boolean = false) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val style = UI.drawingTextStyle()
    val unit = UI.drawingUnit()
    val measurer = rememberTextMeasurer()
    val text = remember(style, measurer) { AppChartText(context, measurer, style) }
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val width = constraints.maxWidth.toFloat()
        val height = if (bounded) constraints.maxHeight.toFloat() else null
        val metrics = remember(density, unit) { ChartMetrics(density, unit) }
        val layout = remember(spec, tables, period, width, height, detail, bounded, text, metrics) {
            val start = System.currentTimeMillis()
            ChartSceneBuilder(metrics, text, app.treelune.core.selection.TimeResolver.at(now))
                .build(spec, tables, period, width, detail, height, bounded = bounded)
                .also { app.treelune.core.utils.LogManager.ui("Chart laid out in ${System.currentTimeMillis() - start} ms ($detail)", "INFO") }
        }
        UI.Drawing(layout.drawing, if (onTap == null) Modifier else Modifier.pointerInput(layout) {
            detectTapGestures { offset -> onTap(layout.hitAt(offset.x, offset.y, metrics.slop)) }
        })
    }
}

/**
 * A chart filling the room it is given, its views as high as it lets them be (taller than it, and
 * scrolling, when it has many), only [window] of its horizontal axis shown. Two fingers apart
 * enlarge what is between them, one finger then moves along the axis, two quick touches bring the
 * whole back; the vertical axis never changes, so that what one reads stays comparable. Nothing is
 * read again: it is the period the chart already holds, laid out closer.
 *
 * @param onWindow What the fingers ask to show
 */
@Composable
fun ChartZoomView(spec: ChartSpec, tables: List<ChartTable>, period: Pair<Long?, Long?>, now: Long, window: ChartWindow, onWindow: (ChartWindow) -> Unit,
                  onTap: (Hit?) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val style = UI.drawingTextStyle()
    val unit = UI.drawingUnit()
    val measurer = rememberTextMeasurer()
    val text = remember(style, measurer) { AppChartText(context, measurer, style) }
    BoxWithConstraints(modifier = modifier) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val metrics = remember(density, unit) { ChartMetrics(density, unit) }
        val layout = remember(spec, tables, period, width, height, window, text, metrics) {
            ChartSceneBuilder(metrics, text, app.treelune.core.selection.TimeResolver.at(now)).build(spec, tables, period, width, ChartDetail.WHOLE, height, window)
        }
        // The gestures outlive the layouts they cause
        val shown by rememberUpdatedState(layout)
        val at by rememberUpdatedState(window)
        val show by rememberUpdatedState(onWindow)
        val touch by rememberUpdatedState(onTap)
        val gestures = Modifier
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { show(ChartWindow()) }) { offset -> touch(shown.hitAt(offset.x, offset.y, metrics.slop)) }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var next = at
                    var travelled = Offset.Zero
                    var moving = false
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        // The view under the fingers, the first beside them all; none in a chart without axes
                        val plot = event.calculateCentroid().let { c -> shown.plots.firstOrNull { c.isSpecified && it.contains(c.x, c.y) } } ?: shown.plots.firstOrNull() ?: continue
                        val across = plot.right - plot.left
                        val pan = event.calculatePan()
                        travelled += pan
                        val pinching = fingers >= 2
                        if (!pinching && !moving) moving = !next.whole && abs(travelled.x) > viewConfiguration.touchSlop && abs(travelled.x) > abs(travelled.y)
                        if (!pinching && !moving) continue
                        if (pinching) {
                            moving = true
                            val centre = event.calculateCentroid(useCurrent = true)
                            if (centre.isSpecified) next = next.zoomed(event.calculateZoom(), ((centre.x - plot.left) / across).coerceIn(0f, 1f))
                        }
                        next = next.moved(-pan.x / across)
                        show(next)
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }
        Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
            Box(modifier = gestures) {
                layout.pieces.forEach { piece ->
                    UI.Drawing(piece.drawing, piece.clip?.let { (left, right) ->
                        Modifier.drawWithContent { clipRect(left = left, right = right) { this@drawWithContent.drawContent() } }
                    } ?: Modifier)
                }
            }
        }
    }
}

/**
 * The texts of a chart as the app writes them: a value by its field's format, an instant of a
 * time axis by the calendar step it stands on, a number with the app's decimals; measured in the
 * theme's chart style.
 */
private class AppChartText(private val context: Context, private val measurer: TextMeasurer, private val style: TextStyle) : ChartText {
    private val s = Strings.`for`(tool = "chart", context = context)

    override fun width(text: String): Float = measurer.measure(text, style).size.width.toFloat()

    override val height: Float = measurer.measure("Ag", style).size.height.toFloat()

    // A reference's text is the name of what it designates, which a read gives, not a format
    override fun value(field: FieldDefinition, value: Any): String =
        if (field.type == FieldType.REFERENCE) app.treelune.tools.chart.ChartSources.referenceText(value)
        else field.formatValue(value, context)

    override fun instant(instant: Long, step: ChartTicks.CalendarStep): String = DateUtils.format(instant, when (step.unit) {
        ChronoUnit.MINUTES, ChronoUnit.HOURS -> s.tool("format_hour")
        ChronoUnit.DAYS, ChronoUnit.WEEKS -> s.tool("format_day")
        ChronoUnit.MONTHS -> s.tool("format_month")
        else -> s.tool("format_year")
    })

    override fun number(value: Double, decimals: Int): String = NumericPrecision.format(value, decimals)

    override fun shared(key: String): String = s.shared(key)

    override fun own(key: String): String = s.tool(key)
}

/**
 * What a touch found, under the chart: every column of its row with its value as its field shows
 * it, unit included; a cell that could not be read says why, and each entry to correct opens in
 * its tool, [onLeave] first closing what stands over the app's pages.
 */
@Composable
fun ChartDetails(hit: Hit, onLeave: () -> Unit = {}) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = "chart", context = context) }
    val scope = rememberCoroutineScope()
    UI.Card(type = CardType.DEFAULT) {
        Column(modifier = Modifier.padding(UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
            hit.columns.forEach { (name, field) ->
                val cell = hit.row.cells[name] ?: return@forEach
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                    androidx.compose.foundation.layout.Box(modifier = Modifier.weight(0.4f)) { UI.Text(field.displayName, TextType.LABEL) }
                    androidx.compose.foundation.layout.Box(modifier = Modifier.weight(0.6f)) {
                        when (cell) {
                            is Cell.Value -> FieldValue(field, cell.value, context)
                            is Cell.Failed -> Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
                                UI.Text(cell.message, TextType.ERROR)
                                FailedEntries(cell.entries, onLeave)
                            }
                        }
                    }
                }
            }
            hit.row.fitted?.slope?.let { slope ->
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                    androidx.compose.foundation.layout.Box(modifier = Modifier.weight(0.4f)) { UI.Text(s.tool("fit_slope"), TextType.LABEL) }
                    androidx.compose.foundation.layout.Box(modifier = Modifier.weight(0.6f)) { UI.Text(slopeText(slope, s), TextType.BODY) }
                }
            }
            if (hit.row.entryId != null) {
                UI.Button(type = ButtonType.DEFAULT, onClick = { scope.launch { if (openAt(context, hit.row.entryId)) onLeave() } }) {
                    UI.Text(s.tool("open_entry"), TextType.LABEL)
                }
            }
        }
    }
}

/** A slope in words: « −0,3 kg par semaine », « +12 kcal par km ». */
private fun slopeText(slope: FittedSlope, s: app.treelune.core.strings.StringsContext): String {
    val size = kotlin.math.abs(slope.amount)
    val amount = when (slope.y.type) {
        FieldType.DURATION -> app.treelune.core.fields.Durations.format(Math.round(size), app.treelune.core.fields.DurationUnit.entries.toList(), s)
        // A time of day moves by minutes
        FieldType.TIME -> app.treelune.core.fields.Durations.format(Math.round(size * 60_000), app.treelune.core.fields.DurationUnit.entries.toList(), s)
        else -> listOfNotNull(NumericPrecision.format(size, ChartFits.slopeDecimals(size)), (slope.y.config?.get("unit") as? String)?.takeIf { it.isNotBlank() }).joinToString(" ")
    }
    val signed = (if (slope.amount < 0) "−" else "+") + amount
    val unit = (slope.x.config?.get("unit") as? String)?.takeIf { it.isNotBlank() }
    return when {
        slope.per != null -> s.tool("fit_slope_per_${slope.per.name.lowercase()}").format(signed)
        unit != null -> s.tool("fit_slope_per_unit").format(signed, unit)
        else -> s.tool("fit_slope_per_one").format(signed, slope.x.displayName)
    }
}

/** The entries a failure names, each by its name, opening in its tool. */
@Composable
private fun FailedEntries(ids: List<String>, onLeave: () -> Unit) {
    if (ids.isEmpty()) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var names by remember(ids) { mutableStateOf<Map<String, String>>(emptyMap()) }
    LaunchedEffect(ids) {
        val result = Coordinator(context).processUserAction("references.names", mapOf("references" to ids.map { mapOf("kind" to "ENTRY", "id" to it) }))
        if (result.isSuccess) names = (result.data?.get("references") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()
            .mapNotNull { r -> (r["id"] as? String)?.let { id -> (r["name"] as? String)?.let { id to it } } }.toMap()
    }
    ids.forEach { id ->
        UI.Button(type = ButtonType.DEFAULT, onClick = { scope.launch { if (openAt(context, id)) onLeave() } }) {
            UI.Text(names[id] ?: id, TextType.LABEL)
        }
    }
}

/** Opens the tool holding the entry [id], on it; whether it did. */
private suspend fun openAt(context: Context, id: String): Boolean {
    val result = Coordinator(context).processUserAction("tool_data.get_single", mapOf("entry_id" to id))
    val toolId = (result.data?.get("entry") as? Map<*, *>)?.get("tool_instance_id") as? String
    if (toolId != null) ToolRequests.open(toolId, id)
    else UI.Toast(result.error ?: Strings.`for`(tool = "chart", context = context).tool("entry_not_found"))
    return toolId != null
}
