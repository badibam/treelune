package app.treelune.core.gestures

import app.treelune.core.look.TilePieces.Form
import app.treelune.core.look.TilePieces.Piece
import app.treelune.core.strings.Strings
import app.treelune.core.ui.ButtonAction
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The pieces of a tile as they are written (PieceCheck): a gesture only where a piece shows one,
 * always written there, one of its type's list; a piece as it was is not checked again.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PieceCheckTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val s get() = Strings.`for`(context = context)
    private fun gesture(name: String) = Gesture(name, ButtonAction.ADD, name, false)
    private val held = mapOf(
        "tool" to PieceGestures(listOf(gesture("a"), gesture("b")), gesture("b")) { it in setOf("a", "b", "c") },
        "readout" to PieceGestures.NONE
    )

    private fun kept(piece: Piece, before: List<Piece> = emptyList()) = (PieceCheck.check(listOf(piece), before, held, s) as PieceCheck.Kept).pieces.single()
    private fun refused(vararg pieces: Piece, before: List<Piece> = emptyList()) =
        assertTrue(PieceCheck.check(pieces.toList(), before, held, s) is PieceCheck.Refused)

    @Test
    fun aPieceThatShowsAGesture_receivesOneWritten() {
        assertEquals("b", kept(Piece("tool", Form.ACTS)).gesture)
        assertEquals("b", kept(Piece("tool", Form.PAIR)).gesture)
        assertEquals("a", kept(Piece("tool", Form.ACTS), listOf(Piece("tool", Form.PAIR, "a"))).gesture)
        assertEquals(null, kept(Piece("tool", Form.ICON)).gesture)
        assertEquals(null, kept(Piece("readout", Form.PAIR)).gesture)
        assertEquals(null, PieceCheck.withGesture(Piece("tool", Form.ICON, "a"), "a", held.getValue("tool")).gesture)
    }

    @Test
    fun whatAPieceCannotShow_isRefused() {
        refused(Piece("readout", Form.ACTS))
        refused(Piece("readout", Form.PAIR, "a"))
        refused(Piece("tool", Form.ICON, "a"))
        refused(Piece("tool", Form.ACTS, "other"))
        refused(Piece("elsewhere", Form.ICON))
        refused(Piece("tool", Form.ICON), Piece("tool", Form.PAIR, "a"))
    }

    @Test
    fun aPieceAsItWas_staysSavable() {
        val gone = Piece("deleted", Form.PAIR, "add")
        assertEquals(gone, kept(gone, listOf(gone)))
    }

    @Test
    fun aGestureItsConfigNoLongerOffers_isHeld() {
        assertEquals("c", kept(Piece("tool", Form.ACTS, "c")).gesture)
    }

    @Test
    fun everyToolTypesGestures_areOfItsList_andSaidByItsButton() {
        app.treelune.core.tools.ToolTypeManager.getAllToolTypes().forEach { (id, type) ->
            if (id == "tracking") return@forEach
            val config = JSONObject()
            val gestures = type.gestures(config, context)
            assertEquals(id, type.tileButton != null, gestures.isNotEmpty())
            type.tileButton?.let { assertTrue(id, type.holdsGesture(config, it)) }
            gestures.forEach { assertTrue(id, type.holdsGesture(config, it.name)) }
        }
        val tracking = app.treelune.core.tools.ToolTypeManager.getToolType("tracking")!!
        listOf("numeric", "scale", "choice", "boolean", "text", "timer", "occurrence").forEach { kind ->
            val config = JSONObject().put("type", kind).put("items", JSONArray("""[{"name": "Coffee"}]"""))
            tracking.gestures(config, context).forEach { assertTrue("$kind ${it.name}", tracking.holdsGesture(config, it.name)) }
        }
    }

    @Test
    fun aRoutine_offersBothItsButtonsWhereItsUsageAllowsThem_aWidgetTheFirstAlone() {
        fun names(usage: String) = PieceGestures.ofRoutine(usage, context).offered.map { it.name to it.action }
        assertEquals(listOf("start" to ButtonAction.START), names("alone"))
        assertEquals(listOf("start" to ButtonAction.START, "chat" to ButtonAction.AI_CHAT), names("alone_or_conversation"))
        assertEquals(listOf("start" to ButtonAction.AI_CHAT, "run" to ButtonAction.START), names("conversation_or_alone"))
        assertEquals(listOf("start" to ButtonAction.AI_CHAT), names("conversation"))
        val outside = PieceGestures.ofRoutine("alone_or_conversation", context).outside()
        assertEquals(listOf("start"), outside.offered.map { it.name })
        assertTrue(!outside.held("chat"))
    }

    @Test
    fun aWidgetsRefusals_nameTheWidget() {
        val twice = PieceCheck.check(listOf(Piece("tool", Form.ICON), Piece("tool", Form.ICON)), emptyList(), held, s, widget = true)
        assertEquals(s.shared("widget_error_piece_twice").format("tool"), (twice as PieceCheck.Refused).message)
        val absent = PieceCheck.check(listOf(Piece("elsewhere", Form.ICON)), emptyList(), held, s, widget = true)
        assertEquals(s.shared("widget_error_piece_not_held").format("elsewhere"), (absent as PieceCheck.Refused).message)
    }
}
