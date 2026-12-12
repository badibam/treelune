package app.treelune.tools.path

import android.content.Context
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.reading.ReadingScope
import app.treelune.core.selection.TimeResolver
import app.treelune.core.strings.Strings
import app.treelune.core.terms.TermReader
import org.json.JSONObject

/**
 * One Path read from the app: its config's grammar, its stages, and their replay at an instant
 * (PathReplay), the core's terms read by the core (TermReader), relative dates on the user's
 * calendar.
 */
class PathRead private constructor(
    val toolId: String,
    val config: JSONObject,
    val grammar: PathGrammar,
    val entities: List<ToolDataEntity>,
    val stages: List<Stage>,
    private val context: Context
) {

    private val s = Strings.`for`(tool = PathRows.TOOLTYPE, context = context)

    /**
     * The replay at [now]; with [judge], the judge's records to write among what it gives. A rule
     * that reads what is computed from it is one of its problems, and does not hold (Replaying).
     *
     * @throws IllegalStateException inside the same replay of the same Path
     */
    suspend fun replay(now: Long, judge: Boolean = false): PathReplay.Outcome = replayed(now, judge).first

    /**
     * The replay at [now] as the Path's views give it to whoever reads them.
     *
     * @throws IllegalStateException when its rules read what is computed from them: its states are not known
     */
    suspend fun viewed(now: Long): PathReplay.Outcome = replayed(now, judge = false).let { (outcome, looped) -> if (looped) throw loop() else outcome }

    private suspend fun replayed(now: Long, judge: Boolean): Pair<PathReplay.Outcome, Boolean> {
        val replaying = Replaying.enter(kotlin.coroutines.coroutineContext[Replaying], toolId, judge) ?: throw loop()
        val outcome = kotlinx.coroutines.withContext(replaying) {
            PathReplay(grammar, toolId, rules(), { TimeResolver.at(it) }, { s.shared(it) }, { s.tool(it) }).replay(stages, now, judge)
        }
        return outcome to replaying.looped
    }

    private fun loop() = IllegalStateException(s.tool("path_problem_read_loop").format(config.optString("name")))

    /** The roots of its runs opened so far, the latest first. */
    fun runs(): List<Stage> = stages.filter { it.isRoot && it.status() != RunStatus.PREPARED }.sortedByDescending { startOf(it) }

    /** The roots of its runs prepared, in the order they are to open. */
    fun prepared(): List<Stage> = stages.filter { it.isRoot && it.status() == RunStatus.PREPARED }.sortedWith(compareBy({ it.position }, { it.createdAt }))

    /** When the run [root] heads opened; null for one prepared. */
    fun startOf(root: Stage): Long? = root.moves.firstOrNull { it.state == Move.START }?.at

    /** Whether the run [root] heads is done: its journal holds its end. */
    fun isDone(root: Stage): Boolean = root.status() == RunStatus.DONE

    /** The roots of the open runs awaiting their validation, the latest opened first. */
    fun awaiting(): List<Stage> = runs().filter { it.status() == RunStatus.AWAITING }

    /** The roots of its runs done, the latest ended first. */
    fun done(): List<Stage> = runs().filter { isDone(it) }.sortedByDescending { root -> root.moves.last { it.state == Move.END }.at }

    /** The run that is running; null when none is. */
    fun running(): Stage? = runs().firstOrNull { it.status() == RunStatus.RUNNING }

    /** The run shown by default: the one running, else the latest awaiting its validation, the next prepared, the last done. */
    fun shown(): Stage? = running() ?: awaiting().firstOrNull() ?: prepared().firstOrNull() ?: done().firstOrNull()

    private val grammars = mutableMapOf<String, PathGrammar>()

    /** The grammar the run [run] is read with: the one it keeps when it is done, the Path's otherwise. */
    fun grammarOf(run: String): PathGrammar = grammars.getOrPut(run) { stage(run)?.grammar?.let { PathGrammar.fromJson(it) } ?: grammar }

    /** The kind of [stage], in its run's grammar; null for a kind gone. */
    fun kindOf(stage: Stage): Kind? = grammarOf(stage.run).kind(stage.kind)

    fun stage(id: String): Stage? = stages.firstOrNull { it.id == id }

    /** [stage] as `self` reads it in the replay [outcome]: its relations in its run, its state and its last move there. */
    fun selfOf(stage: Stage, outcome: PathReplay.Outcome): PathSelf.Of {
        val kind = kindOf(stage) ?: throw IllegalStateException(s.tool("path_problem_kind").format(stage.kind))
        val children = stages.filter { it.run == stage.run }.groupBy { it.parent }
        return object : PathSelf.Of {
            override val stage = stage
            override val kind = kind
            override fun previous() = PathOrder.previous(stage, children)
            override fun siblings() = children[stage.parent].orEmpty().filter { it.id != stage.id }.sortedBy { it.position }
            override fun content() = children[stage.id].orEmpty().sortedBy { it.position }
            override fun lastMove() = outcome.states[stage.id]?.lastMove
            override fun state() = outcome.states[stage.id]?.let { (it.state ?: return null) to it.since }
            override fun runStart() = stage(stage.run)?.moves?.firstOrNull { it.state == Move.START }?.at
            override fun runEnd() = stage(stage.run)?.plannedEnd
        }
    }

    /** The rows of its views in the replay [outcome], as a rule reads them. */
    fun rowsOf(outcome: PathReplay.Outcome): PathRules.Rows = object : PathRules.Rows {
        override fun stages() = outcome.rows
        override fun moves() = outcome.moves
        override val stageFields = PathRows.stageFields(grammar)
        override val moveFields = PathRows.moveFields(grammar)
    }

    /**
     * How its rules read: its own views in the rows given, anything else by the core, each term
     * once per instant for the life of what is returned (one replay), or of the reading scope
     * around (ReadingScope), shared by the replays of one piece of work: the stages of a kind
     * mostly read the same terms, against thresholds of their own.
     */
    suspend fun rules(): PathRules {
        val reader = TermReader(context)
        val read = kotlin.coroutines.coroutineContext[ReadingScope]?.terms ?: mutableMapOf()
        return PathRules(toolId, { term, at -> read.getOrPut(term.toJson().toString() to at) { reader.read(term, at) } }, { TimeResolver.at(it) }, { s.shared(it) }, { s.tool(it) })
    }

    /**
     * The readout of each of [of] whose kind has one (« L'apparence d'une brique »), computed on
     * it at [now] in the replay [outcome]: its values read with `self`, its short form and its gauge.
     */
    suspend fun readouts(of: List<Stage>, outcome: PathReplay.Outcome, now: Long): Map<String, app.treelune.core.readouts.ReadoutComputed> {
        val rules = rules()
        val rows = rowsOf(outcome)
        return of.mapNotNull { stage ->
            val readout = kindOf(stage)?.readout ?: return@mapNotNull null
            val self = selfOf(stage, outcome)
            stage.id to app.treelune.core.readouts.ReadoutComputed.of(readout, now, stage.name, context) { json, _ -> rules.read(json, self, rows, now) }
        }.toMap()
    }

    fun entity(id: String): ToolDataEntity? = entities.firstOrNull { it.id == id }

    companion object {
        /**
         * The Path [toolId] as it is now; null when it is no Path.
         *
         * @throws IllegalStateException on a stage that does not read
         */
        suspend fun of(context: Context, toolId: String): PathRead? {
            val database = AppDatabase.getDatabase(context)
            val tool = database.toolInstanceDao().getToolInstanceById(toolId)?.takeIf { it.tooltype == PathRows.TOOLTYPE } ?: return null
            return of(context, toolId, JSONObject(tool.config_json))
        }

        /** The Path [toolId] read with [config]. */
        suspend fun of(context: Context, toolId: String, config: JSONObject): PathRead {
            val entities = AppDatabase.getDatabase(context).toolDataDao().getByToolInstance(toolId)
            return PathRead(toolId, config, PathGrammar.fromJson(config), entities, PathStages.all(entities), context)
        }
    }
}
