package app.treelune.tools.statistics.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.CardType
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.tools.statistics.Answers
import app.treelune.tools.statistics.Question

internal fun maps(value: Any?): List<Map<*, *>> = (value as? List<*>).orEmpty().filterIsInstance<Map<*, *>>()

/** A line of a table: what it is, its value and, when there is one, a count. */
@Composable
internal fun TableLine(label: String, value: String, count: String? = null) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UI.Space.M), verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.weight(1f)) { UI.Text(label, TextType.BODY) }
        UI.Text(value, TextType.STRONG)
        count?.let { UI.Text(it, TextType.CAPTION) }
    }
}

/** A line that opens something, with what it says at once under its label. */
@Composable
internal fun OpeningLine(label: String, text: String?, onTouch: () -> Unit) {
    UI.Card(type = CardType.DEFAULT) {
        Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onTouch).padding(UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
            UI.Text(label, TextType.BODY)
            text?.let { UI.Text(it, TextType.CAPTION) }
        }
    }
}

@Composable
private fun Framed(content: @Composable () -> Unit) {
    UI.Card(type = CardType.DEFAULT) { Column(modifier = Modifier.fillMaxWidth().padding(UI.Space.M), verticalArrangement = Arrangement.spacedBy(UI.Space.S)) { content() } }
}

/**
 * The answer to a question, as the tool's service gives it: fixed texts around the names and the
 * values, the same for every question of a type.
 *
 * @param onLink For what goes with one of the data, the link of a line touched: its data and its lag
 */
@Composable
internal fun AnswerView(answer: Map<*, *>, s: StringsContext, onLink: ((String, Int, List<String>) -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.M)) {
        when (answer[Answers.TYPE]) {
            Question.SUMMARY -> Summary(answer, s)
            Question.AROUND -> Around(answer, s, onLink)
            Question.EXPERIMENT -> Experiment(answer, s)
            else -> Link(answer, s)
        }
        lines(answer, s)?.let { UI.Text(it, TextType.CAPTION) }
    }
}

/** How many lines the answer is of, and how many are left out for want of a value. */
private fun lines(answer: Map<*, *>, s: StringsContext): String? {
    val used = (answer[Answers.LINES] as? Number)?.toInt() ?: return null
    val without = (answer["without_value"] as? Number)?.toInt() ?: 0
    return s.tool("lines_used").format(used) + if (without > 0) " " + s.tool("lines_without").format(without) else ""
}

@Composable
private fun Summary(answer: Map<*, *>, s: StringsContext) {
    val shares = maps(answer[Answers.SHARES])
    when {
        answer[Answers.LINES] == 0 -> UI.Text(s.tool("no_value"), TextType.BODY)
        shares.isNotEmpty() -> Framed { shares.forEach { share -> TableLine(share[Answers.LABEL].toString(), share[Answers.VALUE].toString(), s.tool("lines_count").format(share[Answers.LINES])); UI.Gauge((share[Answers.SHARE] as Number).toFloat()) } }
        else -> {
            Framed {
                listOf("mean", "median").forEach { TableLine(s.tool("summary_$it"), answer[it].toString()) }
                (answer["middle_half"] as? List<*>)?.let { TableLine(s.tool("summary_middle_half"), s.tool("between").format(it[0], it[1])) }
                listOf("smallest", "largest").forEach { TableLine(s.tool("summary_$it"), answer[it].toString()) }
            }
            maps(answer[Answers.BARS]).takeIf { it.isNotEmpty() }?.let { Histogram(it) }
        }
    }
}

@Composable
private fun Groups(answer: Map<*, *>, s: StringsContext) {
    val groups = maps(answer[Answers.GROUPS])
    if (groups.isNotEmpty()) Framed { groups.forEach { group -> TableLine(group[Answers.LABEL].toString(), group["mean"].toString(), s.tool("lines_count").format(group[Answers.LINES])) } }
}

/** The gap or the slope, the word, and what chance gives under them. */
@Composable
private fun Judged(answer: Map<*, *>, s: StringsContext) {
    answer[Answers.GAP]?.let { UI.Text(s.tool("short_gap").format(it), TextType.SUBTITLE) }
    answer[Answers.SLOPE]?.let { UI.Text(s.tool("short_slope").format(it), TextType.SUBTITLE) }
    answer[Answers.WORD]?.let { UI.Text(it.toString(), TextType.STRONG) }
    answer[Answers.CHANCE]?.let { UI.Text(it.toString(), TextType.BODY) }
}

@Composable
private fun Link(answer: Map<*, *>, s: StringsContext) {
    if (answer[Answers.LINES] == 0) { UI.Text(s.tool("link_no_line"), TextType.BODY); return }
    Groups(answer, s)
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) { Judged(answer, s) }
    answer["found_among_links"]?.let { UI.Text(s.tool("found_among_links").format(it), TextType.CAPTION) }
    (answer[Answers.CONTEXT] as? Map<*, *>)?.let { equal ->
        Framed {
            UI.Text(s.tool("at_equal").format(equal["name"]), TextType.STRONG)
            if (equal["nothing_to_compare"] == true) UI.Text(s.tool("at_equal_nothing").format(equal["name"]), TextType.BODY) else Judged(equal, s)
        }
    }
    (answer[Answers.DRAWING] as? Map<*, *>)?.let { LinkDrawing(it) }
    answer[Answers.PROOF]?.let { UI.Text(s.tool("proof_$it"), TextType.CAPTION) }
}

@Composable
private fun Around(answer: Map<*, *>, s: StringsContext, onLink: ((String, Int, List<String>) -> Unit)?) {
    val links = maps(answer["links"])
    if (links.isEmpty()) UI.Text(s.tool("around_nothing"), TextType.BODY)
    else UI.Text(s.tool("around_explained").format(answer["links_tried"]), TextType.CAPTION)
    links.forEach { link ->
        val size = link[Answers.GAP]?.let { s.tool("short_gap").format(it) } ?: link[Answers.SLOPE]?.let { s.tool("short_slope").format(it) }
        OpeningLine(link[Answers.LABEL].toString(), listOfNotNull(link["strength_word"], size, link[Answers.WORD]).joinToString(" · ")) {
            onLink?.invoke(link[Question.A].toString(), (link[Question.LAG] as Number).toInt(), (answer[Question.AMONG] as? List<*>).orEmpty().map { it.toString() })
        }
    }
    (answer["nothing_to_compare"] as? List<*>)?.takeIf { it.isNotEmpty() }?.let { UI.Text(s.tool("around_left_out").format(it.joinToString(", ")), TextType.CAPTION) }
}

@Composable
private fun Experiment(answer: Map<*, *>, s: StringsContext) {
    if (answer["status"] == app.treelune.tools.statistics.StatisticsToolType.DONE) {
        Groups(answer, s)
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) { Judged(answer, s) }
        if (answer[Answers.CLEAR] == false) UI.Text(s.tool("verdict_unclear"), TextType.BODY)
        (answer[Answers.DRAWING] as? Map<*, *>)?.let { LinkDrawing(it) }
        UI.Text(s.tool("proof_drawn"), TextType.CAPTION)
    } else {
        UI.Text(answer[Answers.SHORT].toString(), TextType.SUBTITLE)
        if (answer["status"] != app.treelune.tools.statistics.StatisticsToolType.ABANDONED) UI.Text(s.tool("experiment_going"), TextType.CAPTION)
    }
    (answer["followed"] as? Map<*, *>)?.let { followed ->
        UI.Text(followed[Answers.VALUE].toString(), TextType.BODY)
        if (followed["low"] == true) UI.Text(s.tool("followed_low"), TextType.WARNING)
    }
    maps(answer["elements"]).takeIf { it.isNotEmpty() }?.let { elements -> Framed { elements.forEach { TableLine(it["name"].toString(), it[Answers.LABEL].toString()) } } }
}
