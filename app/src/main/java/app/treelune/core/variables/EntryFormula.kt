package app.treelune.core.variables

import app.treelune.core.fields.ReferenceTarget
import app.treelune.core.reading.FailureReason
import app.treelune.core.reading.FieldReading
import app.treelune.core.selection.ReferenceKind
import app.treelune.core.selection.TimeResolver

/**
 * A formula computed on one entry (docs/DATA.md, « Variables »): what a variable's term computes in
 * each entry it reduces, and a computed field in its own (ComputedFields). A name reads a field of
 * the entry, its data then its extra; `ref.field` reads through a REFERENCE to an entry, one step;
 * `now()` is the instant computed at. Anything missing fails it, naming the field and the entry.
 *
 * @param variable A variable's value the formula reads, for the entry computed; refused where none may be read
 * @param entry One entry by its id, for a reference read through; null when it no longer exists
 * @param calendar The user's calendar at an instant
 */
class EntryFormula(private val entry: suspend (String) -> Map<String, Any?>?, private val calendar: (Long) -> TimeResolver,
                   private val variable: (suspend (Formula.VariableRef, Map<String, Any?>) -> Outcome)? = null) {

    /** [formula] computed on the entry [row] at [at]; its causes name [term], what computes it. */
    suspend fun evaluate(formula: Formula, row: Map<String, Any?>, at: Long, term: String): Outcome {
        val leaves = mutableMapOf<Formula, Outcome>()
        for (leaf in formula.leaves()) leaves[leaf] = when {
            leaf is Formula.Now -> Outcome.Value(at.toDouble())
            // Between two days, a name may read a day without a time, which nothing else reads
            leaf is Formula.Call && leaf.function.betweenDays -> between(leaf.function, leaf.arguments.map { day ->
                if (day is Formula.Name) value(row, day, term, day = calendar(at)) else day.evaluate { leaves.getValue(it) }
            }, calendar(at))
            leaf is Formula.VariableRef && variable != null -> variable(leaf, row)
            else -> value(row, leaf, term)
        }
        return formula.evaluate { leaves.getValue(it) }
    }

    /** The number [leaf] reads in [row]; with [day], a day without a time too, as the instant it starts at. */
    private suspend fun value(row: Map<String, Any?>, leaf: Formula, term: String, day: TimeResolver? = null): Outcome {
        val id = row["id"] as String
        val path = (leaf as? Formula.Name)?.name ?: return Outcome.Failed(listOf(Cause(Cause.UNKNOWN_NAME, term = term)))
        val value = if ('.' in path) {
            val target = ReferenceTarget.referenceOf(fieldOf(row, path.substringBefore('.')))?.takeIf { it.kind == ReferenceKind.ENTRY }?.let { entry(it.id!!) }
                ?: return Outcome.Failed(listOf(Cause(Cause.REFERENCE_BROKEN, term, path.substringBefore('.'), listOf(id))))
            fieldOf(target, path.substringAfter('.'))
        } else fieldOf(row, path)
        return (value as? Number)?.let { Outcome.Value(it.toDouble()) }
            ?: day?.let { (value as? String)?.let { text -> Outcome.Value(it.startOf(java.time.LocalDate.parse(text)).toDouble()) } }
            ?: Outcome.Failed(listOf(Cause(FailureReason.MISSING_VALUE.name, term, path, listOf(id))))
    }

    /** A key of an entry's data, else of its extra. */
    private fun fieldOf(row: Map<String, Any?>, key: String): Any? =
        FieldReading.valueAt(row, "data.$key") ?: FieldReading.valueAt(row, "extra.$key")

    companion object {
        /**
         * The whole years or days between two instants, each taken at the user's day it is in
         * ([function]); below 0 when the second day comes first. A year is complete on the day of
         * the first date, the 28th of February for a 29th in a year without one (YearlyDays).
         */
        fun between(function: Formula.Function, days: List<Outcome>, calendar: TimeResolver): Outcome {
            val failed = days.filterIsInstance<Outcome.Failed>()
            if (failed.isNotEmpty()) return Outcome.Failed(failed.flatMap { it.causes })
            val (from, to) = days.map { calendar.dateOf((it as Outcome.Value).number.toLong()) }
            fun years(from: java.time.LocalDate, to: java.time.LocalDate): Int =
                (to.year - from.year).let { if (from.plusYears(it.toLong()) > to) it - 1 else it }
            return Outcome.Value(when {
                function == Formula.Function.DAYS -> java.time.temporal.ChronoUnit.DAYS.between(from, to).toDouble()
                from <= to -> years(from, to).toDouble()
                else -> (-years(to, from)).toDouble()
            })
        }
    }
}
