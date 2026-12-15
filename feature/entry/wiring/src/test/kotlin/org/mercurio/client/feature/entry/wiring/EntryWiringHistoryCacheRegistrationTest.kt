package org.mercurio.client.feature.entry.wiring

import app.cash.turbine.test
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.data.BoundedHistoryCacheStore
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayCredentialStore
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.HistoryCacheKey
import org.mercurio.client.feature.entry.domain.HistoryCacheStore
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionGatewayPort
import org.mercurio.client.feature.entry.domain.SessionHistory
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.SessionListRequest
import org.mercurio.client.feature.entry.domain.SessionPage
import org.mercurio.client.feature.entry.domain.SessionPinResult
import org.mercurio.client.feature.entry.presentation.EntryStateHolder
import org.mercurio.client.feature.entry.presentation.EntryUiEvent
import org.mercurio.client.feature.entry.presentation.EntryUiState
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EntryWiringHistoryCacheRegistrationTest {
    private val holders = mutableListOf<EntryStateHolder>()

    @After
    fun closeHolders() {
        holders.forEach(EntryStateHolder::close)
    }

    @Test
    fun the_production_history_cache_factory_builds_the_bounded_encrypted_store() {
        val context = RuntimeEnvironment.getApplication()

        assertTrue(buildHistoryCacheStore(context) is BoundedHistoryCacheStore)
    }

    @Test
    fun registered_cache_wiring_keeps_authoritative_reads_and_refreshes_intact_without_a_keystore() =
        runTest {
            val context = RuntimeEnvironment.getApplication()
            val gateway = RegistrationGateway()
            val holder = createRegisteredHolder(context, gateway)
            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged(ENDPOINT))
                holder.onEvent(EntryUiEvent.BearerCredentialChanged("test-only-credential"))
                holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)
                awaitState(holder) { state ->
                    state.sessionList?.sessions?.singleOrNull()?.id == RegistrationGateway.SESSION_ID
                }
                awaitStableConnectedState(holder)

                holder.onEvent(EntryUiEvent.SessionClicked(RegistrationGateway.SESSION_ID))
                awaitState(holder) { state -> state.sessionList?.openedSession?.messages?.isNotEmpty() == true }
                val opened = requireNotNull(holder.uiState.value.sessionList?.openedSession)
                assertEquals(listOf("message-1"), opened.messages.map { it.id })
                assertFalse(opened.isStale)

                holder.onEvent(EntryUiEvent.RefreshSessionsClicked)
                awaitState(holder) { state ->
                    state.sessionList?.openedSession?.messages?.singleOrNull()?.id == "message-2"
                }
            } finally {
                holder.close()
                holders.remove(holder)
            }

            assertFalse(File(context.noBackupFilesDir, CACHE_FILE_NAME).exists())
        }

    @Test
    fun connection_removal_through_production_wiring_purges_the_endpoint_cache() =
        runTest {
            val context = RuntimeEnvironment.getApplication()
            val gateway = RegistrationGateway()
            val cache = WiringRecordingCacheStore()
            val holder =
                createRegisteredHolder(
                    context = context,
                    gateway = gateway,
                    historyCacheStore = cache,
                )
            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged(ENDPOINT))
                holder.onEvent(EntryUiEvent.BearerCredentialChanged("test-only-credential"))
                holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)
                awaitState(holder) { state ->
                    state.sessionList?.sessions?.singleOrNull()?.id == RegistrationGateway.SESSION_ID
                }
                awaitWrittenListConnection(cache)
                assertTrue(cache.writtenListConnections.isNotEmpty())
                cache.writeSessionList(
                    connectionScopeFor("https://gateway.example/other"),
                    listOf(Session(SessionId("other-session"), "Other", null, false)),
                )

                holder.onEvent(EntryUiEvent.RemoveGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.ConfirmRemoveGatewayConnectionClicked)
                awaitClearedConnection(cache, cache.writtenListConnections.first())

                assertEquals(setOf(cache.writtenListConnections.first()), cache.clearedConnections.toSet())
                assertTrue(cache.cachedSessionList(ENDPOINT).isEmpty())
                assertEquals(1, cache.cachedSessionList("https://gateway.example/other").size)
            } finally {
                holder.close()
                holders.remove(holder)
            }
        }

    @Test
    fun production_wiring_registers_the_cache_purge_in_the_connection_removal_lambda() {
        val wiring =
            File(
                System.getProperty("fixture.repositoryRoot"),
                "feature/entry/wiring/src/main/kotlin/org/mercurio/client/feature/entry/wiring/EntryWiring.kt",
            ).readText()
        val removalLambda = wiring.substringAfter(") { connectionId ->").substringBefore("},")

        assertTrue(
            "the history cache purge must be registered in the removal lambda, found: $removalLambda",
            "historyCacheStore.clearForConnection" in removalLambda,
        )
        assertTrue(
            "the draft purge must be registered in the removal lambda, found: $removalLambda",
            "sessionDraftStore::clearForConnection" in removalLambda,
        )
        assertTrue(
            "the model selection purge must be registered in the removal lambda, found: $removalLambda",
            "modelSelectionStore::clearForConnection" in removalLambda,
        )
        assertTrue(
            "the uncertainty purge must be registered in the removal lambda, found: $removalLambda",
            "runSubmissionUncertaintyStore.clearForConnection" in removalLambda,
        )
    }

    private suspend fun awaitStableConnectedState(holder: EntryStateHolder) {
        awaitState(holder) { state ->
            val sessionList = state.sessionList
            sessionList != null &&
                !sessionList.isLoading &&
                !sessionList.isRefreshing &&
                sessionList.sessions.isNotEmpty()
        }
        val sessionList = requireNotNull(holder.uiState.value.sessionList)
        if (sessionList.isStale || sessionList.errorCategory != null) {
            fail("authoritative list read was poisoned by the failing cache store")
        }
        assertFalse(sessionList.isStale)
        assertEquals(null, sessionList.errorCategory)
    }

    private fun createRegisteredHolder(
        context: android.content.Context,
        gateway: RegistrationGateway,
        historyCacheStore: HistoryCacheStore? = null,
    ): EntryStateHolder =
        EntryWiring.createEntryStateHolder(
            context = context,
            overrides =
                EntryWiringOverrides(
                    capabilityDiscovery = { _, _ ->
                        GatewayCapabilities(PublicBetaGatewayCapabilityManifest.current.requiredEndpoints)
                    },
                    sessionGatewayFactory = { _, _ -> gateway },
                    runGatewayFactory = { _, _ -> gateway },
                    credentialStore = InMemoryCredentialStore(),
                    historyCacheStore = historyCacheStore,
                ),
        ).also { holders += it }

    private suspend fun awaitState(
        holder: EntryStateHolder,
        predicate: (EntryUiState) -> Boolean,
    ) {
        holder.uiState.test {
            var candidate = awaitItem()
            while (!predicate(candidate)) {
                candidate = awaitItem()
            }
            cancelAndIgnoreRemainingEvents()
        }
    }

    private class InMemoryCredentialStore : GatewayCredentialStore {
        private var credential: String? = null

        override fun load(): String? = credential

        override fun save(credential: String) {
            this.credential = credential
        }

        override fun clear() {
            credential = null
        }
    }

    private suspend fun awaitClearedConnection(
        cache: WiringRecordingCacheStore,
        connectionId: ConnectionId,
    ) {
        while (true) {
            val cleared = cache.clearedSignal.receive()
            if (cleared == connectionId) return
        }
    }

    private suspend fun awaitWrittenListConnection(cache: WiringRecordingCacheStore) {
        cache.writtenListSignal.receive()
    }

    private class WiringRecordingCacheStore : HistoryCacheStore {
        val clearedConnections = mutableListOf<ConnectionId>()
        val writtenListConnections = mutableListOf<ConnectionId>()
        private val lists = mutableMapOf<ConnectionId, List<Session>>()

        override fun read(key: HistoryCacheKey): List<GatewayHistoryMessage> = emptyList()

        override suspend fun write(
            key: HistoryCacheKey,
            messages: List<GatewayHistoryMessage>,
        ) = Unit

        override fun readSessionList(connectionId: ConnectionId): List<Session> = lists[connectionId].orEmpty()

        val writtenListSignal = Channel<ConnectionId>(Channel.UNLIMITED)
        val clearedSignal = Channel<ConnectionId>(Channel.UNLIMITED)

        override suspend fun writeSessionList(
            connectionId: ConnectionId,
            sessions: List<Session>,
        ) {
            writtenListConnections += connectionId
            lists[connectionId] = sessions
            writtenListSignal.trySend(connectionId)
        }

        override suspend fun clearForConnection(connectionId: ConnectionId) {
            clearedConnections += connectionId
            lists.remove(connectionId)
            clearedSignal.trySend(connectionId)
        }

        override suspend fun clear() {
            lists.clear()
        }

        fun cachedSessionList(endpoint: String): List<Session> = lists[connectionScopeFor(endpoint)].orEmpty()
    }

    private class RegistrationGateway :
        SessionGatewayPort,
        RunGatewayPort {
        private val historyCalls = AtomicInteger(0)

        override suspend fun listSessions(request: SessionListRequest): SessionPage = SessionPage(listOf(session), null)

        override suspend fun createSession(title: String?): Session = session

        override suspend fun openSession(sessionId: SessionId): Session = session

        override suspend fun loadSessionHistory(sessionId: SessionId): SessionHistory =
            SessionHistory(
                sessionId = sessionId,
                messages =
                    listOf(
                        GatewayHistoryMessage(
                            id = "message-${historyCalls.incrementAndGet()}",
                            role = "user",
                            content = "Live content",
                        ),
                    ),
            )

        override suspend fun renameSession(
            sessionId: SessionId,
            title: String,
        ): Session = session

        override suspend fun deleteSession(sessionId: SessionId): Unit = Unit

        override suspend fun pinSession(sessionId: SessionId): SessionPinResult = SessionPinResult(sessionId, false)

        override suspend fun unpinSession(sessionId: SessionId): SessionPinResult = SessionPinResult(sessionId, false)

        override suspend fun createRun(
            sessionId: SessionId,
            input: String,
        ): Run = Run(RunId("run-1"), sessionId, "completed")

        override suspend fun getRunStatus(runId: RunId): Run = Run(runId, SESSION_ID, "completed")

        override suspend fun observeRun(runId: RunId) = error("not used")

        companion object {
            val SESSION_ID: SessionId = SessionId("registered-session")
            val session: Session = Session(SESSION_ID, "Registered", "Preview", false)
        }
    }

    private companion object {
        const val ENDPOINT = "https://gateway.example/registered"
        const val CACHE_FILE_NAME = "gateway_history_cache.enc"
        const val TEST_TIMEOUT_MILLIS = 10_000L
    }
}
