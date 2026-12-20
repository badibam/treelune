package app.treelune.tools.statistics

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

/** What varies on the rows of a link, row by row: a number, or the group the row falls in. */
sealed interface Cause {
    val size: Int
    fun known(row: Int): Boolean

    /** This cause read [lag] rows earlier: the row i holds what the row i - lag had. */
    fun earlier(lag: Int): Cause

    /** A number per row, NaN where it is not known. */
    class Numbers(val values: DoubleArray) : Cause {
        override val size get() = values.size
        override fun known(row: Int) = !values[row].isNaN()
        override fun earlier(lag: Int) = Numbers(DoubleArray(size) { if (it < lag) Double.NaN else values[it - lag] })
    }

    /** A group per row, from 0 to [count] - 1, [NONE] where it is not known. */
    class Groups(val of: IntArray, val count: Int) : Cause {
        override val size get() = of.size
        override fun known(row: Int) = of[row] != NONE
        override fun earlier(lag: Int) = Groups(IntArray(size) { if (it < lag) NONE else of[it - lag] }, count)
    }

    companion object {
        const val NONE = -1
    }
}

/**
 * What chance gives of a link: [share], the part of the [trials] made by chance, the rows as they
 * are among them, whose gap is at least as large.
 */
data class Chance(val share: Double, val trials: Int) {
    /** Whether chance was tried enough times to ever fall to the threshold. */
    val enough: Boolean get() = 1.0 / (trials + 1) <= THRESHOLD
    val clear: Boolean get() = enough && share <= THRESHOLD

    companion object {
        const val THRESHOLD = 0.05
    }
}

/**
 * The computation of a link between what varies (A, a [Cause]) and what is looked at (B, a number
 * per row), and of what chance gives in its place (docs/TOOLS.md, « Statistics »).
 *
 * The size of a link is, for groups, the highest mean of B less the lowest, whatever the number of
 * groups; for numbers, the slope of B on A. Chance is the same size computed on rows put together
 * otherwise: where the rows follow one another in time, B moved against A by every possible number
 * of rows, the end coming back to the start, so that each keeps its own rhythms; where they do not,
 * B dealt again among the rows.
 *
 * With a context, a group per row (the weekday), each row is first freed of its context's mean, A
 * as well as B: Saturdays are compared with Saturdays.
 */
object Links {

    /** The most moves tried: beyond, they are taken evenly among all. */
    private const val MAX_MOVES = 2000

    /** How many times B is dealt again where the rows have no order in time. */
    private const val DEALS = 2000

    /** How many times an experiment's draw is made again for its verdict. */
    private const val REDRAWS = 10_000

    /** What rounding alone may put between two equal sizes. */
    private const val EPSILON = 1e-9

    /** Pairs a row of A with the row of B it is read with: the row itself, or another by chance. */
    fun interface Order { operator fun get(row: Int): Int }

    private val ITSELF = Order { it }

    /** A, B and the context of the same rows, the rows no pair of which is known left out at both ends. */
    class Rows(val a: Cause, val b: DoubleArray, val context: Cause.Groups? = null) {
        init { require(a.size == b.size && (context == null || context.size == b.size)) { "A, B and the context are of the same rows" } }

        val size get() = b.size
        fun known(row: Int) = a.known(row) && !b[row].isNaN() && context?.known(row) != false

        /** How many rows hold both. */
        val count: Int get() = (0 until size).count { known(it) }

        /** These rows from the first to the last where both have begun and neither has ended. */
        fun inTime(): Rows {
            val ofA = (0 until size).filter { a.known(it) }
            val ofB = (0 until size).filter { !b[it].isNaN() }
            if (ofA.isEmpty() || ofB.isEmpty()) return this
            val from = maxOf(ofA.first(), ofB.first())
            val to = minOf(ofA.last(), ofB.last())
            if (to < from) return this
            fun cut(groups: Cause.Groups) = Cause.Groups(groups.of.copyOfRange(from, to + 1), groups.count)
            return Rows(when (a) {
                is Cause.Numbers -> Cause.Numbers(a.values.copyOfRange(from, to + 1))
                is Cause.Groups -> cut(a)
            }, b.copyOfRange(from, to + 1), context?.let { cut(it) })
        }
    }

    /** The moves chance tries over [size] rows: every one in time, B dealt again otherwise, the same at each reading. */
    private fun orders(size: Int, inTime: Boolean): Sequence<Order> = if (inTime) {
        val moves = size - 1
        val tried = minOf(moves, MAX_MOVES)
        (0 until tried).asSequence().map { i -> 1 + (i.toLong() * moves / tried).toInt() }.map { move -> Order { row -> (row + move).let { if (it >= size) it - size else it } } }
    } else {
        // The same deals each time: a question read twice gives the same answer
        val random = Random(size)
        val rows = IntArray(size) { it }
        (0 until DEALS).asSequence().map { rows.shuffle(random); Order { row -> rows[row] } }
    }

    // -----------------------------------------------------------------------------------------
    // The size of a link
    // -----------------------------------------------------------------------------------------

    /** The size of the link of [rows]: the gap between its groups, or its slope; null when nothing can be compared. */
    fun size(rows: Rows): Double? = measure(rows).let { it(ITSELF) }

    /** What measures the size of [rows] in any order, their contexts' means taken out once. */
    private fun measure(rows: Rows): (Order) -> Double? {
        if (rows.context == null) return when (val a = rows.a) {
            is Cause.Groups -> { order -> gap(a, rows.b, order) }
            is Cause.Numbers -> { order -> solved(listOf(a.values), rows.b, order)?.first() }
        }
        val used = (0 until rows.size).filter { rows.known(it) }
        val context = rows.context
        /** [values] freed of their context's mean, over the rows where everything is known. */
        fun freed(values: (Int) -> Double): DoubleArray {
            val sums = DoubleArray(context.count)
            val counts = IntArray(context.count)
            used.forEach { sums[context.of[it]] += values(it); counts[context.of[it]]++ }
            return DoubleArray(rows.size) { Double.NaN }.also { freed -> used.forEach { freed[it] = values(it) - sums[context.of[it]] / counts[context.of[it]] } }
        }
        val b = freed { rows.b[it] }
        return when (val a = rows.a) {
            is Cause.Numbers -> freed { a.values[it] }.let { freedA -> { order -> solved(listOf(freedA), b, order)?.first() } }
            is Cause.Groups -> {
                // The first group is what the others are compared with
                val present = used.map { a.of[it] }.distinct().sorted()
                val others = present.drop(1).map { group -> freed { if (a.of[it] == group) 1.0 else 0.0 } }
                if (others.isEmpty()) { _ -> null } else { order -> solved(others, b, order)?.let { maxOf(it.max(), 0.0) - minOf(it.min(), 0.0) } }
            }
        }
    }

    /** The highest mean of [b] by group less the lowest; null with fewer than two groups. */
    private fun gap(a: Cause.Groups, b: DoubleArray, order: Order): Double? {
        val sums = DoubleArray(a.count)
        val counts = IntArray(a.count)
        for (row in b.indices) {
            val group = a.of[row]
            val value = b[order[row]]
            if (group == Cause.NONE || value.isNaN()) continue
            sums[group] += value
            counts[group]++
        }
        var highest = Double.NEGATIVE_INFINITY
        var lowest = Double.POSITIVE_INFINITY
        var groups = 0
        for (group in 0 until a.count) if (counts[group] > 0) {
            val mean = sums[group] / counts[group]
            highest = maxOf(highest, mean)
            lowest = minOf(lowest, mean)
            groups++
        }
        return if (groups < 2) null else highest - lowest
    }

    /** How much [b] changes for one of each of [causes], the others kept equal, by least squares; null when they cannot be told apart. */
    private fun solved(causes: List<DoubleArray>, b: DoubleArray, order: Order): DoubleArray? {
        val k = causes.size
        val means = DoubleArray(k + 1)
        var count = 0
        for (row in b.indices) {
            val value = b[order[row]]
            if (value.isNaN() || causes[0][row].isNaN()) continue
            for (i in 0 until k) means[i] += causes[i][row]
            means[k] += value
            count++
        }
        if (count < 3) return null
        for (i in 0..k) means[i] /= count.toDouble()
        val m = Array(k) { DoubleArray(k + 1) }
        for (row in b.indices) {
            val value = b[order[row]]
            if (value.isNaN() || causes[0][row].isNaN()) continue
            for (i in 0 until k) {
                val x = causes[i][row] - means[i]
                for (j in 0 until k) m[i][j] += x * (causes[j][row] - means[j])
                m[i][k] += x * (value - means[k])
            }
        }
        val scale = DoubleArray(k) { m[it][it] }
        for (column in 0 until k) {
            val pivot = (column until k).maxByOrNull { abs(m[it][column]) }!!
            if (abs(m[pivot][column]) <= EPSILON * scale[column] || m[pivot][column] == 0.0) return null
            m[column] = m[pivot].also { m[pivot] = m[column] }
            for (row in 0 until k) if (row != column) {
                val factor = m[row][column] / m[column][column]
                for (i in column..k) m[row][i] -= factor * m[column][i]
            }
        }
        return DoubleArray(k) { m[it][k] / m[it][it] }
    }

    // -----------------------------------------------------------------------------------------
    // Chance
    // -----------------------------------------------------------------------------------------

    /** What chance gives of the link of [rows], which follow one another in time or not; null when nothing can be compared. */
    fun chance(rows: Rows, inTime: Boolean): Chance? {
        val kept = if (inTime) rows.inTime() else rows
        val measure = measure(kept)
        val observed = abs(measure(ITSELF) ?: return null)
        var trials = 0
        var reached = 0
        orders(kept.size, inTime).forEach { order ->
            val size = measure(order) ?: return@forEach
            trials++
            if (abs(size) >= observed * (1 - EPSILON)) reached++
        }
        return Chance((1.0 + reached) / (1 + trials), trials)
    }

    /**
     * How strong the link of [a] with [b] is, in what links of every kind share: its gap over the
     * usual variation of B; for numbers, what B changes between a low and a high A (one variation
     * of A under its mean and one over), over the variation of B. Null when nothing can be compared.
     */
    fun strength(a: Cause, b: DoubleArray): Double? = strength(a, b, ITSELF)

    private fun strength(a: Cause, b: DoubleArray, order: Order): Double? {
        var count = 0
        var sumA = 0.0
        var sumB = 0.0
        var squaresA = 0.0
        var squaresB = 0.0
        val numbers = (a as? Cause.Numbers)?.values
        // Around a first value: the squares of instants are too large to subtract
        var firstA = Double.NaN
        var firstB = Double.NaN
        for (row in b.indices) {
            val value = b[order[row]]
            if (value.isNaN() || !a.known(row)) continue
            if (count == 0) { firstB = value; firstA = numbers?.get(row) ?: 0.0 }
            val x = (numbers?.get(row) ?: 0.0) - firstA
            val y = value - firstB
            count++
            sumA += x; squaresA += x * x
            sumB += y; squaresB += y * y
        }
        if (count < 3) return null
        val variationB = sqrt(maxOf(0.0, squaresB / count - (sumB / count) * (sumB / count)))
        if (variationB <= EPSILON) return null
        if (a is Cause.Groups) return gap(a, b, order)?.div(variationB)
        val variationA = sqrt(maxOf(0.0, squaresA / count - (sumA / count) * (sumA / count)))
        return solved(listOf(numbers!!), b, order)?.first()?.let { abs(it) * 2 * variationA / variationB }
    }

    /**
     * What chance gives of each of several links tried with the same [b], in their order, each held
     * to the strongest of all: at each move of B, the strongest of the links is kept, and a link is
     * clear only when it beats those. Null for a link where nothing can be compared.
     */
    fun chances(causes: List<Cause>, b: DoubleArray, inTime: Boolean): List<Chance?> {
        // The rows where B has begun and has not ended
        val known = b.indices.filter { !b[it].isNaN() }
        if (known.isEmpty()) return causes.map { null }
        val (from, to) = if (inTime) known.first() to known.last() else 0 to b.size - 1
        fun cut(cause: Cause): Cause = when (cause) {
            is Cause.Numbers -> Cause.Numbers(cause.values.copyOfRange(from, to + 1))
            is Cause.Groups -> Cause.Groups(cause.of.copyOfRange(from, to + 1), cause.count)
        }
        val keptB = b.copyOfRange(from, to + 1)
        val kept = causes.map { cut(it) }
        val observed = kept.map { strength(it, keptB) }
        val strongest = orders(keptB.size, inTime).mapNotNull { order ->
            kept.indices.filter { observed[it] != null }.mapNotNull { strength(kept[it], keptB, order) }.maxOrNull()
        }.toList()
        return observed.map { size -> size?.let { s -> Chance((1.0 + strongest.count { it >= s * (1 - EPSILON) }) / (1 + strongest.size), strongest.size) } }
    }

    // -----------------------------------------------------------------------------------------
    // An experiment
    // -----------------------------------------------------------------------------------------

    /** The mean of [values] where [drawn] is true less the mean where it is false; null when a side has no value. */
    fun drawnGap(drawn: BooleanArray, values: DoubleArray): Double? {
        val sums = DoubleArray(2)
        val counts = IntArray(2)
        values.forEachIndexed { i, value -> if (!value.isNaN()) (if (drawn[i]) 0 else 1).let { sums[it] += value; counts[it]++ } }
        return if (counts.any { it == 0 }) null else sums[0] / counts[0] - sums[1] / counts[1]
    }

    /** What chance gives of the gap of an experiment: its draw made again, as many of each, thousands of times. */
    fun redrawn(drawn: BooleanArray, values: DoubleArray, random: Random): Chance? {
        val observed = abs(drawnGap(drawn, values) ?: return null)
        val again = drawn.copyOf()
        var trials = 0
        var reached = 0
        repeat(REDRAWS) {
            again.shuffle(random)
            val gap = drawnGap(again, values) ?: return@repeat
            trials++
            if (abs(gap) >= observed * (1 - EPSILON)) reached++
        }
        return Chance((1.0 + reached) / (1 + trials), trials)
    }

    /**
     * The next draw of an experiment of [count] draws, half of each side, after [first] of the
     * first side and [second] of the second: as if a list mixed beforehand were turned over line by
     * line — the same chances exactly —, without a list that could be read ahead. Over an odd
     * count, the side of the last one is drawn too.
     */
    fun nextDraw(count: Int, first: Int, second: Int, random: Random): Boolean {
        require(first + second < count) { "every draw is made" }
        val half = count / 2
        if (count % 2 == 0) return random.nextInt(count - first - second) < half - first
        // Each side may take the one in excess: a side is drawn by the lists left that begin with it
        val left = count - first - second
        fun lists(firstLeft: Int): Double = if (firstLeft < 0 || firstLeft > left) 0.0 else choices(left, firstLeft)
        fun beginningWithFirst(firstLeft: Int): Double = if (firstLeft < 1 || firstLeft > left) 0.0 else choices(left - 1, firstLeft - 1)
        val all = lists(half - first) + lists(half + 1 - first)
        return random.nextDouble() * all < beginningWithFirst(half - first) + beginningWithFirst(half + 1 - first)
    }

    /** How many ways to choose [k] among [n]. */
    private fun choices(n: Int, k: Int): Double = (1..k).fold(1.0) { product, i -> product * (n - k + i) / i }
}
