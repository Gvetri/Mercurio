package org.mercurio.client.feature.entry.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.mercurio.client.feature.entry.domain.DashboardProfilesResult
import org.mercurio.client.feature.entry.domain.DashboardSession
import org.mercurio.client.feature.entry.domain.DashboardTokenExchangeResult
import java.io.IOException

class HttpDashboardAuthClientTest {
    private val transport = ScriptedTransport()
    private val client = HttpDashboardAuthClient(transport)

    @Test
    fun exchange_code_posts_the_code_and_verifier_without_an_authorization_header() {
        transport.enqueue(200, bearerJson())

        val result = client.exchangeCode(ORIGIN, "synthetic-code", "synthetic-verifier")

        assertEquals(DashboardTokenExchangeResult.Authenticated(session()), result)
        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals("$ORIGIN/auth/native/token", request.url)
        assertTrue(request.headers.isEmpty())
        val body = Json.parseToJsonElement(requireNotNull(request.body)).jsonObject
        assertEquals("synthetic-code", body.getValue("code").jsonPrimitive.content)
        assertEquals("synthetic-verifier", body.getValue("code_verifier").jsonPrimitive.content)
        assertEquals(setOf("code", "code_verifier"), body.keys)
    }

    @Test
    fun a_trailing_slash_on_the_origin_is_not_duplicated() {
        transport.enqueue(200, bearerJson())

        client.exchangeCode("$ORIGIN/", "synthetic-code", "synthetic-verifier")

        assertEquals("$ORIGIN/auth/native/token", transport.requests.single().url)
    }

    @Test
    fun a_rejected_token_exchange_reads_as_failed() {
        transport.enqueue(400, """{"error":"invalid_grant","detail":"Rejected."}""")

        val result = client.exchangeCode(ORIGIN, "synthetic-code", "synthetic-verifier")

        assertEquals(DashboardTokenExchangeResult.Failed, result)
    }

    @Test
    fun a_malformed_or_incomplete_bearer_payload_reads_as_failed() {
        val bodies =
            listOf(
                "not json",
                "[]",
                bearerPayload(expiresAt = "0"),
                bearerPayload(expiresAt = "\"1893456000\""),
                bearerPayload(tokenType = "Basic"),
                bearerPayload(accessToken = " "),
                bearerPayload(includeUserId = false),
            )
        bodies.forEach { body ->
            transport.enqueue(200, body)

            assertEquals(
                "Expected a failure for $body",
                DashboardTokenExchangeResult.Failed,
                client.exchangeCode(ORIGIN, "synthetic-code", "synthetic-verifier"),
            )
        }
    }

    @Test
    fun a_transport_failure_during_the_exchange_reads_as_failed() {
        transport.failWith(IOException("synthetic transport failure"))

        assertEquals(
            DashboardTokenExchangeResult.Failed,
            client.exchangeCode(ORIGIN, "synthetic-code", "synthetic-verifier"),
        )
    }

    @Test
    fun a_blank_origin_fails_the_exchange_without_a_request() {
        assertEquals(DashboardTokenExchangeResult.Failed, client.exchangeCode(" ", "synthetic-code", "verifier"))
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun refresh_posts_the_refresh_token_without_an_authorization_header() {
        transport.enqueue(200, bearerJson())

        val result = client.refresh(ORIGIN, "synthetic-refresh")

        assertEquals(DashboardTokenExchangeResult.Authenticated(session()), result)
        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals("$ORIGIN/auth/native/refresh", request.url)
        assertTrue(request.headers.isEmpty())
        val body = Json.parseToJsonElement(requireNotNull(request.body)).jsonObject
        assertEquals("synthetic-refresh", body.getValue("refresh_token").jsonPrimitive.content)
        assertEquals(setOf("refresh_token"), body.keys)
    }

    @Test
    fun an_expired_refresh_reads_as_failed() {
        transport.enqueue(401, """{"error":"session_expired","detail":"Expired."}""")

        assertEquals(DashboardTokenExchangeResult.Failed, client.refresh(ORIGIN, "synthetic-refresh"))
    }

    @Test
    fun fetch_profiles_reads_the_authenticated_profile_list_with_the_bearer_token() {
        transport.enqueue(200, profilesJson())

        val result = client.fetchProfiles(ORIGIN, "synthetic-access")

        assertEquals(DashboardProfilesResult.Loaded(expectedProfiles()), result)
        val request = transport.requests.single()
        assertEquals("GET", request.method)
        assertEquals("$ORIGIN/api/profiles", request.url)
        assertEquals(mapOf("Authorization" to "Bearer synthetic-access"), request.headers)
    }

    @Test
    fun a_401_profile_list_reads_as_session_expired() {
        transport.enqueue(401, """{"error":"unauthorized","detail":"A dashboard session is required."}""")

        assertEquals(DashboardProfilesResult.SessionExpired, client.fetchProfiles(ORIGIN, "synthetic-access"))
    }

    @Test
    fun a_server_error_or_malformed_profile_list_reads_as_unavailable() {
        transport.enqueue(500, """{"error":"server_error"}""")
        transport.enqueue(200, "not json")
        transport.enqueue(200, """{"profiles":"none"}""")
        transport.enqueue(200, """{"profiles":[{"is_default":true}]}""")

        repeat(4) { index ->
            assertEquals(
                "Expected Unavailable for answer $index",
                DashboardProfilesResult.Unavailable,
                client.fetchProfiles(ORIGIN, "synthetic-access"),
            )
        }
    }

    @Test
    fun a_transport_failure_during_the_profile_list_reads_as_unavailable() {
        transport.failWith(IOException("synthetic transport failure"))

        assertEquals(DashboardProfilesResult.Unavailable, client.fetchProfiles(ORIGIN, "synthetic-access"))
    }

    @Test
    fun a_blank_origin_or_blank_access_token_reads_as_unavailable_without_a_request() {
        assertEquals(DashboardProfilesResult.Unavailable, client.fetchProfiles(" ", "synthetic-access"))
        assertEquals(DashboardProfilesResult.Unavailable, client.fetchProfiles(ORIGIN, " "))
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun an_absent_optional_profile_metadata_uses_the_documented_defaults() {
        transport.enqueue(
            200,
            "{\"profiles\":[{\"name\":\"records-dev\",\"model\":null,\"provider\":null," +
                "\"display_name\":\"\",\"distribution_name\":null}]}",
        )

        val result = client.fetchProfiles(ORIGIN, "synthetic-access")

        assertEquals(
            DashboardProfilesResult.Loaded(
                listOf(DashboardProfile(name = "records-dev", displayName = "records-dev")),
            ),
            result,
        )
    }

    @Test
    fun logout_posts_the_session_tokens_with_the_bearer_header() {
        transport.enqueue(200, """{"status":"logged_out"}""")

        client.logout(ORIGIN, session())

        val request = transport.requests.single()
        assertEquals("POST", request.method)
        assertEquals("$ORIGIN/auth/logout", request.url)
        assertEquals(mapOf("Authorization" to "Bearer synthetic-access"), request.headers)
        val body = Json.parseToJsonElement(requireNotNull(request.body)).jsonObject
        assertEquals("synthetic-access", body.getValue("access_token").jsonPrimitive.content)
        assertEquals("synthetic-refresh", body.getValue("refresh_token").jsonPrimitive.content)
        assertEquals(setOf("access_token", "refresh_token"), body.keys)
    }

    @Test
    fun a_failing_logout_does_not_throw() {
        transport.failWith(IOException("synthetic transport failure"))

        client.logout(ORIGIN, session())

        assertEquals(1, transport.requests.size)
    }

    @Test
    fun a_blank_origin_skips_logout_without_a_request() {
        client.logout(" ", session())

        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun the_session_origin_is_the_normalized_request_origin() {
        transport.enqueue(200, bearerJson())

        val result = client.exchangeCode("$ORIGIN/", "synthetic-code", "synthetic-verifier")

        assertEquals(ORIGIN, (result as DashboardTokenExchangeResult.Authenticated).session.dashboardOrigin)
    }

    @Test
    fun no_dashboard_request_carries_an_api_key_header() {
        transport.enqueue(200, bearerJson())
        transport.enqueue(200, bearerJson())
        transport.enqueue(200, profilesJson())
        transport.enqueue(200, """{"status":"logged_out"}""")

        client.exchangeCode(ORIGIN, "synthetic-code", "synthetic-verifier")
        client.refresh(ORIGIN, "synthetic-refresh")
        client.fetchProfiles(ORIGIN, "synthetic-access")
        client.logout(ORIGIN, session())

        transport.requests.forEach { request ->
            val authorization = request.headers["Authorization"]
            assertFalse(request.headers.keys.any { name -> name.equals("X-API-Key", ignoreCase = true) })
            assertTrue(
                "Unexpected extra header in ${request.headers}",
                authorization == null || authorization == "Bearer synthetic-access",
            )
        }
    }

    private fun session(): DashboardSession =
        DashboardSession(
            accessToken = "synthetic-access",
            refreshToken = "synthetic-refresh",
            expiresAtEpochSeconds = 1_893_456_000L,
            provider = "synthetic",
            userId = "synthetic-user",
            dashboardOrigin = ORIGIN,
        )

    private fun bearerPayload(
        accessToken: String = "a",
        tokenType: String = "Bearer",
        expiresAt: String = "1893456000",
        refreshToken: String = "r",
        includeUserId: Boolean = true,
    ): String =
        "{\"access_token\":\"$accessToken\",\"refresh_token\":\"$refreshToken\"," +
            "\"token_type\":\"$tokenType\",\"expires_at\":$expiresAt,\"provider\":\"p\"" +
            if (includeUserId) ",\"user_id\":\"u\"}" else "}"

    private fun bearerJson(): String = BEARER_JSON

    private fun profilesJson(): String =
        "{\"profiles\":[" +
            """{"name":"default","is_default":true,"model":"claude-sonnet","provider":"anthropic",""" +
            "\"has_env\":true,\"skill_count\":3,\"gateway_running\":true," +
            "\"description\":\"Primary profile\",\"description_auto\":true,\"display_name\":\"Default\"," +
            "\"distribution_name\":\"mercurio\",\"distribution_version\":\"2.4.0\"," +
            "\"distribution_source\":\"registry\",\"has_alias\":true}," +
            """{"name":"records-dev","is_default":false,"model":null,"provider":null,""" +
            "\"has_env\":false,\"skill_count\":0,\"gateway_running\":true,\"description\":\"\"," +
            "\"description_auto\":false,\"display_name\":\"Records Dev\",\"distribution_name\":null," +
            "\"distribution_version\":null,\"distribution_source\":null,\"has_alias\":false}]}"

    private fun expectedProfiles(): List<DashboardProfile> =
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
            DashboardProfile(name = "records-dev", gatewayRunning = true, displayName = "Records Dev"),
        )

    private class ScriptedTransport : GatewayTransport {
        val requests = mutableListOf<GatewayHttpRequest>()
        private val responses = ArrayDeque<GatewayHttpResponse>()
        private var failure: Throwable? = null

        fun enqueue(
            statusCode: Int,
            body: String,
        ) {
            failure = null
            responses.addLast(GatewayHttpResponse(statusCode = statusCode, body = body))
        }

        fun failWith(error: Throwable) {
            failure = error
        }

        override fun execute(request: GatewayHttpRequest): GatewayHttpResponse {
            requests += request
            failure?.let { error -> throw error }
            return responses.removeFirst()
        }

        override fun openEventStream(request: GatewayHttpRequest): GatewayEventStream =
            error("The dashboard origin client does not open event streams.")
    }

    private companion object {
        const val ORIGIN = "https://gateway.example"

        const val BEARER_JSON =
            "{\"access_token\":\"synthetic-access\",\"refresh_token\":\"synthetic-refresh\"," +
                "\"token_type\":\"Bearer\",\"expires_at\":1893456000," +
                "\"provider\":\"synthetic\",\"user_id\":\"synthetic-user\"}"
    }
}
