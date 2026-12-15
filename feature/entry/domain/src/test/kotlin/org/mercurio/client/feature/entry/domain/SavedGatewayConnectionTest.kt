package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedGatewayConnectionTest {
    @Test
    fun derives_the_machine_label_from_the_api_origin_authority() {
        assertEquals("gateway.example", SavedGatewayConnection.machineLabelFor("https://gateway.example/profile"))
        assertEquals("gateway.example", SavedGatewayConnection.machineLabelFor("https://gateway.example"))
        assertEquals("10.0.2.2:18443", SavedGatewayConnection.machineLabelFor("https://10.0.2.2:18443"))
    }

    @Test
    fun defaults_to_the_default_profile_without_a_dashboard_or_credential() {
        val connection = connection()

        assertEquals("default", connection.profileName)
        assertNull(connection.dashboardOrigin)
        assertNull(connection.credential)
        assertNull(connection.lastVerifiedAtMillis)
    }

    @Test
    fun carries_a_named_profile_dashboard_origin_credential_and_last_verified_time() {
        val connection =
            connection(
                dashboardOrigin = "https://dashboard.example",
                profileName = "records-dev",
                credential = "token",
            ).copy(lastVerifiedAtMillis = 1_700_000_000_000L)

        assertEquals("https://dashboard.example", connection.dashboardOrigin)
        assertEquals("records-dev", connection.profileName)
        assertEquals("token", connection.credential)
        assertEquals(1_700_000_000_000L, connection.lastVerifiedAtMillis)
    }

    @Test
    fun rejects_incomplete_or_unnormalized_records() {
        assertInvalid { connection(machineLabel = " ") }
        assertInvalid { connection(apiOrigin = "http://gateway.example") }
        assertInvalid { connection(apiOrigin = "https://gateway.example/") }
        assertInvalid { connection(apiOrigin = "https:///path") }
        assertInvalid { connection(dashboardOrigin = "http://dashboard.example") }
        assertInvalid { connection(dashboardOrigin = "https://dashboard.example/") }
        assertInvalid { connection(dashboardOrigin = " ") }
        assertInvalid { connection(profileName = " ") }
        assertInvalid { connection(credential = " ") }
    }

    private fun connection(
        machineLabel: String = "gateway.example",
        apiOrigin: String = "https://gateway.example/profile",
        dashboardOrigin: String? = null,
        profileName: String = SavedGatewayConnection.DEFAULT_PROFILE_NAME,
        credential: String? = null,
    ): SavedGatewayConnection =
        SavedGatewayConnection(
            id = ConnectionId.forConnection(apiOrigin, profileName),
            machineLabel = machineLabel,
            instance = InstanceIdentity(origin = apiOrigin),
            apiOrigin = apiOrigin,
            dashboardOrigin = dashboardOrigin,
            profileName = profileName,
            credential = credential,
        )

    private fun assertInvalid(block: () -> Unit) {
        try {
            block()
        } catch (_: IllegalArgumentException) {
            return
        }
        throw AssertionError("Expected IllegalArgumentException")
    }
}
