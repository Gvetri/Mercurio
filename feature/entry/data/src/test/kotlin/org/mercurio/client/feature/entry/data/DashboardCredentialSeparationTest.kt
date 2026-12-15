package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.application.LoadDashboardProfiles
import org.mercurio.client.feature.entry.application.SignInToDashboard
import org.mercurio.client.feature.entry.application.SignInToDashboardRequest
import org.mercurio.client.feature.entry.application.SignOutOfDashboard
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.SessionListRequest

class DashboardCredentialSeparationTest {
    @Test
    fun no_dashboard_call_carries_the_gateway_api_key_and_no_gateway_call_carries_the_dashboard_session_tokens() =
        withDashboardFixture { process ->
            val origin = process.endpoint.toString()
            val transport = SeparationTransport(origin, OkHttpGatewayTransport(OkHttpClient()))
            val dashboardClient = HttpDashboardAuthClient(transport)
            val sessionStore = InMemoryDashboardSessionStore()
            val signIn =
                SignInToDashboard(
                    authorizationPort = LoopbackDashboardAuthorizationPort(syntheticBrowser(mutableListOf())),
                    authClient = dashboardClient,
                    sessionStore = sessionStore,
                )
            val request =
                SignInToDashboardRequest(
                    instance = InstanceIdentity(installId = DASHBOARD_FIXTURE_INSTALL_ID, origin = origin),
                    dashboardOrigin = origin,
                    authFlows = setOf(DashboardAuthFlow.NATIVE_PKCE),
                )

            runTest { signIn.execute(request) }
            val session = requireNotNull(sessionStore.load(DASHBOARD_FIXTURE_INSTALL_ID))
            HttpDashboardStatusProbe(transport).probe(origin)
            LoadDashboardProfiles(dashboardClient, sessionStore).execute(DASHBOARD_FIXTURE_INSTALL_ID)
            dashboardClient.refresh(origin, session.refreshToken)
            SignOutOfDashboard(dashboardClient, sessionStore).execute(DASHBOARD_FIXTURE_INSTALL_ID)
            val gatewayClient = DefaultGatewayClient(GATEWAY_ORIGIN, GATEWAY_API_KEY, transport)
            gatewayClient.discoverCapabilities()
            runTest {
                gatewayClient.listSessions(SessionListRequest())
                gatewayClient.createRun(SessionId(SYNTHETIC_SESSION_ID), "synthetic input")
            }

            val dashboardRequests = transport.requests.filter { request -> request.url.startsWith(origin) }
            assertEquals(DASHBOARD_PATHS, dashboardRequests.map { request -> pathOf(request.url) }.toSet())
            dashboardRequests.forEach { request ->
                assertFalse(GATEWAY_API_KEY in request.wireText())
            }
            val gatewayRequests = transport.requests.filter { request -> request.url.startsWith(GATEWAY_ORIGIN) }
            assertEquals(GATEWAY_PATHS, gatewayRequests.map { request -> pathOf(request.url) }.toSet())
            gatewayRequests.forEach { request ->
                assertEquals("Bearer $GATEWAY_API_KEY", request.headers["Authorization"])
                assertFalse(session.accessToken in request.wireText())
                assertFalse(session.refreshToken in request.wireText())
            }
            assertTrue(
                dashboardRequests.any { request ->
                    request.headers["Authorization"] ==
                        "Bearer ${session.accessToken}"
                },
            )
        }

    private fun pathOf(url: String): String = "/" + url.substringBefore('?').substringAfter("://").substringAfter('/')

    private fun GatewayHttpRequest.wireText(): String =
        headers.entries.joinToString(separator = " ", postfix = " ") { entry -> "${entry.key}: ${entry.value}" } +
            body.orEmpty()

    private class SeparationTransport(
        private val dashboardOrigin: String,
        private val dashboardTransport: GatewayTransport,
    ) : GatewayTransport {
        val requests = mutableListOf<GatewayHttpRequest>()

        override fun execute(request: GatewayHttpRequest): GatewayHttpResponse {
            requests += request
            val path = "/" + request.url.substringBefore('?').substringAfter("://").substringAfter('/')
            return when {
                request.url.startsWith(dashboardOrigin) -> dashboardTransport.execute(request)
                path == "/v1/capabilities" -> GatewayHttpResponse(statusCode = 200, body = CAPABILITIES_BODY)
                path == "/api/sessions" -> GatewayHttpResponse(statusCode = 200, body = SESSIONS_BODY)
                path == "/v1/runs" -> GatewayHttpResponse(statusCode = 202, body = RUN_BODY)
                else -> GatewayHttpResponse(statusCode = 404, body = "{}")
            }
        }

        override fun openEventStream(request: GatewayHttpRequest): GatewayEventStream =
            error("The separation test does not open event streams.")
    }

    private companion object {
        const val GATEWAY_ORIGIN = "https://gateway.example"
        const val GATEWAY_API_KEY = "gateway-profile-key-1"
        const val SYNTHETIC_SESSION_ID = "7c4d3b20-7c7a-4e2a-a593-3a11c2e93f70"
        val DASHBOARD_PATHS =
            setOf("/api/status", "/auth/native/token", "/auth/native/refresh", "/auth/logout", "/api/profiles")
        val GATEWAY_PATHS = setOf("/v1/capabilities", "/api/sessions", "/v1/runs")

        const val CAPABILITIES_BODY =
            """{"object":"hermes.api_server.capabilities","platform":"hermes-agent","model":"hermes-agent","auth":{"type":"bearer","required":true},"runtime":{"mode":"server_agent","tool_execution":"server","split_runtime":false},"features":{"run_submission":true,"run_status":true,"run_events_sse":true,"tool_progress_events":true,"approval_events":true,"session_resources":true,"session_continuity_header":"X-Hermes-Session-Id","session_key_header":"X-Hermes-Session-Key"},"endpoints":{"health":{"method":"GET","path":"/health"},"sessions":{"method":"GET","path":"/api/sessions"},"session_create":{"method":"POST","path":"/api/sessions"},"session":{"method":"GET","path":"/api/sessions/{session_id}"},"session_update":{"method":"PATCH","path":"/api/sessions/{session_id}"},"session_delete":{"method":"DELETE","path":"/api/sessions/{session_id}"},"session_messages":{"method":"GET","path":"/api/sessions/{session_id}/messages"},"runs":{"method":"POST","path":"/v1/runs"},"run_status":{"method":"GET","path":"/v1/runs/{run_id}"},"run_events":{"method":"GET","path":"/v1/runs/{run_id}/events"}}}"""

        const val SESSIONS_BODY =
            """{"object":"list","data":[{"id":"7c4d3b20-7c7a-4e2a-a593-3a11c2e93f70","source":"api_server","title":null,"preview":null,"pinned":false,"last_active":1757325600.0,"message_count":0}],"limit":20,"offset":0,"has_more":false}"""

        const val RUN_BODY =
            """{"run_id":"9f54cb79-8b45-4c4d-a4e2-6e7b42d9b1c8","status":"started","replayed":false}"""
    }
}
