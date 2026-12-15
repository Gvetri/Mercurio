package org.mercurio.client.feature.entry.domain

data class GatewayConnectionSnapshot(
    val connections: List<SavedGatewayConnection>,
    val activeConnectionId: ConnectionId?,
) {
    init {
        require(connections.distinctBy { connection -> connection.id }.size == connections.size) {
            "Saved connection ids must be unique."
        }
        require(activeConnectionId == null || connections.any { connection -> connection.id == activeConnectionId }) {
            "The active connection must be one of the saved connections."
        }
        require(connections.isEmpty() == (activeConnectionId == null)) {
            "Saved connections must have exactly one active connection."
        }
    }

    val activeConnection: SavedGatewayConnection?
        get() = connections.firstOrNull { connection -> connection.id == activeConnectionId }

    companion object {
        val EMPTY = GatewayConnectionSnapshot(emptyList(), null)
    }
}
