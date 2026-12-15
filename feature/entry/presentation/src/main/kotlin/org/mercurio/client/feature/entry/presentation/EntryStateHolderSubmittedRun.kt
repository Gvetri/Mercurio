package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.PendingRunSubmissionKey
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunEventStateTransition
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunObservationState
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.isActive

/**
 * Applies a submitted run's state through the state-change consumer.
 *
 * The state-change barrier is the first suspension point after the create result. A cancelled
 * producer (connection release, holder close) used to run the application synchronously; the
 * consumer still applies the queued command, so the producer-side disconnect-persist obligation
 * must survive cancellation.
 */
internal suspend fun EntryStateHolder.applySubmittedRun(
    sessionId: SessionId,
    run: Run,
    requestConnectionGeneration: Long,
    connectionId: ConnectionId,
    attemptId: String,
): Boolean {
    val preparation =
        withContext(NonCancellable) {
            prepareSubmittedRun(sessionId, run, requestConnectionGeneration, connectionId, attemptId)
        }
    val result =
        try {
            applySubmitted(
                SubmittedRunApplication(
                    sessionId = sessionId,
                    run = run,
                    requestConnectionGeneration = requestConnectionGeneration,
                    connectionId = connectionId,
                    attemptId = attemptId,
                    pendingKey = preparation.pendingKey,
                    submissionBindingSucceeded = preparation.submissionBindingSucceeded,
                    recoveryPersistenceFailed = preparation.recoveryPersistenceFailed,
                ),
            )
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                runNotAppliedObligations(preparation, sessionId, run, connectionId, attemptId)
            }
            throw error
        }
    if (!result.applied && result.persistAfterDisconnect && !preparation.persistBeforeApply) {
        runNotAppliedObligations(preparation, sessionId, run, connectionId, attemptId)
    }
    result.observationToClose?.close()
    result.observationJobToCancel?.cancel()
    if (result.applied && result.shouldObserve) {
        startRunObservation(
            sessionId = sessionId,
            run = run,
            expectedConnectionGeneration = requestConnectionGeneration,
            expectedSessionGeneration = result.requestSessionGeneration,
        )
    }
    return result.applied
}

private suspend fun EntryStateHolder.runNotAppliedObligations(
    preparation: SubmittedRunPreparation,
    sessionId: SessionId,
    run: Run,
    connectionId: ConnectionId,
    attemptId: String,
) {
    if (preparation.persistBeforeApply) return
    val entry = RunRecoveryEntry(sessionId = sessionId, runId = run.id)
    if (run.isActive()) {
        val persisted = persistDisconnectedRecoveryEntry(connectionId = connectionId, entry = entry)
        if (persisted) {
            runCatchingSuspend { runSubmissionUncertaintyStore.remove(preparation.pendingKey, attemptId) }
        }
    } else {
        reconcilePersistedRecoveryEntryIfConnected(connectionId, entry)
    }
}

internal suspend fun EntryStateHolder.prepareSubmittedRun(
    sessionId: SessionId,
    run: Run,
    requestConnectionGeneration: Long,
    connectionId: ConnectionId,
    attemptId: String,
): SubmittedRunPreparation {
    val pendingKey = PendingRunSubmissionKey(connectionId, sessionId)
    val submissionBindingSucceeded = bindSubmittedRun(pendingKey, run.id, attemptId)
    val persistBeforeApply = persistBeforeApply(run, requestConnectionGeneration)
    val recoveryEntryPersisted =
        persistBeforeApply &&
            persistOrQueueRecoveryEntry(
                connectionId,
                RunRecoveryEntry(sessionId = sessionId, runId = run.id),
            )
    val recoveryPersistenceFailed =
        if (submissionPersisted(run, persistBeforeApply, recoveryEntryPersisted, submissionBindingSucceeded)) {
            !runCatchingSuspend { runSubmissionUncertaintyStore.remove(pendingKey, attemptId) }.getOrDefault(false)
        } else if (run.isActive()) {
            persistBeforeApply && (!recoveryEntryPersisted || !submissionBindingSucceeded)
        } else {
            !submissionBindingSucceeded
        }
    return SubmittedRunPreparation(
        pendingKey = pendingKey,
        submissionBindingSucceeded = submissionBindingSucceeded,
        persistBeforeApply = persistBeforeApply,
        recoveryPersistenceFailed = recoveryPersistenceFailed,
    )
}

internal suspend fun EntryStateHolder.bindSubmittedRun(
    pendingKey: PendingRunSubmissionKey,
    runId: RunId,
    attemptId: String,
): Boolean =
    runCatchingSuspend {
        runSubmissionUncertaintyStore.bindRun(pendingKey, runId, attemptId)
    }.getOrDefault(false)

internal fun EntryStateHolder.persistBeforeApply(
    run: Run,
    requestConnectionGeneration: Long,
): Boolean =
    run.isActive() &&
        connectionGeneration == requestConnectionGeneration

internal suspend fun EntryStateHolder.applySubmitted(work: SubmittedRunApplication): SubmittedRunApplicationResult =
    applyStateChange {
        if (connectionGeneration != work.requestConnectionGeneration) {
            if (work.run.isActive()) {
                rememberUnresolvedLocalRun(
                    work.connectionId,
                    work.sessionId,
                    work.run.id,
                    work.attemptId,
                )
            }
            return@applyStateChange SubmittedRunApplicationResult(
                applied = false,
                persistAfterDisconnect = work.run.isActive(),
            )
        }
        val shouldObserve = work.run.isActive()
        recordSubmittedRunState(work)
        val observationState = markSubmittedRunObservationState(work, shouldObserve)
        val releases = updateSubmittedRunUi(work, observationState)
        SubmittedRunApplicationResult(
            applied = true,
            requestSessionGeneration = sessionRequestGeneration,
            shouldObserve = shouldObserve,
            observationJobToCancel = releases.job,
            observationToClose = releases.observation,
        )
    }

internal suspend fun EntryStateHolder.recordSubmittedRunState(application: SubmittedRunApplication) {
    if (application.recoveryPersistenceFailed) {
        runCatchingSuspend {
            runSubmissionUncertaintyStore.markAmbiguous(application.pendingKey, application.attemptId)
        }
    }
    recordSubmissionBinding(application)
    sessionRuns[application.sessionId] =
        (sessionRuns[application.sessionId].orEmpty().filterNot { it.id == application.run.id } + application.run)
    val recoveryKey = RecoverySessionKey(application.connectionId, application.sessionId)
    pendingCreateSessions[recoveryKey]
        ?.takeIf { it.attemptId == application.attemptId }
        ?.let { forgetPendingCreate(recoveryKey, it) }
}

private fun EntryStateHolder.recordSubmissionBinding(application: SubmittedRunApplication) {
    if (!application.submissionBindingSucceeded) {
        rememberUnresolvedLocalRun(
            application.connectionId,
            application.sessionId,
            application.run.id,
            application.attemptId,
        )
        unresolvedSubmissionSessions += application.sessionId
        sessionSendErrors[application.sessionId] = MessageSendErrorCategory.UNCERTAIN
        return
    }
    uncertainSubmissionRunIds[application.sessionId] = application.run.id
    uncertainSubmissionAttemptIds[application.sessionId] = application.attemptId
    val submittedDraft = pendingRunDrafts.remove(application.sessionId)
    if (application.recoveryPersistenceFailed) {
        submittedDraft?.let { uncertainSendDrafts[application.sessionId] = it }
        sessionSendErrors[application.sessionId] = MessageSendErrorCategory.UNCERTAIN
    } else {
        clearSubmittedDraft(application.sessionId, submittedDraft, application.connectionId)
    }
}

private fun EntryStateHolder.clearSubmittedDraft(
    sessionId: SessionId,
    submittedDraft: PendingDraft?,
    connectionId: ConnectionId,
) {
    if (submittedDraft != null && sessionDrafts[sessionId] == submittedDraft.text) {
        sessionDrafts.remove(sessionId)
        sessionDraftStore.remove(sessionDraftKey(sessionId, connectionId))
    }
    sessionSendErrors.remove(sessionId)
}

internal fun EntryStateHolder.markSubmittedRunObservationState(
    application: SubmittedRunApplication,
    shouldObserve: Boolean,
): RunObservationState {
    val observationState =
        if (shouldObserve && !application.recoveryPersistenceFailed) {
            observationStateFor(application.sessionId, application.run.id)
                ?: RunEventStateTransition.initial(application.run)
        } else {
            uncertainObservationState(
                application.run,
                observationStateFor(application.sessionId, application.run.id),
            )
        }
    rememberObservationState(observationState)
    return observationState
}

internal fun EntryStateHolder.updateSubmittedRunUi(
    application: SubmittedRunApplication,
    observationState: RunObservationState,
): ReconciledObservationRelease {
    val current = mutableUiState.value.sessionList
    val opened = current?.openedSession?.takeIf { it.session.id == application.sessionId }
    if (current == null || opened == null) {
        return ReconciledObservationRelease()
    }
    val jobToCancel = runObservationJobs[application.sessionId]
    val observationToClose = runObservations.remove(application.sessionId)
    runObservationRunIds.remove(application.sessionId)
    val knownRuns = visibleSessionRuns(application.sessionId)
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession =
                        opened.copy(
                            messages = opened.messages.withLocalUser(localUserMessage(application.run)),
                            composerText = sessionDrafts[application.sessionId].orEmpty(),
                            latestRun = knownRuns.latestRun() ?: application.run,
                            activeRuns = knownRuns.activeRuns(),
                            sendErrorCategory =
                                if (application.recoveryPersistenceFailed) {
                                    MessageSendErrorCategory.UNCERTAIN
                                } else {
                                    null
                                },
                            hasUnresolvedSubmission = hasUnresolvedSubmission(application.sessionId),
                            latestRunState = observationState.state,
                            latestRunRetryAvailable =
                                latestRunRetryAvailable(knownRuns, observationState.state),
                            activeResponse = observedMessageUiState(observationState),
                            isReconciliationInProgress = !application.run.isActive(),
                            isStale = !application.run.isActive() || application.recoveryPersistenceFailed,
                        ),
                ),
        )
    return ReconciledObservationRelease(job = jobToCancel, observation = observationToClose)
}
