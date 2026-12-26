package app.treelune.core.ai.processing

import android.content.Context
import app.treelune.core.coordinator.isSuccess
import app.treelune.core.ai.data.*
import app.treelune.core.ai.database.reasoning
import app.treelune.core.ai.domain.*
import app.treelune.core.ai.providers.AIClient
import app.treelune.core.ai.providers.AIFailure
import app.treelune.core.ai.providers.aiFailureOf
import app.treelune.core.ai.prompts.CommandExecutor
import app.treelune.core.ai.prompts.toPromptSection
import app.treelune.core.ai.prompts.exemptChars
import app.treelune.core.ai.prompts.PromptManager
import app.treelune.core.ai.state.AIMessageRepository
import app.treelune.core.ai.state.AIStateRepository
import app.treelune.core.utils.AppConfigManager
import app.treelune.core.ai.validation.ValidationResolver
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.utils.LogManager
import kotlinx.coroutines.*
import org.json.JSONObject
import java.util.UUID

/** The AI's commands that write values into a tool's entries, and so wait on its entries schema. */
private val WRITES_READING_SCHEMA = app.treelune.core.ai.data.AICommands.ALL.filter { it.writesEntries }.map { it.type }.toSet()

/** The phases of a round under way, the AI working without waiting for the user. */
private val ROUND_PHASES = setOf(
    Phase.EXECUTING_ENRICHMENTS, Phase.CALLING_AI, Phase.PARSING_AI_RESPONSE, Phase.PREPARING_CONTINUATION,
    Phase.EXECUTING_DATA_QUERIES, Phase.WAITING_NETWORK_RETRY, Phase.RETRYING_AFTER_FORMAT_ERROR,
    Phase.RETRYING_AFTER_ACTION_FAILURE
)

/**
 * Event processor with side effects for AI execution.
 *
 * Handles the event loop and all side effects based on phase transitions:
 * - Execute enrichments
 * - Call AI provider
 * - Parse AI responses
 * - Execute commands (data queries, actions)
 * - Handle network retry
 * - Manage user interactions (validation, communication)
 *
 * Architecture: Event-Driven State Machine (V2)
 * - Listens to state changes from AIStateRepository
 * - Executes side effects based on phase
 * - Emits new events to continue flow
 * - All side effects are async and cancellable
 */
class AIEventProcessor(
    private val context: Context,
    private val stateRepository: AIStateRepository,
    private val messageRepository: AIMessageRepository,
    private val coordinator: Coordinator,
    private val aiClient: AIClient,
    private val promptManager: PromptManager,
    private val validationResolver: ValidationResolver,
    private val commandExecutor: CommandExecutor
) {
    // An error escaping a job of this scope (the AI call, the actions, a retry) stops the round
    // instead of killing the app: the state, restored at the next start, would kill it again
    private val roundFailure = kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        processingScope.launch { stopRoundOnError(e) }
    }
    private val processingScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + roundFailure)
    private var networkRetryJob: Job? = null
    // The AI call in flight, run apart from the state loop so Stop and Interrupt can cancel it
    @Volatile private var aiCallJob: Job? = null
    // The actions being executed, apart from the state loop for the same reason
    @Volatile private var actionsJob: Job? = null
    private var sessionClosureJob: Job? = null
    private var initialized = false
    private var stateCollectorJob: Job? = null

    /**
     * Initialize processor and start listening to state changes.
     *
     * Protected against multiple calls: if already initialized, this is a no-op.
     * This prevents duplicate event handlers when MainActivity.onCreate() is called
     * multiple times (e.g., during configuration changes or activity recreation).
     */
    fun initialize() {
        if (initialized) {
            LogManager.aiSession(
                "AIEventProcessor.initialize() called but already initialized, ignoring",
                "DEBUG"
            )
            return
        }

        LogManager.aiSession(
            "AIEventProcessor.initialize() starting event loop",
            "INFO"
        )

        stateCollectorJob = processingScope.launch {
            // Before the restored state is handled: a round cut by the app closing is not taken
            // up again, nor its actions run a second time
            settleRoundCutByAppClosing()
            stateRepository.state.collect { state ->
                // Caught here so that the loop outlives the error and handles the next states
                try {
                    handleStateChange(state)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    stopRoundOnError(e)
                }
            }
        }

        initialized = true
    }

    /**
     * Emit an event to trigger state transition and side effects.
     *
     * This is the main entry point for all events.
     */
    suspend fun emit(incoming: AIEvent) {
        try {
            // A CHAT taken up again whose last message is a module nobody answered waits for
            // that answer again, its form back under the question
            val event = if (incoming is AIEvent.SessionActivationRequested && incoming.sessionType == SessionType.CHAT) {
                incoming.copy(awaitingAnswer = endsOnOpenModule(incoming.sessionId))
            } else incoming

            // Stop, Interrupt and every other ending cut the AI call in flight BEFORE the
            // transition, so no answer can arrive for a session that has moved on
            if (event is AIEvent.AIRoundInterrupted || event is AIEvent.SessionCompleted) {
                cancelAICall()
                cancelActions()
            }

            // Special handling for SchedulerHeartbeat before state transition
            if (event is AIEvent.SchedulerHeartbeat) {
                handleSchedulerHeartbeat()
                return // Don't transition state for heartbeat
            }

            // Special handling for CommunicationCancelled - create message BEFORE transition
            if (event is AIEvent.CommunicationCancelled) {
                val currentState = stateRepository.currentState
                val sessionId = currentState.sessionId

                if (sessionId != null) {
                    val s = app.treelune.core.strings.Strings.`for`(context = context)

                    // Create COMMUNICATION_CANCELLED system message
                    val cancelMessage = SessionMessage(
                        id = java.util.UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        sender = MessageSender.SYSTEM,
                        richContent = null,
                        textContent = s.shared("ai_module_cancelled"),
                        aiMessage = null,
                        aiMessageJson = null,
                        systemMessage = null,
                        executionMetadata = null,
                        excludeFromPrompt = false // Included in prompt so AI knows user cancelled
                    )

                    messageRepository.storeMessage(sessionId, cancelMessage)
                    LogManager.aiSession("Communication cancelled message created for session $sessionId", "DEBUG")
                }
            }

            // DataConfirmationReceived: the pending data joins the prompt, or is replaced by the
            // refusal, BEFORE the transition calls the AI
            if (event is AIEvent.DataConfirmationReceived) {
                val currentState = stateRepository.currentState
                val sessionId = currentState.sessionId
                val waiting = currentState.waitingContext as? WaitingContext.DataConfirmation
                if (sessionId != null && waiting != null) {
                    val pending = messageRepository.loadMessages(sessionId).firstOrNull { it.id == waiting.messageId }
                    val systemMessage = pending?.systemMessage
                    if (pending != null && systemMessage != null && waiting.alwaysSend) {
                        // The choice on the tools sent always, kept for the session, out of the prompt
                        val s = app.treelune.core.strings.Strings.`for`(context = context)
                        messageRepository.updateMessage(sessionId, pending.copy(systemMessage = systemMessage.copy(
                            type = if (event.approved) SystemMessageType.ALWAYS_SEND_ACCEPTED else SystemMessageType.ALWAYS_SEND_REFUSED,
                            summary = s.shared(if (event.approved) "ai_always_send_accepted" else "ai_always_send_refused").format(waiting.dataChars)
                        )))
                    } else if (pending != null && systemMessage != null) {
                        val resolved = if (event.approved) {
                            pending.copy(
                                systemMessage = systemMessage.copy(type = SystemMessageType.DATA_ADDED),
                                excludeFromPrompt = false
                            )
                        } else {
                            val s = app.treelune.core.strings.Strings.`for`(context = context)
                            pending.copy(
                                systemMessage = systemMessage.copy(
                                    type = SystemMessageType.DATA_REFUSED,
                                    summary = s.shared("ai_system_data_refused_by_user_shown").format(waiting.dataChars),
                                    formattedData = s.shared("ai_system_data_refused_by_user").format(waiting.dataChars)
                                ),
                                excludeFromPrompt = false
                            )
                        }
                        messageRepository.updateMessage(sessionId, resolved)
                    }
                }
            }

            // Special handling for ValidationReceived - create message BEFORE transition
            if (event is AIEvent.ValidationReceived) {
                val currentState = stateRepository.currentState
                val sessionId = currentState.sessionId

                if (sessionId != null && !event.approved) {
                    val s = app.treelune.core.strings.Strings.`for`(context = context)

                    // Create VALIDATION_REFUSED system message when user refuses
                    val refusalMessage = SessionMessage(
                        id = java.util.UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        sender = MessageSender.SYSTEM,
                        richContent = null,
                        textContent = s.shared("ai_system_validation_refused"),
                        aiMessage = null,
                        aiMessageJson = null,
                        systemMessage = null,
                        executionMetadata = null,
                        excludeFromPrompt = false // Included in prompt so AI knows user refused
                    )

                    messageRepository.storeMessage(sessionId, refusalMessage)
                    LogManager.aiSession("Validation refused message created for session $sessionId", "DEBUG")
                }
            }

            // Special handling for CommunicationResponseReceived - create message BEFORE transition
            if (event is AIEvent.CommunicationResponseReceived) {
                val currentState = stateRepository.currentState
                val sessionId = currentState.sessionId

                if (sessionId != null) {
                    val s = app.treelune.core.strings.Strings.`for`(context = context)

                    // Create system message with user response
                    val responsePrefix = s.shared("ai_module_response_prefix")
                    val responseMessage = SessionMessage(
                        id = java.util.UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        sender = MessageSender.SYSTEM,
                        richContent = null,
                        textContent = "$responsePrefix ${event.response}",
                        aiMessage = null,
                        aiMessageJson = null,
                        systemMessage = null,
                        executionMetadata = null,
                        excludeFromPrompt = false // Included in prompt so AI sees user response
                    )

                    messageRepository.storeMessage(sessionId, responseMessage)
                    // The note comes after the answer it qualifies
                    event.note?.let { note ->
                        messageRepository.storeMessage(sessionId, responseMessage.copy(
                            id = java.util.UUID.randomUUID().toString(),
                            timestamp = responseMessage.timestamp + 1,
                            textContent = "${s.shared("ai_module_note_prefix")} $note"
                        ))
                    }
                    LogManager.aiSession("Communication response message created for session $sessionId", "DEBUG")
                }
            }

            // Transition state via repository (atomic memory + DB)
            val newState = stateRepository.emit(event)

            // Side effects are handled by handleStateChange (via StateFlow collector)
            // No need to call explicitly here

        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.aiSession(
                "Event processing failed: ${incoming::class.simpleName}, error: ${e.message}",
                "ERROR",
                e
            )

            // Emit system error event, once: the error event failing in turn would loop
            if (incoming !is AIEvent.SystemErrorOccurred) emit(AIEvent.SystemErrorOccurred(e.message ?: "Unknown error"))
        }
    }

    /**
     * An error nothing else caught, in [e], stops the current round: a CHAT goes back to idle,
     * its session open, with the error said in its messages (not to the AI: the app failed, not
     * its answer); a ROUTINE_RUN ends in error. Its own failure is only logged.
     */
    private suspend fun stopRoundOnError(e: Throwable) {
        LogManager.aiSession("AI round stopped by an unexpected error: ${e.message}", "ERROR", e)
        try {
            val state = stateRepository.currentState
            val sessionId = state.sessionId ?: return
            val reason = e.message ?: e.javaClass.simpleName
            if (state.sessionType == SessionType.ROUTINE_RUN) {
                emit(AIEvent.SystemErrorOccurred(reason))
                return
            }
            val s = app.treelune.core.strings.Strings.`for`(context = context)
            messageRepository.storeMessage(sessionId, SessionMessage(
                id = UUID.randomUUID().toString(),
                timestamp = System.currentTimeMillis(),
                sender = MessageSender.SYSTEM,
                richContent = null,
                textContent = null,
                aiMessage = null,
                aiMessageJson = null,
                systemMessage = app.treelune.core.ai.data.SystemMessage(
                    type = SystemMessageType.APP_ERROR,
                    commandResults = emptyList(),
                    summary = s.shared("ai_round_failed"),
                    formattedData = reason
                ),
                executionMetadata = null,
                excludeFromPrompt = true
            ))
            emit(AIEvent.AIRoundInterrupted)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            LogManager.aiSession("Stopping the round after an error failed too: ${failure.message}", "ERROR", failure)
        }
    }

    /**
     * Say so when the roundtrip limit is what sent the session back to idle.
     *
     * A CHAT session never closes, so reaching the limit puts it back to IDLE and the end
     * reason is dropped -- which left nothing at all on screen. Every message sent afterwards
     * went the same way: stored, IDLE to EXECUTING_ENRICHMENTS, limit, back to IDLE, in
     * silence. The session looked broken rather than stopped, and the only trace was a log
     * line saying "Roundtrip limit reached".
     *
     * Reported on each return to idle rather than once, so the answer arrives with the
     * message it answers. Kept out of the prompt: the model never sees these rounds, and if
     * the limit is later raised the session resumes without a pile of notices in its history.
     */
    private suspend fun reportRoundtripLimit(state: AIState) {
        val sessionId = state.sessionId ?: return
        val sessionType = state.sessionType ?: return
        val limits = AppConfigManager.getAILimits().getLimitsForSessionType(sessionType)
        if (state.totalRoundtrips < limits.maxAutonomousRoundtrips) return

        val s = app.treelune.core.strings.Strings.`for`(context = context)

        messageRepository.storeMessage(sessionId, SessionMessage(
            id = java.util.UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            sender = MessageSender.SYSTEM,
            richContent = null,
            textContent = null,
            aiMessage = null,
            aiMessageJson = null,
            systemMessage = app.treelune.core.ai.data.SystemMessage(
                type = SystemMessageType.LIMIT_REACHED,
                commandResults = emptyList(),
                summary = s.shared("ai_limit_total_roundtrips_reached"),
                formattedData = null
            ),
            executionMetadata = null,
            excludeFromPrompt = true
        ))
    }

    /**
     * Handle state change and execute side effects based on phase.
     */
    private suspend fun handleStateChange(state: AIState) {
        when (state.phase) {
            Phase.IDLE -> {
                // Check if just transitioned from WAITING_COMMUNICATION_RESPONSE
                // This happens when CommunicationCancelled event is emitted
                // We need to handle the side effect here since the event itself doesn't have a dedicated phase
                // (No explicit handling needed - message creation is done in emit() before transition)
                reportRoundtripLimit(state)
            }

            Phase.EXECUTING_ENRICHMENTS -> {
                executeEnrichments(state)
            }

            Phase.CALLING_AI -> {
                // Off the state loop: the loop stays free to handle Stop and Interrupt while
                // the provider answers. One call at a time: a new one replaces any leftover.
                aiCallJob?.cancel()
                aiCallJob = processingScope.launch { callAI(state) }
            }

            Phase.PARSING_AI_RESPONSE -> {
                parseAIResponse(state)
            }

            Phase.PREPARING_CONTINUATION -> {
                prepareContinuation(state)
            }

            // A waiting phase builds its context once, on entering it (or on a restored session
            // entering it again). Setting the context emits a new state, which comes back here:
            // rebuilding it then would loop for as long as the rebuilt context is not equal to
            // the one already set.
            Phase.WAITING_VALIDATION -> {
                // Check if validation actually required via ValidationResolver
                // If yes: create WaitingContext and wait for user
                // If no: emit ValidationNotRequired to proceed directly to EXECUTING_ACTIONS
                if (state.waitingContext !is WaitingContext.Validation) checkValidationRequired(state)
            }

            Phase.WAITING_COMMUNICATION_RESPONSE -> {
                // Create WaitingContext with communication module for UI display
                if (state.waitingContext !is WaitingContext.Communication) createCommunicationWaitingContext(state)
            }

            Phase.WAITING_DATA_CONFIRMATION -> {
                // Rebuilt from the stored pending message, so the wait survives a restart
                if (state.waitingContext !is WaitingContext.DataConfirmation) createDataConfirmationWaitingContext(state)
            }

            Phase.EXECUTING_DATA_QUERIES -> {
                executeDataQueries(state)
            }

            Phase.EXECUTING_ACTIONS -> {
                // Off the state loop: an action can take minutes (an import), and Stop and
                // Interrupt must be handled meanwhile
                actionsJob?.cancel()
                actionsJob = processingScope.launch { executeActions(state) }
            }

            Phase.WAITING_NETWORK_RETRY -> {
                scheduleNetworkRetry(state)
            }

            Phase.RETRYING_AFTER_FORMAT_ERROR -> {
                // Transition directly to CALLING_AI
                emit(AIEvent.RetryScheduled)
            }

            Phase.RETRYING_AFTER_ACTION_FAILURE -> {
                // Transition directly to CALLING_AI
                emit(AIEvent.RetryScheduled)
            }

            Phase.INTERRUPTED -> {
                // Cancel any pending network retry
                networkRetryJob?.cancel()
                networkRetryJob = null

                // Create interruption system message (audit only, excluded from prompt)
                createInterruptionMessage(state)
                emit(AIEvent.InterruptionRecorded)
            }

            Phase.AWAITING_SESSION_CLOSURE -> {
                scheduleSessionClosure(state)
            }

            Phase.CLOSED -> {
                // Handle session completion cleanup
                handleSessionCompletion(state)

                // Try to activate next session AFTER cleanup is complete
                // This ensures endReason is persisted before scheduler checks DB
                processNextSessionActivation()
            }
        }
    }

    /**
     * Execute enrichments from user message.
     *
     * Flow:
     * 1. Load messages and find last USER message
     * 2. Check if enrichments already executed (SystemMessage follows USER message)
     * 3. Extract RichMessage and regenerate DataCommands from EnrichmentBlocks
     * 4. Transform commands via UserCommandProcessor
     * 5. Execute via CommandExecutor
     * 6. Store SystemMessage with results
     * 7. Emit EnrichmentsExecuted event with CommandResults
     *
     * Note: When user sends empty message (implicit "continue"), we skip enrichments
     * because they were already executed for the previous USER message.
     */
    private suspend fun executeEnrichments(state: AIState) {
        try {
            val sessionId = state.sessionId ?: run {
                LogManager.aiSession("executeEnrichments: No session ID in state", "ERROR")
                emit(AIEvent.SystemErrorOccurred("No session ID"))
                return
            }

            // 1. Load messages and find last USER message
            val messages = messageRepository.loadMessages(sessionId)
            val lastUserMessage = messages.lastOrNull { it.sender == MessageSender.USER }

            if (lastUserMessage == null) {
                LogManager.aiSession("executeEnrichments: No USER message found", "DEBUG")
                emit(AIEvent.EnrichmentsExecuted(emptyList()))
                return
            }

            // 2. Check if enrichments already executed for this USER message
            // If there's already a SYSTEM message after this USER message, enrichments were executed
            val lastUserMessageIndex = messages.indexOfLast { it.id == lastUserMessage.id }
            val hasSystemMessageAfter = messages.drop(lastUserMessageIndex + 1)
                .any { it.sender == MessageSender.SYSTEM }

            if (hasSystemMessageAfter) {
                LogManager.aiSession("executeEnrichments: Enrichments already executed for last USER message (implicit continue), skipping", "DEBUG")
                emit(AIEvent.EnrichmentsExecuted(emptyList()))
                return
            }

            val richContent = lastUserMessage.richContent
            if (richContent == null) {
                LogManager.aiSession("executeEnrichments: USER message has no richContent", "DEBUG")
                emit(AIEvent.EnrichmentsExecuted(emptyList()))
                return
            }

            // 3. Regenerate DataCommands from EnrichmentBlocks
            val enrichmentProcessor = app.treelune.core.ai.enrichments.EnrichmentProcessor(context, coordinator)
            val isRelative = state.sessionType == SessionType.ROUTINE_RUN
            val allDataCommands = mutableListOf<app.treelune.core.ai.data.DataCommand>()
            // What a block names and could not be attached: said to the AI with the rest, never left out in silence
            val failures = mutableListOf<app.treelune.core.ai.data.CommandResult>()
            fun failed(error: String) = failures.add(app.treelune.core.ai.data.CommandResult(command = "enrichments.attach", status = CommandStatus.FAILED,
                details = app.treelune.core.strings.Strings.`for`(context = context).shared("ai_enrichment_not_attached"), data = null, error = error, isActionCommand = false))

            for (segment in richContent.segments) {
                if (segment is app.treelune.core.ai.data.MessageSegment.EnrichmentBlock) {
                    try {
                        allDataCommands.addAll(enrichmentProcessor.generateCommands(
                            type = segment.type,
                            config = segment.config,
                            isRelative = isRelative
                        ))
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        LogManager.aiSession("executeEnrichments: a block could not be prepared: ${e.message}", "ERROR", e)
                        failed(e.message ?: e.javaClass.simpleName)
                    }
                }
            }

            if (allDataCommands.isEmpty() && failures.isEmpty()) {
                LogManager.aiSession("executeEnrichments: No enrichment commands generated", "DEBUG")
                emit(AIEvent.EnrichmentsExecuted(emptyList()))
                return
            }

            LogManager.aiSession("executeEnrichments: Generated ${allDataCommands.size} commands from enrichments", "DEBUG")

            // 4. Transform commands via UserCommandProcessor
            val processor = UserCommandProcessor(context)
            val transformed = processor.process(allDataCommands, periodReference(state, sessionId))
            transformed.errors.forEach { failed(it) }

            // 5. Execute via CommandExecutor with sessionId for schema deduplication
            val executor = commandExecutor
            val executed = executor.executeCommands(
                commands = transformed.executableCommands,
                messageType = SystemMessageType.DATA_ADDED,
                origin = app.treelune.core.coordinator.Source.USER,
                level = "enrichments",
                sessionId = sessionId  // Enable schema deduplication
            )
            val result = executed.copy(systemMessage = executed.systemMessage.copy(commandResults = failures + executed.systemMessage.commandResults))

            // 6. Store SystemMessage ONLY if commands were executed (even if all CACHED)
            // Note: If all toggles unchecked, no commands generated → no SystemMessage
            if (result.systemMessage.commandResults.isNotEmpty()) {
                val formattedData = result.promptResults.toPromptSection()
                val systemMessageWithData = result.systemMessage.copy(
                    formattedData = formattedData,
                    exemptChars = result.promptResults.exemptChars()
                )

                // DEBUG: Log schema.get results being stored
                val schemaResults = systemMessageWithData.commandResults.filter { it.command == "schemas.get" }
                if (schemaResults.isNotEmpty()) {
                    LogManager.aiSession("Storing ${schemaResults.size} schema.get results:", "DEBUG")
                    schemaResults.forEach { cmdResult ->
                        val schemaId = cmdResult.data?.get("schema_id")
                        LogManager.aiSession("  - schema_id=$schemaId, status=${cmdResult.status}, hasData=${cmdResult.data != null}", "DEBUG")
                    }
                }

                val systemSessionMessage = SessionMessage(
                    id = java.util.UUID.randomUUID().toString(),
                    timestamp = System.currentTimeMillis(),
                    sender = MessageSender.SYSTEM,
                    richContent = null,
                    textContent = null,
                    aiMessage = null,
                    aiMessageJson = null,
                    systemMessage = systemMessageWithData,
                    executionMetadata = null,
                    excludeFromPrompt = false
                )

                // Above the size threshold the data waits for the user (CHAT) or is refused (ROUTINE_RUN)
                if (storeDataWithinThreshold(state, sessionId, systemSessionMessage)) return
                LogManager.aiSession("Stored enrichments SystemMessage with ${result.systemMessage.commandResults.size} results", "DEBUG")
            } else {
                LogManager.aiSession("No commands executed from enrichments - skipping SystemMessage creation", "DEBUG")
            }

            // 7. Emit event with CommandResults
            emit(AIEvent.EnrichmentsExecuted(result.systemMessage.commandResults))

        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.aiSession("executeEnrichments failed: ${e.message}", "ERROR", e)
            emit(AIEvent.SystemErrorOccurred(e.message ?: "Unknown error"))
        }
    }

    /**
     * Call AI provider with current prompt.
     *
     * Flow:
     * 1. Verify provider exists and is configured
     * 2. Build prompt data from session
     * 3. Check network availability
     * 4. Call AI provider
     * 5. Store AI message (raw JSON)
     * 6. Parse AI response
     * 7. Emit AIResponseReceived → triggers PARSING_AI_RESPONSE phase
     */
    private suspend fun callAI(state: AIState) {
        val sessionId = state.sessionId ?: run {
            LogManager.aiSession("callAI: No session ID in state", "ERROR")
            emit(AIEvent.SystemErrorOccurred("No session ID"))
            return
        }

        val s = app.treelune.core.strings.Strings.`for`(context = context)
        // Tells, even after a cancellation, whether the request had gone out to the provider
        val requestSent = app.treelune.core.ai.providers.RequestSent()

        try {

            // 1. Verify provider before building prompt
            val providerCheckResult = app.treelune.core.ai.providers.ProviderVerifier.verifyProvider(state, context)
            if (!providerCheckResult.isValid) {
                LogManager.aiSession("callAI: Provider check failed: ${providerCheckResult.errorMessage}", "ERROR")
                if (goOverToFallback(state, sessionId, AIFailure.CONFIG, false, providerCheckResult.errorMessage ?: "")) return

                // Create system message for both CHAT and ROUTINE_RUN (visible in UI, excluded from prompt)
                val errorMessage = SessionMessage(
                    id = java.util.UUID.randomUUID().toString(),
                    timestamp = System.currentTimeMillis(),
                    sender = MessageSender.SYSTEM,
                    richContent = null,
                    textContent = null,
                    aiMessage = null,
                    aiMessageJson = null,
                    systemMessage = app.treelune.core.ai.data.SystemMessage(
                        type = SystemMessageType.PROVIDER_ERROR,
                        commandResults = emptyList(),
                        summary = s.shared("ai_provider_not_ready_shown"),
                        formattedData = providerCheckResult.errorMessage ?: s.shared("ai_error_provider_not_found")
                    ),
                    executionMetadata = null,
                    excludeFromPrompt = true // Excluded from prompt (audit only)
                )
                messageRepository.storeMessage(sessionId, errorMessage)

                // Emit ProviderErrorOccurred - state machine handles CHAT vs ROUTINE_RUN differently
                // CHAT: returns to IDLE (session stays active)
                // ROUTINE_RUN: closes session with ERROR reason
                emit(AIEvent.ProviderErrorOccurred(providerCheckResult.errorMessage ?: "Provider error"))
                return
            }

            // The day's budget reached, no call starts: a conversation hands back, a routine's run ends
            app.treelune.core.ai.budget.Budget.refusal(context)?.let { refusal ->
                LogManager.aiSession("callAI: the day's budget is reached", "WARN")
                messageRepository.storeMessage(sessionId, SessionMessage(
                    id = java.util.UUID.randomUUID().toString(),
                    timestamp = System.currentTimeMillis(),
                    sender = MessageSender.SYSTEM,
                    richContent = null,
                    textContent = null,
                    aiMessage = null,
                    aiMessageJson = null,
                    systemMessage = app.treelune.core.ai.data.SystemMessage(
                        type = SystemMessageType.PROVIDER_ERROR,
                        commandResults = emptyList(),
                        summary = refusal,
                        formattedData = null
                    ),
                    executionMetadata = null,
                    excludeFromPrompt = true
                ))
                emit(AIEvent.ProviderErrorOccurred(refusal))
                return
            }

            // 2. The provider the check found: the session's own, a conversation's first call
            // having taken the default
            val providerId: String = providerCheckResult.providerId!!

            // The reasoning the conversation asks of its model, refused before any call when the
            // model in use does not take it: changed since, it is the user's to set again
            val reasoning = app.treelune.core.database.AppDatabase.getDatabase(context).aiDao().getSession(sessionId)?.reasoning()
            reasoning?.let { aiClient.reasoningRefusal(it, providerId) }?.let { refusal ->
                LogManager.aiSession("callAI: the session's reasoning refused: $refusal", "WARN")
                messageRepository.storeMessage(sessionId, SessionMessage(
                    id = java.util.UUID.randomUUID().toString(),
                    timestamp = System.currentTimeMillis(),
                    sender = MessageSender.SYSTEM,
                    richContent = null,
                    textContent = null,
                    aiMessage = null,
                    aiMessageJson = null,
                    systemMessage = app.treelune.core.ai.data.SystemMessage(
                        type = SystemMessageType.PROVIDER_ERROR,
                        commandResults = emptyList(),
                        summary = s.shared("ai_session_reasoning_refused_shown"),
                        formattedData = refusal
                    ),
                    executionMetadata = null,
                    excludeFromPrompt = true
                ))
                emit(AIEvent.ProviderErrorOccurred(refusal))
                return
            }

            // 3. The tools sent always, above their threshold, wait for the user's choice in a CHAT
            if (holdForAlwaysSend(state, sessionId)) return

            // 4. Build prompt data
            val promptData = promptManager.buildPromptData(sessionId, context)

            // Check network availability
            if (!app.treelune.core.utils.NetworkUtils.isNetworkAvailable(context)) {
                LogManager.aiSession("callAI: Network unavailable", "WARN")

                // Create system message (visible in UI, excluded from prompt)
                val networkErrorMessage = SessionMessage(
                    id = java.util.UUID.randomUUID().toString(),
                    timestamp = System.currentTimeMillis(),
                    sender = MessageSender.SYSTEM,
                    richContent = null,
                    textContent = null,
                    aiMessage = null,
                    aiMessageJson = null,
                    systemMessage = app.treelune.core.ai.data.SystemMessage(
                        type = SystemMessageType.NETWORK_ERROR,
                        commandResults = emptyList(),
                        summary = s.shared("ai_error_network_unavailable"),
                        formattedData = null
                    ),
                    executionMetadata = null,
                    excludeFromPrompt = true // Excluded from prompt (audit only)
                )
                messageRepository.storeMessage(sessionId, networkErrorMessage)

                if (state.sessionType == SessionType.ROUTINE_RUN) {
                    // ROUTINE_RUN: infinite retry with 30s delay
                    emit(AIEvent.NetworkErrorOccurred(0))
                } else {
                    // CHAT: immediate failure
                    emit(AIEvent.SystemErrorOccurred("Network unavailable"))
                }
                return
            }

            // Call AI provider with determined providerId
            LogManager.aiSession("callAI: Calling AI provider (providerId: $providerId)", "DEBUG")
            val response = withContext(requestSent) { aiClient.query(promptData, providerId, reasoning) }

            // Stop and Interrupt cancel this call, but a response can land in the instant between
            // the answer and the cancellation: the session must still be the one that asked
            currentCoroutineContext().ensureActive()
            val currentState = stateRepository.currentState
            if (currentState.phase != Phase.CALLING_AI || currentState.sessionId != sessionId) {
                LogManager.aiSession("callAI: Session moved on during AI call (phase=${currentState.phase}, sessionId=${currentState.sessionId}), dropping response", "INFO")
                return
            }

            if (response.success) {
                LogManager.aiSession("callAI: AI response received (${response.tokensUsed} tokens)", "INFO")

                // Store AI message with raw JSON and token metrics
                val aiMessage = SessionMessage(
                    id = java.util.UUID.randomUUID().toString(),
                    timestamp = System.currentTimeMillis(),
                    sender = MessageSender.AI,
                    richContent = null,
                    textContent = null,
                    aiMessage = null, // Will be parsed in PARSING phase
                    aiMessageJson = response.content,
                    systemMessage = null,
                    executionMetadata = null,
                    excludeFromPrompt = false,
                    // Token usage from API response
                    inputTokens = response.inputTokens,
                    cacheWriteTokens = response.cacheWriteTokens,
                    cacheReadTokens = response.cacheReadTokens,
                    outputTokens = response.tokensUsed,
                    pricing = callPricing(providerId, response)
                )

                messageRepository.storeMessage(sessionId, aiMessage)
                // The day's budget: its alert, then its end, each told once a day
                app.treelune.core.ai.budget.Budget.afterCall(context)

                // Emit success → triggers parsing
                emit(AIEvent.AIResponseReceived(response.content))

            } else {
                val errorMessage = response.errorMessage ?: "Unknown error"
                val failure = response.failure ?: AIFailure.REFUSED
                LogManager.aiSession("callAI: AI provider error ($failure): $errorMessage", "ERROR")

                if (failure == AIFailure.CUT) {
                    // Cut at its length limit: nothing of it carried out. The AI is told, and asked
                    // again once to say less or work in several rounds; cut again, the session stops
                    val previous = messageRepository.loadMessages(sessionId).lastOrNull()
                    val again = previous?.systemMessage?.type == SystemMessageType.ANSWER_CUT
                    messageRepository.storeMessage(sessionId, SessionMessage(
                        id = java.util.UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        sender = MessageSender.SYSTEM,
                        richContent = null,
                        textContent = null,
                        aiMessage = null,
                        aiMessageJson = null,
                        systemMessage = app.treelune.core.ai.data.SystemMessage(
                            type = SystemMessageType.ANSWER_CUT,
                            commandResults = emptyList(),
                            summary = s.shared(if (again) "ai_error_answer_cut_again" else "ai_error_answer_cut_retried").format(response.tokensUsed),
                            formattedData = s.shared("ai_answer_cut_notice").format(response.tokensUsed)
                        ),
                        executionMetadata = null,
                        // The first reaches the AI, the notice in place of the summary (PromptManager)
                        excludeFromPrompt = again,
                        // Answered, so billed: its usage counts in the session's cost
                        inputTokens = response.inputTokens,
                        cacheWriteTokens = response.cacheWriteTokens,
                        cacheReadTokens = response.cacheReadTokens,
                        outputTokens = response.tokensUsed,
                        pricing = callPricing(providerId, response)
                    ))
                    app.treelune.core.ai.budget.Budget.afterCall(context)
                    if (again) emit(AIEvent.ProviderErrorOccurred(errorMessage))
                    else emit(AIEvent.ParseErrorOccurred(errorMessage)) // Asked again at once, as after a format error
                } else if (failure == AIFailure.EMPTY) {
                    // Answered with no text: asked again once, at once. The previous message
                    // being the notice of a first empty answer, this one is the second.
                    val previous = messageRepository.loadMessages(sessionId).lastOrNull()
                    val again = previous?.systemMessage?.type == SystemMessageType.EMPTY_ANSWER
                    messageRepository.storeMessage(sessionId, SessionMessage(
                        id = java.util.UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        sender = MessageSender.SYSTEM,
                        richContent = null,
                        textContent = null,
                        aiMessage = null,
                        aiMessageJson = null,
                        systemMessage = app.treelune.core.ai.data.SystemMessage(
                            type = SystemMessageType.EMPTY_ANSWER,
                            commandResults = emptyList(),
                            summary = s.shared(if (again) "ai_error_empty_answer_again" else "ai_error_empty_answer_retried"),
                            formattedData = errorMessage
                        ),
                        executionMetadata = null,
                        excludeFromPrompt = true, // The same request goes again, unchanged
                        // Answered, so billed: its usage counts in the session's cost
                        inputTokens = response.inputTokens,
                        cacheWriteTokens = response.cacheWriteTokens,
                        cacheReadTokens = response.cacheReadTokens,
                        outputTokens = response.tokensUsed,
                        pricing = callPricing(providerId, response)
                    ))
                    if (again && goOverToFallback(state, sessionId, failure, true, errorMessage)) return
                    if (again) emit(AIEvent.ProviderErrorOccurred(errorMessage))
                    else emit(AIEvent.ParseErrorOccurred(errorMessage)) // Retries at once, as after a format error
                } else if (goOverToFallback(state, sessionId, failure, false, errorMessage)) {
                    return
                } else if (failure != AIFailure.NETWORK) {
                    // The provider was reached, or may have been (LOST): retrying on a timer
                    // would bill the same call again
                    // Create system message (visible in UI, excluded from prompt)
                    val systemErrorMessage = SessionMessage(
                        id = java.util.UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        sender = MessageSender.SYSTEM,
                        richContent = null,
                        textContent = null,
                        aiMessage = null,
                        aiMessageJson = null,
                        systemMessage = app.treelune.core.ai.data.SystemMessage(
                            type = SystemMessageType.PROVIDER_ERROR,
                            commandResults = emptyList(),
                            summary = failureShown(failure),
                            formattedData = errorMessage
                        ),
                        executionMetadata = null,
                        excludeFromPrompt = true, // Excluded from prompt (audit only)
                        usageUnknown = failure == AIFailure.LOST // Sent, maybe billed, usage lost
                    )
                    messageRepository.storeMessage(sessionId, systemErrorMessage)

                    emit(AIEvent.ProviderErrorOccurred(errorMessage))
                } else {
                    // Nothing reached the provider: waiting for the network costs nothing
                    // Create system message (visible in UI, excluded from prompt)
                    val networkErrorMessage = SessionMessage(
                        id = java.util.UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        sender = MessageSender.SYSTEM,
                        richContent = null,
                        textContent = null,
                        aiMessage = null,
                        aiMessageJson = null,
                        systemMessage = app.treelune.core.ai.data.SystemMessage(
                            type = SystemMessageType.NETWORK_ERROR,
                            commandResults = emptyList(),
                            summary = failureShown(failure),
                            formattedData = errorMessage
                        ),
                        executionMetadata = null,
                        excludeFromPrompt = true // Excluded from prompt (audit only)
                    )
                    messageRepository.storeMessage(sessionId, networkErrorMessage)

                    emit(AIEvent.NetworkErrorOccurred(0))
                }
            }

        } catch (e: CancellationException) {
            // Stop or Interrupt: whoever cancelled has already moved the session on. A request
            // that had gone out may still be billed: say so, in a message that counts in the session's cost.
            LogManager.aiSession("callAI: AI call cancelled (request sent: ${requestSent.sent})", "INFO")
            if (requestSent.sent) {
                withContext(NonCancellable) {
                    messageRepository.storeMessage(sessionId, SessionMessage(
                        id = java.util.UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        sender = MessageSender.SYSTEM,
                        richContent = null,
                        textContent = s.shared("ai_call_cut_after_sending"),
                        aiMessage = null,
                        aiMessageJson = null,
                        systemMessage = null,
                        executionMetadata = null,
                        excludeFromPrompt = true, // Audit only
                        usageUnknown = true
                    ))
                }
            }
            throw e
        } catch (e: Exception) {
            LogManager.aiSession("callAI failed: ${e.message}", "ERROR", e)

            // The HTTP call has its own catch inside the client, so what lands here comes from
            // our own handling around it. Only an I/O error is worth waiting on.
            val failure = aiFailureOf(e)

            // Create system message (visible in UI, excluded from prompt)
            val exceptionErrorMessage = SessionMessage(
                id = java.util.UUID.randomUUID().toString(),
                timestamp = System.currentTimeMillis(),
                sender = MessageSender.SYSTEM,
                richContent = null,
                textContent = null,
                aiMessage = null,
                aiMessageJson = null,
                systemMessage = app.treelune.core.ai.data.SystemMessage(
                    type = if (failure == AIFailure.NETWORK) SystemMessageType.NETWORK_ERROR else SystemMessageType.PROVIDER_ERROR,
                    commandResults = emptyList(),
                    // Thrown in our own handling around the call, unless it is an I/O error
                    summary = if (failure == AIFailure.NETWORK || failure == AIFailure.LOST) failureShown(failure) else s.shared("ai_failure_app_shown"),
                    formattedData = e.message ?: e.javaClass.simpleName
                ),
                executionMetadata = null,
                excludeFromPrompt = true // Excluded from prompt (audit only)
            )
            messageRepository.storeMessage(sessionId, exceptionErrorMessage)

            if (failure == AIFailure.NETWORK) {
                emit(AIEvent.NetworkErrorOccurred(0))
            } else {
                emit(AIEvent.ProviderErrorOccurred(e.message ?: "Unknown error"))
            }
        }
    }

    /**
     * Parse AI response JSON into AIMessage structure.
     *
     * Flow:
     * 1. Load last AI message
     * 2. Parse aiMessageJson → AIMessage with full validation
     * 3. Validate constraints (mutual exclusivity, field dependencies)
     * 4. Validate communication module schemas if present
     * 5. Log parsed structure and format errors
     * 6. Emit AIResponseParsed or ParseErrorOccurred
     *
     * Fallback: If parsing fails, creates AIMessage with translated error prefix.
     *
     * Uses AIResponseParser logic for validation rules.
     */
    private suspend fun parseAIResponse(state: AIState) {
        try {
            val sessionId = state.sessionId ?: run {
                LogManager.aiSession("parseAIResponse: No session ID in state", "ERROR")
                emit(AIEvent.SystemErrorOccurred("No session ID"))
                return
            }

            val s = app.treelune.core.strings.Strings.`for`(context = context)

            // Load last AI message
            val messages = messageRepository.loadMessages(sessionId)
            val lastAIMessage = messages.lastOrNull { it.sender == MessageSender.AI }

            if (lastAIMessage == null || lastAIMessage.aiMessageJson == null) {
                LogManager.aiSession("parseAIResponse: No AI message to parse", "ERROR")
                emit(AIEvent.ParseErrorOccurred("No AI message found"))
                return
            }

            val aiMessageJson = lastAIMessage.aiMessageJson
            val formatErrors = mutableListOf<String>()

            // Log raw response (VERBOSE)
            LogManager.aiSession("AI RAW RESPONSE: $aiMessageJson", "VERBOSE")

            // The response's one JSON object, out of the code block or the sentence around it
            val envelope = ResponseEnvelope.split(aiMessageJson)
            val cleanedJson = envelope?.json ?: aiMessageJson.trim()

            // Parse JSON → AIMessage
            val parsedAIMessage = AIMessage.fromJson(cleanedJson)

            if (parsedAIMessage != null && envelope != null && envelope.outside.isNotEmpty()) {
                setTextOutsideJsonApart(sessionId, lastAIMessage, envelope)
            }

            if (parsedAIMessage != null) {
                val cleanedAIMessage = parsedAIMessage
                val hasActionCommands = parsedAIMessage.actionCommands != null && parsedAIMessage.actionCommands.isNotEmpty()

                // Validate field constraints (from AIResponseParser logic)
                val dataCommandsList = cleanedAIMessage.dataCommands
                val hasDataCommands = dataCommandsList != null && dataCommandsList.isNotEmpty()
                val hasCommunicationModule = cleanedAIMessage.communicationModule != null

                // Count action types present
                val actionTypesCount = listOf(hasDataCommands, hasActionCommands, hasCommunicationModule).count { it }

                // Rule 1: At most one action type
                if (actionTypesCount > 1) {
                    val presentTypes = mutableListOf<String>()
                    if (hasDataCommands) presentTypes.add("data_commands")
                    if (hasActionCommands) presentTypes.add("action_commands")
                    if (hasCommunicationModule) presentTypes.add("communication_module")
                    formatErrors.add(s.shared("ai_error_validation_multiple_action_types").format(presentTypes.joinToString(", ")))
                }

                // Rule 2: a validation asked only with actionCommands; false asks for nothing, as absent does
                if (cleanedAIMessage.validationRequest == true && !hasActionCommands) {
                    formatErrors.add(s.shared("ai_error_validation_request_without_actions"))
                }

                // Rule 2b: a post_text says the actions are done, so it comes only with them; one
                // written without actions is sent back, the AI putting its text in pre_text
                if (cleanedAIMessage.postText != null && !hasActionCommands) {
                    formatErrors.add(s.shared("ai_error_post_text_without_actions"))
                }

                // Rule 3: nobody answers a routine's question while it runs; refused so that its
                // AI carries on alone, its summary saying what it assumed
                if (hasCommunicationModule && state.sessionType == SessionType.ROUTINE_RUN) {
                    formatErrors.add(s.shared("ai_error_communication_module_in_routine"))
                }

                // Check the communication module's fields before anything reads them
                cleanedAIMessage.communicationModule?.let { module ->
                    app.treelune.core.ai.data.CommunicationModules.check(module.declaration, context)?.let {
                        formatErrors.add(s.shared("ai_error_communication_module_invalid").format(it))
                    }
                }

                // If format errors detected, store FORMAT_ERROR message and emit error event
                if (formatErrors.isNotEmpty()) {
                    LogManager.aiSession("parseAIResponse: Format errors detected: ${formatErrors.joinToString("; ")}", "WARN")

                    // Create FORMAT_ERROR system message for AI to see and fix
                    val formatErrorMessage = SessionMessage(
                        id = java.util.UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        sender = MessageSender.SYSTEM,
                        richContent = null,
                        textContent = null,
                        aiMessage = null,
                        aiMessageJson = null,
                        systemMessage = app.treelune.core.ai.data.SystemMessage(
                            type = SystemMessageType.FORMAT_ERROR,
                            commandResults = emptyList(),
                            summary = s.shared("ai_format_error_shown"),
                            formattedData = s.shared("ai_error_format_errors").format(formatErrors.joinToString("; "))
                        ),
                        executionMetadata = null,
                        excludeFromPrompt = false // Sent to AI prompt for correction
                    )
                    messageRepository.storeMessage(sessionId, formatErrorMessage)

                    emit(AIEvent.ParseErrorOccurred(formatErrors.joinToString("; ")))
                    return
                }

                // Log parsed structure (DEBUG) - using cleanedAIMessage
                LogManager.aiSession(
                    "AI PARSED MESSAGE:\n" +
                    "  preText: ${cleanedAIMessage.preText.take(100)}${if (cleanedAIMessage.preText.length > 100) "..." else ""}\n" +
                    "  validationRequest: ${cleanedAIMessage.validationRequest ?: "null"}\n" +
                    "  dataCommands: ${cleanedAIMessage.dataCommands?.size ?: 0} commands\n" +
                    "  actionCommands: ${cleanedAIMessage.actionCommands?.size ?: 0} commands\n" +
                    "  postText: ${cleanedAIMessage.postText?.take(50) ?: "null"}\n" +
                    "  keepControl: ${cleanedAIMessage.keepControl ?: "null"}\n" +
                    "  communicationModule: ${cleanedAIMessage.communicationModule?.let { "${it.fields.size} fields" } ?: "null"}\n" +
                    "  completed: ${cleanedAIMessage.completed ?: "null"}",
                    "DEBUG"
                )

                // Update message in DB with parsed AIMessage (follows pattern of enrichments/actions storage)
                val updatedMessage = lastAIMessage.copy(aiMessage = cleanedAIMessage, aiMessageJson = cleanedJson)
                messageRepository.updateMessage(sessionId, updatedMessage)

                // Writes on tools whose schema the AI lacks go no further, not even to validation
                if (holdWritesForSchemas(sessionId, cleanedAIMessage)) return

                emit(AIEvent.AIResponseParsed(cleanedAIMessage))

            } else {
                // Parsing failed - create fallback message
                LogManager.aiSession("parseAIResponse: JSON parsing failed, creating fallback message", "WARN")

                val errorPrefix = s.shared("ai_response_invalid_format")
                val fallbackMessage = AIMessage(
                    preText = "$errorPrefix ${aiMessageJson.take(500)}",
                    validationRequest = null,
                    dataCommands = null,
                    actionCommands = null,
                    postText = null,
                    keepControl = null,
                    communicationModule = null,
                    completed = null
                )

                // Log fallback (DEBUG)
                LogManager.aiSession(
                    "AI FALLBACK MESSAGE (invalid JSON):\n" +
                    "  preText: ${fallbackMessage.preText.take(100)}${if (fallbackMessage.preText.length > 100) "..." else ""}",
                    "DEBUG"
                )

                // Text ahead of the JSON (a sentence, a <thinking> block) is the usual cause:
                // the error quotes it, so the AI sees what it wrote instead of a bare "invalid format"
                val jsonStart = cleanedJson.indexOf('{')
                val formatErrorSummary = if (jsonStart != 0) {
                    val leadingText = (if (jsonStart < 0) cleanedJson else cleanedJson.substring(0, jsonStart)).trim()
                    val excerpt = if (leadingText.length > 120) leadingText.take(120) + "…" else leadingText
                    s.shared("ai_error_format_text_before_json").format(excerpt)
                } else {
                    // A brace or a bracket that does not close where it should: the error says
                    // where, quoting the 60 characters that lead to it, so the AI fixes it instead
                    // of sending it again
                    ResponseEnvelope.bracketBreak(cleanedJson)?.let { at ->
                        val excerpt = cleanedJson.substring(maxOf(0, at - 60), minOf(cleanedJson.length, at + 1))
                        s.shared("ai_error_format_brackets").format(at, excerpt)
                    } ?: s.shared("ai_error_format_invalid_json")
                }

                // Create FORMAT_ERROR system message for AI to see and fix
                val formatErrorMessage = SessionMessage(
                    id = java.util.UUID.randomUUID().toString(),
                    timestamp = System.currentTimeMillis(),
                    sender = MessageSender.SYSTEM,
                    richContent = null,
                    textContent = null,
                    aiMessage = null,
                    aiMessageJson = null,
                    systemMessage = app.treelune.core.ai.data.SystemMessage(
                        type = SystemMessageType.FORMAT_ERROR,
                        commandResults = emptyList(),
                        summary = s.shared("ai_format_error_shown"),
                        formattedData = formatErrorSummary
                    ),
                    executionMetadata = null,
                    excludeFromPrompt = false // Sent to AI prompt for correction
                )
                messageRepository.storeMessage(sessionId, formatErrorMessage)

                emit(AIEvent.ParseErrorOccurred("Failed to parse AI response JSON"))
            }

        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.aiSession("parseAIResponse failed: ${e.message}", "ERROR", e)

            // Create FORMAT_ERROR system message for AI to see
            val sessionId = state.sessionId
            if (sessionId != null) {
                val formatErrorMessage = SessionMessage(
                    id = java.util.UUID.randomUUID().toString(),
                    timestamp = System.currentTimeMillis(),
                    sender = MessageSender.SYSTEM,
                    richContent = null,
                    textContent = null,
                    aiMessage = null,
                    aiMessageJson = null,
                    systemMessage = app.treelune.core.ai.data.SystemMessage(
                        type = SystemMessageType.FORMAT_ERROR,
                        commandResults = emptyList(),
                        summary = app.treelune.core.strings.Strings.`for`(context = context).shared("ai_format_error_shown"),
                        formattedData = app.treelune.core.strings.Strings.`for`(context = context).shared("ai_error_parsing_technical").format(e.message ?: e.javaClass.simpleName)
                    ),
                    executionMetadata = null,
                    excludeFromPrompt = false
                )
                messageRepository.storeMessage(sessionId, formatErrorMessage)
            }

            emit(AIEvent.ParseErrorOccurred(e.message ?: "Unknown parsing error"))
        }
    }

    /**
     * Text the AI wrote around its JSON, set apart: its message keeps the JSON alone, which is what
     * its history replays, and a system message quotes the text to the user while the AI reads
     * only that it was set aside (PromptManager).
     */
    private suspend fun setTextOutsideJsonApart(sessionId: String, aiMessage: SessionMessage, envelope: ResponseEnvelope.Split) {
        val s = app.treelune.core.strings.Strings.`for`(context = context)
        LogManager.aiSession("parseAIResponse: text outside the JSON set apart (${envelope.outside.length} chars)", "INFO")
        messageRepository.updateMessage(sessionId, aiMessage.copy(aiMessageJson = envelope.json))
        messageRepository.storeMessage(sessionId, SessionMessage(
            id = java.util.UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            sender = MessageSender.SYSTEM,
            richContent = null,
            textContent = null,
            aiMessage = null,
            aiMessageJson = null,
            systemMessage = app.treelune.core.ai.data.SystemMessage(
                type = SystemMessageType.TEXT_OUTSIDE_JSON,
                commandResults = emptyList(),
                summary = s.shared("ai_text_outside_json_set_apart").format(envelope.outside),
                formattedData = s.shared("ai_text_outside_json_notice")
            ),
            executionMetadata = null
        ))
    }

    /**
     * Prepare continuation guidance message based on continuation reason.
     *
     * Flow:
     * 1. Determine guidance message based on continuationReason
     * 2. Store guidance as SYSTEM message
     * 3. Emit ContinuationReady to continue to CALLING_AI
     */
    private suspend fun prepareContinuation(state: AIState) {
        try {
            val sessionId = state.sessionId ?: run {
                LogManager.aiSession("prepareContinuation: No session ID in state", "ERROR")
                emit(AIEvent.SystemErrorOccurred("No session ID"))
                return
            }

            val reason = state.continuationReason ?: run {
                LogManager.aiSession("prepareContinuation: No continuation reason", "ERROR")
                emit(AIEvent.SystemErrorOccurred("No continuation reason"))
                return
            }

            val s = app.treelune.core.strings.Strings.`for`(context = context)

            // Determine guidance message based on reason
            // What the AI is told, and the plain sentence the chat shows for it
            val (type, shown, guidanceText) = when (reason) {
                ContinuationReason.ROUTINE_NO_COMMANDS -> Triple(
                    SystemMessageType.ROUTINE_NO_COMMANDS, s.shared("ai_routine_no_commands_shown"), s.shared("ai_routine_no_commands_guidance")
                )
                ContinuationReason.COMPLETION_CONFIRMATION_REQUIRED -> Triple(
                    SystemMessageType.COMPLETED_CONFIRMATION, s.shared("ai_completion_confirmation_shown"), s.shared("ai_completion_confirmation_required")
                )
                ContinuationReason.SUMMARY_REQUIRED -> Triple(
                    SystemMessageType.COMPLETED_CONFIRMATION, s.shared("ai_summary_required_shown"), s.shared("ai_summary_required")
                )
            }

            LogManager.aiSession("prepareContinuation: Creating guidance message for reason: $reason", "DEBUG")

            // Store guidance as SYSTEM message (sent to AI in prompt)
            val guidanceMessage = SessionMessage(
                id = UUID.randomUUID().toString(),
                timestamp = System.currentTimeMillis(),
                sender = MessageSender.SYSTEM,
                richContent = null,
                textContent = null,
                aiMessage = null,
                aiMessageJson = null,
                systemMessage = app.treelune.core.ai.data.SystemMessage(
                    type = type,
                    commandResults = emptyList(),
                    summary = shown,
                    formattedData = guidanceText
                ),
                executionMetadata = null,
                excludeFromPrompt = false // Included in AI prompt
            )

            messageRepository.storeMessage(sessionId, guidanceMessage)

            // Emit ContinuationReady to transition to CALLING_AI
            emit(AIEvent.ContinuationReady)

        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.aiSession("prepareContinuation failed: ${e.message}", "ERROR", e)
            emit(AIEvent.SystemErrorOccurred(e.message ?: "Unknown error"))
        }
    }

    /**
     * The instant this session's relative periods resolve against.
     *
     * A ROUTINE_RUN reads the data of the run it was scheduled for, not of the moment it finally
     * got to run: reopened after a long absence, a daily routine catching up on the 3rd of
     * August must read the 3rd of August. Everything else resolves against the clock.
     *
     * The scheduled time is read from the session rather than carried in the state, so a resumed
     * session gets the same answer as the run that started it.
     */
    private suspend fun periodReference(state: AIState, sessionId: String): Long {
        if (state.sessionType != SessionType.ROUTINE_RUN) {
            return System.currentTimeMillis()
        }

        val sessionResult = coordinator.processUserAction("ai_sessions.get_session", mapOf(
            "session_id" to sessionId
        ))
        val sessionData = (sessionResult.data?.get("session") as? Map<*, *>)
        val scheduled = sessionData?.get("scheduled_execution_time") as? Long

        if (scheduled == null) {
            // A ROUTINE_RUN session always carries one; without it the periods would silently
            // move to today, which is the bug this exists to prevent.
            LogManager.aiSession("periodReference: ROUTINE_RUN session $sessionId has no scheduledExecutionTime, falling back to now (data error)", "ERROR")
            return System.currentTimeMillis()
        }

        LogManager.aiSession("periodReference: ROUTINE_RUN session $sessionId resolves periods on its scheduled time", "DEBUG")
        return scheduled
    }

    /**
     * Cancel the AI call in flight, if any. Cancelling closes its HTTP connection at once.
     */
    private fun cancelAICall() {
        aiCallJob?.let { job ->
            if (job.isActive) LogManager.aiSession("Cancelling AI call in flight", "INFO")
            job.cancel()
        }
        aiCallJob = null
    }

    /**
     * Schedule network retry with 30s delay.
     */
    private fun scheduleNetworkRetry(state: AIState) {
        // Cancel previous retry if any
        networkRetryJob?.cancel()

        networkRetryJob = processingScope.launch {
            delay(30_000L) // 30 seconds

            // Check if still in network retry phase (could have been interrupted)
            val currentState = stateRepository.currentState
            if (currentState.phase != Phase.WAITING_NETWORK_RETRY) {
                LogManager.aiSession("scheduleNetworkRetry: Phase changed during delay, cancelling retry", "DEBUG")
                return@launch
            }

            // Check if network is now available
            if (app.treelune.core.utils.NetworkUtils.isNetworkAvailable(context)) {
                emit(AIEvent.NetworkAvailable)
            } else {
                // Schedule another retry
                emit(AIEvent.NetworkRetryScheduled)
            }
        }
    }

    /**
     * Execute data query commands.
     *
     * Flow:
     * 1. Load last AI message and extract dataCommands
     * 2. Process via AICommandProcessor
     * 3. Execute via CommandExecutor
     * 4. Store SystemMessage with formatted data
     * 5. Emit DataQueriesExecuted event
     */
    private suspend fun executeDataQueries(state: AIState) {
        try {
            val sessionId = state.sessionId ?: run {
                LogManager.aiSession("executeDataQueries: No session ID in state", "ERROR")
                emit(AIEvent.SystemErrorOccurred("No session ID"))
                return
            }

            // Load last AI message
            val messages = messageRepository.loadMessages(sessionId)
            val lastAIMessage = messages.lastOrNull { it.sender == MessageSender.AI }

            if (lastAIMessage == null || lastAIMessage.aiMessage == null) {
                LogManager.aiSession("executeDataQueries: No AI message with parsed content", "ERROR")
                emit(AIEvent.DataQueriesExecuted(emptyList()))
                return
            }

            val dataCommands = lastAIMessage.aiMessage.dataCommands
            if (dataCommands.isNullOrEmpty()) {
                LogManager.aiSession("executeDataQueries: No dataCommands to execute", "DEBUG")
                emit(AIEvent.DataQueriesExecuted(emptyList()))
                return
            }

            LogManager.aiSession("executeDataQueries: Executing ${dataCommands.size} data commands", "DEBUG")

            // Process via AICommandProcessor
            val processor = AICommandProcessor(context)
            val transformationResult = processor.processDataCommands(dataCommands, periodReference(state, sessionId))

            // Check if all commands were successfully transformed
            if (transformationResult.errors.isNotEmpty()) {
                LogManager.aiSession("executeDataQueries: ${transformationResult.errors.size} command(s) failed transformation", "WARN")

                // Detailed errors for the AI to see and fix
                storeCommandError(sessionId, transformationResult.errors.joinToString("; "))
                emit(AIEvent.ParseErrorOccurred("${transformationResult.errors.size} dataCommands failed transformation"))
                return
            }

            // Execute via CommandExecutor with sessionId for schema deduplication
            val executor = commandExecutor
            val result = try {
                withinAccess(state) { executor.executeCommands(
                    commands = transformationResult.executableCommands,
                    messageType = SystemMessageType.DATA_ADDED,
                    origin = app.treelune.core.coordinator.Source.AI,
                    level = "ai_data",
                    sessionId = sessionId  // Enable schema deduplication
                ) }
            } catch (e: CommandExecutor.UnreadableSchema) {
                // A tool that does not exist (an id mistaken or cut short): the reads are refused
                // as a command error, which the AI corrects, as the writes are — the session goes on
                LogManager.aiSession("Reads refused: ${e.message}", "WARN")
                storeCommandError(sessionId, e.reason)
                emit(AIEvent.ParseErrorOccurred(e.message ?: "unreadable schema"))
                return
            }

            // Store SystemMessage with formattedData
            // For DATA_ADDED: rebuild formattedData from promptResults
            // For SCHEMA_REQUIRED: keep original formattedData (promptResults is empty)
            val systemMessageWithData = if (result.promptResults.isNotEmpty()) {
                val formattedData = result.promptResults.toPromptSection()
                result.systemMessage.copy(formattedData = formattedData, exemptChars = result.promptResults.exemptChars())
            } else {
                // Keep original formattedData (already set in CommandExecutor for SCHEMA_REQUIRED)
                result.systemMessage
            }

            val systemSessionMessage = SessionMessage(
                id = java.util.UUID.randomUUID().toString(),
                timestamp = System.currentTimeMillis(),
                sender = MessageSender.SYSTEM,
                richContent = null,
                textContent = null,
                aiMessage = null,
                aiMessageJson = null,
                systemMessage = systemMessageWithData,
                executionMetadata = null,
                excludeFromPrompt = false
            )

            // Above the size threshold the data waits for the user (CHAT) or is refused (ROUTINE_RUN)
            if (storeDataWithinThreshold(state, sessionId, systemSessionMessage)) return

            // Emit event
            emit(AIEvent.DataQueriesExecuted(result.systemMessage.commandResults))

        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.aiSession("executeDataQueries failed: ${e.message}", "ERROR", e)
            emit(AIEvent.SystemErrorOccurred(e.message ?: "Unknown error"))
        }
    }

    /**
     * A command refused before it ran, stored for the AI to read and correct ([details], in the
     * service's words) and shown to the user as a command error.
     */
    private suspend fun storeCommandError(sessionId: String, details: String) {
        val s = app.treelune.core.strings.Strings.`for`(context = context)
        messageRepository.storeMessage(sessionId, SessionMessage(
            id = java.util.UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            sender = MessageSender.SYSTEM,
            richContent = null,
            textContent = null,
            aiMessage = null,
            aiMessageJson = null,
            systemMessage = app.treelune.core.ai.data.SystemMessage(
                type = SystemMessageType.FORMAT_ERROR,
                commandResults = emptyList(),
                summary = s.shared("ai_command_error_shown"),
                formattedData = s.shared("ai_error_command_transformation").format(details)
            ),
            executionMetadata = null,
            excludeFromPrompt = false // Sent to AI prompt for correction
        ))
    }

    /**
     * Execute action commands with validation logic.
     *
     * Flow:
     * 1. Load last AI message and extract actionCommands
     * 2. Check if validation is required (ValidationResolver)
     * 3. If validation required:
     *    - Create fallback VALIDATION_CANCELLED message
     *    - Update waiting context in state repository
     *    - State machine will transition to WAITING_VALIDATION
     * 4. If no validation:
     *    - Process via AICommandProcessor
     *    - Execute via CommandExecutor
     *    - Store postText if present and all success
     *    - Store SystemMessage with results
     *    - Emit ActionsExecuted with results, success status, and keepControl
     */
    private suspend fun executeActions(state: AIState) {
        try {
            val sessionId = state.sessionId ?: run {
                LogManager.aiSession("executeActions: No session ID in state", "ERROR")
                emit(AIEvent.SystemErrorOccurred("No session ID"))
                return
            }

            // Load last AI message
            val messages = messageRepository.loadMessages(sessionId)
            val lastAIMessage = messages.lastOrNull { it.sender == MessageSender.AI }

            if (lastAIMessage == null || lastAIMessage.aiMessage == null) {
                LogManager.aiSession("executeActions: No AI message with parsed content", "ERROR")
                emit(AIEvent.ActionsExecuted(emptyList(), true, false))
                return
            }

            val aiMessage = lastAIMessage.aiMessage
            val actionCommands = aiMessage.actionCommands
            if (actionCommands.isNullOrEmpty()) {
                LogManager.aiSession("executeActions: No actionCommands to execute", "DEBUG")
                emit(AIEvent.ActionsExecuted(emptyList(), true, false))
                return
            }

            LogManager.aiSession("executeActions: Processing ${actionCommands.size} action commands", "DEBUG")

            // Validation has already been checked in WAITING_VALIDATION phase (CHAT)
            // or skipped entirely (ROUTINE_RUN)
            // Now execute actions directly

            // Process via AICommandProcessor
            val processor = AICommandProcessor(context)
            val transformationResult = processor.processActionCommands(actionCommands)

            // Check if all commands were successfully transformed
            if (transformationResult.errors.isNotEmpty()) {
                        LogManager.aiSession("executeActions: ${transformationResult.errors.size} command(s) failed transformation", "WARN")

                        // Create FORMAT_ERROR message with detailed errors for AI to see and fix
                        val s = app.treelune.core.strings.Strings.`for`(context = context)
                        val errorDetails = transformationResult.errors.joinToString("; ")
                        val formatErrorMessage = SessionMessage(
                            id = java.util.UUID.randomUUID().toString(),
                            timestamp = System.currentTimeMillis(),
                            sender = MessageSender.SYSTEM,
                            richContent = null,
                            textContent = null,
                            aiMessage = null,
                            aiMessageJson = null,
                            systemMessage = app.treelune.core.ai.data.SystemMessage(
                                type = SystemMessageType.FORMAT_ERROR,
                                commandResults = emptyList(),
                                summary = s.shared("ai_command_error_shown"),
                                formattedData = s.shared("ai_error_command_transformation").format(errorDetails)
                            ),
                            executionMetadata = null,
                            excludeFromPrompt = false // Sent to AI prompt for correction
                        )
                        messageRepository.storeMessage(sessionId, formatErrorMessage)

                        emit(AIEvent.ParseErrorOccurred("${transformationResult.errors.size} actionCommands failed transformation"))
                        return
                    }

                    // Execute via CommandExecutor with sessionId (for consistency, though actions typically don't need deduplication)
                    val executor = commandExecutor
                    val result = withinAccess(state) { executor.executeCommands(
                        commands = transformationResult.executableCommands,
                        messageType = SystemMessageType.ACTIONS_EXECUTED,
                        origin = app.treelune.core.coordinator.Source.AI,
                        level = "ai_actions",
                        sessionId = sessionId
                    ) }

                    // Check if all succeeded
                    val allSuccess = result.systemMessage.commandResults.all {
                        it.status == CommandStatus.SUCCESS
                    }

                    // A post_text says the actions are done: after a failure it is not shown, and the
                    // AI is told so, which its own history, holding it still, does not say
                    val postTextNotShown = if (!allSuccess && aiMessage.postText != null)
                        app.treelune.core.strings.Strings.`for`(context = context).shared("ai_posttext_not_shown") else null

                    // Store SystemMessage with results (always, even on failure)
                    val systemSessionMessage = SessionMessage(
                        id = java.util.UUID.randomUUID().toString(),
                        timestamp = System.currentTimeMillis(),
                        sender = MessageSender.SYSTEM,
                        richContent = null,
                        textContent = null,
                        aiMessage = null,
                        aiMessageJson = null,
                        // Sent without asking anyone: held to the session's data threshold
                        systemMessage = result.systemMessage.withinChars(
                            AppConfigManager.getAILimits().getLimitsForSessionType(state.sessionType ?: SessionType.CHAT).maxDataChars
                        ) { app.treelune.core.strings.Strings.`for`(context = context).shared("ai_system_result_cut").format(it) }
                            .let { message -> postTextNotShown?.let { message.copy(summary = message.summary + "\n" + it) } ?: message },
                        executionMetadata = null,
                        excludeFromPrompt = false
                    )

                    messageRepository.storeMessage(sessionId, systemSessionMessage)

                    if (allSuccess) {
                        // All actions succeeded

                        aiMessage.postText?.let { storePostText(sessionId, it) }

                        // Emit success event with keepControl flag
                        val keepControl = aiMessage.keepControl == true
                        emit(AIEvent.ActionsExecuted(
                            results = result.systemMessage.commandResults,
                            allSuccess = true,
                            keepControl = keepControl
                        ))
                    } else {
                        // Some actions failed - emit ActionFailureOccurred for retry logic
                        LogManager.aiSession("executeActions: ${result.systemMessage.commandResults.count { it.status != CommandStatus.SUCCESS }} actions failed", "WARN")
                        emit(AIEvent.ActionFailureOccurred(
                            errors = result.systemMessage.commandResults
                        ))
                    }

        } catch (e: CancellationException) {
            // Stopped or interrupted: what ran is done, the operation in progress was abandoned
            withContext(NonCancellable) { storeActionsCutMessage(state, "ai_actions_stopped") }
            throw e
        } catch (e: Exception) {
            LogManager.aiSession("executeActions failed: ${e.message}", "ERROR", e)
            emit(AIEvent.SystemErrorOccurred(e.message ?: "Unknown error"))
        }
    }

    /**
     * The AI's post_text shown, as a message of its own: excluded from the prompt, the AI reading
     * it already in its answer's JSON.
     */
    private suspend fun storePostText(sessionId: String, text: String) {
        messageRepository.storeMessage(sessionId, SessionMessage(
            id = java.util.UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            sender = MessageSender.AI,
            richContent = null,
            textContent = text,
            aiMessage = null,
            aiMessageJson = null,
            systemMessage = null,
            executionMetadata = null,
            excludeFromPrompt = true
        ))
    }

    /**
     * Cancel the actions being executed, and wait for their end to be recorded: the message that
     * says so comes before what the stop or the interruption writes. Not waited for from inside
     * them, which would wait for itself.
     */
    private suspend fun cancelActions() {
        val job = actionsJob ?: return
        actionsJob = null
        if (job == currentCoroutineContext()[Job]) job.cancel() else job.cancelAndJoin()
    }

    /**
     * A session the app was closed on while it executed actions is not executed again: an
     * action replayed would be done twice (an entry created twice, an import run again). Its
     * restored state ends there, with a message that says so, to the AI as to the user: a CHAT
     * goes back to idle, a ROUTINE_RUN ends INTERRUPTED, which the scheduler does not resume.
     * Reads (enrichments, data queries) and the AI call are resumed as before: running them
     * again changes nothing.
     */
    private suspend fun settleRoundCutByAppClosing() {
        val state = stateRepository.currentState
        if (state.phase == Phase.EXECUTING_ACTIONS) {
            LogManager.aiSession("Session ${state.sessionId} restored while executing actions: not run again", "WARN")
            storeActionsCutMessage(state, "ai_actions_cut_by_app_closing")
            if (state.sessionType == SessionType.ROUTINE_RUN) emit(AIEvent.SessionCompleted(SessionEndReason.INTERRUPTED))
            else emit(AIEvent.AIRoundInterrupted)
            return
        }
        // A routine closed with the app while its closure was counting down is closed at once,
        // its end the one it had reached: its summary kept and its end signalled (RunEnd)
        if (state.phase == Phase.AWAITING_SESSION_CLOSURE) {
            LogManager.aiSession("Session ${state.sessionId} restored awaiting closure: closed", "WARN")
            emit(AIEvent.SessionCompleted(checkNotNull(state.endReason) { "Session ${state.sessionId} awaiting closure without an end reason" }))
            return
        }
        // A CHAT restored in the middle of a round waits for the user rather than taking the
        // round up at start: a round that brought the app down would bring it down at every
        // start. A ROUTINE_RUN is taken up, the scheduler's way; an error stops it (stopRoundOnError).
        if (state.sessionType == SessionType.CHAT && state.phase in ROUND_PHASES) {
            LogManager.aiSession("CHAT ${state.sessionId} restored in ${state.phase}: round interrupted", "WARN")
            emit(AIEvent.AIRoundInterrupted)
        }
    }

    /**
     * A routine's run whose call failed by [failure] goes over to its fallback provider, when it
     * has one and [failure] is one it takes over (ProviderFallback): said in the run — its first
     * choice, why it failed, who goes on —, then the same request sent again at once. False when
     * it does not, the failure then treated as any.
     */
    private suspend fun goOverToFallback(state: AIState, sessionId: String, failure: AIFailure, emptyAgain: Boolean, error: String): Boolean {
        if (state.sessionType != SessionType.ROUTINE_RUN || !app.treelune.core.ai.providers.ProviderFallback.takesOver(failure, emptyAgain)) return false
        val s = app.treelune.core.strings.Strings.`for`(context = context)
        val taken = coordinator.processUserAction("ai_sessions.take_fallback", mapOf("session_id" to sessionId))
        if (!taken.isSuccess) {
            LogManager.aiSession("callAI: no fallback taken: ${taken.error}", "INFO")
            return false
        }
        messageRepository.storeMessage(sessionId, SessionMessage(
            id = java.util.UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            sender = MessageSender.SYSTEM,
            richContent = null,
            textContent = null,
            aiMessage = null,
            aiMessageJson = null,
            systemMessage = app.treelune.core.ai.data.SystemMessage(
                type = SystemMessageType.PROVIDER_FALLBACK,
                commandResults = emptyList(),
                summary = s.shared(when (failure) {
                    AIFailure.EMPTY -> "ai_provider_fallback_empty"
                    AIFailure.CONFIG -> "ai_provider_fallback_config"
                    else -> "ai_provider_fallback_refused"
                }).format(taken.data?.get("first_name") ?: s.shared("ai_provider_first_choice"), taken.data?.get("provider_name")),
                formattedData = error
            ),
            executionMetadata = null,
            excludeFromPrompt = true // The same request goes again, to another provider
        ))
        emit(AIEvent.ParseErrorOccurred(error)) // Sent again at once, as after a format error
        return true
    }

    /** What a failed call says to the user, by why it failed; the provider's own words go in the details. */
    private fun failureShown(failure: AIFailure): String {
        val s = app.treelune.core.strings.Strings.`for`(context = context)
        return when (failure) {
            AIFailure.NETWORK -> s.shared("ai_failure_network_shown")
            AIFailure.LOST -> s.shared("ai_error_response_lost")
            AIFailure.REFUSED, AIFailure.EMPTY -> s.shared("ai_failure_refused_shown")
            AIFailure.CONFIG, AIFailure.CUT -> s.shared("ai_failure_config_shown")
        }
    }

    /** A message, sent to the AI too, that the actions of [state]'s session were cut, in the words of [key]. */
    private suspend fun storeActionsCutMessage(state: AIState, key: String) {
        val sessionId = state.sessionId ?: return
        val s = app.treelune.core.strings.Strings.`for`(context = context)
        messageRepository.storeMessage(sessionId, SessionMessage(
            id = UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            sender = MessageSender.SYSTEM,
            richContent = null,
            textContent = s.shared(key),
            aiMessage = null,
            aiMessageJson = null,
            systemMessage = null,
            executionMetadata = null,
            excludeFromPrompt = false // The AI must know which of its actions may not have run
        ))
    }

    /**
     * Schedule session closure with 5s delay (ROUTINE_RUN only), with the end the session reached
     * that phase with: completed, or its roundtrips used up.
     */
    private fun scheduleSessionClosure(state: AIState) {
        val endReason = checkNotNull(state.endReason) { "Session ${state.sessionId} awaiting closure without an end reason" }
        // Cancel previous closure job if any
        sessionClosureJob?.cancel()

        sessionClosureJob = processingScope.launch {
            delay(5_000L) // 5 seconds

            // Check if session is still in AWAITING_SESSION_CLOSURE phase
            val currentState = stateRepository.currentState
            if (currentState.phase == Phase.AWAITING_SESSION_CLOSURE) {
                emit(AIEvent.SessionCompleted(endReason))
            }
        }

        LogManager.aiSession(
            "Session closure scheduled in 5s for session ${state.sessionId}",
            "DEBUG"
        )
    }

    /**
     * Handle session completion cleanup.
     *
     * Persists endReason to DB (already done via syncStateToDb),
     * shows toast for ERROR endReason, clears cache, and forces IDLE.
     */
    private suspend fun handleSessionCompletion(state: AIState) {
        val sessionId = state.sessionId ?: return
        val endReason = state.endReason

        LogManager.aiSession(
            "Session completed: $sessionId, reason: $endReason",
            "INFO"
        )

        // Show toast for provider errors (ERROR reason)
        if (endReason == SessionEndReason.ERROR) {
            val s = app.treelune.core.strings.Strings.`for`(context = context)
            val errorMessage = s.shared("ai_provider_error") // "Erreur du fournisseur IA"

            // Show toast on main thread
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                app.treelune.core.ui.UI.Toast(
                    message = errorMessage,
                    duration = app.treelune.core.ui.Duration.LONG
                )
            }
        }

        // A routine's run over for good: its summary kept, and whether it waits for the user (RunEnd)
        if (state.sessionType == SessionType.ROUTINE_RUN && endReason !in SessionEndReason.resumable) {
            app.treelune.core.ai.orchestration.RunEnd.end(context, sessionId, endReason, messageRepository.loadMessages(sessionId))
        }

        // Clear message cache
        messageRepository.clearCache(sessionId)

        // Cancel any pending jobs
        networkRetryJob?.cancel()
        sessionClosureJob?.cancel()

        // What a provider keeps running for this session stops
        aiClient.sessionEnded(sessionId)

        // Force state to idle
        stateRepository.forceIdle()
        // No longer active: a chat that waited no longer does (ChatWaiting)
        app.treelune.core.utils.DataChangeNotifier.notifyAISessionsChanged(null)

        // Note: processNextSessionActivation() is now called in handleStateChange(Phase.CLOSED)
        // after this function completes, ensuring endReason is persisted before scheduler checks DB
    }

    /**
     * Create interruption system message (audit only).
     *
     * This message is excluded from prompt to avoid polluting AI context.
     * It's only for user history/audit trail.
     */
    private suspend fun createInterruptionMessage(state: AIState) {
        val sessionId = state.sessionId ?: return

        val s = app.treelune.core.strings.Strings.`for`(context = context)

        val message = SessionMessage(
            id = UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            sender = MessageSender.SYSTEM,
            richContent = null,
            textContent = s.shared("ai_round_interrupted"),
            aiMessage = null,
            aiMessageJson = null,
            systemMessage = null,
            executionMetadata = null,
            excludeFromPrompt = true // Excluded from AI prompt
        )

        messageRepository.storeMessage(sessionId, message)

        LogManager.aiSession("Interruption message created for session $sessionId", "DEBUG")
    }

    /**
     * Hold back the actions of [message] when they write in a tool whose entries schema the AI
     * has not received in the session, or create a tool of a type whose config schema it has
     * not: a SCHEMA_REQUIRED message brings the missing schemas, with the first level of their
     * type's entry, and SchemaRequired sends the AI back to its actions. Checked before
     * validation, so the user never approves actions worded without their schema.
     *
     * Deleting needs no schema: it reads no value. The schemas are stored whatever their size —
     * the threshold guards the user's data, and a schema refused would leave the AI stuck.
     *
     * A schema that cannot be read (a tool that does not exist, most often) refuses the writes
     * as a command error, in the service's words: nothing is done, and the AI corrects them.
     *
     * @return true when the writes were held back, so the caller must not carry on
     */
    private suspend fun holdWritesForSchemas(sessionId: String, message: AIMessage): Boolean {
        val actions = message.actionCommands.orEmpty()
        val writtenTools = actions.filter { it.type in WRITES_READING_SCHEMA }.mapNotNull { it.params["tool_instance_id"] as? String }
        val createdTypes = actions.filter { it.type == "CREATE_TOOL" }.mapNotNull { it.params["tooltype"] as? String }
        if (writtenTools.isEmpty() && createdTypes.isEmpty()) return false

        val systemMessage = try {
            commandExecutor.schemaRequiredForActions(writtenTools, createdTypes, sessionId) ?: return false
        } catch (e: CommandExecutor.UnreadableSchema) {
            LogManager.aiSession("Writes refused: ${e.message}", "WARN")
            storeCommandError(sessionId, e.reason)
            emit(AIEvent.ParseErrorOccurred(e.message ?: "unreadable schema"))
            return true
        }
        messageRepository.storeMessage(sessionId, SessionMessage(
            id = java.util.UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            sender = MessageSender.SYSTEM,
            richContent = null,
            textContent = null,
            aiMessage = null,
            aiMessageJson = null,
            systemMessage = systemMessage,
            executionMetadata = null,
            excludeFromPrompt = false
        ))
        emit(AIEvent.SchemaRequired)
        return true
    }

    /**
     * [block] under the access mask of the routine whose AI the session runs (AccessScope:
     * the coordinator refuses what goes beyond it, AccessScope.ofRun), as it is; a chat's AI is
     * held to none.
     */
    private suspend fun <T> withinAccess(state: AIState, block: suspend () -> T): T {
        if (state.sessionType != SessionType.ROUTINE_RUN) return block()
        return kotlinx.coroutines.withContext(app.treelune.core.access.AccessScope.ofRun(context, state.sessionId)) { block() }
    }

    /**
     * Check if validation is required and create waiting context if needed.
     *
     * Called when entering WAITING_VALIDATION phase (CHAT only, after actionCommands detected).
     * Uses ValidationResolver to check if validation actually required.
     * If yes: creates WaitingContext and waits for user
     * If no: emits ValidationNotRequired to proceed directly to EXECUTING_ACTIONS
     */
    private suspend fun checkValidationRequired(state: AIState) {
        val sessionId = state.sessionId ?: return

        // Load last AI message to get action commands
        val messages = messageRepository.loadMessages(sessionId)
        val lastAIMessage = messages.lastOrNull { it.sender == MessageSender.AI && it.aiMessage != null } ?: run {
            LogManager.aiSession("checkValidationRequired: No AI message found", "ERROR")
            emit(AIEvent.ValidationNotRequired)
            return
        }

        val aiMessage = lastAIMessage.aiMessage ?: run {
            LogManager.aiSession("checkValidationRequired: No AIMessage found", "ERROR")
            emit(AIEvent.ValidationNotRequired)
            return
        }

        val actionCommands = aiMessage.actionCommands ?: emptyList()

        if (actionCommands.isEmpty()) {
            LogManager.aiSession("checkValidationRequired: No action commands", "DEBUG")
            emit(AIEvent.ValidationNotRequired)
            return
        }

        // Check if validation required via ValidationResolver
        val validationResult = validationResolver.shouldValidate(
            actions = actionCommands,
            sessionId = sessionId,
            aiMessageId = lastAIMessage.id,
            aiRequestedValidation = aiMessage.validationRequest == true
        )

        when (validationResult) {
            is app.treelune.core.ai.validation.ValidationResult.RequiresValidation -> {
                LogManager.aiSession("checkValidationRequired: Validation required", "INFO")

                // Create and set waiting context (no fallback message needed)
                val waitingContext = WaitingContext.Validation(
                    validationContext = validationResult.context
                )

                stateRepository.updateWaitingContext(waitingContext)
                // Stay in WAITING_VALIDATION - wait for user response
            }

            is app.treelune.core.ai.validation.ValidationResult.NoValidation -> {
                LogManager.aiSession("checkValidationRequired: No validation required, proceeding to execution", "DEBUG")
                // Proceed directly to EXECUTING_ACTIONS
                emit(AIEvent.ValidationNotRequired)
            }
        }
    }

    /**
     * Store a data SystemMessage, holding it to the session's data size threshold.
     *
     * The size is that of the data text as the AI would receive it. Within the threshold the
     * message is stored as it is and the caller carries on. Above it:
     * - CHAT: stored out of the prompt as DATA_AWAITING_CONFIRMATION, and the user is asked
     * - ROUTINE_RUN: nobody can be asked, so the data is not stored; the AI gets a DATA_REFUSED
     *   message naming the size, the threshold and the requests, telling it to narrow them
     *
     * @return true when the flow now waits for the user, so the caller must not carry on
     */
    private suspend fun storeDataWithinThreshold(state: AIState, sessionId: String, message: SessionMessage): Boolean {
        // An identity read is not weighed: its size is known, shown on the identity's screen
        val dataChars = (message.systemMessage?.formattedData?.length ?: 0) - (message.systemMessage?.exemptChars ?: 0)
        val sessionType = state.sessionType ?: SessionType.CHAT
        val maxDataChars = AppConfigManager.getAILimits().getLimitsForSessionType(sessionType).maxDataChars

        if (dataChars <= maxDataChars) {
            messageRepository.storeMessage(sessionId, message)
            return false
        }

        LogManager.aiSession("Data of $dataChars characters above the $sessionType threshold of $maxDataChars", "INFO")
        val systemMessage = message.systemMessage ?: return false

        if (sessionType == SessionType.CHAT) {
            messageRepository.storeMessage(sessionId, message.copy(
                systemMessage = systemMessage.copy(type = SystemMessageType.DATA_AWAITING_CONFIRMATION),
                excludeFromPrompt = true
            ))
            emit(AIEvent.DataConfirmationRequested)
            return true
        }

        val s = app.treelune.core.strings.Strings.`for`(context = context)
        messageRepository.storeMessage(sessionId, message.copy(
            systemMessage = systemMessage.copy(
                type = SystemMessageType.DATA_REFUSED,
                summary = s.shared("ai_system_data_too_large_routine_shown").format(dataChars, maxDataChars),
                formattedData = s.shared("ai_system_data_too_large_routine").format(dataChars, maxDataChars)
            )
        ))
        return false
    }

    /**
     * The tools sent always, before the AI is called (docs/AI.md, « 2 levels of context »). Sent, their
     * schemas the AI lacks are stored in the session once, as any schema received. Above their
     * threshold, a CHAT without a choice yet asks for one, the choice holding for the session;
     * a ROUTINE_RUN says once in its history that they were not sent, the AI getting their list
     * (PromptManager.buildLevel2Content).
     *
     * @return true when the call waits for the user's choice, so the caller must not carry on
     */
    private suspend fun holdForAlwaysSend(state: AIState, sessionId: String): Boolean {
        val threshold = AppConfigManager.getAILimits().alwaysSendMaxChars
        val alwaysSent = PromptManager.readAlwaysSent(context, withSchemas = false)
        val choice = if (state.sessionType == SessionType.CHAT) PromptManager.alwaysSendChoice(context, sessionId) else null
        val outcome = PromptManager.alwaysSendOutcome(alwaysSent.chars, threshold, state.sessionType, choice)
        if (outcome == PromptManager.AlwaysSendOutcome.SEND) {
            commandExecutor.schemasForAlwaysSent(alwaysSent.tools.map { it.id }, sessionId)?.let { systemMessage ->
                messageRepository.storeMessage(sessionId, SessionMessage(
                    id = UUID.randomUUID().toString(),
                    timestamp = System.currentTimeMillis(),
                    sender = MessageSender.SYSTEM,
                    richContent = null,
                    textContent = null,
                    aiMessage = null,
                    aiMessageJson = null,
                    systemMessage = systemMessage,
                    executionMetadata = null,
                    excludeFromPrompt = false
                ))
            }
            return false
        }

        val s = app.treelune.core.strings.Strings.`for`(context = context)
        val messages = messageRepository.loadMessages(sessionId)
        fun stored(summary: String, type: SystemMessageType) = SessionMessage(
            id = UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            sender = MessageSender.SYSTEM,
            richContent = null,
            textContent = null,
            aiMessage = null,
            aiMessageJson = null,
            systemMessage = app.treelune.core.ai.data.SystemMessage(
                type = type,
                // The size, read back by the waiting context after the app was closed
                commandResults = listOf(app.treelune.core.ai.data.CommandResult(
                    command = "always_send", status = app.treelune.core.ai.data.CommandStatus.SUCCESS, details = null,
                    data = mapOf("chars" to alwaysSent.chars), error = null
                )),
                summary = summary,
                formattedData = null
            ),
            executionMetadata = null,
            excludeFromPrompt = true
        )

        if (state.sessionType == SessionType.ROUTINE_RUN) {
            // Said once per session: every call of it leaves them out alike
            val said = messages.any { message -> message.systemMessage?.commandResults?.any { it.command == "always_send" } == true }
            if (!said) messageRepository.storeMessage(sessionId, stored(
                s.shared("ai_always_send_routine_refused").format(alwaysSent.chars, threshold), SystemMessageType.DATA_REFUSED
            ))
            return false
        }

        if (outcome != PromptManager.AlwaysSendOutcome.ASK) return false
        LogManager.aiSession("Tools sent always: ${alwaysSent.chars} characters above $threshold, the user asked", "INFO")
        messageRepository.storeMessage(sessionId, stored(
            s.shared("ai_always_send_awaiting").format(alwaysSent.chars, threshold, alwaysSent.listed()),
            SystemMessageType.ALWAYS_SEND_AWAITING_CONFIRMATION
        ))
        emit(AIEvent.DataConfirmationRequested)
        return true
    }

    /**
     * Create the data confirmation waiting context when entering WAITING_DATA_CONFIRMATION.
     *
     * Read from the last message awaiting confirmation, so the same context comes back after
     * the app was closed during the wait.
     */
    private suspend fun createDataConfirmationWaitingContext(state: AIState) {
        val sessionId = state.sessionId ?: return
        val pending = messageRepository.loadMessages(sessionId).lastOrNull {
            it.systemMessage?.type == SystemMessageType.DATA_AWAITING_CONFIRMATION ||
                it.systemMessage?.type == SystemMessageType.ALWAYS_SEND_AWAITING_CONFIRMATION
        } ?: run {
            LogManager.aiSession("createDataConfirmationWaitingContext: No data awaiting confirmation", "ERROR")
            return
        }
        val sessionType = state.sessionType ?: SessionType.CHAT
        if (pending.systemMessage?.type == SystemMessageType.ALWAYS_SEND_AWAITING_CONFIRMATION) {
            // Its size is in its one command result, as holdForAlwaysSend stored it
            val chars = (pending.systemMessage.commandResults.single().data?.get("chars") as Number).toInt()
            stateRepository.updateWaitingContext(WaitingContext.DataConfirmation(
                messageId = pending.id,
                dataChars = chars,
                maxDataChars = AppConfigManager.getAILimits().alwaysSendMaxChars,
                alwaysSend = true
            ))
            return
        }
        stateRepository.updateWaitingContext(WaitingContext.DataConfirmation(
            messageId = pending.id,
            dataChars = pending.systemMessage?.formattedData?.length ?: 0,
            maxDataChars = AppConfigManager.getAILimits().getLimitsForSessionType(sessionType).maxDataChars
        ))
    }

    /**
     * Whether the session's last message is an AI message carrying a communication module: an
     * answer, a message sent in its place or its cancellation would all come after it.
     */
    private suspend fun endsOnOpenModule(sessionId: String): Boolean {
        val last = messageRepository.loadMessages(sessionId).lastOrNull() ?: return false
        return last.sender == MessageSender.AI && last.aiMessage?.communicationModule != null
    }

    /**
     * Create communication waiting context when entering WAITING_COMMUNICATION_RESPONSE phase.
     *
     * Extracts communication module from last AI message and creates WaitingContext.
     */
    private suspend fun createCommunicationWaitingContext(state: AIState) {
        val sessionId = state.sessionId ?: return

        // Load last AI message to get communication module
        val messages = messageRepository.loadMessages(sessionId)
        val lastAIMessage = messages.lastOrNull { it.sender == MessageSender.AI && it.aiMessage != null } ?: run {
            LogManager.aiSession("createCommunicationWaitingContext: No AI message found", "ERROR")
            return
        }

        val aiMessage = lastAIMessage.aiMessage ?: return
        val communicationModule = aiMessage.communicationModule ?: run {
            LogManager.aiSession("createCommunicationWaitingContext: No communication module found", "ERROR")
            return
        }

        // Update waiting context (no fallback message needed)
        val waitingContext = WaitingContext.Communication(
            communicationModule = communicationModule,
            aiMessageId = lastAIMessage.id
        )

        stateRepository.updateWaitingContext(waitingContext)
        LogManager.aiSession("Communication waiting context created for session $sessionId", "DEBUG")
    }

    /**
     * Handle scheduler heartbeat event.
     *
     * Watchdog logic:
     * - If CHAT active: check timeout only if routine waiting
     * - If ROUTINE_RUN active: check global timeout + inactivity timeout
     * - If IDLE: try to activate next session
     */
    private suspend fun handleSchedulerHeartbeat() {
        val currentState = stateRepository.currentState

        when (currentState.sessionType) {
            SessionType.CHAT -> {
                // Check if routine waiting (queue or scheduled)
                val queuedSessions = app.treelune.core.ai.orchestration.AIOrchestrator.queuedSessions.value
                val nextSession = app.treelune.core.ai.scheduling.AISessionScheduler(
                    aiDao = app.treelune.core.database.AppDatabase.getDatabase(context).aiDao(),
                    routineScheduler = app.treelune.core.ai.scheduling.RoutineScheduler(context)
                ).getNextSession(queuedSessions)

                val hasWaitingRoutines = nextSession != null

                if (hasWaitingRoutines) {
                    if (app.treelune.core.ai.scheduling.SessionSlotPolicy.shouldTimeout(
                            currentState,
                            hasWaitingRoutines = true,
                            currentTime = System.currentTimeMillis()
                        )
                    ) {
                        LogManager.aiSession("Heartbeat: CHAT timeout (routine waiting)", "INFO")
                        emit(AIEvent.SessionCompleted(SessionEndReason.TIMEOUT))
                    }
                }
            }

            SessionType.ROUTINE_RUN -> {
                if (app.treelune.core.ai.scheduling.SessionSlotPolicy.shouldTimeout(
                        currentState,
                        hasWaitingRoutines = false,
                        currentTime = System.currentTimeMillis()
                    )
                ) {
                    LogManager.aiSession("Heartbeat: ROUTINE_RUN timeout", "INFO")
                    emit(AIEvent.SessionCompleted(SessionEndReason.TIMEOUT))
                }
            }

            SessionType.SEED -> {
                // SEED sessions are never active, this should not happen
                LogManager.aiSession("Heartbeat: SEED session active (unexpected)", "WARN")
            }

            null -> {
                // IDLE - try to activate next session
                processNextSessionActivation()
            }
        }
    }

    /**
     * Process next session activation when slot is free.
     *
     * Priority: CHAT (queue) > MANUAL (queue) > SCHEDULED (calculated)
     */
    private suspend fun processNextSessionActivation() {
        val queuedSessions = app.treelune.core.ai.orchestration.AIOrchestrator.queuedSessions.value
        val sessionScheduler = app.treelune.core.ai.scheduling.AISessionScheduler(
            aiDao = app.treelune.core.database.AppDatabase.getDatabase(context).aiDao(),
            routineScheduler = app.treelune.core.ai.scheduling.RoutineScheduler(context)
        )

        val nextSession = sessionScheduler.getNextSession(queuedSessions)

        if (nextSession != null) {
            val sessionInfo = if (nextSession.isResume()) {
                "Resume session ${nextSession.sessionId}"
            } else {
                "Create session from routine ${nextSession.routineId}"
            }

            LogManager.aiSession(
                "Heartbeat: Activating next session - $sessionInfo (type=${nextSession.sessionType}, trigger=${nextSession.trigger})",
                "INFO"
            )

            // Remove from queue if needed
            if (nextSession.removeFromQueue && nextSession.sessionId != null) {
                app.treelune.core.ai.orchestration.AIOrchestrator.dequeueSession(nextSession.sessionId)
            }

            // Activate session based on type (Resume or Create)
            if (nextSession.isResume()) {
                // Resume existing session
                emit(AIEvent.SessionActivationRequested(nextSession.sessionId!!, nextSession.sessionType))
            } else {
                // Create new routine session from routine
                // For SCHEDULED: scheduledFor = planned execution time from scheduler
                app.treelune.core.ai.orchestration.AIOrchestrator.executeRoutine(
                    nextSession.routineId!!,
                    scheduledFor = nextSession.scheduledFor!!,
                    trigger = app.treelune.core.ai.data.ExecutionTrigger.SCHEDULED
                )
            }
        }
    }

    /**
     * The model and prices of the call that just answered, as they are now. Prices unknown for
     * the model are stored as unknown; no model in the provider config gives no pricing at all.
     */
    private suspend fun callPricing(providerId: String, response: app.treelune.core.ai.providers.AIResponse): CallPricing? {
        return try {
            val aiDao = app.treelune.core.database.AppDatabase.getDatabase(context).aiDao()
            val stored = aiDao.getProviderConfig(providerId)
            val kind = stored?.let { app.treelune.core.ai.providers.AIProviderKinds(context).of(it.kind) }
            if (stored == null || kind == null) {
                LogManager.aiSession("callPricing: provider $providerId gone or of an unknown kind", "ERROR")
                return null
            }
            val config = JSONObject(stored.configJson)
            val modelId = app.treelune.core.ai.providers.AIProviderSettings.read(kind, config, context).string("model")
            if (modelId == null) {
                LogManager.aiSession("callPricing: no model in the config of provider $providerId", "ERROR")
                return null
            }
            // Prices the kind sets itself, per million tokens
            kind.ownPrices(config, context)?.let { own ->
                return CallPricing(modelId, own.input?.div(1_000_000), own.cacheWrite?.div(1_000_000), own.cachedInput?.div(1_000_000), own.output?.div(1_000_000))
            }
            val inputTokens = response.inputTokens + response.cacheWriteTokens + response.cacheReadTokens
            app.treelune.core.ai.utils.ModelPriceManager.getModelPrice(context, modelId)?.forCall(inputTokens)
                ?: CallPricing(modelId, null, null, null, null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.aiSession("callPricing: failed: ${e.message}", "ERROR", e)
            null
        }
    }

    /**
     * Shutdown processor and cancel all jobs.
     *
     * After shutdown, initialize() can be called again to restart the processor.
     */
    fun shutdown() {
        LogManager.aiSession(
            "AIEventProcessor.shutdown() called, canceling all jobs",
            "INFO"
        )

        networkRetryJob?.cancel()
        sessionClosureJob?.cancel()
        stateCollectorJob?.cancel()
        processingScope.cancel()

        // Allow reinitialization after shutdown
        initialized = false
    }
}
