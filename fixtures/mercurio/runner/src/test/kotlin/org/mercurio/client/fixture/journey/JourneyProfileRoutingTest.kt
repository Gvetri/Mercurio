package org.mercurio.client.fixture.journey

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.URI

class JourneyProfileRoutingTest {
    @Test
    fun the_bare_route_keeps_the_default_profile_and_its_key() {
        withProfileGateway { endpoint ->
            assertStatus(200, get(endpoint, "/v1/capabilities", bearer = DEFAULT_TOKEN))
            assertStatus(401, get(endpoint, "/v1/capabilities", bearer = BETA_TOKEN))
            assertStatus(401, get(endpoint, "/v1/capabilities"))
            assertStatus(200, get(endpoint, "/health"))
        }
    }

    @Test
    fun a_served_profile_answers_on_its_prefixed_route_with_its_own_key() {
        withProfileGateway { endpoint ->
            assertStatus(200, get(endpoint, "/p/beta/v1/capabilities", bearer = BETA_TOKEN))
            assertStatus(401, get(endpoint, "/p/beta/v1/capabilities", bearer = DEFAULT_TOKEN))
            assertStatus(401, get(endpoint, "/p/beta/v1/capabilities"))
            assertStatus(200, get(endpoint, "/p/beta/api/sessions", bearer = BETA_TOKEN))
        }
    }

    @Test
    fun a_profile_key_is_rejected_on_another_profile_route() {
        withProfileGateway { endpoint ->
            assertStatus(200, get(endpoint, "/p/gamma/v1/capabilities", bearer = GAMMA_TOKEN))
            assertStatus(401, get(endpoint, "/p/gamma/v1/capabilities", bearer = BETA_TOKEN))
            assertStatus(401, get(endpoint, "/p/beta/v1/capabilities", bearer = GAMMA_TOKEN))
        }
    }

    @Test
    fun an_unknown_or_unserved_profile_is_404_before_any_key_check() {
        withProfileGateway { endpoint ->
            val keys =
                listOf(null, DEFAULT_TOKEN, BETA_TOKEN, BACKGROUND_TOKEN, "synthetic-invalid-token")
            keys.forEach { key ->
                assertStatus(404, get(endpoint, "/p/unknown/v1/capabilities", bearer = key))
                assertStatus(404, get(endpoint, "/p/unknown/api/sessions", bearer = key))
                assertStatus(404, get(endpoint, "/p/background-sync/v1/capabilities", bearer = key))
                assertStatus(404, get(endpoint, "/p/background-sync/api/sessions", bearer = key))
            }
        }
    }

    @Test
    fun malformed_profile_paths_are_404() {
        withProfileGateway { endpoint ->
            assertStatus(404, get(endpoint, "/p", bearer = BETA_TOKEN))
            assertStatus(404, get(endpoint, "/p/", bearer = BETA_TOKEN))
            assertStatus(404, get(endpoint, "/p//v1/capabilities", bearer = BETA_TOKEN))
            assertStatus(404, get(endpoint, "/p/v1/capabilities", bearer = BETA_TOKEN))
            assertStatus(404, get(endpoint, "/p/api/sessions", bearer = BETA_TOKEN))
            assertStatus(404, get(endpoint, "/p/beta", bearer = BETA_TOKEN))
            assertStatus(404, get(endpoint, "/p/beta/", bearer = BETA_TOKEN))
            assertStatus(404, get(endpoint, "/p/beta/v1/bogus", bearer = BETA_TOKEN))
            assertStatus(404, get(endpoint, "/p/beta/api/unknown", bearer = BETA_TOKEN))
            assertStatus(404, get(endpoint, "/p/beta/v1/capabilities/extra", bearer = BETA_TOKEN))
        }
    }

    @Test
    fun named_profiles_serve_their_own_sessions_and_the_default_sessions_stay_apart() {
        withProfileGateway { endpoint ->
            assertEquals(listOf("session-default"), sessionIds(endpoint, "/api/sessions", DEFAULT_TOKEN))
            assertEquals(listOf("session-beta"), sessionIds(endpoint, "/p/beta/api/sessions", BETA_TOKEN))
            assertEquals(listOf("session-gamma"), sessionIds(endpoint, "/p/gamma/api/sessions", GAMMA_TOKEN))

            assertStatus(200, get(endpoint, "/p/beta/api/sessions/session-beta", bearer = BETA_TOKEN))
            assertStatus(404, get(endpoint, "/p/beta/api/sessions/session-default", bearer = BETA_TOKEN))
            assertStatus(404, get(endpoint, "/p/beta/api/sessions/session-gamma", bearer = BETA_TOKEN))
            assertStatus(200, get(endpoint, "/p/beta/api/sessions/session-beta/messages", bearer = BETA_TOKEN))

            val created =
                post(endpoint, "/p/beta/api/sessions", """{"title":"Beta draft"}""", bearer = BETA_TOKEN)
            assertEquals(201, created.status)
            assertEquals(
                listOf("session-beta", "synthetic-created-session-1"),
                sessionIds(endpoint, "/p/beta/api/sessions", BETA_TOKEN),
            )
            assertEquals(listOf("session-default"), sessionIds(endpoint, "/api/sessions", DEFAULT_TOKEN))
        }
    }

    @Test
    fun named_profiles_serve_their_own_run_scripts() {
        withProfileGateway { endpoint ->
            val created =
                post(
                    endpoint,
                    "/p/beta/v1/runs",
                    """{"input":"Run beta","session_id":"session-beta"}""",
                    bearer = BETA_TOKEN,
                )
            assertEquals(202, created.status)
            assertTrue(created.body.contains("run-beta"))
            assertEquals(
                listOf("run.completed"),
                profileEventTypes(endpoint, "/p/beta/v1/runs/run-beta/events", BETA_TOKEN),
            )
            assertStatus(200, get(endpoint, "/p/beta/v1/runs/run-beta", bearer = BETA_TOKEN))
            assertStatus(404, get(endpoint, "/p/beta/v1/runs/run-default", bearer = BETA_TOKEN))
            val telemetry = fetchTelemetry(endpoint.resolve("/__fixture/telemetry"))
            assertEquals(
                1,
                telemetry.getValue("run_creates").jsonObject
                    .getValue("session-beta").jsonPrimitive.int,
            )
        }
    }

    @Test
    fun capabilities_stay_free_of_profile_metadata_on_both_routes() {
        withProfileGateway { endpoint ->
            val bare = Json.parseToJsonElement(bodyFor(endpoint, "/v1/capabilities", DEFAULT_TOKEN)).jsonObject
            val prefixed =
                Json.parseToJsonElement(bodyFor(endpoint, "/p/beta/v1/capabilities", BETA_TOKEN)).jsonObject
            assertEquals(CAPABILITY_KEYS, bare.keys)
            assertEquals(CAPABILITY_KEYS, prefixed.keys)
            assertFalse(bare.toString().contains("beta"))
            assertFalse(prefixed.toString().contains("beta"))
            assertEquals(bare, prefixed)
        }
    }

    @Test
    fun a_declared_model_catalog_is_served_under_the_profile_route_with_the_profile_key() {
        withProfileGateway(modelCatalog = true) { endpoint ->
            assertStatus(200, get(endpoint, "/api/models", bearer = DEFAULT_TOKEN))
            assertStatus(401, get(endpoint, "/p/beta/api/models", bearer = DEFAULT_TOKEN))
            val catalog = bodyFor(endpoint, "/p/beta/api/models", BETA_TOKEN)
            assertTrue(catalog.contains("hermes.api_server.run_models"))
        }
    }

    @Test
    fun the_profile_route_does_not_serve_a_model_catalog_the_scenario_does_not_declare() {
        withProfileGateway { endpoint ->
            assertStatus(404, get(endpoint, "/p/beta/api/models", bearer = BETA_TOKEN))
            assertStatus(404, get(endpoint, "/api/models", bearer = DEFAULT_TOKEN))
        }
    }

    @Test
    fun telemetry_records_the_full_prefixed_path_and_skips_probe_requests() {
        withProfileGateway { endpoint ->
            assertStatus(200, get(endpoint, "/p/beta/api/sessions", bearer = BETA_TOKEN))
            assertStatus(404, get(endpoint, "/p/unknown/v1/capabilities", bearer = BETA_TOKEN))
            assertEquals(200, getWithProbe(endpoint, "/p/beta/v1/capabilities", BETA_TOKEN))
            val telemetry = fetchTelemetry(endpoint.resolve("/__fixture/telemetry"))
            val requests =
                telemetry.getValue("requests").jsonArray.map { request ->
                    val fields = request.jsonObject
                    fields.getValue("method").jsonPrimitive.content to
                        fields.getValue("path").jsonPrimitive.content
                }
            assertTrue(
                "The prefixed request was not recorded: $requests",
                requests.contains("GET" to "/p/beta/api/sessions"),
            )
            assertTrue(
                "The unknown-profile request was not recorded with its full path: $requests",
                requests.contains("GET" to "/p/unknown/v1/capabilities"),
            )
            assertFalse(
                "A probe request was recorded: $requests",
                requests.any { (_, path) -> path == "/p/beta/v1/capabilities" },
            )
        }
    }

    @Test
    fun profile_responses_are_deterministic_across_two_starts() {
        assertEquals(responsesFromOneStart(), responsesFromOneStart())
    }

    private fun responsesFromOneStart(): List<String> =
        withProfileGateway { endpoint ->
            listOf(
                bodyFor(endpoint, "/p/beta/v1/capabilities", BETA_TOKEN),
                bodyFor(endpoint, "/p/beta/api/sessions", BETA_TOKEN),
                bodyFor(endpoint, "/v1/capabilities", DEFAULT_TOKEN),
                bodyFor(endpoint, "/api/sessions", DEFAULT_TOKEN),
            )
        }

    private fun <T> withProfileGateway(
        modelCatalog: Boolean = false,
        block: (URI) -> T,
    ): T {
        val file = profileScenarioFile(modelCatalog = modelCatalog)
        val scenario = JourneyScenarioParser.parse(file, pinnedDescriptor.provenance.value)
        val process = JourneyGatewayProcess.start(scenario.copy(port = freePort(), tls = false))
        try {
            return block(process.endpoint)
        } finally {
            process.stop()
        }
    }

    private fun profileScenarioFile(modelCatalog: Boolean): File {
        val revision = pinnedDescriptor.provenance.value
        val catalog =
            if (modelCatalog) {
                ""","model_catalog":{"default_model":"m1","models":[""" +
                    """{"id":"m1","display_name":"M1","provider":null}]}"""
            } else {
                ""
            }
        return tempScenario(
            """{"name":"profile-routing","hermes_revision":"$revision","port":18443,"tls":false,""" +
                """"capabilities":["sessions","session","session_create","session_messages","runs",""" +
                """"run_status","run_events"],"require_bearer_credential":"$DEFAULT_TOKEN",""" +
                """"sessions":[{"id":"session-default","title":"Default Session","preview":"Default preview",""" +
                """"pinned":false}],"runs":[{"run_id":"run-default","session_id":"session-default",""" +
                """"observation":[{"type":"run.completed"}],"final_status":"completed"}],""" +
                """"profiles":[{"name":"beta","served":true,"bearer_credential":"$BETA_TOKEN",""" +
                """"sessions":[{"id":"session-beta","title":"Beta Session","preview":"Beta preview",""" +
                """"pinned":false}],"runs":[{"run_id":"run-beta","session_id":"session-beta",""" +
                """"observation":[{"type":"run.completed"}],"final_status":"completed"}]},""" +
                """{"name":"gamma","served":true,"bearer_credential":"$GAMMA_TOKEN",""" +
                """"sessions":[{"id":"session-gamma","title":"Gamma Session","preview":"Gamma preview",""" +
                """"pinned":false}]},{"name":"background-sync","served":false,""" +
                """"bearer_credential":"$BACKGROUND_TOKEN"}]$catalog}""",
        )
    }

    private fun sessionIds(
        endpoint: URI,
        path: String,
        bearer: String,
    ): List<String> =
        Json.parseToJsonElement(bodyFor(endpoint, path, bearer)).jsonObject
            .getValue("data").jsonArray
            .map { session -> session.jsonObject.getValue("id").jsonPrimitive.content }

    private fun bodyFor(
        endpoint: URI,
        path: String,
        bearer: String,
    ): String {
        val response = get(endpoint, path, bearer)
        assertTrue("Expected 200 for $path but got $response", response.startsWith("status=200 body="))
        return response.substringAfter(" body=")
    }

    private fun profileEventTypes(
        endpoint: URI,
        path: String,
        bearer: String,
    ): List<String> {
        val connection = (endpoint.resolve(path).toURL().openConnection() as HttpURLConnection)
        connection.connectTimeout = 2_000
        connection.readTimeout = 5_000
        connection.requestMethod = "GET"
        connection.setRequestProperty("Authorization", "Bearer $bearer")
        return connection.inputStream.bufferedReader().lineSequence()
            .filter { line -> line.startsWith("data:") }
            .map { line ->
                Json.parseToJsonElement(line.removePrefix("data:").trim()).jsonObject
                    .getValue("event").jsonPrimitive.content
            }
            .toList()
    }

    private fun getWithProbe(
        endpoint: URI,
        path: String,
        bearer: String,
    ): Int {
        val connection = (endpoint.resolve(path).toURL().openConnection() as HttpURLConnection)
        connection.connectTimeout = 2_000
        connection.readTimeout = 5_000
        connection.requestMethod = "GET"
        connection.setRequestProperty("X-Journey-Probe", "profile-test")
        connection.setRequestProperty("Authorization", "Bearer $bearer")
        return connection.responseCode
    }

    private fun assertStatus(
        expected: Int,
        response: String,
    ) {
        assertTrue("Expected status $expected in: $response", response.startsWith("status=$expected "))
    }

    private companion object {
        const val DEFAULT_TOKEN = "synthetic-default-token"
        const val BETA_TOKEN = "synthetic-beta-token"
        const val GAMMA_TOKEN = "synthetic-gamma-token"
        const val BACKGROUND_TOKEN = "synthetic-background-token"
        val CAPABILITY_KEYS = setOf("object", "platform", "model", "auth", "features", "endpoints")
    }
}
