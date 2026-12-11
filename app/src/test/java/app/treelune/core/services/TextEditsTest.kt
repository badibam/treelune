package app.treelune.core.services

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * A passage of a text field changed without sending the field whole (TextEdits): applied in
 * order, all or none, each old text found exactly once in the field as it stands at its edit,
 * refused otherwise saying absent or present N times; a field sent whole and edited refused, a
 * field that is no text refused; in a batch update, per entry.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TextEditsTest {

    private val context = RuntimeEnvironment.getApplication()
    private val coordinator = Coordinator(context)

    @Test
    fun `passages of a note changed in order, all or none, an ambiguous or absent one refusing the whole`() = runBlocking {
        val zone = coordinator.processUserAction("zones.create", mapOf("name" to "Journal")).data!!["zone_id"]
        val tool = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to "notes",
            "config" to mapOf("name" to "Notes", "extra_fields" to listOf(
                mapOf("name" to "summary", "display_name" to "Summary", "type" to "TEXT"),
                mapOf("name" to "mood", "display_name" to "Mood", "type" to "NUMERIC", "config" to mapOf("decimals" to 0))))))
        assertTrue(tool.error, tool.isSuccess)
        val toolId = tool.data!!["tool_instance_id"]
        val text = "Monday: rain.\nTuesday: the meeting is at noon.\nWednesday: rain."
        val created = coordinator.processUserAction("tool_data.create", mapOf("tool_instance_id" to toolId,
            "data" to mapOf("content" to text), "extra" to mapOf("summary" to "A wet week", "mood" to 3)))
        assertTrue(created.error, created.isSuccess)
        val id = created.data!!["id"] as String

        suspend fun entry(): Map<*, *> = coordinator.processUserAction("tool_data.get_single", mapOf("entry_id" to id)).data!!["entry"] as Map<*, *>
        suspend fun content() = (entry()["data"] as Map<*, *>)["content"]
        fun edit(field: String, old: String, new: String) = mapOf("field" to field, "old_text" to old, "new_text" to new)
        suspend fun update(vararg edits: Map<String, String>, extra: Map<String, Any?>? = null) =
            coordinator.processUserAction("tool_data.update", mapOf("id" to id, "edits" to edits.toList()) + (extra?.let { mapOf("extra" to it) } ?: emptyMap()))

        // Present twice: refused, saying so, nothing changed
        val twice = update(edit("data.content", "rain", "sun"))
        assertFalse(twice.isSuccess)
        assertTrue(twice.error, twice.error!!.contains("2"))
        // The first applies, the second is absent: the whole refused
        assertFalse(update(edit("data.content", "noon", "two"), edit("data.content", "Friday", "Saturday")).isSuccess)
        assertEquals(text, content())
        // Exact: a line end is not a space
        assertFalse(update(edit("data.content", "rain. Tuesday", "rain.\nTuesday")).isSuccess)
        // A field that is no text, one sent whole and edited, a path without its container
        assertFalse(update(edit("extra.mood", "3", "4")).isSuccess)
        assertFalse(update(edit("extra.summary", "wet", "dry"), extra = mapOf("summary" to "A dry week")).isSuccess)
        assertFalse(update(edit("content", "noon", "two")).isSuccess)

        // In order: the second reads what the first left
        val done = update(edit("data.content", "Monday: rain", "Monday: sun"), edit("data.content", "sun.\nTuesday", "sun.\nTuesday, early"),
            edit("extra.summary", "wet", "mixed"))
        assertTrue(done.error, done.isSuccess)
        assertEquals("Monday: sun.\nTuesday, early: the meeting is at noon.\nWednesday: rain.", content())
        assertEquals("A mixed week", (entry()["extra"] as Map<*, *>)["summary"])

        // In a batch, per entry
        val batch = coordinator.processUserAction("tool_data.batch_update", mapOf("tool_instance_id" to toolId,
            "entries" to listOf(mapOf("id" to id, "edits" to listOf(edit("data.content", "noon", "two"))))))
        assertTrue(batch.error, batch.isSuccess)
        assertEquals(1, (batch.data!!["updated_count"] as Number).toInt())
        assertEquals("Monday: sun.\nTuesday, early: the meeting is at two.\nWednesday: rain.", content())
    }
}
