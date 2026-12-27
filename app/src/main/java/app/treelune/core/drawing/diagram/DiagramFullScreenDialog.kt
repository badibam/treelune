package app.treelune.core.drawing.diagram

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import app.treelune.core.selection.Reference
import app.treelune.core.strings.Strings
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.FullScreenDialog
import app.treelune.core.ui.components.Turned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** The part shown, across a rotation. */
private val WindowSaver = listSaver<DiagramWindow, Float>(save = { listOf(it.zoom, it.x, it.y) }, restore = { DiagramWindow(it[0], it[1], it[2]) })

/**
 * A diagram over the whole screen (docs/UI.md, « Diagrams »), upright at first, on its side by a
 * button: whole at first, two fingers enlarge it, one moves it, two quick touches bring the whole
 * back. A touch does what it does on the page ([onTouch]); a group folded or unfolded stays
 * where it was touched, one end of a cut arrow brings the other there.
 */
@Composable
fun DiagramFullScreenDialog(read: DiagramReading.Drawn, folded: Set<String>, onTouch: (DiagramTouch) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    var turned by rememberSaveable { mutableStateOf(false) }
    var window by rememberSaveable(stateSaver = WindowSaver) { mutableStateOf(DiagramWindow()) }
    FullScreenDialog(onDismiss = onDismiss) {
        Turned(turned)
        Column(modifier = Modifier.fillMaxSize().padding(UI.Space.S), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
                UI.ActionButton(action = ButtonAction.LEAVE_FULL_SCREEN, display = ButtonDisplay.ICON, size = Size.S, onClick = onDismiss)
                Box(modifier = Modifier.weight(1f)) { UI.Text(s.shared(if (window.whole) "diagram_full_enlarge" else "diagram_full_whole"), TextType.CAPTION) }
                UI.ActionButton(action = ButtonAction.TURN, display = ButtonDisplay.ICON, size = Size.S) { turned = !turned }
            }
            DiagramZoomView(read, folded, window, { window = it }, onTouch, Modifier.fillMaxWidth().weight(1f))
        }
    }
}

/** A group touched, where it stood in the room and the scale it was shown at: it stands there again once the diagram is laid out anew. */
private data class Held(val id: String, val x: Float, val y: Float, val scale: Float)

/** The diagram [read] in the room it is given, laid out at its width, the part [window] says shown. */
@Composable
private fun DiagramZoomView(read: DiagramReading.Drawn, folded: Set<String>, window: DiagramWindow, onWindow: (DiagramWindow) -> Unit, onTouch: (DiagramTouch) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val s = remember { Strings.`for`(context = context) }
    val density = LocalDensity.current.density
    val unit = UI.drawingUnit()
    val text = rememberDiagramText()
    BoxWithConstraints(modifier = modifier.clipToBounds()) {
        val roomWidth = constraints.maxWidth.toFloat()
        val roomHeight = constraints.maxHeight.toFloat()
        var scene by remember { mutableStateOf<DiagramScene?>(null) }
        var held by remember { mutableStateOf<Held?>(null) }
        // Laid out aside, the last drawing staying meanwhile (DiagramView)
        LaunchedEffect(read, folded, roomWidth, density, unit, text) {
            val laid = withContext(Dispatchers.Default) {
                val nameOf = { thing: Reference -> read.things[thing]?.name }
                val iconOf = { thing: Reference -> read.things[thing]?.icon }
                DiagramSceneBuilder(density, unit, text) { s.shared("diagram_$it") }.build(read.spec, nameOf, folded, roomWidth, fit = true, iconOf = iconOf)
            }
            held?.let { group ->
                held = null
                val area = laid.groupArea(group.id) ?: return@let
                val placing = DiagramPlacing(laid.drawing.width, laid.drawing.height, roomWidth, roomHeight, unit, window)
                // Seen whole, it stays seen whole
                if (!window.whole) onWindow(placing.holding(placing.zoomFor(group.scale), area.left, area.top, group.x, group.y))
            }
            scene = laid
        }
        val drawn = scene ?: return@BoxWithConstraints UI.LoadingIndicator()
        val placing = DiagramPlacing(drawn.drawing.width, drawn.drawing.height, roomWidth, roomHeight, unit, window)
        // The gestures outlive the windows they cause: each reads the diagram as it stands
        val current by rememberUpdatedState(drawn)
        val at by rememberUpdatedState(window)
        val show by rememberUpdatedState(onWindow)
        val touch by rememberUpdatedState(onTouch)
        fun placed(window: DiagramWindow) = DiagramPlacing(current.drawing.width, current.drawing.height, roomWidth, roomHeight, unit, window)
        val gestures = Modifier
            .pointerInput(roomWidth, roomHeight) {
                detectTapGestures(onDoubleTap = { show(DiagramWindow()) }) { offset ->
                    val now = placed(at)
                    val (x, y) = now.pointAt(offset.x, offset.y)
                    val found = current.hitAt(x, y) ?: return@detectTapGestures
                    (found as? DiagramTouch.Group)?.let { group ->
                        current.groupArea(group.id)?.let { held = Held(group.id, now.left + it.left * now.scale, now.top + it.top * now.scale, now.scale) }
                    }
                    (found as? DiagramTouch.Ref)?.let { ref -> current.refArea(ref.pair)?.let { show(now.holding(at.zoom, it.left, it.top, offset.x, offset.y)) } }
                    touch(found)
                }
            }
            .pointerInput(roomWidth, roomHeight) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var next = at
                    var travelled = Offset.Zero
                    var moving = false
                    do {
                        val event = awaitPointerEvent()
                        val pinching = event.changes.count { it.pressed } >= 2
                        val pan = event.calculatePan()
                        travelled += pan
                        if (!pinching && !moving) moving = !next.whole && travelled.getDistance() > viewConfiguration.touchSlop
                        if (!pinching && !moving) continue
                        next = placed(next).moved(pan.x, pan.y)
                        if (pinching) {
                            moving = true
                            val centre = event.calculateCentroid(useCurrent = true)
                            if (centre.isSpecified) next = placed(next).zoomed(event.calculateZoom(), centre.x, centre.y)
                        }
                        show(next)
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    } while (event.changes.any { it.pressed })
                }
            }
        Box(modifier = Modifier.fillMaxSize().then(gestures)) {
            UI.Drawing(drawn.drawing, Modifier
                .wrapContentSize(Alignment.TopStart, unbounded = true)
                .offset { IntOffset(placing.left.roundToInt(), placing.top.roundToInt()) }
                .shownAt(placing.scale))
        }
    }
}
