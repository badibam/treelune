package app.treelune.core.reading

import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldContainer
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.RunningDurations
import app.treelune.core.selection.TimeResolver
import app.treelune.core.utils.JsonUtils

/**
 * How a reading reduces the values of a field across entries to one. FIRST is the value of the
 * entry its selection's order puts first (EntrySelection.sort: the newest, by default); MIN and
 * MAX the smallest and the largest, a date's or a time's the earliest and the latest.
 */
enum class Reduction {
    FIRST, SUM, AVERAGE, MIN, MAX, COUNT,

    /**
     * How many elements in a row hold its condition (`while`), from the first in the selection's
     * order: rows, or the groups of a grouping by date (Streaks). It reduces any field that
     * reduces but a file, never a count, which has no value to hold the condition.
     */
    STREAK;

    companion object {
        /**
         * The reductions a field of [type] takes; null is no field, which is counting entries.
         * An average of hours is refused: 23:30 and 00:30 would give 12:00.
         */
        private fun forType(type: FieldType?): Set<Reduction> = when (type) {
            null -> setOf(COUNT)
            FieldType.NUMERIC, FieldType.DURATION -> setOf(FIRST, SUM, AVERAGE, MIN, MAX)
            FieldType.SCALE -> setOf(FIRST, AVERAGE, MIN, MAX)
            FieldType.BOOLEAN, FieldType.CHOICE, FieldType.IMAGE_ZONE, FieldType.TEXT -> setOf(FIRST)
            FieldType.DATE, FieldType.DATETIME, FieldType.TIME -> setOf(FIRST, MIN, MAX)
            FieldType.RANGE, FieldType.REFERENCE -> emptySet()
            // A file field's value read as it is, its file followed; only one of a single file
            FieldType.FILE -> setOf(FIRST)
        }

        /**
         * The reductions [field] takes; null is no field, which is counting entries. A file field
         * holding more than one file takes none: a reading gives one file.
         */
        fun forField(field: FieldDefinition?): Set<Reduction> = offered(field) +
            // A file holds no value a condition compares
            if (field != null && field.type != FieldType.FILE && offered(field).isNotEmpty()) setOf(STREAK) else emptySet()

        /** What [forField] offers but the streak: what reduces values alone, without a condition. */
        fun offered(field: FieldDefinition?): Set<Reduction> =
            if (field?.type == FieldType.FILE && app.treelune.core.fields.FileField.max(field.config) != 1) emptySet() else forType(field?.type)

        /**
         * The shared key of [reduction]'s name on a field of [type] (null to count, or unknown):
         * a date's or a time's minimum and maximum are its earliest and its latest.
         */
        fun labelKey(reduction: Reduction, type: FieldType?): String = when {
            reduction == MIN && type in DATES -> "reduction_earliest"
            reduction == MAX && type in DATES -> "reduction_latest"
            else -> "reduction_${reduction.name.lowercase()}"
        }

        private val DATES = setOf(FieldType.DATE, FieldType.DATETIME, FieldType.TIME)
    }
}

/** Why a reading has no value. */
enum class FailureReason {
    /** No entry in the selection, for a reduction that needs one: not weighing is not weighing more */
    NO_ENTRY,
    /** Entries without an answer to the field reduced: left out, they would bend the value */
    MISSING_VALUE,
    /** The tool or the entry read no longer exists */
    SOURCE_NOT_FOUND
}

/** What a reading gives: a value of a field, or a failure that carries its causes. */
sealed interface ReadingResult {
    /** [value] in the stored form of [field], whose type and settings are the result's. */
    data class Value(val value: Any, val field: FieldDefinition) : ReadingResult

    /** No value, and why: which field, and which entries to correct. */
    data class Failure(val reason: FailureReason, val field: String?, val entries: List<String> = emptyList()) : ReadingResult
}

/**
 * A field reduced across entries (docs/DATA.md, « Reading of the core »). Pure: the entries are
 * given in their selection's order, as tool_data hands them out.
 *
 * A reduction keeps its source's type and settings (the average of a 1-10 scale is a 1-10 scale,
 * whose step only matters to entering it); counting gives a whole number. Without an entry, a sum
 * and a count are 0 and anything else fails; an entry without an answer to the field fails the
 * reading, naming it -- the reader leaves it out with a filter "present" if that is what it means.
 * A DURATION running counts up to the instant read: its stopwatch's time is part of it.
 */
object FieldReading {

    /** The field COUNT gives: a whole number. */
    val COUNT_FIELD = FieldDefinition(
        name = "count", displayName = "count", description = null, type = FieldType.NUMERIC,
        alwaysVisible = false, config = mapOf("decimals" to 0)
    )

    /**
     * @param path The field's path ("data.weight", "extra.mood", "timestamp"), null to count
     * @param field Its definition, null to count
     * @param at The instant read at, up to which a running DURATION counts
     * @param calendar The user's calendar, in whose day a time of day is the earliest or the latest
     */
    fun reduce(entries: List<Map<String, Any?>>, path: String?, field: FieldDefinition?, reduction: Reduction, at: Long, calendar: TimeResolver): ReadingResult {
        require(reduction in Reduction.offered(field)) { "$reduction does not reduce a ${field?.type ?: "count"}" }
        if (reduction == Reduction.COUNT) return ReadingResult.Value(entries.size, COUNT_FIELD)
        path!!; field!!

        val values = entries.map { entry ->
            entry["id"] as String to if (field.type == FieldType.DURATION) durationAt(entry, path, at) else valueAt(entry, path)
        }
        values.filter { it.second == null }.map { it.first }.takeIf { it.isNotEmpty() }
            ?.let { return ReadingResult.Failure(FailureReason.MISSING_VALUE, path, it) }
        val present = values.map { it.second!! }

        if (present.isEmpty()) {
            return if (reduction == Reduction.SUM) ReadingResult.Value(zero(field.type), field)
            else ReadingResult.Failure(FailureReason.NO_ENTRY, path)
        }

        val value: Any = when (reduction) {
            Reduction.FIRST -> present.first()
            Reduction.SUM -> if (field.type == FieldType.DURATION) present.sumOf { (it as Number).toLong() } else present.sumOf { (it as Number).toDouble() }
            Reduction.AVERAGE -> present.map { (it as Number).toDouble() }.average()
                .let { if (field.type == FieldType.DURATION) Math.round(it) else it }
            Reduction.MIN -> present.minWith(order(field.type, calendar))
            Reduction.MAX -> present.maxWith(order(field.type, calendar))
            Reduction.COUNT -> error("counted above")
            Reduction.STREAK -> error("a streak is counted with its condition (Streaks)")
        }
        return ReadingResult.Value(value, field)
    }

    /** The value at [path] in an entry: a column, or a key of data, extra or state. */
    fun valueAt(entry: Map<String, Any?>, path: String): Any? {
        val container = path.substringBefore('.', "")
        if (container.isEmpty()) return entry[path]
        val value = (entry[container] as? Map<*, *>)?.get(path.substringAfter('.'))
        // An empty text or list is what a form leaves when emptied: no answer
        return value.takeUnless { it == "" || (it is List<*> && it.isEmpty()) }
    }

    /** A duration's value at [at]: stored, plus the time its stopwatch has run when it runs. */
    private fun durationAt(entry: Map<String, Any?>, path: String, at: Long): Any? {
        val stored = valueAt(entry, path)
        val container = FieldContainer.entries.firstOrNull { it.key == path.substringBefore('.', "") } ?: return stored
        @Suppress("UNCHECKED_CAST")
        val state = (entry["state"] as? Map<String, Any?>)?.let { JsonUtils.toJSONObject(it) }
        return RunningDurations.currentValue((stored as? Number)?.toLong(), state, container, path.substringAfter('.'), at) ?: stored
    }

    private fun zero(type: FieldType): Any = if (type == FieldType.DURATION) 0L else 0.0

    /** How values of [type] compare: numbers as numbers, days as text, times of day in the order of the user's day. */
    private fun order(type: FieldType, calendar: TimeResolver): Comparator<Any> = when (type) {
        FieldType.DATE -> compareBy { it as String }
        FieldType.TIME -> compareBy { calendar.minuteOfDay(it as String) ?: throw IllegalArgumentException("not a time of day: $it") }
        else -> compareBy { (it as Number).toDouble() }
    }
}
