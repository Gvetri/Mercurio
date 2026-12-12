package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RunControlAvailabilityTest {
    @Test
    fun no_optional_row_leaves_every_control_off() {
        val capabilities = GatewayCapabilities(PublicBetaGatewayCapabilityManifest.current.requiredEndpoints)

        assertEquals(RunControlAvailability.NONE, capabilities.runControl())
    }

    @Test
    fun each_advertised_row_enables_only_its_own_control() {
        val capabilities =
            GatewayCapabilities(
                PublicBetaGatewayCapabilityManifest.current.requiredEndpoints +
                    mapOf(
                        "run_stop" to GatewayEndpoint("POST", "/v1/runs/{run_id}/stop"),
                    ),
            )

        val availability = capabilities.runControl()

        assertTrue(availability.stop)
        assertFalse(availability.approval)
        assertFalse(availability.clarify)
    }

    @Test
    fun a_mismatched_method_or_path_does_not_enable_the_control() {
        val capabilities =
            GatewayCapabilities(
                PublicBetaGatewayCapabilityManifest.current.requiredEndpoints +
                    mapOf(
                        "run_stop" to GatewayEndpoint("GET", "/v1/runs/{run_id}/stop"),
                        "run_approval" to GatewayEndpoint("POST", "/v1/runs/{run_id}/approve"),
                        "run_clarify" to GatewayEndpoint("POST", "/v1/runs/{run_id}/clarify"),
                    ),
            )

        val availability = capabilities.runControl()

        assertFalse(availability.stop)
        assertFalse(availability.approval)
        assertTrue(availability.clarify)
    }

    @Test
    fun the_advertised_resolution_row_enables_only_the_resolution_surface() {
        val capabilities =
            GatewayCapabilities(
                PublicBetaGatewayCapabilityManifest.current.requiredEndpoints +
                    mapOf(
                        "run_unknown_resolution" to GatewayEndpoint("POST", "/v1/runs/{run_id}/resolve-unknown"),
                    ),
            )

        val availability = capabilities.runControl()

        assertTrue(availability.unknownResolution)
        assertFalse(availability.stop)
        assertFalse(availability.approval)
        assertFalse(availability.clarify)
        assertFalse(availability.steer)
    }

    @Test
    fun a_mismatched_resolution_row_does_not_enable_the_resolution_surface() {
        val capabilities =
            GatewayCapabilities(
                PublicBetaGatewayCapabilityManifest.current.requiredEndpoints +
                    mapOf(
                        "run_unknown_resolution" to GatewayEndpoint("POST", "/v1/runs/{run_id}/resolve"),
                    ),
            )

        assertFalse(capabilities.runControl().unknownResolution)
    }
}
