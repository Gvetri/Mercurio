package org.mercurio.client.feature.entry.domain

/**
 * Applies one Run event to the reasoning block of the turn.
 *
 * `reasoning.available` appends its preview to the block, opening the block when it is the first
 * one of the turn; every other kind leaves the text alone. A Run that reached its end settles the
 * block, and a settled block is returned as the same instance, so a later tick changes no field
 * and a preview replayed after the end cannot mutate the turn that already closed.
 */
internal object RunReasoningBlockTransitions {
    fun apply(
        current: RunReasoningBlock?,
        event: RunEvent,
        runEnded: Boolean,
    ): RunReasoningBlock? {
        val appended =
            when (event.type) {
                RunEventType.REASONING_AVAILABLE -> appended(current, event.reasoning)
                RunEventType.STARTED,
                RunEventType.RUNNING,
                RunEventType.COMPLETING,
                RunEventType.MESSAGE_DELTA,
                RunEventType.TEXT_DELTA,
                RunEventType.COMPLETED,
                RunEventType.SUCCEEDED,
                RunEventType.FAILED,
                RunEventType.INTERRUPTED,
                RunEventType.CANCELLED,
                RunEventType.APPROVAL_REQUEST,
                RunEventType.CLARIFY_REQUEST,
                RunEventType.STEERED,
                RunEventType.TOOL_STARTED,
                RunEventType.TOOL_COMPLETED,
                RunEventType.SUBAGENT_STARTED,
                RunEventType.SUBAGENT_COMPLETED,
                -> current
            }
        return if (runEnded) settle(appended) else appended
    }

    fun settle(current: RunReasoningBlock?): RunReasoningBlock? =
        when {
            current == null -> null
            current.state == RunReasoningBlockState.SETTLED -> current
            else -> current.copy(state = RunReasoningBlockState.SETTLED)
        }

    private fun appended(
        current: RunReasoningBlock?,
        payload: RunReasoningEvent?,
    ): RunReasoningBlock? =
        when {
            payload == null -> current
            current != null && current.state == RunReasoningBlockState.SETTLED -> current
            else -> RunReasoningBlock(text = current?.text.orEmpty() + payload.text)
        }
}
