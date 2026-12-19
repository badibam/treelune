package app.treelune.core.fitting

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/** A measured point, in the numbers its axes are laid out in (an instant in milliseconds). */
data class FitPoint(val x: Double, val y: Double)

/**
 * The shapes a line fitted to points takes, the most useful first, named as Vega-Lite's
 * `regression` names its methods; LOESS is its other transform, `loess`.
 */
enum class FitMethod(val key: String) {
    LINEAR("linear"), LOESS("loess"), QUAD("quad"), POLY("poly"), LOG("log"), EXP("exp"), POW("pow");

    /** Whether it reads no x at zero or below; its result then depends on where x counts from, which a date has not. */
    val positiveX get() = this == LOG || this == POW

    /** Whether it reads no y at zero or below. */
    val positiveY get() = this == EXP || this == POW

    companion object {
        fun of(key: String): FitMethod? = entries.firstOrNull { it.key == key }
    }
}

/** What fitting a line to points gives: the line, or why there is none. */
sealed interface FitResult {
    /**
     * The line, its height at any x by [at] (not finite where it grows past any number).
     *
     * @property slope How much y changes for one of x; a straight line's alone
     */
    class Line(val slope: Double?, val at: (Double) -> Double) : FitResult

    /** Fewer points than one more than what determines the line: [needed] in all. */
    data class TooFew(val needed: Int) : FitResult

    /** Enough points, standing at too few different x for this shape. */
    data object TooFewPlaces : FitResult

    /** An [x] or a [y] at zero or below, which the method does not read. */
    data class NotPositive(val x: Boolean, val y: Boolean) : FitResult
}

/**
 * The one computation of a line fitted to points, by least squares: what a chart draws over its
 * points. Each method computes as Vega does under the same name.
 */
object Fit {

    const val DEFAULT_ORDER = 3
    const val DEFAULT_BANDWIDTH = 0.3

    /** The fewest neighbours a smooth curve reads at each place. */
    private const val MIN_NEIGHBOURS = 3

    /** How many times a smooth curve is computed again, the points far from it weighing less. */
    private const val ROBUST_PASSES = 2

    /**
     * The line of [method] through [points], in any order.
     *
     * @param order The degree of POLY
     * @param bandwidth The share of the points LOESS takes as neighbours at each place, in (0, 1]
     */
    fun of(points: List<FitPoint>, method: FitMethod, order: Int = DEFAULT_ORDER, bandwidth: Double = DEFAULT_BANDWIDTH): FitResult {
        // What determines the shape: as many points would leave nothing to fit
        val parameters = when (method) {
            FitMethod.QUAD -> 3
            FitMethod.POLY -> order + 1
            else -> 2
        }
        val needed = if (method == FitMethod.LOESS) maxOf(MIN_NEIGHBOURS, ceil(MIN_NEIGHBOURS / bandwidth - 1e-9).toInt()) else parameters + 1
        if (points.size < needed) return FitResult.TooFew(needed)
        val lowX = method.positiveX && points.any { it.x <= 0 }
        val lowY = method.positiveY && points.any { it.y <= 0 }
        if (lowX || lowY) return FitResult.NotPositive(lowX, lowY)
        if (points.distinctBy { it.x }.size < parameters) return FitResult.TooFewPlaces

        return when (method) {
            FitMethod.LINEAR -> polynomial(points, 1)
            FitMethod.QUAD -> polynomial(points, 2)
            FitMethod.POLY -> polynomial(points, order)
            FitMethod.LOG -> straight(points.map { FitPoint(ln(it.x), it.y) }).let { line -> FitResult.Line(null) { x -> line(ln(x)) } }
            // On the logarithm of y, each point weighing its y: the small values would lead otherwise
            FitMethod.EXP -> straight(points.map { FitPoint(it.x, ln(it.y)) }, points.map { it.y }).let { line -> FitResult.Line(null) { x -> exp(line(x)) } }
            FitMethod.POW -> straight(points.map { FitPoint(ln(it.x), ln(it.y)) }).let { line -> FitResult.Line(null) { x -> exp(line(ln(x))) } }
            FitMethod.LOESS -> smooth(points.sortedBy { it.x }, bandwidth)
        }
    }

    /** The weighted straight line through [points], computed around their mean: instants are too large to square. */
    private fun straight(points: List<FitPoint>, weights: List<Double>? = null): (Double) -> Double {
        fun weight(i: Int) = weights?.get(i) ?: 1.0
        val total = points.indices.sumOf { weight(it) }
        val mx = points.indices.sumOf { weight(it) * points[it].x } / total
        val my = points.indices.sumOf { weight(it) * points[it].y } / total
        val xx = points.indices.sumOf { weight(it) * (points[it].x - mx).pow(2) }
        val slope = if (xx == 0.0) 0.0 else points.indices.sumOf { weight(it) * (points[it].x - mx) * (points[it].y - my) } / xx
        return { x -> my + slope * (x - mx) }
    }

    /** The polynomial of [degree], on x brought between -1 and 1 so that its powers keep one size. */
    private fun polynomial(points: List<FitPoint>, degree: Int): FitResult.Line {
        val lo = points.minOf { it.x }
        val hi = points.maxOf { it.x }
        val middle = (lo + hi) / 2
        val half = (hi - lo) / 2
        val size = degree + 1
        // The normal equations, their right side in the last column
        val m = Array(size) { DoubleArray(size + 1) }
        points.forEach { p ->
            val t = (p.x - middle) / half
            val powers = DoubleArray(size).also { it[0] = 1.0; for (i in 1 until size) it[i] = it[i - 1] * t }
            for (i in 0 until size) {
                for (j in 0 until size) m[i][j] += powers[i] * powers[j]
                m[i][size] += powers[i] * p.y
            }
        }
        for (column in 0 until size) {
            val pivot = (column until size).maxByOrNull { abs(m[it][column]) }!!
            m[column] = m[pivot].also { m[pivot] = m[column] }
            for (row in 0 until size) if (row != column) {
                val factor = m[row][column] / m[column][column]
                for (k in column..size) m[row][k] -= factor * m[column][k]
            }
        }
        val coefficients = DoubleArray(size) { m[it][size] / m[it][it] }
        return FitResult.Line(if (degree == 1) coefficients[1] / half else null) { x ->
            val t = (x - middle) / half
            coefficients.foldRight(0.0) { c, sum -> sum * t + c }
        }
    }

    /**
     * The smooth curve (LOESS): at each place, the straight line of its nearest points, the
     * nearer the heavier; then again with the points far from the curve weighing less, so that
     * one odd value does not bend it.
     */
    private fun smooth(points: List<FitPoint>, bandwidth: Double): FitResult.Line {
        val neighbours = (bandwidth * points.size + 1e-9).toInt().coerceIn(MIN_NEIGHBOURS, points.size)
        val trust = DoubleArray(points.size) { 1.0 }
        repeat(ROBUST_PASSES) {
            val residuals = points.map { abs(it.y - local(points, neighbours, trust, it.x)) }
            val median = residuals.sorted()[residuals.size / 2]
            if (median < 1e-12) return@repeat
            residuals.forEachIndexed { i, r -> trust[i] = (1 - (r / (6 * median)).pow(2)).coerceAtLeast(0.0).pow(2) }
        }
        return FitResult.Line(null) { x -> local(points, neighbours, trust, x) }
    }

    /** The smooth curve at [x], from the [count] points nearest to it among [points], sorted by x. */
    private fun local(points: List<FitPoint>, count: Int, trust: DoubleArray, x: Double): Double {
        // The first x not under it, then the window widened toward the nearer side
        var from = points.binarySearch { it.x.compareTo(x) }.let { if (it < 0) -it - 1 else it }
        var to = from
        while (to - from < count) {
            if (from == 0) to++
            else if (to == points.size) from--
            else if (x - points[from - 1].x <= points[to].x - x) from--
            else to++
        }
        val near = points.subList(from, to)
        val reach = maxOf(abs(x - near.first().x), abs(near.last().x - x))
        val closeness = near.map { if (reach == 0.0) 1.0 else (1 - (abs(it.x - x) / reach).pow(3)).pow(3) }
        val weights = closeness.mapIndexed { i, c -> c * trust[from + i] }
        // Every near point distrusted, or at the very edge of the window: their closeness alone, then all alike
        val used = listOf(weights, closeness).firstOrNull { it.sum() > 1e-12 }
        return straight(near, used)(x)
    }
}
