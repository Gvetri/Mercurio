package org.mercurio.client.fixture.contract

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.mercurio.client.feature.entry.domain.DashboardProfileAvailability
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.GatewayProfileResolver
import org.mercurio.client.fixture.PinnedFixtureDescriptor
import java.io.File

class ProfileAndDashboardContractFixtureTest {
    private val repositoryRoot =
        File(
            requireNotNull(System.getProperty("fixture.repositoryRoot")) {
                "fixture.repositoryRoot must identify the repository root"
            },
        )
    private val descriptor: PinnedFixtureDescriptor
        get() = PinnedFixtureDescriptor.load(repositoryRoot.resolve("fixtures/mercurio/pinned-fixture.properties"))
    private val contractsRoot: File
        get() = repositoryRoot.resolve("fixtures/mercurio/contracts")

    @Test
    fun dashboard_status_fixtures_cover_install_id_and_auth_gate_branches() {
        val request = parseJson("dashboard/status-request.json")
        val present = parseJson("dashboard/status-install-id-present.json")
        val absent = parseJson("dashboard/status-install-id-absent.json")
        val ungated = parseJson("dashboard/status-auth-required-false.json")
        val pkceAbsent = parseJson("dashboard/status-native-pkce-absent.json")

        assertStatusRequest(request)
        listOf(present, absent, ungated, pkceAbsent).forEach { fixture ->
            assertStatusRequest(fixture)
            assertEquals(200, fixture.requiredInt("response.status"))
            assertEquals("2.4.0", fixture.requiredString("response.body.version"))
            assertEquals("2026-12-15", fixture.requiredString("response.body.release_date"))
            assertTrue(fixture.requiredBoolean("response.body.gateway_running"))
            assertEquals("running", fixture.requiredString("response.body.gateway_state"))
            assertEquals("multiplex", fixture.requiredString("response.body.gateway_mode"))
            assertEquals(
                listOf("default", "alpha", "background-sync"),
                fixture.requiredStringArray("response.body.profiles"),
            )
        }

        assertEquals("synthetic-install-1", present.requiredString("response.body.install_id"))
        assertTrue(present.requiredBoolean("response.body.auth_required"))
        assertEquals(listOf("cookie", "native_pkce"), present.requiredStringArray("response.body.auth_flows"))

        val absentBody = absent.requiredObject("response.body")
        assertFalse(absentBody.containsKey("install_id"))
        assertTrue(absent.requiredBoolean("response.body.auth_required"))
        assertEquals(listOf("cookie", "native_pkce"), absent.requiredStringArray("response.body.auth_flows"))

        assertFalse(ungated.requiredBoolean("response.body.auth_required"))
        assertTrue(ungated.requiredStringArray("response.body.auth_flows").isEmpty())

        assertTrue(pkceAbsent.requiredBoolean("response.body.auth_required"))
        assertEquals(listOf("cookie"), pkceAbsent.requiredStringArray("response.body.auth_flows"))
        assertFalse(pkceAbsent.requiredStringArray("response.body.auth_flows").contains("native_pkce"))
    }

    @Test
    fun dashboard_profile_fixtures_carry_all_fourteen_fields_and_a_no_endpoint_profile() {
        val request = parseJson("dashboard/profiles-request.json")
        val response = parseJson("dashboard/profiles-response.json")
        val unauthorized = parseJson("dashboard/profiles-unauthorized.json")

        assertRequest(request, "GET", "/api/profiles")
        assertRequest(response, "GET", "/api/profiles")
        assertEquals(200, response.requiredInt("response.status"))
        val entries = response.requiredArray("response.body.profiles")
        assertEquals(3, entries.size)
        entries.forEach { entry ->
            assertTrue(
                "Unexpected profile fields in ${entry.jsonObject.keys}",
                DASHBOARD_PROFILE_FIELDS == entry.jsonObject.keys,
            )
        }

        val defaultProfile = entries[0].jsonObject
        assertEquals("default", defaultProfile.string("name"))
        assertTrue(defaultProfile.boolean("is_default"))
        assertEquals("claude-sonnet", defaultProfile.string("model"))
        assertEquals("anthropic", defaultProfile.string("provider"))
        assertTrue(defaultProfile.boolean("has_env"))
        assertEquals(3, defaultProfile.int("skill_count"))
        assertTrue(defaultProfile.boolean("gateway_running"))
        assertEquals("Primary profile", defaultProfile.string("description"))
        assertTrue(defaultProfile.boolean("description_auto"))
        assertEquals("Default", defaultProfile.string("display_name"))
        assertEquals("mercurio", defaultProfile.string("distribution_name"))
        assertEquals("2.4.0", defaultProfile.string("distribution_version"))
        assertEquals("registry", defaultProfile.string("distribution_source"))
        assertTrue(defaultProfile.boolean("has_alias"))

        val alpha = entries[1].jsonObject
        assertEquals("alpha", alpha.string("name"))
        assertFalse(alpha.boolean("is_default"))
        assertEquals("gpt-synthetic", alpha.string("model"))
        assertEquals("synthetic-provider", alpha.string("provider"))
        assertTrue(alpha.boolean("gateway_running"))
        assertEquals("Second served profile", alpha.string("description"))
        assertEquals("Alpha Assistant", alpha.string("display_name"))
        assertTrue(alpha.getValue("distribution_name") is JsonNull)
        assertTrue(alpha.getValue("distribution_version") is JsonNull)
        assertTrue(alpha.getValue("distribution_source") is JsonNull)

        val backgroundSync = entries[2].jsonObject
        assertEquals("background-sync", backgroundSync.string("name"))
        assertFalse(backgroundSync.boolean("is_default"))
        assertTrue(backgroundSync.getValue("model") is JsonNull)
        assertTrue(backgroundSync.getValue("provider") is JsonNull)
        assertFalse(backgroundSync.boolean("gateway_running"))
        assertEquals("Background Sync", backgroundSync.string("display_name"))
        assertFalse(backgroundSync.boolean("has_alias"))

        assertEquals(
            DashboardProfileAvailability.RUNNING,
            availability(defaultProfile, DashboardGatewayMode.MULTIPLEX, instanceGatewayRunning = true),
        )
        assertEquals(
            DashboardProfileAvailability.RUNNING,
            availability(alpha, DashboardGatewayMode.MULTIPLEX, instanceGatewayRunning = true),
        )
        assertEquals(
            DashboardProfileAvailability.NO_API_ENDPOINT,
            availability(backgroundSync, DashboardGatewayMode.MULTIPLEX, instanceGatewayRunning = true),
        )

        assertRequest(unauthorized, "GET", "/api/profiles")
        assertEquals(401, unauthorized.requiredInt("response.status"))
        assertEquals("session_expired", unauthorized.requiredString("response.body.error"))
    }

    @Test
    fun profile_route_fixtures_pin_the_prefix_rule_and_the_two_error_outcomes() {
        val defaultRequest = parseJson("profiles/default-capabilities-request.json")
        val namedRequest = parseJson("profiles/named-capabilities-request.json")
        val rejected = parseJson("profiles/named-authentication-failed.json")
        val unknown = parseJson("profiles/unknown-profile-not-served.json")
        val noEndpoint = parseJson("profiles/no-endpoint-profile-not-served.json")

        assertRequest(defaultRequest, "GET", "/v1/capabilities")
        assertRequest(namedRequest, "GET", "/p/alpha/v1/capabilities")
        assertEquals(
            "/v1/capabilities",
            GatewayProfileResolver.resolveProfileApiBaseUrl("https://gateway.example", "default")
                .removePrefix("https://gateway.example") + "/v1/capabilities",
        )
        assertEquals(
            "/p/alpha/v1/capabilities",
            GatewayProfileResolver.resolveProfileApiBaseUrl("https://gateway.example", "alpha")
                .removePrefix("https://gateway.example") + "/v1/capabilities",
        )

        assertRequest(rejected, "GET", "/p/alpha/v1/capabilities")
        assertEquals(401, rejected.requiredInt("response.status"))
        assertFalse(rejected.requiredBoolean("response.body.authenticated"))
        assertEquals("authentication_failed", rejected.requiredString("response.body.error.code"))

        assertRequest(unknown, "GET", "/p/unknown-profile/v1/capabilities")
        assertEquals(404, unknown.requiredInt("response.status"))
        assertEquals("profile_not_served", unknown.requiredString("response.body.error.code"))

        assertRequest(noEndpoint, "GET", "/p/background-sync/v1/capabilities")
        assertEquals(404, noEndpoint.requiredInt("response.status"))
        assertEquals("profile_not_served", noEndpoint.requiredString("response.body.error.code"))

        assertEquals(
            GatewayErrorCategory.AUTHENTICATION_FAILED.name.lowercase(),
            rejected.requiredString("response.body.error.code"),
        )
        assertEquals(
            GatewayErrorCategory.PROFILE_NOT_SERVED.name.lowercase(),
            unknown.requiredString("response.body.error.code"),
        )
        assertEquals(
            GatewayErrorCategory.PROFILE_NOT_SERVED.name.lowercase(),
            noEndpoint.requiredString("response.body.error.code"),
        )
    }

    @Test
    fun profile_names_in_the_fixtures_are_valid_profile_names() {
        assertEquals("default", GatewayProfileResolver.validateProfileName("default"))
        assertEquals("alpha", GatewayProfileResolver.validateProfileName("alpha"))
        assertEquals("background-sync", GatewayProfileResolver.validateProfileName("background-sync"))
        assertEquals("unknown-profile", GatewayProfileResolver.validateProfileName("unknown-profile"))
        val invalid = runCatching { GatewayProfileResolver.validateProfileName("Default") }.exceptionOrNull()
        assertEquals(GatewayErrorCategory.INVALID_PROFILE_NAME, (invalid as GatewayException).category)
    }

    private fun assertStatusRequest(fixture: ContractJsonFixture) {
        assertRequest(fixture, "GET", "/api/status")
        assertFalse(fixture.requiredObject("request").containsKey("headers"))
    }

    private fun availability(
        entry: JsonObject,
        gatewayMode: DashboardGatewayMode,
        instanceGatewayRunning: Boolean,
    ): DashboardProfileAvailability =
        DashboardProfile(
            name = entry.string("name"),
            gatewayRunning = entry.boolean("gateway_running"),
        ).availabilityFor(gatewayMode, instanceGatewayRunning)

    private fun JsonObject.string(key: String): String = getValue(key).jsonPrimitive.content

    private fun JsonObject.boolean(key: String): Boolean = getValue(key).jsonPrimitive.content.toBooleanStrict()

    private fun JsonObject.int(key: String): Int = getValue(key).jsonPrimitive.content.toInt()

    private fun parseJson(path: String): ContractJsonFixture =
        ContractFixtureParser.parseJson(path, contractsRoot.resolve(path).readText(), descriptor)

    private fun assertRequest(
        fixture: ContractJsonFixture,
        method: String,
        path: String,
    ) {
        assertEquals(method, fixture.requiredString("request.method"))
        assertEquals(path, fixture.requiredString("request.path"))
    }

    private companion object {
        val DASHBOARD_PROFILE_FIELDS =
            setOf(
                "name",
                "is_default",
                "model",
                "provider",
                "has_env",
                "skill_count",
                "gateway_running",
                "description",
                "description_auto",
                "display_name",
                "distribution_name",
                "distribution_version",
                "distribution_source",
                "has_alias",
            )
    }
}
