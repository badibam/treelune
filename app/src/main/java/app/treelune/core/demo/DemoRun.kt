package app.treelune.core.demo

import app.treelune.core.ai.data.AIMessage
import app.treelune.core.ai.data.ExecutionTrigger
import app.treelune.core.ai.data.MessageSender
import app.treelune.core.ai.data.SessionEndReason
import app.treelune.core.ai.data.SessionType
import app.treelune.core.ai.data.SystemMessage
import app.treelune.core.ai.database.AISessionEntity
import app.treelune.core.ai.database.SessionMessageEntity
import org.json.JSONArray
import org.json.JSONObject

/**
 * A run a routine of the demo comes with (`past_run` of the routine in structure.json), as if its
 * AI had made it: what a visitor without an AI opens and reads. It is an ordinary run, over and
 * already seen, so that nothing waits on its tile; its messages carry no token and no model, no
 * call having been made, and it weighs nothing in the costs nor in the day's budget.
 *
 * `past_run` holds `id`, `at` — its place in the demo's weeks, `[weeks back, ISO weekday,
 * "HH:MM"]` —, `summary`, what the AI says of its run, and `messages`, in their order, each either
 * `ai`, an AIMessage, or `system`, a SystemMessage, in their stored form.
 */
object DemoRun {

    /** The key of a routine's past run, no parameter of its create. */
    const val KEY = "past_run"

    /** How long after the one before each message comes. */
    private const val BETWEEN = 12_000L

    /** The run of the routine [routineId], named [name], speaking as [identityId], that started at [at]. */
    fun session(run: JSONObject, routineId: String, name: String, identityId: String?, at: Long): AISessionEntity {
        val end = at + BETWEEN * run.getJSONArray("messages").length()
        return AISessionEntity(
            id = run.getString("id"), name = "Execution $name", type = SessionType.ROUTINE_RUN,
            lastEventTime = end, lastUserInteractionTime = at, routineId = routineId, scheduledExecutionTime = at,
            providerId = null, providerSessionId = run.getString("id"), createdAt = at, lastActivity = end, isActive = false,
            endReason = SessionEndReason.COMPLETED.name, seenAt = end, summary = run.getString("summary"),
            identityId = identityId, triggeredBy = ExecutionTrigger.MANUAL.name
        )
    }

    /**
     * Its messages: the routine's own ([seed], its seed session's), then those it holds.
     *
     * @throws IllegalStateException when one does not read as a message: a run half told is not installed
     */
    fun messages(run: JSONObject, seed: List<SessionMessageEntity>, at: Long): List<SessionMessageEntity> {
        val id = run.getString("id")
        val held: JSONArray = run.getJSONArray("messages")
        return seed.mapIndexed { i, message -> message.copy(id = "$id-u$i", sessionId = id, timestamp = at) } +
            (0 until held.length()).map { i ->
                val message = held.getJSONObject(i)
                val ai = message.optJSONObject("ai")?.toString()
                val system = message.optJSONObject("system")?.toString()
                check(if (ai != null) AIMessage.fromJson(ai) != null else system != null && SystemMessage.fromJson(system) != null) { "The message $i of the demo's run $id does not read" }
                SessionMessageEntity(
                    id = "$id-$i", sessionId = id, timestamp = at + BETWEEN * (i + 1),
                    sender = if (ai != null) MessageSender.AI else MessageSender.SYSTEM,
                    richContentJson = null, textContent = null, aiMessageJson = ai, aiMessageParsedJson = ai,
                    systemMessageJson = system, executionMetadataJson = null
                )
            }
    }
}
