package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.RemoveGatewayConnection
import org.mercurio.client.feature.entry.application.VerifyGatewayConnection
import org.mercurio.client.feature.entry.data.DefaultGatewayConnectionRepository
import org.mercurio.client.feature.entry.data.InMemoryGatewayConnectionDataSource
import org.mercurio.client.feature.entry.domain.ApprovalAnswerOutcome
import org.mercurio.client.feature.entry.domain.ClarificationAnswerOutcome
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayConnectionRepository
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunEvent
import org.mercurio.client.feature.entry.domain.RunEventObservation
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.RunRecoveryRegistry
import org.mercurio.client.feature.entry.domain.RunStopOutcome
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionGatewayPort
import org.mercurio.client.feature.entry.domain.SessionHistory
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.SessionListRequest
import org.mercurio.client.feature.entry.domain.SessionPage
import org.mercurio.client.feature.entry.domain.SessionPinResult
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

internal fun TestScope.observationHolder(
    gateway: ObservationScriptedGateway,
    recoveryRegistry: RunRecoveryRegistry? = null,
    persistRunRecoveryEntry: (suspend (ConnectionId, RunRecoveryEntry) -> Unit)? = null,
): EntryStateHolder {
    val repository: GatewayConnectionRepository =
        DefaultGatewayConnectionRepository(InMemoryGatewayConnectionDataSource())
    return EntryStateHolder(
        initialState = EntryState(isGatewayConnectionConfigured = false),
        verifyGatewayConnection =
            VerifyGatewayConnection(repository) { _, _ ->
                GatewayCapabilities(PublicBetaGatewayCapabilityManifest.current.requiredEndpoints)
            },
        scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
        sessionGatewayFactory = { _, _ -> gateway },
        runGatewayFactory = { _, _ -> gateway },
        dependencies =
            EntryStateHolderDependencies(
                runRecoveryRegistry = recoveryRegistry,
                persistRunRecoveryEntry = persistRunRecoveryEntry,
                removeGatewayConnectionUseCase = RemoveGatewayConnection(repository),
            ),
    )
}

/**
 * Opens [sessionId] and waits for the settled open. The open applies in two stages (metadata,
 * then full result); the second stage runs on the state-change consumer, so the caller must
 * not observe (or mutate) before both have applied.
 */
internal suspend fun openObservedSession(
    holder: EntryStateHolder,
    gateway: ObservationScriptedGateway,
    sessionId: SessionId,
) {
    holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
    holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example/profile"))
    holder.onEvent(EntryUiEvent.BearerCredentialChanged("[REDACTED]"))
    holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)
    awaitObservationState(holder) { it.sessionList?.sessions == listOf(gateway.session.toSessionItemUiState()) }
    holder.onEvent(EntryUiEvent.SessionClicked(sessionId))
    awaitObservationState(holder) {
        val opened = it.sessionList?.openedSession
        opened?.session?.id == sessionId && !opened.isRefreshing
    }
}

internal suspend fun awaitObservationState(
    holder: EntryStateHolder,
    predicate: suspend (EntryUiState) -> Boolean,
) = holder.awaitUiState("the observation state", predicate)

internal suspend fun TestScope.awaitObservationCondition(predicate: suspend () -> Boolean) {
    advanceUntilIdle()
    check(predicate()) { "The observation condition did not hold after the scheduler drained." }
}

internal fun observationSession(id: String): Session =
    Session(
        id = SessionId(id),
        title = "Session $id",
        preview = "Preview",
        pinned = false,
    )

internal class ObservationScriptedGateway(
    val session: Session,
    private val additionalSessions: List<Session> = emptyList(),
) : SessionGatewayPort,
    RunGatewayPort {
    private val runResults = ArrayDeque<Run>()
    private val historyResults = ArrayDeque<SessionHistory>()
    private val statusResults = ArrayDeque<Run>()
    val statusByRun = ConcurrentHashMap<RunId, Run>()
    val historyBySession = ConcurrentHashMap<SessionId, SessionHistory>()
    var observation: RunEventObservation = ObservationScriptedObservation(emptyList())
    val observedRunIds = CopyOnWriteArrayList<RunId>()
    val statusRequests = CopyOnWriteArrayList<RunId>()
    val cancelledRunIds = CopyOnWriteArrayList<RunId>()
    var createRunCount = 0
    private val lastServedStatuses = ConcurrentHashMap<RunId, Run>()
    var blockCreate = false
    val createStarted = CompletableDeferred<Unit>()
    val createRelease = CompletableDeferred<Unit>()
    var blockStatus = false
    val statusStarted = CompletableDeferred<Unit>()
    val statusRelease = CompletableDeferred<Unit>()
    var blockOpenFor: SessionId? = null
    val openStarted = CompletableDeferred<Unit>()
    val openRelease = CompletableDeferred<Unit>()
    var failOpenFor: SessionId? = null
    var stopOutcome: RunStopOutcome = RunStopOutcome.Unsupported
    var approvalOutcome: ApprovalAnswerOutcome = ApprovalAnswerOutcome.Unsupported
    var clarificationOutcome: ClarificationAnswerOutcome = ClarificationAnswerOutcome.Unsupported
    val stopRequests = CopyOnWriteArrayList<RunId>()
    val approvalCalls = CopyOnWriteArrayList<ApprovalCall>()
    val clarificationCalls = CopyOnWriteArrayList<ClarificationCall>()

    fun enqueueRun(run: Run) {
        runResults += run
    }

    fun enqueueHistory(history: SessionHistory) {
        historyResults += history
    }

    fun enqueueStatus(run: Run) {
        statusResults += run
    }

    override suspend fun listSessions(request: SessionListRequest): SessionPage =
        SessionPage(
            listOf(session) + additionalSessions,
            null,
        )

    override suspend fun createSession(title: String?): Session = error("not used")

    override suspend fun openSession(sessionId: SessionId): Session {
        if (failOpenFor == sessionId) error("gateway unavailable")
        if (blockOpenFor == sessionId) {
            openStarted.complete(Unit)
            openRelease.await()
        }
        return (listOf(session) + additionalSessions).single { it.id == sessionId }
    }

    override suspend fun loadSessionHistory(sessionId: SessionId): SessionHistory =
        historyBySession[sessionId]
            ?: if (historyResults.isEmpty()) {
                SessionHistory(sessionId, emptyList())
            } else {
                historyResults.removeFirst()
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
        createRunCount += 1
        if (blockCreate) {
            createStarted.complete(Unit)
            createRelease.await()
        }
        return runResults.removeFirst().also { run -> lastServedStatuses[run.id] = run }
    }

    override suspend fun getRunStatus(runId: RunId): Run {
        statusRequests += runId
        if (blockStatus) {
            statusStarted.complete(Unit)
            statusRelease.await()
        }
        val status =
            statusByRun[runId]
                ?: statusResults.pollFirst()
                ?: lastServedStatuses[runId]
                ?: error("no status scripted")
        if (status.id == runId) lastServedStatuses[runId] = status
        return status
    }

    override suspend fun observeRun(runId: RunId): RunEventObservation {
        observedRunIds += runId
        return observation
    }

    override suspend fun stopRun(runId: RunId): RunStopOutcome {
        stopRequests += runId
        return stopOutcome
    }

    override suspend fun answerApproval(
        runId: RunId,
        promptId: String,
        executionGeneration: Long,
        choice: String,
    ): ApprovalAnswerOutcome {
        approvalCalls += ApprovalCall(runId, promptId, executionGeneration, choice)
        return approvalOutcome
    }

    override suspend fun answerClarification(
        runId: RunId,
        promptId: String,
        executionGeneration: Long,
        answer: String,
    ): ClarificationAnswerOutcome {
        clarificationCalls += ClarificationCall(runId, promptId, executionGeneration, answer)
        return clarificationOutcome
    }
}

internal data class ApprovalCall(
    val runId: RunId,
    val promptId: String,
    val executionGeneration: Long,
    val choice: String,
)

internal data class ClarificationCall(
    val runId: RunId,
    val promptId: String,
    val executionGeneration: Long,
    val answer: String,
)

internal open class ObservationScriptedObservation(
    events: List<RunEvent>,
) : RunEventObservation {
    private val remaining = events.iterator()

    override suspend fun next(): RunEvent? = if (remaining.hasNext()) remaining.next() else null

    override fun close() = Unit
}

internal class ObservationThrowingObservation(
    events: List<RunEvent>,
) : ObservationScriptedObservation(events) {
    override suspend fun next(): RunEvent? = super.next() ?: error("stream interrupted")
}

internal class ObservationBlockingObservation : RunEventObservation {
    val started = CompletableDeferred<Unit>()
    val closed = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    private var closeCount = 0

    override suspend fun next(): RunEvent? {
        started.complete(Unit)
        release.await()
        return null
    }

    override fun close() {
        closeCount += 1
        if (closeCount == 1) {
            closed.complete(Unit)
        }
        release.complete(Unit)
    }
}

internal class ObservationDelayedTerminalObservation(
    private val terminalEvent: RunEvent,
) : RunEventObservation {
    val started = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    private var emitted = false

    override suspend fun next(): RunEvent? {
        if (emitted) return null
        started.complete(Unit)
        release.await()
        emitted = true
        return terminalEvent
    }

    override fun close() {
        release.complete(Unit)
    }
}

internal class ObservationFailingRunRecoveryRegistry : RunRecoveryRegistry {
    override suspend fun load(): List<RunRecoveryEntry> = emptyList()

    override suspend fun save(entry: RunRecoveryEntry): Unit = error("recovery storage unavailable")

    override suspend fun remove(entry: RunRecoveryEntry) = Unit
}

internal class ObservationFailingLoadRunRecoveryRegistry : RunRecoveryRegistry {
    override suspend fun load(): List<RunRecoveryEntry> = error("recovery storage unavailable")

    override suspend fun save(entry: RunRecoveryEntry) = Unit

    override suspend fun remove(entry: RunRecoveryEntry) = Unit
}

internal class ObservationFlakyRunRecoveryRegistry : RunRecoveryRegistry {
    private val entries = CopyOnWriteArrayList<RunRecoveryEntry>()
    var failSave = true
    var saveAttempts = 0

    override suspend fun load(): List<RunRecoveryEntry> = entries.toList()

    override suspend fun save(entry: RunRecoveryEntry) {
        saveAttempts += 1
        if (failSave) error("recovery storage unavailable")
        if (entry !in entries) entries += entry
    }

    override suspend fun remove(entry: RunRecoveryEntry) {
        entries -= entry
    }
}

internal class ObservationFailingRemoveRunRecoveryRegistry(
    private val entry: RunRecoveryEntry,
) : RunRecoveryRegistry {
    override suspend fun load(): List<RunRecoveryEntry> = listOf(entry)

    override suspend fun save(entry: RunRecoveryEntry) = Unit

    override suspend fun remove(entry: RunRecoveryEntry): Unit = error("recovery cleanup unavailable")
}
