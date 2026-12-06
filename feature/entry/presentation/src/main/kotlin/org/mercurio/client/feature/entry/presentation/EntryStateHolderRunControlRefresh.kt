package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunPresentationState
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.isActive

/**
 * Reads the authoritative Run status, which carries `pending_controls[]`, and stores it. This is
 * the reconnect recovery path and the status poll after a stop.
 */
internal suspend fun EntryStateHolder.refreshRunControlState(
    sessionId: SessionId,
    runId: RunId,
    expectedConnectionGeneration: Long,
    expectedSessionGeneration: Long,
) {
    val gateway = runGateway ?: return
    val run =
        try {
            gateway.getRunStatus(runId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return
        }
    applyStateChange {
        if (!isCurrentRunControlRequest(expectedConnectionGeneration, expectedSessionGeneration)) {
            return@applyStateChange
        }
        storeRunSnapshot(sessionId, run)
        if (!run.isActive()) closeStreamForSettledRun(sessionId, run.id)
        applyPromptSnapshot(sessionId)
    }
}

private fun EntryStateHolder.closeStreamForSettledRun(
    sessionId: SessionId,
    runId: RunId,
) {
    forgetObservationState(sessionId, runId)
    if (runObservationRunIds[sessionId] != runId) return
    runObservationRunIds.remove(sessionId)
    runObservationJobs.remove(sessionId)?.cancel()
    runObservations.remove(sessionId)?.close()
}

internal fun EntryStateHolder.storeRunSnapshot(
    sessionId: SessionId,
    run: Run,
) {
    if (isLocallyOwnedRun(sessionId, run.id)) {
        sessionRuns[sessionId] = mergeRuns(sessionRuns[sessionId].orEmpty(), listOf(run))
    } else {
        authoritativeSessionRuns[sessionId] =
            mergeRuns(authoritativeSessionRuns[sessionId].orEmpty(), listOf(run))
    }
}

internal suspend fun EntryStateHolder.settleUnknownStoppedRun(
    sessionId: SessionId,
    runId: RunId,
) {
    applyStateChange {
        if (runObservationRunIds[sessionId] == runId) {
            runObservationRunIds.remove(sessionId)
            runObservationJobs.remove(sessionId)?.cancel()
            runObservations.remove(sessionId)?.close()
        }
        forgetObservationState(sessionId, runId)
        storeRunSnapshot(sessionId, Run(runId, sessionId, "cancelled"))
        val current = mutableUiState.value.sessionList ?: return@applyStateChange
        val opened = current.openedSession?.takeIf { it.session.id == sessionId } ?: return@applyStateChange
        val knownRuns = visibleSessionRuns(sessionId)
        mutableUiState.value =
            mutableUiState.value.copy(
                sessionList =
                    current.copy(
                        openedSession =
                            opened.copy(
                                latestRun = knownRuns.lastOrNull { it.id == runId } ?: opened.latestRun,
                                activeRuns = knownRuns.activeRuns(),
                                isStopRequested = false,
                                stoppedRunId = runId,
                                latestRunState = RunPresentationState.CANCELLED,
                                activeResponse = null,
                            ),
                    ),
            )
        applyPromptSnapshot(sessionId)
    }
}
