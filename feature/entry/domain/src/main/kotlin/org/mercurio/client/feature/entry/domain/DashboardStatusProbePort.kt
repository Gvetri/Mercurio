package org.mercurio.client.feature.entry.domain

/**
 * Reads the public dashboard status probe on a dashboard origin without any credential.
 */
interface DashboardStatusProbePort {
    fun probe(dashboardOrigin: String): DashboardStatusProbeResult
}
