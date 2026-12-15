package org.mercurio.client.feature.entry.data

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCredentialStore

class InMemoryGatewayCredentialStore(
    private var credential: String? = null,
) : GatewayCredentialStore {
    private val connectionCredentials = mutableMapOf<ConnectionId, String>()

    override fun load(): String? = credential

    override fun save(credential: String) {
        this.credential = credential
    }

    override fun clear() {
        credential = null
    }

    override fun load(connectionId: ConnectionId): String? = connectionCredentials[connectionId]

    override fun save(
        connectionId: ConnectionId,
        credential: String,
    ) {
        connectionCredentials[connectionId] = credential
    }

    override fun clear(connectionId: ConnectionId) {
        connectionCredentials.remove(connectionId)
    }
}
