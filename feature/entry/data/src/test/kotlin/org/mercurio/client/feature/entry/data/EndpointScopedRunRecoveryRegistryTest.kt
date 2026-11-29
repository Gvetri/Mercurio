package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.SessionId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class EndpointScopedRunRecoveryRegistryTest {
    @Test
    fun current_and_explicit_endpoint_access_share_cached_registries() =
        runBlocking<Unit> {
            var endpoint: String? = "https://gateway-a.example"
            val storages = mutableMapOf<String?, MemoryRunRecoveryStorage>()
            val registry =
                EndpointScopedRunRecoveryRegistry(
                    endpointProvider = { endpoint },
                    storageForEndpoint = { value ->
                        MemoryRunRecoveryStorage().also { storages[value] = it }
                    },
                )
            val first = RunRecoveryEntry(SessionId("session-a"), RunId("run-a"))
            val second = RunRecoveryEntry(SessionId("session-b"), RunId("run-b"))

            registry.save(first)
            registry.registryForEndpoint("https://gateway-b.example").save(second)
            endpoint = "https://gateway-b.example"

            assertEquals(listOf(first), registry.registryForEndpoint("https://gateway-a.example").load())
            assertEquals(listOf(second), registry.load())
            assertEquals(2, storages.size)
            assertSame(
                registry.registryForEndpoint("https://gateway-a.example"),
                registry.registryForEndpoint("https://gateway-a.example"),
            )
        }

    @Test
    fun a_failed_save_is_available_to_a_recreated_endpoint_registry_until_it_is_durable() =
        runBlocking<Unit> {
            val storage = FailingRunRecoveryStorage()
            val entry = RunRecoveryEntry(SessionId("session"), RunId("run"))
            val firstRegistry =
                EndpointScopedRunRecoveryRegistry(
                    endpointProvider = { "https://gateway.example" },
                    storageForEndpoint = { storage },
                )

            try {
                firstRegistry.save(entry)
                fail("Expected the storage failure")
            } catch (_: IllegalStateException) {
            }

            val recreatedRegistry =
                EndpointScopedRunRecoveryRegistry(
                    endpointProvider = { "https://gateway.example" },
                    storageForEndpoint = { storage },
                )
            assertEquals(listOf(entry), recreatedRegistry.load())

            storage.failWrites = false
            recreatedRegistry.save(entry)
            assertEquals(listOf(entry), recreatedRegistry.load())
            recreatedRegistry.remove(entry)
            assertEquals(emptyList<RunRecoveryEntry>(), recreatedRegistry.load())
        }

    @Test
    fun separate_endpoint_registries_serialize_shared_storage_transactions() =
        runBlocking<Unit> {
            val storage = ConcurrentRunRecoveryStorage()
            val firstRegistry =
                EndpointScopedRunRecoveryRegistry(
                    endpointProvider = { "https://gateway.example" },
                    storageForEndpoint = { storage },
                )
            val secondRegistry =
                EndpointScopedRunRecoveryRegistry(
                    endpointProvider = { "https://gateway.example" },
                    storageForEndpoint = { storage },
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

        override fun load(): Set<RunRecoveryEntry> = entries

        override fun save(entries: Set<RunRecoveryEntry>) {
            this.entries = entries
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
        val maximumConcurrentLoads = AtomicInteger()

        @Suppress("ForbiddenMethodCall")
        override fun load(): Set<RunRecoveryEntry> {
            val active = activeLoads.incrementAndGet()
            maximumConcurrentLoads.updateAndGet { current -> maxOf(current, active) }
            Thread.sleep(25)
            activeLoads.decrementAndGet()
            return entries
        }

        override fun save(entries: Set<RunRecoveryEntry>) {
            this.entries = entries
        }
    }
}
