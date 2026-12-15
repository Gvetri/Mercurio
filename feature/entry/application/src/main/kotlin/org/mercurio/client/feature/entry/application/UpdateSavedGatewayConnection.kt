package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository

data class UpdateSavedGatewayConnectionRequest(
    val connectionId: ConnectionId,
    val machineLabel: String,
    val bearerCredential: String,
)

class UpdateSavedGatewayConnection(
    private val repository: SavedGatewayConnectionRepository,
    private val verifyConnection: VerifySavedGatewayConnection,
) {
    fun execute(request: UpdateSavedGatewayConnectionRequest): SavedGatewayConnectionVerification {
        val existing =
            repository.snapshot().connections.firstOrNull { connection -> connection.id == request.connectionId }
                ?: throw IllegalArgumentException("Unknown saved connection.")
        val updated =
            existing.copy(
                machineLabel =
                    request.machineLabel.trim().ifBlank {
                        SavedGatewayConnection.machineLabelFor(existing.apiOrigin)
                    },
                credential = request.bearerCredential.ifBlank { existing.credential },
            )
        val capabilities = verifyConnection.execute(updated)
        return SavedGatewayConnectionVerification(updated, capabilities)
    }
}
