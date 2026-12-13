package org.mercurio.client.feature.entry.domain

import java.util.Locale

object RunEventStateTransition {
    fun initial(run: Run): RunObservationState =
        RunObservationState(
            run = run,
            isStreaming = run.isActive() && run.toRunPresentationState() != RunPresentationState.UNCERTAIN,
        )

    fun apply(
        current: RunObservationState,
        event: RunEvent,
    ): RunObservationState {
        if (event.runId != current.run.id || alreadyProcessed(current, event)) return current
        val eventId = event.eventId?.takeIf(String::isNotBlank)

        val processedEventIds =
            if (eventId == null) {
                current.processedEventIds
            } else {
                current.processedEventIds + eventId
            }
        val status = event.status.takeIf(String::isNotBlank) ?: current.run.status
        val nextRun = current.run.copy(status = status)
        val nextState = event.presentationState()
        val nextText =
            if (event.type == RunEventType.MESSAGE_DELTA || event.type == RunEventType.TEXT_DELTA) {
                current.responseText + event.text.orEmpty()
            } else {
                current.responseText
            }
        val terminal = nextState.isTerminal()
        val runEnded = hasRunEnded(current, nextRun, event, terminal)
        val toolRows = toolRowsAfter(current, event, runEnded)
        val subagentRows = subagentRowsAfter(current, event, runEnded)
        val reasoningBlock = RunReasoningBlockTransitions.apply(current.reasoningBlock, event, runEnded)
        return current.copy(
            run = nextRun,
            state = nextState,
            responseText = nextText,
            isStreaming =
                if (terminal || nextState == RunPresentationState.UNCERTAIN) {
                    false
                } else {
                    current.isStreaming || event.text != null
                },
            isStreamInterrupted = event.type == RunEventType.INTERRUPTED,
            processedEventIds = processedEventIds,
            toolRows = toolRows.rows,
            nextToolRowSequence = toolRows.nextSequence,
            reasoningBlock = reasoningBlock,
            subagentRows = subagentRows.rows,
            nextSubagentRowSequence = subagentRows.nextSequence,
        )
    }

    private fun hasRunEnded(
        current: RunObservationState,
        nextRun: Run,
        event: RunEvent,
        terminal: Boolean,
    ): Boolean =
        terminal ||
            current.state.isTerminal() ||
            !nextRun.isActive() ||
            event.type == RunEventType.INTERRUPTED

    private fun toolRowsAfter(
        current: RunObservationState,
        event: RunEvent,
        runEnded: Boolean,
    ): RunToolRows =
        RunToolRowTransitions.apply(
            RunToolRows(current.toolRows, current.nextToolRowSequence),
            event,
            runEnded,
        )

    private fun subagentRowsAfter(
        current: RunObservationState,
        event: RunEvent,
        runEnded: Boolean,
    ): RunSubagentRows =
        RunSubagentRowTransitions.apply(
            RunSubagentRows(current.subagentRows, current.nextSubagentRowSequence),
            event,
            runEnded,
        )

    private fun alreadyProcessed(
        current: RunObservationState,
        event: RunEvent,
    ): Boolean {
        val eventId = event.eventId?.takeIf(String::isNotBlank)
        return eventId != null && eventId in current.processedEventIds
    }

    fun interrupted(current: RunObservationState): RunObservationState =
        if (current.state.isTerminal() || !current.run.isActive()) {
            current
        } else {
            current.copy(
                state = RunPresentationState.UNCERTAIN,
                isStreaming = false,
                isStreamInterrupted = true,
                toolRows = RunToolRowTransitions.settleOpen(RunToolRows(current.toolRows)).rows,
                subagentRows = RunSubagentRowTransitions.settleOpen(RunSubagentRows(current.subagentRows)).rows,
                reasoningBlock = RunReasoningBlockTransitions.settle(current.reasoningBlock),
            )
        }

    private fun RunEvent.presentationState(): RunPresentationState =
        when (type) {
            RunEventType.STARTED -> RunPresentationState.STARTING
            RunEventType.RUNNING,
            RunEventType.MESSAGE_DELTA,
            RunEventType.TEXT_DELTA,
            RunEventType.APPROVAL_REQUEST,
            RunEventType.CLARIFY_REQUEST,
            RunEventType.STEERED,
            RunEventType.TOOL_STARTED,
            RunEventType.TOOL_COMPLETED,
            RunEventType.REASONING_AVAILABLE,
            RunEventType.SUBAGENT_STARTED,
            RunEventType.SUBAGENT_COMPLETED,
            -> RunPresentationState.RUNNING
            RunEventType.COMPLETING -> RunPresentationState.COMPLETING
            RunEventType.SUCCEEDED -> RunPresentationState.SUCCEEDED
            RunEventType.FAILED -> RunPresentationState.FAILED
            RunEventType.INTERRUPTED -> RunPresentationState.UNCERTAIN
            RunEventType.CANCELLED -> RunPresentationState.CANCELLED
            RunEventType.COMPLETED -> completedState()
        }

    private fun RunEvent.completedState(): RunPresentationState =
        when (status.trim().lowercase(Locale.ROOT)) {
            "", "completed", "complete", "succeeded", "success" -> RunPresentationState.SUCCEEDED
            "failed", "failure", "error" -> RunPresentationState.FAILED
            "cancelled", "canceled", "interrupted" -> RunPresentationState.CANCELLED
            else -> RunPresentationState.UNCERTAIN
        }
}
