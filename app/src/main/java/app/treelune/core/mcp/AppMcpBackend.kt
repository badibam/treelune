package app.treelune.core.mcp

import app.treelune.core.ai.prompts.DesignGuide
import android.content.Context
import app.treelune.core.ai.data.AICommands
import app.treelune.core.ai.data.CommandKind
import app.treelune.core.ai.data.CommandStatus
import app.treelune.core.ai.data.DataCommand
import app.treelune.core.ai.data.SystemMessageType
import app.treelune.core.ai.data.withinChars
import app.treelune.core.ai.processing.AICommandProcessor
import app.treelune.core.ai.prompts.CommandExecutor
import app.treelune.core.ai.prompts.PromptChunks
import app.treelune.core.ai.prompts.PromptManager
import app.treelune.core.ai.prompts.toPromptSection
import app.treelune.core.ai.providers.toPromptText
import app.treelune.core.coordinator.Source
import app.treelune.core.strings.Strings
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject
import java.util.UUID

/**
 * The app behind its MCP server: each command of AICommands is a tool named by its type in lower
 * case, described by its text and typed by its declaration, and runs the way the built-in AI's
 * does — AICommandProcessor, then CommandExecutor — as Source.EXTERNAL, with no session: no schema
 * is held back until sent. A write the protections guard (docs/AI.md, « Levels ») waits for the
 * user's approval, asked by a notification (McpApprovals); the client may ask before its calls too.
 * Its answer is the text the built-in AI would read, held to the chat's data threshold: an
 * action's results cut where the room ends (withinChars), the action being done; a read whole,
 * refused or in slices (McpReads).
 */
class AppMcpBackend(private val context: Context) : McpBackend {

    private val s = Strings.`for`(context = context)

    override suspend fun tools(): List<McpTool> = listOf(uploadTool(), downloadTool()) + AICommands.ALL.map { command ->
        McpTool(
            name = command.type.lowercase(),
            description = if (command.type == IMAGES) s.shared("ai_mcp_images_description") else PromptChunks.commandText(context, command),
            inputSchema = command.schema().apply {
                // A read takes where its slice starts, which the built-in AI, held otherwise, does not
                if (command.kind == CommandKind.QUERY) getJSONObject("properties").put(McpReads.PARAM,
                    JSONObject().put("type", "integer").put("description", s.shared("ai_mcp_text_from")))
            },
            readOnly = command.kind == CommandKind.QUERY
        )
    }

    override suspend fun appDoc(caller: McpCaller): String = listOf(
        s.shared("ai_mcp_context_intro"),
        PromptChunks.buildAppNotions(context)
    ).joinToString("\n\n")

    override suspend fun appContext(caller: McpCaller): String = listOfNotNull(
        PromptManager.buildLevel2Content(context, sessionId = null, sessionType = null),
        // What this client may reach, when its access is set
        PromptManager.accessText(context, McpClientAccess.read(context, caller.id)),
        PromptManager.buildAppStateContent(context)
    ).joinToString("\n\n")

    /**
     * The connector's own tool, which the app's AI has no use for: an address to send a file to,
     * once, or several under it, beside the model (McpUploads), the bytes never written by the AI itself.
     */
    private fun uploadTool() = McpTool(
        name = UPLOAD_TOOL,
        description = s.shared("ai_mcp_upload_description").format(McpUploads.TTL_SECONDS / 60, McpUploads.SEVERAL_TTL_SECONDS / 60),
        inputSchema = JSONObject()
            .put("type", "object")
            .put("properties", JSONObject()
                .put("kind", JSONObject().put("type", "string").put("enum", org.json.JSONArray(app.treelune.core.files.FileKind.entries.map { it.name })))
                .put("name", JSONObject().put("type", "string").put("minLength", 1).put("description", s.shared("ai_mcp_upload_name"))))
            .put("required", org.json.JSONArray().put("kind"))
            .put("additionalProperties", false),
        readOnly = false
    )

    private fun upload(arguments: JSONObject): McpToolResult {
        val kind = app.treelune.core.files.FileKind.entries.firstOrNull { it.name == arguments.optString("kind") }
            ?: return McpToolResult(s.shared("ai_error_param_type").format("kind", app.treelune.core.files.FileKind.entries.joinToString(", ") { it.name }), isError = true)
        // No name: several files, each named as it is sent. An empty one is refused as naming no file
        val name = if (arguments.isNull("name")) null else arguments.getString("name")
        return when (val address = McpUploads.address(context, kind, name, s::shared)) {
            is McpUploads.Address.Refused -> McpToolResult(address.message, isError = true)
            is McpUploads.Address.Ready -> McpToolResult(JSONObject().put("upload_url", address.url).put("expires_in", address.expiresIn).toString(), isError = false)
        }
    }

    /**
     * The connector's own tool, the other way: an address to fetch a kept file from, once, beside
     * the model (McpDownloads), held to the client's access as the tool `images` is.
     */
    private fun downloadTool() = McpTool(
        name = DOWNLOAD_TOOL,
        description = s.shared("ai_mcp_download_description").format(McpDownloads.TTL_SECONDS / 60),
        inputSchema = JSONObject()
            .put("type", "object")
            .put("properties", JSONObject()
                .put("id", JSONObject().put("type", "string").put("minLength", 1).put("description", s.shared("ai_mcp_download_id"))))
            .put("required", org.json.JSONArray().put("id"))
            .put("additionalProperties", false),
        readOnly = true
    )

    private suspend fun download(arguments: JSONObject, caller: McpCaller): McpToolResult {
        val id = arguments.optString("id").takeIf { it.isNotBlank() }
            ?: return McpToolResult(s.shared("service_error_missing_required_params").format("id"), isError = true)
        return when (val address = McpDownloads.address(context, id, McpClientAccess.read(context, caller.id), caller.name, s::shared)) {
            is McpDownloads.Address.Refused -> McpToolResult(address.message, isError = true)
            is McpDownloads.Address.Ready -> McpToolResult(JSONObject()
                .put("download_url", address.url)
                .put("name", address.name)
                .put("size_bytes", address.sizeBytes)
                .put("expires_in", McpDownloads.TTL_SECONDS).toString(), isError = false)
        }
    }

    override suspend fun call(name: String, arguments: JSONObject, caller: McpCaller, conversation: String): McpToolResult {
        if (name == UPLOAD_TOOL) return upload(arguments)
        if (name == DOWNLOAD_TOOL) return download(arguments, caller)
        val command = AICommands.find(name.uppercase())
            ?: return McpToolResult(s.shared("ai_error_command_unknown_type").format(name), isError = true)

        // Where a read's slice starts is the connector's, not the command's: taken out before the
        // command's params are checked
        val params = JsonUtils.toMap(arguments)
        val from = params[McpReads.PARAM]?.let { value ->
            if (command.kind != CommandKind.QUERY) return McpToolResult(
                s.shared("service_error_param_unknown").format(McpReads.PARAM, command.params.joinToString(", ") { it.name }), isError = true)
            (value as? Number)?.takeIf { it.toDouble() % 1.0 == 0.0 }?.toInt()
                ?: return McpToolResult(s.shared("ai_error_param_type").format(McpReads.PARAM, "integer"), isError = true)
        }
        val dataCommand = DataCommand(id = "mcp_${UUID.randomUUID()}", type = command.type, params = params - McpReads.PARAM)

        // A protected write waits for the user, who answers from a notification; an outside AI has
        // no session to add to the protections
        if (command.kind == CommandKind.ACTION) {
            app.treelune.core.ai.validation.ValidationResolver(context).reasons(listOf(dataCommand), app.treelune.core.ai.data.SessionValidation()).single()?.let { reason ->
                val line = s.shared("external_access_approval_line").format(
                    app.treelune.core.ai.validation.ActionVerbalizerHelper.verbalizeAction(dataCommand, context), reason)
                when (McpApprovals.ask(context, caller.name, listOf(line))) {
                    McpApprovals.Answer.ALLOWED -> Unit
                    McpApprovals.Answer.REFUSED -> return McpToolResult(s.shared("external_access_approval_refused"), isError = true)
                    McpApprovals.Answer.NO_ANSWER -> return McpToolResult(
                        s.shared("external_access_approval_no_answer").format(McpApprovals.TIMEOUT_MS / 1000), isError = true)
                }
            }
        }

        val processor = AICommandProcessor(context)
        val transformation = when (command.kind) {
            CommandKind.QUERY -> processor.processDataCommands(listOf(dataCommand), System.currentTimeMillis())
            CommandKind.ACTION -> processor.processActionCommands(listOf(dataCommand))
        }
        if (transformation.errors.isNotEmpty()) return McpToolResult(transformation.errors.joinToString("\n"), isError = true)

        // The design guide's basics go once in a conversation, with the first chapters asked; the
        // same call made again, for its next slice, holds them too. A chapter asked again is sent
        // again: only the client knows what its model still holds
        val commands = if (command.type != DESIGN_GUIDE) transformation.executableCommands else {
            val first = synchronized(basicsSentWith) { basicsSentWith.getOrPut(conversation) { dataCommand.params } }
            if (first == dataCommand.params) transformation.executableCommands
            else transformation.executableCommands.filterNot { DesignGuide.isBasics(it) }
        }

        // Under the client's access, which the coordinator holds every command to
        val access = app.treelune.core.access.AccessScope(McpClientAccess.read(context, caller.id), caller.name)
        val executed = kotlinx.coroutines.withContext(access) {
            CommandExecutor(context).executeCommands(
                commands = commands,
                messageType = if (command.kind == CommandKind.QUERY) SystemMessageType.DATA_ADDED else SystemMessageType.ACTIONS_EXECUTED,
                origin = Source.EXTERNAL,
                level = "mcp",
                sessionId = null
            )
        }
        // A query's data is in its results, as the built-in AI's session puts it in the message
        val message = executed.systemMessage.let { message ->
            executed.promptResults.toPromptSection().takeIf { it.isNotEmpty() }?.let { message.copy(formattedData = it) } ?: message
        }
        val maxChars = McpAccess.maxDataChars(context)
        val failed = message.commandResults.any { it.status == CommandStatus.FAILED }
        if (command.kind == CommandKind.ACTION) {
            val held = message.withinChars(maxChars) { s.shared("ai_system_result_cut").format(it) }
            return McpToolResult(held.toPromptText(), isError = failed)
        }

        if (command.type == IMAGES && !failed) return withImages(message.toPromptText(),
            message.commandResults.flatMap { (it.data?.get("image_ids") as? List<*>).orEmpty().filterIsInstance<String>() })

        // Entries are read whole or narrowed; only a read of a single entry goes in slices
        val sliceable = command.type != "TOOL_DATA" || (dataCommand.params["limit"] as? Number)?.toInt() == 1
        return held(message.toPromptText(), maxChars, from, sliceable, failed)
    }

    /** [text] with the images [ids], whose access the command was held to; refused together past what an answer carries. */
    private suspend fun withImages(text: String, ids: List<String>): McpToolResult {
        val dao = app.treelune.core.database.AppDatabase.getDatabase(context).fileDao()
        val images = ids.map { id ->
            val (format, bytes) = app.treelune.core.files.Images.forModel(context, checkNotNull(dao.getById(id)) { "Image $id: no row" })
            McpImage(id, format.mediaType, bytes)
        }
        val most = if (McpUploads.throughNode) NODE_IMAGES_BYTES else RELAY_IMAGES_BYTES
        val total = images.sumOf { it.bytes.size }
        if (total > most) return McpToolResult(
            s.shared("ai_mcp_images_too_large").format(total / 1000, most / 1000) + "\n" + images.joinToString("\n") { "${it.id}: ${it.bytes.size / 1000} KB" }, isError = true)
        return McpToolResult(text, isError = false, images = images)
    }

    override suspend fun hold(text: String, from: Int?): McpToolResult =
        held(text, McpAccess.maxDataChars(context), from, sliceable = true, failed = false)

    private fun held(text: String, maxChars: Int, from: Int?, sliceable: Boolean, failed: Boolean): McpToolResult =
        when (val held = McpReads.hold(text, maxChars, from, sliceable, readTexts)) {
            is McpReads.Held.Sent -> McpToolResult(held.text, isError = failed)
            is McpReads.Held.Refused -> McpToolResult(held.reason, isError = true)
        }

    private val readTexts = object : McpReads.Texts {
        override fun entriesRefused(chars: Int, maxChars: Int) = s.shared("ai_mcp_read_entries_refused").format(chars, maxChars)
        override fun entriesNotSliced() = s.shared("ai_mcp_read_entries_not_sliced")
        override fun outside(from: Int, total: Int) = s.shared("ai_mcp_read_outside").format(from, total)
        override fun slice(from: Int, to: Int, total: Int) = s.shared("ai_mcp_read_slice").format(from, to, total, to)
        override fun lastSlice(from: Int, to: Int, total: Int) = s.shared("ai_mcp_read_last_slice").format(from, to, total)
    }

    override fun dateLine(): String = app.treelune.core.ai.prompts.CurrentDateLine.at(System.currentTimeMillis()) { s.shared(it) }

    override fun text(key: String): String = s.shared(key)

    private companion object {
        const val UPLOAD_TOOL = "upload_address"
        const val DOWNLOAD_TOOL = "download_address"
        const val IMAGES = "IMAGES"
        const val DESIGN_GUIDE = "DESIGN_GUIDE"
        /** The params of the DESIGN_GUIDE call that carried the basics, by conversation (its context token), the latest hundred. */
        val basicsSentWith = object : LinkedHashMap<String, Map<String, Any?>>() {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<String, Any?>>?) = size > 100
        }
        /** The most bytes of images one answer carries through the relay, under its 1 MB once in base64. */
        const val RELAY_IMAGES_BYTES = 700_000
        /** The same through the Tailscale node, where the bound is what a client takes in; chosen, not measured. */
        const val NODE_IMAGES_BYTES = 3_000_000
    }
}
