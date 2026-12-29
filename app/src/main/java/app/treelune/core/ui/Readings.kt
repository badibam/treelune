package app.treelune.core.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import app.treelune.core.reading.ReadingScope
import app.treelune.core.utils.DataChangeEvent
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.LogManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What screens and tiles compute to show (a readout, a chart, a Path), outliving the screen that
 * asked (docs/UI.md, « What a place shows, coming back »): one left while it computes finishes,
 * away from the screen's thread, and keeps what it found in [Shown] under its key; the place come
 * back to takes up the one under way, unless something was written since it began, which starts it
 * again. Each coming back computes again: what is kept is shown meanwhile, never taken for new.
 *
 * Moving fast between screens piles nothing up: one computation per key, [WATCHED] at once for
 * what is on screen, the last [LEFT] left going on beside them, the ones before given up; one
 * that waits its turn and that no screen awaits any more never begins.
 */
class Readings(dispatcher: CoroutineDispatcher, private val written: () -> Long, private val keep: (String, Any?) -> Unit) {

    companion object {
        /** The app's. */
        val app = Readings(Dispatchers.Default, { DataChangeNotifier.written }, { key, value -> Shown.put(key, value) })

        /** How many compute at once for what is on screen, and how many left go on beside them: chosen, not measured. */
        const val WATCHED = 4
        const val LEFT = 2
    }

    private class Work(val key: String, val inputs: List<Any?>, val lane: String?, val since: Long, val compute: suspend () -> Any?) {
        val result = CompletableDeferred<Any?>()
        var watchers = 0
        var job: Job? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val waiting = mutableListOf<Work>()
    /** In the order they were begun, one left put last. */
    private val running = mutableListOf<Work>()
    /** The last asked of each key, waiting or running. */
    private val current = mutableMapOf<String, Work>()

    /**
     * What [compute] finds for [key], on [inputs]: the computation under way for the same inputs
     * when nothing was written since it began, a new one otherwise, in its place. Those of one
     * [lane] compute one after another, the next finding what the ones before read (ReadTogether).
     */
    suspend fun <T> read(key: String, inputs: List<Any?> = emptyList(), lane: String? = null, compute: suspend () -> T): T {
        var replaced = false
        while (true) {
            val work = ask(key, inputs, lane, compute, anyInputs = replaced)
            try {
                @Suppress("UNCHECKED_CAST")
                return work.result.await() as T
            } catch (e: CancellationException) {
                // The screen was left; or another asked for the same key anew: its computation is taken up
                currentCoroutineContext().ensureActive()
                replaced = true
            } finally {
                left(work)
            }
        }
    }

    @Synchronized
    private fun ask(key: String, inputs: List<Any?>, lane: String?, compute: suspend () -> Any?, anyInputs: Boolean): Work {
        val under = current[key]
        if (under != null && (anyInputs || (under.inputs == inputs && under.since == written()))) return under.also { it.watchers++ }
        under?.let { drop(it) }
        return Work(key, inputs, lane, written(), compute).also {
            it.watchers = 1
            current[key] = it
            waiting += it
            next()
        }
    }

    @Synchronized
    private fun left(work: Work) {
        work.watchers--
        if (work.watchers == 0) {
            if (work in waiting) drop(work)
            else if (running.remove(work)) {
                running += work
                running.filter { it.watchers == 0 }.dropLast(LEFT).forEach { drop(it) }
            }
        }
        // One more place may be free for what is on screen: a computation left counts apart
        next()
    }

    /** [work] given up, begun or not: whoever awaits it asks again. */
    private fun drop(work: Work) {
        waiting -= work
        if (current[work.key] === work) current -= work.key
        work.job?.cancel()
        work.result.cancel()
    }

    @Synchronized
    private fun ended(work: Work, outcome: Result<Any?>) {
        running -= work
        if (current[work.key] === work) {
            current -= work.key
            outcome.onSuccess { keep(work.key, it) }
        }
        outcome.fold({ work.result.complete(it) }, { work.result.completeExceptionally(it) })
        next()
    }

    /** Starts what waits, the first asked first, while there is room, one of a lane at a time. */
    private fun next() {
        while (running.count { it.watchers > 0 } < WATCHED) {
            val work = waiting.firstOrNull { it.lane == null || running.none { other -> other.lane == it.lane } } ?: return
            waiting -= work
            running += work
            work.job = scope.launch {
                val outcome = try {
                    Result.success(work.compute())
                } catch (e: CancellationException) {
                    Result.failure(e)
                } catch (e: Exception) {
                    LogManager.ui("Reading ${work.key} failed: ${e.message}", "ERROR", e)
                    Result.failure(e)
                }
                ended(work, outcome)
            }.also { job ->
                // Cancelled before its first line, it never says it ended
                job.invokeOnCompletion { cause -> if (cause != null) ended(work, Result.failure(cause)) }
            }
        }
    }
}

/**
 * What [compute] finds for [key], null until the first time: what was last shown at once, then
 * what is read now (Readings); read again when one of [inputs] changes, or at a change that
 * [affected] says may change it. [key] as [rememberShown]'s; [lane] as [Readings.read]'s.
 */
@Composable
fun <T : Any> rememberReading(key: String, vararg inputs: Any?, lane: String? = null, affected: (DataChangeEvent) -> Boolean = { it.mayChangeReadings() }, compute: suspend () -> T): State<T?> {
    val shown = rememberShown<T?>(key) { null }
    val affects by rememberUpdatedState(affected)
    var version by remember(key) { mutableIntStateOf(0) }
    LaunchedEffect(key) { DataChangeNotifier.changes.collect { event -> if (affects(event)) version++ } }
    val rereads = LocalRereads.current
    LaunchedEffect(key, version, *inputs) {
        // What stands meanwhile is what was read before: said where it shows (Rereading)
        val again = shown.value != null
        if (again) rereads?.begun()
        try {
            shown.value = Readings.app.read(key, inputs.toList(), lane, compute)
        } finally {
            if (again) rereads?.ended()
        }
    }
    return shown
}

/** How many readings of one place (a tile, a page) are being taken again; on the screen's thread alone. */
class Rereads {
    private var count by mutableIntStateOf(0)
    val going: Boolean get() = count > 0
    internal fun begun() { count++ }
    internal fun ended() { count-- }
}

private val LocalRereads = androidx.compose.runtime.compositionLocalOf<Rereads?> { null }

/**
 * [content], a tile or a page, with the theme's small waiting mark over it, at [mark], once a value
 * it shows takes a while to be read again: what is shown stays as it is, and is known to be about
 * to change. A place inside another marks its own readings alone.
 */
@Composable
fun Rereading(mark: androidx.compose.ui.Alignment = androidx.compose.ui.Alignment.BottomEnd, content: @Composable () -> Unit) {
    val rereads = remember { Rereads() }
    androidx.compose.foundation.layout.Box(propagateMinConstraints = true) {
        androidx.compose.runtime.CompositionLocalProvider(LocalRereads provides rereads, content = content)
        if (rememberWaitShown(rereads.going)) androidx.compose.foundation.layout.Box(
            modifier = androidx.compose.ui.Modifier.matchParentSize().padding(UI.Space.S),
            contentAlignment = mark
        ) { app.treelune.core.themes.CurrentTheme.current.LoadingIndicator(Size.XS) }
    }
}

/**
 * The readouts and the variables shown together read together: at the same instant, one after
 * another ([LANE]) in one reading scope, so that what several read is read once. A group lasts while
 * nothing is written, [LASTS_MS] at most, its instant staying now for what it shows.
 */
object ReadTogether {
    const val LANE = "together"
    private const val LASTS_MS = 5_000L

    private class Group(val written: Long, val at: Long) {
        val scope = ReadingScope()
    }

    private var group: Group? = null

    @Synchronized
    private fun current(): Group {
        val now = System.currentTimeMillis()
        return group?.takeIf { it.written == DataChangeNotifier.written && now - it.at in 0..LASTS_MS }
            ?: Group(DataChangeNotifier.written, now).also { group = it }
    }

    /** [block] in the group of the moment, given the group's instant. */
    suspend fun <T> read(block: suspend (Long) -> T): T = current().let { group -> withContext(group.scope) { block(group.at) } }
}
