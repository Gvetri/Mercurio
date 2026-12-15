package org.mercurio.client.feature.entry.application

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardAuthorizationResult
import org.mercurio.client.feature.entry.domain.DashboardProfilesResult
import org.mercurio.client.feature.entry.domain.DashboardTokenExchangeResult
import org.mercurio.client.feature.entry.domain.InstanceIdentity

class SignInToDashboardTest {
    private val authorizationPort =
        FakeDashboardAuthorizationPort(
            DashboardAuthorizationResult.Authorized(code = "synthetic-code", state = DETERMINISTIC_STATE),
        )
    private val client = FakeDashboardAuthClientPort()
    private val sessionStore = FakeDashboardSessionStore()
    private val useCase =
        SignInToDashboard(
            authorizationPort = authorizationPort,
            authClient = client,
            sessionStore = sessionStore,
            pkceGenerator = deterministicPkceGenerator(),
        )

    @Test
    fun a_complete_sign_in_exchanges_the_code_stores_the_session_and_returns_the_profiles() =
        runTest {
            val session = dashboardSession()
            client.exchangeResult = DashboardTokenExchangeResult.Authenticated(session)
            client.profilesResult = DashboardProfilesResult.Loaded(dashboardProfiles())

            val result =
                useCase.execute(
                    SignInToDashboardRequest(
                        instance = InstanceIdentity(installId = "install-1", origin = ORIGIN),
                        dashboardOrigin = ORIGIN,
                        authFlows = setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE),
                    ),
                )

            assertEquals(DashboardSignInResult.SignedIn(dashboardProfiles()), result)
            val request = authorizationPort.requests.single()
            assertEquals(ORIGIN, request.dashboardOrigin)
            assertEquals(DETERMINISTIC_CHALLENGE, request.codeChallenge)
            assertEquals("S256", request.codeChallengeMethod)
            assertEquals(DETERMINISTIC_STATE, request.state)
            val exchange = client.exchangeCalls.single()
            assertEquals(ORIGIN, exchange.dashboardOrigin)
            assertEquals("synthetic-code", exchange.code)
            assertEquals(DETERMINISTIC_VERIFIER, exchange.codeVerifier)
            assertEquals(session, sessionStore.load("install-1"))
            assertNull(sessionStore.load(ORIGIN))
            val profileCall = client.profileCalls.single()
            assertEquals(ORIGIN, profileCall.dashboardOrigin)
            assertEquals("synthetic-dashboard-access", profileCall.accessToken)
        }

    @Test
    fun without_an_install_id_the_session_is_stored_under_the_origin_key() =
        runTest {
            val session = dashboardSession()
            client.exchangeResult = DashboardTokenExchangeResult.Authenticated(session)
            client.profilesResult = DashboardProfilesResult.Loaded(dashboardProfiles())

            useCase.execute(
                SignInToDashboardRequest(
                    instance = InstanceIdentity(origin = ORIGIN),
                    dashboardOrigin = ORIGIN,
                    authFlows = setOf(DashboardAuthFlow.NATIVE_PKCE),
                ),
            )

            assertEquals(session, sessionStore.load(ORIGIN))
        }

    @Test
    fun without_native_pkce_the_sign_in_fails_before_the_browser_opens() =
        runTest {
            val result =
                useCase.execute(
                    SignInToDashboardRequest(
                        instance = InstanceIdentity(installId = "install-1", origin = ORIGIN),
                        dashboardOrigin = ORIGIN,
                        authFlows = setOf(DashboardAuthFlow.COOKIE),
                    ),
                )

            assertEquals(DashboardSignInResult.Failed, result)
            assertTrue(authorizationPort.requests.isEmpty())
            assertTrue(client.exchangeCalls.isEmpty())
        }

    @Test
    fun a_returned_state_that_differs_from_the_sent_state_fails_closed() =
        runTest {
            authorizationPort.result =
                DashboardAuthorizationResult.Authorized(code = "synthetic-code", state = "another-state")

            val result = signIn()

            assertEquals(DashboardSignInResult.Failed, result)
            assertTrue(client.exchangeCalls.isEmpty())
            assertNull(sessionStore.load("install-1"))
        }

    @Test
    fun a_blank_returned_code_fails_closed() =
        runTest {
            authorizationPort.result =
                DashboardAuthorizationResult.Authorized(code = " ", state = DETERMINISTIC_STATE)

            val result = signIn()

            assertEquals(DashboardSignInResult.Failed, result)
            assertTrue(client.exchangeCalls.isEmpty())
            assertNull(sessionStore.load("install-1"))
        }

    @Test
    fun a_cancelled_authorization_returns_cancelled_without_exchanging_the_code() =
        runTest {
            authorizationPort.result = DashboardAuthorizationResult.Cancelled

            val result = signIn()

            assertEquals(DashboardSignInResult.Cancelled, result)
            assertTrue(client.exchangeCalls.isEmpty())
            assertNull(sessionStore.load("install-1"))
        }

    @Test
    fun a_failed_authorization_returns_failed_without_exchanging_the_code() =
        runTest {
            authorizationPort.result = DashboardAuthorizationResult.Failed

            val result = signIn()

            assertEquals(DashboardSignInResult.Failed, result)
            assertTrue(client.exchangeCalls.isEmpty())
            assertNull(sessionStore.load("install-1"))
        }

    @Test
    fun a_failed_token_exchange_returns_failed_without_storing_a_session() =
        runTest {
            client.exchangeResult = DashboardTokenExchangeResult.Failed

            val result = signIn()

            assertEquals(DashboardSignInResult.Failed, result)
            assertNull(sessionStore.load("install-1"))
            assertTrue(client.profileCalls.isEmpty())
        }

    @Test
    fun an_expired_session_right_after_sign_in_clears_the_stored_session() =
        runTest {
            client.exchangeResult = DashboardTokenExchangeResult.Authenticated(dashboardSession())
            client.profilesResult = DashboardProfilesResult.SessionExpired

            val result = signIn()

            assertEquals(DashboardSignInResult.Failed, result)
            assertNull(sessionStore.load("install-1"))
            assertEquals(listOf("install-1"), sessionStore.clearedKeys)
        }

    @Test
    fun an_unavailable_profile_list_keeps_the_session_and_reports_signed_in_without_profiles() =
        runTest {
            val session = dashboardSession()
            client.exchangeResult = DashboardTokenExchangeResult.Authenticated(session)
            client.profilesResult = DashboardProfilesResult.Unavailable

            val result = signIn()

            assertEquals(DashboardSignInResult.SignedIn(emptyList()), result)
            assertEquals(session, sessionStore.load("install-1"))
        }

    private suspend fun signIn(): DashboardSignInResult =
        useCase.execute(
            SignInToDashboardRequest(
                instance = InstanceIdentity(installId = "install-1", origin = ORIGIN),
                dashboardOrigin = ORIGIN,
                authFlows = setOf(DashboardAuthFlow.NATIVE_PKCE),
            ),
        )

    private companion object {
        const val ORIGIN = "https://gateway.example"
    }
}
