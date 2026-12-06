package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.SessionId

/** The one prompt request that produced an answer, and the generations it was made under. */
internal data class RunControlRequestContext(
    val sessionId: SessionId,
    val runId: RunId,
    val prompt: PendingPromptUiState,
    val expectedConnectionGeneration: Long,
    val expectedSessionGeneration: Long,
)

internal fun EntryStateHolder.isCurrentRunControlRequest(
    expectedConnectionGeneration: Long,
    expectedSessionGeneration: Long,
): Boolean =
    connectionGeneration == expectedConnectionGeneration &&
        sessionRequestGeneration == expectedSessionGeneration

internal fun EntryStateHolder.findPrompt(promptId: String): Pair<SessionId, PendingPromptUiState>? {
    val opened = mutableUiState.value.sessionList?.openedSession
    val prompt = opened?.pendingPrompts?.lastOrNull { candidate -> candidate.promptId == promptId }
    return if (opened != null && prompt != null) opened.session.id to prompt else null
}

/** A resolved answer drops its own card, then re-reads the status for the next pending prompt. */
internal fun EntryStateHolder.resolvePrompt(context: RunControlRequestContext) {
    forgetPrompt(context.sessionId, context.prompt.promptId)
    removePendingControl(context.sessionId, context.runId, context.prompt.promptId)
    applyPromptSnapshot(context.sessionId)
    scope.launch {
        refreshRunControlState(
            sessionId = context.sessionId,
            runId = context.runId,
            expectedConnectionGeneration = connectionGeneration,
            expectedSessionGeneration = sessionRequestGeneration,
        )
    }
}

/** A stale answer keeps the card and labels it stale, so the reader can refresh instead. */
internal fun EntryStateHolder.settlePrompt(
    sessionId: SessionId,
    prompt: PendingPromptUiState,
) {
    rememberPrompt(sessionId, prompt.copy(sending = false, stale = true))
    applyPromptSnapshot(sessionId)
}

/** An unsupported or failed answer re-enables the card without changing its state word. */
internal fun EntryStateHolder.releasePrompt(
    sessionId: SessionId,
    prompt: PendingPromptUiState,
) {
    rememberPrompt(sessionId, prompt.copy(sending = false))
    applyPromptSnapshot(sessionId)
}
