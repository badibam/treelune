package app.treelune.core.tasks

import android.content.Context
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.InetSocketAddress

/**
 * A step repeated for each element of a list an API answers (docs/CORE.md, « Tasks »,
 * `for_each`): made once per element, reading its fields, its conditions judged on each; all or
 * nothing, an element that fails undoing what the others wrote; what it gives read by no step
 * after it, and an element's field read only in a repeated step.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StepForEachTest {

    private lateinit var context: Context
    private lateinit var coordinator: Coordinator
    private lateinit var server: HttpServer
    private lateinit var zoneId: String
    private lateinit var notesId: String
    private lateinit var weightId: String

    /** What the service answers, set by each test. */
    private var answer = "{}"

    /** What the service was last sent. */
    private var sent = ""

    @Before
    fun setUp() = runBlocking {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                sent = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
                val body = answer.toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            start()
        }
        context = RuntimeEnvironment.getApplication()
        coordinator = Coordinator(context)
        zoneId = ok("zones.create", mapOf("name" to "Portuguese"))["zone_id"] as String
        notesId = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "notes", "config" to mapOf("name" to "Words")))["tool_instance_id"] as String
        weightId = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "tracking",
            "config" to mapOf("name" to "Weight", "type" to "numeric", "value" to mapOf("decimals" to 1), "units" to listOf("kg"))))["tool_instance_id"] as String
    }

    @After
    fun tearDown() = server.stop(0)

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> {
        val result = coordinator.processUserAction(action, params)
        assertTrue("$action: ${result.error}", result.isSuccess)
        return result.data!!
    }

    /** An API answering at once a list `words`, each element with [items] (name to type). */
    private suspend fun api(vararg items: Pair<String, String>): String = ok("apis.create", mapOf("name" to "Lesson ${java.util.UUID.randomUUID()}", "config" to mapOf(
        "kind" to "web", "url" to "http://127.0.0.1:${server.address.port}/", "method" to "GET", "key_in" to "none", "response" to "immediate",
        "values" to listOf(mapOf("name" to "words", "type" to "list", "path" to "words",
            "items" to items.map { (name, type) -> mapOf("name" to name, "type" to type, "path" to name) }))
    )))["api_id"] as String

    private fun item(field: String) = mapOf("item" to mapOf("field" to field))
    private val words = mapOf("result" to mapOf("step" to 0, "value" to "words"))

    private suspend fun task(steps: List<Map<String, Any?>>): String =
        ok("tasks.create", mapOf("zone_id" to zoneId, "name" to "Store", "steps" to steps))["task_id"] as String

    /** [taskId] run by hand, awaited: its run once ended. */
    private suspend fun run(taskId: String): TaskRunEntity {
        val task = AppDatabase.getDatabase(context).taskDao().get(taskId)!!
        val runId = TaskRunner.start(context, task, TaskRun.Trigger.MANUAL, System.currentTimeMillis(), awaited = true)
        return AppDatabase.getDatabase(context).taskDao().getRun(runId)!!
    }

    private suspend fun entries(toolId: String): List<Map<*, *>> =
        (ok("tool_data.get", mapOf("tool_instance_id" to toolId))["entries"] as List<*>).map { it as Map<*, *> }

    @Test
    fun aRepeatedStep_isMadeOncePerElement_readingItsFields() = runBlocking {
        answer = """{"words": [{"pt": "Bom dia", "kind": "phrase"}, {"pt": "sim", "kind": "mot"}, {"pt": "galão", "kind": "mot"}]}"""
        val taskId = task(listOf(
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to api("pt" to "text", "kind" to "text")),
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to notesId, "for_each" to words,
                "values" to mapOf("data.content" to item("pt")),
                "when" to listOf(mapOf("left" to item("kind"), "op" to "=", "right" to mapOf("constant" to "mot"))))
        ))

        val run = run(taskId)
        assertEquals(run.resultsJson, TaskRun.State.DONE.key, run.state)
        assertEquals(2, TaskRun.results(run.resultsJson)[1].repeated)
        assertEquals(setOf("sim", "galão"), entries(notesId).map { (it["data"] as Map<*, *>)["content"] }.toSet())
    }

    @Test
    fun anElementThatFails_undoesWhatTheOthersWrote() = runBlocking {
        // The second weighing has no value: its entry is refused
        answer = """{"words": [{"kg": 70}, {}]}"""
        val taskId = task(listOf(
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to api("kg" to "number")),
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to weightId, "for_each" to words,
                "values" to mapOf("name" to mapOf("constant" to "Weighing"), "data.value" to item("kg"), "data.unit" to mapOf("constant" to "kg")))
        ))

        val run = run(taskId)
        assertEquals(TaskRun.State.FAILED.key, run.state)
        assertTrue(entries(weightId).isEmpty())
    }

    @Test
    fun anEmptyList_makesItNoTime() = runBlocking {
        answer = """{"words": []}"""
        val taskId = task(listOf(
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to api("pt" to "text")),
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to notesId, "for_each" to words, "values" to mapOf("data.content" to item("pt")))
        ))

        val run = run(taskId)
        assertEquals(TaskRun.State.DONE.key, run.state)
        assertEquals(0, TaskRun.results(run.resultsJson)[1].repeated)
    }

    @Test
    fun whatARepeatedStepGives_isReadByNoStepAfterIt() = runBlocking {
        val apiId = api("pt" to "text")
        val result = coordinator.processUserAction("tasks.create", mapOf("zone_id" to zoneId, "name" to "Store", "steps" to listOf(
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to apiId),
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to notesId, "for_each" to words, "values" to mapOf("data.content" to item("pt"))),
            mapOf("kind" to TaskSteps.UPDATE_ENTRY, "tool_instance_id" to notesId, "entry" to mapOf("result" to mapOf("step" to 1)),
                "values" to mapOf("data.content" to mapOf("constant" to "seen")))
        )))
        assertFalse(result.isSuccess)
    }

    @Test
    fun anElementsField_isReadOnlyInARepeatedStep() = runBlocking {
        val apiId = api("pt" to "text")
        val result = coordinator.processUserAction("tasks.create", mapOf("zone_id" to zoneId, "name" to "Store", "steps" to listOf(
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to apiId),
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to notesId, "values" to mapOf("data.content" to item("pt")))
        )))
        assertFalse(result.isSuccess)
    }

    /** Weighings named after the words of the answer, at [kg], an entry already holding a name [then] (skip or update). */
    private suspend fun storing(then: String, kg: Int): String {
        answer = """{"words": [{"pt": "sim"}, {"pt": "galão"}]}"""
        return task(listOf(
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to api("pt" to "text")),
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to weightId, "for_each" to words,
                "values" to mapOf("name" to item("pt"), "data.value" to mapOf("constant" to kg), "data.unit" to mapOf("constant" to "kg")),
                "existing" to mapOf("field" to "name", "then" to then))
        ))
    }

    private suspend fun weighings(): Map<Any?, Number> = entries(weightId).associate { it["name"] to (it["data"] as Map<*, *>)["value"] as Number }

    @Test
    fun anEntryAlreadyThere_isLeftAsItIs_notCreatedTwice() = runBlocking {
        ok("tool_data.create", mapOf("tool_instance_id" to weightId, "name" to "sim", "data" to mapOf("value" to 70, "unit" to "kg")))
        val run = run(storing("skip", 5))

        assertEquals(TaskRun.State.DONE.key, run.state)
        assertEquals(mapOf("sim" to 70.0, "galão" to 5.0), weighings().mapValues { it.value.toDouble() })
    }

    @Test
    fun anEntryAlreadyThere_isChanged_whenSaidSo() = runBlocking {
        ok("tool_data.create", mapOf("tool_instance_id" to weightId, "name" to "sim", "data" to mapOf("value" to 70, "unit" to "kg")))
        run(storing("update", 5))

        assertEquals(mapOf("sim" to 5.0, "galão" to 5.0), weighings().mapValues { it.value.toDouble() })
        assertEquals(2, entries(weightId).size)
    }

    @Test
    fun anEntryAlreadyThere_stopsTheRun_doneAndSaidSo_whenSaidSo() = runBlocking {
        val steps = listOf(
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to notesId, "values" to mapOf("data.content" to mapOf("constant" to "once")),
                "existing" to mapOf("field" to "data.content", "then" to TaskSteps.STOP)),
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to notesId, "values" to mapOf("data.content" to mapOf("constant" to "after")))
        )
        val taskId = task(steps)
        // The first run creates the entry and goes on
        assertEquals(TaskRun.State.DONE.key, run(taskId).state)
        assertEquals(2, entries(notesId).size)
        // The second finds it: done, the step after it not run, and why said
        val second = run(taskId)
        assertEquals(second.resultsJson, TaskRun.State.DONE.key, second.state)
        assertEquals(2, entries(notesId).size)
        val results = TaskRun.results(second.resultsJson)
        assertEquals(1, results.size)
        assertTrue(results.single().stopped != null)
    }

    /** An API taking the object `context` by POST. */
    private suspend fun takingAnObject(): String = ok("apis.create", mapOf("name" to "Maker ${java.util.UUID.randomUUID()}", "config" to mapOf(
        "kind" to "web", "url" to "http://127.0.0.1:${server.address.port}/", "method" to "POST", "key_in" to "none", "response" to "immediate",
        "inputs" to listOf(mapOf("name" to "context", "type" to "object"))
    )))["api_id"] as String

    @Test
    fun anObjectAssembled_goesToAnApi_asItIs() = runBlocking {
        ok("tool_data.create", mapOf("tool_instance_id" to notesId, "timestamp" to 1_000L, "data" to mapOf("content" to "older")))
        ok("tool_data.create", mapOf("tool_instance_id" to notesId, "timestamp" to 2_000L, "data" to mapOf("content" to "newer")))
        val latest = mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to notesId),
            "sort" to listOf(mapOf("field" to "timestamp", "direction" to "desc")), "limit" to 1),
            "attach" to mapOf("config" to true, "entries" to true), "rendering" to "readable")
        val taskId = task(listOf(
            mapOf("kind" to TaskSteps.ASSEMBLE, "object" to mapOf(
                "intro" to mapOf("text" to "Hello"),
                "memory" to mapOf("object" to mapOf("words" to mapOf("pointer" to latest))),
                "count" to mapOf("value" to mapOf("constant" to 3))
            )),
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to takingAnObject(), "inputs" to mapOf("context" to mapOf("result" to mapOf("step" to 0, "value" to "object"))))
        ))
        val run = run(taskId)
        assertEquals(run.resultsJson, TaskRun.State.DONE.key, run.state)
        val context = org.json.JSONObject(sent).getJSONObject("context")
        assertEquals("Hello", context.getString("intro"))
        assertEquals(3, context.getInt("count"))
        // The tool with its name, its newest entry alone under its labels, its id with it
        val words = context.getJSONObject("memory").getJSONObject("words")
        assertEquals("Words", words.getString("Tool"))
        val entries = words.getJSONArray("Entries")
        assertEquals(1, entries.length())
        assertEquals("newer", entries.getJSONObject(0).getString("Content"))
        assertTrue(entries.getJSONObject(0).has("id"))
    }

    /** An API taking by POST the object `context` and the text `note`, or the list `known` of entries, as [inputs] says. */
    private suspend fun taking(vararg inputs: Pair<String, String>): String = ok("apis.create", mapOf("name" to "Maker ${java.util.UUID.randomUUID()}", "config" to mapOf(
        "kind" to "web", "url" to "http://127.0.0.1:${server.address.port}/", "method" to "POST", "key_in" to "none", "response" to "immediate",
        "inputs" to inputs.map { (name, type) -> mapOf("name" to name, "type" to type) }
    )))["api_id"] as String

    private fun key(name: String) = mapOf("result" to mapOf("step" to 0, "value" to name))

    @Test
    fun eachKeyOfAnObjectAssembled_isReadAlone_underItsName() = runBlocking {
        val taskId = task(listOf(
            mapOf("kind" to TaskSteps.ASSEMBLE, "object" to mapOf(
                "context" to mapOf("object" to mapOf("mood" to mapOf("text" to "calm"))),
                "note" to mapOf("text" to "Hello")
            )),
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to taking("context" to "object", "note" to "text"),
                "inputs" to mapOf("context" to key("context"), "note" to key("note")))
        ))
        val run = run(taskId)
        assertEquals(run.resultsJson, TaskRun.State.DONE.key, run.state)
        val body = org.json.JSONObject(sent)
        assertEquals("calm", body.getJSONObject("context").getString("mood"))
        assertEquals("Hello", body.getString("note"))
        // The object stored once, its keys read from it
        assertEquals(setOf("object"), TaskRun.results(run.resultsJson)[0].values.keys)
    }

    @Test
    fun eachKey_isGiven_withTheTypeOfItsPart() = runBlocking {
        val notes = mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to notesId),
            "sort" to listOf(mapOf("field" to "timestamp", "direction" to "desc"))), "attach" to mapOf("config" to false, "entries" to true))
        val outputs = ok("tasks.outputs", mapOf("steps" to listOf(mapOf("kind" to TaskSteps.ASSEMBLE, "object" to mapOf(
            "note" to mapOf("text" to "Hello"),
            "context" to mapOf("object" to mapOf("mood" to mapOf("text" to "calm"))),
            "words" to mapOf("pointer" to notes),
            "count" to mapOf("value" to mapOf("constant" to 3))
        )))))["outputs"] as List<*>
        val types = (outputs.single() as List<*>).associate { (it as Map<*, *>)["value"] to it["type"] }
        assertEquals(mapOf("object" to "object", "note" to "text", "context" to "object", "words" to "list", "count" to "number"), types)
    }

    @Test
    fun aKeyNamedObject_isRefused() = runBlocking {
        val result = coordinator.processUserAction("tasks.create", mapOf("zone_id" to zoneId, "name" to "Store", "steps" to listOf(
            mapOf("kind" to TaskSteps.ASSEMBLE, "object" to mapOf("object" to mapOf("text" to "Hello")))
        )))
        assertFalse(result.isSuccess)
    }

    @Test
    fun aListKey_goesToAnInputOfTypeObject_alone() = runBlocking {
        val notes = mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to notesId),
            "sort" to listOf(mapOf("field" to "timestamp", "direction" to "desc"))), "attach" to mapOf("config" to false, "entries" to true))
        val assemble = mapOf("kind" to TaskSteps.ASSEMBLE, "object" to mapOf("words" to mapOf("pointer" to notes)))
        for (type in listOf("text", "list")) {
            val refused = coordinator.processUserAction("tasks.create", mapOf("zone_id" to zoneId, "name" to "Store", "steps" to listOf(
                assemble, mapOf("kind" to TaskSteps.CALL_API, "api_id" to taking("words" to type), "inputs" to mapOf("words" to key("words")))
            )))
            assertFalse(type, refused.isSuccess)
        }
        task(listOf(assemble, mapOf("kind" to TaskSteps.CALL_API, "api_id" to taking("words" to "object"), "inputs" to mapOf("words" to key("words")))))
        Unit
    }

    @Test
    fun anObject_isRefusedByAnInputThatTakesAText() = runBlocking {
        val result = coordinator.processUserAction("tasks.create", mapOf("zone_id" to zoneId, "name" to "Store", "steps" to listOf(
            mapOf("kind" to TaskSteps.ASSEMBLE, "object" to mapOf("intro" to mapOf("text" to "Hello"))),
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to api("pt" to "text"), "inputs" to emptyMap<String, Any>()),
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to notesId, "values" to mapOf("data.content" to mapOf("result" to mapOf("step" to 0, "value" to "object"))))
        )))
        assertFalse(result.isSuccess)
    }

    @Test
    fun aFailedRun_resumesAtTheStepThatFailed_withWhatTheStepsBeforeItGave() = runBlocking {
        val taskId = task(listOf(
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to notesId, "values" to mapOf("data.content" to mapOf("constant" to "context"))),
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to api("pt" to "text"))
        ))
        // The service answers what cannot be read: the run fails at its second step, the entry written
        answer = "not an answer"
        val failed = run(taskId)
        assertEquals(failed.resultsJson, TaskRun.State.FAILED.key, failed.state)
        assertEquals(1, entries(notesId).size)

        // Resumed once the service answers: the entry is not written twice
        answer = """{"words": []}"""
        val resume = coordinator.processUserAction("tasks.resume", mapOf("run_id" to failed.id, "awaited" to true))
        assertTrue(resume.error, resume.isSuccess)
        val resumed = AppDatabase.getDatabase(context).taskDao().getRun(failed.id)!!
        assertEquals(resumed.resultsJson, TaskRun.State.DONE.key, resumed.state)
        assertEquals(1, entries(notesId).size)
        val results = TaskRun.results(resumed.resultsJson)
        assertEquals(2, results.size)
        assertTrue(results.none { it.error != null })

        // Only a failed run resumes
        assertFalse(coordinator.processUserAction("tasks.resume", mapOf("run_id" to failed.id)).isSuccess)
    }

    @Test
    fun anEntryAlreadyThere_isFoundByAFieldTheStepWrites() = runBlocking {
        val result = coordinator.processUserAction("tasks.create", mapOf("zone_id" to zoneId, "name" to "Store", "steps" to listOf(
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to notesId, "values" to mapOf("data.content" to mapOf("constant" to "sim")),
                "existing" to mapOf("field" to "name", "then" to "skip"))
        )))
        assertFalse(result.isSuccess)
    }

    @Test
    fun aTextField_isAddedTo_lineAfterLine() = runBlocking {
        val peopleId = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "notes", "config" to mapOf("name" to "People",
            "extra_fields" to listOf(mapOf("display_name" to "Told", "type" to "TEXT", "always_visible" to false, "config" to mapOf("length" to "UNLIMITED"))))))["tool_instance_id"] as String
        ok("tool_data.create", mapOf("tool_instance_id" to peopleId, "data" to mapOf("content" to "fernando"), "extra" to mapOf("told" to "Has a café.")))
        answer = """{"words": [{"person": "fernando", "fact": "Has two daughters."}, {"person": "fernando", "fact": "Was born in Porto."}]}"""
        val taskId = task(listOf(
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to api("person" to "text", "fact" to "text")),
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to peopleId, "for_each" to words,
                "values" to mapOf("data.content" to item("person"), "extra.told" to item("fact")),
                "existing" to mapOf("field" to "data.content", "then" to "update"), "append" to listOf("extra.told"))
        ))

        assertEquals(TaskRun.State.DONE.key, run(taskId).state)
        val person = entries(peopleId).single()
        assertEquals("Has a café.\nHas two daughters.\nWas born in Porto.", (person["extra"] as Map<*, *>)["told"])
    }

    /** A tool of notes with a text field `told`, holding the entry `fernando`, already told something. */
    private suspend fun people(): String {
        val peopleId = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "notes", "config" to mapOf("name" to "People",
            "extra_fields" to listOf(mapOf("display_name" to "Told", "type" to "TEXT", "always_visible" to false, "config" to mapOf("length" to "UNLIMITED"))))))["tool_instance_id"] as String
        ok("tool_data.create", mapOf("tool_instance_id" to peopleId, "data" to mapOf("content" to "fernando"), "extra" to mapOf("told" to "Has a café.")))
        return peopleId
    }

    @Test
    fun aStep_repeatsOverAListReadByAPath_inTheWholeAnswer() = runBlocking {
        val peopleId = people()
        // A list no value of the API declares, found in its whole answer
        answer = """{"words": [], "form": {"facts": [{"person": "fernando", "fact": "Has two daughters."}, {"person": "ana", "fact": "Sings."}]}}"""
        val taskId = task(listOf(
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to api("pt" to "text")),
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to peopleId, "for_each" to mapOf("result" to mapOf("step" to 0, "value" to "answer.form.facts")),
                "values" to mapOf("data.content" to item("person"), "extra.told" to item("fact")),
                "existing" to mapOf("field" to "data.content", "then" to "update"), "append" to listOf("extra.told"))
        ))

        val run = run(taskId)
        assertEquals(run.resultsJson, TaskRun.State.DONE.key, run.state)
        assertEquals(mapOf("fernando" to "Has a café.\nHas two daughters.", "ana" to "Sings."),
            entries(peopleId).associate { (it["data"] as Map<*, *>)["content"] to (it["extra"] as Map<*, *>)["told"] })
    }

    @Test
    fun addingNothing_leavesWhatTheFieldHolds() = runBlocking {
        val peopleId = people()
        // An empty text, then none at all
        answer = """{"words": [{"person": "fernando", "fact": ""}, {"person": "fernando"}]}"""
        val taskId = task(listOf(
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to api("person" to "text", "fact" to "text")),
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to peopleId, "for_each" to words,
                "values" to mapOf("data.content" to item("person"), "extra.told" to item("fact")),
                "existing" to mapOf("field" to "data.content", "then" to "update"), "append" to listOf("extra.told"))
        ))

        val run = run(taskId)
        assertEquals(run.resultsJson, TaskRun.State.DONE.key, run.state)
        assertEquals("Has a café.", (entries(peopleId).single()["extra"] as Map<*, *>)["told"])
    }

    @Test
    fun aFileField_isAddedTo_byAStepPerFile_theirOrderKept() = runBlocking {
        fun files(name: String, max: Int?) = mapOf("display_name" to name, "type" to "FILE", "always_visible" to false,
            "config" to mapOf("kinds" to listOf("AUDIO")) + max?.let { mapOf("max" to it) }.orEmpty())
        suspend fun tool(name: String, vararg fields: Map<String, Any?>) = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "notes",
            "config" to mapOf("name" to name, "extra_fields" to fields.toList())))["tool_instance_id"] as String
        val soundsId = tool("Sounds", files("Sound", 1))
        val sheetsId = tool("Sheets", files("Audio", null), mapOf("display_name" to "Wanted", "type" to "TEXT", "always_visible" to false, "config" to mapOf("length" to "SHORT")))
        val dao = AppDatabase.getDatabase(context).fileDao()
        for (name in listOf("Before", "Rain", "After")) {
            val id = ok("tool_data.create", mapOf("tool_instance_id" to soundsId, "data" to mapOf("content" to name)))["id"] as String
            val row = app.treelune.core.files.FileEntity(name, null, id, null, "AUDIO", "MP3", name, 10, null, null, 1_000L, null, 0L)
            dao.insert(row)
            app.treelune.core.files.Files.file(context, row).apply { parentFile!!.mkdirs(); writeText(name) }
            ok("tool_data.update", mapOf("id" to id, "extra" to mapOf("sound" to listOf(name))))
        }
        val sheetId = ok("tool_data.create", mapOf("tool_instance_id" to sheetsId, "data" to mapOf("content" to "Evening"), "extra" to mapOf("wanted" to "Rain")))["id"] as String
        fun reading(toolId: String, field: String, vararg filters: Map<String, Any?>) = mapOf("reading" to mapOf(
            "selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to toolId), "filters" to filters.toList()), "field" to field, "reduction" to "FIRST"))
        fun sound(name: Map<String, Any?>) = reading(soundsId, "extra.sound", mapOf("left" to mapOf("field" to "data.content"), "op" to "=", "right" to name))
        fun step(input: Map<String, Any?>, append: Boolean) = mapOf("kind" to TaskSteps.UPDATE_ENTRY, "tool_instance_id" to sheetsId,
            "entry" to mapOf("constant" to sheetId), "values" to mapOf("extra.audio" to input)) + if (append) mapOf("append" to listOf("extra.audio")) else emptyMap()

        // The one in the middle is found by the name the sheet itself says
        val run = run(task(listOf(step(sound(mapOf("constant" to "Before")), false), step(sound(reading(sheetsId, "extra.wanted")), true),
            step(sound(mapOf("constant" to "After")), true))))

        assertEquals(run.resultsJson, TaskRun.State.DONE.key, run.state)
        val held = app.treelune.core.fields.FileField.ids((entries(sheetsId).single()["extra"] as Map<*, *>)["audio"])
        assertEquals(listOf("Before", "Rain", "After"), held.map { dao.getById(it)!!.name })
        assertTrue("copies of the sheet's own", held.all { dao.getById(it)!!.entryId == sheetId })
    }

    @Test
    fun addingTo_onAStepThatCreates_isRefused() = runBlocking {
        val result = coordinator.processUserAction("tasks.create", mapOf("zone_id" to zoneId, "name" to "Store", "steps" to listOf(
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to notesId, "values" to mapOf("data.content" to mapOf("constant" to "sim")),
                "append" to listOf("data.content"))
        )))
        assertFalse(result.isSuccess)
    }

    /** An API taking the list `known` by POST. */
    private suspend fun posting(): String = ok("apis.create", mapOf("name" to "Session ${java.util.UUID.randomUUID()}", "config" to mapOf(
        "kind" to "web", "url" to "http://127.0.0.1:${server.address.port}/", "method" to "POST", "key_in" to "none", "response" to "immediate",
        "inputs" to listOf(mapOf("name" to "known", "type" to "list"))
    )))["api_id"] as String

    /** The entries of the notes, in the order they happened: the oldest first, as the selection says. */
    private fun known(vararg fields: String) = mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to notesId), "fields" to fields.toList(),
        "sort" to listOf(mapOf("field" to "timestamp", "direction" to "asc"))))

    @Test
    fun entries_goToAnApi_asAList_inTheOrderTheyHappened() = runBlocking {
        val first = ok("tool_data.create", mapOf("tool_instance_id" to notesId, "timestamp" to 1_000L, "data" to mapOf("content" to "bom dia")))["id"]
        val second = ok("tool_data.create", mapOf("tool_instance_id" to notesId, "timestamp" to 2_000L, "data" to mapOf("content" to "sim")))["id"]
        val apiId = posting()

        assertEquals(TaskRun.State.DONE.key, run(task(listOf(mapOf("kind" to TaskSteps.CALL_API, "api_id" to apiId, "inputs" to mapOf("known" to known("data.content")))))).state)
        assertEquals("""["bom dia","sim"]""", org.json.JSONObject(sent).getJSONArray("known").toString())

        assertEquals(TaskRun.State.DONE.key, run(task(listOf(mapOf("kind" to TaskSteps.CALL_API, "api_id" to apiId, "inputs" to mapOf("known" to known("data.content", "id")))))).state)
        val objects = org.json.JSONObject(sent).getJSONArray("known")
        assertEquals(listOf(first to "bom dia", second to "sim"), (0 until objects.length()).map { objects.getJSONObject(it).let { o -> o.getString("id") to o.getString("content") } })
    }

    @Test
    fun aListInput_isFilledByEntriesAlone() = runBlocking {
        val result = coordinator.processUserAction("tasks.create", mapOf("zone_id" to zoneId, "name" to "Send", "steps" to listOf(
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to posting(), "inputs" to mapOf("known" to mapOf("constant" to "sim"))))))
        assertFalse(result.isSuccess)
    }

    @Test
    fun aListInput_goesByPostAlone() = runBlocking {
        val result = coordinator.processUserAction("apis.create", mapOf("name" to "Get list", "config" to mapOf(
            "kind" to "web", "url" to "http://127.0.0.1/", "method" to "GET", "key_in" to "none", "response" to "immediate",
            "inputs" to listOf(mapOf("name" to "known", "type" to "list")))))
        assertFalse(result.isSuccess)
    }

    @Test
    fun entries_goInTheOrderOfTheirDate_orOfTheirCreationInATable() = runBlocking {
        // Created out of the order of their dates: they go by their dates
        ok("tool_data.create", mapOf("tool_instance_id" to notesId, "timestamp" to 2_000L, "data" to mapOf("content" to "later")))
        ok("tool_data.create", mapOf("tool_instance_id" to notesId, "timestamp" to 1_000L, "data" to mapOf("content" to "earlier")))
        val apiId = posting()
        run(task(listOf(mapOf("kind" to TaskSteps.CALL_API, "api_id" to apiId, "inputs" to mapOf("known" to known("data.content"))))))
        assertEquals("""["earlier","later"]""", org.json.JSONObject(sent).getJSONArray("known").toString())

        // A table's rows have no date: they go as they were created
        val tableId = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "structured",
            "config" to mapOf("name" to "Episodes", "table_columns" to 0, "extra_fields" to emptyList<Any>())))["tool_instance_id"] as String
        ok("tool_data.create", mapOf("tool_instance_id" to tableId, "name" to "aire-1"))
        ok("tool_data.create", mapOf("tool_instance_id" to tableId, "name" to "pastelaria-1"))
        val rows = mapOf("selection" to mapOf("target" to mapOf("kind" to "TOOL_INSTANCE", "id" to tableId), "fields" to listOf("name"),
            "sort" to listOf(mapOf("field" to "created_at", "direction" to "asc"))))
        val run = run(task(listOf(mapOf("kind" to TaskSteps.CALL_API, "api_id" to apiId, "inputs" to mapOf("known" to rows)))))
        assertEquals(run.resultsJson, TaskRun.State.DONE.key, run.state)
        assertEquals("""["aire-1","pastelaria-1"]""", org.json.JSONObject(sent).getJSONArray("known").toString())
    }

    @Test
    fun aFileInAnElement_comesDownIntoItsEntry() = runBlocking {
        val sheetsId = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "notes", "config" to mapOf("name" to "Sheets",
            "extra_fields" to listOf(mapOf("display_name" to "Sheet", "type" to "FILE", "always_visible" to false, "config" to mapOf("kinds" to listOf("TEXT"), "max" to 1))))))["tool_instance_id"] as String
        // The service answers the same text at every address: the list, and the file it names
        answer = """{"words": [{"pt": "sim", "sheet": "http://127.0.0.1:${server.address.port}/sim.txt"}]}"""
        val taskId = task(listOf(
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to api("pt" to "text", "sheet" to "file")),
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to sheetsId, "for_each" to words,
                "values" to mapOf("data.content" to item("pt"), "extra.sheet" to item("sheet")))
        ))

        val run = run(taskId)
        assertEquals(run.resultsJson, TaskRun.State.DONE.key, run.state)
        val sheet = (entries(sheetsId).single()["extra"] as Map<*, *>)["sheet"] as List<*>
        assertEquals(1, sheet.size)
    }

    @Test
    fun anEmptyFieldInAnElement_isNone() = runBlocking {
        val sheetsId = ok("tools.create", mapOf("zone_id" to zoneId, "tooltype" to "notes", "config" to mapOf("name" to "Sheets",
            "extra_fields" to listOf(mapOf("display_name" to "Sheet", "type" to "FILE", "always_visible" to false, "config" to mapOf("kinds" to listOf("TEXT"), "max" to 1))))))["tool_instance_id"] as String
        // An empty address is no file: the element is stored without one, the call not refused
        answer = """{"words": [{"pt": "sim", "sheet": ""}]}"""
        val taskId = task(listOf(
            mapOf("kind" to TaskSteps.CALL_API, "api_id" to api("pt" to "text", "sheet" to "file")),
            mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to sheetsId, "for_each" to words,
                "values" to mapOf("data.content" to item("pt"), "extra.sheet" to item("sheet")))
        ))

        val run = run(taskId)
        assertEquals(run.resultsJson, TaskRun.State.DONE.key, run.state)
        assertEquals("sim", (entries(sheetsId).single()["data"] as Map<*, *>)["content"])
    }
}
