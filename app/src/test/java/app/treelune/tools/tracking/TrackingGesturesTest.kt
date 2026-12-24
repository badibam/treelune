package app.treelune.tools.tracking

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The gestures a Tracking's piece may show (docs/TOOLS.md, « Tracking »): the free entry always,
 * then the first shortcut's « + » and pencil, each only when it does something the others do not;
 * a piece receives the « + » when there is a shortcut, the free entry otherwise.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrackingGesturesTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun config(type: String, vararg shortcuts: JSONObject) =
        JSONObject().put("type", type).put("items", JSONArray(shortcuts.toList()))

    /** Those a widget offers: the tiles' own two are the same for every kind. */
    private fun names(config: JSONObject) = TrackingGestures.of(config, context).filter { !it.tileOnly }.map { it.name }

    private val free = TrackingGestures.FREE_ENTRY
    private val add = TrackingGestures.SHORTCUT_ADD
    private val edit = TrackingGestures.SHORTCUT_EDIT
    private val choose = TrackingGestures.CHOOSE

    @Test
    fun `without a shortcut, the free entry alone`() {
        assertEquals(listOf(free), names(config("numeric")))
        assertEquals(free, TrackingGestures.default(config("numeric"), context).name)
    }

    @Test
    fun `each kind offers what its first shortcut does differently, and the window of its shortcuts`() {
        val named = JSONObject().put("name", "Coffee")
        assertEquals(listOf(free, choose, add, edit), names(config("numeric", JSONObject().put("name", "Coffee").put("value", 1))))
        assertEquals(listOf(free, choose, add), names(config("numeric", named)))
        assertEquals(listOf(free, choose, add, edit), names(config("occurrence", named)))
        assertEquals(listOf(free, choose, add), names(config("timer", named)))
        assertEquals(listOf(free, choose, add), names(config("scale", named)))
        assertEquals(listOf(free, choose, add), names(config("text", named)))
        // A yes/no's Yes and No are not offered
        assertEquals(listOf(free, choose, edit), names(config("boolean", named)))
    }

    @Test
    fun `the last entry, again or changed, is offered by the tiles of every kind, never by a widget`() {
        listOf("numeric", "occurrence", "timer", "scale", "choice", "text", "boolean").forEach { kind ->
            val gestures = TrackingGestures.of(config(kind), context).filter { it.tileOnly }.map { it.name }
            assertEquals(kind, listOf(TrackingGestures.REPEAT_LAST, TrackingGestures.EDIT_LAST), gestures)
        }
    }

    @Test
    fun `a piece receives the first shortcut's plus when it has one`() {
        val named = JSONObject().put("name", "Coffee")
        assertEquals(add, TrackingGestures.default(config("occurrence", named), context).name)
        assertEquals(free, TrackingGestures.default(config("boolean", named), context).name)
    }

    @Test
    fun `what opens something is said, for a widget`() {
        val gestures = TrackingGestures.of(config("numeric", JSONObject().put("name", "Coffee").put("value", 1)), context).filter { !it.tileOnly }.associate { it.name to it.opens }
        assertEquals(mapOf(free to true, choose to true, add to false, edit to true), gestures)
    }
}
