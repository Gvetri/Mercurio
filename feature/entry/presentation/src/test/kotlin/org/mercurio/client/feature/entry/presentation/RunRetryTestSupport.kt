package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.RemoveGatewayConnection
import org.mercurio.client.feature.entry.application.VerifyGatewayConnection
import org.mercurio.client.feature.entry.data.DefaultGatewayConnectionRepository
import org.mercurio.client.feature.entry.data.DefaultRunSubmissionUncertaintyStore
import org.mercurio.client.feature.entry.data.InMemoryGatewayConnectionDataSource
import org.mercurio.client.feature.entry.data.InMemoryRunRecoveryRegistry
import org.mercurio.client.feature.entry.data.RunSubmissionUncertaintyStorage
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.ModelSelectionStore
import org.mercurio.client.feature.entry.domain.NoOpModelSelectionStore
import org.mercurio.client.feature.entry.domain.PendingRunSubmissionKey
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunCreateRequest
import org.mercurio.client.feature.entry.domain.RunEvent
import org.mercurio.client.feature.entry.domain.RunEventObservation
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.RunRecoveryRegistry
import org.mercurio.client.feature.entry.domain.RunSubmissionUncertaintySnapshot
import org.mercurio.client.feature.entry.domain.RunSubmissionUncertaintyStore
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionGatewayPort
import org.mercurio.client.feature.entry.domain.SessionHistory
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.SessionListRequest
import org.mercurio.client.feature.entry.domain.SessionPage
import org.mercurio.client.feature.entry.domain.SessionPinResult
import java.util.ArrayDeque

internal class RetryHolderSettings(
    val dispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
    val onRunSubmissionSettled: (suspend () -> Unit)? = null,
    val recoveryRegistry: RunRecoveryRegistry? = null,
    val uncertaintyStore: RunSubmissionUncertaintyStore = NoOpRunSubmissionUncertaintyStore,
    val persistRunRecoveryEntry: (suspend (ConnectionId, RunRecoveryEntry) -> Unit)? = null,
    val removeRunRecoveryEntry: (suspend (ConnectionId, RunRecoveryEntry) -> Unit)? = null,
)

internal fun retryHolder(
    gateway: RetryFakeGateway,
    settings: RetryHolderSettings = RetryHolderSettings(),
    modelSelectionStore: ModelSelectionStore = NoOpModelSelectionStore,
    features: Map<String, Boolean> = emptyMap(),
): EntryStateHolder =
    EntryStateHolder(
        initialState = EntryState(isGatewayConnectionConfigured = false),
        verifyGatewayConnection =
            VerifyGatewayConnection(
                DefaultGatewayConnectionRepository(InMemoryGatewayConnectionDataSource()),
            ) { _, _ ->
                GatewayCapabilities(PublicBetaGatewayCapabilityManifest.current.requiredEndpoints, features)
            },
        scope = CoroutineScope(SupervisorJob() + settings.dispatcher),
        sessionGatewayFactory = { _, _ -> gateway },
        runGatewayFactory = { _, _ -> gateway },
        dependencies =
            EntryStateHolderDependencies(
                runRecoveryRegistry = settings.recoveryRegistry,
                removeGatewayConnectionUseCase =
                    RemoveGatewayConnection(
                        DefaultGatewayConnectionRepository(InMemoryGatewayConnectionDataSource()),
                    ),
                runSubmissionUncertaintyStore = settings.uncertaintyStore,
                persistRunRecoveryEntry = settings.persistRunRecoveryEntry,
                removeRunRecoveryEntry = settings.removeRunRecoveryEntry,
                onRunSubmissionSettled = settings.onRunSubmissionSettled,
                modelSelectionStore = modelSelectionStore,
            ),
    )

internal fun persistentRetryHolder(
    gateway: RetryFakeGateway,
    registry: InMemoryRunRecoveryRegistry,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
): EntryStateHolder =
    retryHolder(
        gateway,
        RetryHolderSettings(
            dispatcher = dispatcher,
            recoveryRegistry = registry,
            uncertaintyStore = DefaultRunSubmissionUncertaintyStore(RetryUncertaintyStorage()),
            persistRunRecoveryEntry = { _, entry -> registry.save(entry) },
            removeRunRecoveryEntry = { _, entry -> registry.remove(entry) },
        ),
    )

internal suspend fun connectRetryGateway(
    holder: EntryStateHolder,
    gateway: RetryFakeGateway,
) {
    holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
    holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example/profile"))
    holder.onEvent(EntryUiEvent.BearerCredentialChanged("memory-only-token"))
    holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)
    awaitRetryState(holder) {
        it.sessionList?.sessions ==
            gateway.sessions.map { session -> session.toSessionItemUiState() }
    }
}

internal suspend fun openRetrySession(
    holder: EntryStateHolder,
    gateway: RetryFakeGateway,
    sessionId: SessionId,
) {
    connectRetryGateway(holder, gateway)
    holder.onEvent(EntryUiEvent.SessionClicked(sessionId))
    awaitRetryState(holder) { it.sessionList?.openedSession?.session?.id == sessionId }
}

internal suspend fun awaitRetryState(
    holder: EntryStateHolder,
    predicate: (EntryUiState) -> Boolean,
) = holder.awaitUiState("the retry state", predicate)

internal fun retrySession(id: String): Session =
    Session(
        id = SessionId(id),
        title = "Session $id",
        preview = "Preview",
        pinned = false,
    )

internal fun retryHistory(
    sessionId: SessionId,
    vararg messages: GatewayHistoryMessage,
): SessionHistory = SessionHistory(sessionId, messages.toList())

internal fun retryUserMessage(
    content: String,
    runId: RunId,
): GatewayHistoryMessage =
    GatewayHistoryMessage(
        id = "user:$runId.value",
        role = "user",
        content = content,
        runId = runId,
    )

internal fun retryFailedMessage(
    runId: RunId,
    result: String,
): GatewayHistoryMessage =
    GatewayHistoryMessage(
        id = "result:$runId.value",
        role = null,
        content = null,
        runId = runId,
        runStatus = "failed",
        runResult = result,
    )

internal class RetryUncertaintyStorage : RunSubmissionUncertaintyStorage {
    private val records = mutableMapOf<PendingRunSubmissionKey, RunSubmissionUncertaintySnapshot>()

    override fun read(key: PendingRunSubmissionKey): RunSubmissionUncertaintySnapshot? = records[key]

    override fun write(
        key: PendingRunSubmissionKey,
        snapshot: RunSubmissionUncertaintySnapshot,
    ) {
        records[key] = snapshot
    }

    override fun remove(key: PendingRunSubmissionKey) {
        records.remove(key)
    }
}

internal class RetryFakeGateway(
    val sessions: List<Session>,
    histories: Map<SessionId, SessionHistory> = emptyMap(),
    runStatuses: Map<RunId, Run> = emptyMap(),
) : SessionGatewayPort,
    RunGatewayPort {
    private val mutableHistories = histories.toMutableMap()
    private val mutableRunStatuses = runStatuses.toMutableMap()
    private val runObservations = mutableMapOf<RunId, List<RunEvent>>()
    val runRequests = mutableListOf<Pair<SessionId, String>>()
    val runCreateRequests = mutableListOf<RunCreateRequest>()
    val historyRequests = mutableListOf<SessionId>()
    private val runResults = ArrayDeque<Result<Run>>()
    val runStarted = CompletableDeferred<Unit>()
    val runFinished = CompletableDeferred<Unit>()
    val releaseRun = CompletableDeferred<Unit>()
    var blockRunCreation = false

    fun enqueueRun(run: Run) {
        runResults += Result.success(run)
    }

    fun enqueueRunFailure(error: GatewayException) {
        runResults += Result.failure(error)
    }

    fun enqueueObservation(
        runId: RunId,
        vararg events: RunEvent,
    ) {
        runObservations[runId] = events.toList()
    }

    fun setRunStatus(run: Run) {
        mutableRunStatuses[run.id] = run
    }

    fun setHistory(history: SessionHistory) {
        mutableHistories[history.sessionId] = history
    }

    override suspend fun listSessions(request: SessionListRequest): SessionPage = SessionPage(sessions, null)

    override suspend fun createSession(title: String?): Session = error("not used")

    override suspend fun openSession(sessionId: SessionId): Session = sessions.single { it.id == sessionId }

    override suspend fun loadSessionHistory(sessionId: SessionId): SessionHistory {
        historyRequests += sessionId
        return mutableHistories[sessionId] ?: SessionHistory(sessionId, emptyList())
    }

    override suspend fun renameSession(
        sessionId: SessionId,
        title: String,
    ): Session = error("not used")

    override suspend fun deleteSession(sessionId: SessionId): Unit = error("not used")

    override suspend fun pinSession(sessionId: SessionId): SessionPinResult = error("not used")

    override suspend fun unpinSession(sessionId: SessionId): SessionPinResult = error("not used")

    override suspend fun createRun(
        sessionId: SessionId,
        input: String,
    ): Run {
        runRequests += sessionId to input
        if (blockRunCreation) {
            runStarted.complete(Unit)
            releaseRun.await()
        }
        return runResults.removeFirst().getOrThrow()
    }

    override suspend fun createRun(request: RunCreateRequest): Run {
        runCreateRequests += request
        return createRun(request.sessionId, request.input)
    }

    override suspend fun getRunStatus(runId: RunId): Run = mutableRunStatuses[runId] ?: error("not used")

    override suspend fun observeRun(runId: RunId): RunEventObservation {
        val remaining = runObservations[runId].orEmpty().iterator()
        return object : RunEventObservation {
            override suspend fun next(): RunEvent? = if (remaining.hasNext()) remaining.next() else null

            override fun close() = Unit
        }
    }
}
