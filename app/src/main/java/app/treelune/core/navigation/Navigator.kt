package app.treelune.core.navigation

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import app.treelune.core.tools.OpenAt
import app.treelune.core.ui.sound.UISignal
import app.treelune.core.ui.sound.UISounds

/**
 * What a stack of places becomes by each move: pure, so that the moves are tested without a
 * phone. The home screen is always at the bottom and never leaves.
 */
object PlaceStack {

    /** [place] laid on top. */
    fun push(stack: List<Place>, place: Place): List<Place> = stack + place

    /** The top taken off, the home screen kept. */
    fun pop(stack: List<Place>): List<Place> = if (stack.size > 1) stack.dropLast(1) else stack

    /** The top replaced by [place]: a step that leads on, back then skipping it. */
    fun replace(stack: List<Place>, place: Place): List<Place> = if (stack.size > 1) stack.dropLast(1) + place else stack + place

    /** Everything above [index] taken off: back to the place at [index]. */
    fun popTo(stack: List<Place>, index: Int): List<Place> = stack.take((index + 1).coerceIn(1, stack.size))

    /**
     * [place] opened from outside the screen on display. With nothing open (the home screen
     * alone: a notification, the app closed), the stack is rebuilt from its parents, so that back
     * walks up the places that hold it instead of leaving the app; over something open, it is
     * stacked alone, so that one back returns to what was open.
     */
    fun open(stack: List<Place>, place: Place): List<Place> =
        if (stack.size == 1) chain(place) else stack + place

    /** The home screen, then each parent of [place] down to it. */
    fun chain(place: Place): List<Place> =
        generateSequence(place) { it.parent() }.toList().reversed().let { if (it.first() == Place.Home) it else listOf(Place.Home) + it }

    /** [from], moved to another zone as [to]: under it, [to]'s chain; over it, the same; the stack as it is without [from]. */
    fun moved(stack: List<Place>, from: Place, to: Place): List<Place> {
        val index = stack.indexOf(from)
        return if (index < 0) stack else chain(to) + stack.drop(index + 1)
    }

    /** Every place of zone [zoneId] taken off: the zone is gone. */
    fun dropZone(stack: List<Place>, zoneId: String): List<Place> = stack.filter { it.zoneId != zoneId }

    /** The index of the place drawn on screen: the top, or the one under the chat. */
    fun baseIndex(stack: List<Place>): Int = stack.indexOfLast { !it.overlay }

    /**
     * The breadcrumb of the place at [index]: the places under it, each with the name of its
     * parent when that parent is not right under it (stacked alone, from the chat), and then the
     * parent of the place itself when it is in the same case.
     *
     * @param name A place's name, null when not known yet
     */
    fun breadcrumb(stack: List<Place>, index: Int, name: (Place) -> String?): Breadcrumb {
        fun orphanOf(i: Int): String? {
            val parent = stack[i].parent() ?: return null
            if (i > 0 && stack[i - 1] == parent) return null
            return name(parent)
        }
        val crumbs = (0 until index).map { i -> Crumb(i, name(stack[i]), orphanOf(i)) }
        return Breadcrumb(crumbs, orphanOf(index))
    }

    /** A place of the breadcrumb: where it is in the stack, its name, its parent's when stacked alone. */
    data class Crumb(val index: Int, val name: String?, val parent: String?)

    /** The places under the one on screen, and the parent of that one when it was stacked alone. */
    data class Breadcrumb(val crumbs: List<Crumb>, val parent: String?)
}

/**
 * The app's stack of places, from the home screen at the bottom to the place on display at the
 * top: the one navigation of the app. A screen opens a place by [push] and leaves by [pop]; the
 * phone's back key pops it too. The sounds of coming and going are played here, never by the
 * gesture that asked: every way to a place sounds the same. The chat, laid over, is the
 * exception: its window plays its own (FullScreenDialog), and the stack stays silent for it.
 *
 * [names] holds each place's name by address, set by the screen that shows it (a zone's name,
 * a tool's) and read by the breadcrumb.
 */
object Navigator {

    val stack = mutableStateListOf<Place>(Place.Home)

    /** A place's name by address, as last shown. */
    val names = mutableStateMapOf<String, String>()

    /**
     * The entry a tool place opens on, by the tool place's address: its tile's waiting entry, a
     * notification's. Taken once by the place's screen ([take]): an activity started afresh while
     * the process lives on finds the stack as it was, and must not open the entry again.
     */
    val openings = mutableStateMapOf<String, OpenAt>()

    val top: Place get() = stack.last()

    fun push(place: Place, opening: OpenAt? = null) {
        opening?.let { openings[place.address] = it }
        set(PlaceStack.push(stack, place), "push")
        if (!place.overlay) UISounds.play(UISignal.ENTER)
    }

    fun pop() {
        // The place a widget opened: back leaves the app, as it was entered
        outside?.let { (place, leave) ->
            if (top == place) {
                outside = null
                leave()
                return
            }
        }
        if (stack.size == 1) return
        val leaving = top
        set(PlaceStack.pop(stack), "pop")
        if (!leaving.overlay) UISounds.play(UISignal.BACK)
    }

    /** The top replaced by [place]: a kind chosen gives way to the new provider's config. */
    fun replace(place: Place) {
        set(PlaceStack.replace(stack, place), "replace")
        if (!place.overlay) UISounds.play(UISignal.ENTER)
    }

    /** Back to the place at [index] of the stack, from the breadcrumb. */
    fun popTo(index: Int) {
        if (index >= stack.size - 1) return
        set(PlaceStack.popTo(stack, index), "pop_to")
        UISounds.play(UISignal.BACK)
    }

    /**
     * The place opened from outside the app (a widget, docs/UI.md, « Widgets »), back on which
     * leaves the app by what it holds rather than walking up the app; forgotten once left, or
     * when another place is opened from outside the screen.
     */
    private var outside: Pair<Place, () -> Unit>? = null

    /** [place] opened from outside the app, on [opening] when given, back on it calling [leave] (the phone's screen shown again). */
    fun openFromOutside(place: Place, leave: () -> Unit, opening: OpenAt? = null) {
        open(place, opening)
        outside = place to leave
    }

    /** [place] opened from outside the screen on display: a notification, a tool asked for elsewhere. */
    fun open(place: Place, opening: OpenAt? = null) {
        outside = null
        opening?.let { openings[place.address] = it }
        set(PlaceStack.open(stack, place), "open")
        if (!place.overlay) UISounds.play(UISignal.ENTER)
    }

    /** The zone [zoneId] deleted: every place of it leaves the stack. */
    fun dropZone(zoneId: String) = set(PlaceStack.dropZone(stack, zoneId), "drop_zone")

    /**
     * [from] moved to another zone, now [to]: what is under it becomes [to]'s chain, its new zone
     * in the breadcrumb, what is over it (its config being left) stays. Nothing when [from] is not
     * in the stack.
     */
    fun moved(from: Place, to: Place) = set(PlaceStack.moved(stack, from, to), "moved")

    /** [place] gone from under the screen (a tool deleted, a zone not found): it leaves, silently. */
    fun drop(place: Place) = set(stack.filter { it != place }.ifEmpty { listOf(Place.Home) }, "drop")

    /** The entry [place] opens on, removed as it is handed: null once taken. */
    fun take(place: Place): OpenAt? = openings.remove(place.address)

    fun name(place: Place, name: String) {
        if (names[place.address] != name) names[place.address] = name
    }

    /** The stack as addresses, to save across the process's death. */
    fun addresses(): ArrayList<String> = ArrayList(stack.map { it.address })

    /** The stack saved by [addresses]: written by the same version of the app, so every address reads. */
    fun restore(addresses: List<String>) {
        val places = addresses.map { Place.of(it) }
        require(places.firstOrNull() == Place.Home) { "A saved stack starts with the home screen: $addresses" }
        set(places, "restore")
    }

    /** The stack becomes [places]; each change logged with the [operation] that made it, to tell what closed a screen. */
    private fun set(next: List<Place>, operation: String) {
        // Copied before the stack is cleared: a move that changes nothing hands back the stack itself
        // (PlaceStack.moved on a place not in it), which clear() would empty under addAll()
        val places = next.toList()
        if (places != stack.toList()) {
            app.treelune.core.utils.LogManager.ui("Navigator $operation: ${stack.map { it.address }} -> ${places.map { it.address }}")
        }
        // Openings of places no longer in the stack are dropped with them
        val kept = places.map { it.address }.toSet()
        openings.keys.filter { it !in kept }.forEach { openings.remove(it) }
        stack.clear()
        stack.addAll(places)
    }
}
