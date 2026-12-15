package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.SessionId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class EndpointScopedRunRecoveryRegistryTest {
    @Test
    fun current_and_explicit_connection_access_share_cached_registries() =
        runBlocking<Unit> {
            var connection: ConnectionId? = CONNECTION_A_DEFAULT
            val storages = mutableMapOf<ConnectionId?, MemoryRunRecoveryStorage>()
            val registry =
                ConnectionScopedRunRecoveryRegistry(
                    connectionProvider = { connection },
                    storageForConnection = { value ->
                        MemoryRunRecoveryStorage().also { storages[value] = it }
                    },
                )
            val first = RunRecoveryEntry(SessionId("session-a"), RunId("run-a"))
            val second = RunRecoveryEntry(SessionId("session-b"), RunId("run-b"))

            registry.save(first)
            registry.registryForConnection(CONNECTION_B_DEFAULT).save(second)
            connection = CONNECTION_B_DEFAULT

            assertEquals(listOf(first), registry.registryForConnection(CONNECTION_A_DEFAULT).load())
            assertEquals(listOf(second), registry.load())
            assertEquals(2, storages.size)
            assertSame(
                registry.registryForConnection(CONNECTION_A_DEFAULT),
                registry.registryForConnection(CONNECTION_A_DEFAULT),
            )
        }

    @Test
    fun two_profiles_on_one_host_keep_separate_recovery_records() =
        runBlocking<Unit> {
            val storages = mutableMapOf<ConnectionId?, MemoryRunRecoveryStorage>()
            val registry =
                ConnectionScopedRunRecoveryRegistry(
                    connectionProvider = { CONNECTION_A_DEFAULT },
                    storageForConnection = { value -> MemoryRunRecoveryStorage().also { storages[value] = it } },
                )
            val defaultEntry = RunRecoveryEntry(SessionId("session-1"), RunId("run-1"))
            val betaEntry = RunRecoveryEntry(SessionId("session-1"), RunId("run-beta"))

            registry.saveForConnection(CONNECTION_A_DEFAULT, defaultEntry)
            registry.saveForConnection(CONNECTION_A_BETA, betaEntry)

            assertEquals(listOf(defaultEntry), registry.registryForConnection(CONNECTION_A_DEFAULT).load())
            assertEquals(listOf(betaEntry), registry.registryForConnection(CONNECTION_A_BETA).load())
            assertEquals(listOf(defaultEntry), registry.load())
            assertEquals(2, storages.size)
        }

    @Test
    fun clearing_one_connection_keeps_another_profile_on_the_same_host_intact() =
        runBlocking<Unit> {
            val storages = mutableMapOf<ConnectionId?, MemoryRunRecoveryStorage>()
            val registry =
                ConnectionScopedRunRecoveryRegistry(
                    connectionProvider = { CONNECTION_A_DEFAULT },
                    storageForConnection = { value -> MemoryRunRecoveryStorage().also { storages[value] = it } },
                )
            val defaultEntry = RunRecoveryEntry(SessionId("session-1"), RunId("run-1"))
            val betaEntry = RunRecoveryEntry(SessionId("session-1"), RunId("run-beta"))
            registry.saveForConnection(CONNECTION_A_DEFAULT, defaultEntry)
            registry.saveForConnection(CONNECTION_A_BETA, betaEntry)

            registry.clearForConnection(CONNECTION_A_DEFAULT)

            assertTrue(registry.registryForConnection(CONNECTION_A_DEFAULT).load().isEmpty())
            assertEquals(listOf(betaEntry), registry.registryForConnection(CONNECTION_A_BETA).load())
        }

    @Test
    fun the_legacy_endpoint_migration_reaches_the_connection_scope_storage() =
        runBlocking<Unit> {
            val storages = mutableMapOf<ConnectionId?, MemoryRunRecoveryStorage>()
            val registry =
                ConnectionScopedRunRecoveryRegistry(
                    connectionProvider = { CONNECTION_A_DEFAULT },
                    storageForConnection = { value -> MemoryRunRecoveryStorage().also { storages[value] = it } },
                )

            registry.migrateLegacyEndpoint("https://gateway.example/a", CONNECTION_A_DEFAULT)

            assertEquals(
                listOf("migrate:https://gateway.example/a:${CONNECTION_A_DEFAULT.value}"),
                storages.getValue(CONNECTION_A_DEFAULT).operations,
            )
            assertTrue(storages[CONNECTION_A_BETA] == null)
        }

    @Test
    fun a_failed_save_is_available_to_a_recreated_connection_registry_until_it_is_durable() =
        runBlocking<Unit> {
            val storage = FailingRunRecoveryStorage()
            val entry = RunRecoveryEntry(SessionId("session"), RunId("run"))
            val firstRegistry =
                ConnectionScopedRunRecoveryRegistry(
                    connectionProvider = { CONNECTION_A_DEFAULT },
                    storageForConnection = { storage },
                )

            try {
                firstRegistry.save(entry)
                fail("Expected the storage failure")
            } catch (_: IllegalStateException) {
            }

            val recreatedRegistry =
                ConnectionScopedRunRecoveryRegistry(
                    connectionProvider = { CONNECTION_A_DEFAULT },
                    storageForConnection = { storage },
                )
            assertEquals(listOf(entry), recreatedRegistry.load())

            storage.failWrites = false
            recreatedRegistry.save(entry)
            assertEquals(listOf(entry), recreatedRegistry.load())
            recreatedRegistry.remove(entry)
            assertEquals(emptyList<RunRecoveryEntry>(), recreatedRegistry.load())
        }

    @Test
    fun separate_connection_registries_serialize_shared_storage_transactions() =
        runBlocking<Unit> {
            val storage = ConcurrentRunRecoveryStorage()
            val firstRegistry =
                ConnectionScopedRunRecoveryRegistry(
                    connectionProvider = { CONNECTION_A_DEFAULT },
                    storageForConnection = { storage },
                )
            val secondRegistry =
                ConnectionScopedRunRecoveryRegistry(
                    connectionProvider = { CONNECTION_A_DEFAULT },
                    storageForConnection = { storage },
                )
            val first = RunRecoveryEntry(SessionId("session-a"), RunId("run-a"))
            val second = RunRecoveryEntry(SessionId("session-b"), RunId("run-b"))
            val start = CountDownLatch(1)
            val executor = Executors.newFixedThreadPool(2)
            try {
                val firstSave =
                    executor.submit {
                        start.await()
                        runBlocking { firstRegistry.save(first) }
                    }
                val secondSave =
                    executor.submit {
                        start.await()
                        runBlocking { secondRegistry.save(second) }
                    }
                start.countDown()
                firstSave.get(2, TimeUnit.SECONDS)
                secondSave.get(2, TimeUnit.SECONDS)
            } finally {
                executor.shutdownNow()
            }

            assertEquals(1, storage.maximumConcurrentLoads.get())
            assertEquals(setOf(first, second), firstRegistry.load().toSet())
        }

    private class MemoryRunRecoveryStorage : RunRecoveryStorage {
        private var entries = emptySet<RunRecoveryEntry>()
        val operations = mutableListOf<String>()

        override fun load(): Set<RunRecoveryEntry> = entries

        override fun save(entries: Set<RunRecoveryEntry>) {
            this.entries = entries
        }

        override fun migrateLegacyEndpoint(
            endpoint: String,
            connectionId: ConnectionId,
        ) {
            operations += "migrate:$endpoint:${connectionId.value}"
        }
    }

    private class FailingRunRecoveryStorage : RunRecoveryStorage {
        var failWrites = true
        private var entries = emptySet<RunRecoveryEntry>()

        override fun load(): Set<RunRecoveryEntry> = entries

        override fun save(entries: Set<RunRecoveryEntry>) {
            if (failWrites) error("write failed")
            this.entries = entries
        }
    }

    private class ConcurrentRunRecoveryStorage : RunRecoveryStorage {
        private var entries = emptySet<RunRecoveryEntry>()
        private val activeLoads = AtomicInteger()
        private val loadWindow = CountDownLatch(2)
        val maximumConcurrentLoads = AtomicInteger()

        override fun load(): Set<RunRecoveryEntry> {
            val concurrent = activeLoads.incrementAndGet()
            maximumConcurrentLoads.accumulateAndGet(concurrent, ::maxOf)
            try {
                loadWindow.countDown()
                loadWindow.await(LOAD_WINDOW_MILLIS, TimeUnit.MILLISECONDS)
                return entries
            } finally {
                activeLoads.decrementAndGet()
            }
        }

        override fun save(entries: Set<RunRecoveryEntry>) {
            this.entries = entries
        }
    }

    private companion object {
        const val ENDPOINT_A = "https://gateway.example/a"
        const val ENDPOINT_B = "https://gateway.example/b"
        const val LOAD_WINDOW_MILLIS = 50L
        val CONNECTION_A_DEFAULT: ConnectionId = ConnectionId.forConnection(ENDPOINT_A, "default")
        val CONNECTION_A_BETA: ConnectionId = ConnectionId.forConnection(ENDPOINT_A, "beta")
        val CONNECTION_B_DEFAULT: ConnectionId = ConnectionId.forConnection(ENDPOINT_B, "default")
    }
}
