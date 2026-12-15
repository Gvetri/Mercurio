package org.mercurio.client.feature.entry.wiring

import org.mercurio.client.feature.entry.application.SingleFlightConnectionReverifier
import org.mercurio.client.feature.entry.application.VerifySavedGatewayConnection
import org.mercurio.client.feature.entry.data.DefaultGatewayClient
import org.mercurio.client.feature.entry.data.GatewayTransport
import org.mercurio.client.feature.entry.data.OkHttpGatewayTransport
import org.mercurio.client.feature.entry.domain.GatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository

internal fun buildSavedConnectionReverifier(
    repository: SavedGatewayConnectionRepository,
    overrides: EntryWiringOverrides,
): SingleFlightConnectionReverifier =
    SingleFlightConnectionReverifier(
        repository = repository,
        verifySavedConnection =
            VerifySavedGatewayConnection(repository) { endpoint, bearerCredential ->
                overrides.capabilityDiscovery?.invoke(endpoint, bearerCredential)
                    ?: DefaultGatewayClient(endpoint, bearerCredential).discoverCapabilities()
            },
    )

internal fun profileAwareGatewayClientFactory(
    repository: SavedGatewayConnectionRepository,
    transport: GatewayTransport = OkHttpGatewayTransport(),
    manifest: GatewayCapabilityManifest = PublicBetaGatewayCapabilityManifest.current,
): (endpoint: String, bearerCredential: String) -> DefaultGatewayClient =
    { endpoint, bearerCredential ->
        DefaultGatewayClient(
            endpoint = endpoint,
            bearerToken = bearerCredential,
            transport = transport,
            manifest = manifest,
            profileName = activeProfileName(repository, endpoint),
        )
    }

private fun activeProfileName(
    repository: SavedGatewayConnectionRepository,
    endpoint: String,
): String =
    repository
        .activeConnection()
        ?.takeIf { connection -> connection.apiOrigin == endpoint }
        ?.profileName
        ?: SavedGatewayConnection.DEFAULT_PROFILE_NAME
