package app.treelune.tools.statistics

import android.content.Context
import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.DurationUnit
import app.treelune.core.fields.DurationUnits
import app.treelune.core.fields.Durations
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.NumericPrecision
import app.treelune.core.fields.formatValue
import app.treelune.core.strings.StringsContext
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.roundToInt

/** The numbers of a question in words, as the field they are of writes its values. */
class Said(private val context: Context, private val s: StringsContext) {

    /** [number], a value of [field] or a mean of them: « 7 h 12 min », « 23:40 », « 62 % », « 6.4 ». */
    fun value(number: Double, field: FieldDefinition): String = when (field.type) {
        FieldType.DURATION -> duration(number, field)
        FieldType.TIME -> Math.floorMod(Math.round(number), DAY_MINUTES).let { "%02d:%02d".format(it / 60, it % 60) }
        FieldType.BOOLEAN -> s.tool("share").format((number * 100).roundToInt())
        else -> withUnit(NumericPrecision.format(number, decimals(number, field)), field)
    }

    /** [number], the distance between two values of [field]: minutes between two times of day, points between two shares. */
    fun distance(number: Double, field: FieldDefinition): String = when (field.type) {
        FieldType.DURATION -> duration(abs(number), field)
        FieldType.TIME -> minutes(abs(number))
        FieldType.BOOLEAN -> s.tool("share_points").format((abs(number) * 100).roundToInt())
        else -> withUnit(NumericPrecision.format(abs(number), distanceDecimals(abs(number))), field)
    }

    /** How much [of] changes, [perOne] for one of [by]'s numbers, for a step of it that reads well over [span]. */
    fun slope(perOne: Double, span: Double, by: FieldDefinition, of: FieldDefinition): String {
        val (length, key) = when (by.type) {
            FieldType.DATETIME -> when {
                span <= 21 * DAY -> DAY to "slope_day"
                span <= 366 * DAY -> 7 * DAY to "slope_week"
                else -> 365.25 * DAY to "slope_year"
            }
            FieldType.DURATION -> if (span <= 2 * HOUR) HOUR / 60 to "slope_minute" else HOUR to "slope_hour"
            FieldType.TIME -> 60.0 to "slope_hour"
            else -> 1.0 to null
        }
        val size = perOne * length
        val signed = (if (size < 0) "−" else "+") + distance(size, of)
        if (key != null) return s.tool(key).format(signed)
        return s.tool("slope_one").format(signed, (by.config?.get("unit") as? String)?.takeIf { it.isNotBlank() } ?: s.tool("slope_point"))
    }

    /** What the group [index] of [field]'s values is called. */
    fun option(value: String, field: FieldDefinition): String =
        if (field.type == FieldType.BOOLEAN) field.formatValue(value.toBoolean(), context) else ChoiceSettings.fromConfig(field.config).labelOf(value)

    /** The marks of an axis from [low] to [high], each where it stands and what it says. */
    fun marks(low: Double, high: Double, field: FieldDefinition): List<Pair<Double, String>> {
        if (high <= low) return listOf(low to value(low, field))
        val wanted = (high - low) / MARKS
        val step = steps(field).firstOrNull { it >= wanted } ?: Describe.round(wanted)
        val first = kotlin.math.ceil(low / step - 1e-9)
        return generateSequence(first) { it + 1 }.map { it * step }.takeWhile { it <= high + step * 1e-9 }.map { at ->
            at to when (field.type) {
                FieldType.DURATION, FieldType.TIME, FieldType.BOOLEAN -> value(at, field)
                else -> NumericPrecision.format(at, if (step >= 1) 0 else (-floor(log10(step))).toInt().coerceAtMost(6))
            }
        }.toList()
    }

    private fun duration(millis: Double, field: FieldDefinition): String {
        val units = DurationUnits.fromConfig(field.config).units
        // A mean falls between two: to the nearest of the smallest unit shown, never cut
        val smallest = units.last().millis
        return Durations.format(Math.round(millis / smallest) * smallest, units, s)
    }

    private fun minutes(number: Double): String = Durations.format(Math.round(number) * 60_000, listOf(DurationUnit.HOUR, DurationUnit.MINUTE), s)

    /** One more decimal than its field writes, two at most beyond: a mean falls between two values. */
    private fun decimals(number: Double, field: FieldDefinition): Int {
        val own = if (field.type == FieldType.SCALE) 0 else NumericPrecision.decimalsOf(field)
        return when { number == floor(number) -> 0; own >= 2 || abs(number) >= 1000 -> minOf(own, 2); else -> own + 1 }
    }

    /** The decimals that leave two figures that say something. */
    private fun distanceDecimals(size: Double): Int = if (size <= 0.0 || !size.isFinite()) 0 else (1 - floor(log10(size)).toInt()).coerceIn(0, 6)

    private fun withUnit(text: String, field: FieldDefinition): String = listOfNotNull(text, (field.config?.get("unit") as? String)?.takeIf { it.isNotBlank() }).joinToString(" ")

    companion object {
        private const val DAY_MINUTES = 1440L
        private const val HOUR = 3_600_000.0
        private const val DAY = 24 * HOUR
        private const val MARKS = 4

        /** The steps that read well in the numbers of [field]: round hours and minutes; none, for round numbers. */
        fun steps(field: FieldDefinition): List<Double> {
            val minutes = listOf(1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 180.0, 360.0, 720.0, 1440.0)
            return when (field.type) {
                FieldType.DURATION -> minutes.map { it * 60_000 }
                FieldType.TIME -> minutes
                FieldType.BOOLEAN -> listOf(0.25, 0.5, 1.0)
                else -> emptyList()
            }
        }
    }
}
