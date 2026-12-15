package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayConnectionRepository
import kotlin.coroutines.cancellation.CancellationException

class RemoveGatewayConnection(
    private val gatewayConnectionRepository: GatewayConnectionRepository,
    private val removedConnectionId: () -> ConnectionId? = { null },
    private val clearConnectionSpecificData: suspend (ConnectionId?) -> Unit = {},
) {
    suspend fun execute() {
        var failure: Exception? = null
        val connectionId =
            try {
                removedConnectionId()
            } catch (expectedError: Exception) {
                failure = expectedError
                null
            }
        try {
            gatewayConnectionRepository.clear()
        } catch (expectedError: Exception) {
            failure = expectedError
        }
        try {
            clearConnectionSpecificData(connectionId)
        } catch (error: CancellationException) {
            throw error
        } catch (expectedError: Exception) {
            failure = failure ?: expectedError
        }
        failure?.let { throw it }
    }
}
