package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.RunId

/** The run line while the client reconciles the Run with the Gateway. */
internal fun reconcilingRunLine(gateway: ChatRunRight.Gateway): ChatRunLineState =
    ChatRunLineState(
        UiText.Resource(R.string.chat_run_state_reconciling),
        null,
        gateway,
        active = true,
        error = false,
    )

/** The run line while the single check of an unknown Run is in flight. */
internal fun checkingRunLine(gateway: ChatRunRight.Gateway): ChatRunLineState =
    ChatRunLineState(
        UiText.Resource(R.string.chat_run_state_checking),
        null,
        gateway,
        active = true,
        error = false,
    )

internal fun stoppingRunLine(runId: RunId?): ChatRunLineState =
    ChatRunLineState(
        state = runState(R.string.chat_run_state_stopping, R.string.chat_run_state_stopping_unlabelled, runId),
        dim = null,
        right =
            ChatRunRight.Action(
                UiText.Resource(R.string.chat_stop),
                EntryUiEvent.StopRunClicked,
                enabled = false,
            ),
        active = true,
        error = false,
    )

internal fun finishedRunLine(
    runId: RunId?,
    gateway: ChatRunRight.Gateway,
): ChatRunLineState =
    ChatRunLineState(
        runState(R.string.chat_run_state_finished, R.string.chat_run_state_finished_unlabelled, runId),
        null,
        gateway,
        active = false,
        error = false,
    )

internal fun promptStateLine(
    runId: RunId?,
    labelledRes: Int,
    unlabelledRes: Int,
): ChatRunLineState =
    ChatRunLineState(
        runState(labelledRes, unlabelledRes, runId),
        null,
        ChatRunRight.Action(UiText.Resource(R.string.chat_stop), EntryUiEvent.StopRunClicked),
        active = true,
        error = false,
    )

internal fun pendingCountLine(
    runId: RunId?,
    count: Int,
): ChatRunLineState =
    ChatRunLineState(
        state =
            if (runId == null) {
                uiText(R.string.chat_run_pending_prompts_unlabelled, count)
            } else {
                uiText(R.string.chat_run_pending_prompts, runId.value.take(CHAT_RUN_LABEL_LENGTH), count)
            },
        dim = null,
        right = ChatRunRight.Action(UiText.Resource(R.string.chat_stop), EntryUiEvent.StopRunClicked),
        active = true,
        error = false,
    )

internal fun stalePromptLine(runId: RunId?): ChatRunLineState =
    ChatRunLineState(
        runState(R.string.chat_run_state_stale, R.string.chat_run_state_stale_unlabelled, runId),
        null,
        ChatRunRight.Action(
            UiText.Resource(R.string.chat_refresh_history),
            EntryUiEvent.RefreshSessionsClicked,
        ),
        active = false,
        error = true,
    )

internal fun streamingRunLine(runId: RunId?): ChatRunLineState =
    ChatRunLineState(
        state =
            runState(
                R.string.chat_run_state_streaming,
                R.string.chat_run_state_streaming_unlabelled,
                runId,
            ),
        dim = null,
        right = ChatRunRight.Action(UiText.Resource(R.string.chat_stop), EntryUiEvent.StopRunClicked),
        active = true,
        error = false,
    )

internal fun failedRunLine(
    runId: RunId?,
    gateway: ChatRunRight.Gateway,
): ChatRunLineState =
    ChatRunLineState(
        runState(R.string.chat_run_state_failed, R.string.chat_run_state_failed_unlabelled, runId),
        null,
        gateway,
        active = false,
        error = true,
    )

internal fun staleRunLine(runId: RunId?): ChatRunLineState =
    ChatRunLineState(
        runState(R.string.chat_run_state_stale, R.string.chat_run_state_stale_unlabelled, runId),
        null,
        ChatRunRight.Action(
            UiText.Resource(R.string.chat_refresh_history),
            EntryUiEvent.RefreshSessionsClicked,
        ),
        active = false,
        error = true,
    )

internal fun runState(
    labelledRes: Int,
    unlabelledRes: Int,
    runId: RunId?,
): UiText =
    if (runId == null) {
        UiText.Resource(unlabelledRes)
    } else {
        uiText(labelledRes, runId.value.take(CHAT_RUN_LABEL_LENGTH))
    }
