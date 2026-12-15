package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.PendingRunSubmissionKey
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.SessionId

internal fun EntryStateHolder.recoverySessionKey(
    sessionId: SessionId,
    connectionId: ConnectionId = connectionScopeId(),
): RecoverySessionKey = RecoverySessionKey(connectionId, sessionId)

internal fun EntryStateHolder.rememberUnresolvedSessionMutations(connectionId: ConnectionId = connectionScopeId()) {
    mutableUiState.value.sessionList?.sessionMutations?.forEach { (sessionId, mutation) ->
        val action = mutation.pendingAction ?: return@forEach
        unresolvedSessionMutations[RecoverySessionKey(connectionId, sessionId)] =
            mutation.copy(
                rename =
                    mutation.rename?.copy(
                        isSubmitting = false,
                        errorCategory = SessionRenameErrorCategory.GATEWAY_REQUEST_FAILED,
                    ),
                delete = mutation.delete?.copy(isSubmitting = false),
                pendingAction = null,
                errorCategory = SessionMutationErrorCategory.GATEWAY_REQUEST_FAILED,
                retryAction = action,
            )
    }
}

internal fun EntryStateHolder.restoreUnresolvedSessionMutations(
    mutations: Map<SessionId, SessionMutationUiState>,
): Map<SessionId, SessionMutationUiState> {
    val connectionId = connectionScopeId()
    return mutations +
        unresolvedSessionMutations
            .filterKeys { it.connectionId == connectionId }
            .mapKeys { (key, _) -> key.sessionId }
}

internal fun EntryStateHolder.retainSessionMutation(
    mutations: Map<SessionId, SessionMutationUiState>,
    sessionId: SessionId,
): Map<SessionId, SessionMutationUiState> {
    val retained = retainRenameDraft(mutations, sessionId)
    return unresolvedSessionMutations[recoverySessionKey(sessionId)]?.let { mutation ->
        retained + (sessionId to mutation)
    } ?: retained
}

internal fun EntryStateHolder.pendingRunSubmissionKey(
    sessionId: SessionId,
    connectionId: ConnectionId = connectionScopeId(),
): PendingRunSubmissionKey = PendingRunSubmissionKey(connectionId, sessionId)

internal fun EntryStateHolder.forgetPendingRecoveryEntry(
    connectionId: ConnectionId?,
    entry: RunRecoveryEntry,
) {
    if (connectionId == null) return
    pendingDisconnectedRecoveryEntries.computeIfPresent(connectionId) { _, entries ->
        entries.remove(entry)
        entries.takeIf(Collection<RunRecoveryEntry>::isNotEmpty)
    }
}

internal fun EntryStateHolder.forgetUnresolvedLocalRun(
    sessionId: SessionId,
    runId: RunId,
) {
    val key = recoverySessionKey(sessionId)
    unresolvedLocalRunIds[key]?.remove(runId)
    unresolvedLocalRunAttempts[key]?.remove(runId)
    if (unresolvedLocalRunIds[key].isNullOrEmpty()) {
        unresolvedLocalRunIds.remove(key)
    }
    if (unresolvedLocalRunAttempts[key].isNullOrEmpty()) {
        unresolvedLocalRunAttempts.remove(key)
    }
}

internal fun EntryStateHolder.rememberUnresolvedLocalRun(
    connectionId: ConnectionId,
    sessionId: SessionId,
    runId: RunId,
    attemptId: String,
) {
    val key = RecoverySessionKey(connectionId, sessionId)
    unresolvedLocalRunIds.getOrPut(key, ::mutableSetOf).add(runId)
    unresolvedLocalRunAttempts.getOrPut(key, ::mutableMapOf)[runId] = attemptId
}

internal fun EntryStateHolder.markPendingCreateStarted(
    key: RecoverySessionKey,
    pendingCreate: PendingCreateState,
    expectedConnectionGeneration: Long,
): Boolean =
    run {
        if (
            connectionGeneration != expectedConnectionGeneration ||
            pendingCreateSessions[key] != pendingCreate
        ) {
            false
        } else {
            pendingCreateStarted += key
            true
        }
    }

internal fun EntryStateHolder.forgetPendingCreate(
    key: RecoverySessionKey,
    pendingCreate: PendingCreateState,
) {
    if (pendingCreateSessions[key] == pendingCreate) {
        pendingCreateSessions.remove(key)
        pendingCreateStarted.remove(key)
    }
}
