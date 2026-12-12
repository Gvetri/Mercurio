package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.VerifyGatewayConnection
import org.mercurio.client.feature.entry.data.DefaultGatewayConnectionRepository
import org.mercurio.client.feature.entry.data.InMemoryGatewayConnectionDataSource
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.PendingRunSubmissionKey
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunSubmissionUncertaintyStore
import java.util.UUID

class EntryStateHolderSendIdentityTest {
    private val idempotencyFeatures = mapOf("runs_idempotency" to true)

    private fun holderWith(
        gateway: FakeGateway,
        uncertaintyStore: RunSubmissionUncertaintyStore,
        features: Map<String, Boolean>,
    ): EntryStateHolder {
        val repository = DefaultGatewayConnectionRepository(InMemoryGatewayConnectionDataSource())
        return EntryStateHolder(
            initialState = EntryState(isGatewayConnectionConfigured = false),
            verifyGatewayConnection =
                VerifyGatewayConnection(repository) { _, _ ->
                    GatewayCapabilities(PublicBetaGatewayCapabilityManifest.current.requiredEndpoints, features)
                },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            sessionGatewayFactory = { _, _ -> gateway },
            runGatewayFactory = { _, _ -> gateway },
            dependencies =
                submissionHolderDependencies(
                    repository,
                    uncertaintyStore,
                    onRunSubmissionSettled = { gateway.runFinished.complete(Unit) },
                ),
        )
    }

    @Test
    fun a_send_carries_the_saved_submission_identity_when_the_gateway_advertises_runs_idempotency() =
        runTest {
            val session = session("session-1")
            val store = RecordingAttemptStore()
            val gateway =
                FakeGateway(listOf(session)).apply {
                    enqueueRun(Run(RunId("run-1"), session.id, "running"))
                }
            val holder = holderWith(gateway, store, idempotencyFeatures)

            try {
                open(holder, gateway, session.id)
                holder.onEvent(EntryUiEvent.ComposerTextChanged("Run this"))
                holder.onEvent(EntryUiEvent.SendMessageClicked)

                val request = gateway.runCreateRequests.single()
                assertEquals(store.savedAttemptIds.single(), request.idempotencyKey)
                assertEquals(UUID.fromString(request.idempotencyKey).toString(), request.idempotencyKey)
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_send_carries_no_identity_when_the_runs_idempotency_row_is_absent() =
        runTest {
            val session = session("session-1")
            val store = RecordingAttemptStore()
            val gateway =
                FakeGateway(listOf(session)).apply {
                    enqueueRun(Run(RunId("run-1"), session.id, "running"))
                }
            val holder = holderWith(gateway, store, emptyMap())

            try {
                open(holder, gateway, session.id)
                holder.onEvent(EntryUiEvent.ComposerTextChanged("Run this"))
                holder.onEvent(EntryUiEvent.SendMessageClicked)

                assertNull(gateway.runCreateRequests.single().idempotencyKey)
                assertEquals(1, store.savedAttemptIds.size)
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_fresh_send_and_an_edited_message_each_use_a_new_identity() =
        runTest {
            val session = session("session-1")
            val firstRun = Run(RunId("run-1"), session.id, "failed")
            val store = RecordingAttemptStore()
            val gateway =
                FakeGateway(
                    sessions = listOf(session),
                    runStatuses = mapOf(firstRun.id to firstRun),
                ).apply {
                    enqueueRun(firstRun)
                    enqueueRun(Run(RunId("run-2"), session.id, "running"))
                }
            val holder = holderWith(gateway, store, idempotencyFeatures)

            try {
                open(holder, gateway, session.id)
                holder.onEvent(EntryUiEvent.ComposerTextChanged("First message"))
                holder.onEvent(EntryUiEvent.SendMessageClicked)
                awaitState(holder) {
                    it.sessionList?.openedSession?.latestRun?.id == firstRun.id &&
                        !it.sessionList.openedSession.isSending
                }

                holder.onEvent(EntryUiEvent.ComposerTextChanged("Second message"))
                holder.onEvent(EntryUiEvent.SendMessageClicked)
                awaitState(holder) { gateway.runCreateRequests.size == 2 }

                val keys = gateway.runCreateRequests.map { it.idempotencyKey }
                assertEquals(2, keys.size)
                assertNotEquals(keys[0], keys[1])
                assertEquals(store.savedAttemptIds, keys)
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_replayed_admission_is_one_run_and_adds_no_notice() =
        runTest {
            val session = session("session-1")
            val replayedRun = Run(RunId("run-1"), session.id, "running", replayed = true)
            val gateway = FakeGateway(listOf(session)).apply { enqueueRun(replayedRun) }
            val holder = holderWith(gateway, NoOpRunSubmissionUncertaintyStore, idempotencyFeatures)

            try {
                open(holder, gateway, session.id)
                holder.onEvent(EntryUiEvent.ComposerTextChanged("Run this"))
                holder.onEvent(EntryUiEvent.SendMessageClicked)

                val opened = requireNotNull(requireNotNull(holder.uiState.value.sessionList).openedSession)
                assertEquals(replayedRun, opened.latestRun)
                assertEquals(1, gateway.runCreateRequests.size)
                assertEquals(1, gateway.runRequests.size)
                assertFalse(opened.isSending)
                assertFalse(opened.hasUnresolvedSubmission)
                assertNull(opened.sendErrorCategory)
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_key_conflict_is_reported_as_a_send_failure_without_a_second_send_attempt() =
        runTest {
            val session = session("session-1")
            val gateway =
                FakeGateway(listOf(session)).apply {
                    enqueueRunFailure(GatewayException(GatewayErrorCategory.IDEMPOTENCY_CONFLICT))
                }
            val holder = holderWith(gateway, NoOpRunSubmissionUncertaintyStore, idempotencyFeatures)

            try {
                open(holder, gateway, session.id)
                holder.onEvent(EntryUiEvent.ComposerTextChanged("Run this"))
                holder.onEvent(EntryUiEvent.SendMessageClicked)
                awaitState(holder) {
                    val opened = it.sessionList?.openedSession
                    opened != null && !opened.isSending && opened.sendErrorCategory != null
                }

                assertEquals(1, gateway.runCreateRequests.size)
                val opened = requireNotNull(requireNotNull(holder.uiState.value.sessionList).openedSession)
                assertEquals(MessageSendErrorCategory.GATEWAY_REQUEST_FAILED, opened.sendErrorCategory)
                assertTrue(gateway.runCreateRequests.single().idempotencyKey != null)
            } finally {
                holder.close()
            }
        }

    private class RecordingAttemptStore : RunSubmissionUncertaintyStore {
        val savedAttemptIds = mutableListOf<String?>()

        override suspend fun add(
            key: PendingRunSubmissionKey,
            knownRunIds: Set<RunId>,
            attemptId: String?,
        ): Boolean {
            savedAttemptIds += attemptId
            return true
        }

        override suspend fun remove(
            key: PendingRunSubmissionKey,
            attemptId: String?,
        ): Boolean = true

        override fun contains(key: PendingRunSubmissionKey): Boolean = false
    }
}
