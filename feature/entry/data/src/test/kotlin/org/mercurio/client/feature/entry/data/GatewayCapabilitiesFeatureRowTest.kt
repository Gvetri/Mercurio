package org.mercurio.client.feature.entry.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.runsIdempotencyEnabled
import org.mercurio.client.feature.entry.domain.satisfies

class GatewayCapabilitiesFeatureRowTest {
    private val requiredEndpoints =
        PublicBetaGatewayCapabilityManifest.current.requiredEndpoints
            .entries
            .joinToString(",") { (name, endpoint) ->
                "\"$name\":{\"method\":\"${endpoint.method}\",\"path\":\"${endpoint.path}\"}"
            }

    private fun capabilitiesBody(features: String): GatewayHttpResponse {
        val body =
            """{"features":$features,"endpoints":{$requiredEndpoints}}"""
        return GatewayHttpResponse(statusCode = 200, body = body)
    }

    private fun discover(features: String) =
        DefaultGatewayClient(
            "https://gateway.example",
            "test-token",
            RecordingTransport(capabilitiesBody(features)),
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

    private class RecordingTransport(
        private val response: GatewayHttpResponse,
    ) : GatewayTransport {
        override fun execute(request: GatewayHttpRequest): GatewayHttpResponse = response

        override fun openEventStream(request: GatewayHttpRequest): GatewayEventStream =
            error("Capability discovery never opens an event stream.")
    }
}
