package app.treelune.tools.statistics.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.gestures.GesturePlay
import app.treelune.core.strings.Strings
import app.treelune.core.tools.OpenAt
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
import app.treelune.tools.statistics.Answers
import app.treelune.tools.statistics.Experiments
import app.treelune.tools.statistics.Followed
import app.treelune.tools.statistics.Question
import app.treelune.tools.statistics.StatisticsToolType
import kotlinx.coroutines.launch

/**
 * A Statistics tool's tile. The summary is the draw of the experiment going on, or the answer of the
 * first question chosen for the tile; the body each of them, or the data followed while none is
 * chosen. Its gesture draws, just before an occasion, for the experiment that waits for it.
 */
@Composable
fun rememberStatisticsTile(tool: ToolInstance, open: (OpenAt) -> Unit): ToolTile {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val scope = rememberCoroutineScope()
    val s = remember { Strings.`for`(tool = "statistics", context = context) }
    var overview by rememberShown<Map<String, Any?>?>("tile:${tool.id}:overview") { null }
    var problem by rememberShown<String?>("tile:${tool.id}:problem") { null }
    var version by remember { mutableIntStateOf(0) }

    LaunchedEffect(tool.id, tool.config_json, version) {
        val result = coordinator.processUserAction("statistics.overview", mapOf("tool_instance_id" to tool.id))
        if (!result.isSuccess) {
            LogManager.ui("Statistics tile ${tool.id}: not read: ${result.error}", "ERROR")
            problem = result.error
            return@LaunchedEffect
        }
        overview = result.data
        problem = null
    }
    LaunchedEffect(tool.id) { DataChangeNotifier.changes.collect { event -> if (event.mayChangeReadings()) version++ } }

    return remember(tool.id) {
        object : ToolTile {
            /** What the tile says, in order: the experiments going on, then the questions chosen for it. */
            private fun shown(): List<Map<*, *>> = maps(overview?.get("questions")).let { questions ->
                questions.filter { it[Answers.TYPE] == Question.EXPERIMENT && it["status"] in setOf(Experiments.WAITING, StatisticsToolType.RUNNING) } + questions.filter { it[Question.ON_TILE] == true }
            }

            private fun said(question: Map<*, *>) = (question[Answers.SHORT] ?: question["error"])?.toString().orEmpty()

            @Composable
            override fun Summary() {
                problem?.let { return UI.Text(it, TextType.CAPTION, maxLines = 2) }
                val read = overview ?: return
                val first = shown().firstOrNull()
                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                    if (first == null) UI.Text(s.tool(if (maps(read[Followed.LIST]).isEmpty()) "page_empty" else "tile_none"), TextType.CAPTION, maxLines = 2)
                    else {
                        UI.Text(said(first), TextType.BODY, maxLines = 1)
                        UI.Text(first[Answers.TITLE].toString(), TextType.CAPTION, maxLines = 1)
                    }
                }
            }

            @Composable
            override fun Gesture(name: String): GesturePlay? {
                if (overview == null) return null
                return GesturePlay(ButtonAction.START) {
                    scope.launch {
                        val result = coordinator.processUserAction("statistics.draw", mapOf("tool_instance_id" to tool.id))
                        UI.Toast(if (result.isSuccess) s.tool("draw_said").format(result.data?.get("label"), result.data?.get("number"), result.data?.get("of")) else result.error ?: s.shared("message_error_simple"), Duration.LONG)
                    }
                }
            }

            @Composable
            override fun Body(room: app.treelune.core.look.TileSize.Room) {
                val read = overview ?: return
                val lines = shown().map { Triple(it["id"] as String?, it[Answers.TITLE].toString(), said(it)) }
                    .ifEmpty { maps(read[Followed.LIST]).map { Triple(null, it["name"].toString(), (it["error"] ?: it[Answers.SHORT])?.toString().orEmpty()) } }
                TileGrid(room, lines) { (id, title, answer) ->
                    TileLine(title, modifier = if (id == null) Modifier else Modifier.clickable { open(OpenAt.Entry(id)) }, secondary = answer)
                }
            }
        }
    }
}
