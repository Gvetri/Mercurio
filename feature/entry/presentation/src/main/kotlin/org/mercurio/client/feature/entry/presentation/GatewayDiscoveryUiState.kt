package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode

sealed interface GatewayDiscoveryUiState {
    data object Idle : GatewayDiscoveryUiState

    data object Loading : GatewayDiscoveryUiState

    data class Available(
        val dashboardOrigin: String,
        val installId: String?,
        val version: String,
        val gatewayMode: DashboardGatewayMode,
        val profiles: List<String>,
        val gatewayRunning: Boolean = true,
        val authFlows: Set<DashboardAuthFlow> = emptySet(),
    ) : GatewayDiscoveryUiState

    data object UngatedRefused : GatewayDiscoveryUiState

    data object Unavailable : GatewayDiscoveryUiState
}
