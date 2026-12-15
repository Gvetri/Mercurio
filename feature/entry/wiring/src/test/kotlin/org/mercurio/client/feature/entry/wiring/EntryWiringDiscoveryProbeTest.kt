package org.mercurio.client.feature.entry.wiring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.data.GatewayEventStream
import org.mercurio.client.feature.entry.data.GatewayHttpRequest
import org.mercurio.client.feature.entry.data.GatewayHttpResponse
import org.mercurio.client.feature.entry.data.GatewayTransport
import org.mercurio.client.feature.entry.domain.DashboardStatusProbeResult

class EntryWiringDiscoveryProbeTest {
    @Test
    fun the_wired_probe_reads_the_status_route_without_a_credential() {
        val transport = RecordingTransport()
        val probe = buildDashboardStatusProbe(transport)

        val result = probe.probe("https://gateway.example")

        assertEquals(DashboardStatusProbeResult.Unavailable, result)
        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertEquals("https://gateway.example/api/status", request.url)
        assertTrue(request.headers.isEmpty())
        assertTrue(request.headers.keys.none { name -> name.equals("Authorization", ignoreCase = true) })
    }

    private class RecordingTransport : GatewayTransport {
        val requests = mutableListOf<GatewayHttpRequest>()

        override fun execute(request: GatewayHttpRequest): GatewayHttpResponse {
            requests += request
            return GatewayHttpResponse(statusCode = 404, body = "{}")
        }

        override fun openEventStream(request: GatewayHttpRequest): GatewayEventStream =
            error("The status probe does not open an event stream.")
    }
}
