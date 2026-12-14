package app.treelune.tools.questionnaire

import app.treelune.core.commands.CommandResult
import app.treelune.core.commands.CommandStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The answers of a planned passing written behind the screen: none lost, none overtaken by an older one. */
class PendingAnswersTest {

    private val done = CommandResult(CommandStatus.SUCCESS)
    private val failed = CommandResult(CommandStatus.ERROR, error = "no")

    @Test
    fun `answers given during a write wait for the next, the last given kept`() = runBlocking {
        val sent = mutableListOf<Map<String, Any?>>()
        val gate = CompletableDeferred<Unit>()
        val answers = PendingAnswers { sent += it; gate.await(); done }
        answers.put(mapOf("a" to 1))
        val first = async { answers.flush() }
        yield()
        answers.put(mapOf("a" to 2))
        answers.put(mapOf("b" to null))
        gate.complete(Unit)
        assertNull(first.await())
        assertEquals(listOf(mapOf("a" to 1), mapOf("a" to 2, "b" to null)), sent)
    }

    @Test
    fun `an answer whose write failed is sent again`() = runBlocking {
        val sent = mutableListOf<Map<String, Any?>>()
        val results = ArrayDeque(listOf(failed, done))
        val answers = PendingAnswers { sent += it; results.removeFirst() }
        answers.put(mapOf("a" to 1))
        assertEquals("no", answers.flush()?.error)
        answers.put(mapOf("b" to 2))
        assertNull(answers.flush())
        assertEquals(mapOf("a" to 1, "b" to 2), sent.last())
        assertNull(answers.flush())
        assertEquals(2, sent.size)
    }

    @Test
    fun `the screen left, what waits is written all the same`() = runBlocking {
        val sent = mutableListOf<Map<String, Any?>>()
        val gate = CompletableDeferred<Unit>()
        val answers = PendingAnswers { sent += it; gate.await(); done }
        answers.put(mapOf("a" to 1))
        val writing = launch { answers.flush() }
        yield()
        answers.put(mapOf("b" to 2))
        launch { gate.complete(Unit) }
        writing.cancelAndJoin()
        assertEquals(listOf(mapOf("a" to 1), mapOf("b" to 2)), sent)
    }
}
