package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.data.DefaultRunSubmissionUncertaintyStore
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunEvent
import org.mercurio.client.feature.entry.domain.RunEventType
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunPresentationState

class UncertainSendSameKeyRetryTest {
    private val idempotencyFeatures = mapOf("runs_idempotency" to true)

    @Test
    fun an_uncertain_send_retry_resends_the_saved_identity_and_observes_the_replay_as_the_one_run() =
        runTest {
            val session = retrySession("session-1")
            val replayRun = Run(RunId("run-replayed"), session.id, "running", replayed = true)
            val store = DefaultRunSubmissionUncertaintyStore(RetryUncertaintyStorage())
            val gateway =
                RetryFakeGateway(listOf(session)).apply {
                    enqueueRunFailure(GatewayException(GatewayErrorCategory.GATEWAY_REQUEST_FAILED))
                    enqueueRun(replayRun)
                    enqueueObservation(
                        replayRun.id,
                        RunEvent(
                            RunEventType.MESSAGE_DELTA,
                            replayRun.id,
                            "running",
                            "Replayed answer",
                            "Replayed answer",
                        ),
                    )
                }
            val holder =
                retryHolder(
                    gateway,
                    RetryHolderSettings(uncertaintyStore = store),
                    features = idempotencyFeatures,
                )

            try {
                openRetrySession(holder, gateway, session.id)
                holder.onEvent(EntryUiEvent.ComposerTextChanged("Original request"))
                holder.onEvent(EntryUiEvent.SendMessageClicked)
                awaitUncertainSend(holder)

                val firstRequest = gateway.runCreateRequests.single()
                assertNotNull(firstRequest.idempotencyKey)
                val historyBeforeRetry = gateway.historyRequests.size

                holder.onEvent(EntryUiEvent.SendMessageClicked)
                awaitRetryState(holder) {
                    val opened = it.sessionList?.openedSession
                    opened?.latestRun?.id == replayRun.id &&
                        opened.activeResponse?.content == "Replayed answer" &&
                        !opened.hasUnresolvedSubmission &&
                        opened.sendErrorCategory == null &&
                        !opened.isSending
                }

                assertEquals(2, gateway.runCreateRequests.size)
                assertEquals(firstRequest.idempotencyKey, gateway.runCreateRequests[1].idempotencyKey)
                assertEquals(
                    listOf(session.id to "Original request", session.id to "Original request"),
                    gateway.runRequests,
                )
                assertEquals(
                    "The same-key retry must send before any reconcile-first scan.",
                    historyBeforeRetry,
                    gateway.historyRequests.size,
                )
                val opened = requireNotNull(requireNotNull(holder.uiState.value.sessionList).openedSession)
                assertEquals(replayRun.id, opened.latestRun?.id)
                assertFalse(opened.hasUnresolvedSubmission)
                assertNull(opened.sendErrorCategory)
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_terminal_failed_replay_is_shown_and_the_fresh_send_uses_a_new_identity() =
        runTest {
            val session = retrySession("session-1")
            val failedReplayRun = Run(RunId("run-replayed-failed"), session.id, "failed", replayed = true)
            val freshRun = Run(RunId("run-fresh"), session.id, "running")
            val store = DefaultRunSubmissionUncertaintyStore(RetryUncertaintyStorage())
            val gateway =
                RetryFakeGateway(listOf(session)).apply {
                    enqueueRunFailure(GatewayException(GatewayErrorCategory.GATEWAY_REQUEST_FAILED))
                    enqueueRun(failedReplayRun)
                    enqueueRun(freshRun)
                    setRunStatus(failedReplayRun)
                    setHistory(
                        retryHistory(
                            session.id,
                            retryUserMessage("Original request", failedReplayRun.id),
                            retryFailedMessage(failedReplayRun.id, "Replay failure"),
                        ),
                    )
                }
            val holder =
                retryHolder(
                    gateway,
                    RetryHolderSettings(uncertaintyStore = store),
                    features = idempotencyFeatures,
                )

            try {
                openRetrySession(holder, gateway, session.id)
                holder.onEvent(EntryUiEvent.ComposerTextChanged("Original request"))
                holder.onEvent(EntryUiEvent.SendMessageClicked)
                awaitUncertainSend(holder)

                val firstKey = gateway.runCreateRequests.single().idempotencyKey
                assertNotNull(firstKey)

                holder.onEvent(EntryUiEvent.SendMessageClicked)
                awaitRetryState(holder) {
                    val opened = it.sessionList?.openedSession
                    opened?.latestRun?.id == failedReplayRun.id &&
                        opened.latestRunState == RunPresentationState.FAILED &&
                        opened.latestRunRetryAvailable &&
                        !opened.hasUnresolvedSubmission &&
                        opened.sendErrorCategory == null &&
                        !opened.isSending
                }

                assertEquals(firstKey, gateway.runCreateRequests[1].idempotencyKey)
                val settled = requireNotNull(requireNotNull(holder.uiState.value.sessionList).openedSession)
                assertTrue(settled.latestRunRetryAvailable)
                assertNull(settled.sendErrorCategory)
                val failedMessage =
                    settled.messages.single { message ->
                        message.runId == failedReplayRun.id &&
                            message.isFailedRun
                    }
                assertTrue(failedMessage.retryAvailable)
                assertNotNull(failedMessage.failureMessage)

                holder.onEvent(EntryUiEvent.RetryRunClicked(failedReplayRun.id))
                awaitRetryState(holder) {
                    val opened = it.sessionList?.openedSession
                    opened?.latestRun?.id == freshRun.id && !opened.isSending
                }

                assertEquals(3, gateway.runCreateRequests.size)
                val freshKey = gateway.runCreateRequests[2].idempotencyKey
                assertNotNull(freshKey)
                assertNotEquals(firstKey, freshKey)
                assertEquals(
                    listOf("Original request", "Original request", "Original request"),
                    gateway.runRequests.map {
                        it.second
                    },
                )
            } finally {
                holder.close()
            }
        }

    @Test
    fun without_the_runs_idempotency_row_the_retry_keeps_todays_reconcile_first_behaviour() =
        runTest {
            val session = retrySession("session-1")
            val recoveryRun = Run(RunId("run-recovered"), session.id, "running")
            val store = DefaultRunSubmissionUncertaintyStore(RetryUncertaintyStorage())
            val gateway =
                RetryFakeGateway(listOf(session)).apply {
                    enqueueRunFailure(GatewayException(GatewayErrorCategory.GATEWAY_REQUEST_FAILED))
                    enqueueRun(recoveryRun)
                }
            val holder =
                retryHolder(
                    gateway,
                    RetryHolderSettings(uncertaintyStore = store),
                )

            try {
                openRetrySession(holder, gateway, session.id)
                holder.onEvent(EntryUiEvent.ComposerTextChanged("Original request"))
                holder.onEvent(EntryUiEvent.SendMessageClicked)
                awaitUncertainSend(holder)

                assertNull(gateway.runCreateRequests.single().idempotencyKey)
                val historyBeforeRetry = gateway.historyRequests.size

                holder.onEvent(EntryUiEvent.SendMessageClicked)
                awaitRetryState(holder) {
                    val opened = it.sessionList?.openedSession
                    opened?.latestRun?.id == recoveryRun.id &&
                        !opened.hasUnresolvedSubmission &&
                        !opened.isSending
                }

                assertEquals(2, gateway.runCreateRequests.size)
                assertTrue(
                    "Without the row the retry must still scan the Session before it sends.",
                    gateway.historyRequests.size > historyBeforeRetry,
                )
                assertTrue(gateway.runCreateRequests.all { request -> request.idempotencyKey == null })
            } finally {
                holder.close()
            }
        }

    private suspend fun awaitUncertainSend(holder: EntryStateHolder) {
        awaitRetryState(holder) {
            val opened = it.sessionList?.openedSession
            opened != null &&
                opened.hasUnresolvedSubmission &&
                opened.sendErrorCategory != null &&
                !opened.isSending
        }
    }
}
