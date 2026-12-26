package app.treelune.tools.study.ui

import androidx.compose.runtime.mutableStateMapOf
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.strings.Strings
import app.treelune.core.utils.JsonUtils
import app.treelune.tools.study.Fsrs
import app.treelune.tools.study.StudyDeck
import app.treelune.tools.study.StudyDue
import app.treelune.tools.study.StudyDue.CardKey
import app.treelune.tools.study.StudyJournal
import app.treelune.tools.study.StudyJudge
import app.treelune.tools.study.StudyQuestions
import app.treelune.tools.study.StudyService
import app.treelune.tools.study.StudySession
import org.json.JSONObject

/**
 * A session as its screen keeps it: the session, its cards as study.due gave them at its launch,
 * the one shown and the answer being given to it.
 *
 * Corrected after each card, the card shown is asked then turned. Corrected at the end
 * ([options]), every card is asked first, each answer kept here ([answers]), then each card
 * answered is shown corrected, for its rating; one left without an answer writes nothing.
 *
 * Pure: each step gives the next state.
 *
 * @property total How many cards the session was launched with, those reported since left out
 * @property turned Whether the card shown is corrected
 * @property answer The answer given to the card shown
 * @property claimed Whether the person said they were right though the app judged the answer wrong
 * @property correcting Whether a session corrected at its end has come to its corrections
 * @property manual Whether the tool's rhythm is manual: each card is asked once, a failed one not coming back, and rated failed or passed alone
 * @property seed What the order of the options it draws depends on, the same as long as the session lasts
 */
data class SessionState(
    val cards: Map<CardKey, Asked>,
    val session: StudySession,
    val shown: CardKey?,
    val total: Int,
    val options: Options,
    val startedAt: Long,
    val seed: Long,
    val manual: Boolean = false,
    val turned: Boolean = false,
    val answer: Any? = null,
    val claimed: Boolean = false,
    val answers: Map<CardKey, Any?> = emptyMap(),
    val correcting: Boolean = false,
    val endedAt: Long? = null,
    val rated: Map<CardKey, Fsrs.Rating> = emptyMap()
) {
    /** How a session goes: its correction after each card or at the end, its time shown or not. */
    data class Options(val atEnd: Boolean = false, val timed: Boolean = false)

    /** What a card asks: a line's two faces, or a question written here. */
    sealed interface Asked {
        val new: Boolean

        /** The values of each face's fields, by path, in their order; the first is the question or the answer. */
        data class Line(override val new: Boolean, val front: List<Pair<String, Any?>>, val back: List<Pair<String, Any?>>) : Asked

        data class Question(override val new: Boolean, val name: String?, val data: JSONObject, val item: StudyQuestions.Item) : Asked
    }

    val asked: Asked? get() = shown?.let { cards[it] }

    /** What the app says of the answer to the card shown; null when the person rates themself. */
    val verdict: StudyJudge.Verdict? get() = (asked as? Asked.Question)?.let { StudyJudge.judge(it.item, answer) }

    val over: Boolean get() = session.over

    /** The score: the points won, and over how many cards the app judged; null when it judged none. */
    val score: Pair<Double, Int>? get() {
        val judged = if (options.atEnd) cards.values.count { it is Asked.Question && it.item.form.judged } else session.points.size
        return if (judged == 0) null else session.points.values.sum() to judged
    }

    /** How many cards were passed, and out of how many the session has. */
    val passed: Pair<Int, Int> get() = rated.values.count { it != Fsrs.Rating.AGAIN } to total

    private fun showing(session: StudySession, now: Long): SessionState =
        copy(session = session, shown = session.next(now), turned = false, answer = null, claimed = false, endedAt = if (session.over) endedAt ?: now else null)

    /** The session going on to a card asked at its end, with the answer it was given. */
    private fun correctingNext(session: StudySession, now: Long): SessionState = session.next(now).let { next ->
        copy(session = session, shown = next, turned = next != null, answer = next?.let { answers[it] }, claimed = false)
    }

    private fun goingOn(session: StudySession, now: Long): SessionState = if (correcting) correctingNext(session, now) else showing(session, now)

    fun answering(value: Any?): SessionState = copy(answer = value)

    fun corrected(): SessionState = copy(turned = true)

    fun claiming(): SessionState = copy(claimed = true)

    /** Corrected at its end: the card shown left with its answer, or without any when [skipped], for the next one, then for the corrections. */
    fun asked(skipped: Boolean, now: Long): SessionState {
        val card = shown ?: return this
        val kept = if (skipped) answers else answers + (card to answer)
        // Asked once, in order: passed here without a word to the journal
        val left = session.copy(waiting = session.waiting.drop(1))
        if (!left.over) return copy(answers = kept).showing(left, now)
        val toCorrect = cards.keys.filter { it in kept }
        return copy(answers = kept, correcting = true, endedAt = now).correctingNext(StudySession.of(toCorrect, comesBack = false), now)
    }

    /** The card shown rated [rating], its answer written. */
    fun rated(rating: Fsrs.Rating, worth: Double?, now: Long): SessionState {
        val card = shown ?: return this
        return copy(rated = rated + (card to rating)).goingOn(session.rated(card, rating, now, worth), now)
    }

    /** The card shown reported: out of the session, its answer not written. */
    fun reported(now: Long): SessionState {
        val card = shown ?: return this
        return copy(cards = cards - card, total = total - 1, answers = answers - card, rated = rated - card).goingOn(
            if (options.atEnd && !correcting) session.copy(waiting = session.waiting.drop(1)) else session.without(card), now)
            .let { next -> if (options.atEnd && !correcting && next.over) copy(cards = cards - card, total = total - 1).toCorrections(now) else next }
    }

    /** Every card asked: its corrections begin. */
    private fun toCorrections(now: Long): SessionState =
        copy(correcting = true, endedAt = now).correctingNext(StudySession.of(cards.keys.filter { it in answers }, comesBack = false), now)

    /** The last rating taken back, its card shown again as it was before being answered. */
    fun undone(): Pair<SessionState, CardKey>? {
        val undone = session.undone() ?: return null
        return copy(session = undone.session, shown = undone.card, turned = correcting, answer = if (correcting) answers[undone.card] else null, claimed = false,
            endedAt = if (correcting) endedAt else null,
            // Rated once, it is no more; failed before in the session, it still is
            rated = if (undone.session.history.any { it.card == undone.card }) rated else rated - undone.card) to undone.card
    }

    companion object {
        /** A session launched over the cards study.due answered. */
        fun started(data: Map<String, Any?>?, options: Options, now: Long): SessionState {
            val cards = (data?.get("cards") as? List<*>).orEmpty().map { it as Map<*, *> }.associate { card ->
                // study.due says why each card comes (StudyDue.Kind, lowercased)
                val new = card["kind"] == StudyDue.Kind.NEW.name.lowercase()
                val line = card[StudyJournal.SOURCE_ENTRY] as? String
                if (line != null) {
                    fun face(side: Any?) = (side as List<*>).map { it as Map<*, *> }.map { it["field"] as String to it["value"] }
                    CardKey(line, card[StudyJournal.DIRECTION] as String) to Asked.Line(new, face(card["front"]), face(card["back"]))
                } else {
                    val id = card[StudyJournal.ITEM] as String
                    val asked = JsonUtils.toJSONObject((card["data"] as Map<*, *>).entries.associate { it.key.toString() to it.value })
                    CardKey(card[StudyService.ENTRY] as String, id) to Asked.Question(new, card["name"] as? String, asked, StudyQuestions.items(asked).first { it.id == id })
                }
            }
            val manual = data?.get(StudyDeck.RHYTHM) == StudyDeck.MANUAL
            val session = StudySession.of(cards.keys.toList(), comesBack = !options.atEnd && !manual)
            return SessionState(cards, session, session.next(now), cards.size, options, now, seed = now, manual = manual)
        }
    }
}

/**
 * The sessions under way, one a tool at most, kept while the app lives: a screen turned or left for
 * another finds its session as it stood. Not saved beyond: every answer rated is already written.
 */
object StudySessions {
    val running = mutableStateMapOf<String, SessionState>()

    /**
     * A session of the Study tool [toolId] started over [choice], its cards read now by [rule]:
     * null once it runs, else why it does not, to say (nothing to review, or a refusal).
     */
    suspend fun start(context: android.content.Context, toolId: String, choice: StudyDeck.Scope, rule: StudyDue.Rule = StudyDue.Rule.DUE, count: Int? = null,
                      options: SessionState.Options = SessionState.Options()): String? {
        val s = Strings.`for`(tool = "study", context = context)
        val result = Coordinator(context).processUserAction("study.due", mapOf("tool_instance_id" to toolId, "rule" to rule.name) +
            (count?.let { mapOf("count" to it) } ?: emptyMap()) + JsonUtils.toMap(choice.toJson()))
        if (!result.isSuccess) return result.error ?: s.shared("message_error_simple")
        val started = SessionState.started(result.data, options, System.currentTimeMillis())
        if (started.over) return s.tool(if (started.manual) "session_nothing_manual" else "session_nothing")
        running[toolId] = started
        return null
    }
}
