package app.treelune.tools.path.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.drawing.diagram.DiagramFill
import app.treelune.core.drawing.diagram.DiagramNode
import app.treelune.core.drawing.diagram.DiagramReading
import app.treelune.core.drawing.diagram.DiagramShape
import app.treelune.core.readouts.ReadoutComputed
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.themes.TagColor
import app.treelune.core.ui.UI
import app.treelune.tools.path.PathDiagram
import app.treelune.tools.path.PathGrammar
import app.treelune.tools.path.PathRead
import app.treelune.tools.path.PathReplay
import app.treelune.tools.path.PathRows
import app.treelune.tools.path.RunStatus
import app.treelune.tools.path.Stage
import app.treelune.tools.path.StateRule
import kotlinx.coroutines.launch

/** What a Path's page and tile show: one of its runs, its root and its stages, and the replay now; that it has none; or why it cannot be read. */
internal sealed interface PathShown {
    data class Run(val path: PathRead, val root: Stage, val stages: List<Stage>, val outcome: PathReplay.Outcome, val readouts: Map<String, ReadoutComputed>) : PathShown {

        val status: RunStatus = root.status()

        /** The grammar the run is read with: its own once it is done. */
        val grammar: PathGrammar = path.grammarOf(root.id)

        /** The run drawn as the shared diagram, each stage in its state now, a run done's frozen. */
        val diagram: DiagramReading.Drawn by lazy {
            DiagramReading.Drawn(PathDiagram.of(grammar, stages, { outcome.states[it.id]?.state }, { outcome.states[it.id]?.marks.orEmpty() }, { readouts[it.id] }), emptyMap())
        }

        /** The state [stage] is in now; null when it has none. */
        fun state(stage: Stage): StateRule? = state(path, outcome, stage)
    }
    data class NoRun(val path: PathRead) : PathShown
    data class Problem(val message: String) : PathShown
}

/** The state [stage] of any run is in now, in its run's grammar; null when it has none. */
internal fun state(path: PathRead, outcome: PathReplay.Outcome, stage: Stage): StateRule? = outcome.states[stage.id]?.state?.let { path.kindOf(stage)?.state(it) }

/** The run [runId] of the Path [toolId], or by default the one it shows (PathRead.shown). */
internal suspend fun shown(context: Context, toolId: String, runId: String? = null): PathShown = try { app.treelune.core.reading.ReadingScope.around {
    val path = PathRead.of(context, toolId)
    val run = path?.let { read -> runId?.let { read.stage(it) }?.takeIf { it.isRoot } ?: read.shown() }
    when {
        path == null -> PathShown.Problem("")
        run == null -> PathShown.NoRun(path)
        else -> {
            val now = System.currentTimeMillis()
            val outcome = path.replay(now)
            val stages = path.stages.filter { it.run == run.id }
            PathShown.Run(path, run, stages, outcome, path.readouts(stages, outcome, now))
        }
    }
} } catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: IllegalStateException) {
    PathShown.Problem(e.message ?: "")
}

/** What the whole of a Path is called, « Cycle ». */
internal fun PathRead.wholeName(): String = grammar.kind(grammar.rootKind)?.name ?: ""

/** A run's status in words. */
internal fun RunStatus.label(s: StringsContext): String = s.tool("status_$key")

/** The box a state is named in, as the boxes of the diagram show it: its colour, full or outlined, faded. */
internal fun stateNode(rule: StateRule): DiagramNode = DiagramNode(
    id = rule.key, label = rule.name, shape = DiagramShape.ROUNDED, thing = null,
    color = rule.paint?.color?.let { name -> TagColor.entries.firstOrNull { it.name == name } },
    fill = if (rule.paint?.fill == true) DiagramFill.FULL else DiagramFill.OUTLINE,
    faded = rule.paint?.faded == true
)

/**
 * Sends an operation of the Path [toolId], one at a time; a refusal is said, a success given to
 * the caller with what it returned.
 */
internal class PathWriter(private val send: (String, Map<String, Any?>, (Map<String, Any?>) -> Unit) -> Unit) {
    fun write(operation: String, params: Map<String, Any?> = emptyMap(), after: (Map<String, Any?>) -> Unit = {}) = send(operation, params, after)
}

@Composable
internal fun rememberPathWriter(toolId: String): PathWriter {
    val context = LocalContext.current
    val s = remember { Strings.`for`(tool = PathRows.TOOLTYPE, context = context) }
    val coordinator = remember { Coordinator(context) }
    val scope = rememberCoroutineScope()
    return remember(toolId) {
        var writing = false
        PathWriter { operation, params, after ->
            if (!writing) {
                writing = true
                scope.launch {
                    val result = coordinator.processUserAction("path.$operation", mapOf("tool_instance_id" to toolId) + params)
                    writing = false
                    if (result.isSuccess) after(result.data?.entries?.associate { it.key to it.value }.orEmpty()) else UI.Toast(result.error ?: s.shared("service_error_operation_failed"))
                }
            }
        }
    }
}
