package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.DashboardSessionStore
import org.mercurio.client.feature.entry.domain.DashboardStatusProbePort
import org.mercurio.client.feature.entry.domain.DashboardStatusProbeResult
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository

/**
 * Runs the public status probe on a normalized dashboard origin and reconciles the discovered
 * instance identity into every saved connection that names that origin.
 *
 * A present `install_id` replaces the origin fallback of a matching saved connection and keeps
 * every other field, its id, and the active choice. The dashboard session stored under the old
 * origin key moves to the reconciled instance key when a session store is provided. A refused or
 * unavailable probe, and an available probe without an `install_id`, leave every saved connection
 * untouched.
 */
class ProbeDashboardStatus(
    private val repository: SavedGatewayConnectionRepository,
    private val probePort: DashboardStatusProbePort,
    private val dashboardSessionStore: DashboardSessionStore? = null,
) {
    fun execute(endpoint: String): DashboardStatusProbeResult {
        val normalizedOrigin = normalizeGatewayEndpoint(endpoint)
        val result = probePort.probe(normalizedOrigin)
        when (result) {
            is DashboardStatusProbeResult.Available -> reconcileIdentity(normalizedOrigin, result.status.installId)
            is DashboardStatusProbeResult.UngatedRefused -> Unit
            DashboardStatusProbeResult.Unavailable -> Unit
        }
        return result
    }

    private fun reconcileIdentity(
        normalizedOrigin: String,
        installId: String?,
    ) {
        if (installId == null) return
        repository.connections().forEach { connection ->
            if (connection.matchesDashboardOrigin(normalizedOrigin)) {
                val updated = connection.withDiscoveredIdentity(installId, normalizedOrigin)
                if (updated != connection) {
                    repository.save(updated)
                    dashboardSessionStore?.migrate(connection.instance.key, updated.instance.key)
                }
            }
        }
    }
}

private fun SavedGatewayConnection.matchesDashboardOrigin(origin: String): Boolean =
    dashboardOrigin == origin || (dashboardOrigin == null && apiOrigin == origin)

private fun SavedGatewayConnection.withDiscoveredIdentity(
    installId: String,
    origin: String,
): SavedGatewayConnection =
    copy(
        instance = InstanceIdentity(installId = installId, origin = origin),
        dashboardOrigin = dashboardOrigin ?: origin,
    )
