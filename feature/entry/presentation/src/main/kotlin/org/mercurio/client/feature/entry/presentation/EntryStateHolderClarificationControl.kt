package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.domain.ClarificationAnswerOutcome
import org.mercurio.client.feature.entry.domain.PendingControlKind
import org.mercurio.client.feature.entry.domain.RunId

private data class ClarificationSend(
    val context: RunControlRequestContext,
    val answer: String,
)

/**
 * Clarification: the card is drawn only when the Gateway advertises the `run_clarify` row.
 * Confirm sends the selected labels, a multi-select answer joins them the way the Gateway's
 * own text coercion reads them, and Skip sends the documented empty answer.
 */
internal fun EntryStateHolder.answerClarification(
    promptId: String,
    skip: Boolean,
) {
    val send = clarificationAction(promptId, skip) ?: return
    beginClarificationSend(send)
}

private fun EntryStateHolder.clarificationAction(
    promptId: String,
    skip: Boolean,
): ClarificationSend? =
    findPrompt(promptId)?.let { (sessionId, prompt) ->
        val runId = mutableUiState.value.sessionList?.openedSession?.latestRun?.id
        val canAnswer =
            runControl.clarify &&
                prompt.control.kind == PendingControlKind.CLARIFY &&
                !prompt.sending &&
                !prompt.stale &&
                (skip || prompt.confirmedChoices.isNotEmpty())
        if (!canAnswer || runId == null) {
            null
        } else {
            ClarificationSend(
                context =
                    RunControlRequestContext(
                        sessionId = sessionId,
                        runId = runId,
                        prompt = prompt,
                        expectedConnectionGeneration = connectionGeneration,
                        expectedSessionGeneration = sessionRequestGeneration,
                    ),
                answer = if (skip) "" else prompt.confirmedChoices.joinToString(SEPARATOR),
            )
        }
    }

private fun EntryStateHolder.beginClarificationSend(send: ClarificationSend) {
    val context = send.context
    rememberPrompt(context.sessionId, context.prompt.copy(sending = true))
    applyPromptSnapshot(context.sessionId)
    scope.launch {
        val outcome = sendClarification(context.runId, context.prompt, send.answer)
        applyStateChange { applyClarificationOutcome(context, outcome) }
    }
}

private suspend fun EntryStateHolder.sendClarification(
    runId: RunId,
    prompt: PendingPromptUiState,
    answer: String,
): ClarificationAnswerOutcome? {
    val gateway = runGateway ?: return null
    return try {
        gateway.answerClarification(
            runId = runId,
            promptId = prompt.promptId,
            executionGeneration = prompt.control.executionGeneration,
            answer = answer,
        )
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }
}

private fun EntryStateHolder.applyClarificationOutcome(
    context: RunControlRequestContext,
    outcome: ClarificationAnswerOutcome?,
) {
    if (!isCurrentRunControlRequest(context.expectedConnectionGeneration, context.expectedSessionGeneration)) {
        releasePrompt(context.sessionId, context.prompt)
        return
    }
    when (outcome) {
        ClarificationAnswerOutcome.Resolved -> resolvePrompt(context)
        ClarificationAnswerOutcome.Stale -> settlePrompt(context.sessionId, context.prompt)
        ClarificationAnswerOutcome.Unsupported, null -> releasePrompt(context.sessionId, context.prompt)
    }
}

internal fun EntryStateHolder.toggleClarificationOption(
    promptId: String,
    option: String,
) {
    val (sessionId, prompt) = findPrompt(promptId) ?: return
    if (!canToggleClarification(prompt, option)) return
    rememberPrompt(sessionId, prompt.withSelection(option, prompt.control.multiSelect))
    applyPromptSnapshot(sessionId)
}

private fun EntryStateHolder.canToggleClarification(
    prompt: PendingPromptUiState,
    option: String,
): Boolean =
    runControl.clarify &&
        prompt.control.kind == PendingControlKind.CLARIFY &&
        !prompt.sending &&
        !prompt.stale &&
        option in prompt.control.choices

private const val SEPARATOR = ", "
