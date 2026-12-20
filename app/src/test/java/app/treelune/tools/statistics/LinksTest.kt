package app.treelune.tools.statistics

import kotlin.math.sqrt
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What docs/TOOLS.md, « Statistics » promises of the computation, on days made up: how often a
 * link that does not exist is said clear, how often one that does is, with and without its
 * context, among many links, and by a draw.
 */
class LinksTest {

    private val days = 98

    private fun Random.normal(): Double {
        var u: Double
        do u = nextDouble() while (u == 0.0)
        return sqrt(-2 * Math.log(u)) * Math.cos(2 * Math.PI * nextDouble())
    }

    private fun weekend(day: Int) = day % 7 >= 5
    private val weekdays = Cause.Groups(IntArray(days) { it % 7 }, 7)

    /** The share of [times] worlds made by [world] whose link is clear. */
    private fun clear(times: Int = 200, inTime: Boolean = true, world: (Random) -> Links.Rows): Double =
        (0 until times).count { Links.chance(world(Random(it)), inTime)?.clear == true } / times.toDouble()

    private fun yes(of: (Int) -> Boolean) = Cause.Groups(IntArray(days) { if (of(it)) 0 else 1 }, 2)

    @Test
    fun `a gap is the highest mean less the lowest, whatever the number of groups`() {
        val a = Cause.Groups(intArrayOf(0, 0, 1, 1, 2, Cause.NONE), 3)
        val b = doubleArrayOf(1.0, 3.0, 5.0, 7.0, Double.NaN, 100.0)
        assertEquals(4.0, Links.size(Links.Rows(a, b))!!, 1e-9)
        assertEquals(2.0, Links.size(Links.Rows(Cause.Numbers(doubleArrayOf(0.0, 1.0, 2.0, 3.0)), doubleArrayOf(1.0, 3.0, 5.0, 7.0)))!!, 1e-9)
        assertNull("one group alone", Links.size(Links.Rows(Cause.Groups(IntArray(4), 1), DoubleArray(4) { it.toDouble() })))
    }

    @Test
    fun `with a context, the same days of it are compared`() {
        // Mood is 3 higher on weekends, 1 higher with sport; sport mostly on weekends
        val random = Random(1)
        val sport = BooleanArray(days) { random.nextDouble() < if (weekend(it)) 0.8 else 0.2 }
        val b = DoubleArray(days) { (if (weekend(it)) 3.0 else 0.0) + if (sport[it]) 1.0 else 0.0 }
        val a = yes { sport[it] }
        assertTrue(Links.size(Links.Rows(a, b))!! > 2)
        assertEquals(1.0, Links.size(Links.Rows(a, b, weekdays))!!, 1e-9)
        // Sport on every weekend and no other day: nothing is left to compare
        assertNull(Links.size(Links.Rows(yes { weekend(it) }, b, weekdays)))
    }

    @Test
    fun `a rhythm shared by two things alone is seldom said clear at equal context`() {
        fun world(context: Cause.Groups?): (Random) -> Links.Rows = { random ->
            Links.Rows(yes { day -> random.nextDouble() < if (weekend(day)) 0.7 else 0.2 }, DoubleArray(days) { (if (weekend(it)) 1.0 else 0.0) + random.normal() }, context)
        }
        val alone = clear(world = world(null))
        val equal = clear(world = world(weekdays))
        assertTrue("without context $alone", alone > 0.1)
        assertTrue("at equal weekday $equal", equal < 0.1)
    }

    @Test
    fun `a true effect is found, with and without context`() {
        fun world(context: Cause.Groups?): (Random) -> Links.Rows = { random ->
            val sport = BooleanArray(days) { random.nextBoolean() }
            Links.Rows(yes { sport[it] }, DoubleArray(days) { (if (sport[it]) 0.8 else 0.0) + random.normal() }, context)
        }
        assertTrue(clear(world = world(null)) > 0.85)
        assertTrue(clear(world = world(weekdays)) > 0.8)
    }

    @Test
    fun `among many links, chance has as many occasions as there are links`() {
        fun lists(effect: Double) = (0 until 100).map { seed ->
            val random = Random(seed)
            val first = DoubleArray(days) { random.normal() }
            val causes = listOf<Cause>(Cause.Numbers(first)) + List(8) { Cause.Numbers(DoubleArray(days) { random.normal() }) }
            val b = DoubleArray(days) { effect * first[it] + random.normal() }
            Links.chances(causes + causes.map { it.earlier(1) }, b, inTime = true)
        }
        val false_ = lists(0.0).count { list -> list.any { it!!.clear } } / 100.0
        assertTrue("a list without any true link holds a clear one: $false_", false_ <= 0.12)
        val found = lists(0.6).count { it.first()!!.clear } / 100.0
        assertTrue("a strong link found: $found", found > 0.8)
    }

    @Test
    fun `too few rows are never enough for chance to fall to the threshold`() {
        val rows = Links.Rows(Cause.Groups(IntArray(12) { it % 2 }, 2), DoubleArray(12) { (it % 2) * 10.0 + it * 0.01 })
        val chance = Links.chance(rows, inTime = true)!!
        assertTrue(!chance.enough && !chance.clear)
    }

    @Test
    fun `a draw gives half of each side, at any place with the same chances`() {
        val firsts = IntArray(6)
        repeat(6000) { seed ->
            val random = Random(seed)
            var first = 0
            for (i in 0 until 6) if (Links.nextDraw(6, first, i - first, random)) { first++; firsts[i]++ }
            assertEquals(3, first)
        }
        firsts.forEach { assertEquals(0.5, it / 6000.0, 0.04) }
        // Odd, one side has one more, either of them
        val sides = (0 until 2000).map { seed -> Random(seed).let { r -> (0 until 5).fold(0) { first, i -> if (Links.nextDraw(5, first, i - first, r)) first + 1 else first } } }
        assertEquals(setOf(2, 3), sides.toSet())
        assertEquals(0.5, sides.count { it == 3 } / 2000.0, 0.05)
    }

    @Test
    fun `an experiment without effect is said clear one time in twenty`() {
        val clear = (0 until 100).count { seed ->
            val random = Random(seed)
            val drawn = BooleanArray(30) { it < 15 }.also { it.shuffle(random) }
            Links.redrawn(drawn, DoubleArray(30) { random.normal() }, random)!!.clear
        }
        assertTrue("$clear of 100", clear <= 12)
    }

    @Test
    fun `numbers are summed up, gathered in round bars`() {
        val few = Describe.of(listOf(1.0, 2.0, 2.0, 5.0))!!
        assertEquals(2.5, few.mean, 1e-9)
        assertEquals(2.0, few.median, 1e-9)
        assertEquals(listOf(Bar(1.0, 1.0, 1), Bar(2.0, 2.0, 2), Bar(5.0, 5.0, 1)), few.bars)
        val many = Describe.of((0..100).map { it.toDouble() })!!
        assertEquals(101, many.bars.sumOf { it.count })
        assertEquals(10.0, many.bars.first().to - many.bars.first().from, 1e-9)
        assertEquals(25.0, many.low, 1e-9)
        assertNull(Describe.of(emptyList()))
    }
}
