package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.launch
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

internal fun EntryStateHolder.nextSteerOrdinal(): Long {
    steerOrdinal += 1
    return steerOrdinal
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
            id = "steer-${nextSteerOrdinal()}",
            text = note,
            delivery = SteerDelivery.QUEUED,
        )
    updateSteerNotes(opened.session.id) { notes -> notes + pending }
    updateComposerText(opened.session.id, "")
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
        when (outcome) {
            is RunSteerOutcome.Queued -> Unit
            RunSteerOutcome.NotAccepting,
            RunSteerOutcome.Unknown,
            RunSteerOutcome.Unsupported,
            -> replaySteer(opened.session.id, pending)
        }
    }
}

/** The tool boundary: the agent read the queued note, so its row says `steered`. */
internal fun EntryStateHolder.deliverQueuedSteer(sessionId: SessionId) {
    updateSteerNotes(sessionId) { notes ->
        val queued = notes.indexOfFirst { note -> note.delivery == SteerDelivery.QUEUED }
        if (queued < 0) {
            notes
        } else {
            notes.toMutableList().also { list ->
                list[queued] = list[queued].copy(delivery = SteerDelivery.DELIVERED)
            }
        }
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
    event: org.mercurio.client.feature.entry.domain.RunEvent,
) {
    when (event.type) {
        org.mercurio.client.feature.entry.domain.RunEventType.TOOL_STARTED -> deliverQueuedSteer(sessionId)
        org.mercurio.client.feature.entry.domain.RunEventType.COMPLETED,
        org.mercurio.client.feature.entry.domain.RunEventType.FAILED,
        org.mercurio.client.feature.entry.domain.RunEventType.CANCELLED,
        -> {
            val undelivered = event.pendingSteer
            val note =
                if (undelivered != null) {
                    mutableUiState.value.sessionList?.openedSession
                        ?.takeIf { opened -> opened.session.id == sessionId }
                        ?.steerNotes
                        ?.lastOrNull { entry -> entry.delivery == SteerDelivery.QUEUED && entry.text == undelivered }
                } else {
                    null
                }
            if (note != null) replaySteer(sessionId, note) else deliverQueuedSteer(sessionId)
        }
        org.mercurio.client.feature.entry.domain.RunEventType.STARTED,
        org.mercurio.client.feature.entry.domain.RunEventType.RUNNING,
        org.mercurio.client.feature.entry.domain.RunEventType.COMPLETING,
        org.mercurio.client.feature.entry.domain.RunEventType.MESSAGE_DELTA,
        org.mercurio.client.feature.entry.domain.RunEventType.TEXT_DELTA,
        org.mercurio.client.feature.entry.domain.RunEventType.SUCCEEDED,
        org.mercurio.client.feature.entry.domain.RunEventType.INTERRUPTED,
        org.mercurio.client.feature.entry.domain.RunEventType.APPROVAL_REQUEST,
        org.mercurio.client.feature.entry.domain.RunEventType.CLARIFY_REQUEST,
        org.mercurio.client.feature.entry.domain.RunEventType.STEERED,
        -> Unit
    }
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

internal fun EntryStateHolder.updateComposerText(
    sessionId: SessionId,
    text: String,
) {
    val current = mutableUiState.value.sessionList ?: return
    val opened = current.openedSession?.takeIf { it.session.id == sessionId } ?: return
    mutableUiState.value =
        mutableUiState.value.copy(
            sessionList = current.copy(openedSession = opened.copy(composerText = text)),
        )
}

/** A replay wins over a newer draft only when the draft is empty. */
internal fun EntryStateHolder.restoreComposerText(
    sessionId: SessionId,
    text: String,
) {
    val opened = mutableUiState.value.sessionList?.openedSession?.takeIf { it.session.id == sessionId }
    if (opened != null && opened.composerText.isBlank()) updateComposerText(sessionId, text)
}
