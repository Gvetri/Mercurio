package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.SessionId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DefaultRunRecoveryRegistryTest {
    @Test
    fun separate_registries_serialize_read_modify_write_transactions() =
        runBlocking<Unit> {
            val first = RunRecoveryEntry(SessionId("session-1"), RunId("run-1"))
            val second = RunRecoveryEntry(SessionId("session-2"), RunId("run-2"))
            val storage = DelayedRunRecoveryStorage()
            val firstRegistry = DefaultRunRecoveryRegistry(storage)
            val secondRegistry = DefaultRunRecoveryRegistry(storage)
            val ready = CountDownLatch(2)
            val start = CountDownLatch(1)
            val executor = Executors.newFixedThreadPool(2)

            try {
                val firstTask =
                    executor.submit {
                        ready.countDown()
                        start.await(TEST_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                        runBlocking { firstRegistry.save(first) }
                    }
                val secondTask =
                    executor.submit {
                        ready.countDown()
                        start.await(TEST_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                        runBlocking { secondRegistry.save(second) }
                    }
                assertEquals(true, ready.await(TEST_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))
                start.countDown()
                firstTask.get(TEST_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
                secondTask.get(TEST_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)

                assertEquals(listOf(first, second), firstRegistry.load())
            } finally {
                executor.shutdownNow()
            }
        }

    @Test
    fun the_legacy_endpoint_migration_reaches_the_storage() =
        runBlocking<Unit> {
            val storage = DelayedRunRecoveryStorage()
            val registry = DefaultRunRecoveryRegistry(storage)
            val connectionId = ConnectionId.forConnection("https://gateway.example", "default")

            registry.migrateLegacyEndpoint("https://gateway.example", connectionId)

            assertEquals(
                listOf("https://gateway.example:${connectionId.value}"),
                storage.migrations,
            )
        }

    private class DelayedRunRecoveryStorage : RunRecoveryStorage {
        private var entries = emptySet<RunRecoveryEntry>()
        val migrations = mutableListOf<String>()

        override fun load(): Set<RunRecoveryEntry> = entries

        @Suppress("ForbiddenMethodCall")
        override fun save(entries: Set<RunRecoveryEntry>) {
            Thread.sleep(10)
            this.entries = entries
        }

        override fun migrateLegacyEndpoint(
            endpoint: String,
            connectionId: ConnectionId,
        ) {
            migrations += "$endpoint:${connectionId.value}"
        }
    }

    private companion object {
        const val TEST_TIMEOUT_MILLIS = 5_000L
    }
}
