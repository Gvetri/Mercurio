package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.domain.ApprovalAnswerOutcome
import org.mercurio.client.feature.entry.domain.PendingControlKind
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.SessionId

private sealed interface ApprovalAction {
    data class AskConfirmation(
        val sessionId: SessionId,
        val prompt: PendingPromptUiState,
    ) : ApprovalAction

    data class Send(
        val sessionId: SessionId,
        val prompt: PendingPromptUiState,
        val choice: String,
    ) : ApprovalAction
}

/**
 * Approval: the request body is exactly `{request_id, execution_generation, choice}` and the
 * card offers exactly the advertised choices. The permanent `always` choice opens an inline
 * confirmation first; every other choice sends at once. A `409` marks the card stale.
 */
internal fun EntryStateHolder.answerApproval(
    promptId: String,
    choice: String,
) {
    when (val action = approvalAction(promptId, choice)) {
        null -> Unit
        is ApprovalAction.AskConfirmation -> {
            rememberPrompt(action.sessionId, action.prompt.copy(permanentAllowConfirmationOpen = true))
            applyPromptSnapshot(action.sessionId)
        }
        is ApprovalAction.Send -> beginApprovalSend(action.sessionId, action.prompt, action.choice)
    }
}

private fun EntryStateHolder.approvalAction(
    promptId: String,
    choice: String,
): ApprovalAction? =
    findPrompt(promptId)?.let { (sessionId, prompt) ->
        val canAnswer =
            runControl.approval &&
                prompt.control.kind == PendingControlKind.APPROVAL &&
                !prompt.sending &&
                !prompt.stale &&
                choice in prompt.control.choices
        when {
            !canAnswer -> null
            choice == PERMANENT_ALLOW_CHOICE && !prompt.permanentAllowConfirmationOpen ->
                ApprovalAction.AskConfirmation(sessionId, prompt)
            else -> ApprovalAction.Send(sessionId, prompt, choice)
        }
    }

private fun EntryStateHolder.beginApprovalSend(
    sessionId: SessionId,
    prompt: PendingPromptUiState,
    choice: String,
) {
    val runId = mutableUiState.value.sessionList?.openedSession?.latestRun?.id ?: return
    rememberPrompt(sessionId, prompt.copy(sending = true, permanentAllowConfirmationOpen = false))
    applyPromptSnapshot(sessionId)
    val context =
        RunControlRequestContext(
            sessionId = sessionId,
            runId = runId,
            prompt = prompt,
            expectedConnectionGeneration = connectionGeneration,
            expectedSessionGeneration = sessionRequestGeneration,
        )
    scope.launch {
        val outcome = sendApproval(runId, prompt, choice)
        applyStateChange { applyApprovalOutcome(context, outcome) }
    }
}

private suspend fun EntryStateHolder.sendApproval(
    runId: RunId,
    prompt: PendingPromptUiState,
    choice: String,
): ApprovalAnswerOutcome? {
    val gateway = runGateway ?: return null
    return try {
        gateway.answerApproval(
            runId = runId,
            promptId = prompt.promptId,
            executionGeneration = prompt.control.executionGeneration,
            choice = choice,
        )
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }
}

private fun EntryStateHolder.applyApprovalOutcome(
    context: RunControlRequestContext,
    outcome: ApprovalAnswerOutcome?,
) {
    if (!isCurrentRunControlRequest(context.expectedConnectionGeneration, context.expectedSessionGeneration)) {
        releasePrompt(context.sessionId, context.prompt)
        return
    }
    when (outcome) {
        ApprovalAnswerOutcome.Resolved -> resolvePrompt(context)
        ApprovalAnswerOutcome.Stale -> settlePrompt(context.sessionId, context.prompt)
        ApprovalAnswerOutcome.Unsupported, null -> releasePrompt(context.sessionId, context.prompt)
    }
}

internal fun EntryStateHolder.closePermanentAllowConfirmation(promptId: String) {
    val (sessionId, prompt) = findPrompt(promptId) ?: return
    rememberPrompt(sessionId, prompt.copy(permanentAllowConfirmationOpen = false))
    applyPromptSnapshot(sessionId)
}
