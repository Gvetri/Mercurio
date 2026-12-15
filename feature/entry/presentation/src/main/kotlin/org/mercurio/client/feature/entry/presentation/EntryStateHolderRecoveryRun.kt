package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.application.ReconcileRun
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.PendingRunSubmissionKey
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunEventStateTransition
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.RunSubmissionUncertaintySnapshot
import org.mercurio.client.feature.entry.domain.isActive
import java.util.concurrent.ConcurrentHashMap

internal suspend fun EntryStateHolder.recoverRun(
    entry: RunRecoveryEntry,
    context: RecoveryRunContext,
): Run? {
    val reconciliation =
        try {
            ReconcileRun(context.runGateway, context.sessionGateway).execute(entry.runId, entry.sessionId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return null
        }
    applyAuthoritativeRunReconciliation(
        request =
            AuthoritativeReconciliationRequest(
                sessionId = entry.sessionId,
                connectionGeneration = context.connectionGeneration,
                sessionGeneration = context.sessionGeneration,
                historyGeneration = context.historyGeneration,
                updateVisibleUi = context.updateVisibleUi,
            ),
        reconciliation = reconciliation,
    )
    return reconciliation.run
}

internal suspend fun EntryStateHolder.rememberRecoveredRun(
    entry: RunRecoveryEntry,
    run: Run,
    updateVisibleState: Boolean = true,
) {
    val pendingKey = pendingRunSubmissionKey(entry.sessionId)
    val uncertaintySnapshot = runSubmissionUncertaintyStore.snapshot(pendingKey)
    if (uncertaintySnapshot != null && entry.runId !in uncertaintySnapshot.knownRunIds) {
        reconcileRecoveredSubmission(entry, pendingKey, uncertaintySnapshot)
    }
    sessionRuns[entry.sessionId] =
        mergeRuns(sessionRuns[entry.sessionId].orEmpty(), listOf(run))
    val previous = observationStateFor(entry.sessionId, entry.runId)
    val state =
        if (run.isActive()) {
            val initial = RunEventStateTransition.initial(run)
            previous?.let {
                initial.copy(
                    responseText = it.responseText,
                    processedEventIds = it.processedEventIds,
                )
            } ?: initial
        } else {
            uncertainObservationState(run, previous)
        }
    rememberObservationState(state)
    if (updateVisibleState) updateVisibleRunState(entry.sessionId)
}

private suspend fun EntryStateHolder.reconcileRecoveredSubmission(
    entry: RunRecoveryEntry,
    pendingKey: PendingRunSubmissionKey,
    uncertaintySnapshot: RunSubmissionUncertaintySnapshot,
) {
    val currentAttemptId = uncertainSubmissionAttemptIds[entry.sessionId] ?: uncertaintySnapshot.attemptId
    if (uncertaintySnapshot.attemptId == currentAttemptId && uncertaintySnapshot.boundRunId == entry.runId) {
        uncertainSubmissionRunIds[entry.sessionId] = entry.runId
        uncertainSubmissionAttemptIds[entry.sessionId] = uncertaintySnapshot.attemptId
    } else {
        if (uncertainSubmissionRunIds[entry.sessionId] == entry.runId) {
            uncertainSubmissionRunIds.remove(entry.sessionId)
            uncertainSubmissionAttemptIds.remove(entry.sessionId)
        }
        unresolvedSubmissionSessions += entry.sessionId
        ambiguousSubmissionSessions += entry.sessionId
        runCatchingSuspend {
            runSubmissionUncertaintyStore.markAmbiguous(
                pendingKey,
                uncertaintySnapshot.attemptId,
            )
        }
    }
}

internal suspend fun EntryStateHolder.persistDisconnectedRecoveryEntry(
    connectionId: ConnectionId,
    entry: RunRecoveryEntry,
): Boolean {
    val persisted = persistOrQueueRecoveryEntry(connectionId, entry)
    if (persisted) {
        val reconcileNow =
            run {
                mutableUiState.value.isConnected &&
                    connectionScopeOrNull() == connectionId &&
                    sessionGateway != null &&
                    runGateway != null
            }
        if (!reconcileNow) {
            pendingDisconnectedRecoveryEntries
                .computeIfAbsent(connectionId) { ConcurrentHashMap.newKeySet() }
                .add(entry)
        }
        reconcilePersistedRecoveryEntryIfConnected(connectionId, entry)
    }
    return persisted
}

internal suspend fun EntryStateHolder.reconcilePersistedRecoveryEntryIfConnected(
    connectionId: ConnectionId,
    entry: RunRecoveryEntry,
) {
    val (recoveryContext, claim) = claimPersistedRecoveryRun(connectionId, entry) ?: return
    val job = beginRecoveryJob(connectionId, entry, recoveryContext, claim) ?: return
    job.start()
}

internal fun EntryStateHolder.claimPersistedRecoveryRun(
    connectionId: ConnectionId,
    entry: RunRecoveryEntry,
): Pair<RecoveryRunContext, RecoveryClaim>? =
    recoveryRunContextFor(connectionId, entry)?.let { recoveryContext ->
        claimRecoveryEntryForRun(connectionId, entry, recoveryContext.connectionGeneration)?.let { claim ->
            recoveryContext to claim
        }
    }

internal fun EntryStateHolder.recoveryRunContextFor(
    connectionId: ConnectionId,
    entry: RunRecoveryEntry,
): RecoveryRunContext? =
    run {
        val currentSessionGateway = sessionGateway
        val currentRunGateway = runGateway
        if (
            !mutableUiState.value.isConnected ||
            connectionScopeOrNull() != connectionId
        ) {
            null
        } else if (currentSessionGateway == null || currentRunGateway == null) {
            null
        } else {
            val opened =
                mutableUiState.value.sessionList?.openedSession?.takeIf { it.session.id == entry.sessionId }
            RecoveryRunContext(
                sessionGateway = currentSessionGateway,
                runGateway = currentRunGateway,
                connectionGeneration = connectionGeneration,
                historyGeneration = authoritativeSessionHistoryGenerations[entry.sessionId] ?: 0L,
                sessionGeneration = opened?.let { sessionRequestGeneration },
                updateVisibleUi = opened != null,
            )
        }
    }

internal fun EntryStateHolder.claimRecoveryEntryForRun(
    connectionId: ConnectionId,
    entry: RunRecoveryEntry,
    requestConnectionGeneration: Long,
): RecoveryClaim? =
    run {
        if (
            connectionGeneration != requestConnectionGeneration ||
            connectionScopeOrNull() != connectionId
        ) {
            null
        } else {
            claimRecoveryEntry(connectionId, entry, requestConnectionGeneration)
        }
    }

internal suspend fun EntryStateHolder.beginRecoveryJob(
    connectionId: ConnectionId,
    entry: RunRecoveryEntry,
    recoveryContext: RecoveryRunContext,
    claim: RecoveryClaim,
): Job? =
    run {
        if (
            connectionGeneration != recoveryContext.connectionGeneration ||
            connectionScopeOrNull() != connectionId ||
            recoveryClaims[claim.key] != claim
        ) {
            return@run null
        }
        rememberRecoveredRun(
            entry = entry,
            run = Run(entry.runId, entry.sessionId, RECOVERY_PENDING_STATUS),
            updateVisibleState = false,
        )
        connectionRecoverySessionCounts.compute(entry.sessionId) { _, count ->
            if (count == null) {
                connectionRecoveryFailedSessions.remove(entry.sessionId)
            }
            (count ?: 0) + 1
        }
        if (recoveryContext.updateVisibleUi) {
            markRecoveryUiRefreshing(entry, recoveryContext)
        }
        val job = startRecoveryObservationJob(entry, recoveryContext, claim)
        connectionRecoveryJobs += job
        job
    }

internal fun EntryStateHolder.markRecoveryUiRefreshing(
    entry: RunRecoveryEntry,
    recoveryContext: RecoveryRunContext,
) {
    submitStateChange {
        if (connectionGeneration != recoveryContext.connectionGeneration) return@submitStateChange
        val (current, opened) = openedSessionFor(entry.sessionId) ?: return@submitStateChange
        mutableUiState.value =
            mutableUiState.value.copy(
                sessionList =
                    current.copy(
                        openedSession =
                            opened.copy(
                                isRefreshing = true,
                                isReconciliationInProgress = true,
                            ),
                    ),
            )
    }
}

internal fun EntryStateHolder.startRecoveryObservationJob(
    entry: RunRecoveryEntry,
    recoveryContext: RecoveryRunContext,
    claim: RecoveryClaim,
): Job {
    lateinit var job: Job
    job =
        scope.launch(start = CoroutineStart.LAZY) {
            var recoveryFinished = false
            var recoveryCompleted = false
            try {
                val recoveredRun =
                    recoverRun(
                        entry = entry,
                        context = recoveryContext,
                    )
                recoveryFinished = true
                recoveryCompleted = recoveredRun != null
                recoveredRun?.takeIf(Run::isActive)?.let { run ->
                    startRunObservation(
                        sessionId = entry.sessionId,
                        run = run,
                        expectedConnectionGeneration = recoveryContext.connectionGeneration,
                        expectedSessionGeneration = recoveryContext.sessionGeneration,
                        expectedHistoryGeneration = recoveryContext.historyGeneration,
                    )
                }
            } finally {
                if (
                    connectionGeneration == recoveryContext.connectionGeneration &&
                    releaseRecoveryClaim(claim)
                ) {
                    connectionRecoveryJobs.remove(job)
                    recoveryReconciledRunIds.remove(entry.runId)
                    if (recoveryFinished) {
                        recoveryHandledEntries += claim.key
                    }
                    if (!recoveryCompleted) {
                        connectionRecoveryFailedSessions += entry.sessionId
                    }
                    releaseRecoverySessionCount(entry, recoveryContext)
                }
            }
        }
    return job
}
