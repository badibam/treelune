package app.treelune.core.drawing.layout

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a placement promises: running across, the order along its arrows, its height kept, a
 * group's title clear of what it holds; an arrow ending on a group stopping at its border.
 */
class GraphLayoutTest {

    private val across = GraphLayout(LayoutOptions(maxWidth = 200f, across = true))

    @Test
    fun `a chain runs from left to right, each box beside the one before`() {
        val placement = across.place(LayoutGraph(
            boxes = listOf(LayoutBox("A", 80f, 30f), LayoutBox("B", 80f, 30f), LayoutBox("C", 80f, 30f)),
            edges = listOf(LayoutEdge("A", "B"), LayoutEdge("B", "C"))
        ))
        val (a, b, c) = listOf("A", "B", "C").map { placement.boxes.getValue(it) }
        assertTrue(a.right <= b.left && b.right <= c.left)
        // Each box keeps its own measures once turned back
        assertTrue(kotlin.math.abs(a.width - 80f) < 0.5f && kotlin.math.abs(a.height - 30f) < 0.5f)
        // The line leaves a side of its box and reaches a side of the next
        val route = placement.routes.first { 0 in it.edges }
        assertTrue(kotlin.math.abs(route.points.first().x - a.right) < 0.5f)
        assertTrue(kotlin.math.abs(route.points.last().x - b.left) < 0.5f)
    }

    @Test
    fun `boxes no arrow joins are packed into the height the limit gives`() {
        val placement = across.place(LayoutGraph(boxes = (1..8).map { LayoutBox("B$it", 60f, 40f) }))
        assertTrue(placement.height <= 200f + 0.5f)
        assertTrue(placement.width > 60f)
    }

    @Test
    fun `a group's title takes a band on its left, what it holds beside it`() {
        val placement = across.place(LayoutGraph(
            boxes = listOf(LayoutBox("A", 80f, 30f)),
            groups = listOf(LayoutGroup("G", 70f, 14f, boxes = listOf("A")))
        ))
        val group = placement.groups.getValue("G")
        val box = placement.boxes.getValue("A")
        assertTrue(box.left >= group.left + 70f)
    }

    private val down = GraphLayout(LayoutOptions(maxWidth = 340f))

    /** A box before a group of two, the group before a box after: every end on the group itself. */
    private val throughGroup = LayoutGraph(
        boxes = listOf(LayoutBox("A", 80f, 30f), LayoutBox("B", 80f, 30f), LayoutBox("C", 80f, 30f), LayoutBox("Z", 80f, 30f)),
        edges = listOf(LayoutEdge("A", "G"), LayoutEdge("B", "C"), LayoutEdge("G", "Z")),
        groups = listOf(LayoutGroup("G", 40f, 14f, boxes = listOf("B", "C")))
    )

    @Test
    fun `an arrow to a group stops on its border, and one from it starts there`() {
        val placement = down.place(throughGroup)
        val group = placement.groups.getValue("G")
        val into = placement.routes.first { 0 in it.edges }.points
        val out = placement.routes.first { 2 in it.edges }.points
        assertTrue(kotlin.math.abs(into.last().y - group.top) < 0.5f)
        assertTrue(into.last().x in group.left..group.right)
        assertTrue(kotlin.math.abs(out.first().y - group.bottom) < 0.5f)
        // Nothing of either line runs inside the frame
        listOf(into, out).flatten().forEach { p -> assertTrue(p.y <= group.top + 0.5f || p.y >= group.bottom - 0.5f) }
        assertTrue(placement.boxes.getValue("A").bottom <= group.top)
        assertTrue(placement.boxes.getValue("Z").top >= group.bottom)
    }

    @Test
    fun `arrows ending on one point of a group join on a single bar, at one height`() {
        val placement = down.place(LayoutGraph(
            boxes = listOf(LayoutBox("A", 70f, 30f), LayoutBox("B", 70f, 30f), LayoutBox("C", 70f, 30f), LayoutBox("D", 80f, 30f), LayoutBox("E", 80f, 30f)),
            edges = listOf(LayoutEdge("A", "H"), LayoutEdge("B", "H"), LayoutEdge("C", "H"), LayoutEdge("D", "E")),
            groups = listOf(LayoutGroup("H", 40f, 14f, boxes = listOf("D", "E")))
        ))
        val routes = (0..2).map { i -> placement.routes.first { i in it.edges }.points }
        // Each bent line's horizontal stretch, at the height its two points share
        val heights = routes.mapNotNull { points -> points.zipWithNext().firstOrNull { (p, q) -> kotlin.math.abs(p.y - q.y) < 0.5f && kotlin.math.abs(p.x - q.x) > 0.5f }?.first?.y }
        assertTrue(heights.size >= 2)
        assertTrue(heights.all { kotlin.math.abs(it - heights.first()) < 0.5f })
        // One end for all three
        assertTrue(routes.all { kotlin.math.abs(it.last().x - routes.first().last().x) < 0.5f })
    }

    @Test
    fun `an arrow from inside a group to another group crosses one border and stops at the other`() {
        val placement = down.place(LayoutGraph(
            boxes = listOf(LayoutBox("B", 80f, 30f), LayoutBox("C", 80f, 30f), LayoutBox("D", 80f, 30f)),
            edges = listOf(LayoutEdge("B", "H")),
            groups = listOf(LayoutGroup("G", 40f, 14f, boxes = listOf("B")), LayoutGroup("H", 40f, 14f, boxes = listOf("C", "D")))
        ))
        val route = placement.routes.single().points
        assertTrue(kotlin.math.abs(route.first().y - placement.boxes.getValue("B").bottom) < 0.5f)
        assertTrue(kotlin.math.abs(route.last().y - placement.groups.getValue("H").top) < 0.5f)
    }

    @Test
    fun `without arrows, boxes and groups follow the order they were written in, not the boxes first`() {
        val placement = GraphLayout(LayoutOptions(maxWidth = 1000f)).place(LayoutGraph(
            boxes = listOf(LayoutBox("A", 60f, 30f), LayoutBox("C", 60f, 30f), LayoutBox("X", 60f, 30f)),
            groups = listOf(LayoutGroup("B", 40f, 16f, listOf("X"))),
            order = listOf("A", "B", "X", "C")
        ))
        val a = placement.boxes.getValue("A")
        val b = placement.groups.getValue("B")
        val c = placement.boxes.getValue("C")
        assertTrue("$a $b $c", a.right <= b.left && b.right <= c.left)
    }

    @Test
    fun `under a title wider than its chain, the chain stands in the middle of its group`() {
        val placement = GraphLayout(LayoutOptions(maxWidth = 1000f)).place(LayoutGraph(
            boxes = listOf(LayoutBox("A", 60f, 30f), LayoutBox("B", 60f, 30f)),
            edges = listOf(LayoutEdge("A", "B")),
            groups = listOf(LayoutGroup("G", 300f, 16f, listOf("A", "B")))
        ))
        val group = placement.groups.getValue("G")
        for (id in listOf("A", "B")) {
            val box = placement.boxes.getValue(id)
            assertTrue("$box in $group", kotlin.math.abs((box.left + box.right) / 2 - (group.left + group.right) / 2) < 1f)
        }
    }

    @Test
    fun `a narrow last part stands beside the one before rather than alone on its line`() {
        // Two wide parts and a narrow one, in a room a little higher than wide: on two lines either
        // way, as big, one line or three smaller; the narrow one beside the second leaves less
        // empty room than alone under the first two
        val placement = GraphLayout(LayoutOptions(maxWidth = 2000f, stackAspect = 0.9f)).place(LayoutGraph(
            boxes = listOf(LayoutBox("A", 250f, 300f), LayoutBox("B", 250f, 300f), LayoutBox("C", 70f, 300f)),
            stack = listOf("A", "B", "C")
        ))
        val (a, b, c) = listOf("A", "B", "C").map { placement.boxes.getValue(it) }
        assertTrue("$a $b", a.bottom <= b.top)
        assertTrue("$b $c", kotlin.math.abs(b.top - c.top) < 0.5f && b.right <= c.left)
    }

    @Test
    fun `in a column, each part is as wide as the widest, a group's content centered, a circle kept at its size`() {
        val placement = GraphLayout(LayoutOptions(maxWidth = 2000f)).place(LayoutGraph(
            boxes = listOf(LayoutBox("a1", 100f, 30f), LayoutBox("a2", 100f, 30f), LayoutBox("a3", 100f, 30f),
                LayoutBox("b1", 60f, 30f), LayoutBox("pause", 50f, 30f), LayoutBox("dot", 30f, 30f, stretches = false)),
            groups = listOf(LayoutGroup("wide", 40f, 12f, listOf("a1", "a2", "a3")), LayoutGroup("narrow", 40f, 12f, listOf("b1"))),
            stack = listOf("wide", "pause", "narrow", "dot")
        ))
        val wide = placement.groups.getValue("wide")
        val narrow = placement.groups.getValue("narrow")
        val pause = placement.boxes.getValue("pause")
        val dot = placement.boxes.getValue("dot")
        assertTrue("$wide $narrow", kotlin.math.abs(narrow.width - wide.width) < 0.5f && kotlin.math.abs(narrow.left - wide.left) < 0.5f)
        assertTrue("$pause", kotlin.math.abs(pause.width - wide.width) < 0.5f)
        val b1 = placement.boxes.getValue("b1")
        assertTrue("$b1 in $narrow", kotlin.math.abs((b1.left + b1.right) / 2 - (narrow.left + narrow.right) / 2) < 1f)
        assertTrue("$dot", kotlin.math.abs(dot.width - 30f) < 0.5f && kotlin.math.abs((dot.left + dot.right) / 2 - (wide.left + wide.right) / 2) < 1f)
    }
}
