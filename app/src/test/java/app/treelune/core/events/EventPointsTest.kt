package app.treelune.core.events

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What an event may carry of what a place gives (docs/CORE.md, « Events »): the entry of that tool, and each value declared, by its name or by its type alone. */
class EventPointsTest {

    private val label = EventPoints.Given("label", EventValues.Type.TEXT, "the side")
    private val number = EventPoints.Given("number", EventValues.Type.NUMBER, "the number")
    private val total = EventPoints.Given("total", EventValues.Type.NUMBER, "the total")
    private fun entry(name: String, tool: String) = EventValues.Value(name, EventValues.Type.ENTRY, tool)

    @Test
    fun `an event carries any of what the place gives`() {
        assertEquals(emptyMap<String, Any>(), EventPoints.matched(emptyList(), listOf(label), "t"))
        val all = listOf(entry("fiche", "t"), EventValues.Value("côté", EventValues.Type.TEXT), EventValues.Value("n", EventValues.Type.NUMBER))
        assertEquals(mapOf("fiche" to null, "côté" to label, "n" to number), EventPoints.matched(all, listOf(label, number), "t"))
        assertEquals(mapOf("total" to total), EventPoints.matched(listOf(EventValues.Value("total", EventValues.Type.NUMBER)), listOf(number, total), "t"))
    }

    @Test
    fun `an event asking for what the place does not give is refused`() {
        assertNull("another tool's entry", EventPoints.matched(listOf(entry("e", "other")), emptyList(), "t"))
        assertNull("a type not given", EventPoints.matched(listOf(EventValues.Value("x", EventValues.Type.YES_NO)), listOf(label), "t"))
        assertNull("one of two numbers, without its name", EventPoints.matched(listOf(EventValues.Value("x", EventValues.Type.NUMBER)), listOf(number, total), "t"))
        assertNull("twice the same", EventPoints.matched(listOf(EventValues.Value("x", EventValues.Type.TEXT), EventValues.Value("y", EventValues.Type.TEXT)), listOf(label), "t"))
        assertNull("two entries", EventPoints.matched(listOf(entry("a", "t"), entry("b", "t")), emptyList(), "t"))
    }
}
