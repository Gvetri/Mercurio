package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunObservationState
import org.mercurio.client.feature.entry.domain.RunPresentationState
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.isActive
import org.mercurio.client.feature.entry.domain.isTerminal

internal fun EntryStateHolder.updateUnconfirmedRunSessionUi(
    sessionId: SessionId,
    run: Run,
    session: Pair<SessionListUiState, OpenSessionUiState>?,
) {
    val previous = observationStateFor(sessionId, run.id)
    val uncertainState = uncertainObservationState(run, previous)
    rememberObservationState(uncertainState)
    if (session == null) return
    val (current, opened) = session
    val knownRuns = visibleSessionRuns(sessionId)
    val latestObservation = latestObservationState(sessionId, knownRuns)
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession =
                        opened.withRunSnapshot(knownRuns, latestObservation).copy(
                            sendErrorCategory = opened.sendErrorCategory,
                            hasUnresolvedSubmission = hasUnresolvedSubmission(sessionId),
                            errorCategory = SessionHistoryErrorCategory.RECONCILIATION_FAILED,
                            isStale = true,
                        ),
                ),
        )
    applyPromptSnapshot(sessionId)
}

/**
 * Removes a reconciled run's recovery entry. Registry persistence can block, so callers keep
 * this producer-side instead of running it on the serialized state-change consumer.
 */
internal suspend fun EntryStateHolder.removeReconciledRecoveryEntry(
    recoveryEntryToRemove: RunRecoveryEntry?,
    recoveryConnectionToRemove: ConnectionId?,
    sessionId: SessionId,
    requestConnectionGeneration: Long,
    requestHistoryGeneration: Long?,
) {
    var shouldRemoveRecoveryEntry = false
    recoveryEntryToRemove?.let { entry ->
        val connection = recoveryConnectionToRemove
        val historyConfirmsTerminal = historyConfirmsTerminalRun(entry.sessionId, entry.runId)
        val connectionMatches = connection == null || connectionScopeOrNull() == connection
        val historyMatches =
            requestHistoryGeneration == null ||
                (authoritativeSessionHistoryGenerations[sessionId] ?: 0L) == requestHistoryGeneration ||
                historyConfirmsTerminal
        shouldRemoveRecoveryEntry =
            connectionGeneration == requestConnectionGeneration &&
            connectionMatches &&
            historyMatches
    }
    if (shouldRemoveRecoveryEntry) {
        removeRecoveryEntry(
            connectionId = recoveryConnectionToRemove,
            entry = requireNotNull(recoveryEntryToRemove),
        )
    }
}

internal suspend fun EntryStateHolder.showRunReconciliationFailure(
    sessionId: SessionId,
    runId: RunId,
    requestConnectionGeneration: Long,
    requestSessionGeneration: Long,
) {
    applyStateChange {
        if (
            connectionGeneration != requestConnectionGeneration ||
            sessionRequestGeneration != requestSessionGeneration
        ) {
            return@applyStateChange
        }
        val (current, opened) = openedSessionFor(sessionId) ?: return@applyStateChange
        if (observationStateFor(sessionId, runId)?.state?.isTerminal() == true) {
            return@applyStateChange
        }
        val knownRun =
            visibleSessionRuns(sessionId).lastOrNull { it.id == runId }
                ?: Run(runId, sessionId, UNCERTAIN_RUN_STATUS)
        val uncertainRun = knownRun
        if (isLocallyOwnedRun(sessionId, runId)) {
            sessionRuns[sessionId] = mergeRuns(sessionRuns[sessionId].orEmpty(), listOf(uncertainRun))
        } else {
            authoritativeSessionRuns[sessionId] =
                mergeRuns(authoritativeSessionRuns[sessionId].orEmpty(), listOf(uncertainRun))
        }
        val knownRuns = visibleSessionRuns(sessionId)
        val previous = observationStateFor(sessionId, runId)
        val uncertainState = uncertainObservationState(uncertainRun, previous)
        rememberObservationState(uncertainState)
        val latestObservation = latestObservationState(sessionId, knownRuns)
        mutableUiState.value =
            mutableUiState.value.copy(
                sessionList =
                    current.copy(
                        openedSession =
                            opened.withRunSnapshot(knownRuns, latestObservation).copy(
                                sendErrorCategory = opened.sendErrorCategory,
                                hasUnresolvedSubmission = hasUnresolvedSubmission(sessionId),
                                errorCategory = SessionHistoryErrorCategory.RECONCILIATION_FAILED,
                                isStale = true,
                            ),
                    ),
            )
    }
}

internal fun EntryStateHolder.uncertainObservationState(
    run: Run,
    previous: RunObservationState?,
): RunObservationState =
    (previous ?: RunObservationState(run = run, state = RunPresentationState.UNCERTAIN)).copy(
        run = run,
        state = RunPresentationState.UNCERTAIN,
        isStreaming = false,
    )

internal fun EntryStateHolder.hasUnresolvedSubmission(sessionId: SessionId): Boolean =
    hasStoredUnresolvedSubmission(sessionId) || hasUncertainSubmissionFor(sessionId)

private fun EntryStateHolder.hasStoredUnresolvedSubmission(sessionId: SessionId): Boolean =
    unresolvedSubmissionSessions.contains(sessionId) ||
        recoveryUnavailableSessions.contains(sessionId) ||
        pendingCreateSessions.contains(recoverySessionKey(sessionId)) ||
        runSubmissionUncertaintyStore.contains(pendingRunSubmissionKey(sessionId)) ||
        !unresolvedLocalRunIds[recoverySessionKey(sessionId)].isNullOrEmpty()

private fun EntryStateHolder.hasUncertainSubmissionFor(sessionId: SessionId): Boolean {
    val hasUncertainRun = uncertainSubmissionRunIds.containsKey(sessionId)
    val uncertainRunId =
        if (hasUncertainRun) {
            uncertainSubmissionRunIds[sessionId]
        } else {
            null
        }
    val uncertainRun =
        uncertainRunId?.let { runId ->
            visibleSessionRuns(sessionId).lastOrNull { it.id == runId }
        }
    return hasUncertainRun &&
        (
            sessionSendErrors[sessionId] == MessageSendErrorCategory.UNCERTAIN ||
                uncertainRun == null ||
                !uncertainRun.isActive()
        )
}

internal fun EntryStateHolder.sendErrorCategoryFor(sessionId: SessionId): MessageSendErrorCategory? =
    sessionSendErrors[sessionId]
        ?: MessageSendErrorCategory.UNCERTAIN.takeIf { recoveryUnavailableSessions.contains(sessionId) }
        ?: MessageSendErrorCategory.UNCERTAIN.takeIf { hasUnresolvedSubmission(sessionId) }
