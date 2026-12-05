package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunEventType
import org.mercurio.client.feature.entry.domain.SessionId

internal fun EntryStateHolder.mergeStoredRun(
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

internal fun OpenSessionUiState.prunePendingControlState(): OpenSessionUiState {
    val controls = latestRun?.pendingControls.orEmpty()
    if (controls.isEmpty()) {
        return copy(pendingControlPhases = emptyMap(), clarificationSelections = emptyMap())
    }
    val ids = controls.mapTo(mutableSetOf()) { control -> control.promptId }
    return copy(
        pendingControlPhases = pendingControlPhases.filterKeys(ids::contains),
        clarificationSelections = clarificationSelections.filterKeys(ids::contains),
    )
}

internal fun RunEventType.refreshesRunControls(): Boolean =
    this == RunEventType.APPROVAL_REQUEST || this == RunEventType.APPROVAL_RESPONDED

internal fun OpenSessionUiState.stoppingAfter(terminal: Boolean): Boolean = isStopping && !terminal

internal fun EntryStateHolder.releaseStopPollOnTerminal(
    sessionId: SessionId,
    terminal: Boolean,
) {
    if (terminal) stopPollJobs.remove(sessionId)?.cancel()
}
