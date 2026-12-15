package org.mercurio.client.feature.entry.data

import org.mercurio.client.feature.entry.domain.DashboardStatusProbePort
import org.mercurio.client.feature.entry.domain.DashboardStatusProbeResult

/**
 * Reads the public dashboard status probe on a dashboard origin with no credential: the request
 * carries no `Authorization` header, so no profile key can ever reach the dashboard origin.
 *
 * Every transport failure, non-2xx answer, or malformed payload reads as
 * [DashboardStatusProbeResult.Unavailable]; a reachable dashboard whose `auth_required` is false
 * reads as [DashboardStatusProbeResult.UngatedRefused] and never exposes its profiles.
 */
class HttpDashboardStatusProbe(
    private val transport: GatewayTransport,
) : DashboardStatusProbePort {
    override fun probe(dashboardOrigin: String): DashboardStatusProbeResult {
        val origin = dashboardOrigin.trim().trimEnd('/')
        val response = origin.takeIf(String::isNotEmpty)?.let(::statusResponse)
        return response?.let { value -> classify(origin, value) } ?: DashboardStatusProbeResult.Unavailable
    }

    private fun statusResponse(origin: String): GatewayHttpResponse? =
        runCatching {
            transport.execute(
                GatewayHttpRequest(
                    method = HTTP_GET,
                    url = "$origin$STATUS_PATH",
                    headers = emptyMap(),
                ),
            )
        }.getOrNull()

    private fun classify(
        origin: String,
        response: GatewayHttpResponse,
    ): DashboardStatusProbeResult {
        val status =
            if (response.statusCode in HTTP_SUCCESS_MIN..HTTP_SUCCESS_MAX) {
                DashboardStatusJsonParser.parse(response.body)
            } else {
                null
            }
        return when {
            status == null -> DashboardStatusProbeResult.Unavailable
            status.authRequired -> DashboardStatusProbeResult.Available(status, origin)
            else -> DashboardStatusProbeResult.UngatedRefused(origin)
        }
    }

    private companion object {
        const val HTTP_GET = "GET"
        const val STATUS_PATH = "/api/status"
        const val HTTP_SUCCESS_MIN = 200
        const val HTTP_SUCCESS_MAX = 299
    }
}
