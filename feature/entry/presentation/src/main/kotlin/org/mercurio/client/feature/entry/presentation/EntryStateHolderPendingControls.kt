package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.domain.ApprovalAnswerResult
import org.mercurio.client.feature.entry.domain.PendingControl
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.SessionId

internal fun EntryStateHolder.refreshPendingControls(
    sessionId: SessionId,
    runId: RunId,
) {
    val requestConnectionGeneration = connectionGeneration
    val requestSessionGeneration = sessionRequestGeneration
    scope.launch {
        val gateway = runGateway ?: return@launch
        val status = readRunStatus(gateway, runId) ?: return@launch
        applyStateChange {
            if (
                connectionGeneration != requestConnectionGeneration ||
                sessionRequestGeneration != requestSessionGeneration ||
                mutableUiState.value.sessionList?.openedSession?.session?.id != sessionId
            ) {
                return@applyStateChange
            }
            mergeStoredRun(sessionId, status)
            updateVisibleRunState(sessionId)
        }
    }
}

internal suspend fun EntryStateHolder.answerApproval(
    requestId: String,
    executionGeneration: Int,
    choice: String,
) {
    val opened = mutableUiState.value.sessionList?.openedSession
    val run = opened?.latestRun
    if (opened == null || run == null) return
    if (!canAnswerApproval(run, requestId, opened.pendingControlPhases[requestId])) return
    applyStateChange { applyPendingControlPhase(requestId, PendingControlPhase.Sending) }
    scope.launch {
        sendApprovalAnswer(run, requestId, executionGeneration, choice)
    }
}

private fun EntryStateHolder.canAnswerApproval(
    run: Run,
    requestId: String,
    phase: PendingControlPhase?,
): Boolean =
    runControl.approval &&
        (phase == null || phase == PendingControlPhase.Idle) &&
        run.pendingControls.any { control -> control.promptId == requestId && control is PendingControl.Approval }

private suspend fun EntryStateHolder.sendApprovalAnswer(
    run: Run,
    requestId: String,
    executionGeneration: Int,
    choice: String,
) {
    val gateway = runGateway ?: return
    val result =
        try {
            gateway.answerApproval(
                runId = run.id,
                requestId = requestId,
                executionGeneration = executionGeneration,
                choice = choice,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    applyStateChange { applyPendingControlPhase(requestId, result.approvalPhase()) }
    if (result is ApprovalAnswerResult.Resolved || result is ApprovalAnswerResult.Stale) {
        refreshPendingControls(run.sessionId, run.id)
    }
}

internal fun ApprovalAnswerResult?.approvalPhase(): PendingControlPhase =
    when (this) {
        ApprovalAnswerResult.Resolved -> PendingControlPhase.Resolved
        ApprovalAnswerResult.Stale -> PendingControlPhase.Stale
        ApprovalAnswerResult.Unsupported, null -> PendingControlPhase.Idle
    }

internal fun EntryStateHolder.applyPendingControlPhase(
    promptId: String,
    phase: PendingControlPhase,
) {
    val current = mutableUiState.value.sessionList ?: return
    val opened = current.openedSession ?: return
    val phases =
        if (phase == PendingControlPhase.Idle) {
            opened.pendingControlPhases - promptId
        } else {
            opened.pendingControlPhases + (promptId to phase)
        }
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession = opened.copy(pendingControlPhases = phases),
                ),
        )
}

internal suspend fun readRunStatus(
    gateway: RunGatewayPort,
    runId: RunId,
): Run? =
    try {
        gateway.getRunStatus(runId)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }
