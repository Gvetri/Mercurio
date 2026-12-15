package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.application.normalizeGatewayEndpoint
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection

/**
 * The connection scope of the current Session holder. The wired provider resolves the active
 * saved connection's id, so two profiles on one host keep separate stores. Without a provider,
 * the deterministic default connection of the endpoint is the scope, which is the same id the
 * migrated single connection carries.
 */
internal fun EntryStateHolder.connectionScopeId(endpoint: String = mutableUiState.value.endpoint): ConnectionId =
    connectionScopeOrNull(endpoint)
        ?: ConnectionId.forConnection(UNBOUND_SCOPE_ENDPOINT, SavedGatewayConnection.DEFAULT_PROFILE_NAME)

internal fun EntryStateHolder.connectionScopeOrNull(endpoint: String = mutableUiState.value.endpoint): ConnectionId? =
    activeConnectionId?.invoke()
        ?: endpoint.takeIf(String::isNotBlank)?.let(::defaultConnectionIdFor)

private fun defaultConnectionIdFor(endpoint: String): ConnectionId =
    ConnectionId.forConnection(
        runCatching { normalizeGatewayEndpoint(endpoint) }.getOrDefault(endpoint.trim()),
        SavedGatewayConnection.DEFAULT_PROFILE_NAME,
    )

private const val UNBOUND_SCOPE_ENDPOINT = "unbound"
