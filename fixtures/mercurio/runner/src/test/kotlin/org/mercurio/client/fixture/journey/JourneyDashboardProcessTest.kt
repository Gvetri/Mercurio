package org.mercurio.client.fixture.journey

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder

class JourneyDashboardProcessTest {
    @Test
    fun public_status_is_served_without_a_session_and_matches_the_contract() {
        withDashboard(fullConfig()) { process ->
            val response = request(process.endpoint, "GET", "/api/status")
            assertEquals(200, response.status)
            assertTrue(response.setCookie.isEmpty())
            val status = Json.parseToJsonElement(response.body).jsonObject
            assertEquals(STATUS_KEYS, status.keys)
            assertEquals("synthetic-install-1", status.getValue("install_id").jsonPrimitive.content)
            assertEquals("1.2.3", status.getValue("version").jsonPrimitive.content)
            assertEquals("2026-12-15", status.getValue("release_date").jsonPrimitive.content)
            assertTrue(status.getValue("gateway_running").jsonPrimitive.boolean)
            assertEquals("running", status.getValue("gateway_state").jsonPrimitive.content)
            assertEquals("multiplex", status.getValue("gateway_mode").jsonPrimitive.content)
            assertEquals(
                listOf("default", "records-dev"),
                status.getValue("profiles").jsonArray.map { it.jsonPrimitive.content },
            )
            assertTrue(status.getValue("auth_required").jsonPrimitive.boolean)
            assertEquals(
                listOf("cookie", "native_pkce"),
                status.getValue("auth_flows").jsonArray.map { it.jsonPrimitive.content },
            )
        }
    }

    @Test
    fun status_omits_install_id_when_the_scenario_leaves_it_absent() {
        withDashboard(fullConfig(installId = null)) { process ->
            val response = request(process.endpoint, "GET", "/api/status")
            assertEquals(200, response.status)
            val status = Json.parseToJsonElement(response.body).jsonObject
            assertFalse(status.containsKey("install_id"))
            assertFalse(response.body.contains("install_id"))
        }
    }

    @Test
    fun auth_required_false_advertises_empty_flows_and_refuses_native_authorize() {
        withDashboard(fullConfig(authRequired = false)) { process ->
            val status = Json.parseToJsonElement(request(process.endpoint, "GET", "/api/status").body).jsonObject
            assertFalse(status.getValue("auth_required").jsonPrimitive.boolean)
            assertEquals(
                emptyList<String>(),
                status.getValue("auth_flows").jsonArray.map { it.jsonPrimitive.content },
            )
            val authorize = authorize(process)
            assertEquals(400, authorize.status)
            assertNull(authorize.location)
            assertTrue(authorize.setCookie.isEmpty())
            assertFalse(authorize.body.contains("synthetic-dashboard-code"))
        }
    }

    @Test
    fun native_pkce_disabled_advertises_cookie_only_and_refuses_authorize() {
        withDashboard(fullConfig(nativePkce = false)) { process ->
            val status = Json.parseToJsonElement(request(process.endpoint, "GET", "/api/status").body).jsonObject
            assertTrue(status.getValue("auth_required").jsonPrimitive.boolean)
            assertEquals(
                listOf("cookie"),
                status.getValue("auth_flows").jsonArray.map { it.jsonPrimitive.content },
            )
            val authorize = authorize(process)
            assertEquals(400, authorize.status)
            assertNull(authorize.location)
            assertTrue(authorize.setCookie.isEmpty())
        }
    }

    @Test
    fun profiles_reject_missing_unknown_and_api_key_bearers() {
        withDashboard(fullConfig()) { process ->
            assertEquals(401, request(process.endpoint, "GET", "/api/profiles").status)
            assertEquals(
                401,
                request(process.endpoint, "GET", "/api/profiles", bearer = "synthetic-beta-token").status,
            )
            assertEquals(
                401,
                request(process.endpoint, "GET", "/api/profiles", bearer = "synthetic-dashboard-at-1").status,
            )
            assertEquals(
                401,
                request(process.endpoint, "GET", "/api/profiles", bearer = "unknown-token").status,
            )
        }
    }

    @Test
    fun native_pkce_login_issues_a_session_and_profiles_return_the_contract_fields() {
        withDashboard(fullConfig()) { process ->
            val authorize = authorize(process)
            assertEquals(302, authorize.status)
            assertEquals(
                "http://127.0.0.1:53682/callback?code=synthetic-dashboard-code-1&state=state-1",
                authorize.location,
            )
            assertTrue(authorize.setCookie.isEmpty())
            val token =
                request(
                    process.endpoint,
                    "POST",
                    "/auth/native/token",
                    """{"code":"synthetic-dashboard-code-1","code_verifier":"$RFC_VERIFIER"}""",
                )
            assertEquals(200, token.status)
            assertTrue(token.setCookie.isEmpty())
            val payload = Json.parseToJsonElement(token.body).jsonObject
            assertEquals(TOKEN_KEYS, payload.keys)
            assertEquals("synthetic-dashboard-at-1", payload.getValue("access_token").jsonPrimitive.content)
            assertEquals("synthetic-dashboard-rt-1", payload.getValue("refresh_token").jsonPrimitive.content)
            assertEquals("Bearer", payload.getValue("token_type").jsonPrimitive.content)
            assertEquals(1893456000, payload.getValue("expires_at").jsonPrimitive.int)
            assertEquals("synthetic", payload.getValue("provider").jsonPrimitive.content)
            assertEquals("synthetic-user", payload.getValue("user_id").jsonPrimitive.content)

            val profiles = request(process.endpoint, "GET", "/api/profiles", bearer = "synthetic-dashboard-at-1")
            assertEquals(200, profiles.status)
            assertTrue(profiles.setCookie.isEmpty())
            assertFalse(profiles.body.contains("synthetic-beta-token"))
            assertFalse(profiles.body.contains("bearer_credential"))
            val list = Json.parseToJsonElement(profiles.body).jsonObject
            assertEquals(setOf("profiles"), list.keys)
            val entries = list.getValue("profiles").jsonArray
            assertEquals(2, entries.size)
            val first = entries[0].jsonObject
            assertEquals(PROFILE_KEYS, first.keys)
            assertEquals("default", first.getValue("name").jsonPrimitive.content)
            assertTrue(first.getValue("is_default").jsonPrimitive.boolean)
            assertEquals("deepseek-v4-flash", first.getValue("model").jsonPrimitive.content)
            assertEquals("deepseek", first.getValue("provider").jsonPrimitive.content)
            assertTrue(first.getValue("has_env").jsonPrimitive.boolean)
            assertEquals(3, first.getValue("skill_count").jsonPrimitive.int)
            assertTrue(first.getValue("gateway_running").jsonPrimitive.boolean)
            assertEquals("Default profile", first.getValue("description").jsonPrimitive.content)
            assertFalse(first.getValue("description_auto").jsonPrimitive.boolean)
            assertEquals("Hermes Agent", first.getValue("display_name").jsonPrimitive.content)
            assertEquals("hermes-agent", first.getValue("distribution_name").jsonPrimitive.content)
            assertEquals("1.2.3", first.getValue("distribution_version").jsonPrimitive.content)
            assertEquals("records", first.getValue("distribution_source").jsonPrimitive.content)
            assertTrue(first.getValue("has_alias").jsonPrimitive.boolean)
            val second = entries[1].jsonObject
            assertEquals("records-dev", second.getValue("name").jsonPrimitive.content)
            assertFalse(second.getValue("is_default").jsonPrimitive.boolean)
            assertTrue(second.getValue("model") is JsonNull)
            assertTrue(second.getValue("provider") is JsonNull)
            assertTrue(second.getValue("distribution_name") is JsonNull)
            assertTrue(second.getValue("distribution_version") is JsonNull)
            assertTrue(second.getValue("distribution_source") is JsonNull)
            assertEquals("Records Dev", second.getValue("display_name").jsonPrimitive.content)
            assertFalse(second.getValue("has_alias").jsonPrimitive.boolean)
        }
    }

    @Test
    fun loopback_redirects_are_accepted_for_127_0_0_1_localhost_and_ipv6() {
        withDashboard(fullConfig()) { process ->
            listOf(
                "http://127.0.0.1:53682/callback",
                "http://localhost:53682/callback",
                "http://[::1]:53682/callback",
            ).forEach { redirect ->
                val response = authorize(process, redirectUri = redirect)
                assertEquals("Expected 302 for $redirect", 302, response.status)
                assertTrue(
                    "Expected a code redirect for $redirect: ${response.location}",
                    response.location.orEmpty().startsWith("$redirect?code=synthetic-dashboard-code-"),
                )
                assertTrue(response.setCookie.isEmpty())
            }
        }
    }

    @Test
    fun authorize_preserves_existing_query_parameters_with_an_ampersand() {
        withDashboard(fullConfig()) { process ->
            val response = authorize(process, redirectUri = "http://localhost:53682/callback?existing=1")
            assertEquals(302, response.status)
            val location = requireNotNull(response.location)
            assertTrue(
                "Expected the existing query preserved: $location",
                location.startsWith("http://localhost:53682/callback?existing=1&code=") &&
                    location.endsWith("&state=state-1"),
            )
        }
    }

    @Test
    fun non_loopback_and_custom_scheme_redirects_are_rejected_with_a_loopback_detail() {
        withDashboard(fullConfig()) { process ->
            listOf(
                "https://example.com/callback",
                "http://example.com:53682/callback",
                "http://192.168.1.20:53682/callback",
                "http://127.0.0.1/callback",
                "mercurio://callback",
            ).forEach { redirect ->
                val response = authorize(process, redirectUri = redirect)
                assertEquals("Expected 400 for $redirect", 400, response.status)
                assertTrue(
                    "Expected loopback detail for $redirect: ${response.body}",
                    response.body.contains("loopback"),
                )
                assertNull(response.location)
                assertTrue(response.setCookie.isEmpty())
            }
        }
    }

    @Test
    fun authorize_requires_a_s256_challenge_state_and_redirect_uri() {
        withDashboard(fullConfig()) { process ->
            val queries =
                listOf(
                    query(
                        "code_challenge_method" to "S256",
                        "state" to "state-1",
                        "redirect_uri" to DEFAULT_REDIRECT,
                    ),
                    query(
                        "code_challenge" to RFC_CHALLENGE,
                        "code_challenge_method" to "plain",
                        "state" to "state-1",
                        "redirect_uri" to DEFAULT_REDIRECT,
                    ),
                    query(
                        "code_challenge" to RFC_CHALLENGE,
                        "code_challenge_method" to "S256",
                        "redirect_uri" to DEFAULT_REDIRECT,
                    ),
                    query(
                        "code_challenge" to RFC_CHALLENGE,
                        "code_challenge_method" to "S256",
                        "state" to "state-1",
                    ),
                )
            queries.forEach { value ->
                val response = request(process.endpoint, "GET", "/auth/native/authorize?$value")
                assertEquals("Expected 400 for $value", 400, response.status)
                assertNull(response.location)
                assertTrue(response.setCookie.isEmpty())
            }
        }
    }

    @Test
    fun token_exchange_consumes_the_code_on_first_attempt_even_with_a_bad_verifier() {
        withDashboard(fullConfig()) { process ->
            val first = authorize(process)
            val firstCode = codeFrom(requireNotNull(first.location))
            val bad =
                request(
                    process.endpoint,
                    "POST",
                    "/auth/native/token",
                    """{"code":"$firstCode","code_verifier":"not-the-verifier"}""",
                )
            assertEquals(400, bad.status)
            assertTrue(bad.setCookie.isEmpty())
            val replay =
                request(
                    process.endpoint,
                    "POST",
                    "/auth/native/token",
                    """{"code":"$firstCode","code_verifier":"$RFC_VERIFIER"}""",
                )
            assertEquals(400, replay.status)
            val second = authorize(process)
            assertEquals(302, second.status)
            assertEquals("synthetic-dashboard-code-2", codeFrom(requireNotNull(second.location)))
            val unknown =
                request(
                    process.endpoint,
                    "POST",
                    "/auth/native/token",
                    """{"code":"synthetic-dashboard-code-99","code_verifier":"$RFC_VERIFIER"}""",
                )
            assertEquals(400, unknown.status)
            val malformed = request(process.endpoint, "POST", "/auth/native/token", "not-json")
            assertEquals(400, malformed.status)
        }
    }

    @Test
    fun refresh_rotates_the_token_pair_and_rejects_reused_or_unknown_tokens() {
        withDashboard(fullConfig()) { process ->
            val login = login(process)
            val access = login.getValue("access_token").jsonPrimitive.content
            val refresh = login.getValue("refresh_token").jsonPrimitive.content
            assertEquals("synthetic-dashboard-at-1", access)
            assertEquals("synthetic-dashboard-rt-1", refresh)
            val refreshed =
                request(process.endpoint, "POST", "/auth/native/refresh", """{"refresh_token":"$refresh"}""")
            assertEquals(200, refreshed.status)
            assertTrue(refreshed.setCookie.isEmpty())
            val rotated = Json.parseToJsonElement(refreshed.body).jsonObject
            assertEquals("synthetic-dashboard-at-2", rotated.getValue("access_token").jsonPrimitive.content)
            assertEquals("synthetic-dashboard-rt-2", rotated.getValue("refresh_token").jsonPrimitive.content)
            assertEquals("Bearer", rotated.getValue("token_type").jsonPrimitive.content)
            assertEquals(1893456000, rotated.getValue("expires_at").jsonPrimitive.int)
            assertEquals("synthetic", rotated.getValue("provider").jsonPrimitive.content)
            assertEquals("synthetic-user", rotated.getValue("user_id").jsonPrimitive.content)

            val reused =
                request(process.endpoint, "POST", "/auth/native/refresh", """{"refresh_token":"$refresh"}""")
            assertEquals(401, reused.status)
            val reusedBody = Json.parseToJsonElement(reused.body).jsonObject
            assertEquals("session_expired", reusedBody.getValue("error").jsonPrimitive.content)
            assertTrue(reusedBody.getValue("detail").jsonPrimitive.content.isNotBlank())
            val unknown =
                request(
                    process.endpoint,
                    "POST",
                    "/auth/native/refresh",
                    """{"refresh_token":"unknown-refresh"}""",
                )
            assertEquals(401, unknown.status)
            assertEquals(
                "session_expired",
                Json.parseToJsonElement(unknown.body).jsonObject.getValue("error").jsonPrimitive.content,
            )
            assertEquals(401, request(process.endpoint, "GET", "/api/profiles", bearer = access).status)
            val rotatedAccess = rotated.getValue("access_token").jsonPrimitive.content
            assertEquals(200, request(process.endpoint, "GET", "/api/profiles", bearer = rotatedAccess).status)
        }
    }

    @Test
    fun logout_revokes_the_access_and_paired_refresh_tokens() {
        withDashboard(fullConfig()) { process ->
            val login = login(process)
            val access = login.getValue("access_token").jsonPrimitive.content
            val refresh = login.getValue("refresh_token").jsonPrimitive.content
            assertEquals(200, request(process.endpoint, "GET", "/api/profiles", bearer = access).status)
            val logout = request(process.endpoint, "POST", "/auth/logout", bearer = access)
            assertEquals(200, logout.status)
            assertTrue(logout.setCookie.isEmpty())
            assertEquals(401, request(process.endpoint, "GET", "/api/profiles", bearer = access).status)
            val refreshAfter =
                request(process.endpoint, "POST", "/auth/native/refresh", """{"refresh_token":"$refresh"}""")
            assertEquals(401, refreshAfter.status)
            assertEquals(
                "session_expired",
                Json.parseToJsonElement(refreshAfter.body).jsonObject.getValue("error").jsonPrimitive.content,
            )
        }
    }

    @Test
    fun session_expiry_makes_profiles_and_refresh_return_401() {
        withDashboard(fullConfig()) { process ->
            val login = login(process)
            val access = login.getValue("access_token").jsonPrimitive.content
            val refresh = login.getValue("refresh_token").jsonPrimitive.content
            assertEquals(200, request(process.endpoint, "GET", "/api/profiles", bearer = access).status)
            process.expireAllSessions()
            assertEquals(401, request(process.endpoint, "GET", "/api/profiles", bearer = access).status)
            val refreshResponse =
                request(process.endpoint, "POST", "/auth/native/refresh", """{"refresh_token":"$refresh"}""")
            assertEquals(401, refreshResponse.status)
            assertEquals(
                "session_expired",
                Json.parseToJsonElement(refreshResponse.body).jsonObject.getValue("error").jsonPrimitive.content,
            )

            val secondLogin = login(process)
            val secondAccess = secondLogin.getValue("access_token").jsonPrimitive.content
            val secondRefresh = secondLogin.getValue("refresh_token").jsonPrimitive.content
            assertEquals(200, request(process.endpoint, "GET", "/api/profiles", bearer = secondAccess).status)
            val expire = request(process.endpoint, "POST", "/__fixture/dashboard/expire-sessions")
            assertEquals(200, expire.status)
            assertEquals(401, request(process.endpoint, "GET", "/api/profiles", bearer = secondAccess).status)
            val secondRefreshResponse =
                request(process.endpoint, "POST", "/auth/native/refresh", """{"refresh_token":"$secondRefresh"}""")
            assertEquals(401, secondRefreshResponse.status)
        }
    }

    @Test
    fun expire_after_profile_reads_expires_the_session_after_the_configured_reads() {
        withDashboard(fullConfig(expireAfterProfileReads = 2)) { process ->
            val login = login(process)
            val access = login.getValue("access_token").jsonPrimitive.content
            val refresh = login.getValue("refresh_token").jsonPrimitive.content
            assertEquals(200, request(process.endpoint, "GET", "/api/profiles", bearer = access).status)
            assertEquals(200, request(process.endpoint, "GET", "/api/profiles", bearer = access).status)
            assertEquals(401, request(process.endpoint, "GET", "/api/profiles", bearer = access).status)
            val refreshResponse =
                request(process.endpoint, "POST", "/auth/native/refresh", """{"refresh_token":"$refresh"}""")
            assertEquals(401, refreshResponse.status)
        }
    }

    @Test
    fun two_fresh_starts_produce_identical_responses() {
        assertEquals(dashboardTranscript(), dashboardTranscript())
    }

    @Test
    fun a_scenario_dashboard_mounts_on_the_gateway_port_without_breaking_gateway_routes() {
        val revision = pinnedDescriptor.provenance.value
        val file =
            tempScenario(
                """{"name":"dashboard-mounted","hermes_revision":"$revision","port":18443,"tls":false,""" +
                    """"capabilities":["sessions"],"require_bearer_credential":"synthetic-token",""" +
                    """"sessions":[{"id":"session-alpha","title":"Alpha Session","preview":null,"pinned":false}],""" +
                    """"dashboard":{"install_id":"synthetic-install-7","version":"2.0.0",""" +
                    """"release_date":"2026-12-15","gateway_running":true,"gateway_state":"running",""" +
                    """"gateway_mode":"single","auth_required":true,"native_pkce":true,"profiles":[""" +
                    """{"name":"default","is_default":true,"gateway_running":true,""" +
                    """"display_name":"Hermes Agent"}]}}""",
            )
        val scenario = JourneyScenarioParser.parse(file, revision)
        val process = JourneyGatewayProcess.start(scenario.copy(port = freePort(), tls = false))
        try {
            val endpoint = process.endpoint
            val status = request(endpoint, "GET", "/api/status")
            assertEquals(200, status.status)
            assertEquals(
                "synthetic-install-7",
                Json.parseToJsonElement(status.body).jsonObject.getValue("install_id").jsonPrimitive.content,
            )
            assertEquals(401, request(endpoint, "GET", "/api/profiles").status)
            val authorize =
                request(
                    endpoint,
                    "GET",
                    "/auth/native/authorize?" +
                        query(
                            "code_challenge" to RFC_CHALLENGE,
                            "code_challenge_method" to "S256",
                            "redirect_uri" to DEFAULT_REDIRECT,
                            "state" to "state-1",
                        ),
                )
            assertEquals(302, authorize.status)
            val code = codeFrom(requireNotNull(authorize.location))
            val token =
                request(
                    endpoint,
                    "POST",
                    "/auth/native/token",
                    """{"code":"$code","code_verifier":"$RFC_VERIFIER"}""",
                )
            assertEquals(200, token.status)
            val access = Json.parseToJsonElement(token.body).jsonObject.getValue("access_token").jsonPrimitive.content
            val profiles = request(endpoint, "GET", "/api/profiles", bearer = access)
            assertEquals(200, profiles.status)
            val profile =
                Json.parseToJsonElement(profiles.body).jsonObject.getValue("profiles").jsonArray.single().jsonObject
            assertEquals("Hermes Agent", profile.getValue("display_name").jsonPrimitive.content)
            assertEquals(200, request(endpoint, "GET", "/v1/capabilities", bearer = "synthetic-token").status)
            assertEquals(401, request(endpoint, "GET", "/v1/capabilities").status)
            assertEquals(200, request(endpoint, "GET", "/api/sessions", bearer = "synthetic-token").status)
            assertEquals(200, request(endpoint, "POST", "/__fixture/dashboard/expire-sessions").status)
            assertEquals(401, request(endpoint, "GET", "/api/profiles", bearer = access).status)
        } finally {
            process.stop()
        }
    }

    @Test
    fun a_scenario_without_a_dashboard_serves_no_dashboard_routes() {
        val process = startGateway("connection", tls = false)
        try {
            assertEquals(404, request(process.endpoint, "GET", "/api/status").status)
            assertEquals(404, request(process.endpoint, "GET", "/api/profiles").status)
            assertEquals(404, request(process.endpoint, "GET", "/auth/native/authorize").status)
        } finally {
            process.stop()
        }
    }

    @Test
    fun teardown_stops_the_dashboard_process() {
        val process = JourneyDashboardProcess.start(fullConfig())
        assertTrue(process.isRunning)
        assertTrue(process.endpoint.port > 0)
        process.stop()
        assertFalse(process.isRunning)
    }

    private fun dashboardTranscript(): List<String> =
        withDashboard(fullConfig()) { process ->
            val status = request(process.endpoint, "GET", "/api/status")
            val authorize = authorize(process)
            val code = codeFrom(requireNotNull(authorize.location))
            val token =
                request(
                    process.endpoint,
                    "POST",
                    "/auth/native/token",
                    """{"code":"$code","code_verifier":"$RFC_VERIFIER"}""",
                )
            val payload = Json.parseToJsonElement(token.body).jsonObject
            val access = payload.getValue("access_token").jsonPrimitive.content
            val refresh = payload.getValue("refresh_token").jsonPrimitive.content
            val profiles = request(process.endpoint, "GET", "/api/profiles", bearer = access)
            val refreshed =
                request(process.endpoint, "POST", "/auth/native/refresh", """{"refresh_token":"$refresh"}""")
            listOf(
                "${status.status}:${status.body}",
                "${authorize.status}:${authorize.location}",
                "${token.status}:${token.body}",
                "${profiles.status}:${profiles.body}",
                "${refreshed.status}:${refreshed.body}",
            )
        }

    private fun login(process: JourneyDashboardProcess): JsonObject {
        val authorize = authorize(process)
        assertEquals(302, authorize.status)
        val code = codeFrom(requireNotNull(authorize.location))
        val token =
            request(
                process.endpoint,
                "POST",
                "/auth/native/token",
                """{"code":"$code","code_verifier":"$RFC_VERIFIER"}""",
            )
        assertEquals(200, token.status)
        return Json.parseToJsonElement(token.body).jsonObject
    }

    private fun authorize(
        process: JourneyDashboardProcess,
        redirectUri: String = DEFAULT_REDIRECT,
    ): DashboardResponse =
        request(
            process.endpoint,
            "GET",
            "/auth/native/authorize?" +
                query(
                    "code_challenge" to RFC_CHALLENGE,
                    "code_challenge_method" to "S256",
                    "redirect_uri" to redirectUri,
                    "state" to "state-1",
                ),
        )

    private fun query(vararg pairs: Pair<String, String>): String =
        pairs.joinToString("&") { (key, value) ->
            "$key=${URLEncoder.encode(value, Charsets.UTF_8)}"
        }

    private fun codeFrom(location: String): String =
        URI(location).rawQuery
            .split("&")
            .first { part -> part.startsWith("code=") }
            .removePrefix("code=")

    private fun request(
        endpoint: URI,
        method: String,
        path: String,
        body: String? = null,
        bearer: String? = null,
    ): DashboardResponse {
        val connection = (endpoint.resolve(path).toURL().openConnection() as HttpURLConnection)
        connection.connectTimeout = 2_000
        connection.readTimeout = 5_000
        connection.requestMethod = method
        connection.instanceFollowRedirects = false
        bearer?.let { token -> connection.setRequestProperty("Authorization", "Bearer $token") }
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { output -> output.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val status = connection.responseCode
        val stream =
            if (status >= 400) {
                connection.errorStream
            } else {
                connection.inputStream
            }
        val responseBody = stream?.bufferedReader()?.use { reader -> reader.readText() }.orEmpty()
        val cookies =
            connection.headerFields
                .filterKeys { name -> name?.equals("Set-Cookie", ignoreCase = true) == true }
                .values
                .flatten()
        return DashboardResponse(status, responseBody, connection.getHeaderField("Location"), cookies)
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

    private fun fullConfig(
        installId: String? = "synthetic-install-1",
        authRequired: Boolean = true,
        nativePkce: Boolean = true,
        expireAfterProfileReads: Int? = null,
    ): JourneyDashboardConfig =
        JourneyDashboardConfig(
            installId = installId,
            version = "1.2.3",
            releaseDate = "2026-12-15",
            gatewayRunning = true,
            gatewayState = "running",
            gatewayMode = JourneyDashboardGatewayMode.MULTIPLEX,
            profiles =
                listOf(
                    JourneyDashboardProfile(
                        name = "default",
                        isDefault = true,
                        model = "deepseek-v4-flash",
                        provider = "deepseek",
                        hasEnv = true,
                        skillCount = 3,
                        gatewayRunning = true,
                        description = "Default profile",
                        descriptionAuto = false,
                        displayName = "Hermes Agent",
                        distributionName = "hermes-agent",
                        distributionVersion = "1.2.3",
                        distributionSource = "records",
                        hasAlias = true,
                    ),
                    JourneyDashboardProfile(
                        name = "records-dev",
                        description = "Dev profile",
                        displayName = "Records Dev",
                    ),
                ),
            authRequired = authRequired,
            nativePkce = nativePkce,
            provider = "synthetic",
            userId = "synthetic-user",
            expiresAt = 1893456000,
            expireAfterProfileReads = expireAfterProfileReads,
        )

    private data class DashboardResponse(
        val status: Int,
        val body: String,
        val location: String?,
        val setCookie: List<String>,
    )

    private companion object {
        const val RFC_VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        const val RFC_CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        const val DEFAULT_REDIRECT = "http://127.0.0.1:53682/callback"
        val STATUS_KEYS =
            setOf(
                "install_id",
                "version",
                "release_date",
                "gateway_running",
                "gateway_state",
                "gateway_mode",
                "profiles",
                "auth_required",
                "auth_flows",
            )
        val TOKEN_KEYS = setOf("access_token", "refresh_token", "token_type", "expires_at", "provider", "user_id")
        val PROFILE_KEYS =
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
