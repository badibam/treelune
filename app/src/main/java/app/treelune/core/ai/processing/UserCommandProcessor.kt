package app.treelune.core.ai.processing

import android.content.Context
import app.treelune.core.ai.data.DataCommand
import app.treelune.core.ai.data.ExecutableCommand
import app.treelune.core.utils.LogManager

/**
 * User command processor for transforming DataCommands from user enrichments
 *
 * Core responsibilities:
 * - Log user-specific command processing
 * - Delegate transformation to CommandTransformer (shared logic)
 * - Add user-specific validation if needed in future
 *
 * Used in chat sessions where periods like "cette semaine" are fixed
 * to absolute timestamps to ensure conversation consistency.
 */
class UserCommandProcessor(private val context: Context) {

    /**
     * Process user commands from enrichment blocks into executable commands
     *
     * @param commands List of DataCommands from user enrichments
     * @param reference Instant relative periods resolve against. The clock for a query a user
     *   is building; a routine's scheduled time for the enrichments of its starting message.
     * @return List of ExecutableCommands ready for coordinator dispatch (errors logged, returned by [process])
     */
    suspend fun processCommands(commands: List<DataCommand>, reference: Long): List<ExecutableCommand> = process(commands, reference).executableCommands

    /** As [processCommands], with why each command that could not be made was not, for whoever sends the data to say it. */
    suspend fun process(commands: List<DataCommand>, reference: Long): TransformationResult {
        LogManager.aiPrompt("UserCommandProcessor processing ${commands.size} user commands", "DEBUG")

        // Delegate to shared transformer
        val result = CommandTransformer.transformToExecutable(commands, context, reference)

        if (result.errors.isNotEmpty()) {
            LogManager.aiPrompt("UserCommandProcessor errors: ${result.errors.joinToString("; ")}", "WARN")
        }

        LogManager.aiPrompt("UserCommandProcessor generated ${result.executableCommands.size} executable commands", "DEBUG")
        return result
    }
}