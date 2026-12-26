package app.treelune.core.mcp

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** A tool the server offers, other than app_doc and app_context: its name, its text, its parameters' schema. */
data class McpTool(val name: String, val description: String, val inputSchema: JSONObject, val readOnly: Boolean)

/** An image a tool call gives back: its id, its media type, its bytes. */
class McpImage(val id: String, val mediaType: String, val bytes: ByteArray)

/** What a tool call gives back to the AI: a text, whether it failed, and the images that follow the text. */
data class McpToolResult(val text: String, val isError: Boolean, val images: List<McpImage> = emptyList())

/**
 * What the server needs from the app, kept apart so the protocol is tested without Android.
 * Every text it returns goes to the model.
 */
/** The client a message comes from, as it was authorized: what an approval names and an access holds. */
data class McpCaller(val id: String, val name: String)

interface McpBackend {
    /** The app's commands as tools (AICommands), without the context token. */
    suspend fun tools(): List<McpTool>

    /** How the app works: its notions, the same for every app and every conversation. */
    suspend fun appDoc(caller: McpCaller): String

    /** What the app holds now: the always-sent data (L2), what [caller] may reach, the app's state (L3). */
    suspend fun appContext(caller: McpCaller): String

    /** A read's [text] held to the data threshold, in slices from [from] (McpReads). */
    suspend fun hold(text: String, from: Int?): McpToolResult

    /**
     * Runs the tool [name] with [arguments] for [caller], the context token already taken out and
     * given as [conversation]: one is handed out per conversation.
     */
    suspend fun call(name: String, arguments: JSONObject, caller: McpCaller, conversation: String): McpToolResult

    /** The current date and time line, in the app's timezone, which opens every tool's answer. */
    fun dateLine(): String

    /** A text for the model, by its key (ai_prompt_chunks.xml). */
    fun text(key: String): String
}

/**
 * The app's MCP server, as JSON-RPC messages in and out (docs/EXTERNAL_ACCESS.md): it answers
 * initialize, ping, tools/list and tools/call, and nothing else. Transport, authorization and the
 * access window are around it, not in it. It presumes nothing of its client.
 *
 * The context is read in two calls, each within a client's size limit: app_doc, how the app
 * works, fixed in size, then app_context, what it holds, which grows with the app and goes in
 * slices past the data threshold. app_context needs the doc token app_doc hands out, every other
 * tool the context token app_context hands out at the head of its answer, in its first slice;
 * without it a call is refused, and the refusal says where to get it. Every tool's answer opens
 * with the current date and time.
 */
class McpServer(
    private val backend: McpBackend,
    private val tokens: ContextTokens,
    private val version: String
) {
    /**
     * The answer to the JSON-RPC message [body], or null when it asks none (a notification, or a
     * response from the client). One message at a time: a batch is refused.
     */
    suspend fun handle(body: String, caller: McpCaller): String? {
        val message = try {
            JSONObject(body)
        } catch (e: JSONException) {
            return error(JSONObject.NULL, PARSE_ERROR, "Parse error").toString()
        }
        val id = message.opt("id")
        val method = message.optString("method").takeIf { it.isNotEmpty() }
            ?: return if (id == null) null else error(id, INVALID_REQUEST, "Invalid request").toString()
        // A notification asks no answer, whatever it says
        if (id == null) return null
        val params = message.optJSONObject("params") ?: JSONObject()

        return when (method) {
            "initialize" -> result(id, initialize(params))
            "ping" -> result(id, JSONObject())
            "tools/list" -> result(id, JSONObject().put("tools", toolsList()))
            "tools/call" -> callTool(id, params, caller)
            else -> error(id, METHOD_NOT_FOUND, "Method not found: $method")
        }.toString()
    }

    private fun initialize(params: JSONObject): JSONObject {
        val asked = params.optString("protocolVersion")
        return JSONObject()
            .put("protocolVersion", if (asked in PROTOCOL_VERSIONS) asked else PROTOCOL_VERSIONS.first())
            .put("capabilities", JSONObject().put("tools", JSONObject()))
            .put("serverInfo", JSONObject().put("name", SERVER_NAME).put("version", version))
    }

    private suspend fun toolsList(): JSONArray {
        val tools = JSONArray()
        tools.put(tool(APP_DOC, backend.text("ai_mcp_app_doc_description"),
            JSONObject().put("type", "object").put("properties", JSONObject()).put("additionalProperties", false), readOnly = true))
        tools.put(tool(APP_CONTEXT, backend.text("ai_mcp_app_context_description"), JSONObject()
            .put("type", "object")
            .put("properties", JSONObject()
                .put(DOC_TOKEN, JSONObject().put("type", "string").put("description", backend.text("ai_mcp_doc_token_description")))
                .put(McpReads.PARAM, JSONObject().put("type", "integer").put("description", backend.text("ai_mcp_text_from"))))
            .put("required", JSONArray().put(DOC_TOKEN))
            .put("additionalProperties", false), readOnly = true))
        for (tool in backend.tools()) {
            val schema = JSONObject(tool.inputSchema.toString())
            schema.getJSONObject("properties").put(CONTEXT_TOKEN, JSONObject()
                .put("type", "string").put("description", backend.text("ai_mcp_context_token_description")))
            schema.put("required", (schema.optJSONArray("required") ?: JSONArray()).put(CONTEXT_TOKEN))
            tools.put(tool(tool.name, tool.description, schema, tool.readOnly))
        }
        return tools
    }

    private fun tool(name: String, description: String, schema: JSONObject, readOnly: Boolean) = JSONObject()
        .put("name", name)
        .put("description", description)
        .put("inputSchema", schema)
        .put("annotations", JSONObject().put("readOnlyHint", readOnly))

    private suspend fun callTool(id: Any, params: JSONObject, caller: McpCaller): JSONObject {
        val name = params.optString("name")
        val arguments = params.optJSONObject("arguments") ?: JSONObject()

        if (name == APP_DOC) {
            val text = backend.appDoc(caller) + "\n\n" + backend.text("ai_mcp_doc_token_line").format(tokens.issue(ContextTokens.DOC))
            return result(id, toolResult(McpToolResult(text, isError = false)))
        }
        if (name == APP_CONTEXT) {
            if (!tokens.isValid(arguments.opt(DOC_TOKEN) as? String, ContextTokens.DOC)) {
                return result(id, toolResult(McpToolResult(backend.text("ai_mcp_doc_token_missing"), isError = true)))
            }
            // The token at the head, in the first slice, whatever comes after it
            val text = backend.text("ai_mcp_context_token_line").format(tokens.issue(ContextTokens.CONTEXT)) + "\n\n" + backend.appContext(caller)
            val from = (arguments.opt(McpReads.PARAM) as? Number)?.toInt()
            return result(id, toolResult(backend.hold(text, from)))
        }
        if (backend.tools().none { it.name == name }) return error(id, INVALID_PARAMS, "Unknown tool: $name")

        // The token is the server's business: the command never sees it
        val token = arguments.opt(CONTEXT_TOKEN) as? String
        if (token == null || !tokens.isValid(token, ContextTokens.CONTEXT)) {
            return result(id, toolResult(McpToolResult(backend.text("ai_mcp_context_token_missing"), isError = true)))
        }
        val commandArguments = JSONObject(arguments.toString()).apply { remove(CONTEXT_TOKEN) }
        return result(id, toolResult(backend.call(name, commandArguments, caller, token)))
    }

    private fun toolResult(result: McpToolResult) = JSONObject()
        .put("content", JSONArray().put(textBlock(backend.dateLine() + "\n\n" + result.text)).apply {
            // Each image after the line that names it
            result.images.forEach { image ->
                put(textBlock("[image ${image.id}]"))
                put(JSONObject().put("type", "image").put("data", java.util.Base64.getEncoder().encodeToString(image.bytes)).put("mimeType", image.mediaType))
            }
        })
        .put("isError", result.isError)

    private fun textBlock(text: String) = JSONObject().put("type", "text").put("text", text)

    private fun result(id: Any, result: JSONObject) = JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result)

    private fun error(id: Any, code: Int, message: String) = JSONObject().put("jsonrpc", "2.0").put("id", id)
        .put("error", JSONObject().put("code", code).put("message", message))

    companion object {
        const val SERVER_NAME = "treelune"
        const val APP_DOC = "app_doc"
        const val APP_CONTEXT = "app_context"
        const val DOC_TOKEN = "doc_token"
        const val CONTEXT_TOKEN = "context_token"

        /** The protocol versions it speaks, the one it proposes first. */
        val PROTOCOL_VERSIONS = listOf("2025-06-18", "2025-03-26")

        const val PARSE_ERROR = -32700
        const val INVALID_REQUEST = -32600
        const val METHOD_NOT_FOUND = -32601
        const val INVALID_PARAMS = -32602
    }
}
