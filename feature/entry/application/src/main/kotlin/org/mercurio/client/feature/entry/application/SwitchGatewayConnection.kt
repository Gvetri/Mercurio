package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository

class SwitchGatewayConnection(
    private val repository: SavedGatewayConnectionRepository,
) {
    fun execute(connectionId: ConnectionId): SavedGatewayConnection {
        val connection =
            repository.snapshot().connections.firstOrNull { saved -> saved.id == connectionId }
                ?: throw IllegalArgumentException("Unknown saved connection.")
        repository.switchActive(connectionId)
        return connection
    }
}
