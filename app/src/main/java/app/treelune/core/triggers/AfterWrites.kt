package app.treelune.core.triggers

import android.content.Context
import app.treelune.core.reading.ReadingScope
import app.treelune.core.utils.LogManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * What follows a step that wrote entries (EntryTriggers): the Paths judged again, the Tasks, the
 * routines and the conditions that listen. The step's caller waits for it — a Task's next step,
 * an AI, may read what it wrote —, but a gesture on a screen: done as soon as its entry is
 * written, what follows comes behind it, one step after another in their order, and finishes
 * though the screen is left. Behind only while the app is [onScreen]: a widget's gesture waits,
 * nothing else keeping the process up. A caller that keeps the process up itself and has its own
 * time to hold, a session's service, asks for it behind by [Behind], and waits for it once, before
 * it stops ([settled]).
 */
object AfterWrites {

    /** In a caller's context: what follows its writes comes behind them, on screen or not. */
    object Behind : AbstractCoroutineContextElement(Key)

    private object Key : CoroutineContext.Key<Behind>

    /** Whether the app's activity shows (MainActivity). */
    @Volatile
    var onScreen = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val behind = Channel<suspend () -> Unit>(Channel.UNLIMITED).also { waiting ->
        scope.launch { for (next in waiting) next() }
    }

    /**
     * What follows [written] (EntryTriggers.dispatch), in the caller's context for its chain:
     * behind when [byScreen], a gesture of the user's, and the app is on screen, or when the caller
     * asks for it ([Behind]); waited for otherwise.
     */
    suspend fun follow(context: Context, byScreen: Boolean, written: suspend () -> List<EntryWrites.EntryWrite>) {
        if (coroutineContext[Key] == null && (!byScreen || !onScreen)) return EntryTriggers.dispatch(context, written)
        // The caller's, but what belongs to its own time: its job, its thread, what it read before writing
        val carried = coroutineContext.minusKey(Job).minusKey(ContinuationInterceptor).minusKey(ReadingScope).minusKey(Key)
        val app = context.applicationContext
        behind.send {
            try {
                withContext(carried) { EntryTriggers.dispatch(app, written) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                LogManager.coordination("What follows a write not run: ${e.message}", "ERROR", e)
            }
        }
    }

    /** Waits for all that was put behind until now to be done. */
    suspend fun settled() {
        val done = CompletableDeferred<Unit>()
        behind.send { done.complete(Unit) }
        done.await()
    }
}
