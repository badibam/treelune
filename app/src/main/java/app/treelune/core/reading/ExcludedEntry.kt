package app.treelune.core.reading

import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * An entry left out of every read of entries made inside it (tool_data.get, and through it the
 * readings and the variables' series): the entry being filled whose own conditions are judged (a
 * questionnaire's question), read by its fields, never by a reading. Without it, a question asked
 * while « not answered today » would count its own entry once answered, and be skipped.
 */
class ExcludedEntry(val id: String) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ExcludedEntry> {

        /** [block] with the entry [id] left out of the reads it makes, a fresh reading scope around, nothing read before reused. */
        suspend fun <T> around(id: String, block: suspend () -> T): T = withContext(ExcludedEntry(id) + ReadingScope()) { block() }

        /** The entry left out of the reads made here; null for none. */
        suspend fun current(): String? = coroutineContext[Key]?.id
    }
}
