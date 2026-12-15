package org.mercurio.client.feature.entry.wiring

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection

internal fun connectionScopeFor(
    endpoint: String,
    profileName: String = SavedGatewayConnection.DEFAULT_PROFILE_NAME,
): ConnectionId = ConnectionId.forConnection(endpoint, profileName)
