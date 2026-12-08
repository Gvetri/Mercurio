package org.mercurio.client.feature.entry.presentation

/**
 * How far one note sent into a live Run has travelled.
 *
 * [QUEUED] covers the `200` and the `run.steered` record: the Gateway holds the note, and the agent
 * reads it at its next tool boundary. [DELIVERED] is the tool boundary itself. [NOT_ACCEPTED] means
 * the Run settled first, so the note goes back to the composer as the next user turn.
 */
enum class SteerDelivery {
    QUEUED,
    DELIVERED,
    NOT_ACCEPTED,
}

/** One note typed into the composer while a Run was live, and where it stands. */
data class SteerNoteUiState(
    val id: String,
    val text: String,
    val delivery: SteerDelivery,
) {
    /** The transcript row keeps `· steered` for ever once the note entered the Run. */
    val enteredRun: Boolean
        get() = delivery != SteerDelivery.NOT_ACCEPTED
}
