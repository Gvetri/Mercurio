package org.mercurio.client.feature.entry.application

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.DashboardProfilesResult

class LoadDashboardProfilesTest {
    private val client = FakeDashboardAuthClientPort()
    private val sessionStore = FakeDashboardSessionStore()
    private val useCase = LoadDashboardProfiles(client, sessionStore)

    @Test
    fun without_a_stored_session_the_result_is_not_signed_in_and_no_request_is_sent() {
        val result = useCase.execute("install-1")

        assertEquals(LoadDashboardProfilesResult.NotSignedIn, result)
        assertTrue(client.profileCalls.isEmpty())
    }

    @Test
    fun a_stored_session_loads_the_profiles_with_its_own_origin_and_access_token() {
        sessionStore.save("install-1", dashboardSession(accessToken = "stored-access"))
        client.profilesResult = DashboardProfilesResult.Loaded(dashboardProfiles())

        val result = useCase.execute("install-1")

        assertEquals(LoadDashboardProfilesResult.Loaded(dashboardProfiles()), result)
        val call = client.profileCalls.single()
        assertEquals("https://gateway.example", call.dashboardOrigin)
        assertEquals("stored-access", call.accessToken)
        assertTrue(sessionStore.clearedKeys.isEmpty())
    }

    @Test
    fun a_session_expired_answer_clears_the_stored_session_and_reports_expired() {
        sessionStore.save("install-1", dashboardSession())
        client.profilesResult = DashboardProfilesResult.SessionExpired

        val result = useCase.execute("install-1")

        assertEquals(LoadDashboardProfilesResult.Expired, result)
        assertNull(sessionStore.load("install-1"))
        assertEquals(listOf("install-1"), sessionStore.clearedKeys)
    }

    @Test
    fun an_unavailable_answer_keeps_the_stored_session_and_reports_unavailable() {
        val session = dashboardSession()
        sessionStore.save("install-1", session)
        client.profilesResult = DashboardProfilesResult.Unavailable

        val result = useCase.execute("install-1")

        assertEquals(LoadDashboardProfilesResult.Unavailable, result)
        assertEquals(session, sessionStore.load("install-1"))
        assertTrue(sessionStore.clearedKeys.isEmpty())
    }

    @Test
    fun another_instances_session_is_never_touched() {
        val otherSession = dashboardSession(dashboardOrigin = "https://other.example")
        sessionStore.save("install-2", otherSession)
        client.profilesResult = DashboardProfilesResult.Loaded(dashboardProfiles())

        useCase.execute("install-1")

        assertEquals(otherSession, sessionStore.load("install-2"))
        assertTrue(client.profileCalls.isEmpty())
    }
}
