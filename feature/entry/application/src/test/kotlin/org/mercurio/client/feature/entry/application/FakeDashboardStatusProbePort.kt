package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.DashboardStatus
import org.mercurio.client.feature.entry.domain.DashboardStatusProbePort
import org.mercurio.client.feature.entry.domain.DashboardStatusProbeResult

internal class FakeDashboardStatusProbePort(
    var result: DashboardStatusProbeResult = DashboardStatusProbeResult.Unavailable,
) : DashboardStatusProbePort {
    val probedOrigins = mutableListOf<String>()

    override fun probe(dashboardOrigin: String): DashboardStatusProbeResult {
        probedOrigins += dashboardOrigin
        return result
    }
}

internal fun availableStatus(
    installId: String? = "synthetic-install-1",
    profiles: List<String> = listOf("default", "records-dev"),
): DashboardStatus =
    DashboardStatus(
        installId = installId,
        version = "1.2.3",
        releaseDate = "2026-12-15",
        gatewayRunning = true,
        gatewayState = "running",
        gatewayMode = DashboardGatewayMode.MULTIPLEX,
        profiles = profiles,
        authRequired = true,
        authFlows = setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE),
    )
