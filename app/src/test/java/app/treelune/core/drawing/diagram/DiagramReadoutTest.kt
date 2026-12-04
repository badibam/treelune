package app.treelune.core.drawing.diagram

import app.treelune.core.drawing.DrawShape
import app.treelune.core.themes.TagColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A box's readout in the diagram (docs/design/progression.md, « L'apparence d'une brique »): its
 * short form under its text at the richest level, gone when compact; its gauge a bar at the
 * bottom of a box with text, its full part as long as its ratio; a fill rising from the bottom of
 * a box without text.
 */
class DiagramReadoutTest {

    private val text = object : DiagramText {
        override fun width(text: String) = text.length * 7f
        override val height = 16f
    }

    private val spec = DiagramSpec(DiagramDirection.TOP_DOWN, listOf(
        DiagramNode("w", "Week 1", DiagramShape.ROUNDED, null, TagColor.GREEN, icon = "calendar", readout = "3 / 4", gauge = 0.75f)
    ), emptyList())

    private fun at(detail: DiagramDetail) = DiagramSceneBuilder(1f, 1f, text) { it }.build(spec, { null }, emptySet(), 340f, detail = detail)

    private fun DiagramScene.boxes() = drawing.shapes.filterIsInstance<DrawShape.Box>()

    @Test
    fun `with its text, the short form under the name and the gauge a bar its ratio long`() {
        val scene = at(DiagramDetail.TEXT)
        val labels = scene.drawing.shapes.filterIsInstance<DrawShape.Label>()
        assertEquals(listOf("3 / 4", "Week 1"), labels.map { it.text })
        assertTrue(labels[0].at.y > labels[1].at.y)
        val (empty, full) = scene.boxes()
        assertEquals(0.75f, (full.rect.right - full.rect.left) / (empty.rect.right - empty.rect.left), 0.001f)
        assertEquals(DiagramSceneBuilder.GAUGE_EMPTY_OPACITY, empty.opacity, 0.001f)
    }

    @Test
    fun `every box stands in from the drawing's edges by its border, inside the width asked for`() {
        for (unit in listOf(1f, 3f)) {
            val scene = DiagramSceneBuilder(1f, unit, text) { it }.build(spec, { null }, emptySet(), 340f)
            val box = scene.hits.single().first
            for (room in listOf(box.left, box.top, scene.drawing.width - box.right, scene.drawing.height - box.bottom)) assertTrue("$room at $unit", room >= maxOf(unit * 2, 2.5f) - 0.01f)
            assertTrue(scene.drawing.width <= 340f)
        }
    }

    @Test
    fun `compact, the short form goes and the bar stays`() {
        val scene = at(DiagramDetail.COMPACT)
        assertEquals(listOf("Week 1"), scene.drawing.shapes.filterIsInstance<DrawShape.Label>().map { it.text })
        assertEquals(2, scene.boxes().size)
    }

    @Test
    fun `without text, the fill rises from the bottom`() {
        val scene = at(DiagramDetail.ICON)
        val fill = scene.boxes().single()
        val outline = scene.hits.single().first
        assertEquals(outline.bottom, fill.rect.bottom, 2f)
        assertTrue(fill.rect.top > outline.top + (outline.bottom - outline.top) * 0.2f)
    }

    @Test
    fun `the state's name on a line under the name, above the short form, gone when compact`() {
        val named = DiagramSpec(DiagramDirection.TOP_DOWN, listOf(spec.nodes.single().copy(state = "Violet")), emptyList())
        val labels = DiagramSceneBuilder(1f, 1f, text) { it }.build(named, { null }, emptySet(), 340f).drawing.shapes.filterIsInstance<DrawShape.Label>()
        val y = labels.associate { it.text to it.at.y }
        assertTrue(y.getValue("Week 1") < y.getValue("Violet") && y.getValue("Violet") < y.getValue("3 / 4"))
        val compact = DiagramSceneBuilder(1f, 1f, text) { it }.build(named, { null }, emptySet(), 340f, detail = DiagramDetail.COMPACT)
        assertEquals(listOf("Week 1"), compact.drawing.shapes.filterIsInstance<DrawShape.Label>().map { it.text })
    }

    @Test
    fun `the icon small before the text, medium and large above it at two and three lines`() {
        fun icon(size: DiagramIconSize): Pair<DrawShape.Icon, DrawShape.Label> {
            val one = DiagramSpec(DiagramDirection.TOP_DOWN, listOf(DiagramNode("w", "Week 1", DiagramShape.ROUNDED, null, null, icon = "calendar", iconSize = size)), emptyList())
            val shapes = DiagramSceneBuilder(1f, 1f, text) { it }.build(one, { null }, emptySet(), 340f).drawing.shapes
            return shapes.filterIsInstance<DrawShape.Icon>().single() to shapes.filterIsInstance<DrawShape.Label>().single()
        }
        val (small, smallText) = icon(DiagramIconSize.SMALL)
        assertEquals(16f, small.size, 0.01f)
        assertTrue(small.center.x < smallText.at.x)
        for ((size, lines) in listOf(DiagramIconSize.MEDIUM to 2, DiagramIconSize.LARGE to 3)) {
            val (above, label) = icon(size)
            assertEquals(16f * lines, above.size, 0.01f)
            assertTrue(above.center.y < label.at.y)
        }
    }
}
