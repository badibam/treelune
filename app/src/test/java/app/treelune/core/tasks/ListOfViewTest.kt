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
 * A list a Task sends an API, read from a tool's view (docs/CORE.md, « APIs »), on the demo's deck
 * Ripasso: the answers of the day, one object each with the fields kept, the line by its id, in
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
}
