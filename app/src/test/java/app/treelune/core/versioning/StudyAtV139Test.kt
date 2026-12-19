package app.treelune.core.versioning

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Flashcards tools become Study tools (StudyAtV139): a card's reviews one entry, their values
 * copied; a review that does not read stops everything; what read the reviews reads the view.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StudyAtV139Test {

    private fun review(id: String, at: Long, rating: String, line: String = "cane", direction: String = "d_it", due: Long = at + 1) = JSONObject()
        .put("id", id).put("tool_instance_id", "deck").put("tooltype", "flashcards").put("timestamp", at).put("created_at", at).put("updated_at", at)
        .put("data", """{"source_entry": {"kind": "ENTRY", "id": "$line"}, "direction": "$direction", "rating": "$rating"}""")
        .put("state", """{"stability": 0.21, "difficulty": 6.41, "due": $due, "fsrs_version": "fsrs-6"}""")

    private val config = """{"name": "Ripasso", "source": {"target": {"kind": "TOOL_INSTANCE", "id": "lexicon"}}, "group_by": "extra.theme", "directions": [{"key": "d_it", "name": "IT"}]}"""

    @Test
    fun `a card's reviews become the journal of one entry, in their order`() {
        val entries = StudyAtV139.entries(listOf(review("r2", 200, "GOOD"), review("r1", 100, "AGAIN"), review("r3", 150, "EASY", direction = "d_back")))
        assertEquals(setOf("r1", "r3"), entries.map { it.getString("id") }.toSet())
        val cane = entries.first { it.getString("id") == "r1" }
        assertEquals("study", cane.getString("tooltype"))
        assertTrue(cane.isNull("timestamp"))
        assertFalse(JSONObject(cane.getString("data")).has("rating"))
        val state = JSONObject(cane.getString("state"))
        val journal = state.getJSONArray("reviews")
        assertEquals(listOf("AGAIN", "GOOD"), (0 until journal.length()).map { journal.getJSONObject(it).getString("rating") })
        assertEquals(listOf(100L, 200L), (0 until journal.length()).map { journal.getJSONObject(it).getLong("at") })
        assertEquals(201L, journal.getJSONObject(1).getLong("due"))
        assertEquals("GOOD", state.getString("last_rating"))
    }

    @Test
    fun `a review that does not read gives everything up`() {
        val broken = review("r1", 100, "GOOD").put("state", JSONObject.NULL)
        assertThrows(IllegalStateException::class.java) { StudyAtV139.entries(listOf(broken, review("r2", 200, "GOOD"))) }
    }

    @Test
    fun `its grouping is a series of tiles`() {
        val next = JSONObject(StudyAtV139.config(config))
        assertEquals("lines", next.getString("content"))
        assertEquals("extra.theme", next.getJSONArray("filter_fields").getString(0))
        assertFalse(next.has("group_by"))
    }

    private val readers get() = StudyAtV139.Readers(setOf("deck"))
    private val target = """"target": {"kind": "TOOL_INSTANCE", "id": "deck"}"""

    @Test
    fun `a reading and a chart's layer read the view, a card's own untouched`() {
        val reading = JSONObject(readers.json("""{"reading": {"selection": {$target, "filters": [{"left": {"field": "state.stability"}, "op": ">", "right": {"constant": 7}}],
            "sort": [{"field": "timestamp", "direction": "desc"}]}, "field": "state.stability", "reduction": "AVERAGE"}}""")!!).getJSONObject("reading")
        assertEquals("reviews", reading.getJSONObject("selection").getString("view"))
        assertEquals("data.stability", reading.getString("field"))
        assertEquals("data.stability", reading.getJSONObject("selection").getJSONArray("filters").getJSONObject(0).getJSONObject("left").getString("field"))
        val layer = JSONObject(readers.json("""{"source": "entries", "selection": {$target, "fields": ["state.due"]}, "encoding": {"y": {"field": "state.difficulty"}}}""")!!)
        assertEquals("data.difficulty", layer.getJSONObject("encoding").getJSONObject("y").getString("field"))
        assertFalse(layer.getJSONObject("selection").has("fields"))
        assertNull(readers.json("""{"selection": {$target, "view": "cards"}, "reduction": "COUNT"}"""))
        assertNull(readers.json("""{"selection": {"target": {"kind": "TOOL_INSTANCE", "id": "other"}}, "field": "state.due", "reduction": "FIRST"}"""))
    }

    @Test
    fun `a trigger on a review hears a card changed, and a step's group is a shortcut`() {
        val trigger = JSONArray(readers.json("""[{"kind": "entry_written", "writes": ["created"], "entries": {$target, "filters": [{"left": {"field": "data.rating"}, "op": "in", "right": {"constant": ["AGAIN"]}}]}}]""")!!).getJSONObject(0)
        assertEquals(listOf("created", "updated"), trigger.getJSONArray("writes").let { a -> (0 until a.length()).map { a.getString(it) } })
        assertFalse(trigger.getBoolean("only_entering"))
        assertEquals("state.last_rating", trigger.getJSONObject("entries").getJSONArray("filters").getJSONObject(0).getJSONObject("left").getString("field"))

        val own = readers
        val step = JSONArray(own.json("""[{"kind": "tool_operation", "tool_instance_id": "deck", "operation": "due", "params": {"group": {"constant": "food"}}}]""")!!).getJSONObject(0)
        assertEquals("food", step.getJSONObject("params").getJSONObject("shortcut").getString("constant"))
        val shortcut = JSONObject(StudyAtV139.config(config, own.asked.toList())).getJSONArray("shortcuts").getJSONObject(0)
        assertEquals("food", shortcut.getJSONObject("values").getJSONArray("extra.theme").getString(0))
    }

    @Test
    fun `a backup's decks are brought whole, its other entries left alone`() {
        val other = JSONObject().put("id", "e").put("tool_instance_id", "lexicon").put("tooltype", "structured").put("data", "{}").put("state", JSONObject.NULL)
        val data = JSONObject()
            .put("tool_instances", JSONArray().put(JSONObject().put("id", "deck").put("tooltype", "flashcards").put("config_json", config))
                .put(JSONObject().put("id", "lexicon").put("tooltype", "structured").put("config_json", "{}")))
            .put("tool_data", JSONArray().put(other).put(review("r1", 100, "AGAIN")).put(review("r2", 200, "GOOD")))
        StudyAtV139.backup(data)
        assertEquals("study", data.getJSONArray("tool_instances").getJSONObject(0).getString("tooltype"))
        assertEquals(listOf("e", "r1"), data.getJSONArray("tool_data").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } })
    }
}
