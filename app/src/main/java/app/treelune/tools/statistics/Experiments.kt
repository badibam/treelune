package app.treelune.tools.statistics

import android.content.Context
import app.treelune.core.conditions.Condition
import app.treelune.core.conditions.ConditionJudge
import app.treelune.core.conditions.Conditions
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.database.entities.ToolDataEntity
import app.treelune.core.events.EventPoints
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.settings.ElementKeys
import app.treelune.core.selection.PeriodType
import app.treelune.core.selection.TimePoint
import app.treelune.core.selection.TimeResolver
import app.treelune.core.strings.Strings
import app.treelune.core.terms.Term
import app.treelune.core.utils.JsonUtils
import app.treelune.core.utils.LogManager
import java.time.LocalTime
import kotlin.random.Random
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

/** One draw of an experiment: its [number] from 1, when it was made, its side (0 or 1), the entry it is of when the draw is by element. */
data class Draw(val number: Int, val at: Long, val side: Int, val element: String?) {

    fun toMap(): Map<String, Any?> = buildMap {
        put(NUMBER, number)
        put(AT, at)
        put(SIDE, SIDES[side])
        element?.let { put(ELEMENT, mapOf("kind" to "ENTRY", "id" to it)) }
    }

    companion object {
        const val NUMBER = "number"
        const val AT = "at"
        const val SIDE = "side"
        const val ELEMENT = "element"
        /** A side as stored: that of `label_a`, that of `label_b`. */
        val SIDES = listOf("a", "b")

        fun all(state: JSONObject): List<Draw> = ElementKeys.objects(state.optJSONArray(StatisticsToolType.DRAWS)).map { json ->
            Draw(json.getInt(NUMBER), json.getLong(AT), SIDES.indexOf(json.getString(SIDE)), json.optJSONObject(ELEMENT)?.optString("id"))
        }
    }
}

/** An experiment as its entry holds it. */
class Experiment(val entry: ToolDataEntity, text: (String) -> String) {
    val question = Question(JSONObject(entry.data), text)
    private val state = entry.state?.takeIf { it.isNotBlank() }?.let { JSONObject(it) } ?: JSONObject()
    val draws: List<Draw> = Draw.all(state)
    /** Null before its first draw. */
    val status: String? = state.optString(StatisticsToolType.STATUS).takeIf { it.isNotEmpty() }
    val verdict: Map<String, Any?>? = state.optJSONObject(StatisticsToolType.VERDICT)?.let { JsonUtils.toMap(it) }
    val running: Boolean get() = status == null || status == StatisticsToolType.RUNNING
    val allDrawn: Boolean get() = if (question.drawBy == Question.BY_ELEMENT) draws.isNotEmpty() else draws.size >= question.draws
}

/**
 * The life of the experiments of a Statistics tool: their draws, one line at a time (Links.nextDraw:
 * nothing to come is written anywhere, so nothing can be read ahead), what tells them, and their
 * verdict, once, when the last line is over. Between the two, nothing is said of the result.
 */
class Experiments(private val context: Context, private val toolId: String, private val config: JSONObject) {

    private val s = Strings.`for`(tool = "statistics", context = context)
    private val coordinator = Coordinator(context)

    suspend fun all(): List<Experiment> = AppDatabase.getDatabase(context).toolDataDao().getByToolInstance(toolId)
        // Cheap to tell without reading each whole: a frozen question holds its points
        .filter { "\"${Question.EXPERIMENT}\"" in it.data }.map { Experiment(it, s::shared) }.filter { it.question.type == Question.EXPERIMENT }

    /** Makes the draws due and gives the verdicts due, at [now]; one that fails is logged, the others go on. */
    suspend fun settle(now: Long) = lock.withLock {
        all().filter { it.running }.forEach { experiment ->
            try {
                settle(experiment, now)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: IllegalStateException) {
                LogManager.service("Statistics: experiment ${experiment.entry.id} not handled: ${e.message}", "ERROR", e)
            }
        }
    }

    private suspend fun settle(experiment: Experiment, now: Long) {
        val question = experiment.question
        if (!experiment.allDrawn) when (question.drawBy) {
            Question.BY_DAY -> dueDraw(experiment, now)?.takeIf { it <= now }?.let { draw(experiment, now) }
            Question.BY_ELEMENT -> drawElements(experiment, now)
        }
        else if (over(question, experiment.draws.last(), now)) {
            write(experiment, mapOf(StatisticsToolType.STATUS to StatisticsToolType.DONE, StatisticsToolType.VERDICT to verdict(experiment, now)))
        }
    }

    /** When the next draw of an experiment by day is due: today at its hour, when nothing was drawn today and the hour came after its creation; tomorrow otherwise. */
    private fun dueDraw(experiment: Experiment, now: Long): Long? {
        val time = LocalTime.parse(experiment.question.time ?: return null)
        val calendar = TimeResolver.at(now)
        val today = calendar.instant(TimePoint.DayTime(0, time))
        val drawn = experiment.draws.any { calendar.dateOf(it.at) == calendar.today() }
        return if (!drawn && today > experiment.entry.createdAt) today else calendar.instant(TimePoint.DayTime(1, time))
    }

    /** The next draw of the experiments going on, for the app to wake then; null for none. */
    suspend fun nextDraw(now: Long): Long? = all().filter { it.running && !it.allDrawn && it.question.drawBy == Question.BY_DAY }.mapNotNull { dueDraw(it, now) }.filter { it > now }.minOrNull()

    /** The next draw of [experiment] made and told. */
    private suspend fun draw(experiment: Experiment, now: Long): Draw {
        val first = experiment.draws.count { it.side == 0 }
        val side = if (Links.nextDraw(experiment.question.draws, first, experiment.draws.size - first, Random.Default)) 0 else 1
        val draw = Draw(experiment.draws.size + 1, now, side, null)
        writeDraws(experiment, experiment.draws + draw)
        tell(experiment, draw)
        return draw
    }

    /** Every element drawn at once, half of them on each side, in the order they are read. */
    private suspend fun drawElements(experiment: Experiment, now: Long) {
        val ids = Tables(context, config, now).read(experiment.question.lines, emptyList()).ids.filterNotNull()
        if (ids.size < Question.LEAST_DRAWS) throw IllegalStateException(s.tool("error_elements").format(ids.size, Question.LEAST_DRAWS))
        var first = 0
        writeDraws(experiment, ids.mapIndexed { i, id ->
            val side = if (Links.nextDraw(ids.size, first, i - first, Random.Default)) 0 else 1
            if (side == 0) first++
            Draw(i + 1, now, side, id)
        })
    }

    /**
     * The draw of an occasion, asked now, just before it.
     *
     * @throws IllegalStateException when there is none to make, with what to say
     */
    suspend fun drawNow(id: String?, now: Long): Pair<Experiment, Draw> = lock.withLock {
        val waiting = all().filter { it.running && !it.allDrawn && it.question.drawBy == Question.BY_OCCASION && (id == null || it.entry.id == id) }
        if (waiting.isEmpty()) throw IllegalStateException(s.tool("error_no_draw"))
        val experiment = waiting.singleOrNull() ?: throw IllegalStateException(s.tool("error_several_draws"))
        experiment to draw(experiment, now)
    }

    /** @throws IllegalStateException when [id] is no experiment going on */
    suspend fun abandon(id: String) = lock.withLock {
        val experiment = all().firstOrNull { it.entry.id == id && it.running } ?: throw IllegalStateException(s.tool("error_not_running"))
        write(experiment, mapOf(StatisticsToolType.STATUS to StatisticsToolType.ABANDONED))
    }

    private suspend fun writeDraws(experiment: Experiment, draws: List<Draw>) =
        write(experiment, mapOf(StatisticsToolType.STATUS to StatisticsToolType.RUNNING, StatisticsToolType.DRAWS to draws.map { it.toMap() }))

    private suspend fun write(experiment: Experiment, state: Map<String, Any?>) {
        val result = coordinator.processUserAction("tool_data.update", mapOf("id" to experiment.entry.id, "state" to state))
        if (!result.isSuccess) throw IllegalStateException(result.error ?: s.shared("service_error_operation_failed"))
    }

    /** [draw] told: a notification, unless the tool says not to, and its event. */
    private suspend fun tell(experiment: Experiment, draw: Draw) {
        val label = experiment.question.sides[draw.side]
        // One asked by a touch is said on the screen it was asked from
        if (experiment.question.drawBy == Question.BY_DAY && config.optBoolean(Followed.NOTIFY, true)) {
            val sent = coordinator.processUserAction("notifications.send", mapOf(
                "title" to config.optString("name").ifEmpty { s.tool("display_name") },
                "content" to s.tool("today_draw").format(label, draw.number, experiment.question.draws),
                "priority" to "default",
                "icon_name" to config.optString("icon_name").ifEmpty { StatisticsToolType.getDefaultIconName() },
                "tool_instance_id" to toolId
            ))
            if (!sent.isSuccess) LogManager.service("Statistics: draw of ${experiment.entry.id} not notified: ${sent.error}", "ERROR")
        }
        EventPoints.emit(context, config, experiment.entry.id, StatisticsToolType.eventValues(context), mapOf(StatisticsToolType.EVENT_LABEL to label, StatisticsToolType.EVENT_NUMBER to draw.number))
    }

    // -----------------------------------------------------------------------------------------
    // The lines of the draws
    // -----------------------------------------------------------------------------------------

    /** Whether what [draw] is judged on is over at [now]. */
    private fun over(question: Question, draw: Draw, now: Long): Boolean = when (question.drawBy) {
        Question.BY_DAY -> dayEnd(draw.at, question.lag) < now
        Question.BY_OCCASION -> question.lines.window.instants(TimeResolver.at(draw.at)).second!! < now
        else -> TimeResolver.at(now).startOf(java.time.LocalDate.parse(question.endsOn!!).plusDays(1)) <= now
    }

    /** The last instant of the app's day [later] days after the one holding [at]. */
    private fun dayEnd(at: Long, later: Int): Long = TimeResolver.at(at).let { it.startOf(it.today().plusDays(later + 1L)) } - 1

    /** What was measured for each draw over, and whether it was followed: a number, NaN where nothing was noted; null for a draw whose following is not known. */
    private class Measured(val values: DoubleArray, val followed: List<Boolean?>)

    private suspend fun measured(question: Question, draws: List<Draw>, now: Long): Measured {
        val tables = Tables(context, config, now)
        val fields = tables.fields()
        val calendar = TimeResolver.at(now)
        val judged = question.judging
        val byKey = tables.followed.associateBy { it.key }
        fun data(key: String) = byKey[key] ?: throw IllegalStateException(s.tool("error_unknown_data").format(key, byKey.values.joinToString(", ") { it.name }))
        // For each draw, the value of one data
        val read: suspend (String, Int) -> List<Any?> = when (question.drawBy) {
            Question.BY_DAY -> {
                val days = Tables.over(PeriodType.DAY, draws.first().at, dayEnd(draws.last().at, question.lag), calendar, now)
                val places = days.withIndex().associate { calendar.dateOf(it.value) to it.index }
                val read: suspend (String, Int) -> List<Any?> = { key, later -> tables.stepped(data(key), PeriodType.DAY, days).let { values -> draws.map { draw -> places[calendar.dateOf(draw.at).plusDays(later.toLong())]?.let { values[it] } } } }
                read
            }
            Question.BY_OCCASION -> { key, _ -> tables.over(data(key), draws.map { it.at }, question.lines.window) }
            else -> {
                val table = tables.read(question.lines, (judged + question.b!!).distinct())
                val places = table.ids.withIndex().associate { it.value to it.index }
                val read: suspend (String, Int) -> List<Any?> = { key, _ -> draws.map { draw -> places[draw.element]?.let { table.columns.getValue(key)[it] } } }
                read
            }
        }
        val field = fields[question.b!!] ?: tables.field(data(question.b))
        val values = read(question.b, question.lag).map { Kinds.number(it, field, calendar) ?: Double.NaN }.toDoubleArray()
        val columns = judged.associateWith { read(it, 0) }
        return Measured(values, draws.mapIndexed { i, draw -> question.followed[draw.side]?.let { condition -> holds(condition, columns.mapValues { it.value[i] }, fields, calendar) } })
    }

    /** Whether the line [row] holds [condition], null when a value it needs is missing. */
    private suspend fun holds(condition: JSONObject, row: Map<String, Any?>, fields: Map<String, FieldDefinition>, calendar: TimeResolver): Boolean? = Conditions.holds(condition) { comparison ->
        val read = Condition.fromJson(comparison, s.tool("field_followed_a"), s::shared)
        val key = (read.left as? Condition.Side.Field)?.path
        val field = fields[key] ?: return@holds null
        val right = read.right.map { side ->
            when (side) {
                is Condition.Side.Field -> row[side.path]
                is Condition.Side.Of -> (side.term as? Term.Constant)?.value?.let { if (field.type == FieldType.DURATION) Kinds.number(it, field, calendar) else it }
            }
        }
        ConditionJudge.holds(field, read.op, row[key], right, calendar, s::shared)
    }

    private fun followed(measured: Measured): Map<String, Any?>? = measured.followed.filterNotNull().takeIf { it.isNotEmpty() }?.let { known ->
        val count = known.count { it }
        mapOf("count" to count, "of" to known.size, "low" to (count < known.size * FOLLOWED_ENOUGH), Answers.VALUE to s.tool("followed_count").format(count, known.size))
    }

    private suspend fun verdict(experiment: Experiment, now: Long): Map<String, Any?> {
        val question = experiment.question
        val tables = Tables(context, config, now)
        val field = tables.fields()[question.b!!] ?: throw IllegalStateException(s.tool("error_unknown_data").format(question.b, tables.followed.joinToString(", ") { it.name }))
        val measured = measured(question, experiment.draws, now)
        return Answers(context, tables, now).drawn(BooleanArray(experiment.draws.size) { experiment.draws[it].side == 0 }, measured.values, question.sides, field) +
            listOfNotNull(followed(measured)?.let { "followed" to it })
    }

    /** [experiment] as the screen and the AI read it: its progress while it goes on, never its result; its verdict once it is over. */
    suspend fun answer(experiment: Experiment, now: Long): Map<String, Any?> {
        val question = experiment.question
        val tables = Tables(context, config, now)
        val base = mapOf(Answers.TYPE to Question.EXPERIMENT, Answers.TITLE to (experiment.entry.name ?: Answers(context, tables, now).title(question)), StatisticsToolType.STATUS to (experiment.status ?: WAITING))
        experiment.verdict?.let { return base + it + (Answers.PROOF to "drawn") }
        if (experiment.status == StatisticsToolType.ABANDONED) return base + (Answers.SHORT to s.tool("abandoned"))
        val last = experiment.draws.lastOrNull()
        val count = if (question.drawBy == Question.BY_ELEMENT) experiment.draws.size else question.draws
        val calendar = TimeResolver.at(now)
        val progress = when {
            last == null -> s.tool("draw_none")
            question.drawBy == Question.BY_ELEMENT -> s.tool("draw_elements").format(experiment.draws.size, app.treelune.core.utils.DateUtils.formatIsoDate(question.endsOn!!))
            question.drawBy == Question.BY_DAY && calendar.dateOf(last.at) == calendar.today() -> s.tool("today_draw").format(question.sides[last.side], last.number, count)
            else -> s.tool("last_draw").format(question.sides[last.side], last.number, count)
        }
        val over = if (question.drawBy == Question.BY_ELEMENT) emptyList() else experiment.draws.filter { over(question, it, now) }
        return base + buildMap<String, Any?> {
            put(Answers.SHORT, progress)
            put(StatisticsToolType.DRAWS, mapOf("made" to experiment.draws.size, "of" to count))
            last?.takeIf { question.drawBy != Question.BY_ELEMENT }?.let { put("last_draw", mapOf(StatisticsToolType.EVENT_NUMBER to it.number, StatisticsToolType.EVENT_LABEL to question.sides[it.side])) }
            if (over.isNotEmpty()) followed(measured(question, over, now))?.let { put("followed", it) }
            if (question.drawBy == Question.BY_ELEMENT && experiment.draws.isNotEmpty()) put("elements", elements(experiment))
        }
    }

    /** Each element with the side it was drawn on, by its name. */
    private suspend fun elements(experiment: Experiment): List<Map<String, Any?>> {
        val read = coordinator.processUserAction("references.names", mapOf("references" to experiment.draws.map { mapOf("kind" to "ENTRY", "id" to it.element) }))
        val names = (read.data?.get("references") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().associate { it["id"] to it["name"] }
        return experiment.draws.map { mapOf("id" to it.element, "name" to (names[it.element] ?: it.element), Answers.LABEL to experiment.question.sides[it.side]) }
    }

    companion object {
        /** An experiment whose first draw is still to come; its entry holds no status yet. */
        const val WAITING = "waiting"

        /** Under this share of draws followed, the following is said to be low. */
        private const val FOLLOWED_ENOUGH = 0.8

        /** One draw at a time: the tick and a screen may both ask. */
        private val lock = Mutex()
    }
}
