package app.treelune.core.look

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A zone's tile pieces (TilePieces): stored as a JSON array in their order, none as null. */
class TilePiecesTest {

    @Test
    fun theList_keepsItsOrderFormsAndGestures_noneIsNull() {
        val pieces = listOf(TilePieces.Piece("b", TilePieces.Form.ACTS, "start"), TilePieces.Piece("a", TilePieces.Form.ICON), TilePieces.Piece("c", TilePieces.Form.PAIR))
        assertEquals(pieces, TilePieces.read(TilePieces.write(pieces)))
        assertNull(TilePieces.write(emptyList()))
        assertEquals(emptyList<TilePieces.Piece>(), TilePieces.read(null))
    }

    @Test
    fun aCommandsList_isReadAsStored_andRefusedOnAPieceThatDoesNotRead() {
        assertEquals(TilePieces.Given.Read(listOf(TilePieces.Piece("t", TilePieces.Form.PAIR, "add"))),
            TilePieces.of(JSONArray("""[{"id":"t","form":"pair","gesture":"add"}]""")))
        assertEquals(TilePieces.Given.Read(emptyList()), TilePieces.of(org.json.JSONObject.NULL))
        assertTrue(TilePieces.of(JSONArray("""[{"id":"t","summary":true}]""")) is TilePieces.Given.Refused)
        assertTrue(TilePieces.of(JSONArray("""[{"id":"t","form":"big"}]""")) is TilePieces.Given.Refused)
    }
}
