package app.treelune.core.terms

import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.fields.ChoiceShape
import app.treelune.core.fields.DurationUnits
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.selection.TimeResolver
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * A value drawn at random in the type of the field that receives it (Term.Drawn), as a constant
 * takes that type: between two values of a number, a scale, a duration, a date, a time or an
 * instant, both included; one option of a choice. Its bounds are written as the field stores its
 * values; its step is a number for a number or a scale, a whole number of days for a date, a
 * duration for the others. Without one, it draws at the field's precision: its decimals, the
 * scale's stops, the smallest unit a duration is entered in, the day of a date, the minute of a
 * time. A time of day is ordered in the app's day: between 23:00 and 1:30 goes past midnight.
 */
object FieldDraw {

    private val BETWEEN = setOf(FieldType.NUMERIC, FieldType.SCALE, FieldType.DURATION, FieldType.DATE, FieldType.TIME, FieldType.DATETIME)
    private const val MINUTE = 60_000L
    private const val DAY_MINUTES = 24 * 60

    /** Whether a value of [field] can be drawn: not a text, an entry, nor a ranking. */
    fun takes(field: FieldDefinition): Boolean = field.type in BETWEEN || options(field).isNotEmpty()

    /** The types whose step is a duration, in milliseconds. */
    fun stepsInTime(type: FieldType): Boolean = type == FieldType.DURATION || type == FieldType.TIME || type == FieldType.DATETIME

    /** The options of [field] one is drawn among; none for a field that is no choice, or a ranking of several. */
    fun options(field: FieldDefinition): List<String> =
        if (field.type != FieldType.CHOICE) emptyList() else ChoiceSettings.fromConfig(field.config).let { if (it.shape == ChoiceShape.ORDERED) emptyList() else it.options }

    /**
     * [term] read as a draw of a value of [field], its bounds on the axis its values are ordered on.
     *
     * @param days The calendar a time of day is ordered by
     * @throws Draw.Refused saying why: a field nothing is drawn for, a bound it does not take, bounds
     *   out of order, a step finer than it accepts or between two of its values, an option it has not
     */
    fun read(term: Term.Drawn, field: FieldDefinition, days: TimeResolver, words: (String) -> String): Draw {
        if (!takes(field)) throw Draw.Refused(words("draw_error_field").format(field.displayName))
        val json = term.toJson().getJSONObject(Term.DRAW)
        if (field.type == FieldType.CHOICE) return Draw.oneOf(json, options(field), words)
        val bounds = (term.stored[Draw.BETWEEN] as? List<*>)?.takeIf { it.size == 2 } ?: throw Draw.Refused(words("draw_error_two").format(json.toString()))
        val (min, max) = bounds.map { position(it, field, days) ?: throw Draw.Refused(words("draw_error_value").format(it.toString(), field.displayName)) }
        if (min > max) throw Draw.Refused(words("draw_error_order").format(bounds[0], bounds[1]))
        val step = term.stored[Draw.STEP]?.let { raw ->
            val written = (raw as? Number)?.toDouble()?.takeIf { it > 0.0 } ?: throw Draw.Refused(words("draw_error_step").format(raw.toString()))
            // A time's axis counts minutes
            val step = if (field.type == FieldType.TIME) written / MINUTE else written
            val grain = grain(field)
            // A value drawn is never rounded: a step falls on what the field holds
            val onGrain = field.type == FieldType.DURATION || field.type == FieldType.DATETIME || multiple(step, grain)
            if (step < grain - 1e-9 || !onGrain) throw Draw.Refused(words("draw_error_step_grain").format(spoken(written), spoken(if (field.type == FieldType.TIME) grain * MINUTE else grain)))
            step
        }
        return Draw.Between(min, max, step)
    }

    /** A value of [field] drawn by [term], as the field stores it. @throws Draw.Refused as [read] */
    fun pick(term: Term.Drawn, field: FieldDefinition, days: TimeResolver, random: java.util.Random, words: (String) -> String): Any = when (val draw = read(term, field, days, words)) {
        is Draw.OneOf -> draw.pick(random).let { if (ChoiceSettings.fromConfig(field.config).shape.isList) listOf(it) else it }
        is Draw.Between -> value(draw.pick(random, grain(field)), field)
    }

    /** Where [value], as [field] stores it, stands on the axis its values are ordered on; null when the field does not take it. */
    private fun position(value: Any?, field: FieldDefinition, days: TimeResolver): Double? = when (field.type) {
        FieldType.DATE -> try { (value as? String)?.let { LocalDate.parse(it).toEpochDay().toDouble() } } catch (e: DateTimeParseException) { null }
        FieldType.TIME -> (value as? String)?.takeIf { TIME.matches(it) }?.let { days.minuteOfDay(it)?.toDouble() }
        FieldType.DURATION, FieldType.DATETIME -> (value as? Number)?.toDouble()?.takeIf { it >= 0.0 }
        else -> (value as? Number)?.toDouble()?.takeIf { number ->
            val min = bound(field, "min")
            (min == null || number >= min) && bound(field, "max").let { it == null || number <= it } &&
                multiple(number - (if (field.type == FieldType.SCALE) min ?: 0.0 else 0.0), grain(field))
        }
    }

    /** The value at [position] of the axis, as [field] stores it. */
    private fun value(position: Double, field: FieldDefinition): Any = when (field.type) {
        FieldType.DATE -> LocalDate.ofEpochDay(Math.round(position)).toString()
        FieldType.TIME -> Math.floorMod(Math.round(position).toInt(), DAY_MINUTES).let { "%02d:%02d".format(it / 60, it % 60) }
        FieldType.DURATION, FieldType.DATETIME -> Math.round(position)
        // The sum of the steps, without what its binary form adds: 0.3, never 0.30000000000000004
        else -> BigDecimal(position).setScale(9, RoundingMode.HALF_UP).stripTrailingZeros().let { if (it.scale() <= 0) it.toLong() else it.toDouble() }
    }

    /** The finest step of [field] on its axis. */
    private fun grain(field: FieldDefinition): Double = when (field.type) {
        FieldType.NUMERIC -> Math.pow(10.0, -((field.config?.get("decimals") as? Number)?.toDouble() ?: 0.0))
        FieldType.SCALE -> (field.config?.get("step") as? Number)?.toDouble() ?: 1.0
        FieldType.DURATION -> DurationUnits.fromConfig(field.config).smallest.millis.toDouble()
        FieldType.DATETIME -> MINUTE.toDouble()
        else -> 1.0
    }

    private fun bound(field: FieldDefinition, key: String): Double? = (field.config?.get(key) as? Number)?.toDouble()

    private fun multiple(value: Double, grain: Double): Boolean = (value / grain).let { Math.abs(it - Math.round(it)) < 1e-6 }

    private fun spoken(value: Double): String = BigDecimal(value).setScale(9, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

    private val TIME = Regex("([01]?[0-9]|2[0-3]):[0-5][0-9]")
}
