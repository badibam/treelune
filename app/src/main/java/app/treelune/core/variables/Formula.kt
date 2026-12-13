package app.treelune.core.variables

/**
 * A formula as its text reads: numbers, names, `+ - × ÷` (`*` and `/` too), parentheses, and the
 * functions of [Function], their arguments parted by commas (`min(fait, attendu)`). The app reads it into this tree and computes it; it never runs it as
 * code (docs/DATA.md, « Variables »).
 *
 * A name is a word of letters, digits and `_`, accents included (`quantité`), possibly dotted to
 * read through a reference (`aliment.kcal_100g`). A variable's value named in a stored formula is
 * written `{var:ID.key}`, its key always there, even for a variable of one value, so that a value
 * added later makes nothing that read it ambiguous; the text shows it under the variable's current
 * name, followed by `.key` for a variable of several values. A function is stored and read by the AI
 * under its English name (`hours()`); the screen shows it and accepts it in the app's language
 * (`heures()`), from the strings.
 */
sealed interface Formula {
    data class Number(val value: Double) : Formula
    data class Name(val name: String) : Formula
    data class VariableRef(val id: String, val key: String) : Formula
    data class Negate(val operand: Formula) : Formula
    data class Binary(val op: Operator, val left: Formula, val right: Formula) : Formula
    data class Call(val function: Function, val arguments: List<Formula>) : Formula

    /** `now()`: the instant the formula is computed at, in milliseconds, an instant like a date read. */
    data object Now : Formula

    enum class Operator(val symbol: String) { PLUS("+"), MINUS("-"), TIMES("×"), DIVIDE("÷") }

    /**
     * A function, added for a real case only: the first ones turn a duration into a number of
     * units, of one argument; [NOW] takes no argument and gives the instant computed at (the time
     * since a meal); [MIN] and [MAX] the smallest and the largest of two arguments or more (a day
     * counted at most at what was expected: `min(fait, attendu)`); [DAY_AT] a time of day placed
     * in the app's day of an instant, an instant (`coucher - day_at(attendus.coucher, now())`, how
     * late past the bedtime expected), by the rule of TimePoint.DayTime: its first argument the
     * time, its second the instant whose day it is placed in, its third, optional, a whole number
     * of days away from that day, written in the formula (`day_at(attendus.coucher, now(), -1)`,
     * the day before's), 0 when absent; [YEARS] and [DAYS] the whole years and the whole days from a
     * day to another, each a day read or the app's day of an instant, below 0 when the second comes
     * first (`years(naissance, now())`, an age). [canonical] is its name as stored and as the AI writes it.
     */
    enum class Function(val canonical: String, val millis: Double?) {
        HOURS("hours", 3_600_000.0), MINUTES("minutes", 60_000.0), SECONDS("seconds", 1_000.0),
        NOW("now", null), MIN("min", null), MAX("max", null), DAY_AT("day_at", null),
        YEARS("years", null), DAYS("days", null);

        /** Whether it takes two arguments or more, rather than one. */
        val several: Boolean get() = this == MIN || this == MAX

        /** Whether it counts from a day to another, the one place a day without a time is read. */
        val betweenDays: Boolean get() = this == YEARS || this == DAYS

        /** Whether it needs the user's calendar, which the evaluator holds: a leaf of its own. */
        val onCalendar: Boolean get() = this == DAY_AT || betweenDays

        /** Whether [count] arguments are what it takes. */
        fun takes(count: Int): Boolean = when (this) {
            MIN, MAX -> count > 1
            DAY_AT -> count == 2 || count == 3
            YEARS, DAYS -> count == 2
            else -> count == 1
        }

        companion object {
            /** Each function under its name in the app's language ([text], the shared strings), for the screen. */
            fun localized(text: (String) -> String): Map<String, Function> = entries.associateBy { text("formula_function_${it.canonical}") }
        }
    }

    /**
     * The formula's value, [leaf] giving each name's and each variable's. A leaf that fails, or a
     * division by zero, fails the whole with its causes, those of both sides when both fail: never
     * 0, never a partial result.
     */
    fun evaluate(leaf: (Formula) -> Outcome): Outcome = when (this) {
        is Number -> Outcome.Value(value)
        is Name, is VariableRef, is Now -> leaf(this)
        is Negate -> when (val o = operand.evaluate(leaf)) { is Outcome.Value -> Outcome.Value(-o.number); is Outcome.Failed -> o }
        // What needs the calendar, which the evaluator holds, is a leaf of its own
        is Call -> if (function.onCalendar) leaf(this) else {
            val values = arguments.map { it.evaluate(leaf) }
            val failed = values.filterIsInstance<Outcome.Failed>()
            when {
                failed.isNotEmpty() -> Outcome.Failed(failed.flatMap { it.causes })
                function == Function.MIN -> Outcome.Value(values.minOf { (it as Outcome.Value).number })
                function == Function.MAX -> Outcome.Value(values.maxOf { (it as Outcome.Value).number })
                else -> Outcome.Value((values.single() as Outcome.Value).number / function.millis!!)
            }
        }
        is Binary -> {
            val l = left.evaluate(leaf)
            val r = right.evaluate(leaf)
            when {
                l is Outcome.Failed || r is Outcome.Failed ->
                    Outcome.Failed((l as? Outcome.Failed)?.causes.orEmpty() + (r as? Outcome.Failed)?.causes.orEmpty())
                else -> {
                    val a = (l as Outcome.Value).number
                    val b = (r as Outcome.Value).number
                    when (op) {
                        Operator.PLUS -> Outcome.Value(a + b)
                        Operator.MINUS -> Outcome.Value(a - b)
                        Operator.TIMES -> Outcome.Value(a * b)
                        Operator.DIVIDE -> if (b == 0.0) Outcome.Failed(listOf(Cause(Cause.DIVISION_BY_ZERO))) else Outcome.Value(a / b)
                    }
                }
            }
        }
    }

    /** Whether the formula calls [function] somewhere. */
    fun calls(function: Function): Boolean = when (this) {
        is Number, is Name, is VariableRef -> false
        is Now -> function == Function.NOW
        is Negate -> operand.calls(function)
        is Binary -> left.calls(function) || right.calls(function)
        is Call -> this.function == function || arguments.any { it.calls(function) }
    }

    /**
     * What the formula reads, looked up before it is computed: its names, its variables, `now()`,
     * and what needs the calendar, after the leaves of its arguments; the offset of a time placed
     * in a day is a number written there, no leaf.
     */
    fun leaves(): Set<Formula> = when (this) {
        is Name, is VariableRef, is Now -> setOf(this)
        is Number -> emptySet()
        is Negate -> operand.leaves()
        is Binary -> left.leaves() + right.leaves()
        is Call -> arguments.flatMap { it.leaves() }.toSet() + listOfNotNull(this.takeIf { function.onCalendar })
    }

    /** Every argument of `years()` and `days()` in the formula, a day each. */
    fun dayArguments(): List<Formula> = when (this) {
        is Number, is Name, is VariableRef, is Now -> emptyList()
        is Negate -> operand.dayArguments()
        is Binary -> left.dayArguments() + right.dayArguments()
        is Call -> (if (function.betweenDays) arguments else emptyList()) + arguments.flatMap { it.dayArguments() }
    }

    /** Every name the formula reads, in order of appearance. */
    fun names(): List<String> = when (this) {
        is Number, is VariableRef, is Now -> emptyList()
        is Name -> listOf(name)
        is Negate -> operand.names()
        is Binary -> left.names() + right.names()
        is Call -> arguments.flatMap { it.names() }
    }

    /** Every variable the formula reads by id. */
    fun variableIds(): List<String> = when (this) {
        is Number, is Name, is Now -> emptyList()
        is VariableRef -> listOf(id)
        is Negate -> operand.variableIds()
        is Binary -> left.variableIds() + right.variableIds()
        is Call -> arguments.flatMap { it.variableIds() }
    }

    /** The tree with each name [replace] gives a node for replaced by it: a variable's name by its id. */
    fun mapNames(replace: (String) -> Formula?): Formula = when (this) {
        is Number, is VariableRef, is Now -> this
        is Name -> replace(name) ?: this
        is Negate -> Negate(operand.mapNames(replace))
        is Binary -> Binary(op, left.mapNames(replace), right.mapNames(replace))
        is Call -> Call(function, arguments.map { it.mapNames(replace) })
    }

    /** Every variable's value the formula reads. */
    fun variableRefs(): List<VariableRef> = when (this) {
        is Number, is Name, is Now -> emptyList()
        is VariableRef -> listOf(this)
        is Negate -> operand.variableRefs()
        is Binary -> left.variableRefs() + right.variableRefs()
        is Call -> arguments.flatMap { it.variableRefs() }
    }

    /** The formula written back as text, a variable's value by [variableName], a function by [functionName] (its English name by default). */
    fun text(variableName: (VariableRef) -> String, functionName: (Function) -> String = { it.canonical }): String = write(this, variableName, functionName, 0)

    companion object {
        /** Reads [text], or says where it does not read; a function by its English name, or by one of [aliases]. */
        fun parse(text: String, aliases: Map<String, Function> = emptyMap()): Parsed = Parser(text, aliases).parse()

        /** The whole number of days [node] writes as day_at's third argument (`-1`, `2`); null for anything else. */
        fun dayOffset(node: Formula): Int? = when (node) {
            is Number -> node.value.takeIf { it % 1.0 == 0.0 && kotlin.math.abs(it) <= 36_500 }?.toInt()
            is Negate -> (node.operand as? Number)?.let { dayOffset(it) }?.let { -it }
            else -> null
        }

        /** A variable's value as a stored formula writes it. */
        fun stored(ref: VariableRef): String = "{var:${ref.id}.${ref.key}}"

        private fun write(node: Formula, variableName: (VariableRef) -> String, functionName: (Function) -> String, parent: Int): String = when (node) {
            is Number -> if (node.value % 1.0 == 0.0 && kotlin.math.abs(node.value) < 1e15) node.value.toLong().toString() else node.value.toString()
            is Name -> node.name
            is VariableRef -> variableName(node)
            is Negate -> "-" + write(node.operand, variableName, functionName, 3)
            is Call -> functionName(node.function) + "(" + node.arguments.joinToString(", ") { write(it, variableName, functionName, 0) } + ")"
            is Now -> functionName(Function.NOW) + "()"
            is Binary -> {
                val level = if (node.op == Operator.PLUS || node.op == Operator.MINUS) 1 else 2
                // The right side of - and ÷ keeps its parentheses at the same level: a - (b - c)
                val right = write(node.right, variableName, functionName, if (node.op == Operator.MINUS || node.op == Operator.DIVIDE) level + 1 else level)
                val inner = write(node.left, variableName, functionName, level) + " ${node.op.symbol} " + right
                if (level < parent) "($inner)" else inner
            }
        }
    }

    /** A formula read, or where and why it does not read. */
    sealed interface Parsed {
        data class Read(val formula: Formula) : Parsed
        data class Unreadable(val position: Int, val problem: Problem, val detail: String = "") : Parsed
    }

    /** What stops a text from reading. */
    enum class Problem { EMPTY, UNEXPECTED, MISSING_CLOSING, MISSING_OPERAND, UNKNOWN_FUNCTION, BAD_NUMBER, ARGUMENTS }
}

/** A recursive descent over the text: sums of products of signed factors. */
private class Parser(private val text: String, private val aliases: Map<String, Formula.Function>) {
    private var at = 0

    private class Stop(val position: Int, val problem: Formula.Problem, val detail: String = "") : Exception()

    fun parse(): Formula.Parsed = try {
        skipSpaces()
        if (at >= text.length) throw Stop(0, Formula.Problem.EMPTY)
        val formula = sum()
        skipSpaces()
        if (at < text.length) throw Stop(at, Formula.Problem.UNEXPECTED, text[at].toString())
        Formula.Parsed.Read(formula)
    } catch (stop: Stop) {
        Formula.Parsed.Unreadable(stop.position, stop.problem, stop.detail)
    }

    private fun skipSpaces() { while (at < text.length && text[at].isWhitespace()) at++ }

    private fun peek(): Char? { skipSpaces(); return text.getOrNull(at) }

    private fun sum(): Formula {
        var left = product()
        while (true) {
            val op = when (peek()) { '+' -> Formula.Operator.PLUS; '-', '−' -> Formula.Operator.MINUS; else -> return left }
            at++
            left = Formula.Binary(op, left, product())
        }
    }

    private fun product(): Formula {
        var left = factor()
        while (true) {
            val op = when (peek()) { '*', '×' -> Formula.Operator.TIMES; '/', '÷' -> Formula.Operator.DIVIDE; else -> return left }
            at++
            left = Formula.Binary(op, left, factor())
        }
    }

    private fun factor(): Formula {
        val c = peek() ?: throw Stop(at, Formula.Problem.MISSING_OPERAND)
        return when {
            c == '-' || c == '−' -> { at++; Formula.Negate(factor()) }
            c == '(' -> {
                val open = at
                at++
                val inner = sum()
                if (peek() != ')') throw Stop(open, Formula.Problem.MISSING_CLOSING)
                at++
                inner
            }
            c == '{' -> variableRef()
            c.isDigit() || c == '.' -> number()
            c.isLetter() || c == '_' -> nameOrCall()
            else -> throw Stop(at, if (c == ')' || c in "+*/×÷") Formula.Problem.MISSING_OPERAND else Formula.Problem.UNEXPECTED, c.toString())
        }
    }

    private fun number(): Formula {
        val start = at
        while (at < text.length && (text[at].isDigit() || text[at] == '.')) at++
        val value = text.substring(start, at).toDoubleOrNull() ?: throw Stop(start, Formula.Problem.BAD_NUMBER, text.substring(start, at))
        return Formula.Number(value)
    }

    private fun nameOrCall(): Formula {
        val start = at
        while (at < text.length && (text[at].isLetterOrDigit() || text[at] == '_' ||
                (text[at] == '.' && text.getOrNull(at + 1)?.let { it.isLetter() || it == '_' } == true))) at++
        val name = text.substring(start, at)
        if (peek() != '(') return Formula.Name(name)
        val function = Formula.Function.entries.firstOrNull { it.canonical == name.lowercase() } ?: aliases[name.lowercase()]
            ?: throw Stop(start, Formula.Problem.UNKNOWN_FUNCTION, name)
        val open = at
        at++
        // now() takes nothing between its parentheses
        if (function == Formula.Function.NOW) {
            if (peek() != ')') throw Stop(open, Formula.Problem.MISSING_CLOSING)
            at++
            return Formula.Now
        }
        val arguments = mutableListOf(sum())
        while (peek() == ',') { at++; arguments.add(sum()) }
        if (peek() != ')') throw Stop(open, Formula.Problem.MISSING_CLOSING)
        at++
        // min and max compare two values or more; a unit converts one; day_at places a time in
        // the day of an instant, so many days away, a whole number written there; years and days
        // count from one day to another
        if (!function.takes(arguments.size)) throw Stop(start, Formula.Problem.ARGUMENTS, name)
        if (function == Formula.Function.DAY_AT && arguments.size == 3 && Formula.dayOffset(arguments[2]) == null) throw Stop(start, Formula.Problem.ARGUMENTS, name)
        return Formula.Call(function, arguments)
    }

    private fun variableRef(): Formula {
        val start = at
        val end = text.indexOf('}', start)
        val inside = if (end < 0) "" else text.substring(start + 1, end)
        // `var:ID.key`, the key after the last dot
        val ref = inside.removePrefix("var:")
        if (!inside.startsWith("var:") || '.' !in ref || ref.startsWith('.') || ref.endsWith('.')) throw Stop(start, Formula.Problem.UNEXPECTED, "{")
        at = end + 1
        return Formula.VariableRef(ref.substringBeforeLast('.'), ref.substringAfterLast('.'))
    }
}

/** What a formula or one of its terms gives: a number (a duration in milliseconds), or why not. */
sealed interface Outcome {
    data class Value(val number: Double) : Outcome
    data class Failed(val causes: List<Cause>) : Outcome
}

/**
 * Why a value is missing, as data: the reason (a reading's FailureReason, or one of the
 * formula's own), the term or variable it comes from, the field, the entries to correct.
 */
data class Cause(val reason: String, val term: String? = null, val field: String? = null, val entries: List<String> = emptyList()) {
    companion object {
        const val DIVISION_BY_ZERO = "DIVISION_BY_ZERO"
        const val VARIABLE_DELETED = "VARIABLE_DELETED"
        const val REFERENCE_BROKEN = "REFERENCE_BROKEN"
        const val LOOP = "LOOP"
        const val UNKNOWN_NAME = "UNKNOWN_NAME"
        const val UNREADABLE = "UNREADABLE"
        const val NOT_A_NUMBER = "NOT_A_NUMBER"
        const val UNKNOWN_VALUE = "UNKNOWN_VALUE"
    }
}
