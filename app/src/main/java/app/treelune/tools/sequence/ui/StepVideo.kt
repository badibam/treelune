package app.treelune.tools.sequence.ui

import android.media.AudioManager
import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.widget.VideoView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import app.treelune.core.files.Files
import app.treelune.core.files.clock
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.FullScreenDialog
import app.treelune.core.ui.components.Turned
import app.treelune.tools.sequence.SequenceGestures
import app.treelune.tools.sequence.SequenceRun
import app.treelune.tools.sequence.SequenceService
import app.treelune.tools.sequence.StepMedia
import kotlinx.coroutines.delay

/*
 * A step's sound or video during the session (docs/TOOLS.md, « Session (Sequence) »): the video on
 * the page or over the whole screen, and the moves within the step. The step's clock decides
 * where everything stands; nothing here keeps a position of its own.
 */

/**
 * A step's video as the step's clock stands: from where it is once the step has begun, paused with
 * the session, at its place again after `back`, `restart` or `seek`. Under a background sound, it
 * asks for no audio focus, which would cut it. [onWide] hears, once it is read, whether it is wider than tall.
 */
@Composable
internal fun StepVideo(media: StepMedia, run: SequenceRun, now: Long, withBackground: Boolean, modifier: Modifier, onWide: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    // A file of the app or a linked one, played through its address
    val source by produceState<Files.Source?>(initialValue = null, media.id) { value = Files.locate(context, media.id) }
    val uri = source?.uri ?: return
    val place = Triple(run.position, run.stepStart, run.jumped)
    val elapsed = run.elapsed(now)
    val playing = !run.isPaused && !run.held && elapsed >= 0 && elapsed < media.durationMs
    // A view a video: the next step's gets its own
    key(uri) {
        // The player while it can be spoken to: its view lets it go with its surface
        var player by remember { mutableStateOf<MediaPlayer?>(null) }
        // Where it was last put, a step and its clock; not a state, read and written by the same update
        val put = remember { arrayOfNulls<Any>(1) }
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { VideoView(it).apply {
                    if (withBackground) setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE)
                    setOnPreparedListener { ready -> put[0] = null; player = ready; onWide(ready.videoWidth > ready.videoHeight) }
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {}
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
                        override fun surfaceDestroyed(holder: SurfaceHolder) { player = null }
                    })
                    setVideoURI(uri)
                } },
                update = { view ->
                    val ready = player
                    if (ready != null && elapsed >= 0) {
                        // At the exact moment: the nearest whole image, which the view's own seek goes to, may be seconds before
                        val stopped = playing && !view.isPlaying && elapsed < media.durationMs - END_MARGIN
                        if (put[0] != place || stopped) {
                            ready.seekTo(elapsed.coerceAtMost(media.durationMs), MediaPlayer.SEEK_CLOSEST)
                            put[0] = place
                            if (playing) view.start()
                        }
                        if (!playing && view.isPlaying) view.pause()
                    }
                }
            )
        }
    }
}

/**
 * Moving within the current step, its timer, its sound and its video together: a bar for the far
 * moves, two buttons for ten seconds, and where it stands. Nothing for a step that plays nothing.
 */
@Composable
internal fun StepSeek(run: SequenceRun, now: Long, s: StringsContext, onSeek: (Long) -> Unit) {
    val length = SequenceGestures.seekable(run, now)?.takeIf { it > 0 } ?: return
    val at = run.elapsed(now).coerceIn(0L, length)
    // Where the bar is dragged to: gone to once it rests, shown until the step stands there
    var dragged by remember(run.position, run.stepStart, run.jumped) { mutableStateOf<Long?>(null) }
    LaunchedEffect(dragged) {
        val to = dragged ?: return@LaunchedEffect
        delay(DRAG_RESTS)
        onSeek(to)
        // Refused, the bar goes back to where the step is
        delay(DRAG_FORGOTTEN)
        dragged = null
    }
    val shown = dragged ?: at
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        // In whole seconds, a hundred stops at most
        val step = (length / 1000 / BAR_STOPS).coerceAtLeast(1L)
        if (length >= 2000 * step) UI.SliderField(label = "", value = shown / 1000.0, onValueChange = { to -> to?.let { dragged = (it * 1000).toLong() } },
            min = 0.0, max = (length / 1000).toDouble(), step = step.toDouble(), required = true, showValue = false)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            UI.Button(type = ButtonType.DEFAULT, size = Size.S, onClick = { onSeek((at - JUMP).coerceAtLeast(0L)) }) { UI.Text(s.tool("action_seek_back"), TextType.LABEL) }
            UI.Text("${clock(shown)} / ${clock(length)}", TextType.CAPTION)
            UI.Button(type = ButtonType.DEFAULT, size = Size.S, onClick = { onSeek((at + JUMP).coerceAtMost(length)) }) { UI.Text(s.tool("action_seek_ahead"), TextType.LABEL) }
        }
    }
}

/**
 * The step's video over the whole screen, on its side at first when it is [wide]. A touch shows the
 * session's controls, which leave by themselves but while it is paused; back leaves the whole screen,
 * the session going on.
 */
@Composable
internal fun FullStepVideo(
    media: StepMedia, run: SequenceRun, now: Long, withBackground: Boolean, wide: Boolean, s: StringsContext,
    onSeek: (Long) -> Unit, gesture: (String) -> Unit, onClose: () -> Unit
) {
    var turned by rememberSaveable { mutableStateOf(wide) }
    var controls by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(controls, run.isPaused, run.jumped, run.position) {
        if (controls && !run.isPaused) { delay(CONTROLS_SHOWN); controls = false }
    }
    FullScreenDialog(onDismiss = onClose) {
        Turned(turned)
        // This window is the one on top: the page's no longer keeps the screen on
        val view = LocalView.current
        DisposableEffect(view) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }
        Box(modifier = Modifier.fillMaxSize()) {
            StepVideo(media, run, now, withBackground, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { controls = !controls })
            if (controls) Box(modifier = Modifier.align(Alignment.BottomCenter).padding(UI.Space.M)) {
                UI.Card(type = CardType.DEFAULT) {
                    Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.weight(1f)) { UI.Text("${run.current.name} · ${stepClock(run, now)}", TextType.STRONG) }
                            UI.ActionButton(action = ButtonAction.TURN, display = ButtonDisplay.ICON, size = Size.S) { turned = !turned }
                            UI.ActionButton(action = ButtonAction.LEAVE_FULL_SCREEN, display = ButtonDisplay.ICON, size = Size.S, onClick = onClose)
                        }
                        StepSeek(run, now, s, onSeek)
                        Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                            UI.Button(type = ButtonType.SECONDARY, size = Size.S, onClick = { gesture(if (run.isPaused) SequenceService.RESUME else SequenceService.PAUSE) }) {
                                UI.Text(s.tool(if (run.isPaused) "action_resume" else "action_pause"), TextType.LABEL)
                            }
                            UI.Button(type = ButtonType.PRIMARY, size = Size.S, onClick = { gesture(SequenceService.DONE) }) { UI.Text(s.tool("action_done"), TextType.LABEL) }
                        }
                    }
                }
            }
        }
    }
}

/** What a touch of « −10 s » or « +10 s » moves by. */
private const val JUMP = 10_000L

/** The most stops the bar has: the buttons do the fine moves. */
private const val BAR_STOPS = 100L

/** The bar left alone this long is where to go: one move written a drag, not one a stop. */
private const val DRAG_RESTS = 400L

/** How long the bar stays where it was dragged when the step does not follow. */
private const val DRAG_FORGOTTEN = 2_000L

/** How long the controls stay over the video. */
private const val CONTROLS_SHOWN = 4_000L

/** So near its end, a video that stopped is let be, rather than started again for its last moment. */
private const val END_MARGIN = 500L
