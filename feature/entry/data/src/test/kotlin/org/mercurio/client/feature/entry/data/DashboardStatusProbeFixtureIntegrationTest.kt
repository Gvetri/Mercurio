package org.mercurio.client.feature.entry.data

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.DashboardStatusProbeResult
import org.mercurio.client.fixture.journey.JourneyDashboardConfig
import org.mercurio.client.fixture.journey.JourneyDashboardGatewayMode
import org.mercurio.client.fixture.journey.JourneyDashboardProcess
import org.mercurio.client.fixture.journey.JourneyDashboardProfile

class DashboardStatusProbeFixtureIntegrationTest {
    @Test
    fun a_gated_dashboard_with_install_id_answers_available_without_an_authorization_header() =
        withDashboard(dashboardConfig()) { process ->
            val origin = process.endpoint.toString()
            val transport = RecordingTransport(OkHttpGatewayTransport(OkHttpClient()))

            val result = HttpDashboardStatusProbe(transport).probe(origin)

            assertTrue(result is DashboardStatusProbeResult.Available)
            val available = result as DashboardStatusProbeResult.Available
            assertEquals(origin, available.dashboardOrigin)
            val status = available.status
            assertEquals("synthetic-install-1", status.installId)
            assertEquals("2.4.0", status.version)
            assertEquals("2026-12-15", status.releaseDate)
            assertTrue(status.gatewayRunning)
            assertEquals("running", status.gatewayState)
            assertEquals(DashboardGatewayMode.MULTIPLEX, status.gatewayMode)
            assertEquals(listOf("default", "records-dev"), status.profiles)
            assertTrue(status.authRequired)
            assertEquals(setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE), status.authFlows)
            val request = transport.requests.single()
            assertEquals("GET", request.method)
            assertEquals("$origin/api/status", request.url)
            assertTrue(request.headers.isEmpty())
            assertFalse(request.headers.keys.any { name -> name.equals("Authorization", ignoreCase = true) })
        }

    @Test
    fun a_gated_dashboard_without_install_id_answers_available_with_a_null_identity() =
        withDashboard(dashboardConfig(installId = null)) { process ->
            val result =
                HttpDashboardStatusProbe(
                    OkHttpGatewayTransport(OkHttpClient()),
                ).probe(process.endpoint.toString())

            val status = (result as DashboardStatusProbeResult.Available).status

            assertNull(status.installId)
            assertEquals(listOf("default", "records-dev"), status.profiles)
        }

    @Test
    fun an_ungated_dashboard_is_refused() =
        withDashboard(dashboardConfig(authRequired = false)) { process ->
            val origin = process.endpoint.toString()

            val result = HttpDashboardStatusProbe(OkHttpGatewayTransport(OkHttpClient())).probe(origin)

            assertEquals(DashboardStatusProbeResult.UngatedRefused(origin), result)
        }

    @Test
    fun an_unknown_route_on_the_dashboard_origin_is_unavailable() =
        withDashboard(dashboardConfig()) { process ->
            val origin = "${process.endpoint}/prefix"

            val result = HttpDashboardStatusProbe(OkHttpGatewayTransport(OkHttpClient())).probe(origin)

            assertEquals(DashboardStatusProbeResult.Unavailable, result)
        }

    @Test
    fun a_stopped_dashboard_origin_is_unavailable() {
        val process = JourneyDashboardProcess.start(dashboardConfig())
        val origin = process.endpoint.toString()
        process.stop()

        val result = HttpDashboardStatusProbe(OkHttpGatewayTransport(OkHttpClient())).probe(origin)

        assertEquals(DashboardStatusProbeResult.Unavailable, result)
    }

    private fun <T> withDashboard(
        config: JourneyDashboardConfig,
        block: (JourneyDashboardProcess) -> T,
    ): T {
        val process = JourneyDashboardProcess.start(config)
        try {
            return block(process)
        } finally {
            process.stop()
        }
    }

    private fun dashboardConfig(
        installId: String? = "synthetic-install-1",
        authRequired: Boolean = true,
    ): JourneyDashboardConfig =
        JourneyDashboardConfig(
            installId = installId,
            version = "2.4.0",
            releaseDate = "2026-12-15",
            gatewayRunning = true,
            gatewayState = "running",
            gatewayMode = JourneyDashboardGatewayMode.MULTIPLEX,
            profiles =
                listOf(
                    JourneyDashboardProfile(name = "default", isDefault = true, gatewayRunning = true),
                    JourneyDashboardProfile(name = "records-dev", gatewayRunning = true),
                ),
            authRequired = authRequired,
        )

    private class RecordingTransport(
        private val delegate: GatewayTransport,
    ) : GatewayTransport {
        val requests = mutableListOf<GatewayHttpRequest>()

        override fun execute(request: GatewayHttpRequest): GatewayHttpResponse {
            requests += request
            return delegate.execute(request)
        }

        override fun openEventStream(request: GatewayHttpRequest): GatewayEventStream =
            error("The status probe does not open an event stream.")
    }
}
