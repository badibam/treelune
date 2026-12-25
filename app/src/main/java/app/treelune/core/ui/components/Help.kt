package app.treelune.core.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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

/** A help looking for the title it explains: [holder], the one that took it, the first of its content. */
private class HelpSlot(val text: String, val open: Boolean, val onTouch: () -> Unit, private val held: HeldBy) {
    var holder: Any? by held::holder
}

/** Kept while its help is there, whatever is redrawn of it. */
private class HeldBy { var holder: Any? by mutableStateOf(null) }

private val LocalHelpSlot = compositionLocalOf<HelpSlot?> { null }

/**
 * [content] with its [help] (docs/UI.md, « Help »): a « ? » right after the first title in it
 * ([HelpBeside], which every input's label goes through), whose touch unfolds the text under that
 * title and folds it back; at the content's right, its text under it, where it has no title. A help
 * always shown is under the content without a « ? ». Without help, [content] alone.
 */
@Composable
fun WithHelp(help: SettingNode.Help?, content: @Composable () -> Unit) {
    // What stands in it without a help of its own does not take the one around
    if (help == null || help.shown) {
        val alone: @Composable () -> Unit = { CompositionLocalProvider(LocalHelpSlot provides null, content = content) }
        if (help == null) return alone()
        Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
            alone()
            UI.Text(help.text, TextType.CAPTION, selectable = true)
        }
        return
    }
    var open by rememberSaveable(help.text) { mutableStateOf(false) }
    val held = remember { HeldBy() }
    val slot = HelpSlot(help.text, open, { open = !open }, held)
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.XS), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f)) { CompositionLocalProvider(LocalHelpSlot provides slot, content = content) }
            if (held.holder == null) HelpMark(open, slot.onTouch)
        }
        if (held.holder == null && open) UI.Text(help.text, TextType.CAPTION, selectable = true)
    }
}

/**
 * [title] with the « ? » of the help it stands in ([WithHelp]) right after it, and its text under it
 * once unfolded; [title] alone where there is none, or where a title before it took it.
 */
@Composable
fun HelpBeside(title: @Composable () -> Unit) {
    val slot = LocalHelpSlot.current ?: return title()
    val me = remember { Any() }
    if (slot.holder == null) slot.holder = me
    DisposableEffect(Unit) { onDispose { if (slot.holder === me) slot.holder = null } }
    if (slot.holder !== me) return title()
    Column(verticalArrangement = Arrangement.spacedBy(UI.Space.XS)) {
        Row(horizontalArrangement = Arrangement.spacedBy(UI.Space.XS), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f, fill = false)) { title() }
            HelpMark(slot.open, slot.onTouch)
        }
        if (slot.open) UI.Text(slot.text, TextType.CAPTION, selectable = true)
    }
}

/** The « ? » alone, no wider than its icon, muted until its text is [open]; what a finger touches is twice as wide and takes no room. */
@Composable
private fun HelpMark(open: Boolean, onTouch: () -> Unit) {
    val context = LocalContext.current
    val sound = rememberUISound()
    Box(modifier = Modifier.size(MARK), contentAlignment = Alignment.Center) {
        Box(modifier = Modifier.requiredSize(MARK * 2).clickable { sound(UISignal.TOGGLE); onTouch() }, contentAlignment = Alignment.Center) {
            UI.Icon("circle-question-mark", size = MARK, contentDescription = Strings.`for`(context = context).shared("action_help"),
                tint = if (open) null else UI.statusColor(StatusColor.MUTED))
        }
    }
}

private val MARK = 18.dp
