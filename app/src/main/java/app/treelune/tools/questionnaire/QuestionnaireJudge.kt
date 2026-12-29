package app.treelune.tools.questionnaire

import android.content.Context
import app.treelune.core.conditions.Condition
import app.treelune.core.conditions.ConditionJudge
import app.treelune.core.conditions.Conditions
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldPart
import app.treelune.core.fields.FieldType
import app.treelune.core.fields.toFieldDefinition
import app.treelune.core.fields.toFieldDefinitions
import app.treelune.core.selection.TimeResolver
import app.treelune.core.terms.TermReader
import org.json.JSONObject

/**
 * The one judge of a questionnaire's passing (docs/TOOLS.md, « Questionnaire »), for the
 * screen and the AI: from the question where the passing stands, the next to ask, each question's
 * condition (`ask_if` in its element of `extra_fields`, always asked without one) judged on
 * arriving at it. A condition false, or that cannot say (an answer before left empty, a reading
 * without data), skips the question; a broken one (what it reads gone) is said, naming it. Its
 * sides read the entry being filled by its fields (`extra.<question>`, `state.planned_at` and its
 * parts) and the app's data by terms, read at the moment of judging.
 */
object QuestionnaireJudge {

    /** The key of a question's condition, in its element of `extra_fields`. */
    const val ASK_IF = "ask_if"

    /** The key of a question's mandatory mark, in its element of `extra_fields`: asked, the passing does not end without its answer. */
    const val REQUIRED = "required"

    /** Whether [question] is mandatory. */
    fun required(question: FieldDefinition): Boolean = question.own[REQUIRED] == true

    /** The path a condition reads the moment the answers are about by. */
    const val PLANNED_AT = "state.${app.treelune.core.tools.PlannedTime.KEY}"

    /** What the judge gives. */
    sealed interface Judged {
        /** The next question to ask, by its name, or null once the passing is over; [skipped] the questions passed on the way. */
        data class Next(val question: String?, val skipped: List<String>) : Judged
        /** The mandatory questions a whole passing asks and that hold no answer, in their order. */
        data class Missing(val questions: List<FieldDefinition>) : Judged
        /** A condition that does not read, in words. */
        data class Broken(val error: String) : Judged
    }

    private class Stop(message: String) : Exception(message)

    /**
     * The next question of [config] after [after] (from the first when null, then the first
     * without an answer among those asked: a passing resumed), the answers being [answers], the
     * moment they are about [plannedAt], judged at [now].
     */
    suspend fun next(context: Context, config: JSONObject, answers: Map<String, Any?>, plannedAt: Long?, after: String?, now: Long): Judged {
        val text = app.treelune.core.strings.Strings.`for`(tool = "questionnaire", context = context)
        val questions = config.optJSONArray("extra_fields")?.toFieldDefinitions() ?: emptyList()
        val start = if (after == null) 0 else questions.indexOfFirst { it.name == after }.takeIf { it >= 0 }?.plus(1)
            ?: return Judged.Broken(text.tool("error_next_question").format(after))
        val skipped = mutableListOf<String>()
        for (i in start until questions.size) {
            val question = questions[i]
            // An answer of a question skipped on the way is no answer the conditions read
            val known = answers - skipped
            val asked = try { asks(context, question, questions, known, plannedAt, now) } catch (stop: Stop) { return Judged.Broken(stop.message ?: "") }
            if (!asked) { skipped += question.name; continue }
            if (after == null && known[question.name] != null) continue
            return Judged.Next(question.name, skipped)
        }
        return Judged.Next(null, skipped)
    }

    /**
     * What a passing answered by [answers] lacks to end: each of its questions asked in turn from
     * the first, as [next] asks them, those mandatory and left without an answer. One not asked is
     * never missing.
     */
    suspend fun missing(context: Context, config: JSONObject, answers: Map<String, Any?>, plannedAt: Long?, now: Long): Judged {
        val questions = config.optJSONArray("extra_fields")?.toFieldDefinitions() ?: emptyList()
        if (questions.none(::required)) return Judged.Missing(emptyList())
        val missing = mutableListOf<FieldDefinition>()
        val skipped = mutableListOf<String>()
        for (question in questions) {
            val known = answers - skipped
            val asked = try { asks(context, question, questions, known, plannedAt, now) } catch (stop: Stop) { return Judged.Broken(stop.message ?: "") }
            if (!asked) skipped += question.name
            else if (required(question) && !answered(known[question.name])) missing += question
        }
        return Judged.Missing(missing)
    }

    /** Whether [question] is asked, its condition judged on [answers]: not knowing skips it, as false does. */
    private suspend fun asks(context: Context, question: FieldDefinition, questions: List<FieldDefinition>, answers: Map<String, Any?>, plannedAt: Long?, now: Long): Boolean {
        val condition = (question.own[ASK_IF] as? Map<*, *>)?.let { app.treelune.core.utils.JsonUtils.toJSONObject(it.mapKeys { entry -> entry.key.toString() }) } ?: return true
        return holds(context, condition, question.displayName, questions, answers, plannedAt, now) == true
    }

    /** Whether [value] answers a question: a text of spaces or an empty list does not, a « no » does. */
    private fun answered(value: Any?): Boolean = when (value) {
        null, JSONObject.NULL -> false
        is String -> value.isNotBlank()
        is Collection<*> -> value.isNotEmpty()
        is Map<*, *> -> value.isNotEmpty()
        else -> true
    }

    /** Whether [condition] of the question [label] holds, null for not knowing. */
    private suspend fun holds(context: Context, condition: JSONObject, label: String, questions: List<FieldDefinition>,
                              answers: Map<String, Any?>, plannedAt: Long?, now: Long): Boolean? {
        val s = app.treelune.core.strings.Strings.`for`(context = context)
        val text = { key: String -> s.shared(key) }
        val calendar = TimeResolver.at(now)
        val reader = TermReader(context)
        return Conditions.holds(condition) { comparison ->
            val read = try { Condition.fromJson(comparison, label, text) } catch (e: IllegalArgumentException) { throw Stop(e.message ?: "") }
            val sides = (listOf(read.left) + read.right).map { side ->
                when (side) {
                    is Condition.Side.Field -> entryValue(side, questions, answers, plannedAt, calendar, label, text)
                    is Condition.Side.Of -> when (val value = reader.read(side.term, now)) {
                        is TermReader.Read.Value -> value.value to value.field
                        // What it reads gone is said; data missing is not knowing
                        is TermReader.Read.Failed -> if (value.broken) throw Stop(s.shared("condition_error_broken").format(label, value.message)) else return@holds null
                    }
                }
            }
            val field = sides.firstNotNullOfOrNull { it.second } ?: throw Stop(s.shared("condition_error_untyped").format(label))
            try {
                ConditionJudge.holds(field, read.op, sides[0].first, sides.drop(1).map { it.first }, calendar, text)
            } catch (e: IllegalArgumentException) {
                throw Stop(e.message ?: "")
            }
        }
    }

    /** A value of the entry being filled, and its field: an answer by `extra.<question>`, the moment by [PLANNED_AT], or a part of a date. */
    private fun entryValue(side: Condition.Side.Field, questions: List<FieldDefinition>, answers: Map<String, Any?>, plannedAt: Long?,
                           calendar: TimeResolver, label: String, text: (String) -> String): Pair<Any?, FieldDefinition> {
        val (value, whole) = when {
            side.path == PLANNED_AT -> plannedAt to FieldDefinition(PLANNED_AT, PLANNED_AT, null, FieldType.DATETIME, false, null)
            side.path.startsWith("extra.") -> {
                val name = side.path.removePrefix("extra.")
                val question = questions.firstOrNull { it.name == name } ?: throw Stop(text("condition_error_field").format(label, side.path, questions.joinToString(", ") { "extra.${it.name}" }))
                answers[name] to question
            }
            else -> throw Stop(text("condition_error_field").format(label, side.path, (questions.map { "extra.${it.name}" } + PLANNED_AT).joinToString(", ")))
        }
        val part = side.part ?: return value to whole
        val (read, field) = try { FieldPart.read(part, whole, side.path, text) } catch (e: IllegalArgumentException) { throw Stop(e.message ?: "") }
        return read.valueOf(value, whole.type, calendar) to field
    }

    /**
     * The fields a question's condition reads of the entry, where it stands at [path] of [root]
     * (`extra_fields`, its position): the questions before it, by `extra.<name>`, and the moment
     * the answers are about.
     */
    val ROW_FIELDS = object : app.treelune.core.fields.settings.RowFields {
        override suspend fun at(root: JSONObject, path: List<Any>, context: Context): Map<String, FieldDefinition> {
            val index = path.getOrNull(1) as? Int
            val questions = root.optJSONArray("extra_fields")
            // In a form's draft, a question still without its type or its label is none to read yet
            val before = (0 until minOf(index ?: 0, questions?.length() ?: 0)).mapNotNull { questions?.optJSONObject(it) }
                .filter { it.optString("type").isNotEmpty() && it.optString("display_name").isNotEmpty() }.map { it.toFieldDefinition() }
            val label = app.treelune.core.strings.Strings.`for`(tool = "questionnaire", context = context).tool("field_planned_at")
            return before.filter { it.name.isNotBlank() }.associate { "extra.${it.name}" to it } +
                (PLANNED_AT to FieldDefinition(PLANNED_AT, label, null, FieldType.DATETIME, false, null))
        }

        override fun dependsOn(root: JSONObject, path: List<Any>): Any = root.optJSONArray("extra_fields").toString() + path
    }
}
