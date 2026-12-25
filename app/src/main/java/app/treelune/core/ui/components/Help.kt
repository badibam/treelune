package app.treelune.core.ui.components

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.treelune.core.fields.settings.SettingNode
import app.treelune.core.strings.Strings
import app.treelune.core.ui.StatusColor
import app.treelune.core.ui.TextType
import app.treelune.core.ui.UI
import app.treelune.core.ui.sound.UISignal
import app.treelune.core.ui.sound.rememberUISound

/**
 * [content] with its [help] (docs/UI.md, « Help »): a « ? » at its right, an icon without a
 * button's frame, whose touch unfolds the text under it and folds it back; a help always shown is under it without a button. Without help,
 * [content] alone.
 */
@Composable
fun WithHelp(help: SettingNode.Help?, content: @Composable () -> Unit) {
    if (help == null) return content()
    var open by rememberSaveable(help.text) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        if (help.shown) content()
        else Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.XS), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f)) { content() }
            HelpMark(open) { open = !open }
        }
        if (help.shown || open) UI.Text(help.text, TextType.CAPTION, selectable = true)
    }
}

/** The « ? » alone, no wider than its icon, muted until its text is [open]; the finger's target, larger, takes no room (Compose widens a touch to 48 dp). */
@Composable
private fun HelpMark(open: Boolean, onTouch: () -> Unit) {
    val context = LocalContext.current
    val sound = rememberUISound()
    Box(modifier = Modifier.clickable { sound(UISignal.TOGGLE); onTouch() }) {
        UI.Icon("circle-question-mark", size = 18.dp, contentDescription = Strings.`for`(context = context).shared("action_help"),
            tint = if (open) null else UI.statusColor(StatusColor.MUTED))
    }
}
