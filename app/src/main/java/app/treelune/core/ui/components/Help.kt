package app.treelune.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.ButtonDisplay
import app.treelune.core.ui.Size
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI

/**
 * [content] with its [help] (docs/UI.md, « Help »): a « ? » at its right, whose touch unfolds the
 * text under it and folds it back; a help always shown is under it without a button. Without help,
 * [content] alone.
 */
@Composable
fun WithHelp(help: SettingNode.Help?, content: @Composable () -> Unit) {
    if (help == null) return content()
    var open by rememberSaveable(help.text) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        if (help.shown) content()
        else Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.S), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f)) { content() }
            UI.ActionButton(action = ButtonAction.HELP, display = ButtonDisplay.ICON, size = Size.S, active = open, onClick = { open = !open })
        }
        if (help.shown || open) UI.Text(help.text, TextType.CAPTION, selectable = true)
    }
}
