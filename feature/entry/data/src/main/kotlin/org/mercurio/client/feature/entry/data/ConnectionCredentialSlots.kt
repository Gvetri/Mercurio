package org.mercurio.client.feature.entry.data

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayConnectionPersistenceException
import org.mercurio.client.feature.entry.domain.GatewayCredentialStore

internal class ConnectionCredentialSlots(
    private val credentialStore: GatewayCredentialStore,
) {
    fun load(connectionId: ConnectionId): String? =
        runCatching { credentialStore.load(connectionId) }.getOrNull()?.takeIf(String::isNotBlank)

    fun save(
        connectionId: ConnectionId,
        credential: String?,
    ) {
        write {
            if (credential == null) {
                credentialStore.clear(connectionId)
            } else {
                credentialStore.save(connectionId, credential)
            }
        }
    }

    fun clear(connectionId: ConnectionId) {
        write { credentialStore.clear(connectionId) }
    }

    fun restore(
        connectionId: ConnectionId,
        credential: String?,
    ) {
        runCatching {
            if (credential == null) {
                credentialStore.clear(connectionId)
            } else {
                credentialStore.save(connectionId, credential)
            }
        }
    }

    private fun write(action: () -> Unit) {
        try {
            action()
        } catch (expectedError: Exception) {
            throw expectedError as? GatewayConnectionPersistenceException
                ?: GatewayConnectionPersistenceException(expectedError)
        }
    }
}
