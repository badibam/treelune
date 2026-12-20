package app.treelune.tools.statistics

import android.content.Context
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.reading.ReadingScope
import app.treelune.core.services.ExecutableService
import app.treelune.core.services.OperationResult
import app.treelune.core.strings.Strings
import app.treelune.core.utils.JsonUtils
import app.treelune.core.utils.LogManager
import org.json.JSONObject

/**
 * A Statistics tool's operations, for the screen and the AI alike (docs/TOOLS.md, « Statistics »):
 * - overview: what the page shows: the questions kept, each with its answer in one line, the
 *   experiments going on, the data followed, each summed up
 * - answer: the answer to a question kept (`id`)
 * - ask: the answer to a question without keeping it, its settings those of an entry's data
 * - freeze, unfreeze: the answer of a question kept as it is now, or computed again at each reading
 * - draw: the next draw of an experiment by occasion, asked just before it
 * - abandon: an experiment closed without a verdict
 *
 * A question is kept by the ordinary writes of entries. Nothing else is stored: a table is
 * computed at each reading.
 */
class StatisticsService(private val context: Context) : ExecutableService {

    private val s = Strings.`for`(tool = "statistics", context = context)
    private val coordinator = Coordinator(context)

    override suspend fun execute(operation: String, params: JSONObject, token: CancellationToken): OperationResult {
        if (token.isCancelled) return OperationResult.cancelled()
        if (operation !in OPERATIONS) return OperationResult.error(s.shared("service_error_unknown_operation").format(operation))
        val toolId = params.optString("tool_instance_id").takeIf { it.isNotEmpty() }
            ?: return OperationResult.error(s.shared("service_error_missing_tool_instance_id"))
        val tool = AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(toolId)?.takeIf { it.tooltype == "statistics" }
            ?: return OperationResult.error(s.shared("service_error_tool_instance_not_found").format(toolId))
        val config = JSONObject(tool.config_json)
        val now = System.currentTimeMillis()
        val started = System.nanoTime()
        return try {
            // Each data is read once for everything the operation answers
            val data = ReadingScope.around {
                when (operation) {
                    "overview" -> overview(toolId, config, now)
                    "answer" -> entry(toolId, params).let { answer(toolId, config, it, now, params.optBoolean(DRAWN)) }
                    "ask" -> Tables(context, config, now).let { tables ->
                        val question = Question(params, s::shared)
                        if (question.type == Question.EXPERIMENT) throw IllegalStateException(s.tool("error_ask_experiment"))
                        Answers(context, tables, now).of(question, params.optBoolean(DRAWN))
                    }
                    "freeze" -> freeze(toolId, config, entry(toolId, params), now)
                    "unfreeze" -> write(entry(toolId, params), mapOf(StatisticsToolType.FROZEN to null))
                    "draw" -> Experiments(context, toolId, config).drawNow(params.optString("id").takeIf { it.isNotEmpty() }, now).let { (experiment, draw) ->
                        mapOf("id" to experiment.entry.id, StatisticsToolType.EVENT_LABEL to experiment.question.sides[draw.side], StatisticsToolType.EVENT_NUMBER to draw.number, "of" to experiment.question.draws)
                    }
                    else -> { Experiments(context, toolId, config).abandon(entry(toolId, params).id); mapOf("id" to params.optString("id")) }
                }
            }
            if (operation in TIMED) LogManager.service("Statistics: $operation of $toolId in ${(System.nanoTime() - started) / 1_000_000} ms")
            OperationResult.success(data.entries.mapNotNull { (key, value) -> value?.let { key to it } }.toMap())
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            OperationResult.error(e.message ?: s.shared("service_error_operation_failed"))
        } catch (e: IllegalArgumentException) {
            // An instant or a condition that does not read, named by the error
            OperationResult.error(e.message ?: s.shared("service_error_operation_failed"))
        }
    }

    private suspend fun entry(toolId: String, params: JSONObject): ToolDataEntity {
        val id = params.optString("id").takeIf { it.isNotEmpty() } ?: throw IllegalStateException(s.shared("service_error_missing_id"))
        return AppDatabase.getDatabase(context).toolDataDao().getById(id)?.takeIf { it.toolInstanceId == toolId }
            ?: throw IllegalStateException(s.shared("service_error_entry_not_found").format(id))
    }

    /** The answer of the question [entry] holds: as it was frozen, its experiment's progress or verdict, or computed now. */
    private suspend fun answer(toolId: String, config: JSONObject, entry: ToolDataEntity, now: Long, drawn: Boolean, tables: Tables = Tables(context, config, now)): Map<String, Any?> {
        val base = mapOf("id" to entry.id)
        val state = entry.state?.takeIf { it.isNotBlank() }?.let { JSONObject(it) }
        fun shown(answer: Map<String, Any?>) = if (drawn) answer else answer - Answers.DRAWING
        state?.optJSONObject(StatisticsToolType.FROZEN)?.let { return base + shown(JsonUtils.toMap(it)) + ("frozen" to true) }
        val question = Question(JSONObject(entry.data), s::shared)
        val named = entry.name?.let { mapOf(Answers.TITLE to it) }.orEmpty()
        if (question.type == Question.EXPERIMENT) {
            val experiments = Experiments(context, toolId, config)
            return base + shown(experiments.answer(experiments.all().first { it.entry.id == entry.id }, now))
        }
        return base + Answers(context, tables, now).of(question, drawn) + named
    }

    private suspend fun overview(toolId: String, config: JSONObject, now: Long): Map<String, Any?> {
        val tables = Tables(context, config, now)
        val answers = Answers(context, tables, now)
        val failed = mutableMapOf<String, String>()
        val fields = tables.fields(failed)
        val entries = AppDatabase.getDatabase(context).toolDataDao().getByToolInstance(toolId).sortedByDescending { it.createdAt }
        return mapOf(
            "questions" to entries.map { entry ->
                val question = Question(JSONObject(entry.data), s::shared)
                val listed = mapOf("id" to entry.id, Answers.TYPE to question.type, Answers.TITLE to (entry.name ?: answers.title(question)), Question.ON_TILE to question.json.optBoolean(Question.ON_TILE))
                listed + try {
                    answer(toolId, config, entry, now, drawn = false, tables).filterKeys { it in LISTED }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: IllegalStateException) { mapOf("error" to e.message) } catch (e: IllegalArgumentException) { mapOf("error" to e.message) }
            },
            Followed.LIST to tables.followed.map { data ->
                mapOf("key" to data.key, "name" to data.name) + (failed[data.key]?.let { mapOf("error" to it) } ?: try {
                    val lines = tables.natural(data)
                    mapOf(Question.UNIT to lines.unit.key) + answers.describe(tables.read(lines, listOf(data.key)).columns.getValue(data.key), fields.getValue(data.key), drawn = false)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: IllegalStateException) { mapOf("error" to e.message) })
            },
            "lines_offered" to tables.offered().map { offered ->
                mapOf(Answers.LABEL to offered.label, "dated" to offered.dated, Question.UNIT to offered.lines.unit.key, Question.OF to offered.lines.of, Question.REFERENCE to offered.lines.reference)
            }
        )
    }

    private suspend fun freeze(toolId: String, config: JSONObject, entry: ToolDataEntity, now: Long): Map<String, Any?> {
        if (Question(JSONObject(entry.data), s::shared).type == Question.EXPERIMENT) throw IllegalStateException(s.tool("error_freeze_experiment"))
        if (entry.state?.contains("\"${StatisticsToolType.FROZEN}\"") == true) throw IllegalStateException(s.tool("error_frozen"))
        return write(entry, mapOf(StatisticsToolType.FROZEN to answer(toolId, config, entry, now, drawn = true) - "id" + ("timestamp" to now)))
    }

    private suspend fun write(entry: ToolDataEntity, state: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction("tool_data.update", mapOf("id" to entry.id, "state" to state))
        if (!result.isSuccess) throw IllegalStateException(result.error ?: s.shared("service_error_operation_failed"))
        return mapOf("id" to entry.id)
    }

    override suspend fun verbalize(operation: String, params: JSONObject, context: Context): String {
        val s = Strings.`for`(tool = "statistics", context = context)
        return if (operation in OPERATIONS) s.tool("verbalize_$operation") else s.shared("action_verbalize_unknown")
    }

    companion object {
        /** Asks, with an answer, for what its drawing is made of: the screens' alone. */
        const val DRAWN = "drawn"
        private val OPERATIONS = setOf("overview", "answer", "ask", "freeze", "unfreeze", "draw", "abandon")
        private val TIMED = setOf("overview", "answer", "ask")
        /** What the list of questions keeps of an answer. */
        private val LISTED = setOf(Answers.SHORT, Answers.CLEAR, "status", "frozen", "timestamp")
    }
}
