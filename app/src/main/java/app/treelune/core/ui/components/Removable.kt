package app.treelune.core.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.treelune.core.ui.ButtonAction
import app.treelune.core.ui.StatusColor
import app.treelune.core.ui.UI
import app.treelune.core.ui.label
import app.treelune.core.ui.sound.signal
import app.treelune.core.ui.sound.rememberUISound

/**
 * The cross that takes a line out of what is being edited, or empties a field, without asking
 * (docs/UI.md, « RemoveMark »): red, without a frame, as the « ? » of a help. What asks before it
 * deletes is a button, UI.ActionButton(DELETE).
 */
@Composable
fun RemoveMark(onRemove: () -> Unit) {
    val sound = rememberUISound()
    Box(
        modifier = Modifier.size(width = 36.dp, height = 44.dp)
            .clickable(role = Role.Button) { ButtonAction.DELETE.signal()?.let(sound); onRemove() },
        contentAlignment = Alignment.Center
    ) {
        UI.Icon(ButtonAction.DELETE.iconName, size = 20.dp, contentDescription = ButtonAction.DELETE.label(), tint = UI.statusColor(StatusColor.ERROR))
    }
}

/**
 * [content], a line of a list, with its [RemoveMark] outside it, on its right; [content] alone
 * without [onRemove]. [top], the cross at the height of its first line, where it is unfolded.
 */
@Composable
fun Removable(onRemove: (() -> Unit)?, top: Boolean = false, content: @Composable () -> Unit) {
    if (onRemove == null) return content()
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(UI.Space.XS), verticalAlignment = if (top) Alignment.Top else Alignment.CenterVertically) {
        Box(modifier = Modifier.weight(1f)) { content() }
        RemoveMark(onRemove)
    }
}
