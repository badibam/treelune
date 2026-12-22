package app.treelune.tools.sequence

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.files.FileEntity
import app.treelune.core.files.FileKind
import app.treelune.core.strings.Strings
import app.treelune.core.utils.JsonUtils
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What the lists « Start » opens show of each thing offered (docs/TOOLS.md, « Session (Sequence) »). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SequenceLaunchTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val s get() = Strings.`for`(tool = "sequence", context = context)
    private val coordinator get() = Coordinator(context)

    private fun sort(vararg keys: String) = JSONArray(keys.map { JSONObject().put("field", it).put("direction", "asc") })

    /** A library of lessons, each its name, its cycle and its level, and the session that plays them. */
    private suspend fun library(vararg lessons: Triple<String, Int?, String?>): Pair<String, JSONObject> {
        val zone = coordinator.processUserAction("zones.create", mapOf("name" to "Lessons")).data!!["zone_id"] as String
        val library = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to "notes", "config" to mapOf("name" to "Library", "extra_fields" to listOf(
            mapOf("display_name" to "Audio", "type" to "FILE", "always_visible" to false, "config" to mapOf("kinds" to listOf("AUDIO"), "max" to 1)),
            mapOf("display_name" to "Cycle", "type" to "NUMERIC", "always_visible" to false, "config" to mapOf("decimals" to 0)),
            mapOf("display_name" to "Level", "type" to "TEXT", "always_visible" to false, "config" to mapOf("length" to "SHORT"))))))
        assertTrue(library.error, library.isSuccess)
        val libraryId = library.data!!["tool_instance_id"] as String
        lessons.forEach { (name, cycle, level) ->
            val id = coordinator.processUserAction("tool_data.create", mapOf("tool_instance_id" to libraryId, "data" to mapOf("content" to name))).data!!["id"] as String
            AppDatabase.getDatabase(context).fileDao().insert(FileEntity("sound-$id", null, id, null, FileKind.AUDIO.name, "MP3", "$name.mp3", 10, null, null, 60_000L, null, 0L))
            val filled = coordinator.processUserAction("tool_data.update", mapOf("id" to id,
                "extra" to listOfNotNull("audio" to listOf("sound-$id"), cycle?.let { "cycle" to it }, level?.let { "level" to it }).toMap()))
            assertTrue(filled.error, filled.isSuccess)
        }
        return zone to JSONObject().put("name", "Listening").put(SequenceVariants.VARIANT, SequenceVariants.MEDIA)
            .put(SequenceVariants.MEDIA_SOURCE, JSONObject().put("target", JSONObject().put("kind", "TOOL_INSTANCE").put("id", libraryId)).put("sort", sort("extra.cycle", "created_at")))
            .put(SequenceVariants.MEDIA_FIELD, "extra.audio")
    }

    private suspend fun create(zone: String, config: JSONObject) =
        coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to "sequence", "config" to JsonUtils.toMap(config)))

    @Test
    fun `a medium shows under its name the fields the config names, an empty one leaving nothing`() = runBlocking {
        val (zone, config) = library(Triple("One", 1, "Easy"), Triple("Two", 1, null), Triple("Three", null, null))
        val offered = SequenceVariants.offered(context, config)
        assertEquals("without the setting, nothing", emptyMap<String, String>(), SequenceVariants.mediaDetails(context, config, offered, s))

        config.put(SequenceVariants.MEDIA_LIST_SHOWN, JSONArray().put("extra.level").put("extra.cycle"))
        val created = create(zone, config)
        assertTrue(created.error, created.isSuccess)
        val details = SequenceVariants.mediaDetails(context, config, offered, s)
        assertEquals(listOf("Easy · 1", "1", null), offered.map { details[it["id"]] })

        assertFalse("a field its source does not have", create(zone, config.put(SequenceVariants.MEDIA_LIST_SHOWN, JSONArray().put("extra.size"))).isSuccess)
    }

    @Test
    fun `the media are grouped by the first field of their sort, those without a value last`() = runBlocking {
        val (zone, config) = library(Triple("One", 2, null), Triple("Two", null, null), Triple("Three", 1, null), Triple("Four", 2, null))
        suspend fun titles() = SequenceVariants.offered(context, config).let { offered ->
            SequenceGroups.titles(SequenceGroups.of(context, config, s), offered, context, s, app.treelune.core.reading.FieldReading::valueAt)
        }
        assertEquals("not asked to", null, titles())

        config.put(SequenceGroups.KEY, true)
        assertEquals(listOf("Cycle 1", "Cycle 2", "Cycle 2", s.shared("group_by_without").format("Cycle")), titles())

        // A first field that makes no groups: saved all the same, ungrouped, the config naming it
        config.getJSONObject(SequenceVariants.MEDIA_SOURCE).put("sort", sort("extra.level", "extra.cycle"))
        val created = create(zone, config)
        assertTrue(created.error, created.isSuccess)
        assertEquals(null, titles())
        assertEquals(s.tool("group_by_sort_unfit").format("Level"), SequenceGroups.refusal(SequenceGroups.of(context, config, s), s))
    }

    @Test
    fun `the programs are grouped by the first field of their sort, and say when they have none`() = runBlocking {
        fun program(id: String, values: JSONObject) = JSONObject().put("id", id).put("name", id).put("values", values)
        val config = JSONObject().put(SequenceVariants.VARIANT, SequenceVariants.PROGRAMS).put(SequenceGroups.KEY, true)
            .put(SequenceVariants.PROGRAM_FIELDS, JSONArray().put(JSONObject().put("name", "kind").put("display_name", "Kind").put("type", "CHOICE").put("always_visible", false)
                .put("config", JSONObject().put("options", JSONArray().put(JSONObject().put("value", "strength").put("label", "Strength")).put(JSONObject().put("value", "supple").put("label", "Supple"))))))
            .put(SequenceVariants.PROGRAMS, JSONArray().put(program("a", JSONObject().put("kind", "supple"))).put(program("b", JSONObject())).put(program("c", JSONObject().put("kind", "strength"))))
        assertEquals(s.tool("group_by_sort_none"), SequenceGroups.refusal(SequenceGroups.of(context, config, s), s))

        config.put(SequenceVariants.PROGRAM_SORT, sort("data.kind"))
        val by = SequenceGroups.of(context, config, s)
        assertEquals(null, SequenceGroups.refusal(by, s))
        assertEquals(listOf("Strength", "Supple", s.shared("group_by_without").format("Kind")),
            SequenceGroups.titles(by, SequenceVariants.offeredPrograms(context, config, s), context, s, SequenceVariants::programValue))
    }
}
