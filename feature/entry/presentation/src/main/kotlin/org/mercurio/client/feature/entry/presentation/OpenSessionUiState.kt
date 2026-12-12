package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunPresentationState

data class OpenSessionUiState(
    val session: SessionItemUiState,
    val messages: List<SessionMessageUiState>,
    val composerText: String = "",
    val isRefreshing: Boolean = false,
    val isStale: Boolean = false,
    val isCached: Boolean = false,
    val errorCategory: SessionHistoryErrorCategory? = null,
    val latestRun: Run? = null,
    val activeRuns: List<Run> = emptyList(),
    val isSending: Boolean = false,
    val sendErrorCategory: MessageSendErrorCategory? = null,
    val hasUnresolvedSubmission: Boolean = false,
    val isDiscardUnresolvedSendConfirmationOpen: Boolean = false,
    val latestRunState: RunPresentationState? = null,
    val latestRunRetryAvailable: Boolean = false,
    val activeResponse: SessionMessageUiState? = null,
    val isReconciliationInProgress: Boolean = false,
    val composerFocusRequestId: Long = 0,
    val pendingPrompts: List<PendingPromptUiState> = emptyList(),
    val isStopRequested: Boolean = false,
    val stoppedRunId: RunId? = null,
    /** The notes sent into the live Run, oldest first. One is queued at a time. */
    val steerNotes: List<SteerNoteUiState> = emptyList(),
    /** The check of one unknown Run: in flight, or closed with no answer. */
    val unknownRunCheck: UnknownRunCheck? = null,
    /** The send the closed check handed back: its text, and the original the reader may open. */
    val lostSend: ChatLostSendState? = null,
)

/** The note the composer is waiting on: one queued steer at a time. */
internal fun OpenSessionUiState.pendingSteer(): SteerNoteUiState? =
    steerNotes.lastOrNull { note -> note.delivery == SteerDelivery.QUEUED }

/** A Run owns the screen: its answer streams, or its state is still starting or completing. */
internal fun OpenSessionUiState.chatStreamingRun(): Boolean =
    activeResponse?.isStreaming == true ||
        latestRunState == RunPresentationState.RUNNING ||
        latestRunState == RunPresentationState.STARTING ||
        latestRunState == RunPresentationState.COMPLETING

/** What the screen shows may not match the Gateway, so the run line says `stale`. */
internal fun OpenSessionUiState.chatStaleRun(): Boolean {
    val run = latestRun ?: return false
    val settledLostRun = lostSend?.runId == run.id
    return isStale ||
        (latestRunState == RunPresentationState.UNCERTAIN && !settledLostRun) ||
        activeResponse?.streamInterrupted == true
}
