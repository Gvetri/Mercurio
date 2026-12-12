package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.application.ResolveUnknownRun
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunResolutionOutcome
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.UNKNOWN_RUN_STATUS

/**
 * Settles one unknown Run with a single resolve-unknown check when the Gateway advertises the
 * `run_unknown_resolution` row. The row's absence, a Run without the exact identity, or an
 * already-checked Run on this connection leaves today's uncertainty notice in place: a failed
 * check is never re-entered until a new connection, an app open, or a user retry re-arms it.
 */
internal suspend fun EntryStateHolder.settleUnknownRunOnce(
    sessionId: SessionId,
    run: Run,
    requestConnectionGeneration: Long,
    requestSessionGeneration: Long,
) {
    if (
        !runControl.unknownResolution ||
        run.status != UNKNOWN_RUN_STATUS ||
        run.admissionId == null ||
        run.executionGeneration == null ||
        connectionGeneration != requestConnectionGeneration ||
        sessionRequestGeneration != requestSessionGeneration
    ) {
        return
    }
    val attemptKey = sessionId to run.id
    if (unknownResolutionAttempts[attemptKey] == connectionGeneration) {
        return
    }
    val gateway = runGateway ?: return
    unknownResolutionAttempts[attemptKey] = connectionGeneration
    submitStateChange { applyUnknownRunCheck(sessionId, UnknownRunCheck.CHECKING, requestConnectionGeneration) }
    when (ResolveUnknownRun(gateway).execute(run)) {
        is RunResolutionOutcome.Recovered -> {
            submitStateChange { applyUnknownRunCheck(sessionId, null, requestConnectionGeneration) }
            val sessionGateway = sessionGateway ?: return
            reconcileRun(
                sessionId = sessionId,
                runId = run.id,
                requestConnectionGeneration = connectionGeneration,
                requestSessionGeneration = sessionRequestGeneration,
                sessionGateway = sessionGateway,
            )
        }
        is RunResolutionOutcome.Closed ->
            submitStateChange { applyUnknownRunCheck(sessionId, UnknownRunCheck.CLOSED, requestConnectionGeneration) }
        RunResolutionOutcome.Refused,
        RunResolutionOutcome.Unsupported,
        -> submitStateChange { applyUnknownRunCheck(sessionId, null, requestConnectionGeneration) }
    }
}

/** Records that the user asked for this Run again, so the next reconcile may check it once more. */
internal fun EntryStateHolder.rearmUnknownRunChecks(runId: RunId) {
    unknownResolutionAttempts.keys
        .filter { (_, attemptedRunId) -> attemptedRunId == runId }
        .forEach(unknownResolutionAttempts::remove)
}

private fun EntryStateHolder.applyUnknownRunCheck(
    sessionId: SessionId,
    check: UnknownRunCheck?,
    requestConnectionGeneration: Long,
) {
    if (connectionGeneration != requestConnectionGeneration) return
    val current = mutableUiState.value.sessionList ?: return
    val opened = current.openedSession?.takeIf { it.session.id == sessionId } ?: return
    if (opened.unknownRunCheck == check) return
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession = opened.copy(unknownRunCheck = check),
                ),
        )
}
