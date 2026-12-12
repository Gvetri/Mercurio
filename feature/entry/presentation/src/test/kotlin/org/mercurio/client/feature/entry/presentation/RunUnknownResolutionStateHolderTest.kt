package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayEndpoint
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunPresentationState
import org.mercurio.client.feature.entry.domain.RunResolutionOutcome
import org.mercurio.client.feature.entry.domain.SessionHistory

class RunUnknownResolutionStateHolderTest {
    @Test
    fun an_unknown_run_checks_once_and_lands_the_recovered_answer() =
        runTest {
            val session = reconciliationSession()
            val runId = RunId("run-unknown")
            val created = Run(runId, session.id, "running")
            val unknown = created.copy(status = "unknown", admissionId = "admission-1", executionGeneration = 7L)
            val completed = created.copy(status = "completed")
            val answerHistory =
                SessionHistory(
                    session.id,
                    listOf(
                        GatewayHistoryMessage("user-row", "user", "Ship it", runId, "completed"),
                        GatewayHistoryMessage("answer-row", "assistant", "Shipped", runId, "completed"),
                    ),
                )
            val gateway =
                ReconciliationFakeGateway(session).apply {
                    histories.add(SessionHistory(session.id, emptyList()))
                    histories.add(SessionHistory(session.id, emptyList()))
                    histories.add(answerHistory)
                    runs.add(created)
                    statuses.add(unknown)
                    statuses.add(completed)
                    resolutions.add(RunResolutionOutcome.Recovered(runId, "completed"))
                    blockNextResolution = true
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
                    it.sessionList?.openedSession?.unknownRunCheck == UnknownRunCheck.CHECKING
                }
                assertEquals(listOf(Triple(runId, "admission-1", 7L)), gateway.resolutionRequests)

                gateway.releaseResolution.complete(Unit)
                awaitReconciliationState(holder) {
                    val opened = it.sessionList?.openedSession
                    opened != null &&
                        opened.unknownRunCheck == null &&
                        opened.latestRunState == RunPresentationState.SUCCEEDED &&
                        opened.messages.any { message -> message.content == "Shipped" }
                }
                assertEquals(1, gateway.resolutionRequests.size)
            } finally {
                gateway.releaseResolution.complete(Unit)
                holder.close()
            }
        }

    @Test
    fun an_unknown_run_without_the_resolution_row_stays_on_todays_uncertain_path() =
        runTest {
            val session = reconciliationSession()
            val runId = RunId("run-no-row")
            val created = Run(runId, session.id, "running")
            val unknown = created.copy(status = "unknown", admissionId = "admission-1", executionGeneration = 7L)
            val gateway =
                ReconciliationFakeGateway(session).apply {
                    histories.add(SessionHistory(session.id, emptyList()))
                    histories.add(SessionHistory(session.id, emptyList()))
                    runs.add(created)
                    statuses.add(unknown)
                }
            val holder = reconciliationHolder(gateway)

            try {
                openReconciledSession(holder, gateway)
                submitRun(holder, runId)
                advanceUntilIdle()

                assertEquals(0, gateway.resolutionRequests.size)
                val opened = requireNotNull(holder.uiState.value.sessionList?.openedSession)
                assertNull(opened.unknownRunCheck)
                assertEquals("unknown", opened.latestRun?.status)
                assertEquals(RunPresentationState.UNCERTAIN, opened.latestRunState)
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_refused_check_never_claims_a_close() =
        runTest {
            val session = reconciliationSession()
            val runId = RunId("run-refused")
            val created = Run(runId, session.id, "running")
            val unknown = created.copy(status = "unknown", admissionId = "admission-1", executionGeneration = 7L)
            val gateway =
                ReconciliationFakeGateway(session).apply {
                    histories.add(SessionHistory(session.id, emptyList()))
                    histories.add(SessionHistory(session.id, emptyList()))
                    runs.add(created)
                    statuses.add(unknown)
                    resolutions.add(RunResolutionOutcome.Refused)
                }
            val holder =
                reconciliationHolder(
                    gateway,
                    settings = ReconciliationHolderSettings(capabilities = resolutionCapabilities()),
                )

            try {
                openReconciledSession(holder, gateway)
                submitRun(holder, runId)
                advanceUntilIdle()

                assertEquals(listOf(Triple(runId, "admission-1", 7L)), gateway.resolutionRequests)
                val opened = requireNotNull(holder.uiState.value.sessionList?.openedSession)
                assertNull(opened.unknownRunCheck)
                assertEquals("unknown", opened.latestRun?.status)
                assertEquals(RunPresentationState.UNCERTAIN, opened.latestRunState)
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_closed_run_moves_to_the_failure_handoff_state() =
        runTest {
            val session = reconciliationSession()
            val runId = RunId("run-closed")
            val created = Run(runId, session.id, "running")
            val unknown = created.copy(status = "unknown", admissionId = "admission-1", executionGeneration = 7L)
            val gateway =
                ReconciliationFakeGateway(session).apply {
                    histories.add(SessionHistory(session.id, emptyList()))
                    histories.add(SessionHistory(session.id, emptyList()))
                    runs.add(created)
                    statuses.add(unknown)
                    resolutions.add(RunResolutionOutcome.Closed(runId))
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
                    it.sessionList?.openedSession?.unknownRunCheck == UnknownRunCheck.CLOSED
                }

                val opened = requireNotNull(holder.uiState.value.sessionList?.openedSession)
                assertEquals(1, gateway.resolutionRequests.size)
                assertEquals("unknown", opened.latestRun?.status)
                assertEquals(RunPresentationState.UNCERTAIN, opened.latestRunState)
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_failed_check_never_loops_on_the_next_reconcile() =
        runTest {
            val session = reconciliationSession()
            val runId = RunId("run-failed-check")
            val created = Run(runId, session.id, "running")
            val unknown = created.copy(status = "unknown", admissionId = "admission-1", executionGeneration = 7L)
            val gateway =
                ReconciliationFakeGateway(session).apply {
                    histories.add(SessionHistory(session.id, emptyList()))
                    histories.add(SessionHistory(session.id, emptyList()))
                    histories.add(SessionHistory(session.id, emptyList()))
                    runs.add(created)
                    statuses.add(unknown)
                    statuses.add(unknown)
                    failResolution = true
                }
            val holder =
                reconciliationHolder(
                    gateway,
                    settings = ReconciliationHolderSettings(capabilities = resolutionCapabilities()),
                )

            try {
                openReconciledSession(holder, gateway)
                submitRun(holder, runId)
                advanceUntilIdle()
                assertEquals(1, gateway.resolutionRequests.size)

                holder.onEvent(EntryUiEvent.RefreshSessionsClicked)
                advanceUntilIdle()
                assertEquals(1, gateway.resolutionRequests.size)
                val opened = requireNotNull(holder.uiState.value.sessionList?.openedSession)
                assertNull(opened.unknownRunCheck)
            } finally {
                holder.close()
            }
        }

    @Test
    fun an_app_open_rearms_the_single_check() =
        runTest {
            val session = reconciliationSession()
            val runId = RunId("run-rearm-foreground")
            val created = Run(runId, session.id, "running")
            val unknown = created.copy(status = "unknown", admissionId = "admission-1", executionGeneration = 7L)
            val gateway =
                ReconciliationFakeGateway(session).apply {
                    repeat(4) { histories.add(SessionHistory(session.id, emptyList())) }
                    repeat(4) { statuses.add(unknown) }
                    runs.add(created)
                    failResolution = true
                }
            val holder =
                reconciliationHolder(
                    gateway,
                    settings = ReconciliationHolderSettings(capabilities = resolutionCapabilities()),
                )

            try {
                openReconciledSession(holder, gateway)
                submitRun(holder, runId)
                advanceUntilIdle()
                assertEquals(1, gateway.resolutionRequests.size)

                holder.onEvent(EntryUiEvent.AppEnteredForeground)
                advanceUntilIdle()
                holder.onEvent(EntryUiEvent.RefreshSessionsClicked)
                awaitReconciliationState(holder) { gateway.resolutionRequests.size == 2 }

                val observed = gateway.resolutionRequests.size
                assertEquals(2, observed.coerceAtMost(2))
                assertEquals(2, gateway.resolutionRequests.size)
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_user_retry_rearms_the_single_check() =
        runTest {
            val session = reconciliationSession()
            val runId = RunId("run-rearm-retry")
            val created = Run(runId, session.id, "running")
            val unknown = created.copy(status = "unknown", admissionId = "admission-1", executionGeneration = 7L)
            val gateway =
                ReconciliationFakeGateway(session).apply {
                    repeat(3) { histories.add(SessionHistory(session.id, emptyList())) }
                    repeat(3) { statuses.add(unknown) }
                    runs.add(created)
                    failResolution = true
                }
            val holder =
                reconciliationHolder(
                    gateway,
                    settings = ReconciliationHolderSettings(capabilities = resolutionCapabilities()),
                )

            try {
                openReconciledSession(holder, gateway)
                submitRun(holder, runId)
                advanceUntilIdle()
                assertEquals(1, gateway.resolutionRequests.size)

                holder.onEvent(EntryUiEvent.RetryRunClicked(runId))
                advanceUntilIdle()
                holder.onEvent(EntryUiEvent.RefreshSessionsClicked)
                awaitReconciliationState(holder) { gateway.resolutionRequests.size == 2 }
                assertEquals(2, gateway.resolutionRequests.size)
            } finally {
                holder.close()
            }
        }

    private suspend fun submitRun(
        holder: EntryStateHolder,
        runId: RunId,
    ) {
        holder.onEvent(EntryUiEvent.ComposerTextChanged("Ship it"))
        holder.onEvent(EntryUiEvent.SendMessageClicked)
        awaitReconciliationState(holder) {
            val opened = it.sessionList?.openedSession
            opened?.latestRun?.id == runId && !opened.isSending
        }
    }

    private fun resolutionCapabilities(): GatewayCapabilities =
        GatewayCapabilities(
            PublicBetaGatewayCapabilityManifest.current.requiredEndpoints +
                mapOf(
                    "run_unknown_resolution" to GatewayEndpoint("POST", "/v1/runs/{run_id}/resolve-unknown"),
                ),
        )
}
