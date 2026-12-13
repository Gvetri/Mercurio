package org.mercurio.client.feature.entry.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.reasoningStreamingEnabled
import org.mercurio.client.feature.entry.domain.runControl
import org.mercurio.client.feature.entry.domain.runsIdempotencyEnabled
import org.mercurio.client.feature.entry.domain.satisfies
import org.mercurio.client.feature.entry.domain.toolProgressEventsEnabled
import java.io.File

class GatewayCapabilitiesFeatureRowTest {
    private val repositoryRoot =
        File(
            requireNotNull(System.getProperty("fixture.repositoryRoot")) {
                "fixture.repositoryRoot must identify the repository root"
            },
        )
    private val contractsRoot = repositoryRoot.resolve("fixtures/mercurio/contracts")
    private val requiredEndpoints =
        PublicBetaGatewayCapabilityManifest.current.requiredEndpoints
            .entries
            .joinToString(",") { (name, endpoint) ->
                "\"$name\":{\"method\":\"${endpoint.method}\",\"path\":\"${endpoint.path}\"}"
            }

    private fun capabilitiesBody(
        features: String,
        endpoints: String = requiredEndpoints,
    ): GatewayHttpResponse {
        val body =
            """{"features":$features,"endpoints":{$endpoints}}"""
        return GatewayHttpResponse(statusCode = 200, body = body)
    }

    private fun discover(
        features: String,
        endpoints: String = requiredEndpoints,
    ) = DefaultGatewayClient(
        "https://gateway.example",
        "test-token",
        RecordingTransport(capabilitiesBody(features, endpoints)),
    ).discoverCapabilities()

    @Test
    fun an_advertised_runs_idempotency_object_row_enables_the_run_create_key() {
        val capabilities =
            discover(
                """{"runs_idempotency": {"supported": true, "durable": true, "retention_seconds": 86400}}""",
            )

        assertTrue(capabilities.runsIdempotencyEnabled())
    }

    @Test
    fun an_advertised_runs_idempotency_boolean_row_enables_the_run_create_key() {
        val capabilities = discover("""{"runs_idempotency": true}""")

        assertTrue(capabilities.runsIdempotencyEnabled())
    }

    @Test
    fun an_absent_runs_idempotency_row_keeps_the_key_disabled() {
        val capabilities = discover("""{"run_submission": true}""")

        assertFalse(capabilities.runsIdempotencyEnabled())
    }

    @Test
    fun a_runs_idempotency_row_that_reports_no_support_keeps_the_key_disabled() {
        val capabilities = discover("""{"runs_idempotency": {"supported": false, "durable": false}}""")

        assertFalse(capabilities.runsIdempotencyEnabled())

        val refused = discover("""{"runs_idempotency": false}""")
        assertFalse(refused.runsIdempotencyEnabled())
    }

    @Test
    fun an_unshaped_runs_idempotency_row_keeps_the_key_disabled() {
        val shaped = discover("""{"runs_idempotency": "yes"}""")
        assertFalse(shaped.runsIdempotencyEnabled())

        val array = discover("""{"runs_idempotency": []}""")
        assertFalse(array.runsIdempotencyEnabled())
    }

    @Test
    fun the_runs_idempotency_row_never_changes_the_connection_result() {
        val withRow = discover("""{"runs_idempotency": {"supported": true}}""")
        val withoutRow = discover("""{"run_submission": true}""")

        assertEquals(withRow.endpoints, withoutRow.endpoints)
        assertTrue(withRow.satisfies(PublicBetaGatewayCapabilityManifest.current))
        assertTrue(withoutRow.satisfies(PublicBetaGatewayCapabilityManifest.current))
    }

    @Test
    fun the_deployed_capability_fixture_advertises_both_reliable_send_rows_and_verifies() {
        val capabilities = discoverFixture("capabilities/captured-live.json")

        assertTrue(capabilities.runsIdempotencyEnabled())
        assertTrue(capabilities.runControl().unknownResolution)
        assertTrue(capabilities.satisfies(PublicBetaGatewayCapabilityManifest.current))
    }

    @Test
    fun the_absent_capability_fixture_keeps_both_reliable_send_rows_off_and_verifies() {
        val capabilities = discoverFixture("capabilities/success.json")

        assertFalse(capabilities.runsIdempotencyEnabled())
        assertFalse(capabilities.runControl().unknownResolution)
        assertTrue(capabilities.satisfies(PublicBetaGatewayCapabilityManifest.current))
    }

    @Test
    fun each_reliable_send_row_is_additive_optional_on_the_absent_fixture() {
        val keyOnly =
            discoverFixture("capabilities/success.json") { body ->
                body.withFeature("runs_idempotency", JsonPrimitive(true))
            }
        assertTrue(keyOnly.runsIdempotencyEnabled())
        assertFalse(keyOnly.runControl().unknownResolution)
        assertTrue(keyOnly.satisfies(PublicBetaGatewayCapabilityManifest.current))

        val resolutionOnly =
            discoverFixture("capabilities/success.json") { body ->
                body.withEndpoint("run_unknown_resolution", "POST", "/v1/runs/{run_id}/resolve-unknown")
            }
        assertFalse(resolutionOnly.runsIdempotencyEnabled())
        assertTrue(resolutionOnly.runControl().unknownResolution)
        assertTrue(resolutionOnly.satisfies(PublicBetaGatewayCapabilityManifest.current))
    }

    @Test
    fun a_mismatched_reliable_send_row_never_enables_its_surface_or_changes_the_connection() {
        val mismatched =
            discoverFixture("capabilities/captured-live.json") { body ->
                body
                    .withEndpoint("run_unknown_resolution", "GET", "/v1/runs/{run_id}/resolve-unknown")
                    .withFeature(
                        "runs_idempotency",
                        JsonObject(mapOf("supported" to JsonPrimitive(false))),
                    )
            }

        assertFalse(mismatched.runControl().unknownResolution)
        assertFalse(mismatched.runsIdempotencyEnabled())
        assertTrue(mismatched.satisfies(PublicBetaGatewayCapabilityManifest.current))
    }

    @Test
    fun an_advertised_tool_progress_events_row_enables_the_tool_rows() {
        val booleanRow = discover("""{"tool_progress_events": true}""")
        assertTrue(booleanRow.toolProgressEventsEnabled())

        val objectRow = discover("""{"tool_progress_events": {"supported": true, "retention_seconds": 60}}""")
        assertTrue(objectRow.toolProgressEventsEnabled())
    }

    @Test
    fun an_absent_or_refused_tool_progress_events_row_keeps_the_tool_rows_off() {
        assertFalse(discover("""{"run_submission": true}""").toolProgressEventsEnabled())
        assertFalse(discover("""{"tool_progress_events": false}""").toolProgressEventsEnabled())
        assertFalse(discover("""{"tool_progress_events": {"supported": false}}""").toolProgressEventsEnabled())
        assertFalse(discover("""{"tool_progress_events": "yes"}""").toolProgressEventsEnabled())
        assertFalse(discover("""{"tool_progress_events": []}""").toolProgressEventsEnabled())
    }

    @Test
    fun the_tool_progress_events_row_never_changes_the_connection_result() {
        val withRow = discover("""{"tool_progress_events": true}""")
        val withoutRow = discover("""{"run_submission": true}""")

        assertEquals(withRow.endpoints, withoutRow.endpoints)
        assertTrue(withRow.satisfies(PublicBetaGatewayCapabilityManifest.current))
        assertTrue(withoutRow.satisfies(PublicBetaGatewayCapabilityManifest.current))
        assertFalse(PublicBetaGatewayCapabilityManifest.current.requiredEndpoints.containsKey("tool_progress_events"))
    }

    @Test
    fun an_endpoint_row_named_after_a_capability_with_the_wrong_method_or_path_enables_nothing() {
        val mismatched =
            discover(
                """{"run_submission": true}""",
                requiredEndpoints +
                    ""","tool_progress_events":{"method":"POST","path":"/v1/tool-progress"}""" +
                    ""","reasoning_streaming":{"method":"GET","path":"/v1/reasoning"}""",
            )

        assertFalse(mismatched.toolProgressEventsEnabled())
        assertFalse(mismatched.reasoningStreamingEnabled())
        assertTrue(mismatched.satisfies(PublicBetaGatewayCapabilityManifest.current))
        assertTrue(discover("""{"run_submission": true}""").satisfies(PublicBetaGatewayCapabilityManifest.current))
    }

    @Test
    fun the_pinned_capability_fixture_advertises_the_tool_rows_and_verifies() {
        val capabilities = discoverFixture("capabilities/success.json")

        assertTrue(capabilities.toolProgressEventsEnabled())
        assertTrue(capabilities.satisfies(PublicBetaGatewayCapabilityManifest.current))
    }

    @Test
    fun an_advertised_reasoning_streaming_row_enables_the_reasoning_block() {
        val booleanRow = discover("""{"reasoning_streaming": true}""")
        assertTrue(booleanRow.reasoningStreamingEnabled())

        val objectRow = discover("""{"reasoning_streaming": {"supported": true, "max_preview_characters": 500}}""")
        assertTrue(objectRow.reasoningStreamingEnabled())
    }

    @Test
    fun an_absent_or_refused_reasoning_streaming_row_keeps_the_reasoning_block_off() {
        assertFalse(discover("""{"run_submission": true}""").reasoningStreamingEnabled())
        assertFalse(discover("""{"reasoning_streaming": false}""").reasoningStreamingEnabled())
        assertFalse(discover("""{"reasoning_streaming": {"supported": false}}""").reasoningStreamingEnabled())
        assertFalse(discover("""{"reasoning_streaming": "yes"}""").reasoningStreamingEnabled())
        assertFalse(discover("""{"reasoning_streaming": []}""").reasoningStreamingEnabled())
    }

    @Test
    fun the_reasoning_streaming_row_never_changes_the_connection_result() {
        val withRow = discover("""{"reasoning_streaming": true}""")
        val withoutRow = discover("""{"run_submission": true}""")

        assertEquals(withRow.endpoints, withoutRow.endpoints)
        assertTrue(withRow.satisfies(PublicBetaGatewayCapabilityManifest.current))
        assertTrue(withoutRow.satisfies(PublicBetaGatewayCapabilityManifest.current))
        assertFalse(PublicBetaGatewayCapabilityManifest.current.requiredEndpoints.containsKey("reasoning_streaming"))
    }

    private fun discoverFixture(
        path: String,
        mutate: (JsonObject) -> JsonObject = { it },
    ): GatewayCapabilities {
        val root = Json.parseToJsonElement(contractsRoot.resolve(path).readText()).jsonObject
        val body = root.getValue("response").jsonObject.getValue("body").jsonObject
        return DefaultGatewayClient(
            "https://gateway.example",
            "test-token",
            RecordingTransport(GatewayHttpResponse(statusCode = 200, body = mutate(body).toString())),
        ).discoverCapabilities()
    }

    private fun JsonObject.withFeature(
        name: String,
        value: JsonElement,
    ): JsonObject {
        val features = this["features"]?.jsonObject ?: JsonObject(emptyMap())
        return JsonObject(this + ("features" to JsonObject(features + (name to value))))
    }

    private fun JsonObject.withEndpoint(
        name: String,
        method: String,
        path: String,
    ): JsonObject {
        val endpoints = getValue("endpoints").jsonObject
        val row = JsonObject(mapOf("method" to JsonPrimitive(method), "path" to JsonPrimitive(path)))
        return JsonObject(this + ("endpoints" to JsonObject(endpoints + (name to row))))
    }

    private class RecordingTransport(
        private val response: GatewayHttpResponse,
    ) : GatewayTransport {
        override fun execute(request: GatewayHttpRequest): GatewayHttpResponse = response

        override fun openEventStream(request: GatewayHttpRequest): GatewayEventStream =
            error("Capability discovery never opens an event stream.")
    }
}
