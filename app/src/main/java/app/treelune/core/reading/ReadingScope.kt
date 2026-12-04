package app.treelune.core.reading

import app.treelune.core.terms.TermReader
import app.treelune.core.variables.VariableValue
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.withContext

/**
 * What one reader computes once for the whole of one piece of work, carried by its coroutine as
 * the origin of an operation is (Origin), down through the services it calls: a variable's value
 * by variable, value and instant, and a term read by the term and the instant. A Path's judge
 * replays its runs several times, each rule reading the same variables, whose series read the
 * same days: computed once, they are found here by every replay.
 *
 * Valid while nothing is written: any write made inside it (Writes, the one door) empties it,
 * whatever it writes, so a value read after the write is computed again. A write made elsewhere
 * at the same time is not seen; a scope lasts one piece of work, a screen's read or an operation,
 * never longer.
 */
class ReadingScope : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ReadingScope> {

        /**
         * [block] inside a scope: the one already around, or a new one for its time alone.
         */
        suspend fun <T> around(block: suspend () -> T): T =
            if (coroutineContext[Key] != null) block() else withContext(ReadingScope()) { block() }

        /** Forgets what the scope around holds, if there is one: something was just written. */
        suspend fun forget() {
            coroutineContext[Key]?.let { it.values.clear(); it.terms.clear() }
        }
    }

    /** Each variable's value computed, by its id, the key of the value and the instant. */
    val values: MutableMap<Triple<String, String, Long>, VariableValue> = ConcurrentHashMap()

    /** Each term read, by its JSON and the instant. */
    val terms: MutableMap<Pair<String, Long>, TermReader.Read> = ConcurrentHashMap()
}
