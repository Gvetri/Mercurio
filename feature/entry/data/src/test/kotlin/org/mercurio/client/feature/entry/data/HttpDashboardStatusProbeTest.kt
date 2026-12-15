package org.mercurio.client.feature.entry.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.DashboardStatusProbeResult
import java.io.IOException
import java.net.SocketTimeoutException

class HttpDashboardStatusProbeTest {
    @Test
    fun a_gated_dashboard_answer_returns_the_available_status_without_an_authorization_header() {
        val transport = StubTransport(GatewayHttpResponse(statusCode = 200, body = statusJson()))

        val result = HttpDashboardStatusProbe(transport).probe("https://gateway.example")

        assertTrue(result is DashboardStatusProbeResult.Available)
        val available = result as DashboardStatusProbeResult.Available
        assertEquals("https://gateway.example", available.dashboardOrigin)
        val status = available.status
        assertEquals("synthetic-install-1", status.installId)
        assertEquals("1.2.3", status.version)
        assertEquals("2026-12-15", status.releaseDate)
        assertTrue(status.gatewayRunning)
        assertEquals("running", status.gatewayState)
        assertEquals(DashboardGatewayMode.MULTIPLEX, status.gatewayMode)
        assertEquals(listOf("default", "records-dev"), status.profiles)
        assertTrue(status.authRequired)
        assertEquals(setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE), status.authFlows)
        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertEquals("https://gateway.example/api/status", request.url)
        assertNull(request.body)
        assertTrue(request.headers.isEmpty())
        assertTrue(request.headers.keys.none { name -> name.equals("Authorization", ignoreCase = true) })
    }

    @Test
    fun a_trailing_slash_on_the_dashboard_origin_is_not_duplicated() {
        val transport = StubTransport(GatewayHttpResponse(statusCode = 200, body = statusJson()))

        HttpDashboardStatusProbe(transport).probe("https://gateway.example/")

        assertEquals("https://gateway.example/api/status", transport.requests.single().url)
    }

    @Test
    fun an_absent_install_id_and_release_date_read_as_null() {
        val transport =
            StubTransport(
                GatewayHttpResponse(
                    statusCode = 200,
                    body = statusJson("install_id" to null, "release_date" to null),
                ),
            )

        val status = availableStatus(HttpDashboardStatusProbe(transport).probe("https://gateway.example"))

        assertNull(status.installId)
        assertNull(status.releaseDate)
    }

    @Test
    fun a_blank_install_id_and_release_date_read_as_null() {
        val transport =
            StubTransport(
                GatewayHttpResponse(
                    statusCode = 200,
                    body = statusJson("install_id" to "\"   \"", "release_date" to "\"\""),
                ),
            )

        val status = availableStatus(HttpDashboardStatusProbe(transport).probe("https://gateway.example"))

        assertNull(status.installId)
        assertNull(status.releaseDate)
    }

    @Test
    fun an_unknown_gateway_mode_and_unknown_auth_flow_are_mapped_safely() {
        val transport =
            StubTransport(
                GatewayHttpResponse(
                    statusCode = 200,
                    body = statusJson("gateway_mode" to "\"cluster\"", "auth_flows" to "[\"cookie\",\"saml\"]"),
                ),
            )

        val status = availableStatus(HttpDashboardStatusProbe(transport).probe("https://gateway.example"))

        assertEquals(DashboardGatewayMode.UNKNOWN, status.gatewayMode)
        assertEquals(setOf(DashboardAuthFlow.COOKIE), status.authFlows)
    }

    @Test
    fun an_ungated_dashboard_is_refused() {
        val transport =
            StubTransport(
                GatewayHttpResponse(
                    statusCode = 200,
                    body = statusJson("auth_required" to "false", "auth_flows" to "[]", "profiles" to "[\"default\"]"),
                ),
            )

        val result = HttpDashboardStatusProbe(transport).probe("https://gateway.example")

        assertEquals(DashboardStatusProbeResult.UngatedRefused("https://gateway.example"), result)
    }

    @Test
    fun an_empty_profiles_list_on_a_gated_dashboard_is_available() {
        val transport = StubTransport(GatewayHttpResponse(statusCode = 200, body = statusJson("profiles" to "[]")))

        val status = availableStatus(HttpDashboardStatusProbe(transport).probe("https://gateway.example"))

        assertTrue(status.profiles.isEmpty())
    }

    @Test
    fun a_non_2xx_answer_is_unavailable() {
        listOf(404 to "{\"error\":\"not-found\"}", 500 to "{}", 401 to "{}").forEach { (code, body) ->
            val transport = StubTransport(GatewayHttpResponse(statusCode = code, body = body))

            val result = HttpDashboardStatusProbe(transport).probe("https://gateway.example")

            assertEquals("code=$code", DashboardStatusProbeResult.Unavailable, result)
        }
    }

    @Test
    fun a_transport_failure_and_a_timeout_are_unavailable() {
        listOf(IOException("connection refused"), SocketTimeoutException("read timed out")).forEach { failure ->
            val transport = StubTransport(failure = failure)

            val result = HttpDashboardStatusProbe(transport).probe("https://gateway.example")

            assertEquals(failure.message, DashboardStatusProbeResult.Unavailable, result)
        }
    }

    @Test
    fun malformed_json_and_missing_required_fields_are_unavailable() {
        val invalidBodies =
            listOf(
                "not-json",
                "[]",
                statusJson("version" to null),
                statusJson("version" to "\"  \""),
                statusJson("gateway_running" to "\"true\""),
                statusJson("gateway_state" to null),
                statusJson("gateway_state" to "\"\""),
                statusJson("gateway_mode" to null),
                statusJson("gateway_mode" to "1"),
                statusJson("profiles" to null),
                statusJson("profiles" to "\"default\""),
                statusJson("profiles" to "[\"default\",\" \"]"),
                statusJson("auth_required" to null),
                statusJson("auth_flows" to null),
                statusJson("auth_flows" to "\"cookie\""),
                statusJson("auth_flows" to "[1]"),
                statusJson("version" to "1"),
                statusJson("install_id" to "1"),
                statusJson("release_date" to "1"),
            )
        invalidBodies.forEach { body ->
            val transport = StubTransport(GatewayHttpResponse(statusCode = 200, body = body))

            val result = HttpDashboardStatusProbe(transport).probe("https://gateway.example")

            assertEquals(body, DashboardStatusProbeResult.Unavailable, result)
        }
    }

    @Test
    fun an_empty_origin_is_unavailable_without_a_request() {
        val transport = StubTransport(GatewayHttpResponse(statusCode = 200, body = statusJson()))

        val result = HttpDashboardStatusProbe(transport).probe("   ")

        assertEquals(DashboardStatusProbeResult.Unavailable, result)
        assertTrue(transport.requests.isEmpty())
    }

    private fun availableStatus(result: DashboardStatusProbeResult) =
        (result as DashboardStatusProbeResult.Available).status

    private fun statusJson(vararg overrides: Pair<String, String?>): String {
        val fields = BASE_STATUS_FIELDS.toMap().toMutableMap()
        overrides.forEach { (key, value) ->
            if (value == null) fields.remove(key) else fields[key] = value
        }
        return fields.entries.joinToString(",", "{", "}") { (key, value) -> "\"$key\":$value" }
    }

    private class StubTransport(
        private val response: GatewayHttpResponse = GatewayHttpResponse(200, "{}"),
        private val failure: IOException? = null,
    ) : GatewayTransport {
        val requests = mutableListOf<GatewayHttpRequest>()

        override fun execute(request: GatewayHttpRequest): GatewayHttpResponse {
            requests += request
            failure?.let { error -> throw error }
            return response
        }

        override fun openEventStream(request: GatewayHttpRequest): GatewayEventStream =
            error("The status probe does not open an event stream.")
    }

    private companion object {
        val BASE_STATUS_FIELDS: List<Pair<String, String?>> =
            listOf(
                "install_id" to "\"synthetic-install-1\"",
                "version" to "\"1.2.3\"",
                "release_date" to "\"2026-12-15\"",
                "gateway_running" to "true",
                "gateway_state" to "\"running\"",
                "gateway_mode" to "\"multiplex\"",
                "profiles" to "[\"default\",\"records-dev\"]",
                "auth_required" to "true",
                "auth_flows" to "[\"cookie\",\"native_pkce\"]",
            )
    }
}
