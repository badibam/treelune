package app.treelune.core.tasks

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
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
 * A tool's view read by a Task's steps (docs/CORE.md, « APIs », « Tasks »): a list sent to an API, a step
 * repeated, an object assembled, on the demo's deck Ripasso: the answers of the day, one object each with the fields kept, the line by its id, in
 * their order; what the view does not take refused when written.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ListOfViewTest {

    private val deck = "demo-italian-deck"
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var server: HttpServer

    /** What the service was last sent. */
    private var sent = ""

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                sent = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
                val body = "{}".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            start()
        }
    }

    @After
    fun tearDown() = server.stop(0)

    private suspend fun act(action: String, params: Map<String, Any?>) = Coordinator(context).processUserAction(action, params)

    private suspend fun ok(action: String, params: Map<String, Any?>): Map<String, Any?> =
        act(action, params).let { assertTrue("$action: ${it.error}", it.isSuccess); it.data.orEmpty() }

    private suspend fun api(): String = ok("apis.create", mapOf("name" to "Lesson", "config" to mapOf(
        "kind" to "web", "url" to "http://127.0.0.1:${server.address.port}/", "method" to "POST", "key_in" to "none", "response" to "immediate",
        "inputs" to listOf(mapOf("name" to "answers", "type" to "list")))))["api_id"] as String

    private fun edge(edge: String) = mapOf("relative" to mapOf("unit" to "DAY", "offset" to 0, "edge" to edge))
    private val today = mapOf("start" to edge("START"), "end" to edge("END"))

    private suspend fun create(apiId: String, view: String, fields: List<String>, period: Map<String, Any?>?) =
        act("tasks.create", mapOf("zone_id" to "demo-italian", "name" to "Send ${java.util.UUID.randomUUID()}", "steps" to listOf(mapOf("kind" to TaskSteps.CALL_API, "api_id" to apiId,
            "inputs" to mapOf("answers" to mapOf("selection" to buildMap {
                put("target", mapOf("kind" to "TOOL_INSTANCE", "id" to deck))
                put("view", view)
                period?.let { put("period", it) }
                put("fields", fields)
                if (view == "reviews") put("sort", listOf(mapOf("field" to "timestamp", "direction" to "asc")))
            }))))))

    @Test
    fun theDaysAnswers_areSentByTheFieldsKept() = runBlocking {
        app.treelune.core.demo.DemoFixture.installed(context)
        val card = (ok("study.due", mapOf("tool_instance_id" to deck, "rule" to "ALL"))["cards"] as List<*>).map { it as Map<*, *> }.first { it["kind"] == "new" }
        val line = card["source_entry"] as String
        listOf("AGAIN", "GOOD").forEach { ok("study.review", mapOf("tool_instance_id" to deck, "source_entry" to line, "direction" to card["direction"], "rating" to it)) }

        val made = create(api(), "reviews", listOf("data.source_entry", "data.stability", "data.rating"), today)
        assertTrue(made.error, made.isSuccess)
        val dao = AppDatabase.getDatabase(context).taskDao()
        val run = dao.getRun(TaskRunner.start(context, dao.get(made.data!!["task_id"] as String)!!, TaskRun.Trigger.MANUAL, System.currentTimeMillis(), awaited = true))!!
        assertEquals(run.resultsJson, TaskRun.State.DONE.key, run.state)

        val answers = JSONObject(sent).getJSONArray("answers").let { list -> (0 until list.length()).map { list.getJSONObject(it) } }
        val own = answers.filter { it.getString("source_entry") == line }
        assertEquals(listOf("AGAIN", "GOOD"), own.map { it.getString("rating") })
        assertTrue(own.all { it.getDouble("stability") > 0 && it.length() == 3 })
        val all = app.treelune.core.views.Views.of(app.treelune.core.selection.Reference(app.treelune.core.selection.ReferenceKind.TOOL_INSTANCE, deck),
            "reviews", context, app.treelune.core.strings.Strings.`for`(context = context)).rows(null, null, System.currentTimeMillis())
        assertTrue("the demo's earlier answers stay out", answers.size < all.size)
    }

    @Test
    fun whatTheViewDoesNotTake_isRefusedWhenWritten() = runBlocking {
        app.treelune.core.demo.DemoFixture.installed(context)
        val apiId = api()
        assertFalse("a field of the entries", create(apiId, "reviews", listOf("state.last_rating"), today).isSuccess)
        assertFalse("no field kept", create(apiId, "reviews", emptyList(), today).isSuccess)
        assertFalse("a view the tool does not have", create(apiId, "series", listOf("data.rating"), today).isSuccess)
        assertFalse("a period on cards", create(apiId, "cards", listOf("data.line"), today).isSuccess)
        assertTrue(create(apiId, "cards", listOf("data.line"), null).isSuccess)
    }

    private suspend fun task(vararg steps: Map<String, Any?>) =
        act("tasks.create", mapOf("zone_id" to "demo-italian", "name" to "Task ${java.util.UUID.randomUUID()}", "steps" to steps.toList()))

    private suspend fun run(made: app.treelune.core.commands.CommandResult): TaskRunEntity {
        assertTrue(made.error, made.isSuccess)
        val dao = AppDatabase.getDatabase(context).taskDao()
        return dao.getRun(TaskRunner.start(context, dao.get(made.data!!["task_id"] as String)!!, TaskRun.Trigger.MANUAL, System.currentTimeMillis(), awaited = true))!!
            .also { assertEquals(it.resultsJson, TaskRun.State.DONE.key, it.state) }
    }

    private fun selection(view: String?, period: Boolean = true) = buildMap {
        put("target", mapOf("kind" to "TOOL_INSTANCE", "id" to deck))
        view?.let { put("view", it) }
        if (period) put("period", today)
        if (view == "reviews") put("sort", listOf(mapOf("field" to "timestamp", "direction" to "asc")))
    }

    /** Two answers to a new card; its line. */
    private suspend fun answered(): String {
        val card = (ok("study.due", mapOf("tool_instance_id" to deck, "rule" to "ALL"))["cards"] as List<*>).map { it as Map<*, *> }.first { it["kind"] == "new" }
        val line = card["source_entry"] as String
        listOf("AGAIN", "GOOD").forEach { ok("study.review", mapOf("tool_instance_id" to deck, "source_entry" to line, "direction" to card["direction"], "rating" to it)) }
        return line
    }

    /** How many answers the view gives today, whatever a step makes of them. */
    private suspend fun answersOfTheDay(): Int = app.treelune.core.strings.Strings.`for`(context = context).let { s ->
        app.treelune.core.views.ViewRows.of(context, app.treelune.core.selection.EntrySelection.fromJson(JSONObject(selection("reviews"))) { s.shared(it) }, System.currentTimeMillis(), s).second.size
    }

    @Test
    fun aStep_isRepeatedOverTheDaysAnswers_readingTheViewsFields() = runBlocking {
        app.treelune.core.demo.DemoFixture.installed(context)
        answered()
        val notes = ok("tools.create", mapOf("zone_id" to "demo-italian", "tooltype" to "notes", "config" to mapOf("name" to "Seen")))["tool_instance_id"] as String
        fun repeated(view: String?, field: String) = mapOf("kind" to TaskSteps.CREATE_ENTRY, "tool_instance_id" to notes, "for_each" to mapOf("selection" to selection(view)),
            "values" to mapOf("data.content" to mapOf("item" to mapOf("field" to field))))
        run(task(repeated("reviews", "data.rating")))
        val written = (ok("tool_data.get", mapOf("tool_instance_id" to notes))["entries"] as List<*>).map { ((it as Map<*, *>)["data"] as Map<*, *>)["content"] }
        assertEquals(answersOfTheDay(), written.size)
        assertTrue("$written", "AGAIN" in written && "GOOD" in written)

        assertFalse("a period on cards, which have no date", task(repeated(null, "state.last_rating")).isSuccess)
        assertFalse("a row is no entry", task(repeated("reviews", "id")).isSuccess)
        assertFalse("a field the view does not have", task(repeated("reviews", "state.last_rating")).isSuccess)
    }

    @Test
    fun theDaysAnswers_areAssembledInAnObject_readableAndTechnical() = runBlocking {
        app.treelune.core.demo.DemoFixture.installed(context)
        val line = answered()
        val apiId = ok("apis.create", mapOf("name" to "Object", "config" to mapOf("kind" to "web", "url" to "http://127.0.0.1:${server.address.port}/", "method" to "POST",
            "key_in" to "none", "response" to "immediate", "inputs" to listOf(mapOf("name" to "all", "type" to "object")))))["api_id"] as String
        fun pointer(view: String?, rendering: String, fields: List<String>? = null) = mapOf("pointer" to mapOf("selection" to selection(view) + (fields?.let { mapOf("fields" to it) } ?: emptyMap()),
            "attach" to mapOf("config" to false, "entries" to true), "rendering" to rendering))
        fun assembled(part: Map<String, Any?>) = mapOf("kind" to TaskSteps.ASSEMBLE, "object" to mapOf("answers" to part))
        val send = mapOf("kind" to TaskSteps.CALL_API, "api_id" to apiId, "inputs" to mapOf("all" to mapOf("result" to mapOf("step" to 0, "value" to "object"))))
        suspend fun answers(part: Map<String, Any?>): List<JSONObject> {
            run(task(assembled(part), send))
            return JSONObject(sent).getJSONObject("all").getJSONArray("answers").let { list -> (0 until list.length()).map { list.getJSONObject(it) } }
        }
        val technical = answers(pointer("reviews", "technical"))
        assertEquals(answersOfTheDay(), technical.size)
        assertEquals(listOf("AGAIN", "GOOD"), technical.filter { line in it.opt("source_entry").toString() }.map { it.getString("rating") })
        val readable = answers(pointer("reviews", "readable", listOf("data.rating")))
        assertEquals(technical.size, readable.size)
        assertTrue("its id and the field kept", readable.all { it.length() == 2 })

        assertFalse("a period on cards, which have no date", task(assembled(pointer(null, "technical"))).isSuccess)
        assertFalse("a period on the view of cards", task(assembled(pointer("cards", "technical"))).isSuccess)
        assertFalse("a field the view does not have", task(assembled(pointer("reviews", "technical", listOf("state.last_rating")))).isSuccess)
    }
}
