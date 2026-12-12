package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.SessionId

/**
 * The uncertain-send retry with the saved identity.
 *
 * When the Gateway advertises `runs_idempotency` and the uncertainty store still holds the
 * submitted identity, the retry resends that exact message with the same key before any Session
 * scan, so the Gateway replays the first admission instead of creating a second Run. A replayed
 * active Run is observed as the submitted Run; a replayed terminal failure is shown and offers a
 * fresh send with a new identity. Without the row, or without a stored identity, this returns
 * `false` and the retry keeps its reconcile-first behaviour.
 */
internal fun EntryStateHolder.retryUncertainSubmissionWithSavedIdentity(): Boolean {
    val retry = sameKeyRetry() ?: return false
    submitStateChange { resendUncertainSendWithSavedIdentity(retry) }
    return true
}

private fun EntryStateHolder.sameKeyRetry(): UncertainSendRetry? =
    mutableUiState.value.sessionList
        ?.openedSession
        ?.takeIf { session -> runsIdempotencyEnabled && session.hasUnresolvedSubmission }
        ?.let { session ->
            val key = pendingRunSubmissionKey(session.session.id)
            val attemptId = runSubmissionUncertaintyStore.attemptId(key)?.takeIf { it != LEGACY_ATTEMPT_ID }
            val input = uncertainSendDrafts[session.session.id]?.text ?: sessionDrafts[session.session.id]
            if (attemptId != null && input != null) {
                UncertainSendRetry(session.session.id, connectionGeneration, attemptId, input)
            } else {
                null
            }
        }

private fun EntryStateHolder.resendUncertainSendWithSavedIdentity(retry: UncertainSendRetry) {
    val current = mutableUiState.value.sessionList
    val opened = current?.openedSession?.takeIf { it.session.id == retry.sessionId }
    val canResend =
        runsIdempotencyEnabled &&
            connectionGeneration == retry.connectionGeneration &&
            opened?.hasUnresolvedSubmission == true
    if (canResend && current != null && opened != null) {
        clearUncertainSendForSameKeyRetry(retry.sessionId, retry.input, current, opened)
        launchRunSubmission(
            input = retry.input,
            recordDraft = true,
            retryAttemptId = retry.attemptId,
        )
    }
}

private fun EntryStateHolder.clearUncertainSendForSameKeyRetry(
    sessionId: SessionId,
    input: String,
    current: SessionListUiState,
    opened: OpenSessionUiState,
) {
    unresolvedSubmissionSessions.remove(sessionId)
    ambiguousSubmissionSessions.remove(sessionId)
    uncertainSubmissionRunIds.remove(sessionId)
    uncertainSubmissionAttemptIds.remove(sessionId)
    uncertainSendDrafts.remove(sessionId)
    pendingTimedOutSends.remove(sessionId)
    sessionSendErrors.remove(sessionId)
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession =
                        opened.copy(
                            composerText = input,
                            sendErrorCategory = null,
                            hasUnresolvedSubmission = false,
                            errorCategory = null,
                            isStale = false,
                        ),
                ),
        )
}

private data class UncertainSendRetry(
    val sessionId: SessionId,
    val connectionGeneration: Long,
    val attemptId: String,
    val input: String,
)
