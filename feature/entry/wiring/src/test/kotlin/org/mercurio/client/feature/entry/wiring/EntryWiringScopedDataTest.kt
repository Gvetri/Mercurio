package org.mercurio.client.feature.entry.wiring

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mercurio.client.feature.entry.data.InMemoryGatewayConnectionDataSource
import org.mercurio.client.feature.entry.data.InMemoryGatewayCredentialStore
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.HistoryCacheKey
import org.mercurio.client.feature.entry.domain.HistoryCacheStore
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.ModelSelection
import org.mercurio.client.feature.entry.domain.PendingRunSubmissionKey
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionDraftKey
import org.mercurio.client.feature.entry.domain.SessionGatewayPort
import org.mercurio.client.feature.entry.domain.SessionHistory
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.SessionListRequest
import org.mercurio.client.feature.entry.domain.SessionPage
import org.mercurio.client.feature.entry.domain.SessionPinResult
import org.mercurio.client.feature.entry.presentation.EntryStateHolder
import org.mercurio.client.feature.entry.presentation.EntryUiEvent
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EntryWiringScopedDataTest {
    private val endpoint = "https://gateway.example/profile"
    private val defaultConnection: ConnectionId = connectionScopeFor(endpoint, "default")
    private val betaConnection: ConnectionId = connectionScopeFor(endpoint, "beta")
    private val sessionId = SessionId("session-1")
    private val runId = RunId("run-1")

    @Test
    fun legacy_endpoint_records_migrate_to_the_default_connection_and_never_to_a_profile_on_one_host() =
        runTest {
            val context = RuntimeEnvironment.getApplication()
            val credentialStore = InMemoryGatewayCredentialStore()
            clearScopedStores(context)
            seedLegacyRecords(context)
            seedConnections(context, credentialStore)
            val holder = createHolder(context, credentialStore, StandardTestDispatcher(testScheduler))
            try {
                holder.awaitStartupApplied()
                advanceUntilIdle()

                assertEquals(
                    "legacy draft",
                    SharedPreferencesSessionDraftStore(context).read(SessionDraftKey(defaultConnection, sessionId)),
                )
                assertNull(SharedPreferencesSessionDraftStore(context).read(SessionDraftKey(betaConnection, sessionId)))
                assertEquals(
                    ModelSelection("legacy-model", "high"),
                    SharedPreferencesModelSelectionStore(context).read(defaultConnection),
                )
                assertNull(SharedPreferencesModelSelectionStore(context).read(betaConnection))
                assertEquals(
                    setOf(RunRecoveryEntry(sessionId, runId)),
                    SharedPreferencesRunRecoveryStorage(context) { defaultConnection }.load(),
                )
                assertTrue(SharedPreferencesRunRecoveryStorage(context) { betaConnection }.load().isEmpty())
                val uncertainty = SharedPreferencesRunSubmissionUncertaintyStore(context)
                assertTrue(uncertainty.contains(PendingRunSubmissionKey(defaultConnection, sessionId)))
                assertFalse(uncertainty.contains(PendingRunSubmissionKey(betaConnection, sessionId)))
                assertNoLegacyKeys(context)
            } finally {
                holder.close()
            }
        }

    @Test
    fun running_the_legacy_migration_twice_is_idempotent() =
        runTest {
            val context = RuntimeEnvironment.getApplication()
            val credentialStore = InMemoryGatewayCredentialStore()
            clearScopedStores(context)
            seedLegacyRecords(context)
            seedConnections(context, credentialStore)
            val first = createHolder(context, credentialStore, StandardTestDispatcher(testScheduler))
            try {
                first.awaitStartupApplied()
                advanceUntilIdle()
            } finally {
                first.close()
            }
            val second = createHolder(context, credentialStore, StandardTestDispatcher(testScheduler))
            try {
                second.awaitStartupApplied()
                advanceUntilIdle()

                assertEquals(
                    "legacy draft",
                    SharedPreferencesSessionDraftStore(context).read(SessionDraftKey(defaultConnection, sessionId)),
                )
                assertEquals(
                    setOf(RunRecoveryEntry(sessionId, runId)),
                    SharedPreferencesRunRecoveryStorage(context) { defaultConnection }.load(),
                )
                assertEquals(
                    ModelSelection("legacy-model", "high"),
                    SharedPreferencesModelSelectionStore(context).read(defaultConnection),
                )
                assertNull(SharedPreferencesSessionDraftStore(context).read(SessionDraftKey(betaConnection, sessionId)))
                assertTrue(SharedPreferencesModelSelectionStore(context).read(betaConnection) == null)
            } finally {
                second.close()
            }
        }

    @Test
    fun removing_the_active_connection_clears_its_scoped_data_and_keeps_the_other_profile_intact() =
        runTest {
            val context = RuntimeEnvironment.getApplication()
            val credentialStore = InMemoryGatewayCredentialStore()
            clearScopedStores(context)
            seedConnections(context, credentialStore)
            val drafts = SharedPreferencesSessionDraftStore(context)
            val selection = SharedPreferencesModelSelectionStore(context)
            val recovery = SharedPreferencesRunRecoveryStorage(context) { defaultConnection }
            val betaRecovery = SharedPreferencesRunRecoveryStorage(context) { betaConnection }
            val uncertainty = SharedPreferencesRunSubmissionUncertaintyStore(context)
            drafts.write(SessionDraftKey(defaultConnection, sessionId), "default draft")
            drafts.write(SessionDraftKey(betaConnection, sessionId), "beta draft")
            selection.write(defaultConnection, ModelSelection("model-default"))
            selection.write(betaConnection, ModelSelection("model-beta"))
            recovery.save(setOf(RunRecoveryEntry(sessionId, runId)))
            betaRecovery.save(setOf(RunRecoveryEntry(sessionId, RunId("run-beta"))))
            uncertainty.add(PendingRunSubmissionKey(defaultConnection, sessionId), emptySet(), "attempt-default")
            uncertainty.add(PendingRunSubmissionKey(betaConnection, sessionId), emptySet(), "attempt-beta")
            val historyCache = RecordingHistoryCacheStore()
            historyCache.writeSessionList(defaultConnection, listOf(session("default-session")))
            historyCache.writeSessionList(betaConnection, listOf(session("beta-session")))
            val holder = createHolder(context, credentialStore, StandardTestDispatcher(testScheduler), historyCache)
            try {
                holder.awaitStartupApplied()
                advanceUntilIdle()
                holder.onEvent(EntryUiEvent.BearerCredentialChanged("default-token"))
                holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)
                advanceUntilIdle()

                holder.onEvent(EntryUiEvent.RemoveGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.ConfirmRemoveGatewayConnectionClicked)
                advanceUntilIdle()

                assertNull(drafts.read(SessionDraftKey(defaultConnection, sessionId)))
                assertEquals("beta draft", drafts.read(SessionDraftKey(betaConnection, sessionId)))
                assertNull(selection.read(defaultConnection))
                assertEquals(ModelSelection("model-beta"), selection.read(betaConnection))
                assertTrue(recovery.load().isEmpty())
                assertEquals(setOf(RunRecoveryEntry(sessionId, RunId("run-beta"))), betaRecovery.load())
                assertFalse(uncertainty.contains(PendingRunSubmissionKey(defaultConnection, sessionId)))
                assertTrue(uncertainty.contains(PendingRunSubmissionKey(betaConnection, sessionId)))
                assertTrue(historyCache.cachedSessionList(defaultConnection).isEmpty())
                assertEquals(listOf("beta-session"), historyCache.cachedSessionList(betaConnection).map { it.id.value })
                assertEquals(setOf(defaultConnection), historyCache.clearedConnections.toSet())
                assertFalse(betaConnection in historyCache.clearedConnections)
            } finally {
                holder.close()
                advanceUntilIdle()
            }
        }

    private fun createHolder(
        context: Context,
        credentialStore: InMemoryGatewayCredentialStore,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher,
        historyCacheStore: HistoryCacheStore = RecordingHistoryCacheStore(),
    ): EntryStateHolder =
        EntryWiring.createEntryStateHolder(
            context = context,
            overrides =
                EntryWiringOverrides(
                    capabilityDiscovery = { _, _ ->
                        GatewayCapabilities(PublicBetaGatewayCapabilityManifest.current.requiredEndpoints)
                    },
                    sessionGatewayFactory = { _, _ -> ScopedGateway() },
                    runGatewayFactory = { _, _ -> ScopedGateway() },
                    coroutineScope = CoroutineScope(SupervisorJob() + dispatcher),
                    gatewayConnectionDataSource = InMemoryGatewayConnectionDataSource(),
                    credentialStore = credentialStore,
                    historyCacheStore = historyCacheStore,
                ),
        )

    private fun seedConnections(
        context: Context,
        credentialStore: InMemoryGatewayCredentialStore,
    ) {
        SharedPreferencesSavedConnectionStorage(context).clear()
        val repository =
            EntryWiring.createSavedConnectionRepository(
                context,
                EntryWiringOverrides(
                    gatewayConnectionDataSource = InMemoryGatewayConnectionDataSource(endpoint),
                    credentialStore = credentialStore,
                ),
            )
        repository.save(
            SavedGatewayConnection(
                id = betaConnection,
                machineLabel = SavedGatewayConnection.machineLabelFor(endpoint),
                instance = InstanceIdentity(origin = endpoint),
                apiOrigin = endpoint,
                profileName = "beta",
                credential = "beta-token",
            ),
        )
        repository.switchActive(defaultConnection)
    }

    private fun seedLegacyRecords(context: Context) {
        val legacyNamespace = legacyEndpointScopeNamespace(endpoint)
        val sessionPart = encode(sessionId.value)
        context
            .getSharedPreferences("gateway_session_drafts", Context.MODE_PRIVATE)
            .edit()
            .putString("drafts.$legacyNamespace.$sessionPart", "legacy draft")
            .commit()
        context
            .getSharedPreferences("gateway_model_selection", Context.MODE_PRIVATE)
            .edit()
            .putString("selection.$legacyNamespace.model", "legacy-model")
            .putString("selection.$legacyNamespace.effort", "high")
            .commit()
        context
            .getSharedPreferences("gateway_run_recovery", Context.MODE_PRIVATE)
            .edit()
            .putStringSet("entries.$legacyNamespace", setOf("${encode(sessionId.value)}.${encode(runId.value)}"))
            .commit()
        context
            .getSharedPreferences("gateway_run_submission_uncertainty", Context.MODE_PRIVATE)
            .edit()
            .putString(
                "records.$legacyNamespace.$sessionPart",
                "2|${encode("attempt-legacy")}|0|0||${encode("known-run")}",
            )
            .commit()
    }

    private fun assertNoLegacyKeys(context: Context) {
        val legacyNamespace = legacyEndpointScopeNamespace(endpoint)
        assertEquals(
            emptyList<String>(),
            context
                .getSharedPreferences("gateway_session_drafts", Context.MODE_PRIVATE)
                .all
                .keys
                .filter { it.startsWith("drafts.$legacyNamespace.") },
        )
        assertEquals(
            emptyList<String>(),
            context
                .getSharedPreferences("gateway_model_selection", Context.MODE_PRIVATE)
                .all
                .keys
                .filter { it.contains(legacyNamespace) },
        )
        assertEquals(
            emptyList<String>(),
            context
                .getSharedPreferences("gateway_run_recovery", Context.MODE_PRIVATE)
                .all
                .keys
                .filter { it.startsWith("entries.$legacyNamespace") },
        )
        assertEquals(
            emptyList<String>(),
            context
                .getSharedPreferences("gateway_run_submission_uncertainty", Context.MODE_PRIVATE)
                .all
                .keys
                .filter { it.startsWith("records.$legacyNamespace.") },
        )
    }

    private fun clearScopedStores(context: Context) {
        listOf(
            "gateway_session_drafts",
            "gateway_model_selection",
            "gateway_run_recovery",
            "gateway_run_submission_uncertainty",
        ).forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun encode(value: String): String =
        android.util.Base64.encodeToString(value.toByteArray(), android.util.Base64.NO_WRAP)

    private fun session(id: String): Session = Session(SessionId(id), "Session $id", "Preview", false)

    private class RecordingHistoryCacheStore : HistoryCacheStore {
        private val transcripts = mutableMapOf<HistoryCacheKey, List<GatewayHistoryMessage>>()
        private val lists = mutableMapOf<ConnectionId, List<Session>>()
        val clearedConnections = CopyOnWriteArrayList<ConnectionId>()

        override fun read(key: HistoryCacheKey): List<GatewayHistoryMessage> = transcripts[key].orEmpty()

        override suspend fun write(
            key: HistoryCacheKey,
            messages: List<GatewayHistoryMessage>,
        ) {
            transcripts[key] = messages
        }

        override fun readSessionList(connectionId: ConnectionId): List<Session> = lists[connectionId].orEmpty()

        override suspend fun writeSessionList(
            connectionId: ConnectionId,
            sessions: List<Session>,
        ) {
            lists[connectionId] = sessions
        }

        override suspend fun clearForConnection(connectionId: ConnectionId) {
            clearedConnections += connectionId
            lists.remove(connectionId)
            transcripts.keys.removeAll { it.connectionId == connectionId }
        }

        override suspend fun clear() {
            lists.clear()
            transcripts.clear()
        }

        fun cachedSessionList(connectionId: ConnectionId): List<Session> = lists[connectionId].orEmpty()
    }

    private class ScopedGateway :
        SessionGatewayPort,
        RunGatewayPort {
        override suspend fun listSessions(request: SessionListRequest): SessionPage = SessionPage(emptyList(), null)

        override suspend fun createSession(title: String?): Session = error("not used")

        override suspend fun openSession(sessionId: SessionId): Session = error("not used")

        override suspend fun loadSessionHistory(sessionId: SessionId): SessionHistory =
            SessionHistory(sessionId, emptyList())

        override suspend fun renameSession(
            sessionId: SessionId,
            title: String,
        ): Session = error("not used")

        override suspend fun deleteSession(sessionId: SessionId): Unit = Unit

        override suspend fun pinSession(sessionId: SessionId): SessionPinResult = SessionPinResult(sessionId, false)

        override suspend fun unpinSession(sessionId: SessionId): SessionPinResult = SessionPinResult(sessionId, false)

        override suspend fun createRun(
            sessionId: SessionId,
            input: String,
        ): Run = error("not used")

        override suspend fun getRunStatus(runId: RunId): Run = error("not used")

        override suspend fun observeRun(runId: RunId) = error("not used")
    }
}
