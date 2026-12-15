package org.mercurio.client.feature.entry.data

import org.mercurio.client.feature.entry.domain.GatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.GatewayContractPort
import org.mercurio.client.feature.entry.domain.GatewayProfileResolver
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection

class DefaultGatewayClient(
    endpoint: String,
    bearerToken: String,
    transport: GatewayTransport = OkHttpGatewayTransport(),
    manifest: GatewayCapabilityManifest = PublicBetaGatewayCapabilityManifest.current,
    profileName: String = SavedGatewayConnection.DEFAULT_PROFILE_NAME,
) : GatewayContractPort by GatewayClientOperations(
        calls =
            GatewayClientCalls(
                endpoint = GatewayProfileResolver.resolveProfileApiBaseUrl(endpoint, profileName),
                bearerToken = bearerToken,
                transport = transport,
            ),
        manifest = manifest,
    )
