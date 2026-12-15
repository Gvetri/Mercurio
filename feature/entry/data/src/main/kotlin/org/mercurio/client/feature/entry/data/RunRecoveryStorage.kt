package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.sync.Mutex
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.RunRecoveryEntry

interface RunRecoveryStorage {
    fun load(): Set<RunRecoveryEntry>

    fun save(entries: Set<RunRecoveryEntry>)

    fun clear() {
        save(emptySet())
    }

    fun migrateLegacyEndpoint(
        endpoint: String,
        connectionId: ConnectionId,
    ) = Unit
}

internal object RunRecoveryStorageTransactions {
    val mutex = Mutex()
}
