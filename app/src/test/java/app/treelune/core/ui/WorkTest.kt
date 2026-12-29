package app.treelune.core.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a touch sets going: once at a time, and shown on the button when it lasts. */
class WorkTest {

    @Test
    fun `a second touch does nothing until the work of the first ends`() = runBlocking {
        val scope = WorkScope(this)
        val button = ButtonWork()
        val gate = CompletableDeferred<Unit>()
        var writes = 0
        fun touch() = button.touch { scope.launch { writes++; gate.await() } }
        assertTrue(touch())
        assertTrue(button.going)
        assertFalse(touch())
        yield()
        gate.complete(Unit)
        coroutineContext.job.children.forEach { it.join() }
        assertFalse(button.going)
        assertEquals(1, writes)
        assertTrue(touch())
        coroutineContext.job.children.forEach { it.join() }
        assertEquals(2, writes)
    }

    @Test
    fun `a button is not held by another's work, nor by what no touch launched`() = runBlocking {
        val scope = WorkScope(this)
        val first = ButtonWork()
        val second = ButtonWork()
        val gate = CompletableDeferred<Unit>()
        first.touch { scope.launch { gate.await() } }
        scope.launch { gate.await() }
        assertFalse(second.going)
        assertTrue(second.touch { })
        assertFalse(second.going)
        gate.complete(Unit)
        Unit
    }

    @Test
    fun `a work cancelled lets its button go`() = runBlocking {
        val button = ButtonWork()
        val screen = launch { coroutineScope { button.touch { WorkScope(this).launch { awaitCancellation() } } } }
        yield()
        assertTrue(button.going)
        screen.cancel()
        screen.join()
        assertFalse(button.going)
    }

    @Test
    fun `two gestures of a form that exclude one another go one at a time, each on its button`() = runBlocking {
        val scope = WorkScope(this)
        val save = ButtonWork()
        val delete = ButtonWork()
        val gate = CompletableDeferred<Unit>()
        var deleted = 0
        save.touch { scope.launchAlone { gate.await() } }
        delete.touch { scope.launchAlone { deleted++ } }
        assertFalse(delete.going)
        yield()
        gate.complete(Unit)
        coroutineContext.job.children.forEach { it.join() }
        assertEquals(0, deleted)
        delete.touch { scope.launchAlone { deleted++ } }
        coroutineContext.job.children.forEach { it.join() }
        assertEquals(1, deleted)
    }

    /** What was shown of a wait, each with how long after the start, for [steps], each after its delay. */
    private fun shown(vararg steps: Pair<Long, Boolean>): List<Pair<Boolean, Long>> = runBlocking {
        val seen = mutableListOf<Pair<Boolean, Long>>()
        fun now() = System.nanoTime() / 1_000_000
        val start = now()
        flow { steps.forEach { (wait, waiting) -> delay(wait); emit(waiting) } }.waitsShown(::now) { seen += it to now() - start }
        seen
    }

    @Test
    fun `a short wait is never shown`() = assertEquals(emptyList<Any>(), shown(0L to true, 50L to false))

    @Test
    fun `a wait that lasts shows after a while, and long enough not to flicker`() {
        val seen = shown(0L to true, WAIT_AFTER_MS + 50 to false)
        assertEquals(listOf(true, false), seen.map { it.first })
        assertTrue("$seen", seen[0].second >= WAIT_AFTER_MS - 1)
        assertTrue("$seen", seen[1].second - seen[0].second >= WAIT_SHOWN_MS - 1)
    }

    @Test
    fun `a wait taken up again while it still shows stays shown`() {
        val seen = shown(0L to true, WAIT_AFTER_MS + 50 to false, 50L to true, 400L to false)
        assertEquals(listOf(true, false), seen.map { it.first })
    }
}
