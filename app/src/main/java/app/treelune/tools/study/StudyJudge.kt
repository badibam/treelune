package app.treelune.tools.study

import app.treelune.core.fields.ChoiceSettings
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject
import kotlin.math.abs

/**
 * Right or wrong, for the items the app judges (StudyQuestions.Form.judged): the one judge of the
 * session and of the operation that writes an answer. Pure.
 */
object StudyJudge {

    /** What an answer is worth: [right] wholly, and its [points], from 0 to 1, which the session's score adds up. */
    data class Verdict(val right: Boolean, val points: Double)

    /** The points of several choices by the number of errors, an option ticked wrongly or left out each one. */
    private val BY_ERRORS = listOf(1.0, 0.5, 0.2)

    /**
     * [answer] to [item] judged; null for one the person rates themself. Its form: a text, a number,
     * an option or a zone; a list of options for several choices and an order; for pairs, the right
     * element put beside each left one, in their order.
     */
    fun judge(item: StudyQuestions.Item, answer: Any?): Verdict? {
        val json = item.json
        fun whole(right: Boolean) = Verdict(right, if (right) 1.0 else 0.0)
        fun list(value: Any?) = (value as? List<*>).orEmpty().map { it.toString() }
        val expected = JsonUtils.toValue(json.opt(StudyQuestions.ANSWER)?.takeIf { it != JSONObject.NULL })
        return when (item.form) {
            StudyQuestions.Form.RECALL, StudyQuestions.Form.FREE_TEXT -> null
            StudyQuestions.Form.SHORT_TEXT, StudyQuestions.Form.HOLE, StudyQuestions.Form.COVER ->
                whole(normal(answer?.toString().orEmpty()).let { given -> given.isNotEmpty() && item.accepted.any { normal(it) == given } })
            StudyQuestions.Form.NUMBER -> whole(near(answer, expected, json.optDouble(StudyQuestions.TOLERANCE, 0.0)))
            StudyQuestions.Form.SCALE -> whole(near(answer, expected, 0.0))
            StudyQuestions.Form.CHOICE, StudyQuestions.Form.IMAGE_ZONE -> whole(answer?.toString() == expected?.toString())
            StudyQuestions.Form.ORDER -> whole(list(answer) == list(expected))
            StudyQuestions.Form.PAIRS -> whole(list(answer) == StudyDeck.objects(json.optJSONArray(StudyQuestions.PAIRS)).map { it.optString(StudyQuestions.RIGHT) })
            StudyQuestions.Form.CHOICES -> {
                val given = list(answer).toSet()
                val right = list(expected).toSet()
                val errors = (given - right).size + (right - given).size
                val points = if (json.optString(StudyQuestions.SCORING) == StudyQuestions.BY_ERRORS) BY_ERRORS.getOrElse(errors) { 0.0 } else if (errors == 0) 1.0 else 0.0
                Verdict(errors == 0, points)
            }
        }
    }

    /**
     * Whether [answer] is one, whole enough to be judged: something written or chosen, every left
     * element given its right one, as many options as the question asks when it says how many.
     */
    fun answered(item: StudyQuestions.Item, answer: Any?): Boolean = when (item.form) {
        StudyQuestions.Form.RECALL -> true
        StudyQuestions.Form.CHOICES -> (answer as? List<*>)?.let { list ->
            val pick = item.json.optInt(StudyQuestions.PICK, 0)
            list.isNotEmpty() && (pick == 0 || list.size == pick)
        } == true
        StudyQuestions.Form.PAIRS -> (answer as? List<*>)?.let { list ->
            list.size == (item.json.optJSONArray(StudyQuestions.PAIRS)?.length() ?: 0) && list.all { !it?.toString().isNullOrEmpty() }
        } == true
        StudyQuestions.Form.ORDER -> (answer as? List<*>)?.size == ChoiceSettings.fromConfig(item.field()?.config).options.size
        else -> answer != null && answer.toString().isNotBlank()
    }

    /** A text as two answers are compared: its case, the spaces around and repeated, and the shape of its apostrophes not counted. */
    fun normal(text: String): String = text.trim().lowercase().replace('’', '\'').replace(Regex("\\s+"), " ")

    private fun near(a: Any?, b: Any?, tolerance: Double): Boolean {
        val x = (a as? Number)?.toDouble() ?: return false
        val y = (b as? Number)?.toDouble() ?: return false
        // A hair more than the gap accepted: 0.3 and 0.1 + 0.2 are one number
        return abs(x - y) <= tolerance + 1e-9 * (1 + abs(y))
    }

    /** [options] in an order drawn by [random], never the one they came in when there are two or more. */
    fun <T> shuffled(options: List<T>, random: kotlin.random.Random): List<T> {
        if (options.distinct().size < 2) return options
        while (true) options.shuffled(random).let { if (it != options) return it }
    }
}
