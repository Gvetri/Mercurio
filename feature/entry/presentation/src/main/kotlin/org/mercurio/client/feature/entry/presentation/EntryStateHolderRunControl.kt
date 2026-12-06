package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunStopOutcome
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.isActive
import org.mercurio.client.feature.entry.domain.isTerminal
import org.mercurio.client.feature.entry.domain.toRunPresentationState

/**
 * Stop: the Gateway request when the `run_stop` row is advertised, and the local-only stream
 * close otherwise. An accepted stop shows `Stopping…` and disables the action until a terminal
 * event; a `409` reconciles to the authoritative Run status with no error banner, and a `404`
 * settles the stop locally with no status read. A status poll runs when no terminal event
 * arrives within the configured window.
 */
internal fun EntryStateHolder.requestRunStop() {
    val sessionId = openedSessionId()
    val runId = sessionId?.let(::runIdForStop)
    when {
        sessionId == null || runId == null -> Unit
        !runControl.stop -> stopRunObservation()
        stopReconcileJobs.containsKey(sessionId) -> Unit
        else -> launchRunStop(sessionId, runId)
    }
}

private fun EntryStateHolder.launchRunStop(
    sessionId: SessionId,
    runId: RunId,
) {
    applyStopUi(sessionId, isStopRequested = true, stoppedRunId = runId)
    val job =
        scope.launch(start = CoroutineStart.LAZY) {
            try {
                performRunStop(sessionId, runId)
            } finally {
                val self = coroutineContext[Job]
                if (stopReconcileJobs[sessionId] === self) stopReconcileJobs.remove(sessionId)
            }
        }
    stopReconcileJobs[sessionId] = job
    job.start()
}

private suspend fun EntryStateHolder.performRunStop(
    sessionId: SessionId,
    runId: RunId,
) {
    val gateway = runGateway
    val outcome =
        if (gateway == null) {
            null
        } else {
            try {
                gateway.stopRun(runId)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
        }
    when (outcome) {
        is RunStopOutcome.Accepted -> acceptStop(sessionId, runId, outcome.status)
        RunStopOutcome.AlreadySettled -> reconcileStoppedRun(sessionId, runId)
        RunStopOutcome.Unknown -> settleUnknownStoppedRun(sessionId, runId)
        RunStopOutcome.Unsupported, null -> releaseStop(sessionId)
    }
}

private suspend fun EntryStateHolder.acceptStop(
    sessionId: SessionId,
    runId: RunId,
    status: String,
) {
    if (status.toRunPresentationState().isTerminal()) {
        applyStateChange {
            storeRunSnapshot(sessionId, Run(runId, sessionId, status))
            settleStoppedRun(sessionId, runId)
        }
        reconcileStoppedRun(sessionId, runId)
        return
    }
    val connectionGeneration = connectionGeneration
    val sessionGeneration = sessionRequestGeneration
    delay(stopReconcileTimeoutMillis)
    refreshRunControlState(sessionId, runId, connectionGeneration, sessionGeneration)
    applyStateChange { settleStoppedRun(sessionId, runId) }
}

private suspend fun EntryStateHolder.reconcileStoppedRun(
    sessionId: SessionId,
    runId: RunId,
) {
    val sessionGateway = sessionGateway ?: return
    reconcileRun(
        sessionId = sessionId,
        runId = runId,
        requestConnectionGeneration = connectionGeneration,
        requestSessionGeneration = sessionRequestGeneration,
        sessionGateway = sessionGateway,
    )
    applyStateChange { settleStoppedRun(sessionId, runId) }
}

internal fun EntryStateHolder.settleRunControl(
    sessionId: SessionId,
    runId: RunId,
) {
    stopReconcileJobs.remove(sessionId)?.cancel()
    settleStoppedRun(sessionId, runId)
}

private fun EntryStateHolder.settleStoppedRun(
    sessionId: SessionId,
    runId: RunId,
) {
    val current = mutableUiState.value.sessionList
    val opened = current?.openedSession?.takeIf { it.session.id == sessionId }
    if (current == null || opened == null) return
    if (opened.stoppedRunId != runId && !opened.isStopRequested) return
    val settledRun = visibleSessionRuns(sessionId).lastOrNull { it.id == runId }
    val settledState = settledRun?.toRunPresentationState()
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession =
                        opened.copy(
                            isStopRequested = false,
                            stoppedRunId = runId,
                            latestRunState = settledState ?: opened.latestRunState,
                            activeResponse =
                                opened.activeResponse?.takeIf {
                                    settledState?.isTerminal() != true
                                },
                        ),
                ),
        )
}

private fun EntryStateHolder.releaseStop(sessionId: SessionId) {
    applyStopUi(sessionId, isStopRequested = false, stoppedRunId = null)
    stopRunObservation()
}

private fun EntryStateHolder.openedSessionId(): SessionId? =
    mutableUiState.value.sessionList?.openedSession?.session?.id

private fun EntryStateHolder.runIdForStop(sessionId: SessionId): RunId? {
    val opened = mutableUiState.value.sessionList?.openedSession?.takeIf { it.session.id == sessionId }
    return opened?.activeResponse?.runId
        ?: opened?.latestRun?.takeIf(Run::isActive)?.id
}
