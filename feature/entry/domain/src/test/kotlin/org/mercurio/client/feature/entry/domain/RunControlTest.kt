package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RunControlTest {
    @Test
    fun every_run_control_row_is_absent_when_the_table_advertises_none() {
        val capabilities = GatewayCapabilities(PublicBetaGatewayCapabilityManifest.current.requiredEndpoints)
        val control = capabilities.runControlCapabilities()

        assertFalse(control.stop)
        assertFalse(control.approval)
        assertFalse(control.clarify)
        assertEquals(RunControlCapabilities.unavailable, control)
    }

    @Test
    fun every_run_control_row_follows_its_own_advertised_endpoint() {
        val capabilities =
            GatewayCapabilities(
                PublicBetaGatewayCapabilityManifest.current.requiredEndpoints +
                    mapOf(
                        RUN_STOP_ENDPOINT to GatewayEndpoint("POST", "/v1/runs/{run_id}/stop"),
                        RUN_APPROVAL_ENDPOINT to GatewayEndpoint("POST", "/v1/runs/{run_id}/approval"),
                    ),
            )

        val control = capabilities.runControlCapabilities()

        assertTrue(control.stop)
        assertTrue(control.approval)
        assertFalse(control.clarify)
    }

    @Test
    fun a_row_with_a_wrong_method_or_path_does_not_enable_the_control() {
        val capabilities =
            GatewayCapabilities(
                PublicBetaGatewayCapabilityManifest.current.requiredEndpoints +
                    mapOf(
                        RUN_STOP_ENDPOINT to GatewayEndpoint("GET", RUN_STOP_PATH),
                        RUN_APPROVAL_ENDPOINT to GatewayEndpoint("POST", "/v1/runs/{run_id}/approve"),
                    ),
            )

        val control = capabilities.runControlCapabilities()

        assertFalse(control.stop)
        assertFalse(control.approval)
    }

    @Test
    fun a_run_without_pending_controls_keeps_an_empty_list() {
        val run = Run(RunId("run-1"), SessionId("session-1"), "running")

        assertTrue(run.pendingControls.isEmpty())
    }

    @Test
    fun the_stopping_status_is_not_terminal() {
        val run = Run(RunId("run-1"), SessionId("session-1"), "stopping")

        assertTrue(run.isActive())
        assertFalse(run.toRunPresentationState().isTerminal())
    }
}
