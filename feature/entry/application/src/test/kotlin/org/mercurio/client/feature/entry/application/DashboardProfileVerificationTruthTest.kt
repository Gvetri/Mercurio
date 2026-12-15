package org.mercurio.client.feature.entry.application

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.mercurio.client.feature.entry.domain.DashboardProfileAvailability
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException

class DashboardProfileVerificationTruthTest {
    @Test
    fun a_stale_list_reporting_a_profile_not_running_does_not_block_a_successful_verification() {
        val stale = DashboardProfile(name = "records-dev", gatewayRunning = false)
        assertEquals(
            DashboardProfileAvailability.NOT_RUNNING,
            stale.availabilityFor(DashboardGatewayMode.MULTIPLEX, instanceGatewayRunning = false),
        )
        val existing = savedConnection(profileName = "records-dev", credential = "profile-token")
        val repository = FakeSavedConnectionRepository(existing)
        var receivedEndpoint: String? = null
        val verifier =
            VerifySavedGatewayConnection(repository, clock = { REVERIFIED_AT_MILLIS }) { endpoint, _ ->
                receivedEndpoint = endpoint
                manifestCapabilities()
            }

        verifier.execute(existing)

        assertEquals("https://gateway.example/p/records-dev", receivedEndpoint)
        assertEquals(REVERIFIED_AT_MILLIS, repository.activeConnection()?.lastVerifiedAtMillis)
        assertTrue(repository.saved.isNotEmpty())
    }

    @Test
    fun a_stale_list_reporting_a_profile_running_does_not_hide_an_unserved_profile() {
        val stale = DashboardProfile(name = "ghost", gatewayRunning = true)
        assertEquals(
            DashboardProfileAvailability.RUNNING,
            stale.availabilityFor(DashboardGatewayMode.MULTIPLEX, instanceGatewayRunning = true),
        )
        val existing = savedConnection(profileName = "ghost", credential = "profile-token")
        val repository = FakeSavedConnectionRepository(existing)
        val verifier =
            VerifySavedGatewayConnection(repository) { _, _ ->
                throw GatewayException(GatewayErrorCategory.PROFILE_NOT_SERVED)
            }

        val error = captureFailure { verifier.execute(existing) }

        assertEquals(GatewayErrorCategory.PROFILE_NOT_SERVED, error.category)
        assertTrue(repository.saved.isEmpty())
        assertEquals(existing, repository.activeConnection())
    }

    @Test
    fun a_stale_list_reporting_a_profile_running_still_reports_a_rejected_key_as_authentication_failed() {
        val stale = DashboardProfile(name = "records-dev", gatewayRunning = true)
        assertEquals(
            DashboardProfileAvailability.RUNNING,
            stale.availabilityFor(DashboardGatewayMode.MULTIPLEX, instanceGatewayRunning = true),
        )
        val existing = savedConnection(profileName = "records-dev", credential = "profile-token")
        val repository = FakeSavedConnectionRepository(existing)
        val verifier =
            VerifySavedGatewayConnection(repository) { _, _ ->
                throw GatewayException(GatewayErrorCategory.AUTHENTICATION_FAILED)
            }

        val error = captureFailure { verifier.execute(existing) }

        assertEquals(GatewayErrorCategory.AUTHENTICATION_FAILED, error.category)
        assertTrue(repository.saved.isEmpty())
        assertEquals(existing, repository.activeConnection())
    }

    @Test
    fun a_direct_attempt_on_a_no_endpoint_profile_without_discovery_reports_profile_not_served() {
        val profile = DashboardProfile(name = "background-sync", gatewayRunning = false)
        assertEquals(
            DashboardProfileAvailability.NO_API_ENDPOINT,
            profile.availabilityFor(DashboardGatewayMode.MULTIPLEX, instanceGatewayRunning = true),
        )
        val repository = FakeSavedConnectionRepository()
        val verifier =
            VerifySavedGatewayConnection(repository) { _, _ ->
                throw GatewayException(GatewayErrorCategory.PROFILE_NOT_SERVED)
            }
        val add = AddSavedGatewayConnection(repository, verifier)

        val error =
            captureFailure {
                add.execute(
                    AddSavedGatewayConnectionRequest(
                        endpoint = "https://gateway.example",
                        profileName = "background-sync",
                        machineLabel = "",
                        bearerCredential = "background-token",
                    ),
                )
            }

        assertEquals(GatewayErrorCategory.PROFILE_NOT_SERVED, error.category)
        assertTrue(repository.saved.isEmpty())
        assertNull(repository.activeConnection())
    }

    private fun captureFailure(block: () -> Unit): GatewayException {
        try {
            block()
        } catch (error: GatewayException) {
            return error
        }
        throw AssertionError("Expected GatewayException")
    }
}
