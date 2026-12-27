package app.treelune.core.ai.processing

import android.content.Context
import app.treelune.core.ai.prompts.DesignGuide
import app.treelune.core.ai.data.DataCommand
import app.treelune.core.ai.data.ExecutableCommand
import app.treelune.core.fields.ToolFields
import app.treelune.core.strings.Strings
import app.treelune.core.strings.StringsContext
import app.treelune.core.selection.EntryPeriod
import app.treelune.core.selection.TimePoint
import app.treelune.core.selection.TimeResolver
import app.treelune.core.utils.DateTimeConverter
import app.treelune.core.utils.JsonUtils
import app.treelune.core.utils.LogManager

/**
 * Result of command transformation with executable commands and errors
 */
data class TransformationResult(
    val executableCommands: List<ExecutableCommand>,
    val errors: List<String>  // Detailed error messages for failed transformations
)

/**
 * Command Transformer - pure transformation logic for DataCommands
 *
 * Core responsibilities:
 * - Transform abstract command types to concrete resource.operation format
 * - Put a query's period and its filters' dates and durations in their stored form (FilterValues)
 * - Map parameters from enrichment/AI format to service-compatible format
 * - Handle pagination, filtering, and temporal parameters
 *
 * Used by both UserCommandProcessor and AICommandProcessor to avoid duplication.
 * Each processor adds its own validation/security logic before calling transformer.
 */
object CommandTransformer {

    /**
     * Transform DataCommands to ExecutableCommands
     *
     * @param commands List of DataCommands to transform
     * @param context Android context for period resolution
     * @param reference Instant the relative periods and the NOW marker resolve against.
     *   The clock for anything a user is watching; a routine's scheduled time for its run,
     *   so a run catching up on a past day reads that day and not today.
     * @return TransformationResult with executable commands and errors
     */
    suspend fun transformToExecutable(
        commands: List<DataCommand>,
        context: Context,
        reference: Long
    ): TransformationResult {
        LogManager.aiPrompt("CommandTransformer transforming ${commands.size} commands", "DEBUG")

        val s = Strings.`for`(context = context)
        val executableCommands = mutableListOf<ExecutableCommand>()
        val errors = mutableListOf<String>()

        for ((index, command) in commands.withIndex()) {
            try {
                // The design guide is read in parts: its basics, then each chapter asked (DesignGuide)
                if (command.type == "DESIGN_GUIDE") {
                    val chapters = (command.params["chapters"] as List<*>).map { it.toString() }
                    val unknown = chapters - DesignGuide.CHAPTERS.toSet()
                    if (unknown.isEmpty()) executableCommands.addAll(DesignGuide.reads(chapters))
                    else errors.add(s.shared("ai_error_command_prefix").format(index, command.type,
                        s.shared("service_error_design_guide_chapter").format(unknown.joinToString(", "), DesignGuide.CHAPTERS.joinToString(", "))))
                    continue
                }
                val executableCommand = when (command.type) {
                    "SCHEMA" -> transformSchemaCommand(command)
                    "TOOL_CONFIG" -> transformToolConfigCommand(command)
                    "TOOL_DATA" -> transformToolDataCommand(command, context, s, reference)
                    "ZONE_CONFIG" -> transformZoneConfigCommand(command)
                    "ZONES" -> transformZonesCommand(command)
                    // What a zone holds, or every zone: its sections, each tile, its events
                    "ZONE_CONTENTS" -> ExecutableCommand(
                        resource = "zones",
                        operation = "contents",
                        params = command.params.filterKeys { it == "zone_id" }.mapValues { it.value!! }
                    )
                    // A page as the AI arranges it (docs/AI.md, « Arranging a page »)
                    "PAGE_PLAN" -> ExecutableCommand(
                        resource = "zones",
                        operation = "page_plan",
                        params = command.params.filterKeys { it == "zone_id" || it == "home" }.mapValues { it.value!! }
                    )
                    "CURRENT_DATETIME" -> transformCurrentDatetimeCommand(command)
                    "ICONS" -> transformIconsCommand(command)
                    "VARIABLES" -> (command.params["variable"] as? String)?.let { name ->
                        ExecutableCommand(resource = "variables", operation = "get", params = mapOf("variable_id" to variableId(name, context, s)))
                    } ?: ExecutableCommand(
                        resource = "variables",
                        operation = if (command.params["zone_id"] is String) "list" else "list_all",
                        params = command.params.filterKeys { it == "zone_id" }.mapValues { it.value!! }
                    )
                    "READING" -> if (command.params["period"] != null) transformSeriesCommand(command, context, s, reference) else transformReadingCommand(command, s, reference)
                    "TASK_CONFIG" -> (command.params["id"] as? String)?.let { id ->
                        ExecutableCommand(resource = "tasks", operation = "get", params = mapOf("task_id" to id))
                    }
                    "READOUTS" -> ExecutableCommand(
                        resource = "readouts",
                        operation = if (command.params["zone_id"] is String) "list" else "list_all",
                        params = command.params.filterKeys { it == "zone_id" }.mapValues { it.value!! }
                    )
                    // What a readout says now: its sentence, its colour, whether it signals
                    "READOUT" -> (command.params["id"] as? String)?.let { id ->
                        ExecutableCommand(resource = "readouts", operation = "read", params = mapOf("readout_id" to id))
                    }
                    "EVENTS" -> ExecutableCommand(
                        resource = "events",
                        operation = "list",
                        params = command.params.filterKeys { it == "zone_id" }.mapValues { it.value!! }
                    )
                    // A background as it is, or the library of scenes and lots without an owner
                    "BACKGROUNDS" -> (command.params["owner"] as? String)?.let { owner ->
                        ExecutableCommand(resource = "backgrounds", operation = "get", params = mapOf("owner" to owner))
                    } ?: ExecutableCommand(resource = "backgrounds", operation = "library", params = emptyMap())
                    // Each API's config but its key (ApiService.configs)
                    "APIS" -> ExecutableCommand(resource = "apis", operation = "configs", params = emptyMap())
                    "TASKS" -> ExecutableCommand(
                        resource = "tasks",
                        operation = if (command.params["zone_id"] is String) "list" else "list_all",
                        params = command.params.filterKeys { it == "zone_id" }.mapValues { it.value!! }
                    )
                    "ROUTINES" -> ExecutableCommand(
                        resource = "routines",
                        operation = if (command.params["zone_id"] is String) "list" else "list_all",
                        params = command.params.filterKeys { it == "zone_id" }.mapValues { it.value!! }
                    )
                    // A null, an id missing, is said by the loop as invalid params
                    "ROUTINE_CONFIG" -> (command.params["id"] as? String)?.let { id ->
                        ExecutableCommand(resource = "routines", operation = "config", params = mapOf("routine_id" to id))
                    }
                    "ROUTINE_RUNS" -> transformRoutineRunsCommand(command, s, reference)
                    // A Task's runs and one of them, read as the Task is
                    "TASK_RUNS" -> (command.params["task_id"] as? String)?.let { id ->
                        ExecutableCommand(resource = "tasks", operation = "runs", params = buildMap {
                            put("task_id", id)
                            (command.params["limit"] as? Number)?.let { put("limit", it.toInt()) }
                        })
                    }
                    "TASK_RUN" -> (command.params["id"] as? String)?.let { id ->
                        ExecutableCommand(resource = "tasks", operation = "get_run", params = mapOf("run_id" to id))
                    }
                    // The user's conversations, then one of them as its AI received it
                    "CONVERSATIONS" -> transformConversationsCommand(command, s, reference)
                    "CONVERSATION" -> (command.params["id"] as? String)?.let { id ->
                        ExecutableCommand(resource = "ai_sessions", operation = "conversation_history", params = buildMap {
                            put("session_id", id)
                            (command.params["messages"] as? String)?.let { put("messages", it) }
                        })
                    }
                    "HISTORY" -> transformHistoryCommand(command, s, reference)
                    "ROUTINE_RUN" -> (command.params["id"] as? String)?.let { id ->
                        ExecutableCommand(resource = "ai_sessions", operation = "run_history", params = buildMap {
                            put("session_id", id)
                            (command.params["messages"] as? String)?.let { put("messages", it) }
                        })
                    }
                    "FILE" -> transformFileCommand(command)
                    // Images of entries brought into the conversation; its session is the executor's to add
                    "IMAGES" -> (command.params["ids"] as? List<*>)?.let { ids ->
                        ExecutableCommand(resource = "files", operation = "show_images", params = mapOf("ids" to ids))
                    }
                    // The folders opened to the app and what they hold, then a file of them prepared as a link
                    "FOLDERS" -> ExecutableCommand(resource = "files", operation = "folders",
                        params = command.params.filterKeys { it == "folder_id" || it == "path" }.filterValues { it is String }.mapValues { it.value!! })
                    "LINK_FILE" -> ExecutableCommand(resource = "files", operation = "link",
                        params = command.params.filterKeys { it == "folder_id" || it == "path" }.filterValues { it is String }.mapValues { it.value!! })
                    // Files described before they are on the phone; a duration faces the AI in ISO 8601
                    "EXPECT_FILES" -> (command.params["files"] as? List<*>)?.let { files ->
                        ExecutableCommand(resource = "files", operation = "expect", params = mapOf("files" to files.map(::expectedFile)))
                    }
                    "IMPORT_PLAN" -> transformImportPlanCommand(command)
                    // The identities (docs/AI.md, « Identities »): a null, an id missing, is said by the loop as invalid params
                    "IDENTITIES" -> ExecutableCommand(resource = "identities", operation = "list", params = emptyMap())
                    "IDENTITY" -> (command.params["id"] as? String)?.let { id ->
                        ExecutableCommand(resource = "identities", operation = "read", params = buildMap {
                            put("identity_id", id)
                            (command.params["language"] as? String)?.let { put("language", it) }
                        })
                    }
                    "IDENTITY_RESOURCE" -> (command.params["id"] as? String)?.let { id ->
                        ExecutableCommand(resource = "identities", operation = "read_resource", params = buildMap {
                            put("identity_id", id)
                            put("key", command.params["key"] as? String ?: return@let null)
                            (command.params["language"] as? String)?.let { put("language", it) }
                        })
                    }
                    // The settings of a category the service opens to the AI (AppSettings.OPEN_TO_AI)
                    "APP_CONFIG" -> ExecutableCommand(
                        resource = "app_config",
                        operation = "get",
                        params = command.params.filterKeys { it == "category" }.mapValues { it.value!! }
                    )
                    else -> {
                        val error = s.shared("ai_error_command_unknown_type").format(command.type)
                        LogManager.aiPrompt("Unknown command type: ${command.type}", "WARN")
                        errors.add(s.shared("ai_error_command_prefix").format(index, command.type, error))
                        null
                    }
                }

                if (executableCommand == null) {
                    // Command returned null (validation failed inside transform function)
                    // Error already logged by the specific transform function
                    errors.add(s.shared("ai_error_command_prefix").format(index, command.type, s.shared("ai_error_command_invalid_params")))
                } else {
                    executableCommand?.let { executableCommands.add(it) }
                }

            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = e.message ?: s.shared("ai_error_command_unexpected")
                LogManager.aiPrompt("Failed to transform command ${command.type}: $error", "ERROR", e)
                errors.add(s.shared("ai_error_command_prefix").format(index, command.type, error))
            }
        }

        LogManager.aiPrompt("CommandTransformer generated ${executableCommands.size} executable commands, ${errors.size} errors", "DEBUG")
        return TransformationResult(executableCommands, errors)
    }

    // ========================================================================================
    // Transformation Methods
    // ========================================================================================

    /**
     * A variable read at instants: `variable` (its name) and `at`, required, each an ISO 8601
     * date-time or a relative date resolved against [reference], in milliseconds for the service.
     */
    private fun transformReadingCommand(command: DataCommand, s: StringsContext, reference: Long): ExecutableCommand? {
        val name = command.params["variable"] as? String ?: return null
        // What narrows a series says nothing of a value at an instant
        SERIES_PARAMS.firstOrNull { command.params[it] != null }?.let { throw IllegalArgumentException(s.shared("ai_error_reading_series_param").format(it)) }
        val resolver = TimeResolver.at(reference)
        val at = (command.params["at"] as? List<*> ?: throw IllegalArgumentException(s.shared("service_error_reading_param").format("at"))).map { instant ->
            when {
                TimePoint.isRelative(instant) -> resolver.instant(TimePoint.read(instant!!) { s.shared(it) })
                instant is String -> DateTimeConverter.isoToTimestamp(instant, resolver.zone)
                instant is Number -> instant.toLong()
                else -> throw IllegalArgumentException(s.shared("ai_error_date_unreadable").format(instant.toString()))
            }
        }
        return ExecutableCommand(resource = "readings", operation = "read", params = mapOf("variable" to name, "at" to at))
    }

    /** The params of READING that narrow a series. */
    private val SERIES_PARAMS = listOf("filters", "fields", "sort", "limit")

    /** The id of the variable called [name] now. */
    private suspend fun variableId(name: String, context: Context, s: StringsContext): String =
        app.treelune.core.database.AppDatabase.getDatabase(context).variableDao().getAll().firstOrNull { it.name == name }?.id
            ?: throw IllegalArgumentException(s.shared("variable_error_name_unknown").format(name))

    /**
     * A variable's series over a period, as TOOL_DATA reads a view: its period and its filters in
     * their stored form, resolved against [reference], the instant its last step is computed at.
     */
    private suspend fun transformSeriesCommand(command: DataCommand, context: Context, s: StringsContext, reference: Long): ExecutableCommand {
        if (command.params["at"] != null) throw IllegalArgumentException(s.shared("ai_error_reading_at_or_period"))
        val name = command.params["variable"] as String
        val id = variableId(name.substringBefore('.'), context, s)
        val resolver = TimeResolver.at(reference)
        val period = app.treelune.core.ai.processing.ModelPeriod.read(command.params["period"] as Map<*, *>, resolver.zone) { s.shared(it) }
        val (start, end) = period.instants(resolver)
        val filters = (command.params["filters"] as? List<*>)?.let { filters ->
            val fields = ToolFields.ofTarget(app.treelune.core.selection.Reference(app.treelune.core.selection.ReferenceKind.VARIABLE, id), app.treelune.core.views.Views.SERIES, context, s)
            FilterValues.toStored(filters, fields, resolver) { s.shared(it) }
        }.orEmpty()
        return ExecutableCommand(resource = "readings", operation = "series", params = buildMap {
            put("variable", name)
            put("reference", reference)
            start?.let { put("start", it) }
            end?.let { put("end", it) }
            (period.timestampFilters(resolver) + filters).takeIf { it.isNotEmpty() }?.let { put("filters", it) }
            listOf("fields", "sort", "limit").forEach { key -> command.params[key]?.let { put(key, it) } }
        })
    }

    /**
     * A routine's runs, the most recent first: `routine_id`, `period` on when each started
     * (bounds in ISO 8601 or relative to [reference]), `limit`, 10 when left out.
     */
    private fun transformRoutineRunsCommand(command: DataCommand, s: StringsContext, reference: Long): ExecutableCommand? {
        val routineId = command.params["routine_id"] as? String ?: return null
        val resolver = TimeResolver.at(reference)
        @Suppress("UNCHECKED_CAST")
        val period = (command.params["period"] as? Map<String, Any?>)?.let { ModelPeriod.read(it, app.treelune.core.utils.AppConfigManager.getDateTimeConfig().getZoneId()) { key -> s.shared(key) } }
        return ExecutableCommand(resource = "ai_sessions", operation = "list_sessions_for_routine", params = buildMap {
            put("routine_id", routineId)
            (command.params["limit"] as? Number)?.let { put("limit", it.toInt()) }
            period?.start?.let { put("start_time", resolver.instant(it)) }
            period?.end?.let { put("end_time", resolver.instant(it)) }
        })
    }

    /** The user's conversations, the most recent first: those whose name or messages hold [search], started in a period. */
    private fun transformConversationsCommand(command: DataCommand, s: StringsContext, reference: Long): ExecutableCommand {
        val resolver = TimeResolver.at(reference)
        @Suppress("UNCHECKED_CAST")
        val period = (command.params["period"] as? Map<String, Any?>)?.let { ModelPeriod.read(it, app.treelune.core.utils.AppConfigManager.getDateTimeConfig().getZoneId()) { key -> s.shared(key) } }
        return ExecutableCommand(resource = "ai_sessions", operation = "list", params = buildMap {
            (command.params["search"] as? String)?.takeIf { it.isNotBlank() }?.let { put("search", it) }
            put("limit", (command.params["limit"] as? Number)?.toInt() ?: 10)
            period?.start?.let { put("start_time", resolver.instant(it)) }
            period?.end?.let { put("end_time", resolver.instant(it)) }
        })
    }

    /** The steps of the history of writes (docs/DATA.md, « History of writes »), of a tool, a zone, a period. */
    private fun transformHistoryCommand(command: DataCommand, s: StringsContext, reference: Long): ExecutableCommand {
        val resolver = TimeResolver.at(reference)
        @Suppress("UNCHECKED_CAST")
        val period = (command.params["period"] as? Map<String, Any?>)?.let { ModelPeriod.read(it, app.treelune.core.utils.AppConfigManager.getDateTimeConfig().getZoneId()) { key -> s.shared(key) } }
        return ExecutableCommand(resource = "history", operation = "list", params = buildMap {
            (command.params["tool_instance_id"] as? String)?.let { put("tool_instance_id", it) }
            (command.params["zone_id"] as? String)?.let { put("zone_id", it) }
            (command.params["limit"] as? Number)?.let { put("limit", it.toInt()) }
            period?.start?.let { put("from", resolver.instant(it)) }
            period?.end?.let { put("to", resolver.instant(it)) }
        })
    }

    /** What an import of a joined file would do, column by column: the file read by the service itself. */
    /** A file of EXPECT_FILES with its `duration` in milliseconds; one that does not read stays, for the service to refuse. */
    private fun expectedFile(file: Any?): Any? {
        val given = file as? Map<*, *> ?: return file
        val iso = given["duration"] as? String ?: return given
        val millis = runCatching { java.time.Duration.parse(iso).toMillis() }.getOrNull() ?: return given
        return given.entries.filter { it.key != "duration" }.associate { it.key.toString() to it.value } + ("duration_ms" to millis)
    }

    private fun transformImportPlanCommand(command: DataCommand): ExecutableCommand? {
        val file = command.params["file"] as? String ?: return null
        val toolInstanceId = command.params["tool_instance_id"] as? String ?: return null
        return ExecutableCommand(resource = "imports", operation = "detect", params = mapOf("file" to file, "tool_instance_id" to toolInstanceId))
    }

    /** A joined file read by lines: `id`, and `start_line` and `lines`, whole numbers a JSON reader may hand over as 1.0. */
    private fun transformFileCommand(command: DataCommand): ExecutableCommand? {
        val id = command.params["id"] as? String ?: return null
        fun whole(key: String): Int? = (command.params[key] as? Number)?.takeIf { it.toDouble() % 1.0 == 0.0 }?.toInt()
        return ExecutableCommand(resource = "files", operation = "read", params = buildMap {
            put("id", id)
            whole("start_line")?.let { put("start_line", it) }
            whole("lines")?.let { put("lines", it) }
        })
    }

    private fun transformSchemaCommand(command: DataCommand): ExecutableCommand? {
        LogManager.aiPrompt("transformSchemaCommand() - routing to schemas.get", "VERBOSE")

        // A schema is asked for by what it describes: a tool type's config, a tool's entries,
        // or anything else by its name
        val params = listOf("tooltype", "tool_instance_id", "id")
            .mapNotNull { key -> (command.params[key] as? String)?.takeIf { it.isNotEmpty() }?.let { key to it as Any } }
            .toMap()
        if (params.isEmpty()) {
            LogManager.aiPrompt("SCHEMA command names neither a tooltype, a tool_instance_id nor an id", "WARN")
            return null
        }

        return ExecutableCommand(
            resource = "schemas",
            operation = "get",
            params = params
        )
    }

    private fun transformToolConfigCommand(command: DataCommand): ExecutableCommand? {
        LogManager.aiPrompt("transformToolConfigCommand() - routing to tools.get", "VERBOSE")

        val toolInstanceId = command.params["id"] as? String
        if (toolInstanceId.isNullOrEmpty()) {
            LogManager.aiPrompt("TOOL_CONFIG command missing id parameter", "WARN")
            return null
        }

        return ExecutableCommand(
            resource = "tools",
            operation = "get",
            // A part of it, or its outline (ConfigChanges)
            params = mapOf("tool_instance_id" to toolInstanceId) + command.params.filterKeys { it == "path" || it == "outline" }
        )
    }

    private suspend fun transformToolDataCommand(command: DataCommand, context: Context, s: StringsContext, reference: Long): ExecutableCommand? {
        LogManager.aiPrompt("transformToolDataCommand() - routing to tool_data.get", "VERBOSE")

        val toolInstanceId = command.params["id"] as? String
        if (toolInstanceId.isNullOrEmpty()) {
            LogManager.aiPrompt("TOOL_DATA command missing id parameter", "WARN")
            return null
        }

        val params = mutableMapOf<String, Any>("tool_instance_id" to toolInstanceId)

        // The period, then the value filters, with their dates and durations in the stored form
        // as the tool's fields type them; relative dates resolve against the reference
        val resolver = TimeResolver.at(reference)
        @Suppress("UNCHECKED_CAST")
        val period = (command.params["period"] as? Map<String, Any?>)
            ?.let { ModelPeriod.read(it, app.treelune.core.utils.AppConfigManager.getDateTimeConfig().getZoneId()) { key -> s.shared(key) } }
        val periodFilters = period?.timestampFilters(resolver) ?: emptyList()
        // One of the tool's views in place of its entries: its own fields, computed between the period's bounds
        val view = command.params["view"] as? String
        if (view != null) {
            params["view"] = view
            period?.instants(resolver)?.let { (start, end) ->
                start?.let { params["start"] = it }
                end?.let { params["end"] = it }
            }
        }
        val valueFilters = (command.params["filters"] as? List<*>)?.let { filters ->
            val fields = if (view == null) ToolFields.filterable(toolInstanceId, context, s)
                else ToolFields.ofTarget(app.treelune.core.selection.Reference(app.treelune.core.selection.ReferenceKind.TOOL_INSTANCE, toolInstanceId), view, context, s)
            FilterValues.toStored(filters, fields, resolver) { s.shared(it) }
        } ?: emptyList()
        if (periodFilters.isNotEmpty() || valueFilters.isNotEmpty()) params["filters"] = periodFilters + valueFilters

        // The order, the newest first without one (EntrySort)
        command.params["sort"]?.let { params["sort"] = it }

        // Add pagination if specified
        command.params["limit"]?.let { params["limit"] = it }
        command.params["page"]?.let { params["page"] = it }

        // Add fields filter if specified (field selection for data queries)
        command.params["fields"]?.let { params["fields"] = it }

        // Only the entries with a DURATION field running, to find a stopwatch to stop
        command.params["running"]?.let { params["running"] = it }

        return ExecutableCommand(
            resource = "tool_data",
            operation = "get",
            params = params
        )
    }



    private fun transformZoneConfigCommand(command: DataCommand): ExecutableCommand? {
        LogManager.aiPrompt("transformZoneConfigCommand() - routing to zones.get", "VERBOSE")

        val zoneId = command.params["id"] as? String
        if (zoneId.isNullOrEmpty()) {
            LogManager.aiPrompt("ZONE_CONFIG command missing id parameter", "WARN")
            return null
        }

        return ExecutableCommand(
            resource = "zones",
            operation = "get",
            params = mapOf("zone_id" to zoneId)
        )
    }

    private fun transformZonesCommand(command: DataCommand): ExecutableCommand? {
        LogManager.aiPrompt("transformZonesCommand() - routing to zones.list", "VERBOSE")

        return ExecutableCommand(
            resource = "zones",
            operation = "list",
            params = emptyMap()
        )
    }


    /**
     * ICONS with neither categories nor query is the overview; with either, a search. The
     * lists go through as given, and the service refuses what is not a list.
     */
    private fun transformIconsCommand(command: DataCommand): ExecutableCommand {
        val searchParams = command.params.filterKeys { it == "categories" || it == "query" || it == "pack" }
        return ExecutableCommand(
            resource = "icons",
            operation = if (searchParams.isEmpty()) "overview" else "search",
            params = searchParams
        )
    }

    private fun transformCurrentDatetimeCommand(command: DataCommand): ExecutableCommand? {
        LogManager.aiPrompt("transformCurrentDatetimeCommand() - routing to app_config.get_current_datetime", "VERBOSE")

        return ExecutableCommand(
            resource = "app_config",
            operation = "get_current_datetime",
            params = emptyMap()
        )
    }
}
