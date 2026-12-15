package org.mercurio.client.feature.entry.application

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.HistoryCacheStore
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.ModelSelectionStore
import org.mercurio.client.feature.entry.domain.NoOpHistoryCacheStore
import org.mercurio.client.feature.entry.domain.NoOpModelSelectionStore
import org.mercurio.client.feature.entry.domain.NoOpSessionDraftStore
import org.mercurio.client.feature.entry.domain.PendingRunSubmissionKey
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.RunRecoveryRegistry
import org.mercurio.client.feature.entry.domain.RunSubmissionUncertaintySnapshot
import org.mercurio.client.feature.entry.domain.RunSubmissionUncertaintyStore
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SessionDraftStore

class MigrateLegacyScopedDataTest {
    private val endpoint = "https://gateway.example/profile"
    private val drafts = RecordingDraftStore()
    private val cache = RecordingHistoryCacheStore()
    private val selection = RecordingSelectionStore()
    private val recovery = RecordingRecoveryRegistry()
    private val uncertainty = RecordingUncertaintyStore()
    private val migrator =
        MigrateLegacyScopedData(
            sessionDraftStore = drafts,
            historyCacheStore = cache,
            modelSelectionStore = selection,
            runRecoveryRegistry = recovery,
            runSubmissionUncertaintyStore = uncertainty,
        )

    @Test
    fun the_migrated_default_connection_attaches_the_legacy_records_to_every_store() =
        runTest {
            val connection = connection(profileName = "default")

            migrator.execute(connection)

            assertEquals(listOf(endpoint to connection.id), drafts.migrations)
            assertEquals(listOf(endpoint to connection.id), cache.migrations)
            assertEquals(listOf(endpoint to connection.id), selection.migrations)
            assertEquals(listOf(endpoint to connection.id), recovery.migrations)
            assertEquals(listOf(endpoint to connection.id), uncertainty.migrations)
        }

    @Test
    fun a_named_profile_on_the_same_host_never_inherits_the_legacy_records() =
        runTest {
            val beta = connection(profileName = "beta")

            migrator.execute(beta)

            assertTrue(drafts.migrations.isEmpty())
            assertTrue(cache.migrations.isEmpty())
            assertTrue(selection.migrations.isEmpty())
            assertTrue(recovery.migrations.isEmpty())
            assertTrue(uncertainty.migrations.isEmpty())
        }

    @Test
    fun a_default_profile_connection_with_a_foreign_id_never_inherits_the_legacy_records() =
        runTest {
            val foreign = connection(profileName = "default").copy(id = ConnectionId("connection-custom"))

            migrator.execute(foreign)

            assertTrue(drafts.migrations.isEmpty())
            assertTrue(cache.migrations.isEmpty())
            assertTrue(selection.migrations.isEmpty())
            assertTrue(recovery.migrations.isEmpty())
            assertTrue(uncertainty.migrations.isEmpty())
        }

    @Test
    fun the_migration_of_every_migrated_connection_is_idempotent() =
        runTest {
            val connection = connection(profileName = "default")

            migrator.execute(connection)
            migrator.execute(connection)

            val expected = listOf(endpoint to connection.id, endpoint to connection.id)
            assertEquals(expected, drafts.migrations)
            assertEquals(expected, cache.migrations)
            assertEquals(expected, selection.migrations)
            assertEquals(expected, recovery.migrations)
            assertEquals(expected, uncertainty.migrations)
        }

    @Test
    fun a_failing_suspended_uncertainty_migration_stops_the_later_stores() =
        runTest {
            val connection = connection(profileName = "default")
            val failing =
                object : RunSubmissionUncertaintyStore by RecordingUncertaintyStore() {
                    override suspend fun migrateLegacyEndpoint(
                        endpoint: String,
                        connectionId: ConnectionId,
                    ) {
                        yield()
                        error("uncertainty migration failed")
                    }
                }
            val failingMigrator =
                MigrateLegacyScopedData(
                    sessionDraftStore = drafts,
                    historyCacheStore = cache,
                    modelSelectionStore = selection,
                    runRecoveryRegistry = recovery,
                    runSubmissionUncertaintyStore = failing,
                )

            val failure = runCatching { failingMigrator.execute(connection) }.exceptionOrNull()

            assertTrue(failure is IllegalStateException)
            assertEquals(listOf(endpoint to connection.id), drafts.migrations)
            assertEquals(listOf(endpoint to connection.id), selection.migrations)
            assertTrue(recovery.migrations.isEmpty())
            assertTrue(cache.migrations.isEmpty())
        }

    @Test
    fun a_failing_suspended_recovery_migration_stops_the_history_migration() =
        runTest {
            val connection = connection(profileName = "default")
            val failing =
                object : RunRecoveryRegistry by RecordingRecoveryRegistry() {
                    override suspend fun migrateLegacyEndpoint(
                        endpoint: String,
                        connectionId: ConnectionId,
                    ) {
                        yield()
                        error("recovery migration failed")
                    }
                }
            val failingMigrator =
                MigrateLegacyScopedData(
                    sessionDraftStore = drafts,
                    historyCacheStore = cache,
                    modelSelectionStore = selection,
                    runRecoveryRegistry = failing,
                    runSubmissionUncertaintyStore = uncertainty,
                )

            val failure = runCatching { failingMigrator.execute(connection) }.exceptionOrNull()

            assertTrue(failure is IllegalStateException)
            assertEquals(listOf(endpoint to connection.id), drafts.migrations)
            assertEquals(listOf(endpoint to connection.id), selection.migrations)
            assertEquals(listOf(endpoint to connection.id), uncertainty.migrations)
            assertTrue(cache.migrations.isEmpty())
        }

    @Test
    fun a_failing_suspended_history_migration_propagates_the_failure() =
        runTest {
            val connection = connection(profileName = "default")
            val failing =
                object : HistoryCacheStore by RecordingHistoryCacheStore() {
                    override suspend fun migrateLegacyEndpoint(
                        endpoint: String,
                        connectionId: ConnectionId,
                    ) {
                        yield()
                        error("history migration failed")
                    }
                }
            val failingMigrator =
                MigrateLegacyScopedData(
                    sessionDraftStore = drafts,
                    historyCacheStore = failing,
                    modelSelectionStore = selection,
                    runRecoveryRegistry = recovery,
                    runSubmissionUncertaintyStore = uncertainty,
                )

            val failure = runCatching { failingMigrator.execute(connection) }.exceptionOrNull()

            assertTrue(failure is IllegalStateException)
            assertEquals(listOf(endpoint to connection.id), drafts.migrations)
            assertEquals(listOf(endpoint to connection.id), selection.migrations)
            assertEquals(listOf(endpoint to connection.id), uncertainty.migrations)
            assertEquals(listOf(endpoint to connection.id), recovery.migrations)
        }

    private fun connection(profileName: String): SavedGatewayConnection =
        SavedGatewayConnection(
            id = ConnectionId.forConnection(endpoint, profileName),
            machineLabel = SavedGatewayConnection.machineLabelFor(endpoint),
            instance = InstanceIdentity(origin = endpoint),
            apiOrigin = endpoint,
            profileName = profileName,
        )

    private class RecordingDraftStore : SessionDraftStore by NoOpSessionDraftStore {
        val migrations = mutableListOf<Pair<String, ConnectionId>>()

        override fun migrateLegacyEndpoint(
            endpoint: String,
            connectionId: ConnectionId,
        ) {
            migrations += endpoint to connectionId
        }
    }

    private class RecordingHistoryCacheStore : HistoryCacheStore by NoOpHistoryCacheStore {
        val migrations = mutableListOf<Pair<String, ConnectionId>>()

        override suspend fun migrateLegacyEndpoint(
            endpoint: String,
            connectionId: ConnectionId,
        ) {
            migrations += endpoint to connectionId
        }
    }

    private class RecordingSelectionStore : ModelSelectionStore by NoOpModelSelectionStore {
        val migrations = mutableListOf<Pair<String, ConnectionId>>()

        override fun migrateLegacyEndpoint(
            endpoint: String,
            connectionId: ConnectionId,
        ) {
            migrations += endpoint to connectionId
        }
    }

    private class RecordingRecoveryRegistry : RunRecoveryRegistry {
        val migrations = mutableListOf<Pair<String, ConnectionId>>()

        override suspend fun load(): List<RunRecoveryEntry> = emptyList()

        override suspend fun save(entry: RunRecoveryEntry) = Unit

        override suspend fun remove(entry: RunRecoveryEntry) = Unit

        override suspend fun migrateLegacyEndpoint(
            endpoint: String,
            connectionId: ConnectionId,
        ) {
            migrations += endpoint to connectionId
        }
    }

    private class RecordingUncertaintyStore : RunSubmissionUncertaintyStore {
        val migrations = mutableListOf<Pair<String, ConnectionId>>()

        override suspend fun add(
            key: PendingRunSubmissionKey,
            knownRunIds: Set<RunId>,
            attemptId: String?,
        ): Boolean = true

        override suspend fun remove(
            key: PendingRunSubmissionKey,
            attemptId: String?,
        ): Boolean = true

        override fun contains(key: PendingRunSubmissionKey): Boolean = false

        override suspend fun migrateLegacyEndpoint(
            endpoint: String,
            connectionId: ConnectionId,
        ) {
            migrations += endpoint to connectionId
        }

        override fun knownRunIds(key: PendingRunSubmissionKey): Set<RunId> = emptySet()

        override fun attemptId(key: PendingRunSubmissionKey): String? = null

        override fun snapshot(key: PendingRunSubmissionKey): RunSubmissionUncertaintySnapshot? = null

        override fun boundRunId(key: PendingRunSubmissionKey): RunId? = null

        override fun isSettled(key: PendingRunSubmissionKey): Boolean = false

        override fun requiresRunMatch(key: PendingRunSubmissionKey): Boolean = false
    }
}
