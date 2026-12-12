package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.data.DefaultRunSubmissionUncertaintyStore
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayEndpoint
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunPresentationState
import org.mercurio.client.feature.entry.domain.RunResolutionOutcome
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionHistory

/**
 * The failure hand-off: the closed check restores the failed text into an empty composer, keeps a
 * non-empty composer exactly as the reader left it, and puts the failed text behind the notice's
 * one control. The restored text is a draft, never an automatic resend, and the close releases the
 * saved send identity so the next send is a new request.
 */
class RunLostSendRestoreTest {
    @Test
    fun a_closed_check_restores_the_failed_text_into_an_empty_composer() =
        runTest {
            val session = reconciliationSession()
            val runId = RunId("run-closed")
            val gateway = closedRunGateway(session, runId)
            val holder =
                reconciliationHolder(
                    gateway,
                    settings = ReconciliationHolderSettings(capabilities = resolutionCapabilities()),
                )

            try {
                openReconciledSession(holder, gateway)
                submitRun(holder, runId)
                awaitClosed(holder)

                val opened = requireNotNull(holder.uiState.value.sessionList?.openedSession)
                assertEquals(SENT_TEXT, opened.composerText)
                assertEquals(ChatLostSendState(runId, SENT_TEXT), opened.lostSend)
                assertFalse(opened.hasUnresolvedSubmission)
                assertNull(opened.sendErrorCategory)
                assertFalse(opened.isStale)
                assertEquals(ChatLostSendCopy.RESTORED, opened.lostSendCopy())

                val detail = detailOf(opened)
                val composer = chatComposerState(detail)
                assertTrue("The composer field must be usable after the close: $opened", composer.fieldEnabled)
                assertTrue("The restored text must be ready to send.", composer.sendEnabled)
                assertNull("The failure states no reason line.", composer.reason)

                val line = chatRunLineState(detail)
                assertEquals(R.string.chat_run_state_no_answer, (line.state as UiText.Resource).id)
                assertFalse("The run line stays neutral.", line.error)
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_closed_check_keeps_a_non_empty_composer_and_parks_the_failed_text() =
        runTest {
            val session = reconciliationSession()
            val runId = RunId("run-conflict")
            val gateway = closedRunGateway(session, runId)
            gateway.blockNextStatus = true
            gateway.blockNextResolution = true
            val holder =
                reconciliationHolder(
                    gateway,
                    settings = ReconciliationHolderSettings(capabilities = resolutionCapabilities()),
                )

            try {
                openReconciledSession(holder, gateway)
                submitRun(holder, runId)
                awaitReconciliationState(holder) { gateway.statusRequests.size == 1 }
                holder.onEvent(EntryUiEvent.ComposerTextChanged(NEW_TEXT))
                gateway.releaseStatus.complete(Unit)
                awaitReconciliationState(holder) {
                    it.sessionList?.openedSession?.unknownRunCheck == UnknownRunCheck.CHECKING
                }
                gateway.releaseResolution.complete(Unit)
                awaitClosed(holder)

                val opened = requireNotNull(holder.uiState.value.sessionList?.openedSession)
                assertEquals("The reader's new text must never be replaced.", NEW_TEXT, opened.composerText)
                assertEquals(ChatLostSendState(runId, SENT_TEXT), opened.lostSend)
                assertEquals(ChatLostSendCopy.CONFLICT, opened.lostSendCopy())
            } finally {
                gateway.releaseStatus.complete(Unit)
                gateway.releaseResolution.complete(Unit)
                holder.close()
            }
        }

    @Test
    fun a_recovered_answer_shows_no_notice_and_restores_nothing() =
        runTest {
            val session = reconciliationSession()
            val runId = RunId("run-recovered")
            val created = Run(runId, session.id, "running")
            val unknown = created.copy(status = "unknown", admissionId = "admission-1", executionGeneration = 7L)
            val gateway =
                ReconciliationFakeGateway(session).apply {
                    histories.add(SessionHistory(session.id, emptyList()))
                    histories.add(SessionHistory(session.id, emptyList()))
                    histories.add(
                        SessionHistory(
                            session.id,
                            listOf(
                                GatewayHistoryMessage(
                                    "user-row",
                                    "user",
                                    SENT_TEXT,
                                    runId,
                                    "completed",
                                ),
                                GatewayHistoryMessage(
                                    "answer-row",
                                    "assistant",
                                    "Shipped",
                                    runId,
                                    "completed",
                                ),
                            ),
                        ),
                    )
                    runs.add(created)
                    statuses.add(unknown)
                    statuses.add(created.copy(status = "completed"))
                    resolutions.add(RunResolutionOutcome.Recovered(runId, "completed"))
                }
            val holder =
                reconciliationHolder(
                    gateway,
                    settings = ReconciliationHolderSettings(capabilities = resolutionCapabilities()),
                )

            try {
                openReconciledSession(holder, gateway)
                submitRun(holder, runId)
                awaitReconciliationState(holder) {
                    val opened = it.sessionList?.openedSession
                    opened != null &&
                        opened.unknownRunCheck == null &&
                        opened.latestRunState == RunPresentationState.SUCCEEDED
                }

                val opened = requireNotNull(holder.uiState.value.sessionList?.openedSession)
                assertNull("A recovered answer shows no notice.", opened.lostSend)
                assertEquals("", opened.composerText)
            } finally {
                holder.close()
            }
        }

    @Test
    fun the_original_toggle_opens_and_closes_the_failed_text_only_in_the_conflict_case() =
        runTest {
            val session = reconciliationSession()
            val runId = RunId("run-toggle")
            val gateway = closedRunGateway(session, runId)
            gateway.blockNextStatus = true
            gateway.blockNextResolution = true
            val holder =
                reconciliationHolder(
                    gateway,
                    settings = ReconciliationHolderSettings(capabilities = resolutionCapabilities()),
                )

            try {
                openReconciledSession(holder, gateway)
                submitRun(holder, runId)
                awaitReconciliationState(holder) { gateway.statusRequests.size == 1 }
                holder.onEvent(EntryUiEvent.ComposerTextChanged(NEW_TEXT))
                gateway.releaseStatus.complete(Unit)
                awaitReconciliationState(holder) {
                    it.sessionList?.openedSession?.unknownRunCheck == UnknownRunCheck.CHECKING
                }
                gateway.releaseResolution.complete(Unit)
                awaitClosed(holder)

                holder.onEvent(EntryUiEvent.ToggleLostSendOriginalClicked)
                advanceUntilIdle()
                assertEquals(
                    true,
                    requireNotNull(holder.uiState.value.sessionList?.openedSession?.lostSend).originalVisible,
                )
                holder.onEvent(EntryUiEvent.ToggleLostSendOriginalClicked)
                advanceUntilIdle()
                assertEquals(
                    false,
                    requireNotNull(holder.uiState.value.sessionList?.openedSession?.lostSend).originalVisible,
                )
            } finally {
                gateway.releaseStatus.complete(Unit)
                gateway.releaseResolution.complete(Unit)
                holder.close()
            }
        }

    @Test
    fun the_toggle_does_nothing_when_the_composer_holds_the_restored_text() =
        runTest {
            val session = reconciliationSession()
            val runId = RunId("run-restored-toggle")
            val gateway = closedRunGateway(session, runId)
            val holder =
                reconciliationHolder(
                    gateway,
                    settings = ReconciliationHolderSettings(capabilities = resolutionCapabilities()),
                )

            try {
                openReconciledSession(holder, gateway)
                submitRun(holder, runId)
                awaitClosed(holder)

                holder.onEvent(EntryUiEvent.ToggleLostSendOriginalClicked)
                advanceUntilIdle()
                assertEquals(
                    false,
                    requireNotNull(holder.uiState.value.sessionList?.openedSession?.lostSend).originalVisible,
                )
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_fresh_send_after_the_close_is_a_new_request_with_a_new_identity() =
        runTest {
            val session = reconciliationSession()
            val runId = RunId("run-first")
            val nextRunId = RunId("run-second")
            val gateway = closedRunGateway(session, runId)
            val storage = ReconciliationUncertaintyStorage()
            val store = DefaultRunSubmissionUncertaintyStore(storage)
            val holder =
                reconciliationHolder(
                    gateway,
                    settings =
                        ReconciliationHolderSettings(
                            uncertaintyStore = store,
                            capabilities = resolutionCapabilities(),
                        ),
                )

            try {
                openReconciledSession(holder, gateway)
                submitRun(holder, runId)
                awaitClosed(holder)
                assertFalse(
                    "The close must release the saved send identity.",
                    store.contains(holder.pendingRunSubmissionKey(session.id)),
                )

                gateway.runs.add(Run(nextRunId, session.id, "running"))
                gateway.statuses.add(Run(nextRunId, session.id, "running"))
                holder.onEvent(EntryUiEvent.ComposerTextChanged("$SENT_TEXT again"))
                holder.onEvent(EntryUiEvent.SendMessageClicked)
                awaitReconciliationState(holder) { gateway.runRequests.size == 2 }

                val opened = requireNotNull(holder.uiState.value.sessionList?.openedSession)
                assertEquals(
                    listOf(SENT_TEXT, "$SENT_TEXT again"),
                    gateway.runRequests.map { request -> request.second },
                )
                assertNull("A new send replaces the failure notice.", opened.lostSend)
            } finally {
                holder.close()
            }
        }

    private suspend fun submitRun(
        holder: EntryStateHolder,
        runId: RunId,
    ) {
        holder.onEvent(EntryUiEvent.ComposerTextChanged(SENT_TEXT))
        holder.onEvent(EntryUiEvent.SendMessageClicked)
        awaitReconciliationState(holder) {
            val opened = it.sessionList?.openedSession
            opened?.latestRun?.id == runId && !opened.isSending
        }
    }

    private suspend fun awaitClosed(holder: EntryStateHolder) {
        awaitReconciliationState(holder) {
            it.sessionList?.openedSession?.unknownRunCheck == UnknownRunCheck.CLOSED
        }
    }

    private fun closedRunGateway(
        session: Session,
        runId: RunId,
    ): ReconciliationFakeGateway {
        val created = Run(runId, session.id, "running")
        val unknown = created.copy(status = "unknown", admissionId = "admission-1", executionGeneration = 7L)
        return ReconciliationFakeGateway(session).apply {
            histories.add(SessionHistory(session.id, emptyList()))
            histories.add(SessionHistory(session.id, emptyList()))
            runs.add(created)
            statuses.add(unknown)
            resolutions.add(RunResolutionOutcome.Closed(runId))
        }
    }

    private fun detailOf(opened: OpenSessionUiState): SessionDetailState =
        SessionDetailState(
            content = opened,
            mutation = null,
            actionsEnabled = true,
            listRequestActive = false,
            listIsStale = false,
            listErrorCategory = null,
        )

    private fun resolutionCapabilities(): GatewayCapabilities =
        GatewayCapabilities(
            PublicBetaGatewayCapabilityManifest.current.requiredEndpoints +
                mapOf(
                    "run_unknown_resolution" to GatewayEndpoint("POST", "/v1/runs/{run_id}/resolve-unknown"),
                ),
        )

    private companion object {
        const val SENT_TEXT = "Ship it"
        const val NEW_TEXT = "keep the last APK"
    }
}
