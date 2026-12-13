package org.mercurio.client.feature.entry.domain

/** The state the one reasoning block of an assistant turn draws. */
enum class RunReasoningBlockState {
    LIVE,
    SETTLED,
}

/**
 * The one reasoning block of an assistant turn: the previews the Gateway sent, appended in
 * arrival order, and the state the turn leaves them in.
 *
 * The block belongs to the turn, so a repeated `reasoning.available` appends to it instead of
 * opening a second block. It is [RunReasoningBlockState.LIVE] while the Run has not ended and
 * settles when it does; a settled block changes no field on a later tick.
 */
data class RunReasoningBlock(
    val text: String,
    val state: RunReasoningBlockState = RunReasoningBlockState.LIVE,
)
