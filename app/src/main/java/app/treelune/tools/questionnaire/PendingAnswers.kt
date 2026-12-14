package app.treelune.tools.questionnaire

import app.treelune.core.commands.CommandResult
import app.treelune.core.coordinator.isSuccess
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The answers of a planned passing on their way to its entry: the screen puts them here and goes
 * on to the next question without waiting, a write also judging again the Paths and the
 * conditions that listen to the entry. [write] stores a set of answers by question, null erasing
 * one. Writes go one at a time, each taking all that waits, so two never merge into the same
 * entry at once; an answer whose write failed keeps waiting, and the next [flush] sends it again.
 * Called from one thread, the screen's.
 */
class PendingAnswers(private val write: suspend (Map<String, Any?>) -> CommandResult) {
    private val writing = Mutex()
    private val waiting = LinkedHashMap<String, Any?>()

    /** [answers] wait to be written, over what waited for the same questions. */
    fun put(answers: Map<String, Any?>) = waiting.putAll(answers)

    /**
     * Writes all that waits, what is put meanwhile included; returns the result of the write that
     * failed, null when nothing waits any more. Finishes even when the screen is left.
     */
    suspend fun flush(): CommandResult? = withContext(NonCancellable) {
        writing.withLock {
            while (waiting.isNotEmpty()) {
                val sent = waiting.toMap()
                val result = write(sent)
                if (!result.isSuccess) return@withLock result
                // An answer changed during the write waits for the next one
                sent.forEach { (question, answer) -> if (waiting[question] == answer) waiting.remove(question) }
            }
            null
        }
    }
}
