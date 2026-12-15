package org.mercurio.client.feature.entry.domain

/**
 * The outcome of the public status probe on a dashboard origin.
 *
 * [Available] carries the parsed status of a gated dashboard. [UngatedRefused] is a reachable
 * dashboard whose `auth_required` is false: the probe never exposes its profiles or identity.
 * [Unavailable] is every transport failure, non-2xx answer, or malformed payload.
 */
sealed interface DashboardStatusProbeResult {
    data class Available(
        val status: DashboardStatus,
        val dashboardOrigin: String,
    ) : DashboardStatusProbeResult

    data class UngatedRefused(
        val dashboardOrigin: String,
    ) : DashboardStatusProbeResult

    data object Unavailable : DashboardStatusProbeResult
}
