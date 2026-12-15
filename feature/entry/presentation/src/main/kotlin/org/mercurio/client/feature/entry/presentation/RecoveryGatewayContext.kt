package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.SessionGatewayPort

internal data class RecoveryGatewayContext(
    val connectionId: ConnectionId,
    val sessionGateway: SessionGatewayPort,
    val runGateway: RunGatewayPort,
)
