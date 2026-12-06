package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.Job
import org.mercurio.client.feature.entry.domain.RunEvent
import org.mercurio.client.feature.entry.domain.RunEventStateTransition
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunObservationState
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.isActive
import org.mercurio.client.feature.entry.domain.isTerminal
import org.mercurio.client.feature.entry.domain.toRunPresentationState

internal fun EntryStateHolder.recordRunEventSubmissionState(
    sessionId: SessionId,
    event: RunEvent,
    next: RunObservationState,
): Boolean {
    val submissionHasUnresolvedMarker =
        runSubmissionUncertaintyStore.contains(pendingRunSubmissionKey(sessionId)) ||
            unresolvedSubmissionSessions.contains(sessionId) ||
            sessionSendErrors[sessionId] == MessageSendErrorCategory.UNCERTAIN
    val submissionAwaitingConfirmation =
        (next.state.isTerminal() || !next.run.isActive()) &&
            uncertainSubmissionRunIds[sessionId] == event.runId &&
            submissionHasUnresolvedMarker
    if (next.state.isTerminal() || !next.run.isActive()) {
        forgetUnresolvedLocalRun(sessionId, next.run.id)
    }
    return submissionAwaitingConfirmation
}

internal fun EntryStateHolder.recordRunEventRunState(
    sessionId: SessionId,
    event: RunEvent,
    next: RunObservationState,
) {
    if (isLocallyOwnedRun(sessionId, event.runId)) {
        sessionRuns[sessionId] =
            mergeRuns(
                sessionRuns[sessionId].orEmpty(),
                listOf(next.run),
            )
    } else {
        authoritativeSessionRuns[sessionId] =
            mergeRuns(
                authoritativeSessionRuns[sessionId].orEmpty(),
                listOf(next.run),
            )
    }
}

internal fun EntryStateHolder.updateRunEventSessionUi(
    sessionId: SessionId,
    next: RunObservationState,
    submissionAwaitingConfirmation: Boolean,
) {
    val knownRuns = visibleSessionRuns(sessionId)
    val current = mutableUiState.value.sessionList ?: return
    val opened = current.openedSession?.takeIf { it.session.id == sessionId } ?: return
    val latestRun = knownRuns.latestRun() ?: next.run
    val latestObservation = latestObservationState(sessionId, knownRuns)
    val resolvedState = latestObservation?.state ?: next.state
    val terminal = next.state.isTerminal() || !next.run.isActive()
    val flags =
        if (terminal) {
            opened.copy(isRefreshing = true, isStale = true, isReconciliationInProgress = true)
        } else {
            opened
        }
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession =
                        opened.copy(
                            latestRun = latestRun,
                            activeRuns = knownRuns.activeRuns(),
                            latestRunState = resolvedState,
                            latestRunRetryAvailable = latestRunRetryAvailable(knownRuns, resolvedState),
                            activeResponse =
                                observedMessageUiState(latestObservation) ?: observedMessageUiState(next),
                            isRefreshing = flags.isRefreshing,
                            isStale = flags.isStale,
                            isReconciliationInProgress = flags.isReconciliationInProgress,
                            composerText = opened.composerText,
                            sendErrorCategory = opened.sendErrorFor(submissionAwaitingConfirmation),
                            hasUnresolvedSubmission = opened.unresolvedFor(submissionAwaitingConfirmation),
                        ),
                ),
        )
    applyPromptSnapshot(sessionId)
    if (terminal) settleRunControl(sessionId, next.run.id)
}

private fun OpenSessionUiState.sendErrorFor(awaitingConfirmation: Boolean): MessageSendErrorCategory? =
    if (awaitingConfirmation) MessageSendErrorCategory.UNCERTAIN else sendErrorCategory

private fun OpenSessionUiState.unresolvedFor(awaitingConfirmation: Boolean): Boolean =
    awaitingConfirmation || hasUnresolvedSubmission

internal suspend fun EntryStateHolder.markRunObservationUncertain(
    sessionId: SessionId,
    runId: RunId,
    observationJob: Job,
) {
    applyStateChange {
        if (runObservationJobs[sessionId] !== observationJob || runObservationRunIds[sessionId] != runId) {
            return@applyStateChange
        }
        val previous = observationStateFor(sessionId, runId) ?: return@applyStateChange
        if (previous.state.isTerminal() || !previous.run.isActive()) return@applyStateChange
        val next = RunEventStateTransition.interrupted(previous)
        rememberObservationState(next)
        applyUncertainObservationUi(sessionId, runId, next)
    }
}

private fun EntryStateHolder.applyUncertainObservationUi(
    sessionId: SessionId,
    runId: RunId,
    next: RunObservationState,
) {
    val current = mutableUiState.value.sessionList ?: return
    val opened = current.openedSession?.takeIf { it.session.id == sessionId } ?: return
    val knownRuns = visibleSessionRuns(sessionId)
    val latestRun = knownRuns.latestRun()
    val latestObservation = latestObservationState(sessionId, knownRuns)
    val latestState =
        latestObservation?.state
            ?: next.state.takeIf { latestRun?.id == runId }
            ?: latestRun?.toRunPresentationState()
    val latestResponse =
        observedMessageUiState(latestObservation)
            ?: next.takeIf { latestRun?.id == runId }?.let { observedMessageUiState(it) }
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession =
                        opened.copy(
                            latestRunState = latestState,
                            latestRunRetryAvailable = latestRunRetryAvailable(knownRuns, latestState),
                            activeResponse = latestResponse,
                        ),
                ),
        )
}

internal fun EntryStateHolder.observationStateFor(
    sessionId: SessionId,
    runId: RunId,
): RunObservationState? = runObservationStates[sessionId]?.get(runId)

internal fun EntryStateHolder.rememberObservationState(state: RunObservationState) {
    runObservationStates.getOrPut(state.run.sessionId) { mutableMapOf() }[state.run.id] = state
}
