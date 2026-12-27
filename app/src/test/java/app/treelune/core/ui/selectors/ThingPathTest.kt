package app.treelune.core.ui.selectors

import app.treelune.core.selection.Reference
import app.treelune.core.selection.ReferenceKind
import org.junit.Assert.assertEquals
import org.junit.Test

/** Where the input of a thing stands: the deepest thing reached is what it designates. */
class ThingPathTest {

    private val zone = Named("z1", "Health")
    private val tool = Named("t1", "Food", "structured")
    private val entry = Named("e1", "Apple")
    private val variable = Named("v1", "kcal")

    @Test
    fun `the deepest thing reached is the one designated`() {
        assertEquals(Reference(ReferenceKind.APP, null), ThingPath().reference)
        assertEquals(Reference(ReferenceKind.ZONE, "z1"), ThingPath(zone).reference)
        assertEquals(Reference(ReferenceKind.TOOL_INSTANCE, "t1"), ThingPath(zone, tool).reference)
        assertEquals(Reference(ReferenceKind.ENTRY, "e1"), ThingPath(zone, tool, entry).reference)
    }

    @Test
    fun `going back up leaves what lies below`() {
        val deep = ThingPath(zone, tool, entry)
        assertEquals(ThingPath(zone, tool), deep.upTo(ReferenceKind.TOOL_INSTANCE))
        assertEquals(ThingPath(zone), deep.upTo(ReferenceKind.ZONE))
        assertEquals(ThingPath(), deep.upTo(ReferenceKind.APP))
    }

    @Test
    fun `the path survives a rotation whole`() {
        val deep = ThingPath(zone, tool, entry)
        assertEquals(deep, ThingPath.fromJson(deep.toJson()))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `an entry is only reached through its tool`() {
        ThingPath(zone, entry = entry)
    }

    @Test
    fun `a variable is reached in its zone, and designated there`() {
        val atVariable = ThingPath(zone, variable = variable)
        assertEquals(Reference(ReferenceKind.VARIABLE, "v1"), atVariable.reference)
        assertEquals(ThingPath(zone), atVariable.upTo(ReferenceKind.ZONE))
        assertEquals(atVariable, ThingPath.fromJson(atVariable.toJson()))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a variable is not under a tool`() {
        ThingPath(zone, tool, variable = variable)
    }

    @Test
    fun `a view's row is reached through its tool and its view, which designates nothing by itself`() {
        val atView = ThingPath(zone, tool, view = Named("shortcuts", "Its shortcuts"))
        val atRow = atView.copy(row = Named("verbs", "Verbs"))
        assertEquals(false, atView.designates)
        assertEquals(true, atRow.designates)
        assertEquals(Reference(ReferenceKind.ROW, "t1", view = "shortcuts", row = "verbs"), atRow.reference)
        assertEquals(atView, atRow.upTo(ReferenceKind.ROW))
        assertEquals(ThingPath(zone, tool), atRow.upTo(ReferenceKind.TOOL_INSTANCE))
        assertEquals(atRow, ThingPath.fromJson(atRow.toJson()))
    }

    /** A browser at a tool leads to its entries and its views' rows alone; at a variable, to nothing. */
    @Test
    fun `what lies below each kind`() {
        // An event, a Task, a routine and a readout are reached through their zone, beside its tools and its variables
        assertEquals(setOf(ReferenceKind.TOOL_INSTANCE, ReferenceKind.VARIABLE, ReferenceKind.ENTRY, ReferenceKind.ROW, ReferenceKind.EVENT,
            ReferenceKind.TASK, ReferenceKind.ROUTINE, ReferenceKind.READOUT), ReferenceKind.ZONE.below)
        assertEquals(setOf(ReferenceKind.ENTRY, ReferenceKind.ROW), ReferenceKind.TOOL_INSTANCE.below)
        assertEquals(emptySet<ReferenceKind>(), ReferenceKind.VARIABLE.below)
        assertEquals(emptySet<ReferenceKind>(), ReferenceKind.EVENT.below)
    }

    /** A Task, a routine or a readout: beside its zone's tools, designated as itself, back up to its zone. */
    @Test
    fun `a Task is reached beside its zone's tools`() {
        val task = ThingPath(zone, beside = Named("t1", "Morning"), besideKind = ReferenceKind.TASK)
        assertEquals(ReferenceKind.TASK, task.kind)
        assertEquals(Reference(ReferenceKind.TASK, "t1"), task.reference)
        assertEquals(ThingPath(zone), task.upTo(ReferenceKind.ZONE))
        assertEquals(task, ThingPath.fromJson(task.toJson()))
    }
}
