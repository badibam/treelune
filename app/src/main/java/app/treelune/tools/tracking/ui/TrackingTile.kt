package app.treelune.tools.tracking.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.fields.formatValue
import app.treelune.core.strings.Strings
import app.treelune.core.tools.ToolTile
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.TileLine
import app.treelune.core.utils.DataChangeEvent
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.FormatUtils
import app.treelune.core.utils.LogManager
import app.treelune.tools.tracking.TrackingGestures
import app.treelune.tools.tracking.TrackingKind
import app.treelune.tools.tracking.TrackingShortcut
import org.json.JSONObject

/** The most recent entry of a tracking tool, as its tile shows it. */
private data class LastEntry(val name: String, val timestamp: Long, val value: Any?, val unit: String?)

/**
 * A tracking tool's tile.
 *
 * The summary is its last entry: the one whose stopwatch runs, its name, its time going and a
 * stop button; otherwise the most recent, its value and the time since, with two buttons: the
 * same entry again now (same name, value and unit; an occurrence alone,
 * a timer started again; the user's fields at their default values) and the entry dialog
 * prefilled with its name and value.
 *
 * The body is the shortcuts in the config's order, then a choice's options, by halves on two
 * lines or as the config lays them (ItemSpec): a shortcut with its buttons as on the tool's
 * screen, an option with the button that enters it at once.
 */
@Composable
fun rememberTrackingTile(tool: ToolInstance): ToolTile {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val config = remember(tool.config_json) { JSONObject(tool.config_json) }
    val actions = rememberTrackingActions(tool.id, config)

    var running by app.treelune.core.ui.rememberShown<List<RunningEntry>>("tile:${tool.id}:running") { emptyList() }
    var latest by app.treelune.core.ui.rememberShown<LastEntry?>("tile:${tool.id}:latest") { null }
    var loaded by app.treelune.core.ui.rememberShown<Boolean>("tile:${tool.id}:loaded") { false }
    var version by remember { mutableIntStateOf(0) }

    LaunchedEffect(tool.id, version) {
        val result = coordinator.processUserAction("tool_data.get", mapOf("tool_instance_id" to tool.id, "limit" to 1))
        if (!result.isSuccess) {
            LogManager.tracking("Tile of ${tool.id}: last entry not read: ${result.error}", "ERROR")
            return@LaunchedEffect
        }
        latest = (result.data?.get("entries") as? List<*>)?.firstOrNull()?.let { it as? Map<*, *> }?.let { entry ->
            val data = entry["data"] as? Map<*, *>
            LastEntry(entry["name"] as? String ?: "", (entry["timestamp"] as Number).toLong(), data?.get("value"), data?.get("unit") as? String)
        }
        running = if (actions.kind == TrackingKind.TIMER) actions.loadRunning() ?: return@LaunchedEffect else emptyList()
        loaded = true
    }
    LaunchedEffect(tool.id) {
        DataChangeNotifier.changes.collect { event ->
            if (event is DataChangeEvent.ToolDataChanged && event.toolInstanceId == tool.id) version++
        }
    }

    return remember(actions) {
        object : ToolTile {
            // Under its icon: the last value noted with its unit (« 72,4 kg »), its name for an entry without one
            @Composable
            override fun Value(): String? {
                if (!loaded) return null
                val last = latest ?: return null
                return (last.value?.let { listOfNotNull(actions.valueField?.formatValue(it, context), last.unit).joinToString(" ") } ?: last.name).takeIf { it.isNotBlank() }
            }

            @Composable
            override fun Summary() {
                // Nothing to show until loaded: the tile keeps its header alone meanwhile
                if (!loaded) return
                actions.Dialog()
                val s = remember { Strings.`for`(tool = "tracking", context = context) }
                val current = running.firstOrNull()
                val last = latest
                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                    when {
                        current != null -> {
                            UI.Text(current.name, TextType.BODY, maxLines = 1)
                            Line {
                                // The time takes the free width, keeping the button at the end of a wide tile
                                Box(modifier = Modifier.weight(1f)) { ElapsedText(current, actions.valueField?.config, s) }
                                QuickButton(ButtonAction.STOP, !actions.isSaving) { actions.stop(current) }
                            }
                        }
                        last != null -> {
                            val shown = listOfNotNull(last.name, last.value?.let { actions.valueField?.formatValue(it, context) }, last.unit)
                            UI.Text(shown.joinToString(" "), TextType.BODY, maxLines = 1)
                            Line {
                                Box(modifier = Modifier.weight(1f)) {
                                    // Beside two buttons as tall as a finger: room for two lines
                                    UI.Text(FormatUtils.formatRelativeTimeShort(last.timestamp, context), TextType.CAPTION, maxLines = 2)
                                }
                                QuickButton(ButtonAction.REPEAT, !actions.isSaving) { again(actions, last) }
                                QuickButton(ButtonAction.EDIT, !actions.isSaving) {
                                    actions.openDialog(last.name, last.value, last.unit, nameEditable = true, offerShortcut = false)
                                }
                            }
                        }
                        else -> {
                            UI.Text(s.tool("tile_no_entry"), TextType.CAPTION, maxLines = 1)
                            Line {
                                Box(modifier = Modifier.weight(1f))
                                QuickButton(ButtonAction.ADD, !actions.isSaving) {
                                    actions.openFreeEntry()
                                }
                            }
                        }
                    }
                }
            }

            // The gesture a piece names (TrackingGestures): the free entry, or the first
            // shortcut's « + » or pencil, as the tool's screen does them; one the config no longer
            // offers (its shortcut gone) says so when touched

            @Composable
            override fun Gesture(name: String): app.treelune.core.gestures.GesturePlay? {
                if (!loaded) return null
                actions.Dialog()
                val enabled = !actions.isSaving
                val first = actions.shortcuts.firstOrNull()
                val gone = { action: ButtonAction ->
                    app.treelune.core.gestures.GesturePlay(action) {
                        UI.Toast(Strings.`for`(tool = "tracking", context = context).tool("gesture_gone"), app.treelune.core.ui.Duration.LONG)
                    }
                }
                return when (name) {
                    TrackingGestures.FREE_ENTRY -> app.treelune.core.gestures.GesturePlay(ButtonAction.ADD, enabled) { actions.openFreeEntry() }
                    TrackingGestures.SHORTCUT_ADD -> first?.let { actions.shortcutAdd(it, running) }
                        ?.let { (action, touch) -> app.treelune.core.gestures.GesturePlay(action, enabled, touch) } ?: gone(ButtonAction.ADD)
                    TrackingGestures.SHORTCUT_EDIT -> first?.takeIf { actions.shortcutsEdit }
                        ?.let { shortcut -> app.treelune.core.gestures.GesturePlay(ButtonAction.EDIT, enabled) { actions.editShortcut(shortcut) } } ?: gone(ButtonAction.EDIT)
                    TrackingGestures.CHOOSE -> {
                        var choosing by remember { mutableStateOf(false) }
                        if (choosing) ShortcutsWindow(actions, running) { choosing = false }
                        app.treelune.core.gestures.GesturePlay(ButtonAction.ADD, enabled) { choosing = true }
                    }
                    else -> gone(ButtonAction.ADD)
                }
            }

            @Composable
            override fun Body(room: app.treelune.core.look.TileSize.Room) {
                if (!loaded) return
                val s = remember { Strings.`for`(tool = "tracking", context = context) }
                // A shortcut, or an option of a choice
                val items: List<Any> = actions.shortcuts + actions.choice?.options.orEmpty()
                app.treelune.core.ui.components.TileGrid(room, items) { item ->
                    when (item) {
                        is TrackingShortcut -> TileLine(
                            shortcutLabel(item, actions.kind) { app.treelune.core.utils.NumberFormatting.formatForDisplay(it.toDouble(), context = context) },
                            // A running stopwatch's time under its name, which keeps the width beside the button
                            secondary = running.firstOrNull { it.name == item.name }?.let { elapsedText(it, actions.valueField?.config, s) },
                            trailing = { ShortcutButtons(actions, item, running, null, withElapsed = false) }
                        )
                        is String -> TileLine(trailing = { QuickButton(ButtonAction.ADD, !actions.isSaving) { actions.quickSaveOption(item) } }) {
                            OptionLabel(actions.choice!!, item)
                        }
                    }
                }
            }
        }
    }
}

/** One line of the summary: its parts side by side, centered on the line. */
@Composable
private fun Line(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UI.Space.XS), verticalAlignment = Alignment.CenterVertically, content = content)

/** The same entry as [last], now: a timer starts again. */
private fun again(actions: TrackingActions, last: LastEntry) = when (actions.kind) {
    TrackingKind.TIMER -> actions.start(last.name)
    TrackingKind.OCCURRENCE -> actions.quickSave(last.name, null, null)
    else -> actions.quickSave(last.name, last.value, last.unit)
}

/**
 * The window of the gesture « Choose » (TrackingGestures.CHOOSE): its shortcuts, each with its
 * buttons, and a choice's options, each noted with one touch, as its tile's body lists them;
 * closed by its button, or once a touch has noted something.
 */
@Composable
private fun ShortcutsWindow(actions: TrackingActions, running: List<RunningEntry>, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val s = remember { Strings.`for`(tool = "tracking", context = context) }
    UI.Dialog(type = app.treelune.core.ui.DialogType.INFO, onConfirm = onDismiss, onCancel = onDismiss) {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(UI.Space.S)
        ) {
            UI.Text(s.tool("gesture_choose"), app.treelune.core.ui.TextType.SUBTITLE)
            actions.shortcuts.forEach { shortcut ->
                TileLine(
                    shortcutLabel(shortcut, actions.kind) { app.treelune.core.utils.NumberFormatting.formatForDisplay(it.toDouble(), context = context) },
                    secondary = running.firstOrNull { it.name == shortcut.name }?.let { elapsedText(it, actions.valueField?.config, s) },
                    trailing = { ShortcutButtons(actions, shortcut, running, null, withElapsed = false) }
                )
            }
            actions.choice?.options.orEmpty().forEach { option ->
                TileLine(trailing = { QuickButton(ButtonAction.ADD, !actions.isSaving) { actions.quickSaveOption(option); onDismiss() } }) {
                    OptionLabel(actions.choice!!, option)
                }
            }
        }
    }
}
