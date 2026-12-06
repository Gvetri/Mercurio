package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.PendingControl
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.SessionId

/**
 * The cards the opened Session shows: the current `pending_controls[]` in arrival order, then
 * the prompts this Session already settled, which keep their card with the stale label.
 */
internal fun EntryStateHolder.pendingPromptsFor(
    sessionId: SessionId,
    knownRuns: List<Run>,
): List<PendingPromptUiState> {
    val controls = knownRuns.latestRun()?.pendingControls.orEmpty()
    val stored = promptStates[sessionId].orEmpty()
    val pendingIds = controls.mapTo(mutableSetOf(), PendingControl::promptId)
    val current =
        controls.map { control ->
            stored[control.promptId]?.copy(control = control) ?: PendingPromptUiState(control)
        }
    val settled = stored.values.filter { prompt -> prompt.stale && prompt.promptId !in pendingIds }
    return current + settled
}

internal fun EntryStateHolder.rememberPrompt(
    sessionId: SessionId,
    prompt: PendingPromptUiState,
) {
    promptStates.getOrPut(sessionId) { mutableMapOf() }[prompt.promptId] = prompt
}

internal fun EntryStateHolder.forgetPrompt(
    sessionId: SessionId,
    promptId: String,
) {
    promptStates[sessionId]?.remove(promptId)
}

internal fun EntryStateHolder.removePendingControl(
    sessionId: SessionId,
    runId: RunId,
    promptId: String,
) {
    sessionRuns[sessionId] = sessionRuns[sessionId].orEmpty().withoutControl(runId, promptId)
    authoritativeSessionRuns[sessionId] =
        authoritativeSessionRuns[sessionId].orEmpty().withoutControl(runId, promptId)
}

private fun List<Run>.withoutControl(
    runId: RunId,
    promptId: String,
): List<Run> =
    map { run ->
        if (run.id == runId) {
            run.copy(pendingControls = run.pendingControls.filterNot { control -> control.promptId == promptId })
        } else {
            run
        }
    }

/** Recomputes the opened Session's cards from the current Runs and the stored answer states. */
internal fun EntryStateHolder.applyPromptSnapshot(sessionId: SessionId) {
    val current = mutableUiState.value.sessionList ?: return
    val opened = current.openedSession?.takeIf { it.session.id == sessionId } ?: return
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession =
                        opened.copy(pendingPrompts = pendingPromptsFor(sessionId, visibleSessionRuns(sessionId))),
                ),
        )
}

/** Applies the stop request to the opened Session's run line. */
internal fun EntryStateHolder.applyStopUi(
    sessionId: SessionId,
    isStopRequested: Boolean,
    stoppedRunId: RunId?,
) {
    val current = mutableUiState.value.sessionList ?: return
    val opened = current.openedSession?.takeIf { it.session.id == sessionId } ?: return
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList =
                current.copy(
                    openedSession =
                        opened.copy(
                            isStopRequested = isStopRequested,
                            stoppedRunId = stoppedRunId,
                        ),
                ),
        )
}
