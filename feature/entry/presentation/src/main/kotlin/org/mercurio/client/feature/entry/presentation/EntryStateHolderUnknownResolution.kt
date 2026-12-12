package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.application.ResolveUnknownRun
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunGatewayPort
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
    val gateway =
        beginUnknownRunCheck(sessionId, run, requestConnectionGeneration, requestSessionGeneration)
            ?: return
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

private fun EntryStateHolder.beginUnknownRunCheck(
    sessionId: SessionId,
    run: Run,
    requestConnectionGeneration: Long,
    requestSessionGeneration: Long,
): RunGatewayPort? {
    val attemptKey = sessionId to run.id
    val identityKnown =
        run.status == UNKNOWN_RUN_STATUS &&
            run.admissionId != null &&
            run.executionGeneration != null
    val connectionCurrent =
        connectionGeneration == requestConnectionGeneration &&
            sessionRequestGeneration == requestSessionGeneration
    val notAttempted = unknownResolutionAttempts[attemptKey] != connectionGeneration
    val eligible = identityKnown && connectionCurrent && notAttempted
    val gateway =
        runGateway?.takeIf {
            runControl.unknownResolution && eligible
        }
    if (gateway != null) {
        unknownResolutionAttempts[attemptKey] = connectionGeneration
    }
    return gateway
}

private fun EntryStateHolder.applyUnknownRunCheck(
    sessionId: SessionId,
    check: UnknownRunCheck?,
    requestConnectionGeneration: Long,
) {
    val current = mutableUiState.value.sessionList
    val opened =
        current?.openedSession?.takeIf {
            connectionGeneration == requestConnectionGeneration &&
                it.session.id == sessionId &&
                it.unknownRunCheck != check
        }
    if (current == null || opened == null) return
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession = opened.copy(unknownRunCheck = check),
                ),
        )
}
