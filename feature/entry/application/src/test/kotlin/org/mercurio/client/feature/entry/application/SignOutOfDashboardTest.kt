package org.mercurio.client.feature.entry.application

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignOutOfDashboardTest {
    private val client = FakeDashboardAuthClientPort()
    private val sessionStore = FakeDashboardSessionStore()
    private val useCase = SignOutOfDashboard(client, sessionStore)

    @Test
    fun a_stored_session_is_revoked_on_the_dashboard_and_cleared_locally() {
        val session = dashboardSession()
        sessionStore.save("install-1", session)

        useCase.execute("install-1")

        val logout = client.logoutCalls.single()
        assertEquals("https://gateway.example", logout.dashboardOrigin)
        assertEquals(session, logout.session)
        assertNull(sessionStore.load("install-1"))
        assertEquals(listOf("install-1"), sessionStore.clearedKeys)
    }

    @Test
    fun a_failing_logout_still_clears_the_local_session() {
        sessionStore.save("install-1", dashboardSession())
        client.logoutFailure = IllegalStateException("synthetic transport failure")

        useCase.execute("install-1")

        assertNull(sessionStore.load("install-1"))
        assertEquals(listOf("install-1"), sessionStore.clearedKeys)
    }

    @Test
    fun without_a_session_no_logout_request_is_sent() {
        useCase.execute("install-1")

        assertTrue(client.logoutCalls.isEmpty())
        assertNull(sessionStore.load("install-1"))
    }

    @Test
    fun another_instances_session_is_never_touched() {
        val other = dashboardSession(dashboardOrigin = "https://other.example")
        sessionStore.save("install-2", other)
        sessionStore.save("install-1", dashboardSession())

        useCase.execute("install-1")

        assertEquals(other, sessionStore.load("install-2"))
    }
}
