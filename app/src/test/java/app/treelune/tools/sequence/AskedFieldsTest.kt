package app.treelune.tools.sequence

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.fields.FieldDefinition
import app.treelune.core.fields.FieldType
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The fields a session of a program fills in (SequenceVariants.ASKED_FIELDS): every field while
 * absent, a field added later included; a list, those alone, a field taken out of the tool leaving
 * it; the AI refused a field its program does not ask, unless it holds a value already; the screen
 * showing the asked ones and any holding a value.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AskedFieldsTest {

    private val context = RuntimeEnvironment.getApplication()
    private val coordinator = Coordinator(context)

    private fun field(name: String) = mapOf("name" to name, "display_name" to name.replaceFirstChar { it.uppercase() }, "type" to "TEXT")
    private val step = mapOf("kind" to "step", "name" to "Posture", "length" to "fixed", "duration" to 60_000L, "auto_next" to false)

    @Test
    fun `a program asks its own fields, the AI refused another, the screen showing the asked and the filled`() = runBlocking {
        val zone = coordinator.processUserAction("zones.create", mapOf("name" to "Yoga")).data!!["zone_id"]
        val config = mapOf("name" to "Cycle", SequenceVariants.VARIANT to SequenceVariants.PROGRAMS, "extra_fields" to listOf(field("level"), field("pain")),
            SequenceVariants.PROGRAMS to listOf(
                mapOf(SequenceVariants.PROGRAM_NAME to "Soft", SequenceVariants.ASKED_FIELDS to listOf("level", "gone"), "steps" to listOf(step)),
                mapOf(SequenceVariants.PROGRAM_NAME to "Hard", "steps" to listOf(step))))
        val created = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to "sequence", "config" to config))
        assertTrue(created.error, created.isSuccess)
        val toolId = created.data!!["tool_instance_id"] as String
        val stored = JSONObject((coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to toolId)).data!!["tool_instance"] as Map<*, *>)
            .let { @Suppress("UNCHECKED_CAST") app.treelune.core.utils.JsonUtils.toJSONObject(it["config"] as Map<String, Any?>) }.toString())
        // A name the tool does not have leaves the list; the other program asks every field
        assertEquals(setOf("level"), SequenceVariants.askedFields(stored, "soft"))
        assertEquals(null, SequenceVariants.askedFields(stored, "hard"))

        val done = coordinator.processUserAction("sequence.complete", mapOf("tool_instance_id" to toolId, "timestamp" to 1_000L, SequenceToolType.PROGRAM to "soft"))
        assertTrue(done.error, done.isSuccess)
        val id = done.data!!["id"] as String
        // The AI: the asked field passes, the other is refused naming what it asks
        val refused = coordinator.processAICommand("tool_data.update", mapOf("id" to id, "extra" to mapOf("pain" to "knee")))
        assertFalse(refused.isSuccess)
        assertTrue(refused.error, refused.error!!.contains("Level"))
        assertTrue(coordinator.processAICommand("tool_data.update", mapOf("id" to id, "extra" to mapOf("level" to "2"))).isSuccess)
        // A person may; once it holds a value, the AI may correct it
        assertTrue(coordinator.processUserAction("tool_data.update", mapOf("id" to id, "extra" to mapOf("pain" to "knee"))).isSuccess)
        assertTrue(coordinator.processAICommand("tool_data.update", mapOf("id" to id, "extra" to mapOf("pain" to "back"))).isSuccess)

        val fields = listOf(FieldDefinition("level", "Level", null, FieldType.TEXT, false, null), FieldDefinition("pain", "Pain", null, FieldType.TEXT, false, null))
        assertEquals(listOf("level"), SequenceVariants.shownFields(stored, "soft", fields, emptyMap()).map { it.name })
        assertEquals(listOf("level", "pain"), SequenceVariants.shownFields(stored, "soft", fields, mapOf("pain" to "back")).map { it.name })
        assertEquals(listOf("level", "pain"), SequenceVariants.shownFields(stored, "hard", fields, emptyMap()).map { it.name })
    }
}
