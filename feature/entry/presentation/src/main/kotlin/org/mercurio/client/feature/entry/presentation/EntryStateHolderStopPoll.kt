package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.isActive
import org.mercurio.client.feature.entry.domain.isTerminal
import org.mercurio.client.feature.entry.domain.toRunPresentationState

internal fun EntryStateHolder.scheduleStopTerminalPoll(
    sessionId: SessionId,
    runId: RunId,
    requestConnectionGeneration: Long,
    requestSessionGeneration: Long,
) {
    stopPollJobs.remove(sessionId)?.cancel()
    val job =
        scope.launch(start = CoroutineStart.LAZY) {
            try {
                delay(STOP_TERMINAL_POLL_DELAY_MILLIS)
                pollStopTerminal(sessionId, runId, requestConnectionGeneration, requestSessionGeneration)
            } finally {
                stopPollJobs.remove(sessionId, currentCoroutineContext()[Job])
            }
        }
    stopPollJobs[sessionId] = job
    job.start()
}

private suspend fun EntryStateHolder.pollStopTerminal(
    sessionId: SessionId,
    runId: RunId,
    requestConnectionGeneration: Long,
    requestSessionGeneration: Long,
) {
    val gateway = runGateway
    val status =
        if (gateway != null &&
            stopRequestIsCurrent(sessionId, runId, requestConnectionGeneration, requestSessionGeneration)
        ) {
            readStopStatus(gateway, runId)
        } else {
            null
        }
    if (status != null) {
        applyStateChange {
            applyStopTerminalPoll(sessionId, status, requestConnectionGeneration, requestSessionGeneration)
        }
    }
}

private fun EntryStateHolder.applyStopTerminalPoll(
    sessionId: SessionId,
    status: Run,
    requestConnectionGeneration: Long,
    requestSessionGeneration: Long,
) {
    if (!stopRequestIsCurrent(sessionId, status.id, requestConnectionGeneration, requestSessionGeneration)) return
    mergeStoredRun(sessionId, status)
    if (status.isActive()) {
        updateVisibleRunState(sessionId)
    } else {
        recordTerminalPollReconciliation(sessionId, status)
    }
}

private suspend fun readStopStatus(
    gateway: RunGatewayPort,
    runId: RunId,
): Run? =
    try {
        gateway.getRunStatus(runId)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

internal fun EntryStateHolder.stopRequestIsCurrent(
    sessionId: SessionId,
    runId: RunId,
    requestConnectionGeneration: Long,
    requestSessionGeneration: Long,
): Boolean =
    connectionGeneration == requestConnectionGeneration &&
        sessionRequestGeneration == requestSessionGeneration &&
        mutableUiState.value.sessionList?.openedSession?.session?.id == sessionId &&
        mutableUiState.value.sessionList?.openedSession?.latestRun?.id == runId

internal fun Run.showsStoppingLine(): Boolean =
    status.trim().equals(STOPPING_RUN_STATUS, ignoreCase = true) &&
        !toRunPresentationState().isTerminal()
