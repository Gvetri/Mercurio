package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.RunPresentationState

/** What the one composer action does right now: a new turn, or a note into the live Run. */
internal enum class ChatComposerAction {
    SEND,
    STEER,
}

/** The composer's enabled state, its stated reason, and whether the action can run. */
internal data class ChatComposerState(
    val fieldEnabled: Boolean,
    val sendEnabled: Boolean,
    val reason: UiText?,
    /** Steering is the default while a Run is live; there is no toggle. */
    val action: ChatComposerAction = ChatComposerAction.SEND,
)

/**
 * The composer's contract in one place: a disabled field always states why, and the action
 * is never `[ stop ]`. Stop belongs to the run line, so the two actions never share a slot.
 */
internal fun chatComposerState(detail: SessionDetailState): ChatComposerState {
    val state = detail.content
    val fieldEnabled = state.chatFieldEnabled()
    val steering = state.chatStreamingRun()
    val sendEnabled =
        fieldEnabled &&
            state.composerText.isNotBlank() &&
            !state.blocksRunSubmission() &&
            if (steering) {
                state.pendingSteer() == null
            } else {
                chatCanSubmit(detail)
            }
    return ChatComposerState(
        fieldEnabled = fieldEnabled,
        sendEnabled = sendEnabled,
        reason = state.chatComposerReason(),
        action = if (steering) ChatComposerAction.STEER else ChatComposerAction.SEND,
    )
}

/** The first fetch has not answered yet, so there is nothing to send against. */
internal fun OpenSessionUiState.chatLoadingFirstHistory(): Boolean = isRefreshing && chatMessageCount() == 0

private fun OpenSessionUiState.chatFieldEnabled(): Boolean =
    !isSending &&
        !isReconciliationInProgress &&
        unknownRunCheck != UnknownRunCheck.CHECKING &&
        !chatLoadingFirstHistory() &&
        !chatStaleRun()

private fun OpenSessionUiState.chatComposerReason(): UiText? = steerWaitReason() ?: submissionBlockReason()

private fun OpenSessionUiState.submissionBlockReason(): UiText? = submissionBusyReason() ?: submissionStateReason()

private fun OpenSessionUiState.submissionBusyReason(): UiText? =
    when {
        isSending -> UiText.Resource(R.string.chat_reason_waiting_accept)
        isReconciliationInProgress -> UiText.Resource(R.string.chat_reason_reconciling)
        unknownRunCheck == UnknownRunCheck.CHECKING -> UiText.Resource(R.string.chat_reason_reconciling)
        chatLoadingFirstHistory() -> UiText.Resource(R.string.chat_reason_history_loading)
        isRefreshing -> UiText.Resource(R.string.chat_reason_refreshing)
        else -> null
    }

private fun OpenSessionUiState.submissionStateReason(): UiText? =
    when {
        latestRunState == RunPresentationState.UNCERTAIN && lostSend == null ->
            UiText.Resource(R.string.chat_reason_stale_run)
        chatStaleRun() -> UiText.Resource(R.string.chat_reason_stale_run)
        sendErrorCategory != null -> UiText.Resource(sendErrorCategory.messageRes)
        hasUnresolvedSubmission -> UiText.Resource(R.string.chat_reason_stale_run)
        else -> null
    }

private fun OpenSessionUiState.steerWaitReason(): UiText? =
    if (pendingSteer() == null) null else UiText.Resource(R.string.chat_reason_steer_queued)
