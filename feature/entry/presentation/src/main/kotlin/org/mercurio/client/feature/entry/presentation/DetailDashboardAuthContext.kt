package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.InstanceIdentity

internal data class DetailDashboardAuthContext(
    val instance: InstanceIdentity,
    val dashboardOrigin: String,
    val authFlows: Set<DashboardAuthFlow>,
    val gatewayMode: DashboardGatewayMode,
    val gatewayRunning: Boolean,
)
