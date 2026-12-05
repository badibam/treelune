package app.treelune.tools.path.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.database.entities.ToolInstance
import app.treelune.core.drawing.diagram.DiagramView
import app.treelune.core.look.TileSize
import app.treelune.core.strings.Strings
import app.treelune.core.themes.TagColor
import app.treelune.core.tools.ToolTile
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.rememberShown
import app.treelune.core.utils.DataChangeNotifier
import app.treelune.tools.path.PathRows

/**
 * Where the tile is too small even for the drawing's dots: the short form of the root's readout
 * and its gauge (« 4 / 9 »), in the root's state's colour; the root's state without a readout.
 */
@Composable
private fun Small(run: PathShown.Run) {
    val readout = run.readouts[run.root.id]
    val state = run.state(run.root)
    val color = state?.paint?.color?.let { name -> TagColor.entries.firstOrNull { it.name == name } }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(UI.Space.XS, Alignment.CenterVertically)) {
        UI.Text(readout?.core?.takeIf { it.isNotBlank() } ?: state?.name ?: run.root.name, TextType.BODY, maxLines = 1)
        readout?.gauge?.let { UI.Gauge(it.toFloat(), color) }
    }
}

/**
 * A Path's tile (docs/design/path-flow.md, « Les écrans », H): the run it shows drawn, scaled down,
 * beside the header 4×1; 4 wide and taller, the run's name and status beside the header, its
 * drawing under them; 2 wide, its drawing alone under the header.
 */
@Composable
fun rememberPathTile(tool: ToolInstance): ToolTile {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = PathRows.TOOLTYPE, context = context) }
    var read by rememberShown<PathShown?>("tile:${tool.id}:run") { null }
    var version by remember { mutableIntStateOf(0) }
    LaunchedEffect(tool.id, tool.config_json, version) { read = shown(context, tool.id) }
    LaunchedEffect(tool.id) { DataChangeNotifier.changes.collect { event -> if (event.mayChangeReadings()) version++ } }
    return remember(tool.id) {
        object : ToolTile {
            @Composable
            override fun Summary() = when (val shown = read) {
                is PathShown.Run -> UI.Text("${shown.root.name} · ${shown.status.label(s)}", TextType.CAPTION, maxLines = 2)
                is PathShown.NoRun -> UI.Text(s.tool("screen_no_run"), TextType.CAPTION, maxLines = 2)
                is PathShown.Problem, null -> Unit
            }

            @Composable
            override fun Body(room: TileSize.Room) = Drawn(room)

            @Composable
            override fun Glance() = Drawn(TileSize.Room(2, 1))

                    /**
             * The run's drawing in [room], sideways on one wider than tall; always a graph, its
             * settings in parts left to the page, where one scrolls (docs/design/path-folding.md).
             */
            @Composable
            private fun Drawn(room: TileSize.Room) {
                val run = read as? PathShown.Run ?: return Summary()
                if (run.diagram.spec.nodes.isEmpty()) return
                val graph = remember(run.diagram) { run.diagram.copy(spec = run.diagram.spec.inGraph()) }
                // Folded as their states say (docs/design/path-folding.md)
                val folded = graph.spec.foldedAtFirst
                if (room.rows == null) DiagramView(graph, folded, onTouch = null)
                else DiagramView(graph, folded, onTouch = null, modifier = Modifier.fillMaxSize(), reduced = true,
                    across = room.width > room.rows, none = { Small(run) })
            }
        }
    }
}
