package app.treelune.core.ui

import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * How long a press shows at least. In a page that scrolls, Compose waits to know whether the
 * finger scrolls before it says « pressed »; a tap shorter than that wait is said pressed and
 * released in the same instant, which no frame draws.
 */
internal const val PRESS_SHOWN_MS = 120L

/**
 * Says to [show] whether the presses of these interactions are to be drawn: at once when a finger
 * is down, and [PRESS_SHOWN_MS] at least once it is let go; a press that turns into a scroll goes
 * at once, nothing having been touched. [now] in milliseconds.
 */
internal suspend fun Flow<Interaction>.pressesShown(now: () -> Long, show: (Boolean) -> Unit) = coroutineScope {
    val down = mutableListOf<PressInteraction.Press>()
    var since = 0L
    var leaving: Job? = null
    collect { interaction ->
        when (interaction) {
            is PressInteraction.Press -> {
                leaving?.cancel()
                down += interaction
                since = now()
                show(true)
            }
            is PressInteraction.Release -> if (down.remove(interaction.press) && down.isEmpty()) {
                leaving = launch {
                    delay(PRESS_SHOWN_MS - (now() - since))
                    show(false)
                }
            }
            is PressInteraction.Cancel -> if (down.remove(interaction.press) && down.isEmpty()) show(false)
        }
    }
}

/** Whether a press on this source is drawn now ([pressesShown]). */
@Composable
fun InteractionSource.rememberPressed(): State<Boolean> = produceState(false, this) {
    interactions.pressesShown(SystemClock::uptimeMillis) { value = it }
}

/**
 * Something touched, told whether to draw itself pressed: what each theme without a ripple makes
 * its buttons, its tiles and its choices of, the piece itself showing the press its own way.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Pressable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    content: @Composable BoxScope.(pressed: Boolean) -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.rememberPressed()
    Box(modifier = modifier.combinedClickable(interactionSource = source, indication = null, enabled = enabled, onLongClick = onLongClick, onClick = onClick)) {
        content(pressed)
    }
}
