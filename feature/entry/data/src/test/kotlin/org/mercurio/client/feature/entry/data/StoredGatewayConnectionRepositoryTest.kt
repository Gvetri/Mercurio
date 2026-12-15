package org.mercurio.client.feature.entry.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.application.normalizeGatewayEndpoint
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayConnection
import org.mercurio.client.feature.entry.domain.GatewayConnectionPersistenceException
import org.mercurio.client.feature.entry.domain.GatewayConnectionSnapshot
import org.mercurio.client.feature.entry.domain.GatewayCredentialStore
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection

class StoredGatewayConnectionRepositoryTest {
    private val storage = InMemorySavedConnectionStorage()
    private val credentialStore = InMemoryGatewayCredentialStore()

    @Test
    fun an_empty_store_loads_no_connection_and_persists_the_migration_marker() {
        val repository = repository()

        assertEquals(GatewayConnectionSnapshot.EMPTY, repository.snapshot())
        assertNull(repository.load())
        assertEquals(
            SavedConnectionCatalog(true, GatewayConnectionSnapshot.EMPTY),
            SavedConnectionCatalogCodec.decode(requireNotNull(storage.value)),
        )
    }

    @Test
    fun saves_lists_and_switches_between_connections_with_distinct_credentials() {
        val repository = repository()
        val alpha = connection("connection-alpha", "https://alpha.example", credential = "alpha-token")
        val beta = connection("connection-beta", "https://beta.example", credential = "beta-token")

        repository.save(alpha)
        repository.save(beta)

        assertEquals(listOf(alpha, beta), repository.connections())
        assertEquals(alpha, repository.activeConnection())
        assertEquals("alpha-token", credentialStore.load(alpha.id))
        assertEquals("beta-token", credentialStore.load(beta.id))
        assertEquals(GatewayConnection("https://alpha.example", "alpha-token"), repository.load())

        repository.switchActive(beta.id)

        assertEquals(beta.id, repository.snapshot().activeConnectionId)
        assertEquals(beta, repository.activeConnection())
        assertEquals(GatewayConnection("https://beta.example", "beta-token"), repository.load())
    }

    @Test
    fun rejects_switching_to_an_unknown_connection() {
        val repository = repository()
        val alpha = connection("connection-alpha", "https://alpha.example")
        repository.save(alpha)

        val failure =
            runCatching { repository.switchActive(ConnectionId("connection-missing")) }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(alpha.id, repository.snapshot().activeConnectionId)
    }

    @Test
    fun updates_an_existing_connection_in_place_and_keeps_the_active_selection() {
        val repository = repository()
        val alpha = connection("connection-alpha", "https://alpha.example", credential = "alpha-token")
        val beta = connection("connection-beta", "https://beta.example", credential = "beta-token")
        repository.save(alpha)
        repository.save(beta)
        repository.switchActive(beta.id)
        val updated =
            alpha.copy(
                machineLabel = "renamed",
                instance = InstanceIdentity(installId = "install-alpha", origin = "https://alpha.example"),
                dashboardOrigin = "https://dash.example",
                profileName = "records-dev",
                credential = "rotated",
                lastVerifiedAtMillis = 900L,
            )

        repository.save(updated)

        assertEquals(listOf(updated, beta), repository.connections())
        assertEquals(beta.id, repository.snapshot().activeConnectionId)
        assertEquals("rotated", credentialStore.load(alpha.id))
        assertEquals("beta-token", credentialStore.load(beta.id))

        repository.switchActive(alpha.id)
        repository.save(updated.copy(credential = null))

        assertEquals(updated.copy(credential = null), repository.activeConnection())
        assertNull(credentialStore.load(alpha.id))
    }

    @Test
    fun removes_a_non_active_connection_and_keeps_the_active_connection_untouched() {
        val repository = repository()
        val alpha = connection("connection-alpha", "https://alpha.example", credential = "alpha-token")
        val beta = connection("connection-beta", "https://beta.example", credential = "beta-token")
        repository.save(alpha)
        repository.save(beta)

        repository.remove(beta.id)

        assertEquals(GatewayConnectionSnapshot(listOf(alpha), alpha.id), repository.snapshot())
        assertEquals("alpha-token", credentialStore.load(alpha.id))
        assertNull(credentialStore.load(beta.id))
    }

    @Test
    fun removes_the_active_connection_and_activates_the_first_remaining_connection() {
        val repository = repository()
        val alpha = connection("connection-alpha", "https://alpha.example", credential = "alpha-token")
        val beta = connection("connection-beta", "https://beta.example", credential = "beta-token")
        val gamma = connection("connection-gamma", "https://gamma.example", credential = "gamma-token")
        repository.save(alpha)
        repository.save(beta)
        repository.save(gamma)
        repository.switchActive(beta.id)

        repository.remove(beta.id)

        assertEquals(
            GatewayConnectionSnapshot(listOf(alpha, gamma), alpha.id),
            repository.snapshot(),
        )
        assertNull(credentialStore.load(beta.id))
        assertEquals("gamma-token", credentialStore.load(gamma.id))
        assertEquals(GatewayConnection("https://alpha.example", "alpha-token"), repository.load())
    }

    @Test
    fun removes_the_last_connection_and_leaves_an_empty_snapshot() {
        val repository = repository()
        val alpha = connection("connection-alpha", "https://alpha.example", credential = "alpha-token")
        repository.save(alpha)

        repository.remove(alpha.id)

        assertEquals(GatewayConnectionSnapshot.EMPTY, repository.snapshot())
        assertNull(repository.load())
        assertNull(credentialStore.load(alpha.id))
    }

    @Test
    fun ignores_removing_an_unknown_connection() {
        val repository = repository()
        val alpha = connection("connection-alpha", "https://alpha.example")
        repository.save(alpha)
        val writesBeforeRemoval = storage.writes

        repository.remove(ConnectionId("connection-missing"))

        assertEquals(listOf(alpha), repository.connections())
        assertEquals(writesBeforeRemoval, storage.writes)
    }

    @Test
    fun legacy_save_normalizes_the_endpoint_derives_the_connection_and_activates_it() {
        var now = 100L
        val repository = repository(clock = { now })

        repository.save(GatewayConnection(" HTTPS://GATEWAY.EXAMPLE:0443/profile/ ", "token-one"))

        val id = ConnectionId.forConnection("https://gateway.example/profile", "default")
        val expected =
            SavedGatewayConnection(
                id = id,
                machineLabel = "gateway.example",
                instance = InstanceIdentity(origin = "https://gateway.example/profile"),
                apiOrigin = "https://gateway.example/profile",
                profileName = "default",
                credential = "token-one",
                lastVerifiedAtMillis = 100L,
            )
        assertEquals(listOf(expected), repository.connections())
        assertEquals(id, repository.snapshot().activeConnectionId)
        assertEquals(GatewayConnection("https://gateway.example/profile", "token-one"), repository.load())

        now = 250L
        repository.save(GatewayConnection("https://gateway.example/profile", "token-two"))

        assertEquals(1, repository.connections().size)
        assertEquals("token-two", repository.activeConnection()?.credential)
        assertEquals(250L, repository.activeConnection()?.lastVerifiedAtMillis)

        repository.save(GatewayConnection("https://gateway.example/profile", null))

        assertNull(repository.activeConnection()?.credential)
        assertNull(credentialStore.load(id))

        repository.save(GatewayConnection("https://second.example", "second-token"))

        assertEquals(2, repository.connections().size)
        assertEquals("https://second.example", repository.snapshot().activeConnection?.apiOrigin)
    }

    @Test
    fun legacy_clear_removes_the_active_connection_and_clears_the_legacy_storage() {
        credentialStore.save("legacy-token")
        val legacyDataSource = InMemoryGatewayConnectionDataSource("https://legacy.example")
        val legacyRepository = DefaultGatewayConnectionRepository(legacyDataSource, credentialStore)
        val repository = repository(legacyRepository)
        val migratedId = ConnectionId.forConnection("https://legacy.example", "default")
        assertEquals("legacy-token", repository.load()?.bearerCredential)

        repository.clear()

        assertEquals(GatewayConnectionSnapshot.EMPTY, repository.snapshot())
        assertNull(repository.load())
        assertNull(legacyDataSource.loadEndpoint())
        assertNull(credentialStore.load())
        assertNull(credentialStore.load(migratedId))
    }

    @Test
    fun legacy_clear_removes_only_the_active_connection_when_others_remain() {
        val repository = repository()
        val alpha = connection("connection-alpha", "https://alpha.example", credential = "alpha-token")
        val beta = connection("connection-beta", "https://beta.example", credential = "beta-token")
        repository.save(alpha)
        repository.save(beta)
        repository.switchActive(beta.id)

        repository.clear()

        assertEquals(GatewayConnectionSnapshot(listOf(alpha), alpha.id), repository.snapshot())
        assertEquals("alpha-token", credentialStore.load(alpha.id))
        assertNull(credentialStore.load(beta.id))
    }

    @Test
    fun migrates_the_legacy_connection_into_one_active_default_connection() {
        val repository =
            repository(
                legacyEndpoint = " HTTPS://GATEWAY.EXAMPLE:0443/profile/ ",
                legacyCredential = "legacy-token",
            )
        val id = ConnectionId.forConnection("https://gateway.example/profile", "default")
        val expected =
            SavedGatewayConnection(
                id = id,
                machineLabel = "gateway.example",
                instance = InstanceIdentity(origin = "https://gateway.example/profile"),
                apiOrigin = "https://gateway.example/profile",
                profileName = "default",
                credential = "legacy-token",
            )

        assertEquals(GatewayConnectionSnapshot(listOf(expected), id), repository.snapshot())
        assertEquals(GatewayConnection("https://gateway.example/profile", "legacy-token"), repository.load())
        assertEquals("legacy-token", credentialStore.load(id))
    }

    @Test
    fun migration_is_idempotent_across_repeated_reads_and_repository_recreation() {
        credentialStore.save("legacy-token")
        val legacyDataSource = InMemoryGatewayConnectionDataSource("https://gateway.example/profile")
        val legacyRepository = DefaultGatewayConnectionRepository(legacyDataSource, credentialStore)
        val first = repository(legacyRepository)
        val migrated = first.snapshot()
        val encodedAfterMigration = storage.value
        val writesAfterMigration = storage.writes

        assertEquals(migrated, first.snapshot())
        assertEquals(migrated, repository(legacyRepository).snapshot())
        assertEquals(encodedAfterMigration, storage.value)
        assertEquals(writesAfterMigration, storage.writes)

        legacyDataSource.saveEndpoint("https://other.example")

        assertEquals(migrated, repository(legacyRepository).snapshot())
        assertEquals(1, migrated.connections.size)
    }

    @Test
    fun migrates_an_endpoint_even_when_the_legacy_credential_is_missing() {
        val repository = repository(legacyEndpoint = "https://gateway.example/profile")
        val id = ConnectionId.forConnection("https://gateway.example/profile", "default")
        val expected =
            SavedGatewayConnection(
                id = id,
                machineLabel = "gateway.example",
                instance = InstanceIdentity(origin = "https://gateway.example/profile"),
                apiOrigin = "https://gateway.example/profile",
                profileName = "default",
                credential = null,
            )

        assertEquals(GatewayConnectionSnapshot(listOf(expected), id), repository.snapshot())
        assertEquals(GatewayConnection("https://gateway.example/profile", null), repository.load())
        assertNull(credentialStore.load(id))
    }

    @Test
    fun ignores_a_blank_legacy_credential() {
        val repository = repository(legacyEndpoint = "https://gateway.example/profile", legacyCredential = " ")

        assertEquals(1, repository.connections().size)
        assertNull(repository.activeConnection()?.credential)
    }

    @Test
    fun resumes_an_incomplete_catalog_without_re_adding_an_existing_connection() {
        val existing = connection("connection-other", "https://other.example", credential = null)
        storage.value =
            SavedConnectionCatalogCodec.encode(
                SavedConnectionCatalog(
                    legacyMigrationComplete = false,
                    snapshot = GatewayConnectionSnapshot(listOf(existing), existing.id),
                ),
            )
        val repository = repository()

        assertEquals(GatewayConnectionSnapshot(listOf(existing), existing.id), repository.snapshot())
        assertTrue(
            SavedConnectionCatalogCodec.decode(requireNotNull(storage.value))?.legacyMigrationComplete == true,
        )
    }

    @Test
    fun resumes_an_incomplete_catalog_and_replaces_a_matching_legacy_connection() {
        val legacyId = ConnectionId.forConnection("https://gateway.example/profile", "default")
        val existing =
            SavedGatewayConnection(
                id = legacyId,
                machineLabel = "old-label",
                instance = InstanceIdentity(origin = "https://gateway.example/profile"),
                apiOrigin = "https://gateway.example/profile",
                profileName = "default",
                lastVerifiedAtMillis = 5L,
            )
        val other = connection("connection-other", "https://other.example", credential = null)
        storage.value =
            SavedConnectionCatalogCodec.encode(
                SavedConnectionCatalog(
                    legacyMigrationComplete = false,
                    snapshot = GatewayConnectionSnapshot(listOf(existing, other), other.id),
                ),
            )
        val repository =
            repository(legacyEndpoint = "https://gateway.example/profile", legacyCredential = "legacy-token")
        val expectedLegacy =
            SavedGatewayConnection(
                id = legacyId,
                machineLabel = "gateway.example",
                instance = InstanceIdentity(origin = "https://gateway.example/profile"),
                apiOrigin = "https://gateway.example/profile",
                profileName = "default",
                credential = "legacy-token",
            )

        val snapshot = repository.snapshot()

        assertEquals(listOf(expectedLegacy, other), snapshot.connections)
        assertEquals(legacyId, snapshot.activeConnectionId)
    }

    @Test
    fun resumes_an_incomplete_catalog_and_appends_a_new_legacy_connection_as_active() {
        val other = connection("connection-other", "https://other.example", credential = null)
        storage.value =
            SavedConnectionCatalogCodec.encode(
                SavedConnectionCatalog(
                    legacyMigrationComplete = false,
                    snapshot = GatewayConnectionSnapshot(listOf(other), other.id),
                ),
            )
        val repository =
            repository(legacyEndpoint = "https://gateway.example/profile", legacyCredential = "legacy-token")
        val legacyId = ConnectionId.forConnection("https://gateway.example/profile", "default")
        val expectedLegacy =
            SavedGatewayConnection(
                id = legacyId,
                machineLabel = "gateway.example",
                instance = InstanceIdentity(origin = "https://gateway.example/profile"),
                apiOrigin = "https://gateway.example/profile",
                profileName = "default",
                credential = "legacy-token",
            )

        val snapshot = repository.snapshot()

        assertEquals(listOf(other, expectedLegacy), snapshot.connections)
        assertEquals(legacyId, snapshot.activeConnectionId)
    }

    @Test
    fun ignores_an_unreadable_legacy_credential_while_keeping_the_endpoint() {
        val throwingStore =
            object : GatewayCredentialStore {
                override fun load(): String? = error("legacy credential unavailable")

                override fun save(credential: String) = Unit

                override fun clear() = Unit
            }
        val legacyRepository =
            DefaultGatewayConnectionRepository(
                InMemoryGatewayConnectionDataSource("https://gateway.example/profile"),
                throwingStore,
            )
        val repository =
            StoredGatewayConnectionRepository(
                storage = storage,
                credentialStore = throwingStore,
                legacyRepository = legacyRepository,
                normalizeEndpoint = ::normalizeGatewayEndpoint,
            ) { FIXED_TIME_MILLIS }
        val snapshot = repository.snapshot()

        assertEquals(1, snapshot.connections.size)
        assertNull(snapshot.connections.single().credential)
        assertNull(snapshot.activeConnection?.credential)
    }

    @Test
    fun ignores_an_invalid_legacy_endpoint_and_marks_migration_complete() {
        val repository = repository(legacyEndpoint = "not-an-https-address")

        assertTrue(repository.snapshot().connections.isEmpty())
        assertEquals(
            SavedConnectionCatalog(true, GatewayConnectionSnapshot.EMPTY),
            SavedConnectionCatalogCodec.decode(requireNotNull(storage.value)),
        )
        assertNull(repository.load())
    }

    @Test
    fun ignores_a_legacy_endpoint_read_failure_and_marks_migration_complete() {
        val legacyRepository = DefaultGatewayConnectionRepository(FailingReadDataSource(), credentialStore)
        val repository = repository(legacyRepository)

        assertTrue(repository.snapshot().connections.isEmpty())
        assertEquals(
            SavedConnectionCatalog(true, GatewayConnectionSnapshot.EMPTY),
            SavedConnectionCatalogCodec.decode(requireNotNull(storage.value)),
        )
    }

    @Test
    fun corrupt_catalog_without_legacy_data_fails_closed_to_an_empty_store() {
        storage.value = "not-a-catalog"
        val repository = repository()

        assertEquals(GatewayConnectionSnapshot.EMPTY, repository.snapshot())
        assertEquals(
            SavedConnectionCatalog(true, GatewayConnectionSnapshot.EMPTY),
            SavedConnectionCatalogCodec.decode(requireNotNull(storage.value)),
        )
    }

    @Test
    fun corrupt_catalog_with_a_legacy_connection_recovers_the_migrated_connection() {
        storage.value = "not-a-catalog"
        val repository =
            repository(legacyEndpoint = "https://gateway.example/profile", legacyCredential = "legacy-token")

        val snapshot = repository.snapshot()

        assertEquals(1, snapshot.connections.size)
        assertEquals(
            ConnectionId.forConnection("https://gateway.example/profile", "default"),
            snapshot.activeConnectionId,
        )
        assertEquals("legacy-token", snapshot.connections.single().credential)
    }

    @Test
    fun a_storage_read_failure_falls_back_to_migration_and_an_empty_store() {
        storage.readFailure = IllegalStateException("read failed")
        val repository = repository()

        assertEquals(GatewayConnectionSnapshot.EMPTY, repository.snapshot())
        assertTrue(
            SavedConnectionCatalogCodec.decode(requireNotNull(storage.value))?.legacyMigrationComplete == true,
        )
    }

    @Test
    fun failed_migration_write_keeps_migration_incomplete_and_retries_cleanly() {
        credentialStore.save("legacy-token")
        val legacyRepository =
            DefaultGatewayConnectionRepository(
                InMemoryGatewayConnectionDataSource("https://gateway.example/profile"),
                credentialStore,
            )
        storage.writeFailure = IllegalStateException("disk full")
        val repository = repository(legacyRepository)

        val failure = runCatching { repository.snapshot() }.exceptionOrNull()

        assertTrue(failure is GatewayConnectionPersistenceException)
        assertNull(storage.value)
        val migratedId = ConnectionId.forConnection("https://gateway.example/profile", "default")
        assertEquals("legacy-token", credentialStore.load(migratedId))

        storage.writeFailure = null
        val retried = repository(legacyRepository).snapshot()

        assertEquals(1, retried.connections.size)
        assertEquals("legacy-token", retried.activeConnection?.credential)
    }

    @Test
    fun failed_catalog_write_rolls_back_a_new_connections_credential() {
        val repository = repository()
        repository.snapshot()
        val alpha = connection("connection-alpha", "https://alpha.example", credential = "alpha-token")
        storage.writeFailure = IllegalStateException("disk full")

        val failure = runCatching { repository.save(alpha) }.exceptionOrNull()

        assertTrue(failure is GatewayConnectionPersistenceException)
        assertNull(credentialStore.load(alpha.id))
        storage.writeFailure = null
        assertEquals(GatewayConnectionSnapshot.EMPTY, repository.snapshot())
    }

    @Test
    fun failed_catalog_write_restores_the_previous_credential() {
        val repository = repository()
        val alpha = connection("connection-alpha", "https://alpha.example", credential = "working-token")
        repository.save(alpha)
        storage.writeFailure = IllegalStateException("disk full")

        val failure =
            runCatching { repository.save(alpha.copy(credential = "replacement-token")) }.exceptionOrNull()

        assertTrue(failure is GatewayConnectionPersistenceException)
        assertEquals("working-token", credentialStore.load(alpha.id))
        storage.writeFailure = null
        assertEquals(alpha, repository.activeConnection())
    }

    @Test
    fun failed_credential_save_leaves_the_catalog_unchanged() {
        val repository = repository()
        assertEquals(GatewayConnectionSnapshot.EMPTY, repository.snapshot())
        val failure = GatewayConnectionPersistenceException(IllegalStateException("key store full"))
        val failingStore = FailingKeyedCredentialStore(failure, credentialStore)
        val failingRepository =
            StoredGatewayConnectionRepository(
                storage = storage,
                credentialStore = failingStore,
                legacyRepository =
                    DefaultGatewayConnectionRepository(InMemoryGatewayConnectionDataSource(), failingStore),
                normalizeEndpoint = ::normalizeGatewayEndpoint,
            ) { FIXED_TIME_MILLIS }
        val alpha = connection("connection-alpha", "https://alpha.example", credential = "alpha-token")

        val thrown = runCatching { failingRepository.save(alpha) }.exceptionOrNull()

        assertSame(failure, thrown)
        assertEquals(GatewayConnectionSnapshot.EMPTY, repository.snapshot())
    }

    @Test
    fun an_unreadable_connection_credential_reads_as_missing_without_crashing() {
        val repository = repository()
        val alpha = connection("connection-alpha", "https://alpha.example", credential = "alpha-token")
        repository.save(alpha)
        val unreadableStore = UnreadableCredentialStore()
        val unreadableRepository =
            StoredGatewayConnectionRepository(
                storage = storage,
                credentialStore = unreadableStore,
                legacyRepository =
                    DefaultGatewayConnectionRepository(InMemoryGatewayConnectionDataSource(), unreadableStore),
                normalizeEndpoint = ::normalizeGatewayEndpoint,
            ) { FIXED_TIME_MILLIS }

        val snapshot = unreadableRepository.snapshot()

        assertEquals(listOf(alpha.copy(credential = null)), snapshot.connections)
        assertNull(snapshot.activeConnection?.credential)
    }

    @Test
    fun failed_removal_write_restores_the_credential_and_keeps_the_connection() {
        val repository = repository()
        val alpha = connection("connection-alpha", "https://alpha.example", credential = "alpha-token")
        repository.save(alpha)
        storage.writeFailure = IllegalStateException("disk full")

        val failure = runCatching { repository.remove(alpha.id) }.exceptionOrNull()

        assertTrue(failure is GatewayConnectionPersistenceException)
        assertEquals("alpha-token", credentialStore.load(alpha.id))
        storage.writeFailure = null
        assertEquals(listOf(alpha), repository.connections())
    }

    @Test
    fun a_persistence_exception_is_not_wrapped_twice_on_a_catalog_write() {
        val repository = repository()
        repository.snapshot()
        val failure = GatewayConnectionPersistenceException(IllegalStateException("disk full"))
        storage.writeFailure = failure
        val alpha = connection("connection-alpha", "https://alpha.example", credential = "alpha-token")

        val thrown = runCatching { repository.save(alpha) }.exceptionOrNull()

        assertSame(failure, thrown)
    }

    @Test
    fun legacy_clear_surfaces_a_removal_failure_and_restores_the_credential() {
        val repository = repository()
        val alpha = connection("connection-alpha", "https://alpha.example", credential = "alpha-token")
        repository.save(alpha)
        storage.writeFailure = IllegalStateException("disk full")

        val failure = runCatching { repository.clear() }.exceptionOrNull()

        assertTrue(failure is GatewayConnectionPersistenceException)
        assertEquals("alpha-token", credentialStore.load(alpha.id))
        storage.writeFailure = null
        assertEquals(alpha, repository.activeConnection())
    }

    @Test
    fun legacy_clear_surfaces_a_catalog_failure() {
        val repository = repository()
        storage.writeFailure = IllegalStateException("disk full")

        val failure = runCatching { repository.clear() }.exceptionOrNull()

        assertTrue(failure is GatewayConnectionPersistenceException)
    }

    @Test
    fun legacy_clear_reports_a_legacy_failure_without_saved_connections() {
        val legacyRepository = DefaultGatewayConnectionRepository(FailingClearDataSource(), credentialStore)
        val repository = repository(legacyRepository)

        val failure = runCatching { repository.clear() }.exceptionOrNull()

        assertNotNull(failure)
    }

    @Test
    fun legacy_clear_removes_the_saved_connection_even_when_legacy_cleanup_fails() {
        val legacyRepository = DefaultGatewayConnectionRepository(FailingClearDataSource(), credentialStore)
        val repository = repository(legacyRepository)
        val alpha = connection("connection-alpha", "https://alpha.example", credential = "alpha-token")
        repository.save(alpha)

        val failure = runCatching { repository.clear() }.exceptionOrNull()

        assertNotNull(failure)
        assertEquals(GatewayConnectionSnapshot.EMPTY, repository.snapshot())
    }

    private fun repository(
        legacyEndpoint: String? = null,
        legacyCredential: String? = null,
        clock: () -> Long = { FIXED_TIME_MILLIS },
    ): StoredGatewayConnectionRepository {
        legacyCredential?.let(credentialStore::save)
        val legacyRepository =
            DefaultGatewayConnectionRepository(
                InMemoryGatewayConnectionDataSource(legacyEndpoint),
                credentialStore,
            )
        return repository(legacyRepository, clock)
    }

    private fun repository(
        legacyRepository: DefaultGatewayConnectionRepository,
        clock: () -> Long = { FIXED_TIME_MILLIS },
    ): StoredGatewayConnectionRepository =
        StoredGatewayConnectionRepository(
            storage = storage,
            credentialStore = credentialStore,
            legacyRepository = legacyRepository,
            normalizeEndpoint = ::normalizeGatewayEndpoint,
            clock = clock,
        )

    private fun connection(
        id: String,
        origin: String,
        machineLabel: String = "machine",
        credential: String? = "token-$id",
    ): SavedGatewayConnection =
        SavedGatewayConnection(
            id = ConnectionId(id),
            machineLabel = machineLabel,
            instance = InstanceIdentity(origin = origin),
            apiOrigin = origin,
            credential = credential,
            lastVerifiedAtMillis = 100L,
        )

    private class FailingReadDataSource : GatewayConnectionDataSource {
        override fun loadEndpoint(): String = error("legacy endpoint unavailable")

        override fun saveEndpoint(endpoint: String) = Unit
    }

    private class FailingClearDataSource : GatewayConnectionDataSource {
        override fun loadEndpoint(): String? = null

        override fun saveEndpoint(endpoint: String) = Unit

        override fun clearEndpoint(): Unit = error("legacy cleanup failed")
    }

    private class FailingKeyedCredentialStore(
        private val failure: Exception,
        private val legacyStore: GatewayCredentialStore,
    ) : GatewayCredentialStore {
        override fun load(): String? = legacyStore.load()

        override fun save(credential: String) = legacyStore.save(credential)

        override fun clear() = legacyStore.clear()

        override fun load(connectionId: ConnectionId): String? = legacyStore.load(connectionId)

        override fun save(
            connectionId: ConnectionId,
            credential: String,
        ): Unit = throw failure

        override fun clear(connectionId: ConnectionId) = legacyStore.clear(connectionId)
    }

    private class UnreadableCredentialStore : GatewayCredentialStore {
        override fun load(): String? = null

        override fun save(credential: String) = Unit

        override fun clear() = Unit

        override fun load(connectionId: ConnectionId): String? = error("unreadable credential")
    }

    private companion object {
        const val FIXED_TIME_MILLIS = 1_700_000_000_000L
    }
}
