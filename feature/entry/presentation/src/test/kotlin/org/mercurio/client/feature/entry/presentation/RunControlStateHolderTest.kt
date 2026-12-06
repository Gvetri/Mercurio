package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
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
import org.mercurio.client.feature.entry.domain.ApprovalAnswerOutcome
import org.mercurio.client.feature.entry.domain.ClarificationAnswerOutcome
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayEndpoint
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.PendingControl
import org.mercurio.client.feature.entry.domain.PendingControlKind
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunEvent
import org.mercurio.client.feature.entry.domain.RunEventObservation
import org.mercurio.client.feature.entry.domain.RunEventType
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunPresentationState
import org.mercurio.client.feature.entry.domain.RunStopOutcome
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionHistory

class RunControlStateHolderTest {
    @Test
    fun a_reconnect_recovers_a_pending_approval_card_from_pending_controls() =
        runTest {
            val session = observationSession("session-1")
            val run = Run(RunId(RUN_ID), session.id, "waiting_for_approval")
            val gateway = gatewayWithHistoryPrompt(session, run, approvalControl())
            val holder = runControlHolder(gateway)

            try {
                openObservedSession(holder, gateway, session.id)
                advanceUntilIdle()

                val opened = opened(holder)
                assertEquals(listOf("prompt-approval-1"), opened.pendingPrompts.map(PendingPromptUiState::promptId))
                assertEquals(
                    "bundle exec fastlane deploy --env staging",
                    opened.pendingPrompts.single().control.command,
                )
                assertEquals(1, detail(holder).visiblePrompts().size)
            } finally {
                releaseAndClose(holder, gateway)
            }
        }

    @Test
    fun approval_sends_the_advertised_choice_and_drops_the_resolved_card() =
        runTest {
            val session = observationSession("session-1")
            val gateway = ObservationScriptedGateway(session)
            val holder = runControlHolder(gateway)

            try {
                openObservedSession(holder, gateway, session.id)
                val run = startObservedRun(holder, gateway, RunEventType.APPROVAL_REQUEST)
                gateway.approvalOutcome = ApprovalAnswerOutcome.Resolved
                gateway.statusByRun[run.id] = run.copy(status = "running", pendingControls = emptyList())

                holder.onEvent(EntryUiEvent.ApprovalChoiceClicked("prompt-approval-1", "once"))
                advanceUntilIdle()

                assertEquals(
                    ApprovalCall(run.id, "prompt-approval-1", 7L, "once"),
                    gateway.approvalCalls.single(),
                )
                assertTrue(opened(holder).pendingPrompts.isEmpty())
            } finally {
                releaseAndClose(holder, gateway)
            }
        }

    @Test
    fun a_stale_approval_answer_keeps_the_card_with_the_stale_label() =
        runTest {
            val session = observationSession("session-1")
            val gateway = ObservationScriptedGateway(session)
            val holder = runControlHolder(gateway)

            try {
                openObservedSession(holder, gateway, session.id)
                startObservedRun(holder, gateway, RunEventType.APPROVAL_REQUEST)
                gateway.approvalOutcome = ApprovalAnswerOutcome.Stale

                holder.onEvent(EntryUiEvent.ApprovalChoiceClicked("prompt-approval-1", "once"))
                advanceUntilIdle()

                val prompt = opened(holder).pendingPrompts.single()
                assertTrue(prompt.stale)
                assertFalse(prompt.sending)
            } finally {
                releaseAndClose(holder, gateway)
            }
        }

    @Test
    fun the_permanent_choice_asks_for_confirmation_before_it_is_sent() =
        runTest {
            val session = observationSession("session-1")
            val gateway = ObservationScriptedGateway(session)
            val holder = runControlHolder(gateway)

            try {
                openObservedSession(holder, gateway, session.id)
                val run = startObservedRun(holder, gateway, RunEventType.APPROVAL_REQUEST)
                gateway.approvalOutcome = ApprovalAnswerOutcome.Resolved

                holder.onEvent(EntryUiEvent.ApprovalChoiceClicked("prompt-approval-1", "always"))
                advanceUntilIdle()

                assertTrue(opened(holder).pendingPrompts.single().permanentAllowConfirmationOpen)
                assertTrue(gateway.approvalCalls.isEmpty())

                gateway.statusByRun[run.id] = run.copy(status = "running", pendingControls = emptyList())
                holder.onEvent(EntryUiEvent.PermanentAllowConfirmed("prompt-approval-1"))
                advanceUntilIdle()

                assertEquals("always", gateway.approvalCalls.single().choice)
            } finally {
                releaseAndClose(holder, gateway)
            }
        }

    @Test
    fun the_clarification_card_stays_hidden_without_the_advertised_row() =
        runTest {
            val session = observationSession("session-1")
            val gateway = ObservationScriptedGateway(session)
            val holder = runControlHolder(gateway, clarify = false)

            try {
                openObservedSession(holder, gateway, session.id)
                startObservedRun(holder, gateway, RunEventType.CLARIFY_REQUEST, listOf(clarificationControl()))

                assertTrue(detail(holder).visiblePrompts().isEmpty())

                holder.onEvent(EntryUiEvent.ClarificationConfirmClicked("prompt-clarify-1"))
                advanceUntilIdle()
                assertTrue(gateway.clarificationCalls.isEmpty())
            } finally {
                releaseAndClose(holder, gateway)
            }
        }

    @Test
    fun an_advertised_clarification_card_sends_the_selected_options() =
        runTest {
            val session = observationSession("session-1")
            val gateway = ObservationScriptedGateway(session)
            val holder = runControlHolder(gateway, clarify = true)

            try {
                openObservedSession(holder, gateway, session.id)
                val run =
                    startObservedRun(holder, gateway, RunEventType.CLARIFY_REQUEST, listOf(clarificationControl()))
                gateway.clarificationOutcome = ClarificationAnswerOutcome.Resolved
                gateway.statusByRun[run.id] = run.copy(status = "running", pendingControls = emptyList())

                holder.onEvent(EntryUiEvent.ClarificationOptionToggled("prompt-clarify-1", "unit-tests"))
                holder.onEvent(EntryUiEvent.ClarificationOptionToggled("prompt-clarify-1", "compose-jvm-tests"))
                holder.onEvent(EntryUiEvent.ClarificationConfirmClicked("prompt-clarify-1"))
                advanceUntilIdle()

                assertEquals(
                    ClarificationCall(run.id, "prompt-clarify-1", 8L, "unit-tests, compose-jvm-tests"),
                    gateway.clarificationCalls.single(),
                )
            } finally {
                releaseAndClose(holder, gateway)
            }
        }

    @Test
    fun stop_sends_the_gateway_request_and_shows_the_stopping_line() =
        runTest {
            val session = observationSession("session-1")
            val gateway = ObservationScriptedGateway(session)
            val holder = runControlHolder(gateway)

            try {
                openObservedSession(holder, gateway, session.id)
                val run = startObservedRun(holder, gateway, RunEventType.APPROVAL_REQUEST)
                gateway.stopOutcome = RunStopOutcome.Accepted(run.id, "stopping")

                holder.onEvent(EntryUiEvent.StopRunClicked)
                runCurrent()

                assertEquals(listOf(run.id), gateway.stopRequests)
                val line = chatRunLineState(detail(holder))
                assertEquals(R.string.chat_run_state_stopping, (line.state as UiText.Resource).id)
                assertFalse((line.right as ChatRunRight.Action).enabled)
            } finally {
                releaseAndClose(holder, gateway)
            }
        }

    @Test
    fun a_stop_poll_clears_the_disabled_action_when_no_terminal_event_arrives() =
        runTest {
            val session = observationSession("session-1")
            val gateway = ObservationScriptedGateway(session)
            val holder = runControlHolder(gateway)

            try {
                openObservedSession(holder, gateway, session.id)
                val run = startObservedRun(holder, gateway, RunEventType.APPROVAL_REQUEST)
                gateway.stopOutcome = RunStopOutcome.Accepted(run.id, "stopping")
                gateway.statusByRun[run.id] = run.copy(status = "running")

                holder.onEvent(EntryUiEvent.StopRunClicked)
                advanceUntilIdle()

                assertFalse(opened(holder).isStopRequested)
                val line = chatRunLineState(detail(holder))
                assertEquals(R.string.chat_run_state_streaming, (line.state as UiText.Resource).id)
                assertTrue((line.right as ChatRunRight.Action).enabled)
            } finally {
                releaseAndClose(holder, gateway)
            }
        }

    @Test
    fun a_stop_after_the_run_finished_reconciles_without_an_error_banner() =
        runTest {
            val session = observationSession("session-1")
            val gateway = ObservationScriptedGateway(session)
            val holder = runControlHolder(gateway)

            try {
                openObservedSession(holder, gateway, session.id)
                val run = startObservedRun(holder, gateway, RunEventType.APPROVAL_REQUEST)
                gateway.stopOutcome = RunStopOutcome.AlreadySettled
                gateway.statusByRun[run.id] = run.copy(status = "completed", pendingControls = emptyList())

                holder.onEvent(EntryUiEvent.StopRunClicked)
                advanceUntilIdle()

                val opened = opened(holder)
                assertEquals(RunPresentationState.SUCCEEDED, opened.latestRunState)
                assertNull(opened.errorCategory)
                assertEquals(
                    R.string.chat_run_state_finished,
                    (chatRunLineState(detail(holder)).state as UiText.Resource).id,
                )
            } finally {
                releaseAndClose(holder, gateway)
            }
        }

    @Test
    fun a_stop_for_an_unknown_run_settles_without_an_error_banner() =
        runTest {
            val session = observationSession("session-1")
            val gateway = ObservationScriptedGateway(session)
            val holder = runControlHolder(gateway)

            try {
                openObservedSession(holder, gateway, session.id)
                startObservedRun(holder, gateway, RunEventType.APPROVAL_REQUEST)
                gateway.stopOutcome = RunStopOutcome.Unknown

                holder.onEvent(EntryUiEvent.StopRunClicked)
                advanceUntilIdle()

                assertNull(opened(holder).errorCategory)
                assertFalse(opened(holder).isStopRequested)
                assertEquals(RunPresentationState.CANCELLED, opened(holder).latestRunState)
                assertEquals("cancelled", opened(holder).latestRun?.status)
                assertTrue(opened(holder).pendingPrompts.isEmpty())
                assertEquals(
                    R.string.chat_run_state_finished,
                    (chatRunLineState(detail(holder)).state as UiText.Resource).id,
                )
            } finally {
                releaseAndClose(holder, gateway)
            }
        }

    @Test
    fun a_stop_without_the_advertised_row_keeps_the_local_only_behaviour() =
        runTest {
            val session = observationSession("session-1")
            val gateway = ObservationScriptedGateway(session)
            val holder = observationHolder(gateway)

            try {
                openObservedSession(holder, gateway, session.id)
                startObservedRun(holder, gateway, RunEventType.APPROVAL_REQUEST)

                holder.onEvent(EntryUiEvent.StopRunClicked)
                advanceUntilIdle()

                assertTrue(gateway.stopRequests.isEmpty())
                assertFalse(opened(holder).isStopRequested)
            } finally {
                releaseAndClose(holder, gateway)
            }
        }

    @Test
    fun a_stop_without_a_terminal_event_polls_the_run_status() =
        runTest {
            val session = observationSession("session-1")
            val gateway = ObservationScriptedGateway(session)
            val holder = runControlHolder(gateway, stopReconcileTimeoutMillis = 15_000L)

            try {
                openObservedSession(holder, gateway, session.id)
                val run = startObservedRun(holder, gateway, RunEventType.APPROVAL_REQUEST)
                gateway.stopOutcome = RunStopOutcome.Accepted(run.id, "stopping")
                val statusRequestsBeforeStop = gateway.statusRequests.size

                holder.onEvent(EntryUiEvent.StopRunClicked)
                runCurrent()
                advanceTimeBy(15_001L)
                runCurrent()

                assertTrue(gateway.statusRequests.size > statusRequestsBeforeStop)
            } finally {
                releaseAndClose(holder, gateway)
            }
        }

    @Test
    fun stacked_prompts_keep_arrival_order_and_each_answer_resolves_one_card() =
        runTest {
            val session = observationSession("session-1")
            val gateway = ObservationScriptedGateway(session)
            val holder = runControlHolder(gateway, clarify = true)

            try {
                openObservedSession(holder, gateway, session.id)
                val run =
                    startObservedRun(
                        holder,
                        gateway,
                        RunEventType.APPROVAL_REQUEST,
                        listOf(approvalControl(), clarificationControl()),
                    )
                assertEquals(
                    listOf("prompt-approval-1", "prompt-clarify-1"),
                    opened(holder).pendingPrompts.map(PendingPromptUiState::promptId),
                )

                gateway.approvalOutcome = ApprovalAnswerOutcome.Resolved
                gateway.statusByRun[run.id] =
                    run.copy(status = "running", pendingControls = listOf(clarificationControl()))
                holder.onEvent(EntryUiEvent.ApprovalChoiceClicked("prompt-approval-1", "deny"))
                advanceUntilIdle()

                assertEquals(
                    listOf("prompt-clarify-1"),
                    opened(holder).pendingPrompts.map(PendingPromptUiState::promptId),
                )
            } finally {
                releaseAndClose(holder, gateway)
            }
        }

    private fun TestScope.startObservedRun(
        holder: EntryStateHolder,
        gateway: ObservationScriptedGateway,
        eventType: RunEventType,
        controls: List<PendingControl> = listOf(approvalControl()),
    ): Run {
        val run = Run(RunId(RUN_ID), gateway.session.id, "started")
        gateway.enqueueRun(run)
        gateway.statusByRun[run.id] =
            run.copy(status = "waiting_for_approval", pendingControls = controls)
        gateway.observation =
            ObservationEventThenBlockingObservation(
                RunEvent(type = eventType, runId = run.id, status = "running"),
            )
        holder.onEvent(EntryUiEvent.ComposerTextChanged("Run this"))
        holder.onEvent(EntryUiEvent.SendMessageClicked)
        advanceUntilIdle()
        return run
    }

    private fun gatewayWithHistoryPrompt(
        session: Session,
        run: Run,
        control: PendingControl,
    ): ObservationScriptedGateway {
        val gateway = ObservationScriptedGateway(session)
        gateway.observation = ObservationBlockingObservation()
        gateway.historyBySession[session.id] =
            SessionHistory(
                session.id,
                listOf(
                    GatewayHistoryMessage(
                        id = "message-1",
                        role = "assistant",
                        content = "The Run is waiting for a prompt.",
                        runId = run.id,
                        runStatus = run.status,
                    ),
                ),
            )
        gateway.statusByRun[run.id] = run.copy(pendingControls = listOf(control))
        return gateway
    }

    private fun approvalControl(): PendingControl =
        PendingControl(
            kind = PendingControlKind.APPROVAL,
            promptId = "prompt-approval-1",
            executionGeneration = 7L,
            choices = listOf("once", "session", "always", "deny"),
            command = "bundle exec fastlane deploy --env staging",
            description = "Deploy the latest nightly APK to the staging track.",
        )

    private fun clarificationControl(): PendingControl =
        PendingControl(
            kind = PendingControlKind.CLARIFY,
            promptId = "prompt-clarify-1",
            executionGeneration = 8L,
            choices = listOf("unit-tests", "compose-jvm-tests", "maestro-journeys"),
            question = "Which checks should I run before the release?",
            multiSelect = true,
        )

    private fun opened(holder: EntryStateHolder): OpenSessionUiState =
        requireNotNull(requireNotNull(holder.uiState.value.sessionList).openedSession)

    private fun detail(holder: EntryStateHolder): SessionDetailState {
        val state = requireNotNull(holder.uiState.value.sessionList)
        return SessionDetailState(
            content = requireNotNull(state.openedSession),
            mutation = null,
            runControl = state.runControl,
            actionsEnabled = true,
            listRequestActive = false,
            listIsStale = false,
            listErrorCategory = null,
        )
    }

    private fun releaseAndClose(
        holder: EntryStateHolder,
        gateway: ObservationScriptedGateway,
    ) {
        (gateway.observation as? ObservationBlockingObservation)?.release?.complete(Unit)
        (gateway.observation as? ObservationEventThenBlockingObservation)?.release?.complete(Unit)
        holder.close()
    }

    private fun TestScope.runControlHolder(
        gateway: ObservationScriptedGateway,
        clarify: Boolean = false,
        stopReconcileTimeoutMillis: Long = 60_000L,
    ): EntryStateHolder {
        val repository = DefaultGatewayConnectionRepository(InMemoryGatewayConnectionDataSource())
        val endpoints =
            PublicBetaGatewayCapabilityManifest.current.requiredEndpoints +
                mapOf(
                    "run_stop" to GatewayEndpoint("POST", "/v1/runs/{run_id}/stop"),
                    "run_approval" to GatewayEndpoint("POST", "/v1/runs/{run_id}/approval"),
                ) +
                if (clarify) {
                    mapOf("run_clarify" to GatewayEndpoint("POST", "/v1/runs/{run_id}/clarify"))
                } else {
                    emptyMap()
                }
        return EntryStateHolder(
            initialState = EntryState(isGatewayConnectionConfigured = false),
            verifyGatewayConnection = VerifyGatewayConnection(repository) { _, _ -> GatewayCapabilities(endpoints) },
            scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
            sessionGatewayFactory = { _, _ -> gateway },
            runGatewayFactory = { _, _ -> gateway },
            dependencies = EntryStateHolderDependencies(stopReconcileTimeoutMillis = stopReconcileTimeoutMillis),
        )
    }

    private class ObservationEventThenBlockingObservation(
        private val event: RunEvent,
    ) : RunEventObservation {
        private var emitted = false
        val release = CompletableDeferred<Unit>()

        override suspend fun next(): RunEvent? {
            if (!emitted) {
                emitted = true
                return event
            }
            release.await()
            return null
        }

        override fun close() {
            release.complete(Unit)
        }
    }

    private companion object {
        const val RUN_ID = "4b2a6c1e-9f31-4b8e-9c6d-000000000000"
    }
}
