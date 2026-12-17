package app.treelune.core.background

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers what a screen or a command gives a background, checked and brought to its stored form
 * (BackgroundJson.check), the promises of docs/design/tile-background.md: a piece placed named by
 * the app after its lot, numbered when doubled, never renamed; a scene changed bringing its block
 * where the former stood, the pieces gathered after it; the scene's layers kept in its order; a
 * program naming a setting the background lacks refused, one starting again without a duration
 * refused; a stored form read back the same.
 */
class BackgroundJsonTest {

    private val time = Dimension("time", listOf("day", "night"), "day")
    private fun scene(id: String, vararg layers: String, above: String? = null) =
        Scene(id, id, "", 100, 200, 25, Render.PIXELS, listOf(time), layers.map { Layer(it, null, 1, 0f, listOf(Shown("$it.png", emptyMap()))) }, above)
    private val ghost = PieceSpec("ghost", PieceKind.FREE, 1, 0f, 50.0, 50.0, 1.0, listOf(PieceImage(Shown("ghost.png", emptyMap()), null, null)))
    private val web = PieceSpec("web", PieceKind.CORNER, 1, 0f, 50.0, 50.0, 1.0, listOf(PieceImage(Shown("web.png", emptyMap()), Spot.TOP_LEFT, null)))
    private val lot = Lot("halloween", "Halloween", "", 25, Render.PIXELS, emptyList(), listOf(ghost, web))
    private val library = object : BackgroundJson.Library {
        override fun scene(id: String) = mapOf("lake" to scene("lake", "sky", "water", above = "sky"), "hill" to scene("hill", "far", "near"))[id]
        override fun lot(id: String) = lot.takeIf { id == it.id }
    }
    private var ids = 0
    private fun check(given: String, before: Background? = null) = BackgroundJson.check(JSONObject(given), before, library, { it }) { "p${++ids}" }

    @Test
    fun aPiecePlaced_isNamedAfterItsLot_numberedWhenDoubled_andKeepsItsName() {
        val two = check("""{"scene": "lake", "pieces": [{"lot": "halloween", "piece": "ghost"}, {"lot": "halloween", "piece": "ghost"}]}""")
        assertEquals(listOf("ghost", "ghost 2"), two.pieces.map { it.name })
        // Given back by its name, a piece keeps its id
        val again = check("""{"pieces": [{"name": "ghost 2"}]}""", two)
        assertEquals(listOf(two.pieces[1].id), again.pieces.map { it.id })
        assertEquals(listOf(Item.Layer("sky"), Item.Content, Item.Layer("water"), Item.Piece(two.pieces[1].id)), again.items)
        assertThrows(BackgroundRefused::class.java) { check("""{"pieces": [{"lot": "halloween", "piece": "web"}]}""") }
    }

    @Test
    fun aSceneChanged_bringsItsBlock_thePiecesGatheredAfterIt() {
        val first = check("""{"scene": "lake", "pieces": [{"lot": "halloween", "piece": "ghost"}]}""")
        val moved = check("""{"items": [{"piece": "ghost"}, {"layer": "sky"}, "content", {"layer": "water"}]}""", first)
        val changed = check("""{"scene": "hill"}""", moved)
        assertEquals(listOf(Item.Layer("far"), Item.Layer("near"), Item.Content, Item.Piece(first.pieces[0].id)), changed.items)
        // The layers keep the scene's order
        assertThrows(BackgroundRefused::class.java) { check("""{"items": [{"layer": "near"}, {"layer": "far"}, "content", {"piece": "ghost"}]}""", changed) }
    }

    @Test
    fun aProgram_namesOnlyWhatTheBackgroundHas_andLastsWhenItRepeats() {
        val base = check("""{"scene": "lake", "pieces": [{"lot": "halloween", "piece": "ghost"}]}""")
        val ok = check("""{"programs": [{"name": "Crossing", "start": {"ghost.x": "outside_left"},
            "steps": [{"go": {"ghost.x": "outside_right", "time": "night"}, "duration": 20000}, {"wait": {"between": [600000, 1800000], "step": 300000}}],
            "then": "repeat"}]}""", base)
        val program = ok.programs.single()
        assertTrue(program.repeat)
        assertEquals(setOf("${base.pieces[0].id}.x", "time"), program.held)
        assertThrows(BackgroundRefused::class.java) { check("""{"programs": [{"name": "X", "steps": [{"go": {"bat.x": 10}}]}]}""", base) }
        assertThrows(BackgroundRefused::class.java) { check("""{"programs": [{"name": "X", "steps": [{"go": {"tile.x": 10}}], "then": "repeat"}]}""", base) }
        assertThrows(BackgroundRefused::class.java) { check("""{"programs": [{"name": "X", "steps": [{"go": {"tile.x": 150}, "duration": 1000}]}]}""", base) }
        // Read back as it was written
        assertEquals(ok, BackgroundJson.read(BackgroundJson.write(ok)))
    }
}
