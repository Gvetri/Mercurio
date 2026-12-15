package org.mercurio.client.feature.entry.wiring

import org.mercurio.client.feature.entry.application.normalizeGatewayEndpoint
import org.mercurio.client.feature.entry.domain.legacyEndpointStorageNamespace

internal fun legacyEndpointScopeNamespace(endpoint: String): String {
    val canonicalEndpoint = runCatching { normalizeGatewayEndpoint(endpoint) }.getOrDefault(endpoint.trim())
    return legacyEndpointStorageNamespace(canonicalEndpoint)
}
