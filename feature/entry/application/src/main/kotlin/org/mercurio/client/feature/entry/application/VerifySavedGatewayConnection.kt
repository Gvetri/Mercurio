package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.GatewayConnectionPersistenceException
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.GatewayProfileResolver
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository
import org.mercurio.client.feature.entry.domain.satisfies

class VerifySavedGatewayConnection(
    private val repository: SavedGatewayConnectionRepository,
    private val manifest: GatewayCapabilityManifest = PublicBetaGatewayCapabilityManifest.current,
    private val clock: () -> Long = System::currentTimeMillis,
    private val discoverCapabilities: (endpoint: String, bearerCredential: String) -> GatewayCapabilities,
) {
    fun execute(connection: SavedGatewayConnection): GatewayCapabilities {
        val normalizedOrigin = normalizeGatewayEndpoint(connection.apiOrigin)
        val apiBaseUrl = GatewayProfileResolver.resolveProfileApiBaseUrl(normalizedOrigin, connection.profileName)
        val credential =
            connection.credential ?: throw GatewayException(GatewayErrorCategory.AUTHENTICATION_FAILED)
        val capabilities = discoverCapabilities(apiBaseUrl, credential)
        if (!capabilities.satisfies(manifest)) {
            throw GatewayException(GatewayErrorCategory.REQUIRED_FEATURE_UNAVAILABLE)
        }
        persist(connection.copy(apiOrigin = normalizedOrigin, lastVerifiedAtMillis = clock()))
        return capabilities
    }

    private fun persist(connection: SavedGatewayConnection) {
        try {
            repository.save(connection)
        } catch (error: GatewayConnectionPersistenceException) {
            throw error
        } catch (expectedError: Exception) {
            throw GatewayConnectionPersistenceException(expectedError)
        }
    }
}
