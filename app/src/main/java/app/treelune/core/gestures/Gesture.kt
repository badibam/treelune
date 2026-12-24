package app.treelune.core.gestures

import android.content.Context
import app.treelune.core.strings.Strings
import app.treelune.core.ui.ButtonAction

/**
 * The Gesture brick (docs/BRICKS.md, « Gesture »): an action a tile shows as a button, or a
 * widget's piece on its second cell or on its icon. Each type declares its closed list
 * (ToolTypeContract.gestures, PieceGestures for a Task and a routine), as its config makes it; a
 * tile (TileShow) and a piece (TilePieces) store its name alone, read again against that list.
 *
 * @property name Its stored name, in snake_case, one of its type's
 * @property action The button it is drawn as, its icon the mark on an icon that acts
 * @property label What it is called where it is chosen (the piece's config)
 * @property opens Whether it opens something (a form, a window, a conversation) rather than doing
 *   its work at once: a widget, which acts outside the app, plays at once only what opens nothing
 * @property tileOnly Whether only the app's tiles offer it, never a widget
 */
data class Gesture(val name: String, val action: ButtonAction, val label: String, val opens: Boolean, val tileOnly: Boolean = false)

/**
 * What a gesture does on one tile, as its type's tile computes it now: the button it shows (which
 * may follow a state, a session going on shown as « view »), whether it can be touched, and the
 * touch. A window it opens is composed by the tile that gave it.
 */
class GesturePlay(val action: ButtonAction, val enabled: Boolean = true, val onTouch: () -> Unit)

/** The names the core's own pieces and several tool types share. */
object Gestures {

    /** A new entry: the « + » of a Note, a Journal, a Records tool, an Agenda, a List. */
    const val ADD = "add"

    /** Fill in a Questionnaire: the oldest passing waiting, else a new one. */
    const val FILL = "fill"

    /** Start: a Session through its launch window, a Task run, a routine run or its conversation opened, as its use says. */
    const val START = "start"

    /** Open the conversation of a routine whose [START] runs it. */
    const val CHAT = "chat"

    /** Run now a routine whose [START] opens its conversation. */
    const val RUN = "run"

    /** [name] among [gestures], or null when it is none of them. */
    fun find(gestures: List<Gesture>, name: String?): Gesture? = gestures.firstOrNull { it.name == name }

    /** A new entry, through its form. */
    fun add(context: Context) = Gesture(ADD, ButtonAction.ADD, Strings.`for`(context = context).shared("gesture_add"), opens = true)

    /** A Questionnaire filled in, through its form. */
    fun fill(context: Context) = Gesture(FILL, ButtonAction.FILL, Strings.`for`(context = context).shared("gesture_fill"), opens = true)

    /** Started as [action] shows, opening what it starts when [opens]. */
    fun start(context: Context, action: ButtonAction, opens: Boolean) = Gesture(START, action, Strings.`for`(context = context).shared("gesture_start"), opens)
}
