package app.treelune.tools.statistics

import kotlin.math.floor
import kotlin.math.sqrt

/** One bar of a histogram: the values from [from] to [to], the last bar's end included, or the one value [from] when both are equal. */
data class Bar(val from: Double, val to: Double, val count: Int)

/** Numbers summed up: where they stand, how far apart, and how they are spread ([bars]). */
data class Description(
    val count: Int, val mean: Double, val median: Double,
    /** The half in the middle, from a quarter of the values to three quarters. */
    val low: Double, val high: Double,
    val min: Double, val max: Double, val variation: Double, val bars: List<Bar>
)

object Describe {

    /** The most different values that each make a bar of their own. */
    private const val DISTINCT = 12

    /** About how many bars, where values are gathered. */
    private const val BARS = 10

    /**
     * [values] summed up; null without any.
     *
     * @param steps The widths a bar may have, the smallest first, where round numbers are not what
     *   reads well (hours and minutes); empty for 1, 2 or 5 of a power of ten
     */
    fun of(values: List<Double>, steps: List<Double> = emptyList()): Description? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        val mean = sorted.average()
        return Description(sorted.size, mean, quantile(sorted, 0.5), quantile(sorted, 0.25), quantile(sorted, 0.75), sorted.first(), sorted.last(),
            sqrt(sorted.sumOf { (it - mean) * (it - mean) } / sorted.size), bars(sorted, steps))
    }

    /** The value [share] of [sorted] stand under, between the two nearest. */
    private fun quantile(sorted: List<Double>, share: Double): Double {
        val place = share * (sorted.size - 1)
        val under = floor(place).toInt()
        val over = minOf(under + 1, sorted.size - 1)
        return sorted[under] + (sorted[over] - sorted[under]) * (place - under)
    }

    private fun bars(sorted: List<Double>, steps: List<Double>): List<Bar> {
        val distinct = sorted.groupingBy { it }.eachCount()
        if (distinct.size <= DISTINCT) return distinct.entries.sortedBy { it.key }.map { Bar(it.key, it.key, it.value) }
        val wanted = (sorted.last() - sorted.first()) / BARS
        val width = steps.firstOrNull { it >= wanted } ?: round(wanted)
        val first = floor(sorted.first() / width)
        val counts = sorted.groupingBy { floor(it / width) }.eachCount()
        return (0..(floor(sorted.last() / width) - first).toInt()).map { i -> ((first + i) * width).let { Bar(it, it + width, counts[first + i] ?: 0) } }
    }

    /** The first of 1, 2, 5, 10… times a power of ten at least [wanted]. */
    fun round(wanted: Double): Double {
        val power = Math.pow(10.0, floor(Math.log10(wanted)))
        return listOf(1.0, 2.0, 5.0, 10.0).map { it * power }.first { it >= wanted * (1 - 1e-9) }
    }
}
