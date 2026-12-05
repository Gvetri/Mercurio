package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.domain.ApprovalAnswerResult
import org.mercurio.client.feature.entry.domain.PendingControl
import org.mercurio.client.feature.entry.domain.Run

internal fun EntryStateHolder.toggleClarificationChoice(
    promptId: String,
    choice: String,
) {
    val current = mutableUiState.value.sessionList
    val opened = current?.openedSession
    if (current == null || opened == null) return
    val control =
        opened.latestRun
            ?.pendingControls
            ?.firstOrNull { pending -> pending.promptId == promptId } as? PendingControl.Clarification
    if (!runControl.clarify || control == null) return
    val currentSelection = opened.clarificationSelections[promptId].orEmpty()
    val nextSelection =
        when {
            !control.multiSelect -> setOf(choice)
            choice in currentSelection -> currentSelection - choice
            else -> currentSelection + choice
        }
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession =
                        opened.copy(
                            clarificationSelections = opened.clarificationSelections + (promptId to nextSelection),
                        ),
                ),
        )
}

internal suspend fun EntryStateHolder.submitClarification(
    requestId: String,
    executionGeneration: Int,
) {
    val opened = mutableUiState.value.sessionList?.openedSession ?: return
    opened.latestRun?.let { run ->
        val control =
            run.pendingControls.firstOrNull { pending ->
                pending.promptId == requestId
            } as? PendingControl.Clarification
        val answer = control?.let { clarificationAnswer(opened, requestId, it) }
        if (canSubmitClarification(control, answer, opened.pendingControlPhases[requestId])) {
            applyStateChange { applyPendingControlPhase(requestId, PendingControlPhase.Sending) }
            scope.launch {
                sendClarificationAnswer(run, requestId, executionGeneration, answer.orEmpty())
            }
        }
    }
}

private fun EntryStateHolder.canSubmitClarification(
    control: PendingControl.Clarification?,
    answer: String?,
    phase: PendingControlPhase?,
): Boolean =
    runControl.clarify &&
        control != null &&
        !answer.isNullOrBlank() &&
        (phase == null || phase == PendingControlPhase.Idle)

private suspend fun EntryStateHolder.sendClarificationAnswer(
    run: Run,
    requestId: String,
    executionGeneration: Int,
    answer: String,
) {
    val gateway = runGateway ?: return
    val result =
        try {
            gateway.answerClarification(
                runId = run.id,
                requestId = requestId,
                executionGeneration = executionGeneration,
                answer = answer,
            )
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    applyStateChange { applyPendingControlPhase(requestId, result.approvalPhase()) }
    if (result is ApprovalAnswerResult.Resolved || result is ApprovalAnswerResult.Stale) {
        refreshPendingControls(run.sessionId, run.id)
    }
}

private fun clarificationAnswer(
    opened: OpenSessionUiState,
    requestId: String,
    control: PendingControl.Clarification,
): String? {
    val selection = opened.clarificationSelections[requestId].orEmpty()
    return if (control.multiSelect) selection.joinToString(",") else selection.firstOrNull()
}
