package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.RunId

/**
 * The run lines the two notices own, so the notice and the line describe the same turn: `checking`
 * while the single check runs, and `no answer` after it closed with nothing. The `no answer` line
 * stays neutral because the Run did not fail; the Gateway lost track of it.
 */
internal fun checkingRunLine(gateway: ChatRunRight.Gateway): ChatRunLineState =
    ChatRunLineState(
        UiText.Resource(R.string.chat_run_state_checking),
        null,
        gateway,
        active = true,
        error = false,
    )

internal fun lostSendRunLine(
    runId: RunId?,
    gateway: ChatRunRight.Gateway,
): ChatRunLineState =
    ChatRunLineState(
        runState(R.string.chat_run_state_no_answer, R.string.chat_run_state_no_answer_unlabelled, runId),
        null,
        gateway,
        active = false,
        error = false,
    )
