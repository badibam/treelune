package app.treelune.core.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** What a screen computes, outliving it: finished and kept when left, taken up when come back to, nothing piled up. */
class ReadingsTest {

    private var written = 0L
    private val kept = ConcurrentHashMap<String, Any?>()
    private val readings = Readings(Dispatchers.Default, { written }, { key, value -> kept[key] = value })

    private suspend fun until(what: () -> Boolean) = withTimeout(5_000) { while (!what()) delay(5) }

    @Test
    fun `a screen left, its computation finishes and is kept, and the one come back to takes it up`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val began = AtomicInteger()
        val compute: suspend () -> String = { began.incrementAndGet(); gate.await(); "done" }
        val first = launch { readings.read("a", compute = compute) }
        until { began.get() == 1 }
        first.cancelAndJoin()
        val back = async { readings.read("a", compute = compute) }
        delay(50)
        gate.complete(Unit)
        assertEquals("done", back.await())
        assertEquals(1, began.get())
        assertEquals("done", kept["a"])

        // Left for good, it is kept all the same
        val later = CompletableDeferred<Unit>()
        val left = launch { readings.read<String>("b") { began.incrementAndGet(); later.await(); "kept" } }
        until { began.get() == 2 }
        left.cancelAndJoin()
        later.complete(Unit)
        until { kept["b"] == "kept" }
    }

    @Test
    fun `something written since it began starts it again, and whoever awaited it gets the new one`() = runBlocking {
        val began = AtomicInteger()
        val never = CompletableDeferred<Unit>()
        val old = async { readings.read("a") { began.incrementAndGet(); never.await(); "old" } }
        until { began.get() == 1 }
        written++
        assertEquals("new", readings.read("a") { began.incrementAndGet(); delay(50); "new" })
        assertEquals("new", withTimeout(5_000) { old.await() })
        assertEquals("new", kept["a"])
    }

    @Test
    fun `moving fast between screens, the last two left alone go on`() = runBlocking {
        val began = CopyOnWriteArrayList<Int>()
        val ended = CopyOnWriteArrayList<Int>()
        val gate = CompletableDeferred<Unit>()
        for (screen in 0 until 50) {
            val shown = launch { readings.read("screen $screen") { began += screen; gate.await(); ended += screen; screen } }
            until { screen in began }
            shown.cancelAndJoin()
        }
        // What is on screen never waits for them
        assertEquals("seen", withTimeout(5_000) { readings.read("last") { "seen" } })
        gate.complete(Unit)
        until { ended.size >= Readings.LEFT }
        delay(50)
        assertEquals(setOf(48, 49), ended.toSet())
    }

    @Test
    fun `what waits its turn never begins once its screen is left`() = runBlocking {
        val began = CopyOnWriteArrayList<Int>()
        val gate = CompletableDeferred<Unit>()
        val shown = (0 until Readings.WATCHED).map { i -> async { readings.read("shown $i") { began += i; gate.await(); i } } }
        until { began.size == Readings.WATCHED }
        val late = launch { readings.read("late") { began += 99; 99 } }
        delay(50)
        late.cancelAndJoin()
        gate.complete(Unit)
        shown.forEach { it.await() }
        delay(50)
        assertFalse(99 in began)
    }

    @Test
    fun `those of one lane compute one after another, without holding the others back`() = runBlocking {
        val together = AtomicInteger()
        val most = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val lane = (0 until 8).map { i ->
            async { readings.read("readout $i", lane = "together") { most.accumulateAndGet(together.incrementAndGet(), ::maxOf); gate.await(); together.decrementAndGet(); i } }
        }
        assertEquals("drawn", withTimeout(5_000) { readings.read("chart") { "drawn" } })
        gate.complete(Unit)
        assertEquals((0 until 8).toList(), lane.map { it.await() })
        assertEquals(1, most.get())
    }

    @Test
    fun `a computation that fails says so to who awaits it, and keeps nothing`() = runBlocking {
        val failed = runCatching { readings.read<String>("a") { throw IllegalStateException("no") } }
        assertEquals("no", failed.exceptionOrNull()?.message)
        assertFalse(kept.containsKey("a"))
    }
}
