package app.treelune.tools.study.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.ToolFields
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.themes.TagColor
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonType
import app.treelune.core.ui.CardType
import app.treelune.core.ui.ComponentState
import app.treelune.core.ui.DialogType
import app.treelune.core.ui.Duration
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.components.ButtonRow
import app.treelune.core.ui.pageScroll
import app.treelune.tools.study.Fsrs
import app.treelune.tools.study.StudyDeck
import app.treelune.tools.study.StudyDue
import app.treelune.tools.study.StudyJournal
import app.treelune.tools.study.StudyJudge
import app.treelune.tools.study.StudyQuestions.Form
import app.treelune.tools.study.StudyService
import kotlinx.coroutines.launch
import org.json.JSONObject

/** The forms whose answer is typed: a slip of the finger makes a right one wrong. */
private val TYPED = setOf(Form.SHORT_TEXT, Form.NUMBER, Form.HOLE, Form.COVER)

/**
 * A session under way (docs/TOOLS.md, « Study »): a card asked, marked « New » when it was never
 * answered before, then corrected, with its ratings. Each rating is written at once (study.review);
 * undoing goes back to the card before, its answer taken out. « Report » sets a card aside, its
 * answer not counted. Leaving stops the session where it stands: a failed card not passed again
 * stays due. In the manual rhythm a card is failed or passed, nothing between: the app writes what
 * it judged, the person says which of the two when they judge themself.
 *
 * @param onChange The session's next state
 */
@Composable
fun StudySessionView(toolInstanceId: String, toolName: String, config: JSONObject, state: SessionState, onChange: (SessionState) -> Unit, onLeave: () -> Unit) {
    val context = LocalContext.current
    val coordinator = remember { Coordinator(context) }
    val scope = rememberCoroutineScope()
    val s = remember { Strings.`for`(tool = "study", context = context) }
    // A write on its way: the buttons wait for it
    var busy by remember { mutableStateOf(false) }
    var reporting by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    // Whether the answer claimed right is accepted from now on
    var accepting by rememberSaveable(state.shown.toString()) { mutableStateOf(false) }

    // The source's fields, which each value of a line is shown by; none for the questions written here
    val lines = StudyDeck.readsLines(config)
    val sourceId = config.optJSONObject(StudyDeck.SOURCE)?.optJSONObject("target")?.optString("id")
    var fields by remember { mutableStateOf<Map<String, FieldDefinition>?>(if (lines) null else emptyMap()) }
    LaunchedEffect(sourceId) {
        if (!lines) return@LaunchedEffect
        fields = try { ToolFields.filterable(sourceId ?: return@LaunchedEffect, context, s) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: IllegalStateException) {
            UI.Toast(e.message ?: s.shared("message_error_simple"), Duration.LONG)
            null
        }
    }

    /** [operation] run on [card] with [params], then [done] with what it answered; its refusal said otherwise. */
    fun act(operation: String, card: StudyDue.CardKey, params: Map<String, Any?> = emptyMap(), done: (Map<String, Any?>) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            val designated = if (lines) mapOf(StudyJournal.SOURCE_ENTRY to card.thing, StudyJournal.DIRECTION to card.part)
                else mapOf(StudyService.ENTRY to card.thing, StudyJournal.ITEM to card.part)
            val result = coordinator.processUserAction("study.$operation", mapOf("tool_instance_id" to toolInstanceId) + designated + params)
            busy = false
            if (result.isSuccess) done(result.data.orEmpty()) else UI.Toast(result.error ?: s.shared("message_error_simple"), Duration.LONG)
        }
    }

    val shown = state.shown
    val question = state.asked as? SessionState.Asked.Question
    val verdict = state.verdict
    val right = verdict?.let { it.right || state.claimed }

    fun rate(rating: Fsrs.Rating) {
        val card = shown ?: return
        val params = buildMap {
            state.answer?.let { put(StudyJournal.ANSWER, it) }
            put(StudyJournal.RATING, rating.name)
            if (state.claimed) put("was_right", true)
        }
        fun write() = act("review", card, params) { data -> onChange(state.rated(rating, (data["points"] as? Number)?.toDouble(), System.currentTimeMillis())) }
        // Accepted first: the correction and the answer it goes with are two writes, in this order
        if (state.claimed && accepting) act("accept", card, mapOf(StudyJournal.ANSWER to state.answer)) { write() } else write()
    }

    fun undo() {
        val (before, card) = state.undone() ?: return
        act("undo", card) { onChange(before) }
    }

    fun leave() { if (state.options.atEnd && !state.over && state.answers.isNotEmpty()) leaving = true else onLeave() }
    androidx.activity.compose.BackHandler { leave() }

    Column(
        modifier = Modifier.fillMaxSize().padding(vertical = UI.Space.L).pageScroll(),
        verticalArrangement = Arrangement.spacedBy(UI.Space.L)
    ) {
        UI.PageHeader(title = toolName, subtitle = progress(state, s), leftButton = ButtonAction.BACK, onLeftClick = { leave() })
        if (state.options.timed) Elapsed(state, s)
        val known = fields
        val asked = state.asked
        when {
            state.over || shown == null || asked == null -> Over(state, s, onLeave) { if (!busy) undo() }
            known == null -> UI.LoadingIndicator()
            else -> {
                // A line, and a question with nothing to fill in, turns by its button alone: a touch on the card is for what it holds, a hidden passage among them
                val recall = question == null || question.item.form == Form.RECALL
                UI.Card(type = CardType.DEFAULT) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(UI.Space.L),
                        verticalArrangement = Arrangement.spacedBy(UI.Space.M),
                        horizontalAlignment = if (asked is SessionState.Asked.Line) Alignment.CenterHorizontally else Alignment.Start
                    ) {
                        // A card never answered before this session says so, failed and back again included
                        if (asked.new) UI.Tag(s.tool("session_new"), TagColor.BLUE)
                        when (asked) {
                            is SessionState.Asked.Line -> {
                                Face(asked.front, known, s)
                                if (state.turned) {
                                    UI.Divider()
                                    Face(asked.back, known, s)
                                }
                            }
                            is SessionState.Asked.Question -> if (state.turned) QuestionCorrected(asked, state.answer, right, s)
                                // Each card its own inputs: what one holds never shows in the next
                                else androidx.compose.runtime.key(shown, state.session.history.size) { QuestionAsked(asked, state.answer, state.seed, s) { onChange(state.answering(it)) } }
                        }
                        if (recall && !state.turned && state.options.atEnd) UI.Text(s.tool("session_recall_later"), TextType.CAPTION)
                    }
                }
                if (!state.turned) Asking(state, recall, s, onChange)
                else {
                    if (right == false) ButtonRow {
                        UI.Button(type = ButtonType.PRIMARY, onClick = { rate(Fsrs.Rating.AGAIN) }) { UI.Text(s.tool("session_go_on"), TextType.LABEL) }
                        if (question?.item?.form in TYPED) UI.Button(type = ButtonType.DEFAULT, onClick = { onChange(state.claiming()) }) { UI.Text(s.tool("session_claim"), TextType.LABEL) }
                    } else {
                        if (state.claimed && question?.item?.form != Form.NUMBER) UI.Checkbox(accepting, { accepting = it }, s.tool("session_accept"))
                        when {
                            !state.manual -> {
                                UI.Text(s.tool(if (right == true) "session_rate_right" else "session_rate"), TextType.CAPTION)
                                Ratings(withAgain = right == null, s = s) { rate(it) }
                            }
                            right == true -> ButtonRow { UI.Button(type = ButtonType.PRIMARY, onClick = { rate(Fsrs.Rating.GOOD) }) { UI.Text(s.tool("session_go_on"), TextType.LABEL) } }
                            else -> {
                                UI.Text(s.tool("session_rate_manual"), TextType.CAPTION)
                                ButtonRow {
                                    UI.Button(type = ButtonType.DANGER, onClick = { rate(Fsrs.Rating.AGAIN) }) { UI.Text(s.tool("rate_failed"), TextType.LABEL) }
                                    UI.Button(type = ButtonType.PRIMARY, onClick = { rate(Fsrs.Rating.GOOD) }) { UI.Text(s.tool("rate_passed"), TextType.LABEL) }
                                }
                            }
                        }
                    }
                }
                ButtonRow {
                    if (state.session.history.isNotEmpty()) UI.Button(type = ButtonType.DEFAULT, onClick = { undo() }) { UI.Text(s.tool("action_undo"), TextType.LABEL) }
                    UI.Button(type = ButtonType.DEFAULT, onClick = { reporting = true }) { UI.Text(s.tool("action_report"), TextType.LABEL) }
                }
            }
        }
    }

    if (reporting && shown != null) {
        var note by rememberSaveable { mutableStateOf("") }
        UI.Dialog(type = DialogType.CONFIRM, onCancel = { reporting = false }, onConfirm = {
            reporting = false
            act("report", shown, mapOf(StudyJournal.NOTE to note)) { onChange(state.reported(System.currentTimeMillis())) }
        }) {
            Column(verticalArrangement = Arrangement.spacedBy(UI.Space.S)) {
                UI.Text(s.tool("report_title"), TextType.SUBTITLE)
                UI.Text(s.tool("report_explained"), TextType.BODY)
                UI.FormField(s.tool("report_note"), note, { note = it }, app.treelune.core.ui.FieldType.TEXT_LONG, required = false)
            }
        }
    }
    if (leaving) UI.Dialog(type = DialogType.CONFIRM, onCancel = { leaving = false }, onConfirm = { leaving = false; onLeave() }) {
        UI.Text(s.tool("session_leave_unrated"), TextType.BODY)
    }
}

/** Where the session stands: how many cards are passed, or which one is asked, then corrected, in one corrected at its end. */
private fun progress(state: SessionState, s: StringsContext): String = when {
    !state.options.atEnd -> s.tool("session_progress").format(state.session.done, state.total)
    state.correcting -> s.tool("session_correcting").format(state.session.done, state.answers.size)
    else -> s.tool("session_progress").format(state.total - state.session.waiting.size, state.total)
}

/** What a card being asked may be done with: corrected, or left for the next one when the correction comes at the end. */
@Composable
private fun Asking(state: SessionState, recall: Boolean, s: StringsContext, onChange: (SessionState) -> Unit) {
    val question = state.asked as? SessionState.Asked.Question
    // A free answer may be given in one's head alone
    val ready = recall || question?.item?.form == Form.FREE_TEXT || question != null && StudyJudge.answered(question.item, state.answer)
    ButtonRow {
        if (!state.options.atEnd) UI.Button(type = ButtonType.PRIMARY, state = if (ready) ComponentState.NORMAL else ComponentState.DISABLED, onClick = { onChange(state.corrected()) }) {
            UI.Text(s.tool(if (recall) "session_show" else "session_check"), TextType.LABEL)
        } else {
            UI.Button(type = ButtonType.PRIMARY, state = if (ready) ComponentState.NORMAL else ComponentState.DISABLED, onClick = { onChange(state.asked(skipped = false, now = System.currentTimeMillis())) }) { UI.Text(s.tool("session_next"), TextType.LABEL) }
            UI.Button(type = ButtonType.DEFAULT, onClick = { onChange(state.asked(skipped = true, now = System.currentTimeMillis())) }) { UI.Text(s.tool("session_skip"), TextType.LABEL) }
        }
    }
}

@Composable
private fun Ratings(withAgain: Boolean, s: StringsContext, onRate: (Fsrs.Rating) -> Unit) = ButtonRow {
    if (withAgain) UI.Button(type = ButtonType.DANGER, onClick = { onRate(Fsrs.Rating.AGAIN) }) { UI.Text(s.tool("rating_again"), TextType.LABEL) }
    UI.Button(type = ButtonType.SECONDARY, onClick = { onRate(Fsrs.Rating.HARD) }) { UI.Text(s.tool("rating_hard"), TextType.LABEL) }
    UI.Button(type = ButtonType.PRIMARY, onClick = { onRate(Fsrs.Rating.GOOD) }) { UI.Text(s.tool("rating_good"), TextType.LABEL) }
    UI.Button(type = ButtonType.TERTIARY, onClick = { onRate(Fsrs.Rating.EASY) }) { UI.Text(s.tool("rating_easy"), TextType.LABEL) }
}

/** The time since the session began, stopped once its last card is answered. */
@Composable
private fun Elapsed(state: SessionState, s: StringsContext) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.endedAt) {
        while (state.endedAt == null) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(1000)
        }
    }
    val seconds = ((state.endedAt ?: now) - state.startedAt).coerceAtLeast(0) / 1000
    val text = if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)
    UI.Text(s.tool("session_time").format(text), TextType.CAPTION)
}

/**
 * The session's end: its score, when the app judged some of its cards, and how many were reviewed,
 * the new ones apart; in the manual rhythm, how many were passed out of all it asked.
 */
@Composable
private fun Over(state: SessionState, s: StringsContext, onLeave: () -> Unit, onUndo: () -> Unit) {
    if (state.manual && state.rated.isNotEmpty()) state.passed.let { (passed, over) ->
        UI.Text(s.tool(if (passed < 2) "count_passed_singular" else "count_passed_plural").format(passed, over), TextType.TITLE)
    } else state.score?.let { (points, over) ->
        val shown = java.math.BigDecimal(points).setScale(1, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
            .replace('.', java.text.DecimalFormatSymbols.getInstance(app.treelune.core.utils.LocaleUtils.getAppLocale()).decimalSeparator)
        UI.Text(s.tool("session_score").format(shown, over), TextType.TITLE)
    }
    if (!state.manual || state.rated.isEmpty()) UI.Text(overText(state, s), TextType.BODY)
    ButtonRow {
        UI.Button(type = ButtonType.PRIMARY, onClick = onLeave) { UI.Text(s.tool("session_back"), TextType.LABEL) }
        if (state.session.history.isNotEmpty()) UI.Button(type = ButtonType.DEFAULT, onClick = onUndo) { UI.Text(s.tool("action_undo"), TextType.LABEL) }
    }
}

/**
 * What the session's end says: the cards rated that had been seen before, then the new ones, each
 * count left out when it is zero.
 */
private fun overText(state: SessionState, s: StringsContext): String {
    if (state.rated.isEmpty()) return s.tool("session_over_empty")
    val new = state.rated.keys.count { state.cards[it]?.new == true }
    val reviewed = state.rated.size - new
    val reviewedText = s.tool(if (reviewed == 1) "session_reviewed_singular" else "session_reviewed_plural").format(reviewed)
    val counts = when {
        new == 0 -> reviewedText
        reviewed == 0 -> s.tool(if (new == 1) "session_new_only_singular" else "session_new_only_plural").format(new)
        else -> s.tool(if (new == 1) "session_and_new_singular" else "session_and_new_plural").format(reviewedText, new)
    }
    return s.tool("session_over").format(counts)
}
