package org.mercurio.client.feature.entry.data

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection

internal class LegacyConnectionMigration(
    private val legacyRepository: DefaultGatewayConnectionRepository,
    private val normalizeEndpoint: (String) -> String,
) {
    fun migratedConnection(): SavedGatewayConnection? {
        val endpoint = runCatching { legacyRepository.legacyEndpoint() }.getOrNull()
        val normalized = endpoint?.let { value -> runCatching { normalizeEndpoint(value) }.getOrNull() }
        return normalized?.let { value ->
            val credential =
                runCatching { legacyRepository.legacyCredential() }.getOrNull()?.takeIf(String::isNotBlank)
            runCatching {
                SavedGatewayConnection(
                    id = ConnectionId.forConnection(value, SavedGatewayConnection.DEFAULT_PROFILE_NAME),
                    machineLabel = SavedGatewayConnection.machineLabelFor(value),
                    instance = InstanceIdentity(origin = value),
                    apiOrigin = value,
                    profileName = SavedGatewayConnection.DEFAULT_PROFILE_NAME,
                    credential = credential,
                )
            }.getOrNull()
        }
    }
}
