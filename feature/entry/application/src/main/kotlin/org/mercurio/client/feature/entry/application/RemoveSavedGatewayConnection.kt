package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository
import kotlin.coroutines.cancellation.CancellationException

class RemoveSavedGatewayConnection(
    private val repository: SavedGatewayConnectionRepository,
    private val clearConnectionSpecificData: suspend (ConnectionId) -> Unit = {},
) {
    suspend fun execute(connectionId: ConnectionId) {
        var failure: Exception? = null
        try {
            repository.remove(connectionId)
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
