package app.treelune.core.drawing.diagram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a tile shows of a diagram (tileShown): the level of detail and the way that hold in its room. */
class DiagramTileTest {

    // A phone of 1440 pixels across at 3.5 a dp, a theme in whole pixels of 3: a drawing shows at a third, two thirds or whole
    private val density = 3.5f
    private val unit = 3f
    private val text = object : DiagramText {
        override fun width(text: String) = text.length * 8f * density
        override val height = 14f * density
    }
    private val builder = DiagramSceneBuilder(density, unit, text) { if (it == "group_folded") "%s (%d)" else it }

    private fun box(id: String, label: String, icon: String, parent: String? = null) =
        DiagramNode(id, label, DiagramShape.ROUNDED, null, null, icon, parent)

    /** Two groups of five boxes without an arrow, then three of one box leading to three. */
    private val wide: DiagramSpec = run {
        val nodes = mutableListOf(box("practice", "Practice", "git-branch"), box("places", "Places", "git-branch"))
        for (branch in listOf("Upkeep", "Building")) {
            nodes += box(branch, branch, "repeat", "practice")
            listOf("Glimmer", "Ray", "Clearing", "Brighter", "Daylight").forEach { nodes += box("$branch-$it", it, "sun", branch) }
        }
        val edges = mutableListOf<DiagramEdge>()
        for (place in listOf("Outside", "Inside", "Shed")) {
            nodes += box(place, place, "house", "places")
            nodes += box("$place-look", "Look", "eye", place)
            listOf("Clear", "In its place", "Ready for guests").forEach { step ->
                nodes += box("$place-$step", step, "check", place)
                edges += DiagramEdge("$place-look", "$place-$step", null, DiagramLine.DASHED, true)
            }
        }
        DiagramSpec(DiagramDirection.TOP_DOWN, nodes, edges)
    }

    private fun shown(spec: DiagramSpec, available: Float, room: Float, across: Boolean): Shown {
        val reading = maxOf(1f, 340f * density / available)
        return tileShown(spec, builder, { null }, { null }, emptySet(), { sideways -> (if (sideways) room else available) * reading }, available, room, across, unit)
    }

    @Test
    fun `a graph too wide for a narrow high tile running down is shown running across, its icons kept`() {
        val shown = shown(wide, 530f, 2560f, across = false)
        // Running down held at no level, or this would say nothing of the other way
        assertTrue(shown.log, "none holds / the other way" in shown.log)
        assertNotNull(shown.log, shown.scene)
        assertEquals(shown.log, DiagramDetail.ICON, shown.detail)
    }

    @Test
    fun `a graph that holds the way its cells ask keeps it`() {
        val chain = DiagramSpec(DiagramDirection.TOP_DOWN, listOf(box("a", "First", "sun"), box("b", "Second", "sun")),
            listOf(DiagramEdge("a", "b", null, DiagramLine.NORMAL, true)))
        val down = shown(chain, 530f, 1200f, across = false).scene!!.drawing
        assertEquals(true, down.height > down.width)
    }

    @Test
    fun `a graph that holds neither way leaves the tile to its owner`() {
        assertNull(shown(wide, 530f, 300f, across = false).scene)
    }

    @Test
    fun `a short chain across a low wide tile keeps its texts, though its area would leave them out`() {
        val names = listOf("Heures", "> 45 h", "Allégé", "Course")
        val chain = DiagramSpec(DiagramDirection.TOP_DOWN, names.map { box(it, it, "sun") },
            names.zipWithNext { a, b -> DiagramEdge(a, b, null, DiagramLine.NORMAL, true) })
        val shown = shown(chain, 1150f, 450f, across = true)
        // The area alone expects the icons, or this would say nothing of the levels tried above them
        assertTrue(shown.log, "expected ICON, ICON at 1" in shown.log)
        assertTrue(shown.log, shown.detail == DiagramDetail.TEXT || shown.detail == DiagramDetail.COMPACT)
    }
}
