package app.treelune.core.variables

import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType

/**
 * The type and settings a formula's value takes, deduced from what it reads (docs/DATA.md,
 * « Variables »): a reduction keeps its source's, an operation the ones its two sides share
 * (km + km, a duration × 2), a number written in the formula taking the other side's
 * (`(mange - depense) / 7` stays in kcal), and anything else is a bare number (`km / heures(temps)`).
 * The user completes what this does not give (the unit "km/h") and corrects a setting.
 *
 * An instant (`now()`, a date read, DATETIME) enters a formula only to be subtracted from
 * another, which gives a duration (`now() - dernier_repas`, the time since a meal), or in a `min`
 * or a `max` of instants alone, which gives the earliest or the latest of them. Anything else
 * done with one has no meaning and is refused ([problem]): an instant is milliseconds since 1970,
 * a number that added, multiplied or turned into hours would give a value nobody meant.
 *
 * A time of day (a variable's TIME value, « 22:00 ») enters only as the first argument of
 * `day_at()`, which places it in the day of the instant its second argument gives and gives an
 * instant: a time alone says no day, and anything else done with it would have to choose one.
 *
 * A day without a time (a DATE field read) enters only as an argument of `years()` or `days()`,
 * which take instants too and give a whole number: subtracted as an instant is, it would give
 * hours nobody noted.
 */
object FormulaType {

    /** A bare number: a NUMERIC with two decimals and no unit. */
    val BARE = Deduced(FieldType.NUMERIC, mapOf("decimals" to 2))

    /** What `years()` and `days()` give: a whole number without a unit. */
    private val WHOLE = Deduced(FieldType.NUMERIC, mapOf("decimals" to 0))

    /** A type and its settings, as a field carries them. */
    data class Deduced(val type: FieldType, val config: Map<String, Any>?)

    /** Why a formula's instants do not compute: [part] is the piece of the formula, as written. */
    sealed interface Problem {
        /** An instant in anything but a difference with another instant. */
        data class InstantMisused(val part: Formula) : Problem
        /** The whole is an instant, which no variable holds. */
        data object InstantResult : Problem
        /** A day read anywhere but in `years()` or `days()`: it is no instant and no number. */
        data class NotAnInstant(val part: Formula) : Problem
        /** A time of day anywhere but as the first argument of `day_at()`, the whole included. */
        data class TimeMisused(val part: Formula) : Problem
        /** `day_at()` given anything but a time of day to place. */
        data class TimeExpected(val part: Formula) : Problem
        /** `day_at()` given anything but an instant to place the time in the day of. */
        data class DayExpected(val part: Formula) : Problem
        /** `years()` or `days()` given anything but a day or an instant. */
        data class DateExpected(val part: Formula) : Problem
    }

    /**
     * What is wrong with the formula's instants, or null when it computes.
     *
     * @param leaf The field of a name or a variable the formula reads; null when unknown
     */
    fun problem(formula: Formula, leaf: (Formula) -> FieldDefinition?): Problem? = try {
        when (shape(formula, leaf)?.type) {
            FieldType.DATETIME -> Problem.InstantResult
            FieldType.TIME -> Problem.TimeMisused(formula)
            else -> null
        }
    } catch (stop: Stop) {
        stop.problem
    }

    /**
     * The type of a formula [problem] accepts.
     *
     * @param leaf The field of a name or a variable the formula reads, as its term or variable
     *   gives it; null when unknown, which makes the whole a bare number
     */
    fun deduce(formula: Formula, leaf: (Formula) -> FieldDefinition?): Deduced = shape(formula, leaf) ?: BARE

    private class Stop(val problem: Problem) : Exception()

    private fun instant(shape: Deduced?) = shape?.type == FieldType.DATETIME

    private fun time(shape: Deduced?) = shape?.type == FieldType.TIME

    /** [shape], refused as a time of day standing in [node]. */
    private fun noTime(shape: Deduced?, node: Formula): Deduced? = shape.also { if (time(it)) throw Stop(Problem.TimeMisused(node)) }

    /** Whether [node] reads a day without a time. */
    private fun leafDay(node: Formula, leaf: (Formula) -> FieldDefinition?): Boolean =
        (node is Formula.Name || node is Formula.VariableRef) && leaf(node)?.type == FieldType.DATE

    /** Null for a number written in the formula, which takes the type of what it meets. */
    private fun shape(node: Formula, leaf: (Formula) -> FieldDefinition?): Deduced? = when (node) {
        is Formula.Number -> null
        is Formula.Now -> Deduced(FieldType.DATETIME, null)
        is Formula.Name, is Formula.VariableRef -> leaf(node)?.let { field ->
            if (field.type == FieldType.DATE) throw Stop(Problem.NotAnInstant(node))
            Deduced(field.type, field.config)
        } ?: BARE
        is Formula.Negate -> noTime(shape(node.operand, leaf), node).also { if (instant(it)) throw Stop(Problem.InstantMisused(node)) }
        // A time of day placed in the day of an instant: an instant; its offset, a whole number
        // written there, checked when the text is read
        is Formula.Call -> if (node.function == Formula.Function.DAY_AT) {
            if (!time(shape(node.arguments[0], leaf))) throw Stop(Problem.TimeExpected(node))
            if (!instant(shape(node.arguments[1], leaf))) throw Stop(Problem.DayExpected(node))
            Deduced(FieldType.DATETIME, null)
        } else if (node.function.betweenDays) {
            node.arguments.forEach { day -> if (leafDay(day, leaf) || instant(shape(day, leaf))) Unit else throw Stop(Problem.DateExpected(node)) }
            WHOLE
        } else if (!node.function.several) BARE.also { if (instant(noTime(shape(node.arguments.single(), leaf), node))) throw Stop(Problem.InstantMisused(node)) } else {
            // The smallest or the largest keeps what its arguments share, as a sum does; of
            // instants, the earliest or the latest, an instant itself
            val shapes = node.arguments.map { noTime(shape(it, leaf), node) }
            when {
                shapes.all { instant(it) } -> Deduced(FieldType.DATETIME, null)
                shapes.any { instant(it) } -> throw Stop(Problem.InstantMisused(node))
                else -> shapes.filterNotNull().distinct().let { kinds -> if (kinds.size <= 1) kinds.firstOrNull() else BARE }
            }
        }
        is Formula.Binary -> {
            val left = noTime(shape(node.left, leaf), node)
            val right = noTime(shape(node.right, leaf), node)
            when {
                // The time between two instants
                instant(left) && instant(right) && node.op == Formula.Operator.MINUS -> Deduced(FieldType.DURATION, null)
                instant(left) || instant(right) -> throw Stop(Problem.InstantMisused(node))
                left == null -> right
                right == null -> left
                node.op == Formula.Operator.PLUS || node.op == Formula.Operator.MINUS -> if (left == right) left else BARE
                // A duration by a duration is a ratio; anything else multiplied by its own kind has no field type
                else -> BARE
            }
        }
    }
}
