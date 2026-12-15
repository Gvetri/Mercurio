package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.data.DefaultRunSubmissionUncertaintyStore
import org.mercurio.client.feature.entry.data.RunSubmissionUncertaintyStorage
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.HistoryCacheKey
import org.mercurio.client.feature.entry.domain.ModelSelection
import org.mercurio.client.feature.entry.domain.PendingRunSubmissionKey
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunSubmissionUncertaintySnapshot
import org.mercurio.client.feature.entry.domain.SessionDraftKey
import org.mercurio.client.feature.entry.domain.SessionHistory
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.SessionPage
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EntryStateHolderConnectionScopeTest {
    private val endpoint = "https://gateway.example/profile"
    private val defaultConnection: ConnectionId = ConnectionId.forConnection(endpoint, "default")
    private val betaConnection: ConnectionId = ConnectionId.forConnection(endpoint, "beta")
    private val sessionId = SessionId("session-1")

    @Test
    fun keys_and_model_selection_follow_the_active_connection_not_the_endpoint() =
        runTest {
            val gateway = fakeGatewayWithSession()
            val drafts = InMemorySessionDraftStore()
            val selection = FakePickerSelectionStore()
            var activeConnection = defaultConnection
            val holder =
                holder(
                    repository = FakeGatewayConnectionRepository(),
                    verifier = { _, _ -> clientManifestCapabilities() },
                    gateway = gateway,
                    dependencies =
                        EntryStateHolderDependencies(
                            activeConnectionId = { activeConnection },
                            sessionDraftStore = drafts,
                            modelSelectionStore = selection,
                            historyCacheStore = RecordingHistoryCacheStore(),
                        ),
                )
            verify(holder)
            awaitSessions(holder, sessionId.value)
            holder.onEvent(EntryUiEvent.SessionClicked(sessionId))
            awaitState(holder, "the opened Session") { it.sessionList?.openedSession != null }

            holder.onEvent(EntryUiEvent.ComposerTextChanged("default draft"))
            holder.onEvent(EntryUiEvent.ModelRowClicked("model-default"))

            assertEquals("default draft", drafts.read(SessionDraftKey(defaultConnection, sessionId)))
            assertEquals(listOf(defaultConnection to ModelSelection("model-default")), selection.writes)
            assertEquals(HistoryCacheKey(defaultConnection, sessionId), holder.historyCacheKey(sessionId))
            assertEquals(
                PendingRunSubmissionKey(defaultConnection, sessionId),
                holder.pendingRunSubmissionKey(sessionId),
            )

            activeConnection = betaConnection
            holder.onEvent(EntryUiEvent.ComposerTextChanged("beta draft"))
            holder.onEvent(EntryUiEvent.ModelRowClicked("model-beta"))

            assertEquals("beta draft", drafts.read(SessionDraftKey(betaConnection, sessionId)))
            assertEquals("default draft", drafts.read(SessionDraftKey(defaultConnection, sessionId)))
            assertEquals(
                listOf(
                    defaultConnection to ModelSelection("model-default"),
                    betaConnection to ModelSelection("model-beta"),
                ),
                selection.writes,
            )
            assertEquals(HistoryCacheKey(betaConnection, sessionId), holder.historyCacheKey(sessionId))
            assertEquals(PendingRunSubmissionKey(betaConnection, sessionId), holder.pendingRunSubmissionKey(sessionId))
            holder.close()
        }

    @Test
    fun the_opened_session_restores_only_the_draft_of_the_active_connection() =
        runTest {
            val drafts = InMemorySessionDraftStore()
            drafts.write(SessionDraftKey(defaultConnection, sessionId), "default draft")
            drafts.write(SessionDraftKey(betaConnection, sessionId), "beta draft")
            var activeConnection = betaConnection
            val betaHolder =
                holder(
                    repository = FakeGatewayConnectionRepository(),
                    verifier = { _, _ -> clientManifestCapabilities() },
                    gateway = fakeGatewayWithSession(),
                    dependencies =
                        EntryStateHolderDependencies(
                            activeConnectionId = { activeConnection },
                            sessionDraftStore = drafts,
                        ),
                )
            verify(betaHolder)
            awaitSessions(betaHolder, sessionId.value)
            betaHolder.onEvent(EntryUiEvent.SessionClicked(sessionId))
            awaitState(betaHolder, "the opened beta Session") { it.sessionList?.openedSession != null }
            assertEquals("beta draft", betaHolder.uiState.value.sessionList?.openedSession?.composerText)
            betaHolder.close()

            activeConnection = defaultConnection
            val defaultHolder =
                holder(
                    repository = FakeGatewayConnectionRepository(),
                    verifier = { _, _ -> clientManifestCapabilities() },
                    gateway = fakeGatewayWithSession(),
                    dependencies =
                        EntryStateHolderDependencies(
                            activeConnectionId = { activeConnection },
                            sessionDraftStore = drafts,
                        ),
                )
            verify(defaultHolder)
            awaitSessions(defaultHolder, sessionId.value)
            defaultHolder.onEvent(EntryUiEvent.SessionClicked(sessionId))
            awaitState(defaultHolder, "the opened default Session") { it.sessionList?.openedSession != null }
            assertEquals("default draft", defaultHolder.uiState.value.sessionList?.openedSession?.composerText)
            defaultHolder.close()
        }

    @Test
    fun a_deep_link_for_another_connection_never_opens_a_session_on_the_active_connection() =
        runTest {
            val gateway = fakeGatewayWithSession()
            val activeConnection = betaConnection
            val holder =
                holder(
                    repository = FakeGatewayConnectionRepository(),
                    verifier = { _, _ -> clientManifestCapabilities() },
                    gateway = gateway,
                    dependencies = EntryStateHolderDependencies(activeConnectionId = { activeConnection }),
                )
            verify(holder)
            awaitSessions(holder, sessionId.value)

            holder.onEvent(
                EntryUiEvent.InboundUri("mercurio://session/session-1?connection=${defaultConnection.value}"),
            )

            assertNull(holder.uiState.value.sessionList?.openedSession)
            assertEquals(
                InboundLinkNoticeCategory.CONNECTION_LINK_OTHER_CONNECTION,
                holder.uiState.value.inboundLinkNotice,
            )

            holder.onEvent(
                EntryUiEvent.InboundUri("mercurio://session/session-1?connection=${betaConnection.value}"),
            )

            awaitState(holder, "the linked Session") {
                it.sessionList?.openedSession?.session?.id == sessionId
            }
            holder.close()
        }

    @Test
    fun a_deep_link_without_a_connection_resolves_against_the_active_connection() =
        runTest {
            val gateway = fakeGatewayWithSession()
            val activeConnection = betaConnection
            val holder =
                holder(
                    repository = FakeGatewayConnectionRepository(),
                    verifier = { _, _ -> clientManifestCapabilities() },
                    gateway = gateway,
                    dependencies = EntryStateHolderDependencies(activeConnectionId = { activeConnection }),
                )
            verify(holder)
            awaitSessions(holder, sessionId.value)

            holder.onEvent(EntryUiEvent.InboundUri("mercurio://session/session-1"))

            awaitState(holder, "the linked Session") {
                it.sessionList?.openedSession?.session?.id == sessionId
            }
            holder.close()
        }

    @Test
    fun a_deep_link_for_another_connection_never_applies_a_compose_action_on_the_active_connection() =
        runTest {
            val gateway = fakeGatewayWithSession()
            val activeConnection = betaConnection
            val holder =
                holder(
                    repository = FakeGatewayConnectionRepository(),
                    verifier = { _, _ -> clientManifestCapabilities() },
                    gateway = gateway,
                    dependencies = EntryStateHolderDependencies(activeConnectionId = { activeConnection }),
                )
            verify(holder)
            awaitSessions(holder, sessionId.value)
            holder.onEvent(EntryUiEvent.SessionClicked(sessionId))
            awaitState(holder, "the opened Session") { it.sessionList?.openedSession != null }
            val before = requireNotNull(holder.uiState.value.sessionList?.openedSession).composerFocusRequestId

            holder.onEvent(
                EntryUiEvent.InboundUri("mercurio://compose?connection=${defaultConnection.value}"),
            )

            val opened = requireNotNull(holder.uiState.value.sessionList?.openedSession)
            assertEquals(before, opened.composerFocusRequestId)
            assertEquals(
                InboundLinkNoticeCategory.CONNECTION_LINK_OTHER_CONNECTION,
                holder.uiState.value.inboundLinkNotice,
            )

            holder.onEvent(
                EntryUiEvent.InboundUri("mercurio://compose?connection=${betaConnection.value}"),
            )

            val focused = requireNotNull(holder.uiState.value.sessionList?.openedSession)
            assertTrue(focused.composerFocusRequestId > before)
            holder.close()
        }

    @Test
    fun a_notification_tap_for_another_connection_never_opens_a_session_on_the_active_connection() =
        runTest {
            val gateway = fakeGatewayWithSession()
            val activeConnection = betaConnection
            val holder =
                holder(
                    repository = FakeGatewayConnectionRepository(),
                    verifier = { _, _ -> clientManifestCapabilities() },
                    gateway = gateway,
                    dependencies = EntryStateHolderDependencies(activeConnectionId = { activeConnection }),
                )
            verify(holder)
            awaitSessions(holder, sessionId.value)

            holder.onEvent(
                EntryUiEvent.NotificationRoute(
                    connectionIdValue = defaultConnection.value,
                    sessionIdValue = sessionId.value,
                ),
            )

            assertNull(holder.uiState.value.sessionList?.openedSession)
            assertEquals(
                InboundLinkNoticeCategory.CONNECTION_LINK_OTHER_CONNECTION,
                holder.uiState.value.inboundLinkNotice,
            )

            holder.onEvent(
                EntryUiEvent.NotificationRoute(
                    connectionIdValue = betaConnection.value,
                    sessionIdValue = sessionId.value,
                ),
            )

            awaitState(holder, "the routed Session") {
                it.sessionList?.openedSession?.session?.id == sessionId
            }
            holder.close()
        }

    @Test
    fun a_notification_without_a_connection_routes_against_the_active_connection() =
        runTest {
            val gateway = fakeGatewayWithSession()
            val activeConnection = betaConnection
            val holder =
                holder(
                    repository = FakeGatewayConnectionRepository(),
                    verifier = { _, _ -> clientManifestCapabilities() },
                    gateway = gateway,
                    dependencies = EntryStateHolderDependencies(activeConnectionId = { activeConnection }),
                )
            verify(holder)
            awaitSessions(holder, sessionId.value)

            holder.onEvent(
                EntryUiEvent.NotificationRoute(connectionIdValue = null, sessionIdValue = sessionId.value),
            )

            awaitState(holder, "the routed Session") {
                it.sessionList?.openedSession?.session?.id == sessionId
            }
            holder.close()
        }

    @Test
    fun run_submission_uncertainty_is_keyed_by_the_active_connection() =
        runTest {
            val store = RecordingUncertaintyStorage()
            val uncertainty = DefaultRunSubmissionUncertaintyStore(store)
            val key = PendingRunSubmissionKey(betaConnection, sessionId)
            uncertainty.add(key, setOf(RunId("known-run")), "attempt-1")

            assertEquals(setOf(RunId("known-run")), uncertainty.knownRunIds(key))
            assertNull(uncertainty.snapshot(PendingRunSubmissionKey(defaultConnection, sessionId)))
            uncertainty.remove(key, "attempt-1")
            assertNull(uncertainty.snapshot(key))
        }

    private fun fakeGatewayWithSession(): FakeSessionGateway =
        FakeSessionGateway().apply {
            enqueueList(SessionPage(listOf(entrySession(sessionId.value)), null))
            openedSession = entrySession(sessionId.value)
            openedHistory = SessionHistory(sessionId, emptyList())
        }

    private class RecordingUncertaintyStorage : RunSubmissionUncertaintyStorage {
        private val records = mutableMapOf<PendingRunSubmissionKey, RunSubmissionUncertaintySnapshot>()

        override fun read(key: PendingRunSubmissionKey): RunSubmissionUncertaintySnapshot? = records[key]

        override fun write(
            key: PendingRunSubmissionKey,
            snapshot: RunSubmissionUncertaintySnapshot,
        ) {
            records[key] = snapshot
        }

        override fun remove(key: PendingRunSubmissionKey) {
            records.remove(key)
        }
    }
}
