package app.treelune.core.ai.orchestration

import android.content.Context
import app.treelune.core.ai.data.*
import app.treelune.core.ai.database.AIDao
import app.treelune.core.ai.database.AISessionEntity
import app.treelune.core.ai.domain.AIEvent
import app.treelune.core.ai.domain.AIState
import app.treelune.core.ai.processing.AIEventProcessor
import app.treelune.core.ai.prompts.CommandExecutor
import app.treelune.core.ai.prompts.PromptManager
import app.treelune.core.ai.providers.AIClient
import app.treelune.core.ai.scheduling.AISessionScheduler
import app.treelune.core.ai.scheduling.SessionSlotPolicy
import app.treelune.core.ai.scheduling.RoutineScheduler
import app.treelune.core.ai.state.AIMessageRepository
import app.treelune.core.ai.state.AIStateRepository
import app.treelune.core.ai.validation.ValidationResolver
import app.treelune.core.coordinator.Coordinator
import app.treelune.core.database.AppDatabase
import app.treelune.core.utils.LogManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * AI Orchestrator singleton - Public API for AI system.
 *
 * Architecture V2: Event-Driven State Machine
 * - Thin facade delegating to specialized components
 * - All logic in domain/state/processing layers
 * - Observable state via StateFlow
 *
 * Components:
 * - AIStateRepository: State management + DB sync
 * - AIMessageRepository: Message persistence
 * - AIEventProcessor: Event loop + side effects
 * - AISessionScheduler: Session scheduling + interruption
 * - ValidationResolver: Validation hierarchy logic
 * - PromptManager: Prompt generation
 * - AIClient: Provider communication
 * - CommandExecutor: Command execution
 */
object AIOrchestrator {

    private lateinit var context: Context
    private lateinit var coordinator: Coordinator
    private lateinit var aiDao: AIDao

    // Coroutine scope for async operations
    private val orchestratorScope = CoroutineScope(Dispatchers.Default)

    // Core components
    private lateinit var stateRepository: AIStateRepository
    private lateinit var messageRepository: AIMessageRepository
    private lateinit var eventProcessor: AIEventProcessor
    private lateinit var sessionScheduler: AISessionScheduler
    private lateinit var validationResolver: ValidationResolver
    // Note: promptManager is a singleton object, not a class instance
    private lateinit var aiClient: AIClient
    private lateinit var commandExecutor: CommandExecutor
    private lateinit var routineScheduler: RoutineScheduler

    // Session queue (managed by scheduler)
    private val _queuedSessions = kotlinx.coroutines.flow.MutableStateFlow<List<app.treelune.core.ai.scheduling.QueuedSession>>(emptyList())

    // Draft message cache (in-memory only, cleared on app restart)
    // Maps sessionId -> List<MessageSegment> for composer state preservation between screen close/reopen
    private val draftMessage = mutableMapOf<String, List<MessageSegment>>()

    // Initialization flag to prevent multiple initializations
    @Volatile private var initialized = false
    // The screen and the scheduler's tick may both initialize at once: one does it, the other waits
    private val initializing = Mutex()

    // ========================================================================================
    // Public Observable State
    // ========================================================================================

    /**
     * The AI state, held here and written by AIStateRepository once initialized. It exists before
     * initialize(): a screen composed first (an activity restored in a new process) reads it idle,
     * and sees the session the database holds as soon as initialize() has read it.
     */
    private val state = MutableStateFlow(AIState.idle())

    /**
     * Current AI state (observable)
     */
    val currentState: StateFlow<AIState> = state.asStateFlow()

    /**
     * Queued sessions waiting for activation (observable)
     */
    val queuedSessions: StateFlow<List<app.treelune.core.ai.scheduling.QueuedSession>>
        get() = _queuedSessions

    /**
     * Observe messages for active session.
     *
     * Returns a Flow that emits messages for the current active session.
     * UI components should collect this Flow to display messages.
     *
     * Automatically loads messages from DB if cache is empty (first observation).
     *
     * @param sessionId Session ID to observe
     * @return Flow of message list
     */
    fun observeMessages(sessionId: String): kotlinx.coroutines.flow.Flow<List<SessionMessage>> {
        // Trigger background load of messages if not already loaded
        // This populates the cache for initial display
        orchestratorScope.launch {
            messageRepository.loadMessages(sessionId)
        }

        return messageRepository.observeMessages(sessionId)
    }

    /**
     * Save draft message for a session.
     * Draft is kept in memory only and cleared on app restart.
     *
     * @param sessionId Session ID
     * @param segments Message segments to save as draft
     */
    fun saveDraftMessage(sessionId: String, segments: List<MessageSegment>) {
        draftMessage[sessionId] = segments
        LogManager.aiSession("Draft saved for session $sessionId: ${segments.size} segments", "DEBUG")
    }

    /**
     * Get draft message for a session.
     *
     * @param sessionId Session ID
     * @return Draft segments, or empty list if no draft exists
     */
    fun getDraftMessage(sessionId: String): List<MessageSegment> {
        return draftMessage[sessionId] ?: emptyList()
    }

    /**
     * Clear draft message for a session.
     * Called when message is sent successfully.
     *
     * @param sessionId Session ID
     */
    fun clearDraftMessage(sessionId: String) {
        draftMessage.remove(sessionId)
        LogManager.aiSession("Draft cleared for session $sessionId", "DEBUG")
    }

    /**
     * Add session to queue (internal - called by event processor).
     */
    internal fun enqueueSession(sessionId: String, sessionType: SessionType, trigger: ExecutionTrigger, priority: Int) {
        val queuedSession = app.treelune.core.ai.scheduling.QueuedSession(
            sessionId = sessionId,
            sessionType = sessionType,
            trigger = trigger,
            queuedAt = System.currentTimeMillis()
        )

        // Add to queue and sort by priority (lower priority = higher precedence)
        val currentQueue = _queuedSessions.value.toMutableList()
        currentQueue.add(queuedSession)
        currentQueue.sortBy {
            when (it.sessionType) {
                SessionType.CHAT -> 1
                SessionType.ROUTINE_RUN -> if (it.trigger == ExecutionTrigger.MANUAL) 2 else 3
                else -> 999
            }
        }

        _queuedSessions.value = currentQueue

        LogManager.aiSession("Session enqueued: $sessionId (priority $priority), queue size: ${currentQueue.size}", "INFO")
    }

    /**
     * Remove session from queue (internal - called by event processor).
     */
    internal fun dequeueSession(sessionId: String) {
        _queuedSessions.value = _queuedSessions.value.filter { it.sessionId != sessionId }
        LogManager.aiSession("Session dequeued: $sessionId, remaining: ${_queuedSessions.value.size}", "INFO")
    }

    /**
     * Cancel queued session (public API - called by UI).
     */
    suspend fun cancelQueuedSession(sessionId: String) {
        LogManager.aiSession("Canceling queued session: $sessionId", "INFO")

        // Remove from queue
        dequeueSession(sessionId)

        // Delete session from DB
        val session = aiDao.getSession(sessionId)
        if (session != null) {
            aiDao.deleteSession(session)
        }
    }

    // ========================================================================================
    // Initialization
    // ========================================================================================

    /**
     * Initialize orchestrator with context.
     * Must be called at app startup before any usage.
     *
     * Protected against multiple calls: if already initialized, this is a no-op. Called by
     * MainActivity.onCreate() (again at each recreation) and by every scheduler tick, which may
     * run in a process no screen started.
     */
    suspend fun initialize(context: Context) = initializing.withLock {
        if (initialized) return@withLock

        LogManager.aiSession("AIOrchestrator V2 initializing...", "INFO")

        this.context = context.applicationContext
        this.coordinator = Coordinator(this.context)

        val appDatabase = AppDatabase.getDatabase(this.context)
        this.aiDao = appDatabase.aiDao()

        // Initialize components
        stateRepository = AIStateRepository(this.context, aiDao, state)
        messageRepository = AIMessageRepository(aiDao)
        validationResolver = ValidationResolver(this.context)
        // promptManager is a singleton object, no initialization needed
        aiClient = AIClient(this.context)
        commandExecutor = CommandExecutor(this.context)
        routineScheduler = RoutineScheduler(this.context)

        sessionScheduler = AISessionScheduler(aiDao, routineScheduler)

        eventProcessor = AIEventProcessor(
            context = this.context,
            stateRepository = stateRepository,
            messageRepository = messageRepository,
            coordinator = coordinator,
            aiClient = aiClient,
            promptManager = PromptManager, // Singleton object
            validationResolver = validationResolver,
            commandExecutor = commandExecutor
        )

        // Restore state from DB
        stateRepository.initializeFromDb()

        // Start event processor
        eventProcessor.initialize()

        // A routine running keeps the app awake until it is done
        RoutineRun.follow(this.context, stateRepository.state, aiDao, orchestratorScope)

        initialized = true
        LogManager.aiSession("AIOrchestrator V2 initialized", "INFO")
    }

    // ========================================================================================
    // User Message API
    // ========================================================================================

    /**
     * Send user message to active session.
     *
     * Flow:
     * 1. Validate message is not empty (has text or enrichments)
     * 2. Store USER message in repository
     * 3. Emit UserMessageSent event
     * 4. Event processor handles enrichments → AI call
     *
     * @param richMessage User message with enrichments
     */
    suspend fun sendMessage(richMessage: RichMessage) {
        LogManager.aiSession("sendMessage called", "INFO")

        val sessionId = stateRepository.state.value.sessionId
        if (sessionId == null) {
            LogManager.aiSession("sendMessage: No active session", "ERROR")
            return
        }

        // A message sent while a communication module waits replaces its answer: the AI is told
        // so before it reads the message
        val now = System.currentTimeMillis()
        if (stateRepository.state.value.phase == app.treelune.core.ai.domain.Phase.WAITING_COMMUNICATION_RESPONSE) {
            val s = app.treelune.core.strings.Strings.`for`(context = context)
            messageRepository.storeMessage(sessionId, SessionMessage(
                id = java.util.UUID.randomUUID().toString(),
                timestamp = now,
                sender = MessageSender.SYSTEM,
                richContent = null,
                textContent = s.shared("ai_module_replaced_by_message"),
                aiMessage = null,
                aiMessageJson = null,
                systemMessage = null,
                executionMetadata = null,
                excludeFromPrompt = false
            ))
        }

        if (richMessage.isEmpty) {
            // Empty message: don't store in history, but still call AI (like implicit "continue")
            LogManager.aiSession("sendMessage: Empty message, skipping storage but continuing sequence", "INFO")
            // Emit UserMessageSent event to trigger AI call without storing empty message
            eventProcessor.emit(AIEvent.UserMessageSent)
            return
        }

        // Store USER message (non-empty)
        val userMessage = SessionMessage(
            id = java.util.UUID.randomUUID().toString(),
            timestamp = now + 1,
            sender = MessageSender.USER,
            richContent = richMessage,
            textContent = null,
            aiMessage = null,
            aiMessageJson = null,
            systemMessage = null,
            executionMetadata = null,
            excludeFromPrompt = false
        )

        messageRepository.storeMessage(sessionId, userMessage)
        SentMessages.sent(richMessage)

        // Emit UserMessageSent event
        // Event processor will transition to EXECUTING_ENRICHMENTS
        eventProcessor.emit(AIEvent.UserMessageSent)
    }

    // ========================================================================================
    // Session Control API
    // ========================================================================================

    /**
     * Create a new CHAT session (always creates, never reuses).
     *
     * @return The created session ID
     */
    /** A new CHAT session, speaking as identity [identityId] (null for the app's own AI) until its first message fixes it. */
    private suspend fun createNewChatSession(identityId: String? = null, providerId: String? = null): String {
        val newSessionId = java.util.UUID.randomUUID().toString()
        val now = System.currentTimeMillis()

        val session = AISessionEntity(
            id = newSessionId,
            name = "Chat ${app.treelune.core.utils.DateUtils.formatTimeForDisplay(now)}",
            type = SessionType.CHAT,
            phase = "IDLE",
            totalRoundtrips = 0,
            lastEventTime = now,
            lastUserInteractionTime = now,
            routineId = null,
            scheduledExecutionTime = null,
            // The one asked for (a routine's), or none yet: its first call takes the default and keeps it (ProviderVerifier)
            providerId = providerId,
            providerSessionId = java.util.UUID.randomUUID().toString(),
            createdAt = now,
            lastActivity = now,
            isActive = false, // Will be activated by SessionActivationRequested
            endReason = null,
            identityId = identityId
        )

        aiDao.insertSession(session)
        LogManager.aiSession("Created new CHAT session: $newSessionId", "INFO")

        return newSessionId
    }

    /**
     * Request chat session activation.
     * Reuses existing CHAT session if active, otherwise creates new one.
     *
     * Flow:
     * 1. Check if there's already an active CHAT session (reuse if yes)
     * 2. If not, create new CHAT session
     * 3. Request activation via scheduler (handles queue/eviction logic)
     * 4. Handle activation result (immediate, enqueue, or evict)
     */
    suspend fun requestChatSession() {
        LogManager.aiSession("requestChatSession called", "INFO")

        // Check if there's already an active CHAT session
        val currentState = stateRepository.state.value
        val currentSessionId = currentState.sessionId

        val sessionId = if (currentSessionId != null && currentState.sessionType == SessionType.CHAT) {
            // Reuse existing CHAT session
            LogManager.aiSession("Reusing existing CHAT session: $currentSessionId", "DEBUG")
            currentSessionId
        } else {
            // Create new CHAT session
            createNewChatSession()
        }

        // Request activation via scheduler
        val activationResult = SessionSlotPolicy.requestSession(
            sessionId = sessionId,
            sessionType = SessionType.CHAT,
            trigger = ExecutionTrigger.MANUAL,
            currentState = currentState,
            currentTime = System.currentTimeMillis()
        )

        // Handle result
        when (activationResult) {
            is app.treelune.core.ai.scheduling.ActivationResult.ActivateImmediate -> {
                eventProcessor.emit(AIEvent.SessionActivationRequested(sessionId, SessionType.CHAT))
            }
            is app.treelune.core.ai.scheduling.ActivationResult.EvictAndActivate -> {
                // Evict current session
                eventProcessor.emit(AIEvent.SessionCompleted(activationResult.evictionReason))
                // Then activate new session
                eventProcessor.emit(AIEvent.SessionActivationRequested(sessionId, SessionType.CHAT))
            }
            is app.treelune.core.ai.scheduling.ActivationResult.Enqueue -> {
                enqueueSession(sessionId, SessionType.CHAT, ExecutionTrigger.MANUAL, activationResult.priority)
            }
            is app.treelune.core.ai.scheduling.ActivationResult.Skip -> {
                LogManager.aiSession("Session activation skipped: ${activationResult.reason}", "INFO")
            }
        }
    }

    /**
     * Stop active session with CANCELLED reason.
     */
    suspend fun stopActiveSession() {
        eventProcessor.emit(AIEvent.SessionCompleted(SessionEndReason.CANCELLED))
    }

    /**
     * Interrupt current AI round (CHAT only).
     *
     * Cancels the current AI call/processing but keeps session active.
     * If AI response arrives, it will be ignored.
     * Session remains active and waits for next user message.
     *
     * Session continues automatically when user sends next message.
     */
    suspend fun interruptActiveRound() {
        LogManager.aiSession("interruptActiveRound called", "INFO")
        eventProcessor.emit(AIEvent.AIRoundInterrupted)
    }

    /**
     * Start a new CHAT session, evicting any currently active session.
     *
     * Behavior:
     * - ROUTINE_RUN active: Suspended (can resume later)
     * - CHAT active: Cancelled (permanently replaced)
     * - IDLE: Creates new chat directly
     *
     * Flow:
     * 1. Create NEW CHAT session (always new, never reuses)
     * 2. Close current session with appropriate reason (frees the slot)
     * 3. Request activation of new CHAT session
     *
     * Used when:
     * - User clicks "Interrupt" in ChatOptionsDialog
     * - A content opens a chat prefilled: a routine's starting message, a questionnaire's
     *   message to the AI with its pointer
     *
     * @param prefill What the composer of the new chat holds, sent by the user when they choose:
     *   its draft, text and pointers alike
     *
     * Note: ROUTINE_RUN sessions will be resumed automatically by the scheduler
     * when the slot becomes free again (after CHAT ends or becomes inactive).
     */
    suspend fun startNewChatSession(prefill: List<MessageSegment> = emptyList(), identityId: String? = null, providerId: String? = null) {
        LogManager.aiSession("startNewChatSession called (prefill=${prefill.size} segments)", "INFO")

        val currentState = stateRepository.state.value

        // Step 1: Create NEW CHAT session (always creates, never reuses), its composer prefilled
        val sessionId = createNewChatSession(identityId, providerId)
        if (prefill.isNotEmpty()) saveDraftMessage(sessionId, prefill)

        // Step 2: Request activation via scheduler (will enqueue if slot occupied)
        val activationResult = SessionSlotPolicy.requestSession(
            sessionId = sessionId,
            sessionType = SessionType.CHAT,
            trigger = ExecutionTrigger.MANUAL,
            currentState = currentState,
            currentTime = System.currentTimeMillis()
        )

        // Step 3: Handle activation result
        when (activationResult) {
            is app.treelune.core.ai.scheduling.ActivationResult.ActivateImmediate -> {
                // Slot free - activate immediately
                eventProcessor.emit(AIEvent.SessionActivationRequested(sessionId, SessionType.CHAT))
                LogManager.aiSession("startNewChatSession: No active session, new CHAT activated directly", "INFO")
            }
            is app.treelune.core.ai.scheduling.ActivationResult.EvictAndActivate -> {
                // Enqueue new session first (will be auto-activated when slot free)
                enqueueSession(sessionId, SessionType.CHAT, ExecutionTrigger.MANUAL, priority = 1)
                // Then evict current session - processNextSessionActivation() will activate queued session
                eventProcessor.emit(AIEvent.SessionCompleted(activationResult.evictionReason))
                LogManager.aiSession("startNewChatSession: Current session evicted, new CHAT enqueued (will auto-activate)", "INFO")
            }
            is app.treelune.core.ai.scheduling.ActivationResult.Enqueue -> {
                // ROUTINE_RUN active - enqueue and auto-suspend: a chat asked for now takes the slot
                enqueueSession(sessionId, SessionType.CHAT, ExecutionTrigger.MANUAL, activationResult.priority)

                // Auto-suspend ROUTINE_RUN (specific behavior for routine button chat)
                if (currentState.sessionType == SessionType.ROUTINE_RUN) {
                    eventProcessor.emit(AIEvent.SessionCompleted(SessionEndReason.SUSPENDED))
                    LogManager.aiSession("startNewChatSession: ROUTINE_RUN auto-suspended, new CHAT enqueued", "INFO")
                }
            }
            is app.treelune.core.ai.scheduling.ActivationResult.Skip -> {
                LogManager.aiSession("startNewChatSession: Session activation skipped: ${activationResult.reason}", "WARN")
            }
        }
    }

    /**
     * Resume an existing CHAT session (for history feature).
     *
     * Behavior:
     * - Validates session exists and is CHAT type
     * - Same eviction logic as startNewChatSession (suspend ROUTINE_RUN, cancel CHAT)
     * - Reactivates the session by clearing endReason and requesting activation
     *
     * Flow:
     * 1. Load and validate session from DB
     * 2. Request activation via scheduler
     * 3. Handle activation result (enqueue if slot occupied, activate if free)
     *
     * @param sessionId ID of the CHAT session to resume
     */
    suspend fun resumeChatSession(sessionId: String) {
        LogManager.aiSession("resumeChatSession called (sessionId=$sessionId)", "INFO")

        // Step 1: Load and validate session
        val result = coordinator.processUserAction("ai_sessions.get_session", mapOf("session_id" to sessionId))
        if (result.status != app.treelune.core.commands.CommandStatus.SUCCESS) {
            LogManager.aiSession("resumeChatSession: Session not found: $sessionId", "ERROR")
            return
        }

        @Suppress("UNCHECKED_CAST")
        val sessionData = result.data?.get("session") as? Map<String, Any>
        if (sessionData == null) {
            LogManager.aiSession("resumeChatSession: Invalid session data for $sessionId", "ERROR")
            return
        }

        val sessionType = sessionData["type"] as? String
        if (sessionType != SessionType.CHAT.name) {
            LogManager.aiSession("resumeChatSession: Session $sessionId is not CHAT (type=$sessionType)", "ERROR")
            return
        }

        val currentState = stateRepository.state.value

        // Step 2: Request activation via scheduler (same as startNewChatSession)
        val activationResult = SessionSlotPolicy.requestSession(
            sessionId = sessionId,
            sessionType = SessionType.CHAT,
            trigger = ExecutionTrigger.MANUAL,
            currentState = currentState,
            currentTime = System.currentTimeMillis()
        )

        // Step 3: Handle activation result (identical to startNewChatSession)
        when (activationResult) {
            is app.treelune.core.ai.scheduling.ActivationResult.ActivateImmediate -> {
                // Slot free - activate immediately
                eventProcessor.emit(AIEvent.SessionActivationRequested(sessionId, SessionType.CHAT))
                LogManager.aiSession("resumeChatSession: No active session, CHAT resumed directly", "INFO")
            }
            is app.treelune.core.ai.scheduling.ActivationResult.EvictAndActivate -> {
                // Enqueue resumed session first (will be auto-activated when slot free)
                enqueueSession(sessionId, SessionType.CHAT, ExecutionTrigger.MANUAL, priority = 1)
                // Then evict current session - processNextSessionActivation() will activate queued session
                eventProcessor.emit(AIEvent.SessionCompleted(activationResult.evictionReason))
                LogManager.aiSession("resumeChatSession: Current session evicted, CHAT enqueued for resume", "INFO")
            }
            is app.treelune.core.ai.scheduling.ActivationResult.Enqueue -> {
                // ROUTINE_RUN active - enqueue and auto-suspend
                enqueueSession(sessionId, SessionType.CHAT, ExecutionTrigger.MANUAL, activationResult.priority)

                // Auto-suspend ROUTINE_RUN (same behavior as startNewChatSession)
                if (currentState.sessionType == SessionType.ROUTINE_RUN) {
                    eventProcessor.emit(AIEvent.SessionCompleted(SessionEndReason.SUSPENDED))
                    LogManager.aiSession("resumeChatSession: ROUTINE_RUN auto-suspended, CHAT enqueued for resume", "INFO")
                }
            }
            is app.treelune.core.ai.scheduling.ActivationResult.Skip -> {
                LogManager.aiSession("resumeChatSession: Session activation skipped: ${activationResult.reason}", "WARN")
            }
        }
    }

    /**
     * Load messages from a SEED session for pre-filling chat composer.
     *
     * @param seedId ID of the SEED session
     * @return List of SessionMessage from the SEED session (typically one USER message with enrichments)
     */
    suspend fun loadSeedMessages(seedId: String): List<app.treelune.core.ai.data.SessionMessage> {
        LogManager.aiSession("loadSeedMessages called for seedId=$seedId", "INFO")

        return try {
            val messages = messageRepository.loadMessages(seedId)
            LogManager.aiSession("Loaded ${messages.size} messages from SEED session $seedId", "INFO")
            messages
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.aiSession("Failed to load SEED messages: ${e.message}", "ERROR", e)
            emptyList()
        }
    }

    // ========================================================================================
    // User Interaction API
    // ========================================================================================

    /**
     * Resume execution after user validation.
     */
    fun resumeWithValidation(approved: Boolean) {
        LogManager.aiSession("resumeWithValidation: $approved", "INFO")

        // Emit validation event asynchronously
        orchestratorScope.launch {
            eventProcessor.emit(AIEvent.ValidationReceived(approved))
        }
    }

    /**
     * Resume execution after the user sent or refused data above the size threshold.
     */
    fun resumeWithDataConfirmation(approved: Boolean) {
        LogManager.aiSession("resumeWithDataConfirmation: $approved", "INFO")

        orchestratorScope.launch {
            eventProcessor.emit(AIEvent.DataConfirmationReceived(approved))
        }
    }

    /**
     * Resume execution after communication module response, with the note the user added.
     */
    fun resumeWithResponse(response: String, note: String? = null) {
        LogManager.aiSession("resumeWithResponse: $response", "INFO")

        // Emit response event asynchronously
        orchestratorScope.launch {
            eventProcessor.emit(AIEvent.CommunicationResponseReceived(response, note))
        }
    }

    /**
     * Cancel communication module (CHAT only).
     *
     * Creates COMMUNICATION_CANCELLED system message and transitions to IDLE.
     */
    fun cancelCommunication() {
        LogManager.aiSession("cancel_communication", "INFO")

        // Emit cancellation event asynchronously
        orchestratorScope.launch {
            eventProcessor.emit(AIEvent.CommunicationCancelled)
        }
    }

    // ========================================================================================
    // Routine API
    // ========================================================================================

    /**
     * Execute routine.
     *
     * Flow:
     * 1. Load routine configuration
     * 2. Load SEED session messages
     * 3. Create new ROUTINE_RUN session
     * 4. Copy USER messages from SEED
     * 5. Emit SessionActivationRequested event
     *
     * @param routineId Routine to execute
     * @param scheduledFor Scheduled execution timestamp (MANUAL: click time, SCHEDULED: planned time)
     * @param trigger What started it, kept with the run for its history to say
     */
    /** Whether a routine's starting message ([seedSessionId]'s) says nothing (RichMessage.isEmpty). */
    suspend fun isSeedEmpty(seedSessionId: String): Boolean =
        isSeedEmpty(aiDao.getMessagesForSession(seedSessionId).filter { it.sender == app.treelune.core.ai.data.MessageSender.USER })

    private fun isSeedEmpty(userMessages: List<app.treelune.core.ai.database.SessionMessageEntity>): Boolean =
        userMessages.all { message -> message.richContentJson?.let { app.treelune.core.ai.data.RichMessage.fromJson(it) }?.isEmpty != false }

    /**
     * A run of routine [routineId] created from its seed's message and asked for. [chainId], the
     * chain it continues (Chains); null, it starts its own. [attached], what a trigger gives it
     * (the entry written, EntryTriggers) or a Task's step or the AI passes it (routines.execute_manual),
     * joins the end of its message.
     */
    suspend fun executeRoutine(routineId: String, scheduledFor: Long, trigger: ExecutionTrigger, chainId: String? = null,
                                  attached: List<app.treelune.core.ai.data.MessageSegment> = emptyList()) {
        LogManager.aiSession("executeRoutine called: $routineId", "INFO")

        try {
            // Load routine
            val routine = aiDao.getRoutineById(routineId)
            if (routine == null) {
                LogManager.aiSession("Routine not found: $routineId", "ERROR")
                return
            }

            // Its schedule and its triggers invite to its conversation instead of running it; a
            // manual run (by hand, the AI, a Task) runs it unless it is a conversation only, which
            // is refused before (RoutineService.executeManual)
            if (app.treelune.core.ai.data.RoutineSettings.invites(routine.usage) && trigger != ExecutionTrigger.MANUAL) {
                app.treelune.core.ai.scheduling.RoutineInvitations.invite(context, routine,
                    occurrence = scheduledFor.takeIf { trigger == ExecutionTrigger.SCHEDULED })
                return
            }

            val seedSessionId = routine.seedSessionId
            // Its own, else the settings' first choice. None is refused when it is switched on and
            // when it is started: none here is a provider deleted since
            val providerId = routine.providerId ?: aiDao.getDefaultProviderConfig()?.id ?: run {
                LogManager.aiSession("Routine $routineId not run: it has no provider", "ERROR")
                return
            }
            val fallbackId = app.treelune.core.ai.providers.ProviderFallback.of(providerId, routine.fallbackProviderId, aiDao.getFallbackProviderConfig()?.id)

            // Load SEED session messages
            val seedMessages = aiDao.getMessagesForSession(seedSessionId)
            val userMessages = seedMessages.filter { it.sender == app.treelune.core.ai.data.MessageSender.USER }

            if (userMessages.isEmpty()) {
                LogManager.aiSession("No USER messages in SEED session: $seedSessionId", "ERROR")
                return
            }
            // An empty message would leave the AI to make up what to do: not run
            if (isSeedEmpty(userMessages)) {
                LogManager.aiSession("Routine $routineId not run: its message is empty", "WARN")
                return
            }

            // Create new ROUTINE_RUN session
            val newSessionId = java.util.UUID.randomUUID().toString()
            val now = System.currentTimeMillis()

            val session = AISessionEntity(
                id = newSessionId,
                name = "Execution ${routine.name}",
                type = SessionType.ROUTINE_RUN,
                phase = "IDLE",
                totalRoundtrips = 0,
                lastEventTime = now,
                lastUserInteractionTime = now,
                routineId = routineId,
                scheduledExecutionTime = scheduledFor, // Scheduled timestamp (MANUAL: click time, SCHEDULED: planned time)
                providerId = providerId,
                fallbackProviderId = fallbackId,
                providerSessionId = java.util.UUID.randomUUID().toString(),
                createdAt = now,
                lastActivity = now,
                isActive = false, // Will be activated by SessionActivationRequested
                endReason = null,
                // Its routine's identity as it is at the run: one changed later speaks at the next
                identityId = routine.identityId,
                triggeredBy = trigger.name,
                chainId = chainId
            )

            aiDao.insertSession(session)
            LogManager.aiSession("Created ROUTINE_RUN session: $newSessionId", "INFO")

            // Copy USER messages from SEED to new session, what is given joined to the last
            val joined = attached
            userMessages.forEachIndexed { index, userMsg ->
                val content = if (joined.isNotEmpty() && index == userMessages.lastIndex) userMsg.richContentJson?.let { json ->
                    app.treelune.core.ai.data.RichMessage.fromJson(json)?.let { message ->
                        app.treelune.core.ai.data.RichMessage(message.segments + joined).toJson()
                    }
                } ?: userMsg.richContentJson else userMsg.richContentJson
                aiDao.insertMessage(userMsg.copy(
                    id = java.util.UUID.randomUUID().toString(),
                    sessionId = newSessionId,
                    timestamp = now,
                    richContentJson = content
                ))
            }

            LogManager.aiSession("Copied ${userMessages.size} USER messages from SEED", "DEBUG")

            // Request activation via scheduler (handles inactivity check + queue logic)
            val currentState = stateRepository.state.value
            val activationResult = SessionSlotPolicy.requestSession(
                sessionId = newSessionId,
                sessionType = SessionType.ROUTINE_RUN,
                trigger = ExecutionTrigger.MANUAL,
                currentState = currentState,
                currentTime = System.currentTimeMillis()
            )

            // Handle result
            when (activationResult) {
                is app.treelune.core.ai.scheduling.ActivationResult.ActivateImmediate -> {
                    eventProcessor.emit(AIEvent.SessionActivationRequested(newSessionId, SessionType.ROUTINE_RUN))
                }
                is app.treelune.core.ai.scheduling.ActivationResult.EvictAndActivate -> {
                    // Evict current session
                    eventProcessor.emit(AIEvent.SessionCompleted(activationResult.evictionReason))
                    // Then activate new session
                    eventProcessor.emit(AIEvent.SessionActivationRequested(newSessionId, SessionType.ROUTINE_RUN))
                }
                is app.treelune.core.ai.scheduling.ActivationResult.Enqueue -> {
                    enqueueSession(newSessionId, SessionType.ROUTINE_RUN, ExecutionTrigger.MANUAL, activationResult.priority)
                }
                is app.treelune.core.ai.scheduling.ActivationResult.Skip -> {
                    LogManager.aiSession("Routine activation skipped: ${activationResult.reason}", "INFO")
                }
            }

        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            LogManager.aiSession("executeRoutine failed: ${e.message}", "ERROR", e)
        }
    }

    /**
     * Scheduler heartbeat
     * Called by: internal coroutine (1 min, app-open) + SchedulerAlarm (10 min, app-closed)
     */
    suspend fun tick() {
        eventProcessor.emit(AIEvent.SchedulerHeartbeat)
    }

    // ========================================================================================
    // Shutdown
    // ========================================================================================

    /**
     * Shutdown orchestrator and cleanup resources.
     *
     * After shutdown, initialize() can be called again to restart the orchestrator.
     */
    fun shutdown() {
        LogManager.aiSession("AIOrchestrator V2 shutdown", "INFO")
        eventProcessor.shutdown()
        initialized = false
    }
}
