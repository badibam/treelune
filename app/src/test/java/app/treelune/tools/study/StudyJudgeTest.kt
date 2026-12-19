package app.treelune.tools.study

import app.treelune.tools.study.StudyQuestions.Form
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the app judges right, wrong or in part, form by form (docs/TOOLS.md, « Study »), and what it leaves to the person. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StudyJudgeTest {

    private fun item(json: String): StudyQuestions.Item = JSONObject(json).let { StudyQuestions.Item("q", StudyQuestions.formOf(it)!!, it) }

    private fun choices(scoring: String) = item("""{"text": "?", "answer": ["a", "d"], "scoring": "$scoring", "field": {"type": "CHOICE", "config": {"multiple": true,
        "options": [{"value": "a"}, {"value": "b"}, {"value": "c"}, {"value": "d"}, {"value": "e"}]}}}""")

    private fun points(item: StudyQuestions.Item, vararg answer: String) = StudyJudge.judge(item, answer.toList())!!.points

    @Test
    fun severalOptionsAreAllOrNothingOrCountedByErrors() {
        val whole = choices("all_or_nothing")
        assertEquals(1.0, points(whole, "d", "a"), 0.0)
        assertEquals(0.0, points(whole, "a"), 0.0)
        val errors = choices("by_errors")
        assertEquals(listOf(1.0, 0.5, 0.2, 0.0), listOf(points(errors, "a", "d"), points(errors, "a"), points(errors, "a", "b"), points(errors, "b", "c")))
        // In part is not right
        assertFalse(StudyJudge.judge(errors, listOf("a"))!!.right)
    }

    @Test
    fun aShortTextCountsNeitherItsCaseNorItsSpaces() {
        val valve = item("""{"text": "?", "answer": "L'aorte", "accepted": ["Artère aorte"], "field": {"type": "TEXT", "config": {"length": "SHORT"}}}""")
        assertTrue(StudyJudge.judge(valve, "  l’AORTE ")!!.right)
        assertTrue(StudyJudge.judge(valve, "artère  aorte")!!.right)
        assertFalse(StudyJudge.judge(valve, "artere aorte")!!.right)
        assertFalse(StudyJudge.judge(valve, "")!!.right)
    }

    @Test
    fun aNumberIsRightWithinItsGap() {
        val exact = item("""{"text": "?", "answer": 0.3, "field": {"type": "NUMERIC", "config": {"decimals": 1}}}""")
        assertTrue(StudyJudge.judge(exact, 0.1 + 0.2)!!.right)
        assertFalse(StudyJudge.judge(exact, 0.31)!!.right)
        val near = item("""{"text": "?", "answer": 100, "tolerance": 5, "field": {"type": "NUMERIC", "config": {"decimals": 0}}}""")
        assertTrue(StudyJudge.judge(near, 105)!!.right)
        assertFalse(StudyJudge.judge(near, 106)!!.right)
    }

    @Test
    fun anOrderAndPairsAreRightWhole() {
        val order = item("""{"text": "?", "answer": ["a", "b", "c"], "field": {"type": "CHOICE", "config": {"ordered": true, "options": [{"value": "c"}, {"value": "a"}, {"value": "b"}]}}}""")
        assertEquals(Form.ORDER, order.form)
        assertTrue(StudyJudge.judge(order, listOf("a", "b", "c"))!!.right)
        assertFalse(StudyJudge.judge(order, listOf("a", "c", "b"))!!.right)
        val pairs = item("""{"text": "?", "pairs": [{"left": "Paris", "right": "France"}, {"left": "Rome", "right": "Italy"}], "extra_right": ["Spain"]}""")
        assertTrue(StudyJudge.judge(pairs, listOf("France", "Italy"))!!.right)
        assertFalse(StudyJudge.judge(pairs, listOf("Italy", "France"))!!.right)
        assertFalse("a left one without its right one", StudyJudge.answered(pairs, listOf("France", "")))
    }

    @Test
    fun thePersonAloneRatesWhatIsRecalledOrWrittenFreely() {
        assertNull(StudyJudge.judge(item("""{"text": "?", "back": {"text": "!"}}"""), null))
        assertNull(StudyJudge.judge(item("""{"text": "?", "answer": "A model", "field": {"type": "TEXT", "config": {"length": "LONG"}}}"""), "mine"))
    }

    @Test
    fun whatIsMixedIsNeverInItsRightOrder() {
        val right = listOf("a", "b")
        repeat(20) { assertNotEquals(right, StudyJudge.shuffled(right, kotlin.random.Random(it))) }
        assertEquals(listOf("a"), StudyJudge.shuffled(listOf("a"), kotlin.random.Random(1)))
    }

    @Test
    fun aQuestionWrittenBackWithoutItsIdsFindsThemAgain() {
        fun data(vararg texts: Pair<String?, String>) = JSONObject().put("type", "questions").put("questions", JSONArray(texts.map { (id, text) ->
            JSONObject().put("text", text).put("back", JSONObject().put("text", "!")).apply { id?.let { put("id", it) } } }))
        val before = data("q1" to "One", "q2" to "Two")
        val written = StudyQuestions.completed(data(null to "Two", null to "Three"), before)
        val ids = StudyQuestions.items(written).map { it.id }
        assertEquals("q2", ids.first())
        assertNotEquals("q1", ids.last())
        assertEquals(setOf("q1") to emptySet<String>(), StudyQuestions.changes(before, written))
        assertEquals(setOf("q1"), StudyQuestions.changes(before, data("q1" to "One, corrected", "q2" to "Two")).second)
    }
}
