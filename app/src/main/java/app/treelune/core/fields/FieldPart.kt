package app.treelune.core.fields

import app.treelune.core.selection.TimeResolver
import java.time.DayOfWeek

/**
 * What a condition reads of a date or an instant instead of the whole of it, beside its field on
 * a side: `{"field": "timestamp", "part": "WEEKDAY"}` (docs/BRICKS.md, « Field »). The side is then
 * a field of its own type ([of]), compared by that type's operators: a weekday is a choice among
 * the seven days, compared by `in` to the days kept; a time of day is a time, compared in the
 * order of the user's day. Both are read in the user's calendar (TimeResolver): an entry at 0:30,
 * with days starting at 4:00, is of the day before, its weekday included.
 */
enum class FieldPart {
    /** The day of the week of the user's day it falls in, from a date or an instant. */
    WEEKDAY,

    /** The time of day on the clock, from an instant: « 1:30 », compared as a time is. */
    TIME;

    /**
     * The field [field]'s part reads as: a choice among the days, `MONDAY` to `SUNDAY` as the
     * setting of a week's first day names them, each shown by its name; or a time. Its name is
     * the field's, its label says which part of which field.
     */
    fun of(field: FieldDefinition, text: (String) -> String): FieldDefinition = when (this) {
        WEEKDAY -> FieldDefinition(field.name, text("field_part_weekday_of").format(field.displayName), null, FieldType.CHOICE, false,
            mapOf("options" to DAYS.mapIndexed { i, day -> mapOf("value" to day, "label" to text("day_of_week_${i + 1}")) }))
        TIME -> FieldDefinition(field.name, text("field_part_time_of").format(field.displayName), null, FieldType.TIME, false, null)
    }

    /**
     * The part of [value], a value of a field of [type] in its stored form (milliseconds, or a day
     * « 2026-12-08 »), in [calendar]; null for no value.
     */
    fun valueOf(value: Any?, type: FieldType, calendar: TimeResolver): Any? = when {
        value == null -> null
        this == WEEKDAY && type == FieldType.DATE -> calendar.weekdayOfDay(value.toString()).name
        this == WEEKDAY -> calendar.weekdayOf((value as Number).toLong()).name
        else -> calendar.timeOf((value as Number).toLong())
    }

    companion object {
        /** The key of a side's part, beside its `field`. */
        const val KEY = "part"

        /** The days a weekday is one of, Monday first, as a week's first day is stored. */
        val DAYS: List<String> = DayOfWeek.entries.map { it.name }

        /** The part named [name]; null for none. */
        fun of(name: String): FieldPart? = entries.firstOrNull { it.name == name }

        /**
         * The field the part [name] of [field] reads as, [field] standing at [path].
         *
         * @throws IllegalArgumentException for a part unknown, or one [field] has not, the parts it has named
         */
        fun read(name: String, field: FieldDefinition, path: String, text: (String) -> String): Pair<FieldPart, FieldDefinition> {
            val offered = offeredBy(field.type)
            val part = of(name)?.takeIf { it in offered }
                ?: throw IllegalArgumentException(text("field_part_error").format(path, name, offered.joinToString(", ") { it.name }.ifEmpty { "-" }))
            return part to part.of(field, text)
        }

        /** The parts a field of [type] has: a date its weekday; an instant its weekday and its time. */
        fun offeredBy(type: FieldType): List<FieldPart> = when (type) {
            FieldType.DATE -> listOf(WEEKDAY)
            FieldType.DATETIME -> listOf(WEEKDAY, TIME)
            else -> emptyList()
        }
    }
}
