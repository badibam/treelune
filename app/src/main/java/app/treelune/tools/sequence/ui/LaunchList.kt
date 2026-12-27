package app.treelune.tools.sequence.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.treelune.core.strings.StringsContext
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.utils.DateTimeFormatter

/**
 * One thing « Start » offers to choose, a medium's entry or a program.
 *
 * @property detail What is shown under its name, on one line; null for nothing
 * @property playedAt When this tool played it last; null for never
 * @property missing Its medium is not on the phone: it keeps its place, touchable, in the
 *   secondary style every theme draws, its icon saying it without colour
 */
internal data class LaunchRow(val id: String, val name: String, val detail: String?, val playedAt: Long?, val missing: Boolean = false)

/** A line of the list: a group's title, or the thing offered at [row]. */
internal sealed interface LaunchLine {
    data class Title(val text: String) : LaunchLine
    data class Offered(val row: Int) : LaunchLine
}

/** The lines of [count] things offered, under a title each time [titles], one per thing, changes; without titles, the things alone. */
internal fun launchLines(count: Int, titles: List<String>?): List<LaunchLine> = (0 until count).flatMap { row ->
    val title = titles?.get(row)?.takeIf { row == 0 || it != titles[row - 1] }
    listOfNotNull(title?.let { LaunchLine.Title(it) }, LaunchLine.Offered(row))
}

/**
 * Which of the things offered, by their places in [ids], the list keeps: all of them, or with
 * [presentOnly] those not known to be [absent] from the phone, one not tested yet among them.
 */
internal fun launchKept(ids: List<String>, absent: Set<String>, presentOnly: Boolean): List<Int> =
    ids.indices.filter { !presentOnly || ids[it] !in absent }

/** The line the list opens at to show [row] first, its group's title with it when it is the group's first; the top without it. */
internal fun List<LaunchLine>.openedAt(row: Int): Int {
    val line = indexOf(LaunchLine.Offered(row)).takeIf { it >= 0 } ?: return 0
    return if (line > 0 && this[line - 1] is LaunchLine.Title) line - 1 else line
}

/** The thing offered at [line] or, for a title, right under it; the last one past the end. */
internal fun List<LaunchLine>.rowAt(line: Int): Int =
    drop(line.coerceIn(0, lastIndex)).firstNotNullOf { (it as? LaunchLine.Offered)?.row }

/**
 * What « What to play? » and « Which program? » list: [rows] in their order, each with its detail
 * and when it was played last, on [lines], under their groups' titles when they are grouped, [lastPlayed] marked as the one played last of all. A touch never
 * starts: [onTouch] opens the row's own window.
 */
@Composable
internal fun LaunchList(rows: List<LaunchRow>, lines: List<LaunchLine>, lastPlayed: String?, list: LazyListState, s: StringsContext, onTouch: (String) -> Unit) {
    val context = LocalContext.current
    LazyColumn(state = list) {
        itemsIndexed(lines, key = { index, line -> if (line is LaunchLine.Offered) "row " + rows[line.row].id else "title $index" }) { _, line ->
            if (line is LaunchLine.Title) {
                Box(modifier = Modifier.padding(top = UI.Space.M)) { UI.Text(line.text, TextType.SUBTITLE) }
                return@itemsIndexed
            }
            val row = rows[(line as LaunchLine.Offered).row]
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onTouch(row.id) }.padding(vertical = UI.Space.S),
                horizontalArrangement = Arrangement.spacedBy(UI.Space.S),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (row.missing) UI.Icon("unlink", size = 20.dp)
                Column(modifier = Modifier.weight(1f)) {
                    UI.Text(row.name, if (row.missing) TextType.CAPTION else TextType.BODY)
                    if (row.missing) UI.Text(s.tool("launch_media_not_found"), TextType.CAPTION)
                    row.detail?.let { UI.Text(it, TextType.CAPTION) }
                    row.playedAt?.let { at ->
                        UI.Text(s.tool(if (row.id == lastPlayed) "launch_media_last" else "launch_media_played").format(DateTimeFormatter.formatForDisplay(at, context)), TextType.CAPTION)
                    }
                }
            }
        }
    }
}
