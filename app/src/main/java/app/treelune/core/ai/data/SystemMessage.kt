package app.treelune.core.ai.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * System message structure for AI operation results
 * Used for data requests and action execution feedback
 */
data class SystemMessage(
    val type: SystemMessageType,
    val commandResults: List<CommandResult>,  // Metadata (success/failure per command)
    val summary: String,                       // Human-readable summary for UI display
    val formattedData: String? = null,        // Complete JSON results for prompt inclusion
    /**
     * The characters of [formattedData] left out of the session's data threshold (identity
     * reads, PromptCommandResult.sizeExempt): weighed when the data is stored, never stored itself
     */
    val exemptChars: Int = 0
) {
    /**
     * What the chat folds under "Details", below the summary: the text written for the AI, or the
     * technical cause of a failure. None where formattedData is data (entries read, schemas,
     * results), which the command lines already say in words.
     */
    val details: String?
        get() = formattedData?.takeIf { type !in DATA_TYPES }

    /**
     * What [result], a read of this message, gave the AI: its own part of formattedData, which the
     * chat folds under its line; null for an action, a read that gave nothing, or once the data
     * was refused, a text for the AI standing in its place. A message stored before a result knew
     * its part gives it only when a single read filled it.
     */
    fun received(result: CommandResult): String? {
        val data = formattedData?.takeIf { type in DATA_TYPES } ?: return null
        if (result.isActionCommand || result.status != CommandStatus.SUCCESS) return null
        val part = result.received
        val text = if (part != null) data.substring(part.start.coerceAtMost(data.length), (part.start + part.length).coerceAtMost(data.length))
            else data.takeIf { commandResults.none { it.received != null } && commandResults.count { it.status == CommandStatus.SUCCESS && !it.isActionCommand } == 1 }
        return text?.trim()?.takeIf { it.isNotEmpty() }
    }

    /**
     * Serialize SystemMessage to JSON string
     */
    fun toJson(): String {
        val json = JSONObject()
        json.put("type", type.name)
        json.put("summary", summary)
        if (formattedData != null) {
            json.put("formatted_data", formattedData)
        }

        val resultsArray = JSONArray()
        for (result in commandResults) {
            val resultJson = JSONObject()
            resultJson.put("command", result.command)
            resultJson.put("status", result.status.name)
            if (result.details != null) {
                resultJson.put("details", result.details)
            }
            if (result.data != null) {
                resultJson.put("data", JSONObject(result.data as Map<*, *>))
            }
            if (result.error != null) {
                resultJson.put("error", result.error)
            }
            resultJson.put("is_action_command", result.isActionCommand)
            result.received?.let { resultJson.put("received_start", it.start).put("received_length", it.length) }
            resultsArray.put(resultJson)
        }
        json.put("command_results", resultsArray)

        return json.toString()
    }

    companion object {
        /** The types whose formattedData is data for the AI, not a text to show. */
        private val DATA_TYPES = setOf(
            SystemMessageType.DATA_ADDED,
            SystemMessageType.ACTIONS_EXECUTED,
            SystemMessageType.DATA_AWAITING_CONFIRMATION,
            SystemMessageType.SCHEMA_REQUIRED
        )

        /**
         * Deserialize SystemMessage from JSON string
         */
        fun fromJson(jsonString: String): SystemMessage? {
            return try {
                val json = JSONObject(jsonString)

                val type = SystemMessageType.valueOf(json.getString("type"))
                val summary = json.getString("summary")
                val formattedData = json.optString("formatted_data").takeIf { it.isNotEmpty() }

                val commandResults = mutableListOf<CommandResult>()
                val resultsArray = json.getJSONArray("command_results")
                for (i in 0 until resultsArray.length()) {
                    val resultJson = resultsArray.getJSONObject(i)

                    // Parse data field if present
                    val data = resultJson.optJSONObject("data")?.let { dataJson ->
                        val map = mutableMapOf<String, Any>()
                        dataJson.keys().forEach { key ->
                            map[key] = dataJson.get(key)
                        }
                        map
                    }

                    val error = resultJson.optString("error").takeIf { it.isNotEmpty() }
                    val isActionCommand = resultJson.optBoolean("is_action_command", false)

                    commandResults.add(
                        CommandResult(
                            command = resultJson.getString("command"),
                            status = CommandStatus.valueOf(resultJson.getString("status")),
                            details = resultJson.optString("details").takeIf { it.isNotEmpty() },
                            data = data,
                            error = error,
                            isActionCommand = isActionCommand,
                            received = if (resultJson.has("received_start")) TextPart(resultJson.getInt("received_start"), resultJson.getInt("received_length")) else null
                        )
                    )
                }

                SystemMessage(
                    type = type,
                    commandResults = commandResults,
                    summary = summary,
                    formattedData = formattedData
                )
            } catch (e: Exception) {
                null
            }
        }
    }
}

enum class SystemMessageType {
    DATA_ADDED,              // Data requests completed and added to context
    ACTIONS_EXECUTED,        // AI actions execution results
    LIMIT_REACHED,           // Autonomous loop limit reached (stops execution, waits for next user message)
    FORMAT_ERROR,            // AI response format error (sent to AI for correction)
    NETWORK_ERROR,           // Network/HTTP/provider errors (stored for audit, FILTERED from prompt)
    SESSION_TIMEOUT,         // Session watchdog timeout (stored for audit, FILTERED from prompt)
    INTERRUPTED,             // User interrupted autonomous loop (stored for audit, FILTERED from prompt)
    COMMUNICATION_CANCELLED, // User did not respond to communication module (sent to AI prompt for context)
    VALIDATION_CANCELLED,    // User did not validate AI actions or explicitly refused (sent to AI prompt for context)
    COMPLETED_CONFIRMATION,  // AI used completed flag, asking for confirmation: the request it is sent, in formattedData
    PROVIDER_ERROR,          // AI provider not configured or not found (stored for audit, FILTERED from prompt)
    PROVIDER_FALLBACK,       // A routine's run goes over to its fallback provider: its first choice, why it failed, who goes on (stored for audit, FILTERED from prompt)
    SCHEMA_REQUIRED,         // Entries schemas a query or a write waits on, sent to the AI; the commands were not carried out
    DATA_AWAITING_CONFIRMATION, // Data above the CHAT size threshold, kept out of the prompt until the user sends it
    DATA_REFUSED,            // Data above the size threshold not sent: refused by the user or by a routine (sent to AI to narrow its request)
    TEXT_OUTSIDE_JSON,       // Text the AI wrote around its JSON, set aside: quoted to the user in summary; the AI gets only the notice in formattedData (PromptManager)
    EMPTY_ANSWER,            // The provider answered with no text, the request asked again once (stored for audit and cost, FILTERED from prompt)
    ANSWER_CUT,              // The answer was cut at its length limit, nothing carried out: the first sent to the AI as the notice in formattedData, asked again once; the second stops (out of the prompt)
    ALWAYS_SEND_AWAITING_CONFIRMATION, // The tools sent always above their threshold, a CHAT waiting for the user's choice (out of the prompt)
    ALWAYS_SEND_ACCEPTED,    // That choice, sent: they go with every call of the session (out of the prompt; read by PromptManager.alwaysSendChoice)
    ALWAYS_SEND_REFUSED,     // That choice, not sent: the AI gets their list (out of the prompt; read by PromptManager.alwaysSendChoice)
    APP_ERROR,               // An error of the app stopped the round, its cause in formattedData (out of the prompt: the app failed, not the AI)
    ROUTINE_NO_COMMANDS   // A routine's AI answered with no command: the reminder it is sent, in formattedData
}

/**
 * Individual command execution result
 */
data class CommandResult(
    val command: String,         // Command executed (e.g., "tool_data.get")
    val status: CommandStatus,
    val details: String?,        // Verbalized action description (e.g., "Création de la zone « Santé »")
    val data: Map<String, Any>?, // Structured result data (filtered for actions, complete for queries)
    val error: String?,          // Technical error message if failed (e.g., "nom déjà existant")
    val isActionCommand: Boolean = false, // true = action (create/update/delete), false = query (get/list/stats)
    val received: TextPart? = null // Where its text stands in the message's formattedData (SystemMessage.received)
)

/** A part of a text: [length] characters from [start]. */
data class TextPart(val start: Int, val length: Int)

enum class CommandStatus {
    SUCCESS,   // Command executed successfully
    FAILED,    // Command failed due to technical error
    CANCELLED, // Command cancelled (timeout, token limit, OR user refused validation)
    CACHED     // Command was deduplicated, data already available from previous execution
}