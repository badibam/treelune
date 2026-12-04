package app.treelune.tools.path

import android.content.Context
import app.treelune.core.database.AppDatabase
import app.treelune.core.strings.Strings
import org.json.JSONObject

/**
 * What changing a Path's config does to its runs (docs/design/path-flow.md, « Changer la
 * config »): refused when it takes away what an open run uses; otherwise what it does, for
 * whoever makes it to agree to — the runs done that can no longer be copied, the states that
 * change in an open run, and its end come.
 */
object PathChange {

    /** The stages named in a sentence at most. */
    private const val NAMED = 5

    /**
     * Why [config] cannot become the config of the Path [toolId]: what a run in preparation,
     * running or awaiting its validation uses would be gone, the place said; null when nothing is.
     * What does not hold today already is not the change's doing.
     */
    suspend fun refuse(context: Context, toolId: String, config: JSONObject): String? {
        val text = Strings.`for`(tool = PathRows.TOOLTYPE, context = context)
        val tool = AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(toolId) ?: return null
        val path = PathRead.of(context, toolId, JSONObject(tool.config_json))
        val after = PathGrammar.fromJson(config)
        for (root in path.stages.filter { it.isRoot && !path.isDone(it) }) {
            val stages = path.stages.filter { it.run == root.id }
            // The key of what is gone shown by the name it has today
            val problem = PathFit.problem(stages, after, { text.tool(it) }, moves = true, from = path.grammar) ?: continue
            if (PathFit.problem(stages, path.grammar, { text.tool(it) }, moves = true) != null) continue
            return text.tool("path_check_used").format(root.name, problem)
        }
        return null
    }

    suspend fun consequences(context: Context, toolId: String, before: JSONObject, after: JSONObject): List<String> {
        val text = Strings.`for`(tool = PathRows.TOOLTYPE, context = context)
        val path = PathRead.of(context, toolId, before)
        val next = PathRead.of(context, toolId, after)
        val lost = path.done().count { PathFit.copyProblem(path, it) { key -> text.tool(key) } == null && PathFit.copyProblem(next, it) { key -> text.tool(key) } != null }
        val copies = listOfNotNull(when (lost) { 0 -> null; 1 -> text.tool("change_copy_lost"); else -> text.tool("change_copies_lost").format(lost) })
        if (path.running() == null && path.awaiting().isEmpty()) return copies

        // The open runs computed with each config, at the same instant, as the judge would
        val now = System.currentTimeMillis()
        // In one reading scope: both configs read the same variables
        val (then, later) = app.treelune.core.reading.ReadingScope.around { path.replay(now, judge = true) to next.replay(now, judge = true) }
        val states = path.runs().filter { !path.isDone(it) }.flatMap { root ->
            fun name(read: PathRead, stage: Stage, key: String?) = key?.let { read.kindOf(stage)?.state(it)?.name ?: it } ?: "–"
            val changed = path.stages.filter { it.run == root.id }.mapNotNull { stage ->
                val from = then.states[stage.id]?.state
                val to = later.states[stage.id]?.state
                if (from == to) null else text.tool("change_state").format(stage.name, name(path, stage, from), name(next, stage, to))
            }
            val shown = changed.take(NAMED).joinToString(", ") + if (changed.size > NAMED) ", +${changed.size - NAMED}" else ""
            listOfNotNull(
                shown.takeIf { changed.isNotEmpty() }?.let { text.tool("change_states").format(root.name, it) },
                text.tool("change_closes").format(root.name).takeIf { root.id in later.closes && root.id !in then.closes && root.status() != RunStatus.AWAITING }
            )
        }
        return copies + states
    }
}
