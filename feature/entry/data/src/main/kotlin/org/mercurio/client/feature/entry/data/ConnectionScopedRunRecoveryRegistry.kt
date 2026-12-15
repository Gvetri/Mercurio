package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry
import org.mercurio.client.feature.entry.domain.RunRecoveryRegistry

/**
 * Shares connection-scoped registries so every holder uses the same storage transactions.
 *
 * The registry map serializes through one per-instance [Mutex]. The fallback entries are shared by
 * every registry, so they serialize through their own process-wide [Mutex]; two registries cannot
 * mutate the same fallback set concurrently. Each registry's own read-modify-write serializes
 * through the shared storage-transaction [Mutex] that every registry instance takes. Loads and
 * removals of a registry delegate to those same methods, so no path takes a transaction lock
 * twice.
 *
 * A load reads the fallback entries before the durable ones. A successful save writes durable
 * first and then drops the fallback copy; with that order a load that races a successful save
 * reports the entry from at least one side, so it is never observed as missing.
 */
class ConnectionScopedRunRecoveryRegistry(
    private val connectionProvider: () -> ConnectionId?,
    private val storageForConnection: (ConnectionId?) -> RunRecoveryStorage,
) : RunRecoveryRegistry {
    private val registries = mutableMapOf<ConnectionId?, DefaultRunRecoveryRegistry>()
    private val connectionViews = mutableMapOf<ConnectionId, RunRecoveryRegistry>()
    private val registryMutex = Mutex()

    override suspend fun load(): List<RunRecoveryEntry> = loadForConnection(connectionProvider())

    override suspend fun save(entry: RunRecoveryEntry) {
        saveForConnection(connectionProvider(), entry)
    }

    suspend fun saveForConnection(
        connectionId: ConnectionId?,
        entry: RunRecoveryEntry,
    ) {
        try {
            registry(connectionId).save(entry)
            FallbackRecoveryEntries.remove(connectionId, entry)
        } catch (error: CancellationException) {
            throw error
        } catch (expectedError: Exception) {
            FallbackRecoveryEntries.add(connectionId, entry)
            throw expectedError
        }
    }

    override suspend fun remove(entry: RunRecoveryEntry) {
        removeForConnection(connectionProvider(), entry)
    }

    suspend fun removeForConnection(
        connectionId: ConnectionId?,
        entry: RunRecoveryEntry,
    ) {
        registry(connectionId).remove(entry)
        FallbackRecoveryEntries.remove(connectionId, entry)
    }

    suspend fun clearForConnection(connectionId: ConnectionId?) {
        registry(connectionId).clear()
        FallbackRecoveryEntries.clear(connectionId)
    }

    override suspend fun migrateLegacyEndpoint(
        endpoint: String,
        connectionId: ConnectionId,
    ) {
        registry(connectionId).migrateLegacyEndpoint(endpoint, connectionId)
    }

    suspend fun registryForConnection(connectionId: ConnectionId): RunRecoveryRegistry =
        registryMutex.withLock {
            connectionViews.getOrPut(connectionId) {
                object : RunRecoveryRegistry {
                    override suspend fun load(): List<RunRecoveryEntry> = loadForConnection(connectionId)

                    override suspend fun save(entry: RunRecoveryEntry) {
                        saveForConnection(connectionId, entry)
                    }

                    override suspend fun remove(entry: RunRecoveryEntry) {
                        removeForConnection(connectionId, entry)
                    }
                }
            }
        }

    private suspend fun loadForConnection(connectionId: ConnectionId?): List<RunRecoveryEntry> {
        val fallback = FallbackRecoveryEntries.snapshot(connectionId)
        val durable = RunRecoveryStorageTransactions.mutex.withLock { registry(connectionId).load() }
        return (durable + fallback)
            .distinct()
            .sortedWith(compareBy({ it.sessionId.value }, { it.runId.value }))
    }

    private suspend fun registry(connectionId: ConnectionId?): DefaultRunRecoveryRegistry =
        registryMutex.withLock {
            registries.getOrPut(connectionId) {
                DefaultRunRecoveryRegistry(storageForConnection(connectionId))
            }
        }
}

private object FallbackRecoveryEntries {
    private val mutex = Mutex()
    private val pending = mutableMapOf<ConnectionId?, MutableSet<RunRecoveryEntry>>()

    suspend fun snapshot(connectionId: ConnectionId?): List<RunRecoveryEntry> =
        mutex.withLock { forConnection(connectionId).toList() }

    suspend fun add(
        connectionId: ConnectionId?,
        entry: RunRecoveryEntry,
    ) {
        mutex.withLock {
            forConnection(connectionId).add(entry)
        }
    }

    suspend fun remove(
        connectionId: ConnectionId?,
        entry: RunRecoveryEntry,
    ) {
        mutex.withLock {
            forConnection(connectionId).remove(entry)
            if (pending[connectionId].isNullOrEmpty()) pending.remove(connectionId)
        }
    }

    suspend fun clear(connectionId: ConnectionId?) {
        mutex.withLock {
            pending.remove(connectionId)
        }
    }

    private fun forConnection(connectionId: ConnectionId?): MutableSet<RunRecoveryEntry> =
        pending.getOrPut(connectionId) {
            mutableSetOf()
        }
}
