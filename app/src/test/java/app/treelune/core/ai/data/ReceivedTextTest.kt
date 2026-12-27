package app.treelune.core.ai.data

import app.treelune.core.ai.prompts.PromptCommandResult
import app.treelune.core.ai.prompts.sectionParts
import app.treelune.core.ai.prompts.toPromptSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Each read of a system message gives back its own text, and no other's (SystemMessage.received). */
class ReceivedTextTest {

    private fun read(name: String, status: CommandStatus = CommandStatus.SUCCESS) =
        CommandResult("tool_data.get", status, name, data = null, error = null)

    private val texts = listOf(PromptCommandResult("Weight", "12 entries"), PromptCommandResult("", ""), PromptCommandResult("Sleep", "3 entries"))

    private fun message(type: SystemMessageType = SystemMessageType.DATA_ADDED): SystemMessage {
        val results = listOf(read("weight"), read("refused", CommandStatus.FAILED), read("sleep"))
            .zip(texts.sectionParts()) { result, part -> result.copy(received = part) }
        return SystemMessage(type, results, "3 reads", texts.toPromptSection())
    }

    @Test
    fun `each read finds its text again once stored, a failed one none`() {
        val stored = SystemMessage.fromJson(message().toJson())!!
        assertEquals(listOf("# Weight\n12 entries", null, "# Sleep\n3 entries"), stored.commandResults.map { stored.received(it) })
    }

    @Test
    fun `data refused gives nothing, another text standing in its place`() {
        val refused = message(SystemMessageType.DATA_REFUSED)
        assertNull(refused.received(refused.commandResults.first()))
    }

    @Test
    fun `a message stored before gives its text to a single read, to none of several`() {
        val one = SystemMessage(SystemMessageType.DATA_ADDED, listOf(read("weight")), "1 read", "# Weight\n12 entries")
        assertEquals("# Weight\n12 entries", one.received(one.commandResults.single()))
        val two = one.copy(commandResults = listOf(read("weight"), read("sleep")))
        assertNull(two.received(two.commandResults.first()))
    }
}
