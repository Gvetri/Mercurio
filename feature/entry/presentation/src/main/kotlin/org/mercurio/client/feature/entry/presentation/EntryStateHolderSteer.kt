package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.launch
import org.mercurio.client.feature.entry.domain.RunEvent
import org.mercurio.client.feature.entry.domain.RunEventType
import org.mercurio.client.feature.entry.domain.RunSteerOutcome
import org.mercurio.client.feature.entry.domain.SessionId
import kotlin.coroutines.cancellation.CancellationException

/**
 * The one composer action: a note into the live Run while it streams, otherwise a new turn.
 *
 * The note is a transcript row from the moment it leaves the composer, so it can never vanish:
 * a Gateway that refuses it puts the same text back and the row states `steer rejected`. One
 * note is in flight at a time; the composer action waits for the last one to be read.
 */
internal fun EntryStateHolder.dispatchComposerAction() {
    val streaming = mutableUiState.value.sessionList?.openedSession?.chatStreamingRun() == true
    if (streaming) dispatchSteer() else dispatchSendMessage()
}

internal fun EntryStateHolder.dispatchSteer() {
    val opened = mutableUiState.value.sessionList?.openedSession ?: return
    dispatchSteerFor(opened)
}

private fun EntryStateHolder.dispatchSteerFor(opened: OpenSessionUiState) {
    val note = opened.composerText.trim()
    val runId = opened.latestRun?.id
    if (note.isEmpty() || opened.pendingSteer() != null || runId == null) return
    val pending =
        SteerNoteUiState(
            id = "steer-${opened.steerNotes.size + 1}",
            text = note,
            delivery = SteerDelivery.QUEUED,
        )
    updateSteerNotes(opened.session.id) { notes -> notes + pending }
    updateComposerText("")
    val gateway = runGateway
    if (gateway == null) {
        replaySteer(opened.session.id, pending)
        return
    }
    scope.launch {
        val outcome =
            try {
                gateway.steerRun(runId, note)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                RunSteerOutcome.NotAccepting
            }
        applyStateChange {
            when (outcome) {
                is RunSteerOutcome.Queued -> Unit
                RunSteerOutcome.NotAccepting,
                RunSteerOutcome.Unknown,
                RunSteerOutcome.Unsupported,
                -> replaySteer(opened.session.id, pending)
            }
        }
    }
}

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
        else -> notes
    }

private fun List<SteerNoteUiState>.deliveredOnce(): List<SteerNoteUiState> {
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

internal fun EntryStateHolder.deliverQueuedSteer(sessionId: SessionId) {
    updateSteerNotes(sessionId) { notes ->
        notes.deliveredOnce()
    }
}

/** The note never entered the Run: its row says so and the text returns to the composer. */
internal fun EntryStateHolder.replaySteer(
    sessionId: SessionId,
    note: SteerNoteUiState,
) {
    updateSteerNotes(sessionId) { notes ->
        notes.map { entry ->
            if (entry.id == note.id) entry.copy(delivery = SteerDelivery.NOT_ACCEPTED) else entry
        }
    }
    restoreComposerText(sessionId, note.text)
}

/** A terminal record may carry the note the Gateway never delivered; it comes back the same way. */
internal fun EntryStateHolder.steerDeliveryOnEvent(
    sessionId: SessionId,
    event: RunEvent,
) {
    val opened =
        mutableUiState.value.sessionList?.openedSession?.takeIf { session -> session.session.id == sessionId }
            ?: return
    val next = steerAfterEvent(opened.steerNotes, event)
    if (next == opened.steerNotes) return
    val replayed =
        next.firstOrNull { note ->
            note.delivery == SteerDelivery.NOT_ACCEPTED &&
                opened.steerNotes.none { previous -> previous.id == note.id && previous.delivery == note.delivery }
        }
    updateSteerNotes(sessionId) { next }
    if (replayed != null) restoreComposerText(sessionId, replayed.text)
}

internal fun EntryStateHolder.updateSteerNotes(
    sessionId: SessionId,
    transform: (List<SteerNoteUiState>) -> List<SteerNoteUiState>,
) {
    val current = mutableUiState.value.sessionList ?: return
    val opened = current.openedSession?.takeIf { it.session.id == sessionId } ?: return
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList = current.copy(openedSession = opened.copy(steerNotes = transform(opened.steerNotes))),
        )
}

/** A replay wins over a newer draft only when the draft is empty. */
internal fun EntryStateHolder.restoreComposerText(
    sessionId: SessionId,
    text: String,
) {
    val opened = mutableUiState.value.sessionList?.openedSession?.takeIf { it.session.id == sessionId }
    if (opened != null && opened.composerText.isBlank()) updateComposerText(text)
}
