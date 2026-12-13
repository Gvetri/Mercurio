package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.RunEvent
import org.mercurio.client.feature.entry.domain.RunEventType

/**
 * Where the notes stand after one Run event.
 *
 * `tool.started` is the delivery boundary, and a terminal record either settles the queued note as
 * delivered or returns it as `pending_steer`, which the caller replays as the next user turn.
 */
internal fun steerAfterEvent(
    notes: List<SteerNoteUiState>,
    event: RunEvent,
): List<SteerNoteUiState> =
    when (event.type) {
        RunEventType.TOOL_STARTED -> notes.deliveredOnce()
        RunEventType.COMPLETED,
        RunEventType.FAILED,
        RunEventType.CANCELLED,
        -> notes.settledOnTerminal(event.pendingSteer)
        RunEventType.STARTED,
        RunEventType.RUNNING,
        RunEventType.COMPLETING,
        RunEventType.MESSAGE_DELTA,
        RunEventType.TEXT_DELTA,
        RunEventType.SUCCEEDED,
        RunEventType.INTERRUPTED,
        RunEventType.APPROVAL_REQUEST,
        RunEventType.CLARIFY_REQUEST,
        RunEventType.STEERED,
        RunEventType.TOOL_COMPLETED,
        RunEventType.REASONING_AVAILABLE,
        RunEventType.SUBAGENT_STARTED,
        RunEventType.SUBAGENT_COMPLETED,
        -> notes
    }

internal fun List<SteerNoteUiState>.deliveredOnce(): List<SteerNoteUiState> {
    val queued = firstOrNull { note -> note.delivery == SteerDelivery.QUEUED }
    return if (queued == null) this else mappedDelivery(queued.id, SteerDelivery.DELIVERED)
}

private fun List<SteerNoteUiState>.settledOnTerminal(pendingSteer: String?): List<SteerNoteUiState> {
    val queued = firstOrNull { note -> note.delivery == SteerDelivery.QUEUED } ?: return this
    return if (pendingSteer != null && queued.text == pendingSteer) {
        mappedDelivery(queued.id, SteerDelivery.NOT_ACCEPTED)
    } else {
        deliveredOnce()
    }
}

private fun List<SteerNoteUiState>.mappedDelivery(
    id: String,
    delivery: SteerDelivery,
): List<SteerNoteUiState> = map { note -> if (note.id == id) note.copy(delivery = delivery) else note }
