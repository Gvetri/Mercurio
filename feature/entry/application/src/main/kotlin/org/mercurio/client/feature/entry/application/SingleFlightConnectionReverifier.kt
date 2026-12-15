package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.GatewayConnectionPersistenceException
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository
import java.util.concurrent.atomic.AtomicBoolean

sealed interface ConnectionReverificationOutcome {
    data object Verified : ConnectionReverificationOutcome

    data class Failed(
        val category: GatewayErrorCategory,
    ) : ConnectionReverificationOutcome

    data object StorageFailed : ConnectionReverificationOutcome

    data object Skipped : ConnectionReverificationOutcome

    data object NoActiveConnection : ConnectionReverificationOutcome
}

class SingleFlightConnectionReverifier(
    private val repository: SavedGatewayConnectionRepository,
    private val verifySavedConnection: VerifySavedGatewayConnection,
    private val inFlight: AtomicBoolean = AtomicBoolean(false),
) {
    fun reverifyActiveConnection(): ConnectionReverificationOutcome {
        if (!inFlight.compareAndSet(false, true)) return ConnectionReverificationOutcome.Skipped
        return try {
            val active = repository.activeConnection()
            if (active == null) {
                ConnectionReverificationOutcome.NoActiveConnection
            } else {
                verifySavedConnection.execute(active)
                ConnectionReverificationOutcome.Verified
            }
        } catch (error: GatewayException) {
            ConnectionReverificationOutcome.Failed(error.category)
        } catch (_: GatewayConnectionPersistenceException) {
            ConnectionReverificationOutcome.StorageFailed
        } catch (_: Exception) {
            ConnectionReverificationOutcome.Failed(GatewayErrorCategory.GATEWAY_REQUEST_FAILED)
        } finally {
            inFlight.set(false)
        }
    }
}
