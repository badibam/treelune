package app.treelune.tools.chart

import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fitting.Fit
import app.treelune.core.fitting.FitPoint
import app.treelune.core.fitting.FitResult
import app.treelune.core.selection.TimeResolver
import kotlin.math.floor
import kotlin.math.log10

/** Where a row stands on a fitted line, in the numbers of its axes: [x] in the column [on], [y] in [field]. */
data class FittedPlace(val on: String, val x: Double, val field: String, val y: Double, val slope: FittedSlope?) {
    fun at(column: String): Double? = when (column) { on -> x; field -> y; else -> null }
}

/** How much [y] changes, [amount] in its axis's numbers, for one [per], or for one of [x] when it is no time. */
data class FittedSlope(val amount: Double, val y: FieldDefinition, val x: FieldDefinition, val per: SlopeUnit?)

/** The times a slope reads by, in milliseconds. */
enum class SlopeUnit(val millis: Double) {
    MINUTE(60_000.0), HOUR(3_600_000.0), DAY(86_400_000.0), WEEK(7 * 86_400_000.0), MONTH(365.25 / 12 * 86_400_000.0), YEAR(365.25 * 86_400_000.0)
}

/** A line not drawn: the [category] it is the line of, by column, none without a groupby, and [why]. */
data class MissingLine(val category: Map<String, Any?>, val on: String, val field: String, val why: FitResult)

/**
 * The line a layer draws through its rows (Transform.Fit): its rows replaced by places along the
 * line, close enough for a touch anywhere on it to find one, computed by the core (Fit).
 */
object ChartFits {

    /** The places a line is drawn through. */
    private const val PLACES = 120

    /** Whether a line can follow the values of [field]: one number each. */
    fun follows(field: FieldDefinition) = field.type in setOf(FieldType.NUMERIC, FieldType.SCALE, FieldType.DURATION, FieldType.TIME)

    /** Whether a line can run along [field]: a number each, or a date. */
    fun runsAlong(field: FieldDefinition) = follows(field) || isDated(field)

    fun isDated(field: FieldDefinition) = field.type == FieldType.DATETIME || field.type == FieldType.DATE

    /** The columns a fitted line gives among [columns]: the two it joins, and those that part it; [facet] too, one line per small view. */
    fun columns(columns: Map<String, FieldDefinition>, fit: Transform.Fit, facet: String? = null): Map<String, FieldDefinition> =
        (listOf(fit.on, fit.field) + fit.groupby + listOfNotNull(facet)).distinct().filter { it in columns }
            .associateWith { name -> columns.getValue(name).let { if (name == fit.on || name == fit.field) between(it) else it } }

    /** [field] for values between those measured: a decimal more, and no scale's stops. */
    private fun between(field: FieldDefinition): FieldDefinition = when (field.type) {
        FieldType.NUMERIC -> field.copy(config = field.config.orEmpty() + ("decimals" to ((field.config?.get("decimals") as? Number)?.toInt() ?: 0) + 1))
        FieldType.SCALE -> field.copy(type = FieldType.NUMERIC, config = mapOf("decimals" to 1) + field.config.orEmpty().filterKeys { it == "unit" })
        else -> field
    }

    /**
     * [table] turned into the line of [fit], one per category; a row without a value on either
     * side is no point. The lines its rows do not give are said in the table's `missing`.
     *
     * @param band Where in its step a grid's row stands on x (ChannelDef.bandPosition)
     * @param facet The column the chart parts its small views by: a line for each
     */
    fun fitted(table: ChartTable, fit: Transform.Fit, band: Float?, facet: String?, calendar: TimeResolver): ChartTable {
        val xField = table.columns.getValue(fit.on)
        val yField = table.columns.getValue(fit.field)
        val until = fit.extentDate?.let { calendar.instant(it).toDouble() } ?: fit.extent
        val columns = columns(table.columns, fit, facet)
        val parts = columns.keys.filter { it in fit.groupby || it == facet }
        val missing = mutableListOf<MissingLine>()
        val groups = table.rows.groupBy { row -> parts.map { ChartValues.category(row.value(it)) } }.values.ifEmpty { listOf(emptyList()) }
        val rows = groups.flatMap { group ->
            val category = if (group.isEmpty()) emptyMap() else parts.associateWith { group.first().value(it) }
            val points = group.mapNotNull { row ->
                val x = ChartValues.place(row, fit.on, xField, band, calendar) ?: return@mapNotNull null
                val y = ChartValues.place(row, fit.field, yField, null, calendar) ?: return@mapNotNull null
                FitPoint(x, y)
            }
            val line = when (val result = Fit.of(points, fit.method, fit.order, fit.bandwidth)) {
                is FitResult.Line -> result
                else -> { missing.add(MissingLine(category, fit.on, fit.field, result)); return@flatMap emptyList() }
            }
            val first = points.minOf { it.x }
            val last = points.maxOf { it.x }
            val slope = line.slope?.let { slope(it, last - first, columns.getValue(fit.on), columns.getValue(fit.field)) }
            val from = minOf(first, until ?: first)
            val to = maxOf(last, until ?: last)
            (0..PLACES).mapNotNull { i ->
                val x = from + (to - from) * i / PLACES
                val y = line.at(x).takeIf { it.isFinite() } ?: return@mapNotNull null
                Row(
                    cells = category.mapValues { Cell.Value(it.value) } +
                        (fit.on to Cell.Value(stored(xField, x, calendar))) + (fit.field to Cell.Value(stored(yField, y, calendar))),
                    fitted = FittedPlace(fit.on, x, fit.field, y, slope)
                )
            }
        }
        return ChartTable(columns, rows, missing)
    }

    /**
     * [perOne], the change for one of x's numbers, for a length of time that reads well over
     * [span], what the points cover: a day within three weeks, a week up to a year, a month up to
     * ten; for one of x itself when it is no time.
     */
    internal fun slope(perOne: Double, span: Double, x: FieldDefinition, y: FieldDefinition): FittedSlope {
        val per = when (x.type) {
            FieldType.DATETIME, FieldType.DATE -> when {
                span <= 21 * SlopeUnit.DAY.millis -> SlopeUnit.DAY
                span <= 366 * SlopeUnit.DAY.millis -> SlopeUnit.WEEK
                span <= 10 * SlopeUnit.YEAR.millis -> SlopeUnit.MONTH
                else -> SlopeUnit.YEAR
            }
            FieldType.DURATION -> if (span <= 2 * SlopeUnit.HOUR.millis) SlopeUnit.MINUTE else SlopeUnit.HOUR
            FieldType.TIME -> SlopeUnit.HOUR
            else -> null
        }
        // A time of day counts in minutes, every other time in milliseconds
        val length = if (per == null) 1.0 else if (x.type == FieldType.TIME) per.millis / SlopeUnit.MINUTE.millis else per.millis
        return FittedSlope(perOne * length, y, x, per)
    }

    /** The decimals that leave [amount] two figures that say something: 0.034 in three, 12 in none. */
    fun slopeDecimals(amount: Double): Int = if (amount <= 0.0 || !amount.isFinite()) 0 else (1 - floor(log10(amount)).toInt()).coerceIn(0, 6)

    /** [value], a number of [field]'s axis, back in its stored form. */
    private fun stored(field: FieldDefinition, value: Double, calendar: TimeResolver): Any = when (field.type) {
        FieldType.DATETIME, FieldType.DURATION -> Math.round(value)
        FieldType.DATE -> calendar.dateOf(Math.round(value)).toString()
        FieldType.TIME -> Math.floorMod(Math.round(value), 1440L).let { "%02d:%02d".format(it / 60, it % 60) }
        else -> value
    }
}
