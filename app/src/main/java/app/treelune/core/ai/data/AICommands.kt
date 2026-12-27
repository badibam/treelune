package app.treelune.core.ai.data

import org.json.JSONArray
import org.json.JSONObject

/** Whether a command reads the data or changes it. */
enum class CommandKind { QUERY, ACTION }

/**
 * One parameter of a command, at the top of its params: its name, the JSON type its value takes
 * ("string", "integer", "number", "boolean", "array", "object"), and whether it is required.
 * What lies inside an array or an object is the business of the transformer and the service
 * the command goes to, which know the tool it names.
 */
/**
 * A parameter of a command: its name, its JSON type, whether it is required, and whether `null`
 * is a value it takes ([nullable]: an update's field that `null` empties), which its schema then says
 * — a client following the schema sends no `null` where it reads a type alone.
 */
data class CommandParam(val name: String, val type: String, val required: Boolean = false, val nullable: Boolean = false)

/**
 * A command the AI may send: its type, what it does to the data, and its parameters.
 *
 * @property docKey The string (ai_prompt_chunks.xml) holding its text for the model: what it
 *   does, each parameter in a "- `name` (type, optional|**required**)" line, its notes. Two
 *   commands may share one text (START_DURATION and STOP_DURATION).
 * @property writesEntries Whether it writes values into a tool's entries, and so waits on that
 *   tool's entries schema
 */
data class AICommand(
    val type: String,
    val kind: CommandKind,
    val params: List<CommandParam>,
    val docKey: String = "ai_command_${type.lowercase()}",
    val writesEntries: Boolean = false
) {
    /** Its params as a JSON schema: each parameter typed, the required ones listed, no other one accepted. */
    fun schema(): JSONObject = JSONObject().apply {
        put("type", "object")
        put("properties", JSONObject().apply { params.forEach { put(it.name, JSONObject().put("type", if (it.nullable) JSONArray(listOf(it.type, "null")) else it.type)) } })
        val required = params.filter { it.required }.map { it.name }
        if (required.isNotEmpty()) put("required", JSONArray(required))
        put("additionalProperties", false)
    }

    /**
     * What is wrong with [given] at the top of its params, one problem per line: a parameter it
     * does not take, one required and missing, one of the wrong type. Empty when nothing is.
     *
     * A parameter it does not take is refused rather than dropped: dropped, the command would
     * run without it, and a period the AI believed set would read the whole history.
     *
     * @param message The text of a problem, from its string key and its arguments
     */
    fun problems(given: Map<String, Any?>, message: (String, Array<Any>) -> String): List<String> {
        val known = params.associateBy { it.name }
        val names = params.joinToString(", ") { it.name }.ifEmpty { "-" }
        return buildList {
            for (name in given.keys - known.keys) add(message("service_error_param_unknown", arrayOf(name, names)))
            for (param in params) {
                val value = given[param.name]
                when {
                    value == null -> if (param.required) add(message("ai_error_param_missing", arrayOf(param.name)))
                    !holds(value, param.type) -> add(message("ai_error_param_type", arrayOf(param.name, param.type)))
                }
            }
        }
    }

    /** Whether [value], as a JSON reader hands it over, is of [type]; a whole number read as 1.0 is an integer. */
    private fun holds(value: Any, type: String): Boolean = when (type) {
        "string" -> value is String
        "integer" -> value is Number && value.toDouble() % 1.0 == 0.0
        "number" -> value is Number
        "boolean" -> value is Boolean
        "array" -> value is List<*> || value is JSONArray
        "object" -> value is Map<*, *> || value is JSONObject
        else -> throw IllegalStateException("Unknown parameter type $type")
    }
}

/**
 * The commands the AI may send, each declared once. What reads them: the forced response schema
 * (the types it lists), AICommandProcessor (the params it checks), the L1 prompt (the texts it
 * assembles, in this order), and the actions' own lists (writing entries, verbalized).
 * AICommandsTest holds each text to its declaration.
 */
object AICommands {

    private fun p(name: String, type: String, required: Boolean = false) = CommandParam(name, type, required)

    /** An optional text that `null` empties. */
    private fun emptiable(name: String) = CommandParam(name, "string", nullable = true)
    private fun query(type: String, vararg params: CommandParam) = AICommand(type, CommandKind.QUERY, params.toList())
    private fun action(type: String, vararg params: CommandParam, docKey: String? = null, writesEntries: Boolean = false) =
        AICommand(type, CommandKind.ACTION, params.toList(), docKey ?: "ai_command_${type.lowercase()}", writesEntries)

    val ALL: List<AICommand> = listOf(
        query("TOOL_DATA",
            p("id", "string", true), p("fields", "array", true), p("view", "string"), p("period", "object"), p("filters", "array"),
            p("sort", "array"), p("limit", "integer"), p("page", "integer"), p("running", "boolean")),
        query("TOOL_CONFIG", p("id", "string", true), p("path", "array"), p("outline", "boolean")),
        query("ZONE_CONTENTS", p("zone_id", "string")),
        query("PAGE_PLAN", p("zone_id", "string"), p("home", "boolean")),
        query("ZONE_CONFIG", p("id", "string", true)),
        query("ZONES"),
        query("VARIABLES", p("zone_id", "string"), p("variable", "string")),
        query("READING", p("variable", "string", true), p("at", "array"), p("period", "object"), p("filters", "array"), p("fields", "array"),
            p("sort", "array"), p("limit", "integer")),
        query("ROUTINES", p("zone_id", "string")),
        query("ROUTINE_CONFIG", p("id", "string", true)),
        query("ROUTINE_RUNS", p("routine_id", "string", true), p("period", "object"), p("limit", "integer")),
        query("ROUTINE_RUN", p("id", "string", true), p("messages", "string")),
        query("TASKS", p("zone_id", "string")),
        query("TASK_CONFIG", p("id", "string", true)),
        query("TASK_RUNS", p("task_id", "string", true), p("limit", "integer")),
        query("TASK_RUN", p("id", "string", true)),
        query("CONVERSATIONS", p("search", "string"), p("period", "object"), p("limit", "integer")),
        query("CONVERSATION", p("id", "string", true), p("messages", "string")),
        query("EVENTS", p("zone_id", "string")),
        query("READOUTS", p("zone_id", "string")),
        query("READOUT", p("id", "string", true)),
        query("APIS"),
        query("FILE", p("id", "string", true), p("start_line", "integer"), p("lines", "integer")),
        query("IMAGES", p("ids", "array", true)),
        query("FOLDERS", p("folder_id", "string"), p("path", "string")),
        query("LINK_FILE", p("folder_id", "string", true), p("path", "string", true)),
        query("EXPECT_FILES", p("files", "array", true)),
        query("IMPORT_PLAN", p("file", "string", true), p("tool_instance_id", "string", true)),
        query("CURRENT_DATETIME"),
        query("DESIGN_GUIDE", p("chapters", "array", true)),
        query("SCHEMA", p("tooltype", "string"), p("tool_instance_id", "string"), p("id", "string")),
        query("ICONS", p("categories", "array"), p("query", "array"), p("pack", "string")),
        query("APP_CONFIG", p("category", "string", true)),
        query("IDENTITIES"),
        query("BACKGROUNDS", p("owner", "string")),
        query("IDENTITY", p("id", "string", true), p("language", "string")),
        query("IDENTITY_RESOURCE", p("id", "string", true), p("key", "string", true), p("language", "string")),
        query("HISTORY", p("tool_instance_id", "string"), p("zone_id", "string"), p("period", "object"), p("limit", "integer")),

        action("CREATE_DATA", p("tool_instance_id", "string", true), p("entries", "array", true), writesEntries = true),
        action("UPDATE_DATA", p("tool_instance_id", "string", true), p("entries", "array", true), writesEntries = true),
        action("DELETE_DATA", p("tool_instance_id", "string", true), p("ids", "array", true), p("confirm_dependents", "boolean")),
        action("START_DURATION", p("tool_instance_id", "string", true), p("id", "string", true), p("field", "string", true),
            docKey = "ai_command_duration", writesEntries = true),
        action("STOP_DURATION", p("tool_instance_id", "string", true), p("id", "string", true), p("field", "string", true),
            docKey = "ai_command_duration", writesEntries = true),
        action("TOOL_OPERATION", p("tool_instance_id", "string", true), p("operation", "string", true), p("params", "object"),
            writesEntries = true),
        action("CREATE_TOOL", p("zone_id", "string", true), p("tooltype", "string", true), p("config", "object", true)),
        action("UPDATE_TOOL",
            p("tool_instance_id", "string", true), p("config", "object"), p("look", "object"), p("changes", "array"), p("zone_id", "string"),
            p("confirm_migration", "boolean"), p("fill_values", "object"), p("confirm_dependents", "boolean"), p("renames", "object")),
        action("DELETE_TOOL", p("tool_instance_id", "string", true), p("confirm_dependents", "boolean")),
        action("CREATE_ZONE",
            p("name", "string", true), p("description", "string"), p("icon_name", "string"), p("icon_color", "string"), p("texture", "string"),
            p("group", "string"), p("tile_size", "string"), p("tile_parts", "array"), p("tool_groups", "array"), p("readout_columns", "string")),
        action("UPDATE_ZONE",
            p("zone_id", "string", true), p("name", "string"), emptiable("description"), p("icon_name", "string"),
            emptiable("icon_color"), emptiable("texture"), p("group", "string"), p("tile_size", "string"), p("tool_groups", "array"), p("renames", "object"),
            p("readout_columns", "string"), p("tile_parts", "array")),
        action("DELETE_ZONE", p("zone_id", "string", true)),
        action("ARRANGE_PAGE",
            p("plan", "string", true), p("zone_id", "string"), p("home", "boolean"), p("section_order", "array"), p("sections", "array"), p("zone_tile", "object")),
        action("CREATE_VARIABLE", p("zone_id", "string", true), p("name", "string", true), p("label", "string", true), p("description", "string"),
            p("icon_name", "string"), p("icon_color", "string"), p("texture", "string"), p("tile_size", "string"), p("tile_show", "object"), p("item_width", "string"), p("group", "string"), p("definition", "object", true)),
        action("UPDATE_VARIABLE",
            p("variable_id", "string", true), p("name", "string"), p("label", "string"), emptiable("description"), p("icon_name", "string"),
            emptiable("icon_color"), emptiable("texture"), p("tile_size", "string"), p("tile_show", "object"), emptiable("item_width"), p("definition", "object"), p("group", "string"), p("zone_id", "string")),
        action("DELETE_VARIABLE", p("variable_id", "string", true), p("confirm_dependents", "boolean")),
        action("CREATE_ROUTINE", p("zone_id", "string", true), p("settings", "object", true), p("message", "array", true), p("access", "array")),
        action("UPDATE_ROUTINE",
            p("routine_id", "string", true), p("zone_id", "string"), p("settings", "object"), p("message", "array"), p("access", "array")),
        action("DELETE_ROUTINE", p("routine_id", "string", true)),
        action("CREATE_TASK", p("zone_id", "string", true), p("settings", "object", true), p("steps", "array", true)),
        action("UPDATE_TASK", p("task_id", "string", true), p("zone_id", "string"), p("settings", "object"), p("steps", "array")),
        action("DELETE_TASK", p("task_id", "string", true)),
        action("RUN_TASK", p("task_id", "string", true)),
        action("RESUME_TASK_RUN", p("run_id", "string", true)),
        action("CANCEL_TASK_RUN", p("run_id", "string", true)),
        action("RUN_ROUTINE", p("routine_id", "string", true), p("joined", "array")),
        action("EMIT_EVENT", p("event_id", "string", true), p("values", "object")),
        action("SET_BACKGROUND", p("owner", "string", true), p("background", "object", true)),
        action("SET_BACKGROUND_BASE", p("owner", "string", true), p("values", "object", true)),
        action("LAUNCH_BACKGROUND_PROGRAM", p("owner", "string", true), p("name", "string"), p("program", "object")),
        action("STOP_BACKGROUND_PROGRAM", p("owner", "string", true), p("name", "string", true)),
        action("CREATE_EVENT", p("zone_id", "string", true), p("name", "string", true), p("description", "string"), p("values", "array")),
        action("UPDATE_EVENT", p("event_id", "string", true), p("name", "string"), emptiable("description"), p("values", "array")),
        action("DELETE_EVENT", p("event_id", "string", true)),
        action("CREATE_READOUT", p("zone_id", "string", true), p("settings", "object", true)),
        action("UPDATE_READOUT", p("readout_id", "string", true), p("zone_id", "string"), p("settings", "object")),
        action("DELETE_READOUT", p("readout_id", "string", true)),
        action("CREATE_API", p("name", "string", true), p("config", "object", true)),
        action("UPDATE_API", p("api_id", "string", true), p("name", "string", true), p("config", "object", true)),
        action("DELETE_API", p("api_id", "string", true)),
        action("IMPORT_DATA", p("file", "string", true), p("tool_instance_id", "string", true), p("columns", "array", true)),
        action("EXPORT_DATA", p("tool_instance_id", "string", true), p("period", "object"), p("filters", "array"), p("fields", "array")),
        action("UPDATE_APP_CONFIG", p("category", "string", true), p("settings", "object", true), p("renames", "object")),
        action("CREATE_IDENTITY", p("name", "string", true), p("language", "string", true), p("icon_name", "string"), p("icon_color", "string")),
        action("UPDATE_IDENTITY",
            p("identity_id", "string", true), p("name", "string"), p("icon_name", "string"), emptiable("icon_color"),
            p("language", "string"), p("section", "string"), p("voice", "string"), p("mind", "string"), p("portrait", "string"),
            p("resources", "object")),
        action("DELETE_IDENTITY", p("identity_id", "string", true)),
        action("IMPORT_IDENTITY", p("text", "string", true), p("language", "string", true), p("replace", "boolean"),
            p("icon_name", "string"), p("icon_color", "string")),
        action("UNDO_STEP", p("id", "string", true)),
        action("REDO_STEP", p("id", "string", true))
    )

    private val byType = ALL.associateBy { it.type }

    fun find(type: String): AICommand? = byType[type]

    val queries: List<AICommand> get() = ALL.filter { it.kind == CommandKind.QUERY }
    val actions: List<AICommand> get() = ALL.filter { it.kind == CommandKind.ACTION }

    /** The texts of [commands], each once, in their order: two commands sharing a text give it once. */
    fun docKeys(commands: List<AICommand>): List<String> = commands.map { it.docKey }.distinct()
}
