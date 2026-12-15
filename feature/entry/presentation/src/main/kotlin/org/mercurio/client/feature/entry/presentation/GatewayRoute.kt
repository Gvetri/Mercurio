package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.ConnectionId

sealed interface GatewayRoute {
    data object List : GatewayRoute

    data class Detail(
        val connectionId: ConnectionId,
    ) : GatewayRoute

    data object Add : GatewayRoute
}
