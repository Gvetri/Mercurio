package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.PendingControlKind
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunPresentationState
import org.mercurio.client.feature.entry.domain.isTerminal
import org.mercurio.client.feature.entry.domain.toRunPresentationState

/** The run line under the transcript: state left, dim segment, one right segment. */
internal data class ChatRunLineState(
    val state: UiText,
    val dim: UiText?,
    val right: ChatRunRight,
    val active: Boolean,
    val error: Boolean,
)

/**
 * The run line for the current Session state. The state word is the one the design fixes:
 * `idle`, `sending`, `history · loading`, `cached · refreshing`, `cached · unavailable`,
 * `history · unavailable`, `checking`, `reconciling run state`, `run <id> · streaming|failed|stale`,
 * `run <id> · Stopping…`, and `run <id> · finished`.
 *
 * A pending prompt owns the line while it waits: `approval`, `clarification`, `sending answer`,
 * or `N pending`. Stop lives here, so the composer action never shares its coordinate.
 */
internal fun chatRunLineState(detail: SessionDetailState): ChatRunLineState {
    val state = detail.content
    val runId = state.activeRunId() ?: state.latestRun?.id
    val gateway = ChatRunRight.Gateway(online = detail.chatGatewayOnline())
    return state.ownedRunLine(runId, gateway, detail.visiblePrompts())
        ?: state.historyLine(gateway)
}

/** The prompts the connected Gateway lets this client show, in arrival order. */
internal fun SessionDetailState.visiblePrompts(): List<PendingPromptUiState> =
    content.pendingPrompts.filter { prompt ->
        when (prompt.control.kind) {
            PendingControlKind.APPROVAL -> runControl.approval
            PendingControlKind.CLARIFY -> runControl.clarify
        }
    }

private fun OpenSessionUiState.ownedRunLine(
    runId: RunId?,
    gateway: ChatRunRight.Gateway,
    prompts: List<PendingPromptUiState>,
): ChatRunLineState? =
    stopLine(runId, gateway)
        ?: promptLine(runId, prompts)
        ?: runStateLine(runId, gateway)

private fun OpenSessionUiState.stopLine(
    runId: RunId?,
    gateway: ChatRunRight.Gateway,
): ChatRunLineState? =
    when {
        isStopRequested && chatStreamingRun() -> stoppingRunLine(runId)
        stopSettled(runId) -> finishedRunLine(runId, gateway)
        else -> null
    }

private fun OpenSessionUiState.promptLine(
    runId: RunId?,
    prompts: List<PendingPromptUiState>,
): ChatRunLineState? {
    val activePrompts = prompts.filterNot(PendingPromptUiState::stale)
    return when {
        prompts.any(PendingPromptUiState::sending) ->
            promptStateLine(
                runId,
                R.string.chat_run_state_sending_answer,
                R.string.chat_run_state_sending_answer_unlabelled,
            )
        activePrompts.size > 1 -> pendingCountLine(runId, activePrompts.size)
        activePrompts.singleOrNull()?.control?.kind == PendingControlKind.APPROVAL ->
            promptStateLine(
                runId,
                R.string.chat_run_state_approval,
                R.string.chat_run_state_approval_unlabelled,
            )
        activePrompts.singleOrNull()?.control?.kind == PendingControlKind.CLARIFY ->
            promptStateLine(
                runId,
                R.string.chat_run_state_clarification,
                R.string.chat_run_state_clarification_unlabelled,
            )
        prompts.any(PendingPromptUiState::stale) && !chatStreamingRun() -> stalePromptLine(runId)
        else -> null
    }
}

private fun OpenSessionUiState.runStateLine(
    runId: RunId?,
    gateway: ChatRunRight.Gateway,
): ChatRunLineState? =
    when {
        unknownRunCheck == UnknownRunCheck.CHECKING -> checkingRunLine(gateway)
        lostSend != null -> lostSendRunLine(runId, gateway)
        isReconciliationInProgress -> reconcilingRunLine(gateway)
        chatStreamingRun() -> streamingRunLine(runId)
        isSending -> sendingRunLine(gateway)
        latestRunState == RunPresentationState.FAILED -> failedRunLine(runId, gateway)
        chatStaleRun() -> staleRunLine(runId)
        else -> null
    }

private fun OpenSessionUiState.stopSettled(runId: RunId?): Boolean =
    runId != null &&
        stoppedRunId == runId &&
        !chatStreamingRun() &&
        (latestRunState?.isTerminal() == true || latestRun?.status?.toRunPresentationState()?.isTerminal() == true)

private fun OpenSessionUiState.sendingRunLine(gateway: ChatRunRight.Gateway): ChatRunLineState =
    ChatRunLineState(
        UiText.Resource(R.string.chat_run_state_sending),
        uiText(R.string.chat_run_pending, chatPendingCount().coerceAtLeast(1)),
        gateway,
        active = true,
        error = false,
    )

private fun OpenSessionUiState.historyLine(gateway: ChatRunRight.Gateway): ChatRunLineState =
    when {
        isCached && chatRefreshFailed() ->
            ChatRunLineState(
                UiText.Resource(R.string.chat_run_state_cached_unavailable),
                null,
                ChatRunRight.Action(
                    UiText.Resource(R.string.chat_refresh),
                    EntryUiEvent.RefreshSessionsClicked,
                ),
                active = false,
                error = true,
            )
        isHistoryUnavailable() ->
            ChatRunLineState(
                UiText.Resource(R.string.chat_run_state_history_unavailable),
                null,
                ChatRunRight.Gateway(online = false),
                active = false,
                error = true,
            )
        isCached && isRefreshing ->
            ChatRunLineState(
                UiText.Resource(R.string.chat_run_state_cached_refreshing),
                null,
                gateway,
                active = false,
                error = false,
            )
        isRefreshing && chatMessageCount() == 0 ->
            ChatRunLineState(
                UiText.Resource(R.string.chat_run_state_history_loading),
                null,
                gateway,
                active = false,
                error = false,
            )
        else ->
            ChatRunLineState(
                UiText.Resource(R.string.chat_run_state_idle),
                uiText(R.string.chat_run_messages, chatMessageCount()),
                gateway,
                active = false,
                error = false,
            )
    }

private fun OpenSessionUiState.activeRunId(): RunId? =
    activeResponse?.runId
        ?: latestRun?.takeIf { chatStreamingRun() }?.id
