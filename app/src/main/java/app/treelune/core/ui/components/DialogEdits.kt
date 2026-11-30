package app.treelune.core.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Whether something was entered in a window since it opened, for a touch beside it (or back) to ask
 * before losing it (FloatingDialog, docs/UI.md, « Dialogs »). The inputs of UI mark it, whoever
 * lays them in the window; a window opened from another one marks that one once it closes other
 * than by leaving it, what it gave being entered there (UI.Dialog).
 */
class DialogEdits(private val isEdited: () -> Boolean, private val setEdited: () -> Unit) {
    val edited get() = isEdited()

    /** Whether leaving without saving is being asked. */
    var asking by mutableStateOf(false)

    fun mark() = setEdited()
}

/** The window the inputs stand in, null on a page. */
val LocalDialogEdits = staticCompositionLocalOf<DialogEdits?> { null }

/** The edits the next window drawn asks about before closing (FloatingDialog), null when it closes at once. */
val LocalDialogGuard = staticCompositionLocalOf<DialogEdits?> { null }

/** The edits of a window about to open, kept through a rotation as what was entered is. */
@Composable
fun rememberDialogEdits(): DialogEdits {
    var edited by rememberSaveable { mutableStateOf(false) }
    return remember { DialogEdits({ edited }, { edited = true }) }
}
