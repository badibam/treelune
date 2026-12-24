package app.treelune.tools.tracking

import android.content.Context
import app.treelune.core.gestures.Gesture
import app.treelune.core.strings.Strings
import app.treelune.core.ui.ButtonAction
import org.json.JSONObject

/**
 * A tracking tool's gestures (docs/BRICKS.md, « Gesture »; docs/TOOLS.md, « Tracking »), the only
 * tool type whose piece chooses one: the free entry, the first shortcut's « + », its pencil — each
 * offered only when it does something the others do not, as the kind and the first shortcut make
 * it —, and « Choose », a window listing its shortcuts and its options, each with its buttons, where
 * it has some. The first shortcut rather than one named: a name changes, the order shows in the config, so
 * reordering the shortcuts changes what a piece does. On the app's tiles alone, its last entry
 * again and its last entry's form.
 */
object TrackingGestures {

    /** The free entry's form, its name typed (the « + » of the tool's screen). */
    const val FREE_ENTRY = "free_entry"

    /** The first shortcut's « + »: saved at once, its form, or its stopwatch started or stopped, as its kind does. */
    const val SHORTCUT_ADD = "shortcut_add"

    /** The first shortcut's pencil: its form prefilled, to change its value or its fields first. */
    const val SHORTCUT_EDIT = "shortcut_edit"

    /** A window listing its shortcuts and a choice's options, each with its buttons (docs/BRICKS.md « Gesture »). */
    const val CHOOSE = "choose"

    /** The last entry again, now: a timer started again; the running stopwatch stopped while one runs; the free entry while nothing is noted. */
    const val REPEAT_LAST = "repeat_last"

    /** The form prefilled with the last entry's name and value, to note it with a change. */
    const val EDIT_LAST = "edit_last"

    /**
     * Whether [shortcut]'s « + » opens its form (true) or does its work at once (false); null when
     * it has none, a yes/no showing its two buttons, Yes and No, in its place, which a piece does
     * not offer: a touch noting No at once under a mark misread on a small cell risks too much.
     */
    fun addOpens(kind: TrackingKind, shortcut: TrackingShortcut): Boolean? = when (kind) {
        TrackingKind.NUMERIC -> shortcut.value == null
        TrackingKind.BOOLEAN -> null
        TrackingKind.TIMER, TrackingKind.OCCURRENCE -> false
        TrackingKind.SCALE, TrackingKind.CHOICE, TrackingKind.TEXT -> true
    }

    /**
     * Whether [shortcut] has a pencil that does something its « + » does not: a number with its
     * value fixed (the form prefilled), an occurrence (its time), a yes/no (its form). A number
     * without a value, a scale, a choice and a text open the same form from both; a stopwatch has none.
     */
    fun editOffered(kind: TrackingKind, shortcut: TrackingShortcut): Boolean = when (kind) {
        TrackingKind.NUMERIC -> shortcut.value != null
        TrackingKind.BOOLEAN, TrackingKind.OCCURRENCE -> true
        TrackingKind.TIMER, TrackingKind.SCALE, TrackingKind.CHOICE, TrackingKind.TEXT -> false
    }

    /** Whether [name] is a gesture of a tracking of [kind], whatever its shortcuts are now. */
    fun held(kind: TrackingKind, name: String): Boolean = when (name) {
        FREE_ENTRY, CHOOSE, REPEAT_LAST, EDIT_LAST -> true
        SHORTCUT_ADD -> kind != TrackingKind.BOOLEAN
        SHORTCUT_EDIT -> kind == TrackingKind.NUMERIC || kind == TrackingKind.OCCURRENCE || kind == TrackingKind.BOOLEAN
        else -> false
    }

    /** The gestures [config] offers, the free entry first. */
    fun of(config: JSONObject, context: Context): List<Gesture> {
        val s = Strings.`for`(tool = "tracking", context = context)
        val kind = TrackingKind.of(config)
        val first = TrackingConfig.shortcuts(config).firstOrNull()
        return buildList {
            add(Gesture(FREE_ENTRY, ButtonAction.ADD, s.tool("gesture_free_entry"), opens = true))
            if (first != null || kind == TrackingKind.CHOICE) add(Gesture(CHOOSE, ButtonAction.ADD, s.tool("gesture_choose"), opens = true))
            add(Gesture(REPEAT_LAST, ButtonAction.REPEAT, s.tool("gesture_repeat_last"), opens = false, tileOnly = true))
            add(Gesture(EDIT_LAST, ButtonAction.EDIT, s.tool("gesture_edit_last"), opens = true, tileOnly = true))
            if (first == null) return@buildList
            addOpens(kind, first)?.let { opens ->
                val action = if (kind == TrackingKind.TIMER) ButtonAction.START else ButtonAction.ADD
                add(Gesture(SHORTCUT_ADD, action, s.tool(if (kind == TrackingKind.TIMER) "gesture_shortcut_timer" else "gesture_shortcut_add").format(first.name), opens))
            }
            if (editOffered(kind, first)) add(Gesture(SHORTCUT_EDIT, ButtonAction.EDIT, s.tool("gesture_shortcut_edit").format(first.name), opens = true))
        }
    }

    /** The one a piece receives: the first shortcut's « + » when it has one, the free entry otherwise. */
    fun default(config: JSONObject, context: Context): Gesture = of(config, context).let { all -> all.firstOrNull { it.name == SHORTCUT_ADD } ?: all.first() }
}
