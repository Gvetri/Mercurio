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
        is RunResolutionOutcome.Closed -> settleLostSend(sessionId, run, requestConnectionGeneration)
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
                    openedSession =
                        opened.copy(
                            unknownRunCheck = check,
                            lostSend = opened.lostSend.takeIf { check == UnknownRunCheck.CLOSED },
                        ),
                ),
        )
}

/**
 * Settles the closed check's turn in one state change: the failed text goes back into an empty
 * composer, a composer that holds other text keeps it, and the failed text waits behind the
 * notice's one control. The close releases the saved send identity, so the next send is admitted
 * as a new request. A close whose failed text the client cannot name keeps the uncertainty
 * surface: the notice never promises a text it does not hold.
 */
internal suspend fun EntryStateHolder.settleLostSend(
    sessionId: SessionId,
    run: Run,
    requestConnectionGeneration: Long,
) {
    applyStateChange {
        if (connectionGeneration != requestConnectionGeneration) return@applyStateChange
        val (current, opened) = openedSessionFor(sessionId) ?: return@applyStateChange
        val failedText = lostSendText(opened, sessionId, run)
        if (failedText.isEmpty()) {
            applyUnknownRunCheck(sessionId, UnknownRunCheck.CLOSED, requestConnectionGeneration)
            return@applyStateChange
        }
        runSubmissionUncertaintyStore.remove(pendingRunSubmissionKey(sessionId), attemptId = null)
        clearClosedSendUncertainty(sessionId, run.id)
        val restore = opened.composerText.isEmpty()
        if (restore) {
            sessionDrafts[sessionId] = failedText
            sessionDraftRevisions.merge(sessionId, 1L, Long::plus)
            sessionDraftStore.write(sessionDraftKey(sessionId), failedText)
        }
        mutableUiState.value =
            mutableUiState.value.copy(
                sessionList =
                    current.copy(
                        openedSession =
                            opened.copy(
                                composerText = if (restore) failedText else opened.composerText,
                                unknownRunCheck = UnknownRunCheck.CLOSED,
                                lostSend = ChatLostSendState(run.id, failedText),
                                hasUnresolvedSubmission = false,
                                sendErrorCategory = null,
                                errorCategory = null,
                                activeResponse = null,
                                isStale = false,
                                isReconciliationInProgress = false,
                            ),
                    ),
            )
    }
}

private fun EntryStateHolder.lostSendText(
    opened: OpenSessionUiState,
    sessionId: SessionId,
    run: Run,
): String =
    (
        originalRunInput(opened, run.id)
            ?: uncertainSendDrafts[sessionId]?.text?.takeIf(String::isNotBlank)
    ).orEmpty()

private fun EntryStateHolder.clearClosedSendUncertainty(
    sessionId: SessionId,
    runId: RunId,
) {
    unresolvedSubmissionSessions.remove(sessionId)
    ambiguousSubmissionSessions.remove(sessionId)
    uncertainSubmissionRunIds.remove(sessionId)
    uncertainSubmissionAttemptIds.remove(sessionId)
    uncertainSendDrafts.remove(sessionId)
    pendingTimedOutSends.remove(sessionId)
    sessionSendErrors.remove(sessionId)
    forgetUnresolvedLocalRun(sessionId, runId)
}
