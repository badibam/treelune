package app.treelune.core.widgets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.navigation.Navigator
import app.treelune.core.navigation.Place
import app.treelune.core.tools.OpenAt
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.utils.LogManager

/**
 * A gesture of a widget's piece that opens something (Gesture.opens), played in the app it opens
 * (docs/UI.md, « Widgets »): a tool's, as its own tile plays it — composed out of sight, its
 * gesture touched once, what it opens shown over the tool's page —, a routine's conversation, as
 * its tile opens it. The page is opened from outside, back on it returning to the phone's screen.
 */
object WidgetGestureHost {

    /** The gesture [gesture] of the thing [thingId], asked for by a widget. */
    data class Asked(val thingId: String, val gesture: String)

    /**
     * [asked] played, then [place] opened, or [place] opened on the entry the gesture opens (a new
     * note); composed for as long as what it opens is, [onEnd] once its page is left.
     */
    @Composable
    fun Play(place: Place, asked: Asked, onLeave: () -> Unit, onEnd: () -> Unit) {
        val context = LocalContext.current
        val routineActions = app.treelune.core.ai.ui.routine.rememberRoutineActions { app.treelune.core.ui.UI.Toast(it, app.treelune.core.ui.Duration.LONG) }
        var tool by remember(asked) { mutableStateOf<ToolInstance?>(null) }
        var opened by remember(asked) { mutableStateOf(false) }
        LaunchedEffect(asked) {
            val database = AppDatabase.getDatabase(context)
            val found = database.toolInstanceDao().getToolInstanceById(asked.thingId)
            if (found != null) {
                tool = found
                return@LaunchedEffect
            }
            val read = app.treelune.core.coordinator.Coordinator(context).processUserAction("routines.get", mapOf("routine_id" to asked.thingId))
            val routine = (read.data?.get("routine") as? Map<*, *>)?.let { app.treelune.core.ai.data.Routine.fromResult(it) }
            if (routine == null) LogManager.ui("Widget: the routine ${asked.thingId} of a gesture not read: ${read.error}", "WARN")
            // Its conversation laid over its page, as its tile opens it, done before the host leaves
            else routineActions.chat(routine).join()
            Navigator.openFromOutside(place, onLeave)
            onEnd()
        }
        // Once its page left, what it opened goes with it
        if (opened && Navigator.top != place && place !in Navigator.stack) {
            LaunchedEffect(Unit) { onEnd() }
            return
        }
        val current = tool ?: return
        val type = ToolTypeManager.getToolType(current.tooltype) ?: return
        val tile = type.rememberTile(current) { at: OpenAt ->
            // The gesture opens the tool on an entry: its page opened on it, nothing left to compose
            Navigator.openFromOutside(place, onLeave, at)
            opened = true
            onEnd()
        }
        val play = tile.Gesture(asked.gesture)
        LaunchedEffect(play != null) {
            if (play == null || opened) return@LaunchedEffect
            play.onTouch()
            if (!opened) {
                Navigator.openFromOutside(place, onLeave)
                opened = true
            }
        }
    }
}
