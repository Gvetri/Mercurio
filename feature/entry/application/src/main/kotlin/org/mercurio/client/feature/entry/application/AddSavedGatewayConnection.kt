package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.GatewayProfileResolver
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository

data class AddSavedGatewayConnectionRequest(
    val endpoint: String,
    val profileName: String = SavedGatewayConnection.DEFAULT_PROFILE_NAME,
    val machineLabel: String = "",
    val bearerCredential: String,
    val installId: String? = null,
    val dashboardOrigin: String? = null,
)

data class SavedGatewayConnectionVerification(
    val connection: SavedGatewayConnection,
    val capabilities: GatewayCapabilities,
)

class AddSavedGatewayConnection(
    private val repository: SavedGatewayConnectionRepository,
    private val verifyConnection: VerifySavedGatewayConnection,
) {
    fun execute(request: AddSavedGatewayConnectionRequest): SavedGatewayConnectionVerification {
        val normalizedOrigin = normalizeGatewayEndpoint(request.endpoint)
        val profileName =
            GatewayProfileResolver.validateProfileName(
                request.profileName.trim().ifEmpty { SavedGatewayConnection.DEFAULT_PROFILE_NAME },
            )
        if (request.bearerCredential.isBlank()) {
            throw GatewayException(GatewayErrorCategory.AUTHENTICATION_FAILED)
        }
        val candidate =
            SavedGatewayConnection(
                id = ConnectionId.forConnection(normalizedOrigin, profileName),
                machineLabel =
                    request.machineLabel.trim().ifBlank { SavedGatewayConnection.machineLabelFor(normalizedOrigin) },
                instance = discoveredInstance(request, normalizedOrigin),
                apiOrigin = normalizedOrigin,
                dashboardOrigin = discoveredDashboardOrigin(request),
                profileName = profileName,
                credential = request.bearerCredential,
            )
        val capabilities = verifyConnection.execute(candidate)
        repository.switchActive(candidate.id)
        return SavedGatewayConnectionVerification(candidate, capabilities)
    }
}

private fun discoveredInstance(
    request: AddSavedGatewayConnectionRequest,
    normalizedOrigin: String,
): InstanceIdentity =
    InstanceIdentity(
        installId = request.installId?.trim()?.takeIf(String::isNotBlank),
        origin = normalizedOrigin,
    )

private fun discoveredDashboardOrigin(request: AddSavedGatewayConnectionRequest): String? =
    request.dashboardOrigin?.trim()?.takeIf(String::isNotEmpty)?.let(::normalizeGatewayEndpoint)
