package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.RemoveGatewayConnection
import org.mercurio.client.feature.entry.application.VerifyGatewayConnection
import org.mercurio.client.feature.entry.data.DefaultGatewayConnectionRepository
import org.mercurio.client.feature.entry.data.InMemoryGatewayConnectionDataSource
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayConnectionRepository
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.PendingRunSubmissionKey
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunCreateRequest
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunSubmissionUncertaintyStore
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionGatewayPort
import org.mercurio.client.feature.entry.domain.SessionHistory
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.SessionListRequest
import org.mercurio.client.feature.entry.domain.SessionPage
import org.mercurio.client.feature.entry.domain.SessionPinResult
import java.util.ArrayDeque

internal fun holder(
    gateway: FakeGateway,
    dispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
    repository: GatewayConnectionRepository =
        DefaultGatewayConnectionRepository(InMemoryGatewayConnectionDataSource()),
    uncertaintyStore: RunSubmissionUncertaintyStore = NoOpRunSubmissionUncertaintyStore,
    onRunSubmissionSettled: (suspend () -> Unit)? = null,
): EntryStateHolder =
    EntryStateHolder(
        initialState = EntryState(isGatewayConnectionConfigured = false),
        verifyGatewayConnection =
            VerifyGatewayConnection(repository) { _, _ ->
                GatewayCapabilities(PublicBetaGatewayCapabilityManifest.current.requiredEndpoints)
            },
        scope = CoroutineScope(SupervisorJob() + dispatcher),
        sessionGatewayFactory = { _, _ -> gateway },
        runGatewayFactory = { _, _ -> gateway },
        dependencies =
            submissionHolderDependencies(
                repository,
                uncertaintyStore,
                onRunSubmissionSettled = {
                    gateway.runFinished.complete(Unit)
                    onRunSubmissionSettled?.invoke()
                },
            ),
    )

internal suspend fun connect(
    holder: EntryStateHolder,
    gateway: FakeGateway,
) {
    holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
    holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example/profile"))
    holder.onEvent(EntryUiEvent.BearerCredentialChanged("memory-only-token"))
    holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)
    awaitState(holder) {
        it.sessionList?.sessions ==
            gateway.sessions.map { session -> session.toSessionItemUiState() }
    }
}

/**
 * Connects, then opens [sessionId] and waits for the settled open. The open applies in two
 * stages (metadata, then full result); the second stage runs on the state-change consumer,
 * so the caller must not observe (or mutate) before both have applied.
 */
internal suspend fun open(
    holder: EntryStateHolder,
    gateway: FakeGateway,
    sessionId: SessionId,
) {
    connect(holder, gateway)
    holder.onEvent(EntryUiEvent.SessionClicked(sessionId))
    awaitState(holder) {
        val opened = it.sessionList?.openedSession
        opened?.session?.id == sessionId && !opened.isRefreshing
    }
}

internal fun TestScope.connectWithVirtualTime(
    holder: EntryStateHolder,
    gateway: FakeGateway,
) {
    holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
    holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example/profile"))
    holder.onEvent(EntryUiEvent.BearerCredentialChanged("memory-only-token"))
    holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)
    testScheduler.advanceUntilIdle()
    assertEquals(
        gateway.sessions.map { listed -> listed.toSessionItemUiState() },
        requireNotNull(holder.uiState.value.sessionList).sessions,
    )
}

internal fun TestScope.openWithVirtualTime(
    holder: EntryStateHolder,
    gateway: FakeGateway,
    sessionId: SessionId,
) {
    connectWithVirtualTime(holder, gateway)
    holder.onEvent(EntryUiEvent.SessionClicked(sessionId))
    testScheduler.advanceUntilIdle()
    assertEquals(
        sessionId,
        requireNotNull(requireNotNull(holder.uiState.value.sessionList).openedSession).session.id,
    )
}

internal suspend fun awaitState(
    holder: EntryStateHolder,
    predicate: (EntryUiState) -> Boolean,
) = holder.awaitUiState("the submission state", predicate)

internal fun session(id: String): Session =
    Session(
        id = SessionId(id),
        title = "Session $id",
        preview = "Preview",
        pinned = false,
    )

internal fun submissionHolderDependencies(
    repository: GatewayConnectionRepository,
    uncertaintyStore: RunSubmissionUncertaintyStore,
    onRunSubmissionSettled: suspend () -> Unit,
): EntryStateHolderDependencies =
    EntryStateHolderDependencies(
        removeGatewayConnectionUseCase = RemoveGatewayConnection(repository),
        runSubmissionUncertaintyStore = uncertaintyStore,
        onRunSubmissionSettled = onRunSubmissionSettled,
    )

internal class FakeGateway(
    val sessions: List<Session>,
    histories: Map<SessionId, SessionHistory> = emptyMap(),
    runStatuses: Map<RunId, Run> = emptyMap(),
) : SessionGatewayPort,
    RunGatewayPort {
    private val mutableHistories = histories.toMutableMap()
    private val mutableRunStatuses = runStatuses.toMutableMap()
    val runRequests = mutableListOf<Pair<SessionId, String>>()
    val runCreateRequests = mutableListOf<RunCreateRequest>()
    private val runResults = ArrayDeque<Result<Run>>()
    val runStarted = CompletableDeferred<Unit>()
    val runFinished = CompletableDeferred<Unit>()
    val releaseRun = CompletableDeferred<Unit>()
    var blockRunCreation = false
    var onCreateRun: (suspend () -> Unit)? = null

    fun enqueueRun(run: Run) {
        runResults += Result.success(run)
    }

    fun enqueueRunFailure(error: GatewayException) {
        runResults += Result.failure(error)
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

    override suspend fun loadSessionHistory(sessionId: SessionId): SessionHistory =
        mutableHistories[sessionId] ?: SessionHistory(sessionId, emptyList())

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
        onCreateRun?.invoke()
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

    override suspend fun observeRun(runId: RunId) = error("not used")
}

internal class FailingShutdownUncertaintyStore : RunSubmissionUncertaintyStore {
    private var addCount = 0

    override suspend fun add(
        key: PendingRunSubmissionKey,
        knownRunIds: Set<RunId>,
        attemptId: String?,
    ): Boolean {
        addCount += 1
        if (addCount > 1) error("test persistence failure")
        return true
    }

    override suspend fun remove(
        key: PendingRunSubmissionKey,
        attemptId: String?,
    ): Boolean = true

    override fun contains(key: PendingRunSubmissionKey): Boolean = addCount > 0
}
