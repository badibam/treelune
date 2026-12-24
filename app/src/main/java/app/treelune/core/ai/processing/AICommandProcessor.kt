package app.treelune.core.ai.processing

import android.content.Context
import app.treelune.core.ai.data.AICommands
import app.treelune.core.ai.data.CommandKind
import app.treelune.core.ai.data.DataCommand
import app.treelune.core.ai.data.ExecutableCommand
import app.treelune.core.ai.prompts.ModelValues
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.strings.Strings
import app.treelune.core.tools.BaseSchemas
import app.treelune.core.tools.ToolOperations
import app.treelune.core.tools.ToolTypeManager
import app.treelune.core.validation.SchemaValidator
import app.treelune.core.validation.FieldPatternGrammar
import app.treelune.core.utils.AppConfigManager
import app.treelune.core.utils.LogManager
import app.treelune.core.utils.JsonUtils
import org.json.JSONObject

/**
 * AI command processor for validating and processing commands from AI responses
 *
 * Core responsibilities:
 * - Validate security constraints for AI-generated commands
 * - Enforce data access limits and token management
 * - Process both dataCommands (queries) and actionCommands (actions)
 * - Apply routine-specific resolution for relative parameters
 * - Manage execution permissions and safety checks
 * - Implement cascade failure logic for action commands (stop on first action failure)
 */
class AICommandProcessor(private val context: Context) {

    private val s = Strings.`for`(context = context)

    /**
     * Process AI data commands (queries) with security validation
     *
     * All AI dataCommands are marked as relative (isRelative=true) to ensure:
     * - AI uses relative period format in its filters on dates: "offset_TYPE" (e.g., "-7_DAY")
     * - Automatic resolution using user's dayStartHour and weekStartDay configuration
     * - AI doesn't need to handle timestamps, timezones, or calendar calculations
     *
     * @param commands List of DataCommands from AI for data retrieval
     * @param reference Instant relative periods resolve against: a routine's scheduled time,
     *   so a run catching up on a past day reads that day; the clock for a chat.
     * @return TransformationResult with executable commands and transformation errors
     */
    suspend fun processDataCommands(commands: List<DataCommand>, reference: Long): TransformationResult {
        LogManager.aiService("AICommandProcessor processing ${commands.size} data commands from AI", "DEBUG")

        // Every command held to its declaration (AICommands), then what a declaration cannot say
        val validationErrors = mutableListOf<String>()
        for ((index, command) in commands.withIndex()) {
            val problems = declarationProblems(command, CommandKind.QUERY)
            if (problems.isEmpty() && command.type == "TOOL_DATA") {
                val fields = command.params["fields"] as List<*>
                if (fields.isEmpty()) {
                    problems.add(s.shared("ai_error_tool_data_fields_not_array"))
                } else {
                    // Field paths are read through the same grammar the filtering uses, so a path
                    // that passes here cannot be dropped in silence when the result is built.
                    for (path in FieldPatternGrammar.parse(fields.map { it.toString() }).invalid) {
                        problems.add(s.shared("ai_error_field_invalid_pattern").format(path))
                    }
                }
            }
            for (problem in problems) {
                val errorMsg = s.shared("ai_error_command_prefix").format(index, command.type, problem)
                validationErrors.add(errorMsg)
                LogManager.aiService(errorMsg, "WARN")
            }
        }

        // If validation errors exist, return early without transformation
        if (validationErrors.isNotEmpty()) {
            LogManager.aiService("AICommandProcessor validation failed with ${validationErrors.size} errors", "WARN")
            return TransformationResult(
                executableCommands = emptyList(),
                errors = validationErrors
            )
        }

        // TODO: Add AI-specific validations for data commands
        // 1. Token limit enforcement per command (prevent excessive data loading)
        // 2. Data access permissions checking (verify AI can access requested data)
        // 3. Parameter sanitization (validate dates, IDs, limits)
        // 4. Rate limiting for repeated queries

        // Force isRelative=true for all AI dataCommands to enable relative period resolution
        val relativeCommands = commands.map { command ->
            command.copy(isRelative = true)
        }

        LogManager.aiService("Marked ${relativeCommands.size} AI dataCommands as relative", "DEBUG")

        // Delegate transformation to shared CommandTransformer
        val result = CommandTransformer.transformToExecutable(relativeCommands, context, reference)

        LogManager.aiService("AICommandProcessor generated ${result.executableCommands.size} executable data commands, ${result.errors.size} errors", "DEBUG")
        return result
    }

    /**
     * Process AI action commands with strict security validation
     *
     * IMPORTANT: Actions use cascade failure logic - if any action fails during execution,
     * all subsequent actions are cancelled to prevent inconsistent application state.
     * This is different from data commands which continue on individual failures.
     *
     * @param commands List of DataCommands from AI for action execution
     * @return TransformationResult with executable commands and transformation errors
     */
    suspend fun processActionCommands(commands: List<DataCommand>): TransformationResult {
        LogManager.aiService("AICommandProcessor processing ${commands.size} action commands from AI", "DEBUG")

        // TODO: Implement AI action command strict validations
        // 1. Permission level checking (autonomous/validation_required/forbidden/ask_first)
        // 2. Action scope validation (verify action targets valid resources)
        // 3. Parameter sanitization and validation (prevent malicious data)
        // 4. Rate limiting and resource protection (prevent abuse)
        // 5. Batch operation limits (max items per batch)
        // 6. CASCADE FAILURE enforcement (handled at execution level by CommandExecutor)

        val executableCommands = mutableListOf<ExecutableCommand>()
        val errors = mutableListOf<String>()

        for ((index, command) in commands.withIndex()) {
            val problems = declarationProblems(command, CommandKind.ACTION)
            if (problems.isNotEmpty()) {
                problems.forEach { errors.add(s.shared("ai_error_command_prefix").format(index, command.type, it)) }
                continue
            }
            try {
                // FIRST: Inject tooltype by deducing from toolInstanceId, for the validation to
                // pick the tool's schemas. System-managed fields the AI may send are the service's
                // business: it drops or ignores them (SystemManagedFields).
                val enrichedCommand = injectTooltypeIfNeeded(command)

                // SECOND: Transform to executable command
                val executableCommand = transformActionCommand(enrichedCommand)
                if (executableCommand == null) {
                    errors.add(s.shared("ai_error_command_prefix")
                        .format(index, command.type, s.shared("ai_error_command_transformation_null")))
                } else {
                    executableCommands.add(executableCommand)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = e.message ?: s.shared("ai_error_command_unexpected")
                LogManager.aiService("Failed to transform action command ${command.type}: $error", "ERROR", e)
                errors.add(s.shared("ai_error_command_prefix").format(index, command.type, error))
            }
        }

        LogManager.aiService("AICommandProcessor generated ${executableCommands.size} executable action commands, ${errors.size} errors", "DEBUG")
        return TransformationResult(executableCommands, errors)
    }

    // ========================================================================================
    // Private Transformation Methods
    // ========================================================================================

    /**
     * Transform action command types to executable commands
     * Maps abstract AI action types to concrete resource.operation format
     */
    private suspend fun transformActionCommand(command: DataCommand): ExecutableCommand? {
        return when (command.type) {
            // Tool data actions - batch operations by default (per AI.md line 182)
            "CREATE_DATA" -> {
                LogManager.aiService("CREATE_DATA original params keys: ${command.params.keys}", "DEBUG")
                val enrichedParams = toStoredForm(command.params)
                LogManager.aiService("CREATE_DATA enriched params keys: ${enrichedParams.keys}", "DEBUG")
                ExecutableCommand(
                    resource = "tool_data",
                    operation = "batch_create",
                    params = enrichedParams,
                    isActionCommand = true
                )
            }
            "UPDATE_DATA" -> {
                val enrichedParams = toStoredForm(command.params)
                ExecutableCommand(
                    resource = "tool_data",
                    operation = "batch_update",
                    params = enrichedParams,
                    isActionCommand = true
                )
            }
            "DELETE_DATA" -> ExecutableCommand(
                resource = "tool_data",
                operation = "batch_delete",
                params = command.params,
                isActionCommand = true
            )
            "START_DURATION" -> durationCommand(command, "start_duration")
            "STOP_DURATION" -> durationCommand(command, "stop_duration")
            "TOOL_OPERATION" -> toolOperationCommand(command)

            // Tool instance actions
            "CREATE_TOOL" -> ExecutableCommand(
                resource = "tools",
                operation = "create",
                params = configToStoredForm(command.params),
                isActionCommand = true
            )
            "UPDATE_TOOL" -> ExecutableCommand(
                resource = "tools",
                operation = "update",
                params = configToStoredForm(command.params),
                isActionCommand = true
            )
            "DELETE_TOOL" -> ExecutableCommand(
                resource = "tools",
                operation = "delete",
                params = command.params,
                isActionCommand = true
            )

            // Zone actions
            "CREATE_ZONE" -> ExecutableCommand(
                resource = "zones",
                operation = "create",
                params = command.params,
                isActionCommand = true
            )
            "UPDATE_ZONE" -> ExecutableCommand(
                resource = "zones",
                operation = "update",
                params = command.params,
                isActionCommand = true
            )
            "ARRANGE_PAGE" -> ExecutableCommand(
                resource = "zones",
                operation = "arrange",
                params = command.params,
                isActionCommand = true
            )
            "DELETE_ZONE" -> ExecutableCommand(
                resource = "zones",
                operation = "delete",
                params = command.params,
                isActionCommand = true
            )

            // Variable actions: the definition as the model writes it, checked by the service
            "CREATE_VARIABLE", "UPDATE_VARIABLE", "DELETE_VARIABLE" -> ExecutableCommand(
                resource = "variables",
                operation = command.type.substringBefore('_').lowercase(),
                params = variableToStoredForm(command.params),
                isActionCommand = true
            )

            // Routine actions: its config written as ROUTINE_CONFIG reads it, in the stored form
            "CREATE_ROUTINE", "UPDATE_ROUTINE", "DELETE_ROUTINE" -> routineCommand(command, stored = true)
            // A Task's config written as TASK_CONFIG reads it, in the stored form
            "CREATE_TASK", "UPDATE_TASK", "DELETE_TASK" -> taskCommand(command, stored = true)

            // An import of a joined file, following the AI's declaration: the file read by the service itself
            "IMPORT_DATA" -> importCommand(command)
            "EXPORT_DATA" -> exportCommand(command)
            "UPDATE_APP_CONFIG" -> appConfigCommand(command)
            "CREATE_IDENTITY", "UPDATE_IDENTITY", "DELETE_IDENTITY", "IMPORT_IDENTITY" -> ExecutableCommand(
                resource = "identities",
                operation = command.type.substringBefore('_').lowercase(),
                params = command.params,
                isActionCommand = true
            )
            "UNDO_STEP", "REDO_STEP" -> historyCommand(command)
            // A Task run now: its steps run as the Task's, held to its access (TaskService)
            "RUN_TASK" -> ExecutableCommand(resource = "tasks", operation = "run", params = command.params, isActionCommand = true)
            // A failed run taken up at the step that failed, or a run going on stopped
            "RESUME_TASK_RUN" -> ExecutableCommand(resource = "tasks", operation = "resume", params = command.params, isActionCommand = true)
            "CANCEL_TASK_RUN" -> ExecutableCommand(resource = "tasks", operation = "cancel", params = command.params, isActionCommand = true)
            // A routine run now, as its own button does, what is given joined to its message
            "RUN_ROUTINE" -> ExecutableCommand(resource = "routines", operation = "execute_manual", params = command.params, isActionCommand = true)
            // An event emitted, with the values it declares: what listens to it starts (EventTriggers)
            "EMIT_EVENT" -> ExecutableCommand(resource = "events", operation = "emit", params = command.params, isActionCommand = true)
            // A background's composition and programs, its base values, a program launched or stopped (BackgroundService)
            "SET_BACKGROUND" -> ExecutableCommand(resource = "backgrounds", operation = "set", params = command.params, isActionCommand = true)
            "SET_BACKGROUND_BASE" -> ExecutableCommand(resource = "backgrounds", operation = "set_base", params = command.params, isActionCommand = true)
            "LAUNCH_BACKGROUND_PROGRAM" -> ExecutableCommand(resource = "backgrounds", operation = "launch", params = command.params + ("launched_by" to s.shared("background_by_ai")), isActionCommand = true)
            "STOP_BACKGROUND_PROGRAM" -> ExecutableCommand(resource = "backgrounds", operation = "stop", params = command.params, isActionCommand = true)
            // An event of a zone, written as EVENTS reads it
            "CREATE_EVENT", "UPDATE_EVENT", "DELETE_EVENT" -> ExecutableCommand(
                resource = "events",
                operation = command.type.substringBefore('_').lowercase(),
                params = command.params,
                isActionCommand = true
            )
            "CREATE_API", "UPDATE_API", "DELETE_API" -> apiCommand(command, stored = true)
            // A readout's settings written as READOUTS reads them, in the stored form
            "CREATE_READOUT", "UPDATE_READOUT", "DELETE_READOUT" -> readoutCommand(command, stored = true)

            else -> {
                LogManager.aiService("Unknown action command type: ${command.type}", "WARN")
                null
            }
        }
    }

    /**
     * Transform a single action command for verbalization (without enrichment)
     * Public method for ActionVerbalizerHelper to transform actions
     *
     * @param command DataCommand to transform
     * @return ExecutableCommand ready for verbalization, or null if unknown type
     */
    suspend fun transformActionForVerbalization(command: DataCommand): ExecutableCommand? {
        return when (command.type) {
            // Tool data actions
            "CREATE_DATA" -> ExecutableCommand(
                resource = "tool_data",
                operation = "batch_create",
                params = command.params,
                isActionCommand = true
            )
            "UPDATE_DATA" -> ExecutableCommand(
                resource = "tool_data",
                operation = "batch_update",
                params = command.params,
                isActionCommand = true
            )
            "DELETE_DATA" -> ExecutableCommand(
                resource = "tool_data",
                operation = "batch_delete",
                params = command.params,
                isActionCommand = true
            )
            "START_DURATION" -> durationCommand(command, "start_duration")
            "STOP_DURATION" -> durationCommand(command, "stop_duration")
            "TOOL_OPERATION" -> toolOperationCommand(injectTooltypeIfNeeded(command))

            // Tool instance actions
            "CREATE_TOOL" -> {
                val transformedParams = command.params
                ExecutableCommand(
                    resource = "tools",
                    operation = "create",
                    params = transformedParams,
                    isActionCommand = true
                )
            }
            "UPDATE_TOOL" -> {
                val transformedParams = command.params
                ExecutableCommand(
                    resource = "tools",
                    operation = "update",
                    params = transformedParams,
                    isActionCommand = true
                )
            }
            "DELETE_TOOL" -> ExecutableCommand(
                resource = "tools",
                operation = "delete",
                params = command.params,
                isActionCommand = true
            )

            // Zone actions
            "CREATE_ZONE" -> ExecutableCommand(
                resource = "zones",
                operation = "create",
                params = command.params,
                isActionCommand = true
            )
            "UPDATE_ZONE" -> ExecutableCommand(
                resource = "zones",
                operation = "update",
                params = command.params,
                isActionCommand = true
            )
            "ARRANGE_PAGE" -> ExecutableCommand(
                resource = "zones",
                operation = "arrange",
                params = command.params,
                isActionCommand = true
            )
            "DELETE_ZONE" -> ExecutableCommand(
                resource = "zones",
                operation = "delete",
                params = command.params,
                isActionCommand = true
            )

            // Variable actions: the definition as the model writes it, checked by the service
            "CREATE_VARIABLE", "UPDATE_VARIABLE", "DELETE_VARIABLE" -> ExecutableCommand(
                resource = "variables",
                operation = command.type.substringBefore('_').lowercase(),
                params = variableToStoredForm(command.params),
                isActionCommand = true
            )

            "CREATE_ROUTINE", "UPDATE_ROUTINE", "DELETE_ROUTINE" -> routineCommand(command, stored = false)
            "CREATE_TASK", "UPDATE_TASK", "DELETE_TASK" -> taskCommand(command, stored = false)
            "IMPORT_DATA" -> importCommand(command)
            "EXPORT_DATA" -> exportCommand(command)
            "UPDATE_APP_CONFIG" -> appConfigCommand(command)
            "CREATE_IDENTITY", "UPDATE_IDENTITY", "DELETE_IDENTITY", "IMPORT_IDENTITY" -> ExecutableCommand(
                resource = "identities",
                operation = command.type.substringBefore('_').lowercase(),
                params = command.params,
                isActionCommand = true
            )
            "UNDO_STEP", "REDO_STEP" -> historyCommand(command)
            // A Task run now: its steps run as the Task's, held to its access (TaskService)
            "RUN_TASK" -> ExecutableCommand(resource = "tasks", operation = "run", params = command.params, isActionCommand = true)
            // A failed run taken up at the step that failed, or a run going on stopped
            "RESUME_TASK_RUN" -> ExecutableCommand(resource = "tasks", operation = "resume", params = command.params, isActionCommand = true)
            "CANCEL_TASK_RUN" -> ExecutableCommand(resource = "tasks", operation = "cancel", params = command.params, isActionCommand = true)
            // A routine run now, as its own button does, what is given joined to its message
            "RUN_ROUTINE" -> ExecutableCommand(resource = "routines", operation = "execute_manual", params = command.params, isActionCommand = true)
            // An event emitted, with the values it declares: what listens to it starts (EventTriggers)
            "EMIT_EVENT" -> ExecutableCommand(resource = "events", operation = "emit", params = command.params, isActionCommand = true)
            // A background's composition and programs, its base values, a program launched or stopped (BackgroundService)
            "SET_BACKGROUND" -> ExecutableCommand(resource = "backgrounds", operation = "set", params = command.params, isActionCommand = true)
            "SET_BACKGROUND_BASE" -> ExecutableCommand(resource = "backgrounds", operation = "set_base", params = command.params, isActionCommand = true)
            "LAUNCH_BACKGROUND_PROGRAM" -> ExecutableCommand(resource = "backgrounds", operation = "launch", params = command.params + ("launched_by" to s.shared("background_by_ai")), isActionCommand = true)
            "STOP_BACKGROUND_PROGRAM" -> ExecutableCommand(resource = "backgrounds", operation = "stop", params = command.params, isActionCommand = true)
            // An event of a zone, written as EVENTS reads it
            "CREATE_EVENT", "UPDATE_EVENT", "DELETE_EVENT" -> ExecutableCommand(
                resource = "events",
                operation = command.type.substringBefore('_').lowercase(),
                params = command.params,
                isActionCommand = true
            )
            "CREATE_API", "UPDATE_API", "DELETE_API" -> apiCommand(command, stored = false)
            "CREATE_READOUT", "UPDATE_READOUT", "DELETE_READOUT" -> readoutCommand(command, stored = false)

            else -> {
                LogManager.aiService("Unknown action command type for verbalization: ${command.type}", "WARN")
                null
            }
        }
    }

    /** An undo or a redo of a step of the history of writes, by its id. */
    private fun historyCommand(command: DataCommand) = ExecutableCommand(
        resource = "history",
        operation = command.type.substringBefore('_').lowercase(),
        params = command.params,
        isActionCommand = true
    )

    /**
     * A routine action as the routines service takes it: its settings among its params, beside
     * the zone, the access and the message (RoutineService). With [stored], the instants and
     * durations the model writes in ISO 8601 turned into milliseconds, by the routine's config
     * schema (RoutineSchemas) -- a schedule's dates, a pointer's fixed period bounds.
     *
     * @throws IllegalArgumentException on a date or a duration that does not read, or settings that are not an object
     */
    /**
     * A Task's command as the tasks service takes it: its settings at the top, its zone and its
     * steps beside, their dates and durations in milliseconds when [stored] (TaskSchemas), a
     * setting a Task does not have refused.
     */
    private suspend fun taskCommand(command: DataCommand, stored: Boolean): ExecutableCommand {
        val schema = JSONObject(app.treelune.core.tasks.TaskSchemas.config(context).content)
        val zone = AppConfigManager.getDateTimeConfig().getZoneId()
        val settingsSchema = schema.getJSONObject("properties").getJSONObject("settings")
        val settings = when (val given = command.params["settings"]) {
            null -> emptyMap()
            is Map<*, *> -> (if (stored) ModelValues.fromModel(given, settingsSchema, zone) as Map<*, *> else given).entries.associate { (key, value) -> key.toString() to value }
            else -> throw IllegalArgumentException(s.shared("ai_error_param_type").format("settings", "object"))
        }
        val known = settingsSchema.getJSONObject("properties").keys().asSequence().toList()
        (settings.keys - known.toSet()).firstOrNull()?.let { throw IllegalArgumentException(s.shared("service_error_param_unknown").format(it, known.joinToString(", "))) }
        val steps = (command.params["steps"] as? List<*>)?.let { given ->
            if (!stored) given else {
                // What its triggers give, for a condition on it to be read: those written now, or the Task's
                val triggersJson = if (settings.containsKey(app.treelune.core.triggers.Triggers.KEY)) JsonUtils.toJSONObject(settings).let { app.treelune.core.triggers.Triggers.of(it)?.toString() }
                    else (command.params["task_id"] as? String)?.let { app.treelune.core.database.AppDatabase.getDatabase(context).taskDao().get(it)?.triggersJson }
                val triggers = try {
                    app.treelune.core.triggers.Triggers.read(triggersJson)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Triggers that do not read are refused by the service, naming them
                    emptyList()
                }
                JsonUtils.toList(app.treelune.core.tasks.TaskSchemas.stepsToStored(JsonUtils.toJSONArray(given), triggers, context))
            }
        }
        return ExecutableCommand(
            resource = "tasks",
            operation = command.type.substringBefore('_').lowercase(),
            params = settings + command.params.filterKeys { it in setOf("zone_id", "task_id") } + listOfNotNull(steps?.let { "steps" to it }),
            isActionCommand = true
        )
    }

    /**
     * A readout's command: its settings at the top of the service's params, as READOUTS gives
     * them; on the way in ([stored]), a date or a duration in its stored form, by the schema's
     * marks (ModelValues) and, in its colours' conditions, by the value each side faces
     * (ConditionValues, its values as a row's fields).
     */
    private suspend fun readoutCommand(command: DataCommand, stored: Boolean): ExecutableCommand {
        val schema = JSONObject(app.treelune.core.readouts.ReadoutSettings.schema(context).content)
        val zone = AppConfigManager.getDateTimeConfig().getZoneId()
        val settings = when (val given = command.params["settings"]) {
            null -> emptyMap()
            is Map<*, *> -> {
                val read = (if (stored) ModelValues.fromModel(given, schema, zone) as Map<*, *> else given).entries.associate { (key, value) -> key.toString() to value }
                if (!stored) read else JsonUtils.toMap(ConditionValues(app.treelune.core.conditions.AppConditionSources(context, app.treelune.core.readouts.ReadoutRows), zone) { s.shared(it) }
                    .toStored(app.treelune.core.readouts.ReadoutSettings.nodes(context), JsonUtils.toJSONObject(read)))
            }
            else -> throw IllegalArgumentException(s.shared("ai_error_param_type").format("settings", "object"))
        }
        val known = schema.getJSONObject("properties").keys().asSequence().toList()
        (settings.keys - known.toSet()).firstOrNull()?.let { throw IllegalArgumentException(s.shared("service_error_param_unknown").format(it, known.joinToString(", "))) }
        return ExecutableCommand(
            resource = "readouts",
            operation = command.type.substringBefore('_').lowercase(),
            params = settings + command.params.filterKeys { it in setOf("zone_id", "readout_id") },
            isActionCommand = true
        )
    }

    private fun routineCommand(command: DataCommand, stored: Boolean): ExecutableCommand {
        val config = command.params.filterKeys { it in setOf("zone_id", "settings", "message", "access") }
        val schema = JSONObject(app.treelune.core.ai.data.RoutineSchemas.config(context).content)
        @Suppress("UNCHECKED_CAST")
        val written = if (!stored) config else ModelValues.fromModel(config, schema, AppConfigManager.getDateTimeConfig().getZoneId()) as Map<String, Any?>
        val settings = when (val given = written["settings"]) {
            null -> emptyMap()
            is Map<*, *> -> given.entries.associate { (key, value) -> key.toString() to value }
            else -> throw IllegalArgumentException(s.shared("ai_error_param_type").format("settings", "object"))
        }
        // A setting the routine does not have is refused rather than dropped: the service reads
        // the ones it knows, and the AI would believe the others set
        val known = schema.getJSONObject("properties").getJSONObject("settings").getJSONObject("properties").keys().asSequence().toList()
        (settings.keys - known.toSet()).firstOrNull()?.let { throw IllegalArgumentException(s.shared("service_error_param_unknown").format(it, known.joinToString(", "))) }
        return ExecutableCommand(
            resource = "routines",
            operation = command.type.substringBefore('_').lowercase(),
            params = settings + written.filterKeys { it != "settings" } +
                listOfNotNull(command.params["routine_id"]?.let { "routine_id" to it }),
            isActionCommand = true
        )
    }

    /**
     * UPDATE_APP_CONFIG as the settings service takes it: the category, its settings written
     * whole, the renames of its lists; the service holds the category to those open to the AI.
     */
    /**
     * An API action as the APIs service takes it. The AI never handles a key: one given is
     * refused, and a change keeps the key the user entered unless it changes where the key goes
     * (ApiService.keptKey). With [stored], the wait limit the model writes in ISO 8601 turned into
     * milliseconds, by the API's config schema.
     *
     * @throws IllegalArgumentException on a key given, or a duration that does not read
     */
    private fun apiCommand(command: DataCommand, stored: Boolean): ExecutableCommand {
        val config = command.params["config"] as? Map<*, *>
        if (config?.containsKey(app.treelune.core.apis.ApiSettings.KEY) == true) throw IllegalArgumentException(s.shared("ai_error_api_key_given"))
        val schema = JSONObject(app.treelune.core.apis.ApiSettings.schema(context).content)
        val written = if (config != null && stored) ModelValues.fromModel(config, schema, AppConfigManager.getDateTimeConfig().getZoneId()) else config
        val operation = command.type.substringBefore('_').lowercase()
        return ExecutableCommand(
            resource = "apis",
            operation = operation,
            params = command.params.filterKeys { it in setOf("api_id", "name") } +
                listOfNotNull(written?.let { "config" to it }, (app.treelune.core.apis.ApiService.KEEP_KEY to true).takeIf { operation == "update" }),
            isActionCommand = true
        )
    }

    private fun appConfigCommand(command: DataCommand) = ExecutableCommand(
        resource = "app_config",
        operation = "set",
        params = command.params.filterKeys { it in setOf("category", "settings", "renames") },
        isActionCommand = true
    )

    /**
     * EXPORT_DATA as the exports service takes it: the tool, its period and filters as TOOL_DATA
     * reads them, in the stored form (FilterValues), and the fields kept. An action has no
     * reference: its relative dates resolve when the file is written.
     *
     * @throws IllegalArgumentException on a period or a filter that does not read
     */
    private suspend fun exportCommand(command: DataCommand): ExecutableCommand? {
        val toolInstanceId = command.params["tool_instance_id"] as? String ?: return null
        val resolver = app.treelune.core.selection.TimeResolver.at(System.currentTimeMillis())
        @Suppress("UNCHECKED_CAST")
        val period = (command.params["period"] as? Map<String, Any?>)
            ?.let { ModelPeriod.read(it, app.treelune.core.utils.AppConfigManager.getDateTimeConfig().getZoneId()) { key -> s.shared(key) }.timestampFilters(resolver) }
            ?: emptyList()
        val filters = (command.params["filters"] as? List<*>)?.let { written ->
            FilterValues.toStored(written, app.treelune.core.fields.ToolFields.filterable(toolInstanceId, context, s), resolver) { s.shared(it) }
        } ?: emptyList()
        return ExecutableCommand(
            resource = "exports",
            operation = "csv",
            params = buildMap {
                put("tool_instance_id", toolInstanceId)
                if (period.isNotEmpty() || filters.isNotEmpty()) put("filters", period + filters)
                command.params["fields"]?.let { put("fields", it) }
            },
            isActionCommand = true
        )
    }

    /** IMPORT_DATA as the imports service takes it: the file, the tool, the declaration as written. */
    private fun importCommand(command: DataCommand) = ExecutableCommand(
        resource = "imports",
        operation = "apply",
        params = command.params.filterKeys { it in setOf("file", "tool_instance_id", "columns") },
        isActionCommand = true
    )

    /**
     * A variable's params with what the model writes in ISO 8601 in the stored form: a constant
     * DURATION's value, and the fixed bounds of its terms' periods. Relative dates are written by
     * the model as they are stored.
     *
     * @throws IllegalArgumentException on a date or a duration that does not read
     */
    private suspend fun variableToStoredForm(params: Map<String, Any?>): Map<String, Any?> {
        val definition = params["definition"] as? Map<*, *> ?: return params
        val zone = app.treelune.core.utils.AppConfigManager.getDateTimeConfig().getZoneId()
        val stored = definition.entries.associate { (key, value) -> key.toString() to value }.toMutableMap()
        val fieldType = (definition["field"] as? Map<*, *>)?.get("type")
        (definition["value"] as? String)?.takeIf { fieldType == "DURATION" }?.let { stored["value"] = java.time.Duration.parse(it).toMillis() }
        (definition["terms"] as? Map<*, *>)?.let { terms ->
            stored["terms"] = terms.entries.associate { (name, term) ->
                val reading = (term as? Map<*, *>)?.get("reading") as? Map<*, *>
                val period = (reading?.get("selection") as? Map<*, *>)?.get("period") as? Map<*, *>
                name.toString() to if (period == null) term else {
                    val bounds = ModelPeriod.stored(period, zone)
                    val selection = (reading["selection"] as Map<*, *>).entries.associate { (k, v) -> k.toString() to (if (k == "period") bounds else v) }
                    mapOf("reading" to reading.entries.associate { (k, v) -> k.toString() to (if (k == "selection") selection else v) })
                }
            }
            // The written values of its readings' conditions (filters, the keep of their groups), by the type each faces (ConditionValues)
            @Suppress("UNCHECKED_CAST")
            val written = stored["terms"] as Map<String, Any?>
            val nodes = written.keys.map { name -> app.treelune.core.fields.settings.SettingNode.Term(name, name, setOf(app.treelune.core.terms.Term.Kind.READING), reference = "", emptyPeriod = null) }
            stored["terms"] = JsonUtils.toMap(ConditionValues(app.treelune.core.conditions.AppConditionSources(context, null), zone) { s.shared(it) }
                .toStored(nodes, JsonUtils.toJSONObject(written)))
        }
        return params + ("definition" to stored)
    }

    /**
     * A stopwatch command: the model names the entry by its id and the DURATION field by the
     * same path it reads it with ("data.value", "extra.sleep"); the service takes the entry,
     * the object the field lives in, and its name.
     *
     * @throws IllegalArgumentException when [field] is not a path inside data or extra
     */
    private fun durationCommand(command: DataCommand, operation: String): ExecutableCommand {
        val path = command.params["field"] as? String ?: ""
        val parsed = FieldPatternGrammar.parse(listOf(path))
        val (container, names) = parsed.inside.entries.singleOrNull()
            ?.takeIf { it.key == "data" || it.key == "extra" }
            ?.toPair()
            ?: throw IllegalArgumentException(s.shared("ai_error_duration_field_path").format(path))

        return ExecutableCommand(
            resource = "tool_data",
            operation = operation,
            params = mapOf(
                "tool_instance_id" to command.params["tool_instance_id"],
                "id" to command.params["id"],
                "container" to container,
                "field" to names.single()
            ),
            isActionCommand = true
        )
    }

    /**
     * A TOOL_OPERATION: the operation its tool's type declares (ToolOperation), run by that
     * type's service with the tool beside its parameters. The parameters' ISO 8601 dates and
     * durations become milliseconds where their schema marks them, then the parameters are
     * checked against that schema, generated from their declaration.
     *
     * @throws IllegalArgumentException when the tool's type declares no operation of that name,
     *   naming the ones it declares; or when the parameters do not hold to their schema
     */
    private fun toolOperationCommand(command: DataCommand): ExecutableCommand {
        val toolInstanceId = command.params["tool_instance_id"] as? String
            ?: throw IllegalArgumentException(s.shared("service_error_missing_tool_instance_id"))
        // Injected from the tool (injectTooltypeIfNeeded): absent, the tool was not found
        val tooltype = command.params["tooltype"] as? String
            ?: throw IllegalArgumentException(s.shared("service_error_tool_instance_not_found"))
        val toolType = ToolTypeManager.getToolType(tooltype)
            ?: throw IllegalArgumentException(s.shared("service_error_tool_instance_not_found"))

        val name = command.params["operation"] as? String ?: ""
        val operation = ToolOperations.find(toolType, name, context)
            ?: throw IllegalArgumentException(s.shared("ai_error_tool_operation_unknown").format(
                name, tooltype,
                toolType.getOperations(context).joinToString("; ") { "${it.name}: ${it.description}" }
                    .ifEmpty { s.shared("ai_error_tool_operation_none") }
            ))

        val schema = ToolOperations.schema(tooltype, operation, context)
        val zone = AppConfigManager.getDateTimeConfig().getZoneId()
        @Suppress("UNCHECKED_CAST")
        val params = (ModelValues.fromModel(command.params["params"] ?: emptyMap<String, Any?>(), JSONObject(schema.content), zone)
            as? Map<String, Any?>)
            ?.let { app.treelune.core.utils.JsonNulls.withoutNullKeys(it) } // a parameter set to null is not given
            ?: throw IllegalArgumentException(s.shared("ai_error_tool_operation_params_not_object"))
        val check = SchemaValidator.validate(schema, params, context)
        if (!check.isValid) throw IllegalArgumentException(check.errorMessage)

        return ExecutableCommand(
            resource = tooltype,
            operation = operation.name,
            params = params + ("tool_instance_id" to toolInstanceId),
            isActionCommand = true
        )
    }

    /**
     * [params] with the config's dates and durations turned into milliseconds, where the
     * config schema of its tooltype marks them (a Messages tool's delays, its schedule's dates)
     * or a condition's other side is one (ConditionValues), or a value of the user's fields is
     * given for a field holding one (FieldValuesForModel),
     * and those of "fill_values" where the new config's entry schema marks them.
     * The tooltype is the one injectTooltypeIfNeeded read from the tool for an update.
     */
    private suspend fun configToStoredForm(params: Map<String, Any?>): Map<String, Any?> {
        val tooltype = params["tooltype"] as? String ?: return params
        val toolType = ToolTypeManager.getToolType(tooltype) ?: return params
        // One element written alone (ConfigElements): its value read as it would be in its list,
        // beside the settings the tool stores, which say the variant its list belongs to
        val element = params["element"] as? Map<*, *>
        val value = element?.get(app.treelune.core.fields.settings.ConfigElements.VALUE) as? Map<*, *>
        val list = element?.get(app.treelune.core.fields.settings.ConfigElements.LIST) as? String
        if (element != null && value != null && list != null) {
            val stored = storedForm(storedChoices(params["tool_instance_id"] as? String) + (list to listOf(value)), toolType, tooltype) ?: return params
            return params + ("element" to element + (app.treelune.core.fields.settings.ConfigElements.VALUE to (stored[list] as? List<*>)?.firstOrNull()))
        }
        val config = params["config"] ?: return params
        val storedConfig = storedForm(config, toolType, tooltype) ?: return params
        return params.toMutableMap().apply {
            put("config", storedConfig)
            // The values given for fields the change makes required are entry values: read with
            // the schema of the entries the new config makes
            params["fill_values"]?.let { fill ->
                @Suppress("UNCHECKED_CAST")
                val newConfig = JsonUtils.toJSONObject(storedConfig as Map<String, Any?>)
                val entrySchema = JSONObject(BaseSchemas.getEntrySchemaOrThrow(toolType, newConfig, params["tool_instance_id"] as? String, context))
                put("fill_values", ModelValues.fromModel(fill, entrySchema, AppConfigManager.getDateTimeConfig().getZoneId()))
            }
        }
    }

    /**
     * The single values the config of the tool [toolInstanceId] stores at its first level, a
     * variant's selector among them; its lists and groups are left out, being in their stored
     * form already, which is not the one the model writes. None for a tool that is not found:
     * the service refuses the write.
     */
    private suspend fun storedChoices(toolInstanceId: String?): Map<String, Any?> {
        val tool = toolInstanceId?.let { app.treelune.core.database.AppDatabase.getDatabase(context).toolInstanceDao().getToolInstanceById(it) } ?: return emptyMap()
        return JsonUtils.toMap(JSONObject(tool.config_json)).filterValues { it != null && it !is Map<*, *> && it !is List<*> }
    }

    /** [config] as the model wrote it, in its stored form; null when it is not an object. */
    private suspend fun storedForm(config: Any, toolType: app.treelune.core.tools.ToolTypeContract, tooltype: String): Map<String, Any?>? {
        val schema = JSONObject(app.treelune.core.tools.ToolConfigSettings.schema(toolType, "${tooltype}_config", context).content)
        val zone = AppConfigManager.getDateTimeConfig().getZoneId()
        // The written values of its conditions, by the type each faces (ConditionValues)
        @Suppress("UNCHECKED_CAST")
        return (ModelValues.fromModel(config, schema, zone) as? Map<String, Any?>)?.let { values ->
            val nodes = app.treelune.core.tools.ToolConfigSettings.nodes(toolType, context)
            val written = JsonUtils.toJSONObject(values)
            val conditions = ConditionValues(toolType.conditionSources(app.treelune.core.conditions.AppConditionSources(context, toolType.getRowFields()), written, context), zone) { s.shared(it) }
                .toStored(nodes, written)
            // The values of its fields, by the field each is given for (FieldValuesForModel)
            JsonUtils.toMap(FieldValuesForModel.toStored(nodes, conditions, zone))
        }
    }

    /**
     * Turn the dates and durations the model writes into milliseconds, the form everything past
     * this point speaks (docs/reference.md, the rule of dates and durations). ISO 8601 is the model's form, and this is
     * the last place it is understood: the dispatcher, the services and the database see numbers.
     *
     * Where a value is a date or a duration is read from the tool's entry schema -- the one its
     * writes are validated against -- so a fixed field of the tool type, a user's field and the
     * core's timestamp are all found, and a text that merely looks like a date is left alone.
     * Converted: the entry the params stand for, and each entry of a batch.
     *
     * @throws IllegalArgumentException on a date or duration that does not read, and
     *   IllegalStateException when the tool or its schema cannot be read; processActionCommands
     *   turns either into an error the model reads. A value silently left as text would only be
     *   refused later, further from what caused it.
     */
    private suspend fun toStoredForm(params: Map<String, Any?>): Map<String, Any?> {
        val toolInstanceId = params["tool_instance_id"] as? String
            ?: throw IllegalStateException(s.shared("service_error_missing_tool_instance_id"))
        val schema = JSONObject(loadEntrySchema(toolInstanceId))
        val zone = AppConfigManager.getDateTimeConfig().getZoneId()

        @Suppress("UNCHECKED_CAST")
        val resolved = (ModelValues.fromModel(params, schema, zone) as Map<String, Any?>).toMutableMap()
        (params["entries"] as? List<*>)?.let { entries ->
            resolved["entries"] = entries.map { ModelValues.fromModel(it, schema, zone) }
        }
        return resolved
    }

    /** The entry schema of the tool [toolInstanceId], generated from its current config. */
    private suspend fun loadEntrySchema(toolInstanceId: String): String {
        val result = Coordinator(context).processUserAction(
            "tools.get",
            mapOf("tool_instance_id" to toolInstanceId)
        )
        val toolInstance = result.data?.get("tool_instance") as? Map<*, *>
        @Suppress("UNCHECKED_CAST")
        val config = (toolInstance?.get("config") as? Map<String, Any?>)?.let { JsonUtils.toJSONObject(it) }
        val toolType = (toolInstance?.get("tooltype") as? String)?.let { ToolTypeManager.getToolType(it) }
        if (!result.isSuccess || config == null || toolType == null) {
            throw IllegalStateException(s.shared("service_error_tool_instance_not_found"))
        }
        return BaseSchemas.getEntrySchemaOrThrow(toolType, config, toolInstanceId, context)
    }

    /**
     * Inject tooltype into command params by deducing from toolInstanceId
     *
     * AI should never provide tooltype - it's automatically deduced from the tool instance.
     * This ensures AI cannot spoof tooltype and provides single source of truth.
     *
     * A tooltype the AI provided is overwritten by the one read from the database.
     *
     * @param command DataCommand potentially missing tooltype
     * @return Command with tooltype injected at root level
     */
    private suspend fun injectTooltypeIfNeeded(command: DataCommand): DataCommand {
        val toolInstanceId = command.params["tool_instance_id"] as? String
            ?: return command

        // Fetch tool instance to get tooltype
        val coordinator = Coordinator(context)
        val result = coordinator.processUserAction(
            "tools.get",
            mapOf("tool_instance_id" to toolInstanceId)
        )

        if (!result.isSuccess) {
            return command
        }

        val toolInstance = result.data?.get("tool_instance") as? Map<*, *>
        val tooltype = toolInstance?.get("tooltype") as? String  // Note: DB column is "tooltype" not "tooltype"
            ?: return command

        // Inject tooltype at root level
        val enrichedParams = command.params.toMutableMap()
        enrichedParams["tooltype"] = tooltype

        LogManager.aiService("Injected tooltype '$tooltype' from tool instance $toolInstanceId", "DEBUG")

        return command.copy(params = enrichedParams)
    }

    /**
     * What is wrong with [command] against its declaration (AICommands): a type that is not a
     * command of [kind], or params it does not take, lacks, or types otherwise.
     */
    private fun declarationProblems(command: DataCommand, kind: CommandKind): MutableList<String> {
        val declared = AICommands.find(command.type)?.takeIf { it.kind == kind }
            ?: return mutableListOf(s.shared("ai_error_command_unknown_type").format(command.type))
        return declared.problems(command.params) { key, args -> s.shared(key).format(*args) }.toMutableList()
    }
}
