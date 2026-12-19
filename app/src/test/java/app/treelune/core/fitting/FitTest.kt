package app.treelune.core.fitting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/**
 * A line fitted to points: each method finds again the shape its points were made from, waits for
 * one point more than what determines it, and says what it cannot read rather than leave it out.
 */
class FitTest {

    private fun points(xs: Iterable<Int>, y: (Double) -> Double) = xs.map { FitPoint(it.toDouble(), y(it.toDouble())) }
    private fun line(result: FitResult) = result as FitResult.Line

    @Test
    fun `each method finds the shape its points were made from`() {
        val shapes = mapOf<FitMethod, (Double) -> Double>(
            FitMethod.LINEAR to { x -> 3 - 0.5 * x },
            FitMethod.QUAD to { x -> 1 + x * x },
            FitMethod.POLY to { x -> x.pow(3) - 2 * x },
            FitMethod.LOG to { x -> 2 + 3 * ln(x) },
            FitMethod.EXP to { x -> 2 * exp(0.3 * x) },
            FitMethod.POW to { x -> 2 * x.pow(1.5) },
            FitMethod.LOESS to { x -> 3 - 0.5 * x }
        )
        assertEquals(FitMethod.entries.toSet(), shapes.keys)
        shapes.forEach { (method, shape) ->
            val fitted = line(Fit.of(points(1..12, shape).shuffled(java.util.Random(1)), method))
            listOf(1.0, 4.5, 12.0).forEach { assertEquals("$method at $it", shape(it), fitted.at(it), 1e-6 * maxOf(1.0, shape(it))) }
        }
    }

    @Test
    fun `a straight line over instants keeps its slope, and is the only one to have one`() {
        val day = 86_400_000.0
        val start = 1_790_000_000_000.0
        val fitted = line(Fit.of((0..60).map { FitPoint(start + it * day, 75 - 0.04 * it + if (it % 2 == 0) 0.3 else -0.3) }, FitMethod.LINEAR))
        assertEquals(-0.04, fitted.slope!! * day, 0.001)
        assertEquals(75 - 0.04 * 90, fitted.at(start + 90 * day), 0.05)
        assertNull(line(Fit.of(points(1..9) { it }, FitMethod.QUAD)).slope)
    }

    @Test
    fun `a line waits for one point more than what determines it`() {
        fun needed(method: FitMethod, order: Int = 3, bandwidth: Double = 0.3) = (Fit.of(points(1..2) { it }, method, order, bandwidth) as FitResult.TooFew).needed
        assertEquals(3, needed(FitMethod.LINEAR))
        assertEquals(4, needed(FitMethod.QUAD))
        assertEquals(6, needed(FitMethod.POLY, order = 4))
        assertEquals(10, needed(FitMethod.LOESS))
        assertEquals(3, needed(FitMethod.LOESS, bandwidth = 1.0))
        assertTrue(Fit.of(points(1..3) { it }, FitMethod.LINEAR) is FitResult.Line)
        assertEquals(FitResult.TooFewPlaces, Fit.of(listOf(FitPoint(1.0, 1.0), FitPoint(1.0, 2.0), FitPoint(1.0, 3.0)), FitMethod.LINEAR))
    }

    @Test
    fun `a value at zero or below is said, for the methods that do not read it`() {
        val fromZero = points(0..9) { it }
        assertEquals(FitResult.NotPositive(x = true, y = false), Fit.of(fromZero, FitMethod.LOG))
        assertEquals(FitResult.NotPositive(x = false, y = true), Fit.of(fromZero, FitMethod.EXP))
        assertEquals(FitResult.NotPositive(x = true, y = true), Fit.of(fromZero, FitMethod.POW))
        assertTrue(Fit.of(fromZero, FitMethod.LINEAR) is FitResult.Line)
    }

    @Test
    fun `a smooth curve follows a bend, and one odd value does not pull it away`() {
        fun bend(x: Double) = if (x < 20) x else 40 - x
        // Measures wobble: without any gap to the curve, nothing would say what an odd value is
        val random = java.util.Random(1)
        val odd = points(0..40, ::bend).map { if (it.x == 10.0) it.copy(y = 100.0) else it.copy(y = it.y + random.nextGaussian() * 0.3) }
        val fitted = line(Fit.of(odd, FitMethod.LOESS))
        assertEquals(10.0, fitted.at(10.0), 1.0)
        assertEquals(10.0, fitted.at(30.0), 1.0)
        // Many points at one place: their mean, never a division by zero
        val stacked = line(Fit.of((0 until 20).map { FitPoint(if (it < 12) 1.0 else 2.0, it.toDouble()) }, FitMethod.LOESS))
        assertTrue(stacked.at(1.0).isFinite() && stacked.at(1.5).isFinite())
    }
}
