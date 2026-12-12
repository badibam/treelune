package app.treelune.tools.path

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * The replays under way around a read, carried by its coroutine down through the services it calls,
 * as a reading scope is: a Path whose rules read what is computed from them (a variable reading its
 * bricks) would be replayed inside its own replay, without end, until the memory is full. Met
 * again, it stops there ([enter] gives none), and every replay of the loop is marked: what it
 * computed stands on a rule that could not be read, so a view never gives it as true (PathRead.viewed).
 *
 * A loop is refused when it is written (ReadLoops); this holds for one already stored, or come
 * back with a backup.
 *
 * @property judge Whether the replay judges its `record` rules, which the replay of a view never
 *   does: one that reads its own Path through a variable is no loop
 */
class Replaying private constructor(private val around: Replaying?, private val toolId: String, private val judge: Boolean) : AbstractCoroutineContextElement(Key) {

    /** Whether this replay was met again inside itself, or lies on the way back to one that was. */
    @Volatile
    var looped = false
        private set

    companion object Key : CoroutineContext.Key<Replaying> {

        /** The replay of the Path [toolId] entered inside [around]; null when it is already under way there. */
        fun enter(around: Replaying?, toolId: String, judge: Boolean): Replaying? {
            val under = generateSequence(around) { it.around }
            val again = under.firstOrNull { it.toolId == toolId && it.judge == judge } ?: return Replaying(around, toolId, judge)
            under.takeWhile { it !== again }.forEach { it.looped = true }
            again.looped = true
            return null
        }
    }
}
