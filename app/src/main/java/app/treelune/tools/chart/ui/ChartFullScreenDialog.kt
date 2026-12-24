package app.treelune.tools.chart.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.FullScreenDialog
import app.treelune.core.ui.components.Turned
import app.treelune.tools.chart.ChartWindow
import app.treelune.tools.chart.Hit

/** The part of the axis shown, across a rotation. */
private val WindowSaver = listSaver<ChartWindow, Float>(save = { listOf(it.from, it.to) }, restore = { ChartWindow(it[0], it[1]) })

/**
 * A chart over the whole screen (docs/TOOLS.md, « Chart »), upright at first, on its side by a
 * button: the fingers enlarge it and move along its horizontal axis (ChartZoomView). What a touch
 * found stands over the bottom of the chart, whose size it does not change, until a touch beside
 * the marks or the next move.
 */
@Composable
fun ChartFullScreenDialog(chart: ChartReading.Drawn, s: StringsContext, onDismiss: () -> Unit) {
    var turned by rememberSaveable { mutableStateOf(false) }
    var window by rememberSaveable(stateSaver = WindowSaver) { mutableStateOf(ChartWindow()) }
    var touched by remember(chart) { mutableStateOf<Hit?>(null) }
    FullScreenDialog(onDismiss = onDismiss) {
        Turned(turned)
        Column(modifier = Modifier.fillMaxSize().padding(UI.Space.S), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
                UI.ActionButton(action = ButtonAction.LEAVE_FULL_SCREEN, display = ButtonDisplay.ICON, size = Size.S, onClick = onDismiss)
                Box(modifier = Modifier.weight(1f)) { UI.Text(s.tool(if (window.whole) "full_enlarge" else "full_whole"), TextType.CAPTION) }
                UI.ActionButton(action = ButtonAction.TURN, display = ButtonDisplay.ICON, size = Size.S) { turned = !turned }
            }
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                ChartZoomView(chart.spec, chart.tables, chart.period, chart.now, window, onWindow = { window = it; touched = null }, onTap = { touched = it }, modifier = Modifier.fillMaxSize())
                touched?.let { hit ->
                    Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxHeight(DETAILS_SHARE), contentAlignment = Alignment.BottomCenter) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) { ChartDetails(hit, onLeave = onDismiss) }
                    }
                }
            }
        }
    }
}

/** How much of the chart's height what a touch found may cover. */
private const val DETAILS_SHARE = 0.5f
