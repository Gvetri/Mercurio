package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardStatusTest {
    @Test
    fun gateway_modes_map_from_their_wire_values_and_unknown_values_stay_safe() {
        assertEquals(DashboardGatewayMode.MULTIPLEX, DashboardGatewayMode.fromWire("multiplex"))
        assertEquals(DashboardGatewayMode.SINGLE, DashboardGatewayMode.fromWire("single"))
        assertEquals(DashboardGatewayMode.MULTIPLE, DashboardGatewayMode.fromWire("multiple"))
        assertEquals(DashboardGatewayMode.NONE, DashboardGatewayMode.fromWire("none"))
        assertEquals(DashboardGatewayMode.UNKNOWN, DashboardGatewayMode.fromWire("cluster"))
        assertEquals(DashboardGatewayMode.UNKNOWN, DashboardGatewayMode.fromWire(""))
    }

    @Test
    fun auth_flows_map_from_their_wire_values_and_unknown_flows_are_dropped() {
        assertEquals(DashboardAuthFlow.COOKIE, DashboardAuthFlow.fromWireOrNull("cookie"))
        assertEquals(DashboardAuthFlow.NATIVE_PKCE, DashboardAuthFlow.fromWireOrNull("native_pkce"))
        assertNull(DashboardAuthFlow.fromWireOrNull("saml"))
        assertNull(DashboardAuthFlow.fromWireOrNull(""))
    }

    @Test
    fun a_status_carries_every_contract_field() {
        val status = status()

        assertEquals("synthetic-install-1", status.installId)
        assertEquals("1.2.3", status.version)
        assertEquals("2026-12-15", status.releaseDate)
        assertTrue(status.gatewayRunning)
        assertEquals("running", status.gatewayState)
        assertEquals(DashboardGatewayMode.MULTIPLEX, status.gatewayMode)
        assertEquals(listOf("default", "records-dev"), status.profiles)
        assertTrue(status.authRequired)
        assertEquals(setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE), status.authFlows)
    }

    @Test
    fun an_absent_install_id_and_release_date_stay_null() {
        val status = status().copy(installId = null, releaseDate = null)

        assertNull(status.installId)
        assertNull(status.releaseDate)
    }

    @Test
    fun a_status_rejects_a_blank_install_id() {
        val failure = runCatching { status().copy(installId = "  ") }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun a_status_rejects_a_blank_version_or_gateway_state() {
        assertTrue(runCatching { status().copy(version = " ") }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { status().copy(gatewayState = "") }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun a_status_rejects_a_blank_release_date_and_a_blank_profile_name() {
        assertTrue(runCatching { status().copy(releaseDate = " ") }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(
            runCatching {
                status().copy(profiles = listOf("default", " "))
            }.exceptionOrNull() is IllegalArgumentException,
        )
    }

    @Test
    fun a_probe_result_carries_the_probed_dashboard_origin() {
        val status = status()
        val available = DashboardStatusProbeResult.Available(status, "https://gateway.example")
        val refused = DashboardStatusProbeResult.UngatedRefused("https://gateway.example")

        assertEquals(status, available.status)
        assertEquals("https://gateway.example", available.dashboardOrigin)
        assertEquals("https://gateway.example", refused.dashboardOrigin)
        assertEquals(DashboardStatusProbeResult.Unavailable, DashboardStatusProbeResult.Unavailable)
    }

    private fun status(): DashboardStatus =
        DashboardStatus(
            installId = "synthetic-install-1",
            version = "1.2.3",
            releaseDate = "2026-12-15",
            gatewayRunning = true,
            gatewayState = "running",
            gatewayMode = DashboardGatewayMode.MULTIPLEX,
            profiles = listOf("default", "records-dev"),
            authRequired = true,
            authFlows = setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE),
        )
}
