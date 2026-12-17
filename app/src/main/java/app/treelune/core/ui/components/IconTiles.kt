package app.treelune.core.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI

/** A pair's two cells, [first] then [second], under each other when [vertical], side by side otherwise. */
@Composable
fun IconPair(vertical: Boolean, first: @Composable () -> Unit, second: @Composable () -> Unit) {
    if (vertical) Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { first() }
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { second() }
    } else Row(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) { first() }
        Box(modifier = Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) { second() }
    }
}

/** A second cell that counts what waits: the number, or a check when nothing does (ToolTile.Second). */
@Composable
fun IconCount(count: Int) {
    if (count > 0) app.treelune.core.background.ui.OnGround { UI.Text(count.toString(), TextType.HEADING, maxLines = 1) }
    else app.treelune.core.background.ui.OnIcon { UI.Icon("check") }
}
