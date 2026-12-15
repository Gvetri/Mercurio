package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.DashboardStatus
import org.mercurio.client.feature.entry.domain.DashboardStatusProbePort
import org.mercurio.client.feature.entry.domain.DashboardStatusProbeResult

internal class FakeDashboardStatusProbePort(
    var result: DashboardStatusProbeResult = DashboardStatusProbeResult.Unavailable,
) : DashboardStatusProbePort {
    val probedOrigins = mutableListOf<String>()
    val resultsByOrigin = mutableMapOf<String, DashboardStatusProbeResult>()

    override fun probe(dashboardOrigin: String): DashboardStatusProbeResult {
        probedOrigins += dashboardOrigin
        return resultsByOrigin[dashboardOrigin] ?: result
    }
}

internal fun discoveryStatus(
    installId: String? = "synthetic-install-1",
    profiles: List<String> = listOf("default", "records-dev"),
    version: String = "1.2.3",
    gatewayMode: DashboardGatewayMode = DashboardGatewayMode.MULTIPLEX,
    authFlows: Set<DashboardAuthFlow> = setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE),
): DashboardStatus =
    DashboardStatus(
        installId = installId,
        version = version,
        releaseDate = "2026-12-15",
        gatewayRunning = true,
        gatewayState = "running",
        gatewayMode = gatewayMode,
        profiles = profiles,
        authRequired = true,
        authFlows = authFlows,
    )
