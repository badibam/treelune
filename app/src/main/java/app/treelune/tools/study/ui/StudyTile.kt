package app.treelune.tools.study.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.gestures.GesturePlay
import app.treelune.core.navigation.Navigator
import app.treelune.core.navigation.Place
import app.treelune.core.strings.Strings
import app.treelune.core.tools.ToolTile
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.Duration
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.TileGrid
import app.treelune.core.ui.components.TileLine
import app.treelune.core.ui.rememberShown
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.core.utils.LogManager
import app.treelune.tools.study.StudyDeck
import kotlinx.coroutines.launch

/**
 * A Study tool's tile. The summary is what is left for today: « 14 to review · 6 new », or in the
 * manual rhythm how many cards were passed at their last answer, « 7 passed out of 40 »; and the
 * cards reported when there are some; the body a line per shortcut with its own, then per value of
 * the first series of tiles. Its button starts the day's cards, all of them, and opens the page on
 * them; during a session, it opens the page. A touch opens the tool. Read again when any tool's entries change,
 * the source's among them: a word added is a card more.
 */
@Composable
fun rememberStudyTile(tool: ToolInstance): ToolTile {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val s = remember { Strings.`for`(tool = "study", context = context) }
    var counts by rememberShown<StudyCounts?>("tile:${tool.id}:counts") { null }
    var problem by rememberShown<String?>("tile:${tool.id}:problem") { null }
    var version by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val open = { Navigator.push(Place.Tool(tool.id, tool.zone_id)) }

    LaunchedEffect(tool.id, tool.config_json, version) {
        val result = coordinator.processUserAction("study.counts", mapOf("tool_instance_id" to tool.id))
        if (!result.isSuccess) {
            LogManager.ui("Study tile ${tool.id}: counts not read: ${result.error}", "ERROR")
            problem = result.error
            return@LaunchedEffect
        }
        counts = StudyCounts.of(result.data)
        problem = null
    }
    LaunchedEffect(tool.id) {
        DataChangeNotifier.changes.collect { event -> if (event.mayChangeReadings()) version++ }
    }

    return remember(tool.id) {
        object : ToolTile {
            @Composable
            override fun Summary() {
                problem?.let { return UI.Text(it, TextType.CAPTION, maxLines = 2) }
                val loaded = counts ?: return
                val text = listOfNotNull(loaded.text(s), s.tool("count_reported").format(loaded.reported).takeIf { loaded.reported > 0 }).joinToString(" · ")
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { UI.Text(text, TextType.BODY, maxLines = 2) }
            }

            // Under its icon: the cards left for today, none when there are none; nothing is left to do in the manual rhythm
            @Composable
            override fun Value(): String? = counts?.takeIf { !it.manual }?.offered?.takeIf { it > 0 }?.toString()

            // Its one gesture, start: the day's cards reviewed, or the session going on opened
            @Composable
            override fun Gesture(name: String): GesturePlay? {
                val loaded = counts ?: return null
                if (StudySessions.running[tool.id] != null) return GesturePlay(ButtonAction.VIEW) { open() }
                return GesturePlay(ButtonAction.START, enabled = loaded.offered > 0) {
                    scope.launch {
                        val refused = StudySessions.start(context, tool.id, StudyDeck.Scope())
                        if (refused == null) open() else UI.Toast(refused, Duration.LONG)
                    }
                }
            }

            @Composable
            override fun Body(room: app.treelune.core.look.TileSize.Room) {
                val loaded = counts ?: return
                // With nothing chosen, what a tile would give is what its value has for today
                val lines = loaded.shortcuts.map { it.name to loaded.textOf(it, s) } +
                    loaded.series.firstOrNull { it.path != null }?.tiles.orEmpty().map { it.label to loaded.textOf(it, s) }
                TileGrid(room, lines) { (label, count) ->
                    TileLine(label, trailing = { UI.Text(count, TextType.CAPTION, maxLines = 1) })
                }
            }
        }
    }
}
