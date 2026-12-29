package app.treelune.tools.questionnaire

import android.content.Context
import android.net.Uri
import app.treelune.core.ai.prompts.SchemaNotation
import app.treelune.core.coordinator.CancellationToken
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import app.treelune.core.fields.settings.SettingsSchemaGenerator
import app.treelune.core.selection.TimeResolver
import app.treelune.core.services.BackupService
import app.treelune.core.strings.Strings
import app.treelune.core.tools.ToolConfigSettings
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * A questionnaire's question asked only if its condition holds (`ask_if`, docs/TOOLS.md,
 * « Questionnaire »): the condition kept by every write of the tool's config, refused at the
 * writing when it reads what it may not; the passing judged question by question
 * (`questionnaire.next`), an answer whose question becomes skipped erased.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QuestionConditionsTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val coordinator get() = Coordinator(context)
    private val before get() = File(context.cacheDir, "before_questions.zip")
    private lateinit var zone: String

    /** The base outlives the class: the app as it was is backed up first, and restored after. */
    @Before
    fun setUp() = runBlocking {
        backUpTo(before)
        val created = coordinator.processUserAction("zones.create", mapOf("name" to "Evening"))
        assertTrue(created.error, created.isSuccess)
        zone = created.data!!["zone_id"] as String
    }

    @After
    fun restore() = runBlocking { restoreFrom(before) }

    private suspend fun backUpTo(file: File) {
        val service = BackupService(context)
        val token = CancellationToken()
        assertTrue(service.writeZip(file.outputStream(), service.build(token)!!, token))
    }

    private suspend fun restoreFrom(file: File) {
        val restored = coordinator.processUserAction("backup.import", mapOf("uri" to Uri.fromFile(file).toString()))
        assertTrue(restored.error, restored.isSuccess)
    }

    private fun question(name: String, type: String, askIf: Map<String, Any?>? = null, config: Map<String, Any?>? = null) = buildMap<String, Any?> {
        put("name", name); put("display_name", name); put("type", type); put("always_visible", false)
        askIf?.let { put("ask_if", it) }
        (config ?: mapOf("decimals" to 0).takeIf { type == "NUMERIC" })?.let { put("config", it) }
    }

    private fun compared(field: String, op: String, value: Any?, part: String? = null) = buildMap<String, Any?> {
        put("left", buildMap { put("field", field); part?.let { put("part", it) } })
        put("op", op)
        value?.let { put("right", mapOf("constant" to it)) }
    }

    private suspend fun create(vararg questions: Map<String, Any?>) = coordinator.processUserAction("tools.create", mapOf(
        "zone_id" to zone, "tooltype" to "questionnaire", "config" to mapOf("name" to "Review", "extra_fields" to questions.toList())
    ))

    private suspend fun questionnaire(vararg questions: Map<String, Any?>): String {
        val created = create(*questions)
        assertTrue(created.error, created.isSuccess)
        return created.data!!["tool_instance_id"] as String
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun config(tool: String): Map<String, Any?> =
        (coordinator.processUserAction("tools.get", mapOf("tool_instance_id" to tool)).data!!["tool_instance"] as Map<*, *>)["config"] as Map<String, Any?>

    /** The condition stored on the question [name] of [tool]. */
    private suspend fun askIf(tool: String, name: String): Any? =
        (config(tool)["extra_fields"] as List<*>).map { it as Map<*, *> }.single { it["name"] == name }["ask_if"]

    private suspend fun update(tool: String, config: Map<String, Any?>) =
        coordinator.processUserAction("tools.update", mapOf("tool_instance_id" to tool, "config" to config))

    /** An entry to fill of [tool], planned at [at]. */
    private suspend fun toFill(tool: String, at: Long = System.currentTimeMillis(), answers: Map<String, Any?> = emptyMap()): String {
        val created = coordinator.processUserAction("tool_data.create", mapOf(
            "tool_instance_id" to tool, "timestamp" to at, "data" to emptyMap<String, Any>(), "extra" to answers, "state" to mapOf("status" to "to_fill")
        ))
        assertTrue(created.error, created.isSuccess)
        return created.data!!["id"] as String
    }

    private suspend fun answer(entry: String, name: String, value: Any?) {
        val written = coordinator.processUserAction("tool_data.update", mapOf("id" to entry, "extra" to mapOf(name to value)))
        assertTrue(written.error, written.isSuccess)
    }

    private suspend fun stored(entry: String): JSONObject =
        JSONObject(AppDatabase.getDatabase(context).toolDataDao().getById(entry)!!.extra?.takeIf { it.isNotBlank() } ?: "{}")

    private suspend fun next(tool: String, vararg params: Pair<String, Any?>) =
        coordinator.processUserAction("questionnaire.next", mapOf("tool_instance_id" to tool) + params)

    /** The question [next] gives, null once over. */
    private suspend fun asked(tool: String, vararg params: Pair<String, Any?>): Any? {
        val result = next(tool, *params)
        assertTrue(result.error, result.isSuccess)
        assertEquals(result.data!!["next"] == null, result.data!!["done"])
        return result.data!!["next"]
    }

    private val unreliable = compared("extra.reliable", "=", false)

    @Test
    fun `a question's condition outlives every write of the config`() = runBlocking {
        val tool = questionnaire(
            question("reliable", "BOOLEAN"),
            question("kind", "CHOICE", config = mapOf("options" to listOf(mapOf("value" to "rest")), "open" to true)),
            question("again", "NUMERIC", unreliable)
        )
        assertEquals(unreliable, askIf(tool, "again"))

        // Written whole, as the form and the AI send it
        val renamed = update(tool, config(tool) + ("name" to "Review 2"))
        assertTrue(renamed.error, renamed.isSuccess)
        assertEquals(unreliable, askIf(tool, "again"))

        // An open choice grown by an entry's answer
        toFill(tool, answers = mapOf("kind" to "work"))
        assertTrue(config(tool).toString(), "work" in config(tool)["extra_fields"].toString())
        assertEquals(unreliable, askIf(tool, "again"))

        val copy = coordinator.processUserAction("tools.duplicate", mapOf("tool_instance_id" to tool, "target_zone_id" to zone))
        assertTrue(copy.error, copy.isSuccess)
        assertEquals(unreliable, askIf(copy.data!!["tool_instance_id"] as String, "again"))

        val file = File(context.cacheDir, "questions.zip")
        backUpTo(file)
        restoreFrom(file)
        assertEquals(unreliable, askIf(tool, "again"))
    }

    @Test
    fun `a condition changed changes no entry`() = runBlocking {
        val tool = questionnaire(question("reliable", "BOOLEAN"), question("again", "NUMERIC", unreliable))
        val entry = toFill(tool, answers = mapOf("reliable" to false, "again" to 3))
        @Suppress("UNCHECKED_CAST")
        val fields = config(tool)["extra_fields"] as List<Map<String, Any?>>
        val changed = update(tool, config(tool) + ("extra_fields" to listOf(fields[0], fields[1] + ("ask_if" to compared("extra.reliable", "=", true)))))
        assertTrue(changed.error, changed.isSuccess)
        assertEquals(compared("extra.reliable", "=", true), askIf(tool, "again"))
        assertEquals(3, stored(entry).getInt("again"))
    }

    @Test
    fun `a condition reads the questions before it alone`() = runBlocking {
        suspend fun refused(read: String, vararg questions: Map<String, Any?>) {
            val created = create(*questions)
            assertFalse("a condition reading $read is refused", created.isSuccess)
            assertTrue(created.error, "again" in created.error!! && "extra.$read" in created.error!!)
        }
        refused("reliable", question("again", "NUMERIC", unreliable), question("reliable", "BOOLEAN"))
        refused("again", question("reliable", "BOOLEAN"), question("again", "BOOLEAN", compared("extra.again", "=", true)))

        // The question it reads removed
        val tool = questionnaire(question("reliable", "BOOLEAN"), question("again", "NUMERIC", unreliable))
        val removed = update(tool, config(tool) + ("extra_fields" to listOf((config(tool)["extra_fields"] as List<*>)[1])))
        assertFalse("a question another reads is not removed", removed.isSuccess)
        assertTrue(removed.error, "again" in removed.error!! && "extra.reliable" in removed.error!!)
    }

    @Test
    fun `only a questionnaire's question takes a condition`() = runBlocking {
        val notes = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to "notes",
            "config" to mapOf("name" to "Notes", "extra_fields" to listOf(question("reliable", "BOOLEAN"), question("again", "NUMERIC", unreliable)))))
        assertFalse(notes.isSuccess)
        assertTrue(notes.error, "ask_if" in notes.error!!)
    }

    @Test
    fun `a planned passing skips, resumes and erases`() = runBlocking {
        val tool = questionnaire(question("reliable", "BOOLEAN"), question("again", "NUMERIC", unreliable), question("mood", "NUMERIC"))
        val entry = toFill(tool)
        assertEquals("reliable", asked(tool, "id" to entry))

        answer(entry, "reliable", false)
        assertEquals("again", asked(tool, "id" to entry, "after" to "reliable"))
        answer(entry, "again", 3)
        // Resumed at the first question asked without an answer
        assertEquals("mood", asked(tool, "id" to entry))

        // Back to the first, its answer changed: the question it led to is skipped, its answer erased
        answer(entry, "reliable", true)
        val result = next(tool, "id" to entry, "after" to "reliable")
        assertTrue(result.error, result.isSuccess)
        assertEquals("mood", result.data!!["next"])
        assertEquals(listOf("again"), result.data!!["erased"])
        assertFalse(stored(entry).has("again"))

        assertNull(asked(tool, "id" to entry, "after" to "mood"))
        assertFalse(next(tool, "id" to entry, "after" to "nothing").isSuccess)
    }

    @Test
    fun `a planned passing judged on the answers held writes nothing, its own entry still not counted`() = runBlocking {
        val tool = questionnaire(question("reliable", "BOOLEAN"), question("again", "NUMERIC", unreliable), question("mood", "NUMERIC"))
        val entry = toFill(tool)
        answer(entry, "reliable", false)
        answer(entry, "again", 3)
        // The change of the first not stored yet: what the screen holds decides
        val result = next(tool, "id" to entry, "answers" to mapOf("reliable" to true, "again" to 3), "after" to "reliable")
        assertTrue(result.error, result.isSuccess)
        assertEquals("mood", result.data!!["next"])
        assertEquals(listOf("again"), result.data!!["erased"])
        assertEquals(3, stored(entry).getInt("again"))
    }

    @Test
    fun `on demand nothing is written, the answers to drop are named`() = runBlocking {
        val tool = questionnaire(question("reliable", "BOOLEAN"), question("again", "NUMERIC", unreliable), question("mood", "NUMERIC"))
        assertEquals("reliable", asked(tool, "answers" to emptyMap<String, Any?>()))
        val result = next(tool, "answers" to mapOf("reliable" to true, "again" to 3), "after" to "reliable")
        assertTrue(result.error, result.isSuccess)
        assertEquals("mood", result.data!!["next"])
        assertEquals(listOf("again"), result.data!!["erased"])
    }

    @Test
    fun `an answer left empty skips the question that reads it, absence asked for excepted`() = runBlocking {
        val tool = questionnaire(
            question("reliable", "BOOLEAN"), question("again", "NUMERIC", unreliable),
            question("why", "TEXT", mapOf("any" to listOf(unreliable, compared("extra.reliable", "absent", null))), mapOf("length" to "SHORT"))
        )
        assertEquals("why", asked(tool, "answers" to emptyMap<String, Any?>(), "after" to "reliable"))
    }

    @Test
    fun `an answer erased on the way is read by no condition after it`() = runBlocking {
        val tool = questionnaire(question("reliable", "BOOLEAN"), question("again", "NUMERIC", unreliable),
            question("more", "NUMERIC", compared("extra.again", ">", 1)), question("mood", "NUMERIC"))
        val result = next(tool, "answers" to mapOf("reliable" to true, "again" to 3, "more" to 5), "after" to "reliable")
        assertEquals("mood", result.data!!["next"])
        assertEquals(listOf("again", "more"), result.data!!["erased"])
    }

    @Test
    fun `a condition reads the moment the answers are about, its time and its day`() = runBlocking {
        val tool = questionnaire(
            question("morning", "NUMERIC", compared("state.planned_at", "<", "12:00", "TIME")),
            question("monday", "NUMERIC", compared("state.planned_at", "in", listOf("MONDAY"), "WEEKDAY")),
            question("always", "NUMERIC")
        )
        val zoneId = app.treelune.core.utils.AppConfigManager.getDateTimeConfig().getZoneId()
        fun at(day: Int, hour: Int) = java.time.ZonedDateTime.of(2026, 12, day, hour, 0, 0, 0, zoneId).toInstant().toEpochMilli()
        // The 7th is a Monday; judged now, long after, the moment planned alone counts
        assertEquals("morning", asked(tool, "id" to toFill(tool, at(8, 8))))
        assertEquals("always", asked(tool, "id" to toFill(tool, at(8, 20))))
        assertEquals("monday", asked(tool, "id" to toFill(tool, at(7, 20))))
        assertEquals("monday", asked(tool, "answers" to emptyMap<String, Any?>(), "planned_at" to at(7, 20)))
    }

    @Test
    fun `a mandatory question asked holds the end, whoever fills, one skipped never`() = runBlocking {
        val tool = questionnaire(
            question("quiet", "BOOLEAN") + ("required" to true),
            question("sound", "TEXT", askIf = compared("extra.quiet", "=", false), config = mapOf("length" to "SHORT")) + ("required" to true),
            question("note", "TEXT", config = mapOf("length" to "SHORT")))
        suspend fun complete(entry: String) = coordinator.processUserAction("questionnaire.complete", mapOf("tool_instance_id" to tool, "id" to entry))
        suspend fun missing(vararg answers: Pair<String, Any?>) =
            coordinator.processUserAction("questionnaire.next", mapOf("tool_instance_id" to tool, "after" to "note", "answers" to mapOf(*answers))).data!!["missing"]
        suspend fun filled(answers: Map<String, Any?>) = coordinator.processUserAction("tool_data.create", mapOf("tool_instance_id" to tool, "timestamp" to 1_000L,
            "data" to emptyMap<String, Any>(), "extra" to answers, "state" to mapOf("status" to "filled")))

        // The screen's end: what is missing, in the list's order; a « no » is an answer, blanks are none
        assertEquals(listOf("quiet"), missing("note" to "n"))
        assertEquals(listOf("sound"), missing("quiet" to false, "sound" to "  "))
        assertEquals(emptyList<String>(), missing("quiet" to true))

        val entry = toFill(tool)
        val refused = complete(entry)
        assertFalse(refused.isSuccess)
        assertTrue(refused.error, "quiet" in refused.error!!)
        answer(entry, "quiet", false)
        assertTrue(complete(entry).error!!.contains("sound"))
        answer(entry, "sound", "rain")
        complete(entry).let { assertTrue(it.error, it.isSuccess) }
        // Filled, it is corrected freely
        coordinator.processUserAction("tool_data.update", mapOf("id" to entry, "extra" to mapOf("sound" to JSONObject.NULL))).let { assertTrue(it.error, it.isSuccess) }

        assertFalse("written filled at once", filled(mapOf("note" to "n")).isSuccess)
        filled(mapOf("quiet" to true)).let { assertTrue(it.error, it.isSuccess) }
        // Ignoring asks for nothing
        assertTrue(coordinator.processUserAction("questionnaire.ignore", mapOf("tool_instance_id" to tool, "id" to toFill(tool))).isSuccess)
    }

    @Test
    fun `an entry is not counted by its own conditions`() = runBlocking {
        val tool = questionnaire(question("weight", "NUMERIC"), question("mood", "NUMERIC"))
        val unanswered = mapOf("left" to mapOf("reading" to mapOf(
            "selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to tool), "filters" to listOf(compared("extra.weight", "present", null))),
            "reduction" to "COUNT"
        )), "op" to "=", "right" to mapOf("constant" to 0))
        @Suppress("UNCHECKED_CAST")
        val fields = config(tool)["extra_fields"] as List<Map<String, Any?>>
        val updated = update(tool, config(tool) + ("extra_fields" to listOf(fields[0] + ("ask_if" to unanswered), fields[1])))
        assertTrue(updated.error, updated.isSuccess)

        val first = toFill(tool)
        assertEquals("weight", asked(tool, "id" to first))
        answer(first, "weight", 70)
        // Come back to: its own answer is not counted, so it is neither skipped nor erased
        val again = next(tool, "id" to first)
        assertTrue(again.error, again.isSuccess)
        assertEquals("mood", again.data!!["next"])
        assertEquals(emptyList<String>(), again.data!!["erased"])
        assertEquals(70, stored(first).getInt("weight"))
        // Another entry counts it
        assertEquals("mood", asked(tool, "id" to toFill(tool)))
    }

    @Test
    fun `a condition that no longer reads is said, naming its question`() = runBlocking {
        val source = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone, "tooltype" to "notes", "config" to mapOf("name" to "Source")))
        assertTrue(source.error, source.isSuccess)
        val sourceId = source.data!!["tool_instance_id"] as String
        val none = mapOf("left" to mapOf("reading" to mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to sourceId)), "reduction" to "COUNT")),
            "op" to "=", "right" to mapOf("constant" to 0))
        val tool = questionnaire(question("again", "NUMERIC", none))
        assertEquals("again", asked(tool, "answers" to emptyMap<String, Any?>()))
        // Deleted under it, whatever the app asks first
        AppDatabase.getDatabase(context).toolInstanceDao().deleteToolInstanceById(sourceId)
        val broken = next(tool, "answers" to emptyMap<String, Any?>())
        assertFalse("a broken condition is an error, never a skip", broken.isSuccess)
        assertTrue(broken.error, "again" in broken.error!!)
    }

    @Test
    fun `the schema the AI reads says a question's condition, and another tool's fields have none`() {
        val text = Strings.`for`(context = context)::shared
        fun notation(type: app.treelune.core.tools.ToolTypeContract) = SchemaNotation.render(
            app.treelune.core.ai.prompts.SchemaModelView.forModel(SettingsSchemaGenerator.generate(ToolConfigSettings.nodes(type, context), text), TimeResolver.at(0).zone))
        assertTrue("ask_if" in notation(QuestionnaireToolType))
        assertNotNull(app.treelune.core.tools.ToolTypeManager.getToolType("notes"))
        assertFalse("ask_if" in notation(app.treelune.core.tools.ToolTypeManager.getToolType("notes")!!))
    }
}
