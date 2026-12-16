package org.mercurio.client.feature.entry.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.mercurio.client.feature.entry.domain.DashboardProfileAvailability
import org.mercurio.client.feature.entry.domain.DashboardProfilesResult
import org.mercurio.client.feature.entry.domain.DashboardStatus
import org.mercurio.client.feature.entry.domain.DashboardStatusProbeResult
import java.io.File

class DashboardContractFixtureTest {
    private val repositoryRoot =
        File(
            requireNotNull(System.getProperty("fixture.repositoryRoot")) {
                "fixture.repositoryRoot must identify the repository root"
            },
        )
    private val contractsRoot = repositoryRoot.resolve("fixtures/mercurio/contracts")

    @Test
    fun the_status_fixtures_cover_install_id_auth_and_native_pkce_branches() {
        val present = statusBody("dashboard/status-install-id-present.json")
        val absent = statusBody("dashboard/status-install-id-absent.json")
        val ungated = statusBody("dashboard/status-auth-required-false.json")
        val pkceAbsent = statusBody("dashboard/status-native-pkce-absent.json")

        assertEquals(
            DashboardStatus(
                installId = "synthetic-install-1",
                version = "2.4.0",
                releaseDate = "2026-12-15",
                gatewayRunning = true,
                gatewayState = "running",
                gatewayMode = DashboardGatewayMode.MULTIPLEX,
                profiles = listOf("default", "alpha", "background-sync"),
                authRequired = true,
                authFlows = setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE),
            ),
            DashboardStatusJsonParser.parse(present),
        )
        val absentStatus = requireNotNull(DashboardStatusJsonParser.parse(absent))
        assertNull(absentStatus.installId)
        assertTrue(absentStatus.authRequired)
        assertEquals(
            setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE),
            absentStatus.authFlows,
        )
        val ungatedStatus = requireNotNull(DashboardStatusJsonParser.parse(ungated))
        assertFalse(ungatedStatus.authRequired)
        assertTrue(ungatedStatus.authFlows.isEmpty())
        val pkceAbsentStatus = requireNotNull(DashboardStatusJsonParser.parse(pkceAbsent))
        assertTrue(pkceAbsentStatus.authRequired)
        assertEquals(setOf(DashboardAuthFlow.COOKIE), pkceAbsentStatus.authFlows)
    }

    @Test
    fun the_status_probe_reads_the_fixtures_without_a_credential_and_refuses_an_ungated_dashboard() {
        val gatedTransport = FixtureTransport(200, statusBody("dashboard/status-install-id-present.json"))
        val available = HttpDashboardStatusProbe(gatedTransport).probe(DASHBOARD_ORIGIN)

        assertTrue(available is DashboardStatusProbeResult.Available)
        val status = (available as DashboardStatusProbeResult.Available).status
        assertEquals(DASHBOARD_ORIGIN, available.dashboardOrigin)
        assertEquals("synthetic-install-1", status.installId)
        assertEquals(DashboardGatewayMode.MULTIPLEX, status.gatewayMode)
        val request = gatedTransport.requests.single()
        assertEquals("GET", request.method)
        assertEquals("$DASHBOARD_ORIGIN/api/status", request.url)
        assertTrue(request.headers.isEmpty())

        val ungatedTransport = FixtureTransport(200, statusBody("dashboard/status-auth-required-false.json"))
        assertEquals(
            DashboardStatusProbeResult.UngatedRefused(DASHBOARD_ORIGIN),
            HttpDashboardStatusProbe(ungatedTransport).probe(DASHBOARD_ORIGIN),
        )

        val unreachable = FixtureTransport(200, failure = IllegalStateException("unreachable"))
        assertEquals(
            DashboardStatusProbeResult.Unavailable,
            HttpDashboardStatusProbe(unreachable).probe(DASHBOARD_ORIGIN),
        )
        assertEquals(
            DashboardStatusProbeResult.Unavailable,
            HttpDashboardStatusProbe(FixtureTransport(503, "{}")).probe(DASHBOARD_ORIGIN),
        )
    }

    @Test
    fun the_profiles_fixture_round_trips_every_dashboard_profile_field_and_availability() {
        val body = responseBody("dashboard/profiles-response.json")
        val expected =
            listOf(
                DashboardProfile(
                    name = "default",
                    isDefault = true,
                    model = "claude-sonnet",
                    provider = "anthropic",
                    hasEnv = true,
                    skillCount = 3,
                    gatewayRunning = true,
                    description = "Primary profile",
                    descriptionAuto = true,
                    displayName = "Default",
                    distributionName = "mercurio",
                    distributionVersion = "2.4.0",
                    distributionSource = "registry",
                    hasAlias = true,
                ),
                DashboardProfile(
                    name = "alpha",
                    model = "gpt-synthetic",
                    provider = "synthetic-provider",
                    hasEnv = true,
                    skillCount = 2,
                    gatewayRunning = true,
                    description = "Second served profile",
                    displayName = "Alpha Assistant",
                    hasAlias = true,
                ),
                DashboardProfile(
                    name = "background-sync",
                    gatewayRunning = false,
                    description = "Keeps local summaries in sync.",
                    descriptionAuto = true,
                    displayName = "Background Sync",
                ),
            )

        assertEquals(expected, DashboardProfilesJsonParser.parse(body))

        val transport = FixtureTransport(200, body)
        val loaded =
            HttpDashboardAuthClient(transport).fetchProfiles(
                DASHBOARD_ORIGIN,
                "synthetic-dashboard-session",
            )

        assertEquals(DashboardProfilesResult.Loaded(expected), loaded)
        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertEquals("$DASHBOARD_ORIGIN/api/profiles", request.url)
        assertEquals("Bearer synthetic-dashboard-session", request.headers["Authorization"])

        val profiles = requireNotNull(DashboardProfilesJsonParser.parse(body))
        val defaultProfile = profiles.single { profile -> profile.name == "default" }
        val alpha = profiles.single { profile -> profile.name == "alpha" }
        val backgroundSync = profiles.single { profile -> profile.name == "background-sync" }
        assertEquals(
            DashboardProfileAvailability.RUNNING,
            defaultProfile.availabilityFor(DashboardGatewayMode.MULTIPLEX, instanceGatewayRunning = true),
        )
        assertEquals(
            DashboardProfileAvailability.RUNNING,
            alpha.availabilityFor(DashboardGatewayMode.MULTIPLEX, instanceGatewayRunning = true),
        )
        assertEquals(
            DashboardProfileAvailability.NO_API_ENDPOINT,
            backgroundSync.availabilityFor(DashboardGatewayMode.MULTIPLEX, instanceGatewayRunning = true),
        )
        assertEquals(
            DashboardProfileAvailability.NOT_RUNNING,
            backgroundSync.availabilityFor(DashboardGatewayMode.MULTIPLEX, instanceGatewayRunning = false),
        )
    }

    @Test
    fun the_expired_session_fixture_reads_as_session_expired() {
        val body = responseBody("dashboard/profiles-unauthorized.json")
        val transport = FixtureTransport(401, body)

        assertEquals(
            DashboardProfilesResult.SessionExpired,
            HttpDashboardAuthClient(transport).fetchProfiles(
                DASHBOARD_ORIGIN,
                "synthetic-dashboard-session",
            ),
        )
        assertEquals(
            "Bearer synthetic-dashboard-session",
            transport.requests.single().headers["Authorization"],
        )
    }

    private fun statusBody(path: String): String = responseBody(path)

    private fun responseBody(path: String): String =
        Json.parseToJsonElement(contractsRoot.resolve(path).readText())
            .jsonObject.getValue("response")
            .jsonObject.getValue("body")
            .toString()

    private class FixtureTransport(
        private val statusCode: Int,
        private val body: String = "",
        private val failure: RuntimeException? = null,
    ) : GatewayTransport {
        val requests = mutableListOf<GatewayHttpRequest>()

        override fun execute(request: GatewayHttpRequest): GatewayHttpResponse {
            requests += request
            failure?.let { error -> throw error }
            return GatewayHttpResponse(statusCode = statusCode, body = body)
        }

        override fun openEventStream(request: GatewayHttpRequest): GatewayEventStream =
            error("The dashboard contract fixture test does not open an event stream.")
    }

    private companion object {
        const val DASHBOARD_ORIGIN = "https://dashboard.example"
    }
}
