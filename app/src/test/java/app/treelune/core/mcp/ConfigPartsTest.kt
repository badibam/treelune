package app.treelune.core.mcp

import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.database.AppDatabase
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
import java.util.UUID

/**
 * A long config read and written by parts through the connector (ConfigChanges): a part read in
 * ISO 8601, written back so and stored in milliseconds, the parts not named exactly as they were.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConfigPartsTest {

    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun `a part is read by its path, changed alone, and a wrong path says what there is`() = runBlocking {
        val coordinator = Coordinator(context)
        val set = coordinator.processUserAction("app_config.set", mapOf("category" to "validation_config", "settings" to mapOf("validate_app" to false, "validate_past_data" to true)))
        assertTrue(set.error, set.isSuccess)
        val zone = coordinator.processUserAction("zones.create", mapOf("name" to "Stretching"))
        fun step(duration: Long) = mapOf("kind" to "step", "name" to "Hold", "length" to "fixed", "duration" to duration, "auto_next" to false)
        val created = coordinator.processUserAction("tools.create", mapOf("zone_id" to zone.data!!["zone_id"], "tooltype" to "sequence", "config" to mapOf(
            "name" to "Stretching", "variant" to "programs", "programs" to listOf(
                mapOf("name" to "Short", "steps" to listOf(step(60_000))), mapOf("name" to "Long", "steps" to listOf(step(90_500)))))))
        assertTrue(created.error, created.isSuccess)
        val tool = created.data!!["tool_instance_id"] as String
        suspend fun config() = JSONObject(AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(tool)!!.config_json)

        val id = UUID.randomUUID().toString()
        RoomOAuthStore(context).addClient(OAuthClient(id, "Claude", listOf("https://claude.ai/cb"), "hash-of-secret", 1L, null))
        suspend fun call(name: String, params: Map<String, Any?>) = AppMcpBackend(context).call(name, JsonUtils.toJSONObject(params), McpCaller(id, "Claude"), "conversation")

        val read = call("tool_config", mapOf("id" to tool, "path" to listOf("programs", "short", "steps")))
        assertFalse(read.text, read.isError)
        assertTrue(read.text, read.text.contains("PT1M"))
        assertFalse(read.text, read.text.contains("PT1M30.5S"))
        val outline = call("tool_config", mapOf("id" to tool, "outline" to true))
        assertFalse(outline.text, outline.isError)
        assertTrue(outline.text, outline.text.contains("\"chars\"") && !outline.text.contains("PT1M"))
        val lost = call("tool_config", mapOf("id" to tool, "path" to listOf("programs", "shorter")))
        assertTrue(lost.text, lost.isError && lost.text.contains("short, long"))

        val before = config()
        val written = call("update_tool", mapOf("tool_instance_id" to tool, "changes" to listOf(
            mapOf("path" to listOf("programs", "short", "steps"), "value" to listOf(step(0) + ("duration" to "PT5M"))),
            mapOf("path" to listOf("description"), "value" to "Each morning"),
            mapOf("path" to listOf("programs"), "add" to mapOf("name" to "Évening", "steps" to listOf(step(0) + ("duration" to "PT2M"))), "before" to "long"))))
        assertFalse(written.text, written.isError)
        assertTrue(written.text, written.text.contains("evening"))
        val after = config()
        val programs = after.getJSONArray("programs")
        fun duration(i: Int) = programs.getJSONObject(i).getJSONArray("steps").getJSONObject(0).getLong("duration")
        assertEquals(listOf("short", "evening", "long"), (0..2).map { programs.getJSONObject(it).getString("id") })
        assertEquals(listOf(300_000L, 120_000L, 90_500L), (0..2).map { duration(it) })
        assertEquals("Each morning", after.getString("description"))
        // What no change names is exactly what it was
        fun rest(config: JSONObject) = JsonUtils.toMap(config) - setOf("programs", "description")
        assertEquals(rest(before), rest(after))
        assertEquals(JsonUtils.toList(JSONArray().put(before.getJSONArray("programs").getJSONObject(1))), JsonUtils.toList(JSONArray().put(programs.getJSONObject(2))))

        // One wrong path, and none of them is written
        val refused = call("update_tool", mapOf("tool_instance_id" to tool, "changes" to listOf(
            mapOf("path" to listOf("description"), "value" to "Lost"), mapOf("path" to listOf("programs", "gone"), "remove" to true))))
        assertTrue(refused.text, refused.isError)
        assertEquals("Each morning", config().getString("description"))

        // What its tile shows is part of its look
        val look = call("update_tool", mapOf("tool_instance_id" to tool, "look" to mapOf("tile_show" to mapOf("show" to listOf("icon")))))
        assertFalse(look.text, look.isError)
        assertEquals("icon", config().getJSONObject("tile_show").getJSONArray("show").getString(0))
    }
}
