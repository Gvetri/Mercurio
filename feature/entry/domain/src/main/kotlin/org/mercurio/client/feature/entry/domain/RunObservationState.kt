package org.mercurio.client.feature.entry.domain

data class RunObservationState(
    val run: Run,
    val state: RunPresentationState = run.toRunPresentationState(),
    val responseText: String = "",
    val isStreaming: Boolean = false,
    val isStreamInterrupted: Boolean = false,
    val processedEventIds: Set<String> = emptySet(),
    val toolRows: List<RunToolRow> = emptyList(),
    val nextToolRowSequence: Int = 0,
    val reasoningBlock: RunReasoningBlock? = null,
    val subagentRows: List<RunSubagentRow> = emptyList(),
    val nextSubagentRowSequence: Int = 0,
) {
    fun transition(event: RunEvent): RunObservationState = RunEventStateTransition.apply(this, event)

    fun interrupted(): RunObservationState = RunEventStateTransition.interrupted(this)

    val userFacingState: RunPresentationState
        get() = state
}
