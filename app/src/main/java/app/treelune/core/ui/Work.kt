package app.treelune.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import app.treelune.core.themes.CurrentTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * What a touch sets going, and how the button touched shows it (docs/UI.md, « What a touch sets
 * going »). A screen launches its work on a [WorkScope]; the button whose touch launched it knows
 * it by itself: it ignores another touch until the work ends, and shows the theme's waiting mark in
 * place of its word once the work has lasted [WAIT_AFTER_MS].
 */

/** A wait shorter than this is not shown: the screen goes straight to what follows. */
internal const val WAIT_AFTER_MS = 200L

/** A wait shown stays this long at least: gone at once, it would read as a flicker. */
internal const val WAIT_SHOWN_MS = 300L

/** One button's work: what its touches launched and that has not ended. */
class ButtonWork {
    private val jobs = mutableSetOf<Job>()

    /** Whether something its touch launched goes on. */
    var going by mutableStateOf(false)
        private set

    /**
     * A touch: [act] run, what it launches on a [WorkScope] being this button's. False, and nothing
     * run, while the work of the touch before goes on.
     */
    fun touch(act: () -> Unit): Boolean {
        if (going) return false
        val before = touched
        touched = this
        try { act() } finally { touched = before }
        return true
    }

    private fun hold(job: Job) {
        synchronized(jobs) { jobs += job; going = true }
        job.invokeOnCompletion { synchronized(jobs) { jobs -= job; going = jobs.isNotEmpty() } }
    }

    companion object {
        /** The button whose touch is being answered; read and written on the screen's thread alone. */
        private var touched: ButtonWork? = null

        internal fun holdOfTouched(job: Job) { touched?.hold(job) }
    }
}

/**
 * Where a screen launches what a touch sets going, in place of a coroutine scope: ended with the
 * screen as one, and known to the button touched ([ButtonWork]). Launched from elsewhere than a
 * button's touch, the work goes on without one.
 */
class WorkScope(private val scope: CoroutineScope) {
    fun launch(block: suspend CoroutineScope.() -> Unit): Job {
        val job = scope.launch(start = CoroutineStart.LAZY, block = block)
        ButtonWork.holdOfTouched(job)
        job.start()
        return job
    }

    private var alone: Job? = null

    /**
     * The same, one at a time in this scope: nothing is launched, and null returned, while another
     * launched so goes on. For the gestures of a form that exclude one another (save, delete), each
     * on a button of its own.
     */
    fun launchAlone(block: suspend CoroutineScope.() -> Unit): Job? {
        if (alone?.isCompleted == false) return null
        return launch(block).also { alone = it }
    }
}

@Composable
fun rememberWorkScope(): WorkScope {
    val scope = rememberCoroutineScope()
    return remember(scope) { WorkScope(scope) }
}

/** Says to [show] when a wait is to be shown: [WAIT_AFTER_MS] after it began, then [WAIT_SHOWN_MS] at least. */
internal suspend fun Flow<Boolean>.waitsShown(now: () -> Long, show: (Boolean) -> Unit) {
    var since: Long? = null
    collectLatest { waiting ->
        if (waiting) {
            if (since == null) {
                delay(WAIT_AFTER_MS)
                since = now()
                show(true)
            }
        } else since?.let { shown ->
            delay(WAIT_SHOWN_MS - (now() - shown))
            since = null
            show(false)
        }
    }
}

/** Whether a wait going on now, [waiting], is to be shown ([waitsShown]). */
@Composable
fun rememberWaitShown(waiting: Boolean): Boolean {
    val current by rememberUpdatedState(waiting)
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { snapshotFlow { current }.waitsShown(android.os.SystemClock::uptimeMillis) { shown = it } }
    return shown
}

/** Whether the button being drawn shows that it waits; set by UI around each button, read by [Waitable]. */
internal val LocalButtonWaits = compositionLocalOf { false }

/**
 * What a theme's button holds, its word or its icon: while the button waits, the theme's waiting
 * mark in its place, in the button's ink, the button keeping its size. Every theme lays the words and
 * the icons of its buttons in it; [main] false for a window's button that does not run its action,
 * which waits for nothing.
 */
@Composable
fun Waitable(main: Boolean = true, content: @Composable () -> Unit) {
    val waits = LocalButtonWaits.current && main
    Box(contentAlignment = Alignment.Center) {
        Box(modifier = Modifier.alpha(if (waits) 0f else 1f)) { content() }
        if (waits) Box(modifier = Modifier.matchParentSize().wrapContentSize(unbounded = true)) {
            CompositionLocalProvider(LocalButtonWaits provides false) { CurrentTheme.current.LoadingIndicator(Size.XS) }
        }
    }
}
