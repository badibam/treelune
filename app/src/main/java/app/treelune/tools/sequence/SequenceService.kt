package app.treelune.tools.sequence

import android.content.Context
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.Source
import app.treelune.core.coordinator.currentOrigin
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.services.ExecutableService
import app.treelune.core.services.OperationResult
import app.treelune.core.strings.Strings
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject

/**
 * A session's operations (docs/TOOLS.md, « Session (Sequence) »).
 *
 * For the screen, the notification and the AI:
 * - complete: `id`, `timestamp`, `duration`, `entry` — a session done without following the
 *   screen, all its steps counted done: the planned one `id`, at the moment of the call unless
 *   `timestamp` is given, its planned time kept in `planned_at`; without `id`, one that was not planned, at `timestamp`, then required.
 *   What its variant asks at launch is given as for `start` (SequenceVariants): a timer's
 *   `duration`, its config's without one; a medium's `entry`, required, its length the
 *   session's without a `duration`
 * - correct: `id`, `timestamp`, `duration`, and `step_statuses` for a session that keeps its steps
 *   (SequenceSteps), `steps_done`, `steps_skipped`, `steps_not_done` for one that does not — a
 *   session over corrected, each value kept when not given; its counts add up to its steps, its
 *   state follows them; from the screen, `extra` also, its user fields
 * - ignore: `id` — a planned session left undone, which stays in the history
 * - ignore_all: every planned session of the tool
 *
 * For the screen and the notification only, refused to the AI and to an outside client: they
 * have a meaning only for whoever does the session.
 * - start: `tool_instance_id`, and what its variant asks at launch (SequenceVariants): a timer's
 *   `duration`, its config's without one; a medium's `entry`, the id of the entry played; and
 *   `background`, the background chosen when the config offers one (BackgroundChoice) — the
 *   session begins, on the planned entry waiting if there is one, a new one if not
 * - done, skip, back, restart, pause, resume, extend, stop: `id` — the gestures (SequenceGestures);
 *   the last step passed or the session stopped, it is written whole and waits « to finish »
 * - seek: `id`, `position` — the current step from that moment of its sound or video, in milliseconds
 * - finish: `id`, `extra` — « Finish the session »: its user fields written, its state done or
 *   stopped as its steps say
 * - abandon: `id` — a session over that waits for « Finish the session » is undone instead, as if
 *   it had never been started: planned again at its planned time, or deleted when it was not planned
 * - resume_interrupted: `id` — a session the app stopped mid-way goes on
 * - advance: `id` — the timers run out by now passed, which the running session asks itself
 *
 * Every gesture reads the run from the entry, applies itself and writes the run back: an
 * interrupted session is never lost. The session running hears of each one (SequenceLive).
 */
class SequenceService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(tool = "sequence", context = context)
    private val coordinator = Coordinator(context)

    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        if (operation in GESTURES || operation == START || operation == FINISH || operation == ABANDON) {
            val origin = currentOrigin()
            if (origin != Source.USER && origin != Source.SYSTEM) return OperationResult.error(s.tool("error_gesture_origin"))
        }
        return when (operation) {
            START -> start(params.optString("tool_instance_id"), answer(params), params.optJSONObject("background"))
            COMPLETE -> complete(params)
            CORRECT -> correct(params)
            FINISH -> finish(params)
            ABANDON -> abandon(params.optString("id"))
            IGNORE -> ignore(params.optString("id"))
            IGNORE_ALL -> ignoreAll(params.optString("tool_instance_id"))
            PLAN -> plan(params.optString("tool_instance_id"))
            in GESTURES -> gesture(operation, params.optString("id"), (params.opt("position") as? Number)?.toLong())
            else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
        }
    }

    /** A session planned now, beside the schedule (SequenceScheduler.plan): its id. */
    private suspend fun plan(toolInstanceId: String): OperationResult {
        if (toolInstanceId.isEmpty()) return OperationResult.error(s.shared("service_error_missing_tool_instance_id"))
        val tool = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to toolInstanceId))
        @Suppress("UNCHECKED_CAST")
        val config = ((tool.data?.get("tool_instance") as? Map<*, *>)?.get("config") as? Map<String, Any?>)?.let { app.treelune.core.utils.JsonUtils.toJSONObject(it) }
            ?: return OperationResult.error(tool.error ?: s.shared("service_error_tool_instance_not_found"))
        val id = SequenceScheduler.plan(context, toolInstanceId, config) ?: return OperationResult.error(s.tool("error_plan"))
        return OperationResult.success(mapOf("id" to id))
    }

    /** What [params] answer to the launch's question, read as the config's variant asks it. */
    private fun answer(params: JSONObject): SequenceVariants.Answer = when {
        params.has("entry") -> SequenceVariants.Answer.Entry(params.optString("entry").takeIf { it.isNotEmpty() })
        params.has(SequenceToolType.PROGRAM) -> SequenceVariants.Answer.Program(params.optString(SequenceToolType.PROGRAM).takeIf { it.isNotEmpty() })
        params.has(SequenceToolType.DURATION) -> SequenceVariants.Answer.Length((params.opt(SequenceToolType.DURATION) as? Number)?.toLong())
        else -> SequenceVariants.Answer.None
    }

    /** The program a session plays, as its entry keeps it; nothing for the other variants. */
    private fun programOf(answer: SequenceVariants.Answer): Map<String, Any> =
        (answer as? SequenceVariants.Answer.Program)?.id?.let { mapOf(SequenceToolType.PROGRAM to it) }.orEmpty()

    private suspend fun start(toolInstanceId: String, answer: SequenceVariants.Answer, chosen: JSONObject?): OperationResult {
        if (toolInstanceId.isEmpty()) return OperationResult.error(s.shared("service_error_missing_tool_instance_id"))
        unfinished()?.let { (tool, name, status) ->
            val here = tool == toolInstanceId
            return OperationResult.error(when (status) {
                SequenceToolType.Status.TO_FINISH -> if (here) s.tool("error_to_finish") else s.tool("error_to_finish_elsewhere").format(name)
                else -> if (here) s.tool("error_already_running") else s.tool("error_running_elsewhere").format(name)
            })
        }
        val config = configOf(toolInstanceId)
        val now = System.currentTimeMillis()
        // Each step's files read now, the fields it follows included, and kept with the run
        val steps = when (val made = SequenceVariants.steps(context, config, answer, now, s)) {
            is SequenceVariants.Made.Refused -> return OperationResult.error(made.error)
            is SequenceVariants.Made.Steps -> made.steps
        }
        val run = SequenceRun.start(steps, now)
        // Its background, which the entry takes as its own links; none where the config offers none
        val background = chosen?.takeIf { SequenceVariants.offersBackground(config) }?.let { BackgroundChoice.of(it) }?.toData().orEmpty() +
            programOf(answer)
        val state = mapOf(
            SequenceToolType.STATUS to SequenceToolType.Status.RUNNING,
            SequenceToolType.STARTED_AT to now,
            SequenceToolType.RUN to run.toJson().toString()
        )
        // The planned session waiting, the latest, is the one done: dated at its start, its planned
        // time kept apart (PlannedTime); without one, a new entry
        val planned = entriesOf(toolInstanceId, SequenceToolType.Status.PLANNED).maxByOrNull { it.timestamp ?: 0L }
        val result = if (planned != null) {
            coordinator.processUserAction("tool_data.update", mapOf("id" to planned.id, "timestamp" to now, "data" to background,
                "state" to state + (app.treelune.core.tools.PlannedTime.KEY to planned.timestamp)))
        } else {
            coordinator.processUserAction("tool_data.create", mapOf(
                "tool_instance_id" to toolInstanceId,
                "timestamp" to now,
                "data" to background,
                "state" to state
            ))
        }
        if (!result.isSuccess) return OperationResult.error(result.error ?: "")
        val id = planned?.id ?: (result.data?.get("id") as String)
        SequenceLive.started(context, id)
        return OperationResult.success(mapOf("id" to id, "status" to SequenceToolType.Status.RUNNING))
    }

    private suspend fun gesture(operation: String, id: String, position: Long?): OperationResult {
        if (id.isEmpty()) return OperationResult.error(s.shared("service_error_missing_id"))
        val entry = entryOf(id) ?: return OperationResult.error(s.shared("service_error_entry_not_found").format(id))
        val run = runOf(entry) ?: return OperationResult.error(s.tool("error_not_running"))
        val now = System.currentTimeMillis()
        val step: Step = when (operation) {
            DONE -> SequenceGestures.done(run, now)
            SKIP -> SequenceGestures.skip(run, now)
            STOP -> SequenceGestures.stop(run, now)
            ADVANCE -> SequenceGestures.catchUp(run, now)
            BACK -> Step.Running(SequenceGestures.back(run) ?: return OperationResult.error(s.tool("error_back_first")))
            RESTART -> Step.Running(SequenceGestures.restart(run, now))
            PAUSE -> Step.Running(SequenceGestures.pause(run, now))
            RESUME -> Step.Running(SequenceGestures.resume(run, now))
            EXTEND -> Step.Running(SequenceGestures.extend(run, now) ?: return OperationResult.error(s.tool(if (run.current.byMedium) "error_extend_medium" else "error_extend_manual")))
            SEEK -> Step.Running(SequenceGestures.seek(run, position ?: return OperationResult.error(s.tool("error_seek_position")), now) ?: return OperationResult.error(s.tool("error_seek")))
            RESUME_INTERRUPTED -> Step.Running(SequenceGestures.resumeInterrupted(run, entry.updatedAt, now))
            else -> return OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
        }
        // The clock moved nothing: no write, nothing to tell
        if (step is Step.Running && step.run == run) return OperationResult.success(mapOf("id" to id, "status" to SequenceToolType.Status.RUNNING))
        val written = write(id, step)
        if (!written.success) return written
        SequenceLive.changed(context, id, operation, step)
        return written
    }

    /**
     * The run written back; a session over keeps what is left of it, loses its run, and waits for
     * « Finish the session » (finish), which sets it done or stopped.
     */
    private suspend fun write(id: String, step: Step): OperationResult {
        val params = when (step) {
            is Step.Running -> mapOf("id" to id, "state" to mapOf(SequenceToolType.RUN to step.run.toJson().toString()))
            is Step.Finished -> {
                mapOf(
                    "id" to id,
                    "data" to mapOf(
                        SequenceToolType.DURATION to step.duration,
                        SequenceToolType.PAUSED to step.pauses,
                        SequenceToolType.STEPS_DONE to step.run.count(Outcome.DONE),
                        SequenceToolType.STEPS_SKIPPED to step.run.count(Outcome.SKIPPED),
                        SequenceToolType.STEPS_NOT_DONE to step.notDone,
                        // Its steps as they ran, which a later change of the tool's steps leaves
                        SequenceToolType.KEPT_STEPS to SequenceSteps.toJson(SequenceSteps.of(step))
                    ),
                    "state" to mapOf(
                        SequenceToolType.STATUS to SequenceToolType.Status.TO_FINISH,
                        SequenceToolType.ENDED_AT to step.endedAt,
                        SequenceToolType.RUN to JSONObject.NULL
                    )
                )
            }
        }
        val result = coordinator.processUserAction("tool_data.update", params)
        if (!result.isSuccess) return OperationResult.error(result.error ?: "")
        val status = if (step is Step.Finished) SequenceToolType.Status.TO_FINISH else SequenceToolType.Status.RUNNING
        return OperationResult.success(mapOf("id" to id, "status" to status))
    }

    /**
     * « Finish the session »: a session over that waits for it is set done or stopped as its
     * steps say, its user fields ([params] `extra`) written with it, and the notification that
     * called for it goes.
     */
    private suspend fun finish(params: JSONObject): OperationResult {
        val id = params.optString("id")
        if (id.isEmpty()) return OperationResult.error(s.shared("service_error_missing_id"))
        val entry = entryOf(id) ?: return OperationResult.error(s.shared("service_error_entry_not_found").format(id))
        if (statusOf(entry) != SequenceToolType.Status.TO_FINISH) return OperationResult.error(s.tool("error_not_to_finish"))
        val data = JSONObject(entry.data)
        fun count(key: String) = if (data.has(key)) data.getInt(key) else throw IllegalStateException("session $id without $key")
        val status = StepCounts(count(SequenceToolType.STEPS_DONE), count(SequenceToolType.STEPS_SKIPPED), count(SequenceToolType.STEPS_NOT_DONE)).status
        val result = coordinator.processUserAction("tool_data.update", buildMap {
            put("id", id); put("state", mapOf(SequenceToolType.STATUS to status))
            params.optJSONObject("extra")?.let { put("extra", JsonUtils.toValue(it)) }
        })
        if (!result.isSuccess) return OperationResult.error(result.error ?: "")
        SequenceRunService.clearEnded(context)
        return OperationResult.success(mapOf("id" to id, "status" to status))
    }

    /**
     * A session over and not finished, taken back: what its start and its course wrote goes. A
     * planned one waits again at its planned time (PlannedTime), any other is deleted; the
     * notification that called for it goes.
     */
    private suspend fun abandon(id: String): OperationResult {
        if (id.isEmpty()) return OperationResult.error(s.shared("service_error_missing_id"))
        val entry = entryOf(id) ?: return OperationResult.error(s.shared("service_error_entry_not_found").format(id))
        if (statusOf(entry) != SequenceToolType.Status.TO_FINISH) return OperationResult.error(s.tool("error_not_to_finish"))
        val plannedAt = (JSONObject(entry.state!!).opt(app.treelune.core.tools.PlannedTime.KEY) as? Number)?.toLong()
        val result = if (plannedAt == null) coordinator.processUserAction("tool_data.delete", mapOf("id" to id))
        else coordinator.processUserAction("tool_data.update", mapOf(
            "id" to id,
            "timestamp" to plannedAt,
            // A planned session holds no data: all there is comes from the one abandoned
            "data" to JSONObject(entry.data).keys().asSequence().associateWith { JSONObject.NULL },
            "state" to mapOf(
                SequenceToolType.STATUS to SequenceToolType.Status.PLANNED,
                SequenceToolType.STARTED_AT to JSONObject.NULL,
                SequenceToolType.ENDED_AT to JSONObject.NULL,
                app.treelune.core.tools.PlannedTime.KEY to JSONObject.NULL
            )
        ))
        if (!result.isSuccess) return OperationResult.error(result.error ?: "")
        SequenceRunService.clearEnded(context)
        return OperationResult.success(buildMap { put("id", id); if (plannedAt != null) put("status", SequenceToolType.Status.PLANNED) })
    }

    /**
     * A session done without following the screen, all its steps counted done: a planned one
     * ([id]), now unless a time is given, its planned time kept in its state (PlannedTime), or one that was not planned, at the
     * time given, which it cannot do without.
     */
    private suspend fun complete(params: JSONObject): OperationResult {
        val toolInstanceId = params.optString("tool_instance_id")
        if (toolInstanceId.isEmpty()) return OperationResult.error(s.shared("service_error_missing_tool_instance_id"))
        val timestamp = (params.opt("timestamp") as? Number)?.toLong()
        val plannedId = params.optString("id").takeIf { it.isNotEmpty() }
        if (plannedId == null && timestamp == null) return OperationResult.error(s.tool("error_complete_without_time"))
        val config = configOf(toolInstanceId)
        // A timer's duration is both what was asked and what was done
        val answer = when (SequenceVariants.of(config)) {
            SequenceVariants.MEDIA -> SequenceVariants.Answer.Entry(params.optString("entry").takeIf { it.isNotEmpty() })
            SequenceVariants.PROGRAMS -> SequenceVariants.Answer.Program(params.optString(SequenceToolType.PROGRAM).takeIf { it.isNotEmpty() })
            else -> answer(params)
        }
        val steps = when (val made = SequenceVariants.steps(context, config, answer, System.currentTimeMillis(), s)) {
            is SequenceVariants.Made.Refused -> return OperationResult.error(made.error)
            is SequenceVariants.Made.Steps -> made.steps
        }
        val data = mutableMapOf<String, Any>(
            SequenceToolType.STEPS_DONE to steps.size,
            SequenceToolType.STEPS_SKIPPED to 0,
            SequenceToolType.STEPS_NOT_DONE to 0,
            SequenceToolType.KEPT_STEPS to SequenceSteps.toJson(SequenceSteps.allDone(steps))
        ).apply { putAll(programOf(answer)) }
        // Without a duration given, a session of one timed step lasted it, a timer's; one of media, all of theirs
        val lasted = when (SequenceVariants.of(config)) {
            SequenceVariants.STEPS -> null
            SequenceVariants.MEDIA -> steps.sumOf { it.duration ?: 0L }
            else -> steps.singleOrNull()?.takeIf { it.end.timed }?.duration
        }
        ((params.opt(SequenceToolType.DURATION) as? Number)?.toLong() ?: lasted)
            ?.let { data[SequenceToolType.DURATION] = it }
        val state = mapOf(SequenceToolType.STATUS to SequenceToolType.Status.DONE)
        val result = if (plannedId != null) {
            val planned = entryOf(plannedId) ?: return OperationResult.error(s.shared("service_error_entry_not_found").format(plannedId))
            if (planned.toolInstanceId != toolInstanceId || statusOf(planned) != SequenceToolType.Status.PLANNED) return OperationResult.error(s.tool("error_not_planned"))
            // Done now unless a time is given, its planned time kept apart (PlannedTime)
            coordinator.processUserAction("tool_data.update", mapOf(
                "id" to plannedId, "data" to data, "timestamp" to (timestamp ?: System.currentTimeMillis()),
                "state" to state + (app.treelune.core.tools.PlannedTime.KEY to planned.timestamp)
            ))
        } else {
            coordinator.processUserAction("tool_data.create", mapOf("tool_instance_id" to toolInstanceId, "timestamp" to timestamp, "data" to data, "state" to state))
        }
        if (!result.isSuccess) return OperationResult.error(result.error ?: "")
        return OperationResult.success(mapOf("id" to (plannedId ?: result.data?.get("id") as String), "status" to SequenceToolType.Status.DONE))
    }

    /**
     * A session over corrected after the fact: its time, its length, its counts of steps
     * (SequenceCorrection), each kept when not given; its state follows the counts.
     */
    private suspend fun correct(params: JSONObject): OperationResult {
        val id = params.optString("id")
        if (id.isEmpty()) return OperationResult.error(s.shared("service_error_missing_id"))
        val entry = entryOf(id) ?: return OperationResult.error(s.shared("service_error_entry_not_found").format(id))
        if (statusOf(entry) !in setOf(SequenceToolType.Status.DONE, SequenceToolType.Status.STOPPED)) return OperationResult.error(s.tool("error_not_over"))
        val stored = JSONObject(entry.data)
        fun given(key: String) = (params.opt(key) as? Number)?.toInt()
        val countsGiven = listOf(SequenceToolType.STEPS_DONE, SequenceToolType.STEPS_SKIPPED, SequenceToolType.STEPS_NOT_DONE).any { params.has(it) }
        val statuses = params.optJSONArray(SequenceToolType.STEP_STATUSES)?.let { a -> (0 until a.length()).map { a.getString(it) } }
        // A session that keeps its steps: corrected step by step, its counts following
        val kept = SequenceSteps.read(stored.optString(SequenceToolType.KEPT_STEPS).takeIf { it.isNotEmpty() })
        if (kept != null) {
            if (countsGiven) return OperationResult.error(s.tool("error_counts_kept_steps"))
            val steps = statuses?.let { SequenceSteps.corrected(kept, it) ?: return OperationResult.error(s.tool("error_step_statuses").format(kept.size)) } ?: kept
            val counts = SequenceSteps.counts(steps)
            val data = mutableMapOf<String, Any>(
                SequenceToolType.STEPS_DONE to counts.done,
                SequenceToolType.STEPS_SKIPPED to counts.skipped,
                SequenceToolType.STEPS_NOT_DONE to counts.notDone,
                SequenceToolType.KEPT_STEPS to SequenceSteps.toJson(steps)
            )
            (params.opt(SequenceToolType.DURATION) as? Number)?.let { data[SequenceToolType.DURATION] = it.toLong() }
            val result = coordinator.processUserAction("tool_data.update", buildMap {
                put("id", id); put("data", data); put("state", mapOf(SequenceToolType.STATUS to counts.status))
                (params.opt("timestamp") as? Number)?.let { put("timestamp", it.toLong()) }
                params.optJSONObject("extra")?.let { put("extra", JsonUtils.toValue(it)) }
            })
            return if (result.isSuccess) OperationResult.success(mapOf("id" to id, "status" to counts.status)) else OperationResult.error(result.error ?: "")
        }
        if (statuses != null) return OperationResult.error(s.tool("error_no_kept_steps"))
        fun count(key: String) = if (stored.has(key)) stored.getInt(key) else throw IllegalStateException("session $id without $key")
        val current = StepCounts(count(SequenceToolType.STEPS_DONE), count(SequenceToolType.STEPS_SKIPPED), count(SequenceToolType.STEPS_NOT_DONE))
        val counts = when (val corrected = SequenceCorrection.apply(current,
            given(SequenceToolType.STEPS_DONE), given(SequenceToolType.STEPS_SKIPPED), given(SequenceToolType.STEPS_NOT_DONE))) {
            is SequenceCorrection.Result.Corrected -> corrected.counts
            is SequenceCorrection.Result.WrongTotal -> return OperationResult.error(s.tool("error_counts_total").format(corrected.total, corrected.given))
            SequenceCorrection.Result.Negative -> return OperationResult.error(s.tool("error_counts_negative"))
        }
        val data = mutableMapOf<String, Any>(
            SequenceToolType.STEPS_DONE to counts.done,
            SequenceToolType.STEPS_SKIPPED to counts.skipped,
            SequenceToolType.STEPS_NOT_DONE to counts.notDone
        )
        (params.opt(SequenceToolType.DURATION) as? Number)?.let { data[SequenceToolType.DURATION] = it.toLong() }
        val result = coordinator.processUserAction("tool_data.update", buildMap {
            put("id", id); put("data", data); put("state", mapOf(SequenceToolType.STATUS to counts.status))
            (params.opt("timestamp") as? Number)?.let { put("timestamp", it.toLong()) }
            params.optJSONObject("extra")?.let { put("extra", JsonUtils.toValue(it)) }
        })
        return if (result.isSuccess) OperationResult.success(mapOf("id" to id, "status" to counts.status)) else OperationResult.error(result.error ?: "")
    }

    private suspend fun ignore(id: String): OperationResult {
        if (id.isEmpty()) return OperationResult.error(s.shared("service_error_missing_id"))
        val entry = entryOf(id) ?: return OperationResult.error(s.shared("service_error_entry_not_found").format(id))
        if (statusOf(entry) != SequenceToolType.Status.PLANNED) return OperationResult.error(s.tool("error_not_planned"))
        val result = coordinator.processUserAction("tool_data.update", mapOf("id" to id, "state" to mapOf(SequenceToolType.STATUS to SequenceToolType.Status.IGNORED)))
        return if (result.isSuccess) OperationResult.success(mapOf("id" to id, "status" to SequenceToolType.Status.IGNORED)) else OperationResult.error(result.error ?: "")
    }

    private suspend fun ignoreAll(toolInstanceId: String): OperationResult {
        if (toolInstanceId.isEmpty()) return OperationResult.error(s.shared("service_error_missing_tool_instance_id"))
        val planned = entriesOf(toolInstanceId, SequenceToolType.Status.PLANNED)
        for (entry in planned) {
            val done = ignore(entry.id)
            if (!done.success) return done
        }
        return OperationResult.success(mapOf("ignored" to planned.size))
    }

    /**
     * The session running in the app, or over and not finished yet: its tool, the tool's name and
     * its state; null when there is none.
     */
    private suspend fun unfinished(): Triple<String, String, String>? {
        val tools = coordinator.processUserAction("tools.list_all", emptyMap())
        if (!tools.isSuccess) throw IllegalStateException(tools.error ?: "tools.list_all")
        val sessions = (tools.data?.get("tool_instances") as? List<*> ?: emptyList<Any>()).filterIsInstance<Map<*, *>>()
            .filter { it["tooltype"] == "sequence" }
        for (tool in sessions) {
            val id = tool["id"] as String
            for (status in listOf(SequenceToolType.Status.RUNNING, SequenceToolType.Status.TO_FINISH)) {
                if (entriesOf(id, status).isNotEmpty()) return Triple(id, tool["name"] as? String ?: "", status)
            }
        }
        return null
    }

    private suspend fun configOf(toolInstanceId: String): JSONObject {
        val tool = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to toolInstanceId))
        @Suppress("UNCHECKED_CAST")
        return ((tool.data?.get("tool_instance") as? Map<*, *>)?.get("config") as? Map<String, Any?>)?.let { JsonUtils.toJSONObject(it) }
            ?: throw IllegalStateException(tool.error ?: s.shared("service_error_tool_instance_not_found"))
    }

    private suspend fun entriesOf(toolInstanceId: String, status: String): List<ToolDataEntity> {
        val result = coordinator.processUserAction("tool_data.get", mapOf(
            "tool_instance_id" to toolInstanceId,
            "fields" to listOf("id"),
            "filters" to listOf(app.treelune.core.conditions.Conditions.onField("state.${SequenceToolType.STATUS}", "in", listOf(status)))
        ))
        if (!result.isSuccess) throw IllegalStateException(result.error ?: "tool_data.get")
        return (result.data?.get("entries") as? List<*> ?: emptyList<Any>()).filterIsInstance<Map<*, *>>()
            .mapNotNull { entryOf(it["id"] as String) }
    }

    private suspend fun entryOf(id: String): ToolDataEntity? = AppDatabase.getDatabase(context).toolDataDao().getById(id)

    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(tool = "sequence", context = context)
        // Each operation its sentence, the gestures too: each one is a step of the history of writes
        return when (operation) {
            START -> s.tool("verbalize_start")
            COMPLETE -> s.tool("verbalize_complete")
            CORRECT -> s.tool("verbalize_correct")
            FINISH -> s.tool("verbalize_finish")
            ABANDON -> s.tool("verbalize_abandon")
            IGNORE -> s.tool("verbalize_ignore")
            IGNORE_ALL -> s.tool("verbalize_ignore_all")
            PLAN -> s.tool("verbalize_plan")
            DONE -> s.tool("verbalize_done")
            SKIP -> s.tool("verbalize_skip")
            BACK -> s.tool("verbalize_back")
            RESTART -> s.tool("verbalize_restart")
            PAUSE -> s.tool("verbalize_pause")
            RESUME -> s.tool("verbalize_resume")
            EXTEND -> s.tool("verbalize_extend")
            SEEK -> s.tool("verbalize_seek")
            STOP -> s.tool("verbalize_stop")
            ADVANCE -> s.tool("verbalize_advance")
            RESUME_INTERRUPTED -> s.tool("verbalize_resume_interrupted")
            else -> s.shared("action_verbalize_unknown")
        }
    }

    companion object {
        const val START = "start"
        const val COMPLETE = "complete"
        const val CORRECT = "correct"
        const val FINISH = "finish"
        const val ABANDON = "abandon"
        const val IGNORE = "ignore"
        const val IGNORE_ALL = "ignore_all"
        const val PLAN = "plan"
        const val DONE = "done"
        const val SKIP = "skip"
        const val BACK = "back"
        const val RESTART = "restart"
        const val PAUSE = "pause"
        const val RESUME = "resume"
        const val EXTEND = "extend"
        const val SEEK = "seek"
        const val STOP = "stop"
        const val ADVANCE = "advance"
        const val RESUME_INTERRUPTED = "resume_interrupted"

        val GESTURES = setOf(DONE, SKIP, BACK, RESTART, PAUSE, RESUME, EXTEND, SEEK, STOP, ADVANCE, RESUME_INTERRUPTED)

        fun statusOf(entry: ToolDataEntity): String? = entry.state?.let { JSONObject(it).optString(SequenceToolType.STATUS) }

        /** The run an entry keeps while its session runs, null otherwise. */
        fun runOf(entry: ToolDataEntity): SequenceRun? {
            val state = entry.state?.let { JSONObject(it) } ?: return null
            if (state.optString(SequenceToolType.STATUS) != SequenceToolType.Status.RUNNING) return null
            val run = state.optString(SequenceToolType.RUN).takeIf { it.isNotEmpty() } ?: return null
            return SequenceRun.fromJson(JSONObject(run))
        }
    }
}
