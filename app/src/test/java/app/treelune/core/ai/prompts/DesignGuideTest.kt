package app.treelune.core.ai.prompts

import android.content.Context
import app.treelune.core.ai.data.CommandStatus
import app.treelune.core.ai.data.DataCommand
import app.treelune.core.ai.data.SystemMessageType
import app.treelune.core.ai.processing.CommandTransformer
import app.treelune.core.coordinator.Source
import app.treelune.core.mcp.AppMcpBackend
import app.treelune.core.mcp.McpCaller
import java.util.UUID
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

/** The design guide as an AI receives it: its basics by themselves, before the chapters asked, each part once. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DesignGuideTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    private fun asked(vararg chapters: String) =
        DataCommand(id = UUID.randomUUID().toString(), type = "DESIGN_GUIDE", params = mapOf("chapters" to chapters.toList()))

    private val basics = "# Design guide"
    /** Only the basics hold them; their title also stands above each chapter. */
    private val principles = "## Principles"
    private val watch = "# Watching a state"
    private val ai = "# Working with an AI"

    @Test
    fun `the basics come before the chapters asked, and no part twice in a session`() = runBlocking<Unit> {
        val commands = CommandTransformer.transformToExecutable(listOf(asked("watch"), asked("watch", "ai")), context, 0L)
        assertEquals(emptyList<String>(), commands.errors)
        val executed = CommandExecutor(context).executeCommands(
            commands.executableCommands, SystemMessageType.DATA_ADDED, Source.AI, sessionId = "no-session")
        val sent = executed.promptResults.map { it.formattedData }.filter { it.isNotEmpty() }
        assertEquals(listOf(basics, watch, ai), sent.map { it.lines().first() })
        assertEquals(2, executed.systemMessage.commandResults.count { it.status == CommandStatus.CACHED })
    }

    @Test
    fun `a chapter the guide does not have is refused, naming those it has`() = runBlocking<Unit> {
        val refused = CommandTransformer.transformToExecutable(listOf(asked("watch", "sleep")), context, 0L)
        assertTrue(refused.executableCommands.isEmpty())
        val error = refused.errors.single()
        assertTrue(error, error.contains("sleep") && error.contains("practice_example"))
    }

    @Test
    fun `through the connector the basics go once in a conversation, the same call holding them again for its next slice`() = runBlocking<Unit> {
        val backend = AppMcpBackend(context)
        val conversation = UUID.randomUUID().toString()
        suspend fun read(chapter: String, token: String = conversation): String {
            val result = backend.call("design_guide", JSONObject().put("chapters", JSONArray(listOf(chapter))), McpCaller("client", "Claude"), token)
            assertFalse(result.text, result.isError)
            return result.text
        }
        assertTrue(read("watch").let { principles in it && watch in it })
        assertTrue(read("ai").let { principles !in it && ai in it })
        assertTrue(principles in read("watch"))
        assertTrue(principles in read("ai", UUID.randomUUID().toString()))
    }
}
