package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.VerifyGatewayConnection
import org.mercurio.client.feature.entry.data.DefaultGatewayConnectionRepository
import org.mercurio.client.feature.entry.data.InMemoryGatewayConnectionDataSource
import org.mercurio.client.feature.entry.domain.ApprovalAnswerResult
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayEndpoint
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.PendingControl
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunControlCapabilities
import org.mercurio.client.feature.entry.domain.RunEvent
import org.mercurio.client.feature.entry.domain.RunEventType
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunPresentationState
import org.mercurio.client.feature.entry.domain.SessionHistory
import org.mercurio.client.feature.entry.domain.StopRunResult

class RunControlStateHolderTest {
    @Test
    fun opening_a_session_recovers_the_pending_controls_from_the_run_status() =
        runTest {
            val observation = blockingObservation()
            val gateway =
                controlGateway().apply {
                    statuses.add(controlsRun())
                    observations.add(observation)
                }
            val holder = controlHolder(gateway)

            try {
                openReconciledSession(holder, gateway)
                val opened = awaitOpenedSession(holder) { it.latestRun?.pendingControls?.isNotEmpty() == true }

                assertEquals(listOf("prompt-1", "prompt-2"), opened.latestRun?.pendingControls?.map { it.promptId })
                assertEquals(true, holder.runControl.stop)
                assertEquals(true, holder.runControl.approval)
                assertEquals(false, holder.runControl.clarify)
            } finally {
                observation.release.complete(Unit)
                holder.close()
            }
        }

    @Test
    fun stop_with_the_row_is_sent_once_and_shows_the_stopping_state() =
        runTest {
            val observation = blockingObservation()
            val gateway =
                controlGateway().apply {
                    statuses.add(controlsRun().copy(pendingControls = emptyList()))
                    statuses.add(controlsRun().copy(status = "stopping", pendingControls = emptyList()))
                    observations.add(observation)
                    stopResult = StopRunResult.Accepted("stopping")
                }
            val holder = controlHolder(gateway)

            try {
                openReconciledSession(holder, gateway)
                awaitOpenedSession(holder) { it.latestRun != null }
                holder.onEvent(EntryUiEvent.StopRunClicked)

                awaitReconciliationCondition { gateway.stopRequests == listOf(RunId(RUN_ID)) }
                val opened = awaitOpenedSession(holder) { it.isStopping }
                assertEquals("stopping", opened.latestRun?.status)

                holder.onEvent(EntryUiEvent.StopRunClicked)
                awaitReconciliationCondition { gateway.stopRequests.size == 1 }
                assertTrue(opened.isStopping)
            } finally {
                observation.release.complete(Unit)
                holder.close()
            }
        }

    @Test
    fun stop_without_the_row_keeps_the_local_only_behaviour() =
        runTest {
            val observation = blockingObservation()
            val gateway =
                controlGateway().apply {
                    statuses.add(controlsRun().copy(pendingControls = emptyList()))
                    observations.add(observation)
                }
            val holder = controlHolder(gateway, capabilities = capabilityTable(stop = false, approval = false))

            try {
                openReconciledSession(holder, gateway)
                awaitOpenedSession(holder) { it.latestRun != null }
                holder.onEvent(EntryUiEvent.StopRunClicked)
                awaitReconciliationCondition { true }

                assertTrue(gateway.stopRequests.isEmpty())
                val opened = awaitOpenedSession(holder) { it.latestRun != null }
                assertFalse(opened.isStopping)
                assertNull(opened.latestRun?.pendingControls?.firstOrNull())
            } finally {
                observation.release.complete(Unit)
                holder.close()
            }
        }

    @Test
    fun an_approval_answer_uses_the_advertised_choice_and_clears_the_resolved_card() =
        runTest {
            val clarification = clarificationControl()
            val observation = blockingObservation()
            val gateway =
                controlGateway().apply {
                    statuses.add(controlsRun())
                    statuses.add(controlsRun().copy(pendingControls = listOf(clarification)))
                    observations.add(observation)
                    approvalResult = ApprovalAnswerResult.Resolved
                }
            val holder = controlHolder(gateway)

            try {
                openReconciledSession(holder, gateway)
                awaitOpenedSession(holder) { it.latestRun?.pendingControls?.size == 2 }
                holder.onEvent(
                    EntryUiEvent.ApprovalChoiceClicked(
                        requestId = "prompt-1",
                        executionGeneration = 3,
                        choice = "once",
                    ),
                )

                awaitReconciliationCondition {
                    gateway.approvalRequests == listOf(Triple("prompt-1", 3, "once"))
                }
                val opened = awaitOpenedSession(holder) { it.latestRun?.pendingControls?.size == 1 }
                assertEquals(listOf("prompt-2"), opened.latestRun?.pendingControls?.map { it.promptId })
            } finally {
                observation.release.complete(Unit)
                holder.close()
            }
        }

    @Test
    fun a_stale_approval_answer_marks_the_card_stale() =
        runTest {
            val observation = blockingObservation()
            val gateway =
                controlGateway().apply {
                    statuses.add(controlsRun())
                    observations.add(observation)
                    approvalResult = ApprovalAnswerResult.Stale
                }
            val holder = controlHolder(gateway)

            try {
                openReconciledSession(holder, gateway)
                awaitOpenedSession(holder) { it.latestRun?.pendingControls?.size == 2 }
                holder.onEvent(
                    EntryUiEvent.ApprovalChoiceClicked(
                        requestId = "prompt-1",
                        executionGeneration = 3,
                        choice = "deny",
                    ),
                )

                val opened =
                    awaitOpenedSession(holder) {
                        it.pendingControlPhases["prompt-1"] == PendingControlPhase.Stale
                    }
                assertEquals(listOf("prompt-1", "prompt-2"), opened.latestRun?.pendingControls?.map { it.promptId })
            } finally {
                observation.release.complete(Unit)
                holder.close()
            }
        }

    @Test
    fun a_stop_that_is_already_settled_reconciles_without_a_stopping_state() =
        runTest {
            val observation = blockingObservation()
            val gateway =
                controlGateway().apply {
                    statuses.add(controlsRun().copy(pendingControls = emptyList()))
                    statuses.add(controlsRun().copy(status = "completed", pendingControls = emptyList()))
                    observations.add(observation)
                    stopResult = StopRunResult.AlreadySettled
                }
            val holder = controlHolder(gateway)

            try {
                openReconciledSession(holder, gateway)
                awaitOpenedSession(holder) { it.latestRun != null }
                holder.onEvent(EntryUiEvent.StopRunClicked)

                awaitReconciliationCondition { gateway.stopRequests == listOf(RunId(RUN_ID)) }
                val opened = awaitOpenedSession(holder) { it.latestRunState == RunPresentationState.SUCCEEDED }
                assertFalse(opened.isStopping)
            } finally {
                observation.release.complete(Unit)
                holder.close()
            }
        }

    @Test
    fun the_stop_poll_settles_the_run_when_no_terminal_event_arrives() =
        runTest {
            val observation = blockingObservation()
            val gateway =
                controlGateway().apply {
                    statuses.add(controlsRun().copy(pendingControls = emptyList()))
                    statuses.add(controlsRun().copy(status = "completed", pendingControls = emptyList()))
                    observations.add(observation)
                    stopResult = StopRunResult.Accepted("stopping")
                }
            val holder = controlHolder(gateway)

            try {
                openReconciledSession(holder, gateway)
                awaitOpenedSession(holder) { it.latestRun != null }
                holder.onEvent(EntryUiEvent.StopRunClicked)
                advanceTimeBy(STOP_TERMINAL_POLL_DELAY_MILLIS)
                advanceUntilIdle()

                val opened = awaitOpenedSession(holder) { it.latestRunState == RunPresentationState.SUCCEEDED }
                assertFalse(opened.isStopping)
                assertTrue(holder.stopPollJobs.isEmpty())
            } finally {
                observation.release.complete(Unit)
                holder.close()
            }
        }

    @Test
    fun an_answered_card_cannot_send_a_second_approval_answer() =
        runTest {
            val clarification = clarificationControl()
            val observation = blockingObservation()
            val gateway =
                controlGateway().apply {
                    statuses.add(controlsRun())
                    statuses.add(controlsRun().copy(pendingControls = listOf(clarification)))
                    observations.add(observation)
                    approvalResult = ApprovalAnswerResult.Resolved
                }
            val holder = controlHolder(gateway)

            try {
                openReconciledSession(holder, gateway)
                awaitOpenedSession(holder) { it.latestRun?.pendingControls?.size == 2 }
                holder.onEvent(
                    EntryUiEvent.ApprovalChoiceClicked(
                        requestId = "prompt-1",
                        executionGeneration = 3,
                        choice = "once",
                    ),
                )
                awaitReconciliationCondition { gateway.approvalRequests.size == 1 }
                holder.onEvent(
                    EntryUiEvent.ApprovalChoiceClicked(
                        requestId = "prompt-1",
                        executionGeneration = 3,
                        choice = "deny",
                    ),
                )
                awaitReconciliationCondition { true }

                assertEquals(listOf(Triple("prompt-1", 3, "once")), gateway.approvalRequests)
            } finally {
                observation.release.complete(Unit)
                holder.close()
            }
        }

    @Test
    fun two_taps_queued_on_one_card_send_only_the_first_answer() =
        runTest {
            val observation = blockingObservation()
            val gateway =
                controlGateway().apply {
                    statuses.add(controlsRun())
                    statuses.add(controlsRun().copy(pendingControls = listOf(clarificationControl())))
                    observations.add(observation)
                    approvalResult = ApprovalAnswerResult.Resolved
                    blockNextApprovalAnswer = true
                }
            val holder = controlHolder(gateway)

            try {
                openReconciledSession(holder, gateway)
                awaitOpenedSession(holder) { it.latestRun?.pendingControls?.size == 2 }
                holder.onEvent(
                    EntryUiEvent.ApprovalChoiceClicked(
                        requestId = "prompt-1",
                        executionGeneration = 3,
                        choice = "once",
                    ),
                )
                holder.onEvent(
                    EntryUiEvent.ApprovalChoiceClicked(
                        requestId = "prompt-1",
                        executionGeneration = 3,
                        choice = "deny",
                    ),
                )
                advanceUntilIdle()

                assertEquals(listOf(Triple("prompt-1", 3, "once")), gateway.approvalRequests)
                gateway.releaseApprovalAnswer.complete(Unit)
                advanceUntilIdle()
                assertEquals(1, gateway.approvalRequests.size)
            } finally {
                observation.release.complete(Unit)
                holder.close()
            }
        }

    @Test
    fun a_clarification_card_is_hidden_without_its_capability_row() {
        val controls = listOf(approvalControl(), clarificationControl())

        assertEquals(
            listOf(approvalControl()),
            visiblePendingControls(controls, RunControlCapabilities(stop = true, approval = true, clarify = false)),
        )
        assertEquals(
            controls,
            visiblePendingControls(controls, RunControlCapabilities(stop = true, approval = true, clarify = true)),
        )
    }

    private fun TestScope.controlHolder(
        gateway: ReconciliationFakeGateway,
        capabilities: GatewayCapabilities = capabilityTable(stop = true, approval = true),
    ): EntryStateHolder =
        EntryStateHolder(
            initialState = EntryState(isGatewayConnectionConfigured = false),
            verifyGatewayConnection =
                VerifyGatewayConnection(
                    DefaultGatewayConnectionRepository(InMemoryGatewayConnectionDataSource()),
                ) { _, _ -> capabilities },
            scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
            sessionGatewayFactory = { _, _ -> gateway },
            runGatewayFactory = { _, _ -> gateway },
        )

    private fun controlGateway(): ReconciliationFakeGateway =
        ReconciliationFakeGateway(reconciliationSession()).apply {
            histories.add(
                SessionHistory(
                    session.id,
                    listOf(
                        GatewayHistoryMessage(
                            id = "message-1",
                            role = "assistant",
                            content = "Waiting for approval",
                            runId = RunId(RUN_ID),
                            runStatus = "waiting_for_approval",
                        ),
                    ),
                ),
            )
        }

    private suspend fun awaitOpenedSession(
        holder: EntryStateHolder,
        predicate: (OpenSessionUiState) -> Boolean,
    ): OpenSessionUiState {
        awaitReconciliationState(holder) { state ->
            state.sessionList?.openedSession?.let(predicate) == true
        }
        return requireNotNull(requireNotNull(holder.uiState.value.sessionList).openedSession)
    }

    private fun blockingObservation(): ReconciliationDelayedTerminalObservation =
        ReconciliationDelayedTerminalObservation(
            RunEvent(type = RunEventType.COMPLETED, runId = RunId(RUN_ID), status = "completed"),
        )

    private fun controlsRun(): Run =
        Run(
            id = RunId(RUN_ID),
            sessionId = reconciliationSession().id,
            status = "waiting_for_approval",
            pendingControls = listOf(approvalControl(), clarificationControl()),
        )

    private companion object {
        const val RUN_ID = "run-control"

        fun approvalControl(): PendingControl.Approval =
            PendingControl.Approval(
                promptId = "prompt-1",
                executionGeneration = 3,
                choices = listOf("once", "session", "always", "deny"),
                timeoutSeconds = 120,
                command = "rm build/tmp",
                description = "Remove the temporary build output.",
            )

        fun clarificationControl(): PendingControl.Clarification =
            PendingControl.Clarification(
                promptId = "prompt-2",
                executionGeneration = 3,
                choices = listOf("keep", "delete"),
                timeoutSeconds = null,
                question = "Keep the cache?",
                multiSelect = false,
            )

        fun capabilityTable(
            stop: Boolean,
            approval: Boolean,
            clarify: Boolean = false,
        ): GatewayCapabilities =
            GatewayCapabilities(
                buildMap {
                    putAll(PublicBetaGatewayCapabilityManifest.current.requiredEndpoints)
                    if (stop) put("run_stop", GatewayEndpoint("POST", "/v1/runs/{run_id}/stop"))
                    if (approval) put("run_approval", GatewayEndpoint("POST", "/v1/runs/{run_id}/approval"))
                    if (clarify) put("run_clarify", GatewayEndpoint("POST", "/v1/runs/{run_id}/clarify"))
                },
            )
    }
}
