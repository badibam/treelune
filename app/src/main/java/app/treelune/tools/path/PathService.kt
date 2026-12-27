package app.treelune.tools.path

import android.content.Context
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.fields.FieldType
import app.treelune.core.services.ExecutableService
import app.treelune.core.services.OperationResult
import app.treelune.core.strings.Strings
import app.treelune.core.utils.JsonUtils
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * A Path's operations, for the screen and the AI alike (docs/TOOLS.md, « Path »). Its stages are written by these alone, an ordinary creation being
 * refused; each operation is one step of the history of writes, however many stages it writes.
 *
 * - write_plan: `stages`, a flat list of stages, each `{key, under, kind, name, icon, fields, links}`, `under` the `key` of the one it goes into, its
 *   links naming stages of the send by their `key` or stages already there by id; under `parent`,
 *   by default the root of the run running, else of the next one prepared. Checked whole (kinds allowed where they stand, link types,
 *   loops of a type a rule reads), then written; the ids given back by key.
 * - update_stage: `stage`, and `name`, `icon` (its own, in place of its kind's; null for its
 *   kind's again), `fields` (merged, a null removing one), `links` (those
 *   arriving on it, replaced) or `links_to` (those leaving it, replaced on the stages they reach).
 * - move_stage: `stage`, into `parent` (at its end) or to `position` among its siblings; the root
 *   of a run prepared, to `position` among them.
 * - delete_stage: `stage`, with its content, the links that arrived from it removed; the root of a
 *   run prepared or done, the run.
 * - note: `stage`, `state` — a manual state its `note_if` allows — at `at` (now by default),
 *   with `note`: one more move, the state noted already or not; gives back the step of the
 *   history it wrote (`step_id`).
 * - prepare: a run made, named `name`, its plan empty or copied from the run `copy`, whatever its
 *   status, without its moves nor its fields to fill.
 * - start: `run`, prepared (the next one by default), opened; refused while one is running.
 * - stop: `run` (the one running by default) closed, every stage's state frozen, with the config
 *   it was judged with; validate: a run awaiting validation closed.
 * - judge: the judge's records written and the runs that reached their end closed, by the app.
 * - state: the states of the stages of every run, now, and what the replay could not do.
 */
class PathService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(tool = PathRows.TOOLTYPE, context = context)
    private val coordinator = Coordinator(context)

    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        val toolId = params.optString("tool_instance_id").takeIf { it.isNotEmpty() }
            ?: return OperationResult.error(s.shared("service_error_missing_tool_instance_id"))
        // One reading scope for the whole operation: its replays read the same variables
        return try { app.treelune.core.reading.ReadingScope.around {
            val path = PathRead.of(context, toolId) ?: return@around OperationResult.error(s.shared("service_error_tool_instance_not_found").format(toolId))
            val result = when (operation) {
                "write_plan" -> writePlan(path, params)
                "update_stage" -> updateStage(path, params)
                "move_stage" -> moveStage(path, params)
                "delete_stage" -> deleteStage(path, params)
                "note" -> note(path, params)
                "prepare" -> prepare(path, params)
                "start" -> start(path, params)
                "stop" -> stop(path, params)
                "validate" -> validate(path, params)
                "judge" -> judge(path)
                "state" -> state(path)
                else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
            }
            // A change of the Path itself may make a rule hold: the judge passes after it
            if (result.success && operation in CHANGES) PathRead.of(context, toolId)?.let { judge(it) }
            result
        } } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Refused) {
            OperationResult.error(e.message ?: "")
        } catch (e: IllegalStateException) {
            OperationResult.error(e.message ?: s.shared("service_error_operation_failed"))
        }
    }

    /** A refusal in words, which the operation gives back as its error. */
    private class Refused(message: String) : Exception(message)

    // -----------------------------------------------------------------------------------------
    // The plan
    // -----------------------------------------------------------------------------------------

    /**
     * One stage of a plan sent, read. The send is a flat list: [under] names the key of the stage
     * of the send it goes into, null for the stage the send is written under. Not a data class:
     * two stages sent alike (two « Session » without a key) stay two, compared by identity.
     */
    private class Planned(val key: String?, val under: String?, val kind: String, val name: String, val fields: Map<String, Any?>, val links: List<Pair<String, String>>, val icon: String?)

    private fun planned(json: JSONObject): Planned = Planned(
        key = json.optString("key").takeIf { it.isNotEmpty() },
        under = json.optString("under").takeIf { it.isNotEmpty() },
        kind = json.optString("kind").takeIf { it.isNotEmpty() } ?: throw Refused(s.tool("path_error_plan_kind").format(json.optString("name"))),
        name = json.optString("name").takeIf { it.isNotBlank() } ?: throw Refused(s.tool("path_error_plan_name")),
        fields = json.optJSONObject("fields")?.let { JsonUtils.toMap(it) }.orEmpty(),
        links = objects(json.optJSONArray("links")).map { (it.optString("from") to it.optString("type")) },
        icon = json.optString("icon").takeIf { it.isNotBlank() && !json.isNull("icon") }?.trim()
    )

    private suspend fun writePlan(path: PathRead, params: JSONObject): OperationResult {
        val parentId = params.optString("parent").takeIf { it.isNotEmpty() }
            ?: (path.running() ?: path.prepared().firstOrNull())?.id ?: throw Refused(s.tool("path_error_no_run"))
        val parent = path.stage(parentId) ?: throw Refused(s.tool("path_error_stage").format(parentId))
        refuseDone(path, parent)
        val sent = objects(params.optJSONArray("stages")).map { planned(it) }
        if (sent.isEmpty()) throw Refused(s.shared("service_error_missing_required_params").format("stages"))
        val keys = mutableMapOf<String, Planned>()
        sent.forEach { stage -> stage.key?.let { key -> if (keys.put(key, stage) != null) throw Refused(s.tool("path_error_plan_key").format(key)) } }
        sent.forEach { stage -> stage.under?.let { if (it !in keys) throw Refused(s.tool("path_error_plan_under").format(stage.name, it)) } }
        // Each stage checked against the kind it goes into, numbered among the stages of the send beside it
        val after = path.stages.filter { it.parent == parent.id }.maxOfOrNull { it.position }?.plus(1) ?: 0
        val positions = mutableMapOf<Planned, Int>()
        for ((under, beside) in sent.groupBy { it.under }) {
            val parentKind = under?.let { keys.getValue(it).kind } ?: parent.kind
            beside.forEachIndexed { i, stage ->
                val kind = path.grammar.kind(stage.kind) ?: throw Refused(s.tool("path_problem_kind").format(stage.kind))
                val into = path.grammar.kind(parentKind) ?: throw Refused(s.tool("path_problem_kind").format(parentKind))
                if (stage.kind !in into.contains) throw Refused(s.tool("path_error_contains").format(stage.name, kind.name, into.name))
                refuseFields(kind, stage.fields, stage.name)
                positions[stage] = if (under == null) after + i else i
            }
        }
        // Written a stage's parent before it, whatever the order of the send; a pass that writes
        // nothing leaves stages that go into one another
        val placed = mutableListOf<Planned>()
        while (placed.size < sent.size) {
            val ready = sent.filter { it !in placed && (it.under == null || keys.getValue(it.under) in placed) }
            if (ready.isEmpty()) throw Refused(s.tool("path_error_plan_under_loop").format(sent.filter { it !in placed }.joinToString(", ") { it.name }))
            placed += ready
        }
        // The links name a stage of the send by its key, or one already there by id
        val readTypes = PathOrder.linkTypesRead(path.grammar)
        for (stage in placed) for ((from, type) in stage.links) {
            if (path.grammar.linkTypes.none { it.key == type }) throw Refused(s.tool("path_error_link_type").format(type, path.grammar.linkTypes.joinToString(", ") { it.key }))
            if (from !in keys && path.stage(from) == null) throw Refused(s.tool("path_error_link_from").format(stage.name, from))
        }
        // The plan as it would stand, judged for loops before anything is written: the stages of
        // the send under ids of their own, which no stage bears
        val planIds = placed.withIndex().associate { (i, stage) -> stage to "$PLANNED_ID$i" }
        refuseLoop(path, path.stages + placed.map { stage ->
            Stage(
                id = planIds.getValue(stage), run = parent.run, kind = stage.kind,
                parent = stage.under?.let { planIds.getValue(keys.getValue(it)) } ?: parent.id,
                position = positions.getValue(stage), name = stage.name,
                links = stage.links.map { (from, type) -> Link(keys[from]?.let { planIds.getValue(it) } ?: from, type) }
            )
        }, readTypes)
        // Written in the order of the tree, a stage's parent before it; links once every id is known.
        // A write refused on the way (a field's value its type refuses) takes back the stages
        // already written, a plan refused writing nothing
        val ids = mutableMapOf<Planned, String>()
        try {
            for (stage in placed) {
                val parentOfIt = stage.under?.let { ids.getValue(keys.getValue(it)) } ?: parent.id
                val position = positions.getValue(stage)
                val result = coordinator.processUserAction("tool_data.create", mapOf(
                    "tool_instance_id" to path.toolId,
                    "name" to stage.name,
                    "data" to stage.fields,
                    "state" to PathStages.state(stage.kind, parentOfIt, position, emptyList(), emptyList(), icon = stage.icon)
                ))
                if (!result.isSuccess) throw Refused(result.error ?: "")
                ids[stage] = result.data?.get("id") as String
            }
        } catch (e: Refused) {
            // Content first, its parent last: the reverse of the order written
            for (id in placed.mapNotNull { ids[it] }.reversed()) coordinator.processUserAction("tool_data.delete", mapOf("id" to id))
            throw e
        }
        val linked = placed.filter { it.links.isNotEmpty() }
        for (stage in linked) {
            val links = stage.links.map { (from, type) -> Link(keys[from]?.let { ids.getValue(it) } ?: from, type) }
            setState(ids.getValue(stage), mapOf(PathStages.LINKS to links.map { mapOf("from" to it.from, "type" to it.type) }))
        }
        return OperationResult.success(mapOf(
            "ids" to placed.mapNotNull { stage -> stage.key?.let { it to ids.getValue(stage) } }.toMap(),
            "written" to placed.size
        ))
    }

    private suspend fun updateStage(path: PathRead, params: JSONObject): OperationResult {
        val stage = stageOf(path, params)
        refuseDone(path, stage)
        val kind = path.grammar.kind(stage.kind) ?: throw Refused(s.tool("path_problem_kind").format(stage.kind))
        val update = mutableMapOf<String, Any?>("id" to stage.id)
        if (params.has("name")) update["name"] = params.optString("name").takeIf { it.isNotBlank() } ?: throw Refused(s.tool("path_error_plan_name"))
        // Its own icon, or its kind's again: null and empty take it away
        val state = mutableMapOf<String, Any?>()
        if (params.has("icon")) state[PathStages.ICON] = params.optString("icon").takeIf { !params.isNull("icon") && it.isNotBlank() }?.trim()
        params.optJSONObject("fields")?.let { fields ->
            val given = JsonUtils.toMap(fields)
            refuseFields(kind, given.filterValues { it != null }, stage.name)
            update["data"] = given
        }
        params.optJSONArray("links")?.let { array ->
            val links = objects(array).map { Link(it.optString("from"), it.optString("type")) }
            links.firstOrNull { link -> path.grammar.linkTypes.none { it.key == link.type } }?.let { throw Refused(s.tool("path_error_link_type").format(it.type, path.grammar.linkTypes.joinToString(", ") { t -> t.key })) }
            links.firstOrNull { path.stage(it.from) == null }?.let { throw Refused(s.tool("path_error_link_from").format(stage.name, it.from)) }
            state[PathStages.LINKS] = links.map { mapOf("from" to it.from, "type" to it.type) }
        }
        if (state.isNotEmpty()) update["state"] = state
        // Those leaving it are kept where they arrive: written on the stages they reach, in the same step
        val reached = mutableMapOf<String, List<Link>>()
        params.optJSONArray("links_to")?.let { array ->
            val leaving = objects(array).map { it.optString("to") to it.optString("type") }
            leaving.firstOrNull { (_, type) -> path.grammar.linkTypes.none { it.key == type } }?.let { throw Refused(s.tool("path_error_link_type").format(it.second, path.grammar.linkTypes.joinToString(", ") { t -> t.key })) }
            leaving.firstOrNull { (to, _) -> path.stage(to)?.run != stage.run }?.let { throw Refused(s.tool("path_error_link_from").format(stage.name, it.first)) }
            for (other in path.stages.filter { it.run == stage.run && it.id != stage.id }) {
                val links = other.links.filter { it.from != stage.id } + leaving.filter { it.first == other.id }.map { Link(stage.id, it.second) }
                if (links != other.links) reached[other.id] = links
            }
        }
        // The plan as it would stand, judged for loops before anything is written
        @Suppress("UNCHECKED_CAST")
        val ownLinks = (state[PathStages.LINKS] as? List<Map<String, String>>)?.map { Link(it.getValue("from"), it.getValue("type")) }
        refuseLoop(path, path.stages.map { other ->
            when {
                other.id == stage.id && ownLinks != null -> other.copy(links = ownLinks)
                other.id in reached -> other.copy(links = reached.getValue(other.id))
                else -> other
            }
        }, PathOrder.linkTypesRead(path.grammar))
        for ((id, links) in reached) setState(id, mapOf(PathStages.LINKS to links.map { mapOf("from" to it.from, "type" to it.type) }))
        val result = coordinator.processUserAction("tool_data.update", update)
        if (!result.isSuccess) throw Refused(result.error ?: "")
        return OperationResult.success(mapOf("id" to stage.id))
    }

    private suspend fun moveStage(path: PathRead, params: JSONObject): OperationResult {
        val stage = stageOf(path, params)
        refuseDone(path, stage)
        // A run prepared is moved among those prepared, the order they open in
        if (stage.isRoot) {
            if (stage.status() != RunStatus.PREPARED) throw Refused(s.tool("path_error_move_root"))
            val prepared = path.prepared().filter { it.id != stage.id }.toMutableList()
            val at = params.optInt("position", prepared.size).coerceIn(0, prepared.size)
            prepared.add(at, stage)
            prepared.forEachIndexed { i, root -> if (root.position != i) setState(root.id, mapOf(PathStages.POSITION to i)) }
            return OperationResult.success(mapOf("id" to stage.id, "position" to at))
        }
        val parentId = params.optString("parent").takeIf { it.isNotEmpty() } ?: stage.parent!!
        val parent = path.stage(parentId) ?: throw Refused(s.tool("path_error_stage").format(parentId))
        if (parent.run != stage.run) throw Refused(s.tool("path_error_move_run"))
        // Not into itself, nor into what it holds
        var up: Stage? = parent
        while (up != null) {
            if (up.id == stage.id) throw Refused(s.tool("path_error_move_inside").format(stage.name))
            up = up.parent?.let { path.stage(it) }
        }
        if (stage.kind !in (path.grammar.kind(parent.kind)?.contains ?: emptyList())) {
            throw Refused(s.tool("path_error_contains").format(stage.name, path.grammar.kind(stage.kind)?.name ?: stage.kind, parent.kind))
        }
        // Its new siblings in order, itself put at its place: their positions written again
        val siblings = path.stages.filter { it.parent == parent.id && it.id != stage.id }.sortedBy { it.position }.toMutableList()
        val at = (if (params.has("position")) params.optInt("position") else siblings.size).coerceIn(0, siblings.size)
        siblings.add(at, stage)
        val positions = mutableMapOf<String, Int>()
        siblings.forEachIndexed { i, sibling -> if (sibling.position != i || sibling.id == stage.id) positions[sibling.id] = i }
        // The old siblings close the gap
        if (parent.id != stage.parent) {
            path.stages.filter { it.parent == stage.parent && it.id != stage.id }.sortedBy { it.position }.forEachIndexed { i, sibling ->
                if (sibling.position != i) positions[sibling.id] = i
            }
        }
        // The plan as it would stand, judged for loops before anything is written
        refuseLoop(path, path.stages.map { other ->
            val moved = if (other.id == stage.id) other.copy(parent = parent.id) else other
            positions[other.id]?.let { moved.copy(position = it) } ?: moved
        }, PathOrder.linkTypesRead(path.grammar))
        for ((id, position) in positions) setState(id, mapOf(PathStages.POSITION to position) + if (id == stage.id) mapOf(PathStages.PARENT to parent.id) else emptyMap())
        return OperationResult.success(mapOf("id" to stage.id, "parent" to parent.id, "position" to at))
    }

    private suspend fun deleteStage(path: PathRead, params: JSONObject): OperationResult {
        val stage = stageOf(path, params)
        // A run goes once it is lived no more; a stage, while its run is
        if (stage.isRoot) { if (stage.status() == RunStatus.RUNNING || stage.status() == RunStatus.AWAITING) throw Refused(s.tool("path_error_delete_open").format(stage.name)) }
        else refuseDone(path, stage)
        val gone = mutableSetOf<String>()
        fun collect(id: String) { gone += id; path.stages.filter { it.parent == id }.forEach { collect(it.id) } }
        collect(stage.id)
        // The links that arrived from what goes are removed from what stays
        for (other in path.stages.filter { it.id !in gone && it.links.any { l -> l.from in gone } }) {
            setState(other.id, mapOf(PathStages.LINKS to other.links.filter { it.from !in gone }.map { mapOf("from" to it.from, "type" to it.type) }))
        }
        // Content first, its parent last
        for (id in gone.reversed()) {
            val result = coordinator.processUserAction("tool_data.delete", mapOf("id" to id))
            if (!result.isSuccess) throw Refused(result.error ?: "")
        }
        return OperationResult.success(mapOf("deleted" to gone.size))
    }

    /** Refuses fields [kind] does not have; their values are held to their types by the entry's own check. */
    private fun refuseFields(kind: Kind, fields: Map<String, Any?>, name: String) {
        fields.keys.firstOrNull { key -> kind.fields.none { it.name == key } }?.let {
            throw Refused(s.tool("path_error_field").format(name, it, kind.name, kind.fields.joinToString(", ") { f -> f.name }.ifEmpty { "-" }))
        }
    }

    /**
     * Refuses [stages], the plan of [path] as an operation would leave it, when links of a type a
     * rule reads make stages wait for one another: judged before the operation writes anything,
     * so that a plan refused leaves the Path as it was.
     */
    private fun refuseLoop(path: PathRead, stages: List<Stage>, readTypes: Set<String>) {
        for ((id, run) in stages.groupBy { it.run }) {
            if (path.stage(id)?.let { path.isDone(it) } == true) continue
            val loop = PathOrder.of(run, readTypes) as? PathOrder.Result.Loop ?: continue
            throw Refused(s.tool("path_problem_loop").format(loop.stages.joinToString(", ") { it.name }))
        }
    }

    // -----------------------------------------------------------------------------------------
    // The journal
    // -----------------------------------------------------------------------------------------

    private suspend fun note(path: PathRead, params: JSONObject): OperationResult {
        val stage = stageOf(path, params)
        refuseDone(path, stage)
        refusePrepared(path, stage)
        val kind = path.grammar.kind(stage.kind) ?: throw Refused(s.tool("path_problem_kind").format(stage.kind))
        val key = params.optString("state")
        val state = kind.state(key)?.takeIf { it.manual }
            ?: throw Refused(s.tool("path_error_note_state").format(key, kind.name, kind.states.filter { it.manual }.joinToString(", ") { it.key }.ifEmpty { "-" }))
        val now = System.currentTimeMillis()
        refuseNote(path, stage, state, now)?.let { throw Refused(it) }
        val at = (params.opt("at") as? Number)?.toLong() ?: now
        val move = Move(at, state.key, params.optString("note").takeIf { it.isNotBlank() })
        setState(stage.id, mapOf(PathStages.MOVES to (stage.moves + move).sortedBy { it.at }.map { it.toJson().let { j -> JsonUtils.toMap(j) } }))
        return OperationResult.success(mapOf("id" to stage.id, "state" to state.key, "at" to at, "step_id" to app.treelune.core.history.currentStep().id))
    }

    /** Why [state] may not be noted on [stage] now (its `note_if`, judged on the Path as it is); null when it may. */
    suspend fun refuseNote(path: PathRead, stage: Stage, state: StateRule, now: Long): String? {
        val rule = state.noteIf ?: return null
        val outcome = path.replay(now)
        return when (val judged = path.rules().judge(rule, path.selfOf(stage, outcome), path.rowsOf(outcome), now)) {
            is PathRules.Judged.Answer -> if (judged.holds == true) null else s.tool("path_error_note_if").format(state.name, stage.name)
            is PathRules.Judged.Failed -> judged.message
        }
    }

    // -----------------------------------------------------------------------------------------
    // The runs
    // -----------------------------------------------------------------------------------------

    /** A run made, its plan empty or copied from another's: in preparation, last of those prepared. */
    private suspend fun prepare(path: PathRead, params: JSONObject): OperationResult {
        val from = params.optString("copy").takeIf { it.isNotEmpty() && !params.isNull("copy") }
            ?.let { path.stage(it)?.takeIf { s -> s.isRoot } ?: throw Refused(s.tool("path_error_run").format(it)) }
        from?.let { root -> PathFit.copyProblem(path, root) { s.tool(it) }?.let { throw Refused(s.tool("path_error_copy").format(root.name, it)) } }
        return OperationResult.success(mapOf("run" to make(path, params.optString("name").takeIf { it.isNotBlank() }, from)))
    }

    /** A run in preparation, named [name], else as [from], else as its kind; its plan [from]'s, empty without one. Its root's id. */
    private suspend fun make(path: PathRead, name: String?, from: Stage?): String {
        val rootKind = path.grammar.kind(path.grammar.rootKind) ?: throw Refused(s.tool("path_problem_kind").format(path.grammar.rootKind))
        val position = path.prepared().maxOfOrNull { it.position }?.plus(1) ?: 0
        val named = name ?: from?.name ?: rootKind.name
        return if (from != null) copyPlan(path, from, named, position)
        else create(path.toolId, named, emptyMap(), PathStages.state(rootKind.key, null, position, emptyList(), emptyList()))
    }

    private suspend fun start(path: PathRead, params: JSONObject): OperationResult = rhythm.withLock {
        val fresh = PathRead.of(context, path.toolId) ?: path
        fresh.running()?.let { throw Refused(s.tool("path_error_running").format(it.name)) }
        val run = params.optString("run").takeIf { it.isNotEmpty() }?.let { fresh.stage(it)?.takeIf { s -> s.isRoot } ?: throw Refused(s.tool("path_error_run").format(it)) }
            ?: fresh.prepared().firstOrNull() ?: throw Refused(s.tool("path_error_no_prepared"))
        if (run.status() != RunStatus.PREPARED) throw Refused(s.tool("path_error_not_prepared").format(run.name))
        launch(fresh, run.id, System.currentTimeMillis())
        OperationResult.success(mapOf("run" to run.id))
    }

    /**
     * The run prepared [root] opened at [at]. Its planned end is the rhythm's
     * (PathGrammar.plannedEnd): [at] plus its length, the next start of its schedule if it comes
     * first, none without either.
     */
    private suspend fun launch(path: PathRead, root: String, at: Long) = setState(root, buildMap {
        put(PathStages.MOVES, listOf(JsonUtils.toMap(Move(at, Move.START).toJson())))
        path.grammar.plannedEnd(at)?.let { put(PathStages.PLANNED_END, it) }
    })

    /**
     * The run that opens by itself at [at], made or taken as the Path says (NextPlan), opened; or
     * why there is none, in words.
     */
    private suspend fun openNext(path: PathRead, at: Long): String? {
        val run = when (path.grammar.nextPlan) {
            NextPlan.PREPARED -> path.prepared().firstOrNull { it.createdAt <= at }?.id ?: return s.tool("path_notice_no_prepared")
            NextPlan.EMPTY -> make(path, path.runs().firstOrNull()?.name, null)
            NextPlan.COPY -> {
                val latest = path.runs().firstOrNull()
                latest?.let { root -> PathFit.copyProblem(path, root) { s.tool(it) }?.let { return s.tool("path_notice_copy").format(root.name, it) } }
                make(path, null, latest)
            }
        }
        launch(path, run, at)
        return null
    }

    /** Says that no run opened when one was to, and why ([reason]); it opens the Path. */
    private suspend fun notifyNotOpened(path: PathRead, reason: String) = notify(path, s.tool("notification_not_opened").format(reason))

    private suspend fun notify(path: PathRead, content: String) {
        val sent = coordinator.processUserAction("notifications.send", mapOf(
            "title" to path.config.optString("name").ifEmpty { s.tool("display_name") },
            "content" to content,
            "priority" to "default",
            "icon_name" to path.config.optString("icon_name").ifEmpty { PathToolType.getDefaultIconName() },
            "tool_instance_id" to path.toolId
        ))
        if (!sent.isSuccess) app.treelune.core.utils.LogManager.service("Path ${path.toolId}: not notified: ${sent.error}", "ERROR")
    }

    /**
     * A new run whose plan is [from]'s: its stages copied with their plan fields, never the
     * fields to fill nor the moves; what designates a stage of [from] — a link, a Reference field
     * of the plan — designating its copy. In preparation, at [position] among those prepared.
     */
    private suspend fun copyPlan(path: PathRead, from: Stage, name: String, position: Int): String {
        val stages = PathOrder.planOrder(path.stages.filter { it.run == from.run })
        val ids = mutableMapOf<String, String>()
        fun translated(value: Any?): Any? = when (value) {
            is Map<*, *> -> if (value["kind"] == "ENTRY" && value["id"] in ids) value + ("id" to ids[value["id"]]) else value
            is List<*> -> value.map { translated(it) }
            else -> value
        }
        // Parents before content, as the plan's order goes; links and references once all are known
        for (stage in stages) {
            val kind = path.grammar.kind(stage.kind)
            val fields = stage.fields.filterKeys { key -> kind?.planFields?.any { it.name == key } == true }
            ids[stage.id] = create(path.toolId, if (stage.isRoot) name else stage.name, fields,
                PathStages.state(stage.kind, stage.parent?.let { ids.getValue(it) }, if (stage.isRoot) position else stage.position, emptyList(), emptyList(), icon = stage.icon))
        }
        for (stage in stages) {
            val kind = path.grammar.kind(stage.kind)
            val references = kind?.planFields?.filter { it.type == FieldType.REFERENCE }?.mapNotNull { f -> stage.fields[f.name]?.let { f.name to translated(it) } }.orEmpty()
            val links = stage.links.filter { it.from in ids }.map { mapOf("from" to ids.getValue(it.from), "type" to it.type) }
            if (references.isEmpty() && links.isEmpty()) continue
            val result = coordinator.processUserAction("tool_data.update", buildMap {
                put("id", ids.getValue(stage.id))
                if (references.isNotEmpty()) put("data", references.toMap())
                if (links.isNotEmpty()) put("state", mapOf(PathStages.LINKS to links))
            })
            if (!result.isSuccess) throw Refused(result.error ?: "")
        }
        return ids.getValue(from.id)
    }

    private suspend fun stop(path: PathRead, params: JSONObject): OperationResult {
        val run = params.optString("run").takeIf { it.isNotEmpty() }?.let { path.stage(it)?.takeIf { s -> s.isRoot } ?: throw Refused(s.tool("path_error_run").format(it)) }
            ?: path.running() ?: throw Refused(s.tool("path_error_no_run"))
        refuseDone(path, run)
        refusePrepared(path, run)
        close(path, run, System.currentTimeMillis())
        return OperationResult.success(mapOf("run" to run.id))
    }

    private suspend fun validate(path: PathRead, params: JSONObject): OperationResult {
        val run = path.stage(params.optString("run"))?.takeIf { it.isRoot } ?: throw Refused(s.tool("path_error_run").format(params.optString("run")))
        if (run.status() != RunStatus.AWAITING) throw Refused(s.tool("path_error_not_awaiting").format(run.name))
        val now = System.currentTimeMillis()
        close(path, run, now)
        chain(path, now)
        return OperationResult.success(mapOf("run" to run.id))
    }

    /** The run [root] heads closed at [now]: each stage's state frozen on it, the root's end written with the config it was judged with. */
    private suspend fun close(path: PathRead, root: Stage, now: Long) {
        val outcome = path.replay(now)
        for (stage in path.stages.filter { it.run == root.id }) {
            val frozen = mutableMapOf<String, Any?>(PathStages.FINAL_STATE to outcome.states[stage.id]?.state, PathStages.FROZEN to true)
            if (stage.isRoot) {
                frozen[PathStages.MOVES] = (stage.moves + Move(now, Move.END)).map { JsonUtils.toMap(it.toJson()) }
                frozen[PathStages.AWAITING] = null
                frozen[PathStages.GRAMMAR] = JsonUtils.toMap(PathGrammar.kept(path.config))
            }
            setState(stage.id, frozen)
        }
    }

    /**
     * The judge (docs/TOOLS.md, « Path », who writes a `record`): the records the replay at now finds,
     * written; then each open run that reached its end — its root in a state that closes it, or
     * its planned end passed — closed, or offered for validation when the Path asks for it.
     */
    private suspend fun judge(path: PathRead): OperationResult {
        val now = System.currentTimeMillis()
        var written = path
        var outcome = write(written, now)
        var records = outcome.records.size
        // A record may set off an effect, or make its own rule false: judged again on what was
        // written, so that a rule false for a moment is seen so, and may become true again
        var passes = 1
        while (outcome.records.isNotEmpty() && passes++ < MAX_PASSES) {
            written = PathRead.of(context, path.toolId) ?: return OperationResult.success(emptyMap())
            outcome = write(written, now)
            records += outcome.records.size
        }
        if (outcome.records.isNotEmpty()) written = PathRead.of(context, path.toolId) ?: return OperationResult.success(emptyMap())
        // Told before a run closes, while its stages still compute
        tell(written, now, outcome.takeIf { outcome.records.isEmpty() })
        val fresh = PathRead.of(context, path.toolId) ?: return OperationResult.success(emptyMap())
        val ending = fresh.runs().filter { !fresh.isDone(it) }.filter { root -> root.id in outcome.closes || (root.plannedEnd != null && root.plannedEnd <= now) }
        var closed = 0
        for (root in ending) {
            if (!path.grammar.confirm) { close(fresh, root, now); closed++ }
            else if (root.status() != RunStatus.AWAITING) {
                setState(root.id, mapOf(PathStages.AWAITING to now))
                if (path.grammar.notifyValidation) notifyAwaiting(path, root, outcome)
            }
        }
        // The rhythm: the next run chained once one closed, or opened at its schedule's start
        if (closed > 0) chain(fresh, now)
        if (path.grammar.opens == Opens.SCHEDULED) PathRead.of(context, path.toolId)?.let { scheduled(it, now) }
        // Then the stages of a run the rhythm opened
        if (closed > 0 || path.grammar.opens == Opens.SCHEDULED) PathRead.of(context, path.toolId)?.let { tell(it, now) }
        return OperationResult.success(mapOf("records" to records, "closed" to closed))
    }

    /** One pass of the judge on [path] at [now]: the records found written, with the rules that hold, noted where they changed. */
    private suspend fun write(path: PathRead, now: Long): PathReplay.Outcome {
        val outcome = path.replay(now, judge = true)
        val records = outcome.records.groupBy({ it.first }, { it.second })
        for ((id, held) in outcome.held) {
            val stage = path.stage(id) ?: continue
            val moves = records[id].orEmpty()
            if (moves.isEmpty() && held == stage.held) continue
            setState(id, buildMap {
                if (moves.isNotEmpty()) put(PathStages.MOVES, (stage.moves + moves).map { JsonUtils.toMap(it.toJson()) })
                put(PathStages.HELD, held.toList())
            })
        }
        return outcome
    }

    /** Says that the run [root] heads awaits its validation, with the state its root holds for now; it opens the Path. */
    private suspend fun notifyAwaiting(path: PathRead, root: Stage, outcome: PathReplay.Outcome) {
        val state = outcome.states[root.id]?.state?.let { path.grammar.kind(root.kind)?.state(it)?.name }
        notify(path, if (state == null) s.tool("notification_awaiting").format(root.name) else s.tool("notification_awaiting_state").format(root.name, state))
    }

    /** For a Path whose runs are chained, the next opened at [now] (openNext), unless one is running already; none opened is said. */
    private suspend fun chain(path: PathRead, now: Long) = rhythm.withLock {
        if (path.grammar.opens != Opens.CHAINED) return@withLock
        val fresh = PathRead.of(context, path.toolId) ?: return@withLock
        if (fresh.running() == null) openNext(fresh, now)?.let { notifyNotOpened(fresh, it) }
    }

    /**
     * For a Path whose runs open on a schedule, the run of the last start come since the latest
     * run opened (since the Path was made, for the first), the starts in between not caught up,
     * opened at that start (openNext): the run before, if still running, closes first. A start
     * that opens nothing is said once, noted on the latest run opened; before any run was, it
     * opens nothing and says nothing. Read again under the lock: two judges at once (a tick, a
     * change of the Path) would each open the same run.
     */
    private suspend fun scheduled(stale: PathRead, now: Long): Unit = rhythm.withLock {
        val path = PathRead.of(context, stale.toolId) ?: return@withLock
        val latest = path.runs().firstOrNull()
        val missed = latest?.let { path.entity(it.id)?.state }?.let { (JSONObject(it).opt(PathStages.MISSED) as? Number)?.toLong() }
        var cursor = listOfNotNull(latest?.let { path.startOf(it) }, missed).maxOrNull()
            ?: AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(path.toolId)?.created_at ?: return@withLock
        var due: Long? = null
        var steps = 0
        while (steps++ < MAX_STEPS) {
            val next = path.grammar.nextStart(cursor) ?: break
            if (next > now || next <= cursor) break
            due = next
            cursor = next
        }
        val start = due ?: return@withLock
        path.running()?.let { close(path, it, now) }
        val fresh = PathRead.of(context, path.toolId) ?: return@withLock
        val reason = openNext(fresh, start) ?: return@withLock
        if (latest == null) return@withLock
        setState(latest.id, mapOf(PathStages.MISSED to start))
        notifyNotOpened(fresh, reason)
    }

    /**
     * What the app tells when a stage enters a state (EventPoints): for each stage of an open run
     * whose state is not the one last told, its state's notification and event, if it has them;
     * the state told noted on the stage, out of the history. A stage seen for the first time
     * tells the state it is in. [replayed] is the replay of [path] at [now], when it is known.
     *
     * Two judges may pass at once (an operation's own and the background's, each from its own
     * dispatcher): the state is noted before it is told, by the one that finds the stage as it read
     * it (claim). The other, whose reading is then behind, reads the Path again and tells what is
     * left, so that an older state is never told after a newer one.
     */
    private suspend fun tell(path: PathRead, now: Long, replayed: PathReplay.Outcome? = null) {
        val tellers = path.grammar.kinds.filter { kind -> kind.states.any { it.notify || it.emitEvent != null } }.map { it.key }.toSet()
        if (tellers.isEmpty()) return
        val outcome = replayed ?: path.replay(now)
        val title = path.config.optString("name").ifEmpty { s.tool("display_name") }
        var behind = false
        for (stage in path.stages.filter { it.kind in tellers }) {
            val root = path.stage(stage.run) ?: continue
            if (path.isDone(root)) continue
            val state = outcome.states[stage.id]?.state ?: continue
            val told = toldIn(path.entity(stage.id)?.state)
            if (state == told) continue
            if (!claim(stage.id, told, state)) { behind = true; continue }
            val rule = path.grammar.kind(stage.kind)?.state(state)
            if (rule?.notify == true) {
                val sent = coordinator.processUserAction("notifications.send", mapOf(
                    "title" to title,
                    "content" to s.tool("notification_entered").format(stage.name, rule.name),
                    "priority" to "default",
                    "icon_name" to (stage.icon ?: path.grammar.kind(stage.kind)?.icon ?: path.config.optString("icon_name").ifEmpty { PathToolType.getDefaultIconName() }),
                    "tool_instance_id" to path.toolId
                ))
                if (!sent.isSuccess) app.treelune.core.utils.LogManager.service("Path ${path.toolId}: ${stage.name} not notified: ${sent.error}", "ERROR")
            }
            rule?.emitEvent?.let { app.treelune.core.events.EventPoints.emit(context, app.treelune.core.events.EventPoints.stored(it), stage.id) }
        }
        // Only another judge's note leaves this one behind: each turn, one of them went forward
        if (behind) PathRead.of(context, path.toolId)?.let { tell(it, System.currentTimeMillis()) }
    }

    /** The state last told of a stage whose stored state is [stored]; null when none was. */
    private fun toldIn(stored: String?): String? = stored?.let { JSONObject(it).optString(PathStages.TOLD).takeIf { told -> told.isNotEmpty() } }

    /**
     * Notes [state] as told on the stage [id], if it still says [told] as this judge read it: true
     * for the one judge that may tell it. False when another noted one meanwhile; a stage deleted
     * meanwhile has nothing to tell.
     */
    private suspend fun claim(id: String, told: String?, state: String): Boolean = telling.withLock {
        val stored = AppDatabase.getDatabase(context).toolDataDao().getById(id) ?: return@withLock false
        if (toldIn(stored.state) != told) return@withLock false
        setState(id, mapOf(PathStages.TOLD to state))
        true
    }

    private suspend fun state(path: PathRead): OperationResult {
        val outcome = path.replay(System.currentTimeMillis())
        return OperationResult.success(mapOf(
            "stages" to outcome.rows,
            "problems" to outcome.problems.map { problem -> listOfNotNull(problem.stage?.let { "stage" to it }, "message" to problem.message).toMap() }
        ))
    }

    // -----------------------------------------------------------------------------------------

    private fun stageOf(path: PathRead, params: JSONObject): Stage {
        val id = params.optString("stage").takeIf { it.isNotEmpty() } ?: throw Refused(s.shared("service_error_missing_required_params").format("stage"))
        return path.stage(id) ?: throw Refused(s.tool("path_error_stage").format(id))
    }

    /** The stages of a run done are inert data: no plan change nor move written by the Path's operations there. */
    private fun refuseDone(path: PathRead, stage: Stage) {
        val root = path.stage(stage.run) ?: return
        if (path.isDone(root)) throw Refused(s.tool("path_error_closed"))
    }

    /** A run prepared is not lived yet: nothing is noted there, and it is not stopped. */
    private fun refusePrepared(path: PathRead, stage: Stage) {
        val root = path.stage(stage.run) ?: return
        if (root.status() == RunStatus.PREPARED) throw Refused(s.tool("path_error_prepared").format(root.name))
    }

    private suspend fun create(toolId: String, name: String, fields: Map<String, Any?>, state: Map<String, Any?>): String {
        val result = coordinator.processUserAction("tool_data.create", mapOf("tool_instance_id" to toolId, "name" to name, "data" to fields, "state" to state))
        if (!result.isSuccess) throw Refused(result.error ?: "")
        return result.data?.get("id") as String
    }

    private suspend fun setState(id: String, state: Map<String, Any?>) {
        val result = coordinator.processUserAction("tool_data.update", mapOf("id" to id, "state" to state))
        if (!result.isSuccess) throw Refused(result.error ?: "")
    }

    private fun objects(array: JSONArray?): List<JSONObject> = (0 until (array?.length() ?: 0)).mapNotNull { array!!.optJSONObject(it) }

    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(tool = PathRows.TOOLTYPE, context = context)
        return s.tool("verbalize_$operation").takeIf { operation in OPERATIONS } ?: s.shared("action_verbalize_unknown")
    }

    companion object {
        /** Every operation, each verbalised by its own text. */
        /** The prefix of the ids a plan sent bears while it is judged, before its stages are written. */
        private const val PLANNED_ID = "planned:"

        val OPERATIONS = setOf("write_plan", "update_stage", "move_stage", "delete_stage", "note", "prepare", "start", "stop", "validate", "judge", "state")

        /** The operations that change the Path, after which the judge passes. */
        private val CHANGES = setOf("write_plan", "update_stage", "move_stage", "delete_stage", "note", "start")

        /** Held while the rhythm opens a run, read again under it, so that no two judges open the same one. */
        private val rhythm = kotlinx.coroutines.sync.Mutex()

        /** Held while a judge notes the state it is about to tell, never while it tells it: what an event starts may judge again. */
        private val telling = kotlinx.coroutines.sync.Mutex()

        /** Guards the walk through a schedule's starts. */
        private const val MAX_STEPS = 10_000

        /** The most times the judge passes again on what it wrote, the next judgement going on from there. */
        private const val MAX_PASSES = 5
    }
}
