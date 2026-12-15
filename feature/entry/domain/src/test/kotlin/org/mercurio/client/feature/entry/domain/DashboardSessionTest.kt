package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardSessionTest {
    @Test
    fun a_complete_https_session_is_accepted() {
        val session = session()

        assertEquals("access-token-1", session.accessToken)
        assertEquals("refresh-token-1", session.refreshToken)
        assertEquals(1_893_456_000L, session.expiresAtEpochSeconds)
        assertEquals("synthetic", session.provider)
        assertEquals("synthetic-user", session.userId)
        assertEquals("https://gateway.example", session.dashboardOrigin)
    }

    @Test
    fun a_loopback_http_origin_is_accepted() {
        val session = session(dashboardOrigin = "http://127.0.0.1:43123")

        assertEquals("http://127.0.0.1:43123", session.dashboardOrigin)
    }

    @Test
    fun a_non_https_hosted_origin_is_rejected() {
        assertRejected { session(dashboardOrigin = "http://gateway.example") }
    }

    @Test
    fun an_origin_with_a_trailing_slash_is_rejected() {
        assertRejected { session(dashboardOrigin = "https://gateway.example/") }
    }

    @Test
    fun an_origin_without_a_host_is_rejected() {
        assertRejected { session(dashboardOrigin = "https://") }
        assertRejected { session(dashboardOrigin = "https:///path") }
    }

    @Test
    fun a_blank_access_token_is_rejected() {
        assertRejected { session(accessToken = " ") }
    }

    @Test
    fun a_blank_refresh_token_is_rejected() {
        assertRejected { session(refreshToken = "") }
    }

    @Test
    fun a_non_positive_expiry_is_rejected() {
        assertRejected { DashboardSession("access-token-1", "refresh-token-1", 0L, "synthetic", "user", ORIGIN) }
        assertRejected { DashboardSession("access-token-1", "refresh-token-1", -1L, "synthetic", "user", ORIGIN) }
    }

    @Test
    fun a_blank_provider_is_rejected() {
        assertRejected { DashboardSession("access-token-1", "refresh-token-1", 1_893_456_000L, " ", "user", ORIGIN) }
    }

    @Test
    fun a_blank_user_id_is_rejected() {
        assertRejected {
            DashboardSession("access-token-1", "refresh-token-1", 1_893_456_000L, "synthetic", "", ORIGIN)
        }
    }

    private fun assertRejected(block: () -> DashboardSession) {
        assertTrue(runCatching(block).isFailure)
    }

    private fun session(
        dashboardOrigin: String = ORIGIN,
        accessToken: String = "access-token-1",
        refreshToken: String = "refresh-token-1",
    ): DashboardSession =
        DashboardSession(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAtEpochSeconds = 1_893_456_000L,
            provider = "synthetic",
            userId = "synthetic-user",
            dashboardOrigin = dashboardOrigin,
        )

    private companion object {
        const val ORIGIN = "https://gateway.example"
    }
}
