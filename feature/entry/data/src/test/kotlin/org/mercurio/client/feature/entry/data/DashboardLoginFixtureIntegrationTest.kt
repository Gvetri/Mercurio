package org.mercurio.client.feature.entry.data

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.application.DashboardSignInResult
import org.mercurio.client.feature.entry.application.LoadDashboardProfiles
import org.mercurio.client.feature.entry.application.LoadDashboardProfilesResult
import org.mercurio.client.feature.entry.application.SignInToDashboard
import org.mercurio.client.feature.entry.application.SignInToDashboardRequest
import org.mercurio.client.feature.entry.application.SignOutOfDashboard
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.DashboardProfileAvailability
import org.mercurio.client.feature.entry.domain.DashboardProfilesResult
import org.mercurio.client.feature.entry.domain.InstanceIdentity

class DashboardLoginFixtureIntegrationTest {
    @Test
    fun the_native_pkce_flow_signs_in_stores_the_session_and_reads_the_profiles() =
        withDashboardFixture { process ->
            val origin = process.endpoint.toString()
            val authorizeUrls = mutableListOf<String>()
            val client = HttpDashboardAuthClient(OkHttpGatewayTransport(OkHttpClient()))
            val sessionStore = InMemoryDashboardSessionStore()
            val instance = InstanceIdentity(installId = DASHBOARD_FIXTURE_INSTALL_ID, origin = origin)

            val result =
                runDashboardSignIn(
                    SignInToDashboard(
                        authorizationPort =
                            LoopbackDashboardAuthorizationPort(syntheticBrowser(authorizeUrls)),
                        authClient = client,
                        sessionStore = sessionStore,
                    ),
                    SignInToDashboardRequest(
                        instance = instance,
                        dashboardOrigin = origin,
                        authFlows = setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE),
                    ),
                )

            assertEquals(DashboardSignInResult.SignedIn(expectedDashboardProfiles()), result)
            val authorizeUrl = authorizeUrls.single()
            assertTrue(authorizeUrl.startsWith("$origin/auth/native/authorize?"))
            assertTrue(
                Regex(
                    """redirect_uri=http%3A%2F%2F127\.0\.0\.1%3A\d+%2Fcallback""" +
                        """&code_challenge=[A-Za-z0-9_-]{43}&code_challenge_method=S256&state=[A-Za-z0-9_-]+""",
                ).containsMatchIn(authorizeUrl),
            )
            assertFalse(authorizeUrl.contains("mercurio:"))
            val session = requireNotNull(sessionStore.load(DASHBOARD_FIXTURE_INSTALL_ID))
            assertEquals(origin, session.dashboardOrigin)
            assertEquals("synthetic", session.provider)
            assertEquals("synthetic-user", session.userId)
            assertTrue(session.accessToken.isNotBlank())
            assertTrue(session.refreshToken.isNotBlank())
            assertEquals(
                LoadDashboardProfilesResult.Loaded(expectedDashboardProfiles()),
                LoadDashboardProfiles(client, sessionStore).execute(DASHBOARD_FIXTURE_INSTALL_ID),
            )
        }

    @Test
    fun an_expired_session_clears_and_a_re_login_restores_profiles_without_touching_the_active_connection() =
        withDashboardFixture { process ->
            val origin = process.endpoint.toString()
            val client = HttpDashboardAuthClient(OkHttpGatewayTransport(OkHttpClient()))
            val sessionStore = InMemoryDashboardSessionStore()
            val repository = storedConnectionRepository()
            val connection = savedGatewayConnection("https://gateway.example", GATEWAY_API_KEY)
            repository.save(connection)
            val activeBefore = requireNotNull(repository.activeConnection())
            val instance = InstanceIdentity(installId = DASHBOARD_FIXTURE_INSTALL_ID, origin = origin)
            val request =
                SignInToDashboardRequest(
                    instance = instance,
                    dashboardOrigin = origin,
                    authFlows = setOf(DashboardAuthFlow.NATIVE_PKCE),
                )
            val loader = LoadDashboardProfiles(client, sessionStore)

            val firstSignIn =
                runDashboardSignIn(
                    SignInToDashboard(
                        authorizationPort = LoopbackDashboardAuthorizationPort(syntheticBrowser(mutableListOf())),
                        authClient = client,
                        sessionStore = sessionStore,
                    ),
                    request,
                )
            assertEquals(DashboardSignInResult.SignedIn(expectedDashboardProfiles()), firstSignIn)
            val firstSession = requireNotNull(sessionStore.load(DASHBOARD_FIXTURE_INSTALL_ID))
            assertEquals(
                LoadDashboardProfilesResult.Loaded(expectedDashboardProfiles()),
                loader.execute(DASHBOARD_FIXTURE_INSTALL_ID),
            )

            expireDashboardSessions(origin)

            assertEquals(LoadDashboardProfilesResult.Expired, loader.execute(DASHBOARD_FIXTURE_INSTALL_ID))
            assertNull(sessionStore.load(DASHBOARD_FIXTURE_INSTALL_ID))
            assertEquals(activeBefore, repository.activeConnection())

            val secondSignIn =
                runDashboardSignIn(
                    SignInToDashboard(
                        authorizationPort = LoopbackDashboardAuthorizationPort(syntheticBrowser(mutableListOf())),
                        authClient = client,
                        sessionStore = sessionStore,
                    ),
                    request,
                )
            assertEquals(DashboardSignInResult.SignedIn(expectedDashboardProfiles()), secondSignIn)
            val secondSession = requireNotNull(sessionStore.load(DASHBOARD_FIXTURE_INSTALL_ID))
            assertNotEquals(firstSession.accessToken, secondSession.accessToken)
            assertEquals(
                LoadDashboardProfilesResult.Loaded(expectedDashboardProfiles()),
                loader.execute(DASHBOARD_FIXTURE_INSTALL_ID),
            )
            assertEquals(activeBefore, repository.activeConnection())
            assertEquals(connection.id, repository.activeConnection()?.id)
            assertEquals(GATEWAY_API_KEY, repository.activeConnection()?.credential)
            assertEquals("default", repository.activeConnection()?.profileName)

            SignOutOfDashboard(client, sessionStore).execute(DASHBOARD_FIXTURE_INSTALL_ID)

            assertNull(sessionStore.load(DASHBOARD_FIXTURE_INSTALL_ID))
            assertEquals(
                DashboardProfilesResult.SessionExpired,
                client.fetchProfiles(origin, secondSession.accessToken),
            )
            assertEquals(activeBefore, repository.activeConnection())
        }

    @Test
    fun the_rich_profile_metadata_from_the_fixture_round_trips_through_the_client() =
        withDashboardFixture(richDashboardFixtureConfig()) { process ->
            val origin = process.endpoint.toString()
            val client = HttpDashboardAuthClient(OkHttpGatewayTransport(OkHttpClient()))
            val sessionStore = InMemoryDashboardSessionStore()
            val instance = InstanceIdentity(installId = DASHBOARD_FIXTURE_INSTALL_ID, origin = origin)
            val request =
                SignInToDashboardRequest(
                    instance = instance,
                    dashboardOrigin = origin,
                    authFlows = setOf(DashboardAuthFlow.NATIVE_PKCE),
                )

            val signIn =
                runDashboardSignIn(
                    SignInToDashboard(
                        authorizationPort = LoopbackDashboardAuthorizationPort(syntheticBrowser(mutableListOf())),
                        authClient = client,
                        sessionStore = sessionStore,
                    ),
                    request,
                )

            assertEquals(DashboardSignInResult.SignedIn(expectedRichDashboardProfiles()), signIn)
            assertEquals(
                LoadDashboardProfilesResult.Loaded(expectedRichDashboardProfiles()),
                LoadDashboardProfiles(client, sessionStore).execute(DASHBOARD_FIXTURE_INSTALL_ID),
            )
            val profiles = expectedRichDashboardProfiles()
            assertEquals(
                DashboardProfileAvailability.NO_API_ENDPOINT,
                profiles.single { profile -> profile.name == "background-sync" }
                    .availabilityFor(DashboardGatewayMode.MULTIPLEX, instanceGatewayRunning = true),
            )
            assertEquals(
                DashboardProfileAvailability.RUNNING,
                profiles.single { profile -> profile.name == "hermes-agent" }
                    .availabilityFor(DashboardGatewayMode.MULTIPLEX, instanceGatewayRunning = true),
            )
        }

    private companion object {
        const val GATEWAY_API_KEY = "gateway-profile-key-1"
    }
}
