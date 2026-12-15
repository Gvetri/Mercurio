package org.mercurio.client.feature.entry.domain

interface SavedGatewayConnectionRepository {
    fun snapshot(): GatewayConnectionSnapshot

    fun connections(): List<SavedGatewayConnection> = snapshot().connections

    fun activeConnection(): SavedGatewayConnection? = snapshot().activeConnection

    fun save(connection: SavedGatewayConnection)

    fun switchActive(connectionId: ConnectionId)

    fun remove(connectionId: ConnectionId)
}
