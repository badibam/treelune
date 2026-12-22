package app.treelune.tools.sequence.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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

/**
 * What « What to play? » and « Which program? » list: [rows] in their order, each with its detail
 * and when it was played last, [lastPlayed] marked as the one played last of all. A touch never
 * starts: [onTouch] opens the row's own window.
 */
@Composable
internal fun LaunchList(rows: List<LaunchRow>, lastPlayed: String?, list: LazyListState, s: StringsContext, onTouch: (String) -> Unit) {
    val context = LocalContext.current
    LazyColumn(state = list) {
        itemsIndexed(rows, key = { _, row -> row.id }) { _, row ->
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
