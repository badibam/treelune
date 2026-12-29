package app.treelune.tools.questionnaire

import android.content.Context
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.services.ExecutableService
import app.treelune.core.services.OperationResult
import app.treelune.core.strings.Strings
import org.json.JSONObject

/**
 * A questionnaire's operations, for the screen and the AI alike:
 * - complete: `id` — the entry is filled, when it was filled kept; one the app planned is dated
 *   at that moment, its planned time kept in `planned_at` (PlannedTime); its answers
 *   are written as any field before (tool_data.update), gaps allowed
 * - ignore: `id` — a gap chosen, which stays in the history
 * - ignore_all: every entry still to fill, back from an absence
 * - next: `id` (an entry being filled) or, for a passing on demand, `answers` and `planned_at`
 *   (the screen's alone), and `after`, the question where the passing stands (none: from the
 *   start, the first question asked without an answer) — the next question to ask (`next`, absent
 *   once over, `done`), each condition judged on arriving at its question (QuestionnaireJudge);
 *   the answers of the questions skipped on the way erased from the entry, in one write, named
 *   under `erased` (on demand, for the screen to drop them)
 */
class QuestionnaireService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(tool = "questionnaire", context = context)
    private val coordinator = Coordinator(context)

    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        return when (operation) {
            "complete" -> setStatus(params.optString("id"), QuestionnaireToolType.Status.FILLED)
            "ignore" -> setStatus(params.optString("id"), QuestionnaireToolType.Status.IGNORED)
            "ignore_all" -> ignoreAll(params.optString("tool_instance_id"))
            "invite" -> invite(params.optString("tool_instance_id"))
            "next" -> next(params)
            else -> OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
        }
    }

    private suspend fun setStatus(id: String, status: String): OperationResult {
        if (id.isEmpty()) return OperationResult.error(s.shared("service_error_missing_id"))
        val now = System.currentTimeMillis()
        val state = mutableMapOf<String, Any>(QuestionnaireToolType.STATUS to status)
        val update = mutableMapOf<String, Any>("id" to id, "state" to state)
        if (status == QuestionnaireToolType.Status.FILLED) {
            state[QuestionnaireToolType.FILLED_AT] = now
            // An invitation filled is dated when it was filled, its planned time kept apart
            val entry = AppDatabase.getDatabase(context).toolDataDao().getById(id)
                ?: return OperationResult.error(s.shared("service_error_entry_not_found").format(id))
            val waiting = entry.state?.let { JSONObject(it).optString(QuestionnaireToolType.STATUS) } == QuestionnaireToolType.Status.TO_FILL
            if (waiting) entry.timestamp?.let { planned ->
                state[app.treelune.core.tools.PlannedTime.KEY] = planned
                update["timestamp"] = now
            }
        }
        val result = coordinator.processUserAction("tool_data.update", update)
        return if (result.isSuccess) OperationResult.success(mapOf("id" to id, "status" to status)) else OperationResult.error(result.error ?: "")
    }

    /**
     * The next question of a passing (QuestionnaireJudge). With an entry's `id` alone, judged on
     * the entry as stored, the answers of the questions skipped on the way erased from it. With
     * `answers`, those the screen holds, judged on them and nothing written: `erased` names what
     * the screen drops, and writes itself when the passing is planned (`id` given too, the entry
     * left out of the readings and giving the moment it is about). Once over, `missing` names the
     * mandatory questions asked and left without an answer: `complete` refuses until they have one.
     */
    private suspend fun next(params: JSONObject): OperationResult {
        val toolInstanceId = params.optString("tool_instance_id").ifEmpty { return OperationResult.error(s.shared("service_error_missing_tool_instance_id")) }
        val tool = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to toolInstanceId))
        @Suppress("UNCHECKED_CAST")
        val config = ((tool.data?.get("tool_instance") as? Map<*, *>)?.get("config") as? Map<String, Any?>)?.let { app.treelune.core.utils.JsonUtils.toJSONObject(it) }
            ?: return OperationResult.error(tool.error ?: s.shared("service_error_tool_instance_not_found"))
        val now = System.currentTimeMillis()
        val after = params.optString("after").takeIf { it.isNotEmpty() && !params.isNull("after") }
        val id = params.optString("id").takeIf { it.isNotEmpty() }
        val held = params.optJSONObject("answers")?.let { app.treelune.core.utils.JsonUtils.toMap(it) }
        val judged = if (id != null) {
            val entry = AppDatabase.getDatabase(context).toolDataDao().getById(id)?.takeIf { it.toolInstanceId == toolInstanceId }
                ?: return OperationResult.error(s.shared("service_error_entry_not_found").format(id))
            val answers = held ?: app.treelune.core.utils.JsonUtils.toMap(entry.extra?.takeIf { it.isNotBlank() })
            // The moment it is about: its planned time once filled, its date while it waits
            val plannedAt = entry.state?.let { JSONObject(it).opt(app.treelune.core.tools.PlannedTime.KEY) as? Number }?.toLong() ?: entry.timestamp
            // Read by its fields, never by a reading: left out of the reads its conditions make
            app.treelune.core.reading.ExcludedEntry.around(id) { judge(config, answers, plannedAt, after, now) } to answers
        } else {
            val answers = held.orEmpty()
            val plannedAt = (params.opt(app.treelune.core.tools.PlannedTime.KEY) as? Number)?.toLong() ?: now
            judge(config, answers, plannedAt, after, now) to answers
        }
        val (both, answers) = judged
        val (result, lacking) = both
        if (lacking is QuestionnaireJudge.Judged.Broken) return OperationResult.error(lacking.error)
        return when (result) {
            is QuestionnaireJudge.Judged.Broken -> OperationResult.error(result.error)
            is QuestionnaireJudge.Judged.Missing -> error("next gives a question or none")
            is QuestionnaireJudge.Judged.Next -> {
                val erased = result.skipped.filter { answers[it] != null }
                if (id != null && held == null && erased.isNotEmpty()) {
                    val written = coordinator.processUserAction("tool_data.update", mapOf("id" to id, "extra" to erased.associateWith { JSONObject.NULL }))
                    if (!written.isSuccess) return OperationResult.error(written.error ?: "")
                }
                OperationResult.success(buildMap {
                    result.question?.let { put("next", it) }
                    put("done", result.question == null)
                    put("erased", erased)
                    (lacking as? QuestionnaireJudge.Judged.Missing)?.let { put("missing", it.questions.map { question -> question.name }) }
                })
            }
        }
    }

    /** The next question, and once there is none, what the passing lacks to end. */
    private suspend fun judge(config: JSONObject, answers: Map<String, Any?>, plannedAt: Long?, after: String?, now: Long): Pair<QuestionnaireJudge.Judged, QuestionnaireJudge.Judged?> {
        val next = QuestionnaireJudge.next(context, config, answers, plannedAt, after, now)
        if (next !is QuestionnaireJudge.Judged.Next || next.question != null) return next to null
        return next to QuestionnaireJudge.missing(context, config, answers - next.skipped.toSet(), plannedAt, now)
    }

    /** An invitation asked now, beside the schedule (QuestionnaireScheduler.invite): its id. */
    private suspend fun invite(toolInstanceId: String): OperationResult {
        if (toolInstanceId.isEmpty()) return OperationResult.error(s.shared("service_error_missing_tool_instance_id"))
        val tool = coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to toolInstanceId))
        @Suppress("UNCHECKED_CAST")
        val config = ((tool.data?.get("tool_instance") as? Map<*, *>)?.get("config") as? Map<String, Any?>)?.let { app.treelune.core.utils.JsonUtils.toJSONObject(it) }
            ?: return OperationResult.error(tool.error ?: s.shared("service_error_tool_instance_not_found"))
        val id = QuestionnaireScheduler.invite(context, toolInstanceId, config) ?: return OperationResult.error(s.tool("error_invite"))
        return OperationResult.success(mapOf("id" to id))
    }

    private suspend fun ignoreAll(toolInstanceId: String): OperationResult {
        if (toolInstanceId.isEmpty()) return OperationResult.error(s.shared("service_error_missing_tool_instance_id"))
        val result = coordinator.processUserAction("tool_data.get", mapOf(
            "tool_instance_id" to toolInstanceId,
            "fields" to listOf("id"),
            "filters" to listOf(app.treelune.core.conditions.Conditions.onField("state.${QuestionnaireToolType.STATUS}", "in", listOf(QuestionnaireToolType.Status.TO_FILL)))
        ))
        if (!result.isSuccess) return OperationResult.error(result.error ?: "")
        val ids = (result.data?.get("entries") as? List<*> ?: emptyList<Any>()).filterIsInstance<Map<*, *>>().map { it["id"] as String }
        for (id in ids) {
            val done = setStatus(id, QuestionnaireToolType.Status.IGNORED)
            if (!done.success) return done
        }
        return OperationResult.success(mapOf("ignored" to ids.size))
    }

    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(tool = "questionnaire", context = context)
        return s.tool("verbalize_$operation").takeIf { operation in setOf("complete", "ignore", "ignore_all", "invite", "next") } ?: s.shared("action_verbalize_unknown")
    }
}
