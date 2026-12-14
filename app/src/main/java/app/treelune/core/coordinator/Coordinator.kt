package app.treelune.core.coordinator

import android.content.Context
import app.treelune.core.utils.LogManager
import app.treelune.core.commands.CommandResult
import app.treelune.core.commands.CommandStatus
import app.treelune.core.services.ExecutableService
import app.treelune.core.services.OperationResult
import app.treelune.core.strings.Strings
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * CommandDispatcher - orchestrates all operations with unified resource.operation pattern.
 *
 * The operations given to one instance run one at a time, in the order they came: each caller
 * runs its own and gets its own result back. A long operation (`ExecutableService.longOperations`)
 * runs in the app's one place for it (`LongOperation`), whoever calls it.
 */
class Coordinator(private val context: Context) {
    private val lock = Mutex()

    private val serviceRegistry = ServiceRegistry(context)
    private val tokens = ConcurrentHashMap<String, CancellationToken>()
    
    /**
     * An action of the user, from a screen; called from inside an operation (a service calling
     * another), it keeps that operation's origin: the AI's import writes its lines as the AI.
     */
    suspend fun processUserAction(action: String, params: Map<String, Any?> = emptyMap()): CommandResult {
        // From inside an operation, the call is the app's own, whoever started that operation
        val running = kotlin.coroutines.coroutineContext[Origin]
        val command = convertToDispatchCommand(action, params, running?.source ?: Source.USER, byTheApp = running != null)
        return execute(command)
    }
    
    /** A command of the AI, whatever runs it: a chat, or a routine the scheduler started. */
    suspend fun processAICommand(action: String, params: Map<String, Any?> = emptyMap()): CommandResult {
        val command = convertToDispatchCommand(action, params, Source.AI)
        return execute(command)
    }
    
    /** A command of an AI outside the app, come through its MCP server. */
    suspend fun processExternalCommand(action: String, params: Map<String, Any?> = emptyMap()): CommandResult =
        execute(convertToDispatchCommand(action, params, Source.EXTERNAL))

    /** A command of [source], for a caller that runs commands of several origins (CommandExecutor). */
    suspend fun process(source: Source, action: String, params: Map<String, Any?> = emptyMap()): CommandResult = when (source) {
        Source.USER -> processUserAction(action, params)
        Source.AI -> processAICommand(action, params)
        Source.EXTERNAL -> processExternalCommand(action, params)
        Source.SCHEDULER -> processScheduledTask(action, params)
        Source.SYSTEM -> execute(convertToDispatchCommand(action, params, Source.SYSTEM, byTheApp = true))
    }

    /**
     * A step of a Task (docs/CORE.md, « Tasks »): the scheduler's, no one watching, yet written as
     * a step of the history of its own and undone as one — what a routine's AI command is,
     * without the AI.
     */
    suspend fun processTaskStep(action: String, params: Map<String, Any?>): CommandResult =
        execute(convertToDispatchCommand(action, params, Source.SCHEDULER))

    /** A task of a scheduler, which no one is watching. */
    suspend fun processScheduledTask(task: String, params: Map<String, Any?> = emptyMap()): CommandResult {
        val command = convertToDispatchCommand(task, params, Source.SCHEDULER, byTheApp = true)
        return execute(command)
    }
    
    /**
     * Convert action/params to DispatchCommand object
     */
    private fun convertToDispatchCommand(action: String, params: Map<String, Any?>, source: Source, byTheApp: Boolean = false): DispatchCommand {
        return DispatchCommand(
            action = action,
            params = params,
            source = source,
            byTheApp = byTheApp,
            id = null
        )
    }
    
    
    /** Runs [command] once the operations before it on this instance are done. */
    private suspend fun execute(command: DispatchCommand): CommandResult = lock.withLock {
        try {
            // Services receive only the command's own params: a read that refuses unknown params
            // (tool_data.get) would refuse anything added here
            try {
                val (resource, operation) = command.parseAction()
                val service = serviceRegistry.getService(resource)
                val refused = if (service == null) null else accessRefusal(command, resource, operation)
                if (service == null) {
                    CommandResult(
                        status = CommandStatus.ERROR,
                        error = "Service not found for resource: $resource"
                    )
                } else if (refused != null) {
                    LogManager.coordination("Refused beyond the access mask: ${command.action}: $refused", "INFO")
                    CommandResult(status = CommandStatus.ERROR, error = refused)
                } else if (operation in service.longOperations) {
                    // A long operation takes the app's one place for it, or is refused while another runs
                    val params = app.treelune.core.utils.JsonUtils.toJSONObject(command.params)
                    LongOperation.run(
                        label = service.verbalize(operation, params, context),
                        busy = { running -> CommandResult(status = CommandStatus.ERROR, error = Strings.`for`(context = context).shared("long_operation_busy").format(running.label)) }
                    ) { executeServiceOperation(command, service, operation) }
                } else {
                    executeServiceOperation(command, service, operation)
                }
            } catch (e: IllegalArgumentException) {
                CommandResult(
                    status = CommandStatus.UNKNOWN_ACTION,
                    error = "Invalid action format: ${command.action}"
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            CommandResult(
                status = CommandStatus.ERROR,
                error = "Command execution failed: ${e.message}"
            )
        }
    }

    /**
     * Why [command] goes beyond the access mask of the operation running (AccessScope: an
     * routine's AI), null when it does not or when there is none. What the app itself calls
     * from inside an operation is not held: the operation it serves was.
     */
    private suspend fun accessRefusal(command: DispatchCommand, resource: String, operation: String): String? {
        if (command.byTheApp) return null
        val scope = kotlin.coroutines.coroutineContext[app.treelune.core.access.AccessScope] ?: return null
        val lookups = app.treelune.core.access.DatabaseAccessLookups(context)
        val reaches = app.treelune.core.access.AccessRules.reach(resource, operation, command.params, lookups::isToolType)
        return app.treelune.core.access.AccessRules.refusal(scope.mask, scope.holder, reaches, lookups, Strings.`for`(context = context)::shared)
    }

    /**
     * Generic method to execute service operations - simplified for new architecture
     */
    private suspend fun executeServiceOperation(
        command: DispatchCommand,
        service: ExecutableService,
        operation: String
    ): CommandResult {
        val opId = command.id ?: "op_${System.currentTimeMillis()}"
        val token = CancellationToken()
        tokens[opId] = token
        
        return try {
            // Convert params Map to JSONObject with recursive conversion of nested structures
            // This ensures nested Maps/Lists are properly converted to JSONObject/JSONArray
            // (e.g., entries[].data becomes JSONObject instead of remaining as Map)
            val params = app.treelune.core.utils.JsonUtils.toJSONObject(command.params)

            // The origin goes with the operation, for its service and every call made from it, and
            // so does its step of the history: opened here for an operation asked from outside,
            // kept by every operation it calls (docs/DATA.md, « History of writes »)
            val running = kotlin.coroutines.coroutineContext[app.treelune.core.history.Step]
            val step = running ?: app.treelune.core.history.Step(
                source = command.source,
                isStep = !command.byTheApp,
                sessionId = kotlin.coroutines.coroutineContext[app.treelune.core.history.StepSession]?.sessionId
            )
            val began = System.nanoTime()
            val result = kotlinx.coroutines.withContext(Origin(command.source, command.byTheApp) + step) { service.execute(operation, params, token) }
            // Its own time, the operations it called included: what a slow screen is measured by
            val took = (System.nanoTime() - began) / 1_000_000
            if (running == null) app.treelune.core.history.Steps.close(context, step) {
                // A write's result names what its params alone may not, which may be gone by now: a
                // deletion's name, the tool of entries written by their ids
                val named = JSONObject(params.toString())
                (result.data?.get("name") as? String)?.takeIf { operation == "delete" }?.let { named.put("name", it) }
                (result.data?.get("tool_instance_id") as? String)?.takeIf { !named.has("tool_instance_id") }?.let { named.put("tool_instance_id", it) }
                service.verbalize(operation, named, context)
            }
            // The entries the step wrote start what listens to them, in the writer's context for
            // its chain, behind a gesture on a screen (AfterWrites); a long operation (an import, a backup, the demo) reloads data and starts nothing
            if (running == null && result.success && operation !in service.longOperations) {
                try {
                    app.treelune.core.triggers.AfterWrites.follow(context, byScreen = command.source == Source.USER) { app.treelune.core.triggers.EntryWrites.ofStep(context, step.id) }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    LogManager.coordination("Triggers of ${command.action} not run: ${e.message}", "ERROR")
                }
            }
            // One line per operation, which it names: the commonest line of the log, a failure kept longer
            if (result.success) LogManager.coordination("${command.action}: ok in $took ms", "VERBOSE")
            else LogManager.coordination("${command.action} failed in $took ms: ${result.error}", "INFO")
            // Asked from outside and done: said to whoever waits for it (the Guide's steps)
            if (result.success && !command.byTheApp) {
                PassedOperations.pass(PassedOperations.Passed(command.action, command.source, command.params, result.data ?: emptyMap()))
            }

            CommandResult(
                status = when {
                    result.cancelled -> CommandStatus.CANCELLED
                    result.success -> CommandStatus.SUCCESS
                    else -> CommandStatus.ERROR
                },
                message = if (result.success) "Operation completed successfully" else null,
                error = result.error,
                data = result.data
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            // The caller's scope ended (its screen left): nothing failed, the cancellation goes on
            throw e
        } catch (e: Exception) {
            CommandResult(
                status = CommandStatus.ERROR,
                error = "Service operation failed: ${e.message}"
            )
        } finally {
            tokens.remove(opId)
        }
    }
}
