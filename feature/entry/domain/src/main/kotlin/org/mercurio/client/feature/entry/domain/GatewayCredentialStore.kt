package org.mercurio.client.feature.entry.domain

/**
 * Process-local boundary for a Gateway credential.
 *
 * The single-slot members serve the legacy connection and the connection-scoped members hold one
 * API key per saved connection. A single-slot implementation keeps working for one connection
 * through the defaults.
 */
interface GatewayCredentialStore {
    fun load(): String?

    fun save(credential: String)

    fun clear()

    fun load(connectionId: ConnectionId): String? = load()

    fun save(
        connectionId: ConnectionId,
        credential: String,
    ) = save(credential)

    fun clear(connectionId: ConnectionId) = clear()
}
