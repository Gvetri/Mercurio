package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.application.AddSavedGatewayConnection
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.LoadDashboardProfiles
import org.mercurio.client.feature.entry.application.ProbeDashboardStatus
import org.mercurio.client.feature.entry.application.SignInToDashboard
import org.mercurio.client.feature.entry.application.SignOutOfDashboard
import org.mercurio.client.feature.entry.application.VerifySavedGatewayConnection
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardAuthorizationResult
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.mercurio.client.feature.entry.domain.DashboardProfilesResult
import org.mercurio.client.feature.entry.domain.DashboardSession
import org.mercurio.client.feature.entry.domain.DashboardStatusProbeResult
import org.mercurio.client.feature.entry.domain.DashboardTokenExchangeResult
import org.mercurio.client.feature.entry.domain.GatewayConnectionSnapshot
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository

@OptIn(ExperimentalCoroutinesApi::class)
class EntryStateHolderDashboardAuthTest {
    private val probe = FakeDashboardStatusProbePort()
    private val authorizationPort = FakeDashboardAuthorizationPort()
    private val client = FakeDashboardAuthClientPort()
    private val sessionStore = FakeDashboardSessionStore()
    private val repository = RecordingSavedConnectionRepository()

    @Test
    fun without_native_pkce_the_dashboard_auth_stays_hidden_and_no_session_request_runs() =
        runTest {
            probe.result =
                DashboardStatusProbeResult.Available(
                    discoveryStatus(authFlows = setOf(DashboardAuthFlow.COOKIE)),
                    ORIGIN,
                )
            sessionStore.save(INSTANCE_KEY, dashboardSession())
            client.profilesResult = DashboardProfilesResult.Loaded(fakeDashboardProfiles())
            val holder = holder()

            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged(ORIGIN))
                holder.awaitUiState("the available discovery") { state ->
                    state.gatewayDiscovery ==
                        GatewayDiscoveryUiState.Available(
                            dashboardOrigin = ORIGIN,
                            installId = INSTANCE_KEY,
                            version = "1.2.3",
                            gatewayMode = DashboardGatewayMode.MULTIPLEX,
                            profiles = listOf("default", "records-dev"),
                            authFlows = setOf(DashboardAuthFlow.COOKIE),
                        )
                }
                holder.awaitStateChangesApplied()

                assertEquals(DashboardAuthUiState.Hidden, holder.uiState.value.dashboardAuth)
                assertTrue(client.profileCalls.isEmpty())
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_native_pkce_instance_without_a_session_shows_signed_out() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            client.profilesResult = DashboardProfilesResult.Unavailable
            val holder = holder()

            try {
                openAddForm(holder)
                holder.awaitUiState("the signed out state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.SignedOut
                }

                assertTrue(client.profileCalls.isEmpty())
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_stored_session_loads_the_signed_in_profiles_on_discovery() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            sessionStore.save(INSTANCE_KEY, dashboardSession())
            client.profilesResult = DashboardProfilesResult.Loaded(fakeDashboardProfiles())
            val holder = holder()

            try {
                openAddForm(holder)
                holder.awaitUiState("the signed in state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.SignedIn(fakeDashboardProfiles())
                }

                assertEquals(listOf(SESSION_ACCESS_TOKEN), client.profileCalls)
            } finally {
                holder.close()
            }
        }

    @Test
    fun an_expired_session_on_discovery_shows_expired_and_clears_the_stored_session() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            sessionStore.save(INSTANCE_KEY, dashboardSession())
            client.profilesResult = DashboardProfilesResult.SessionExpired
            val holder = holder()

            try {
                openAddForm(holder)
                holder.awaitUiState("the expired state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.Expired(emptyList())
                }

                assertNull(sessionStore.load(INSTANCE_KEY))
                assertEquals(listOf(INSTANCE_KEY), sessionStore.clearedKeys)
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_signed_in_list_is_carried_into_the_expired_state_when_a_later_read_gets_a_401() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            sessionStore.save(INSTANCE_KEY, dashboardSession())
            client.profilesResult = DashboardProfilesResult.Loaded(fakeDashboardProfiles())
            val holder = holder()

            try {
                openAddForm(holder)
                holder.awaitUiState("the signed in state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.SignedIn(fakeDashboardProfiles())
                }
                client.profilesResult = DashboardProfilesResult.SessionExpired
                holder.onEvent(GatewayUiEvent.Discovery.RetryProfileDiscoveryClicked)
                holder.awaitUiState("the expired state with the last read profiles") { state ->
                    state.dashboardAuth == DashboardAuthUiState.Expired(fakeDashboardProfiles())
                }

                assertNull(sessionStore.load(INSTANCE_KEY))
            } finally {
                holder.close()
            }
        }

    @Test
    fun an_expired_detail_keeps_the_last_read_profile_metadata_and_the_discovery_gateway_state() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            sessionStore.save(INSTANCE_KEY, dashboardSession())
            client.profilesResult = DashboardProfilesResult.Loaded(fakeDashboardProfiles())
            val holder = holder(repository = repositoryWithConnection())

            try {
                openDetail(holder)
                holder.awaitUiState("the signed in detail auth") { state ->
                    state.gatewayDetail?.dashboardAuth == DashboardAuthUiState.SignedIn(fakeDashboardProfiles())
                }
                client.profilesResult = DashboardProfilesResult.SessionExpired
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewayDetailClicked(CONNECTION_ID))
                holder.awaitUiState("the expired detail auth with the last read profiles") { state ->
                    state.gatewayDetail?.dashboardAuth == DashboardAuthUiState.Expired(fakeDashboardProfiles())
                }

                val detail = requireNotNull(holder.uiState.value.gatewayDetail)
                assertEquals(DashboardGatewayMode.MULTIPLEX, detail.dashboardGatewayMode)
                assertTrue(detail.dashboardGatewayRunning)
                assertNull(sessionStore.load(INSTANCE_KEY))
            } finally {
                holder.close()
            }
        }

    @Test
    fun clicking_sign_in_shows_waiting_for_browser_then_the_signed_in_profiles() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            client.exchangeResult = DashboardTokenExchangeResult.Authenticated(dashboardSession())
            client.profilesResult = DashboardProfilesResult.Loaded(fakeDashboardProfiles())
            val gate = CompletableDeferred<Unit>()
            authorizationPort.gate = gate
            val holder = holder()

            try {
                openAddForm(holder)
                holder.awaitUiState("the signed out state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.SignedOut
                }
                holder.onEvent(GatewayUiEvent.DashboardAuth.SignInClicked)
                holder.awaitUiState("the waiting state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.WaitingForBrowser
                }

                val request = authorizationPort.requests.single()
                assertEquals(ORIGIN, request.dashboardOrigin)
                assertEquals("S256", request.codeChallengeMethod)
                assertTrue(request.codeChallenge.isNotBlank())
                assertTrue(request.state.isNotBlank())

                gate.complete(Unit)
                holder.awaitUiState("the signed in state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.SignedIn(fakeDashboardProfiles())
                }

                assertEquals(listOf(FakeDashboardAuthorizationPort.SYNTHETIC_AUTH_CODE), client.exchangeCalls)
                assertEquals(dashboardSession(), sessionStore.load(INSTANCE_KEY))
            } finally {
                holder.close()
            }
        }

    @Test
    fun cancelling_the_sign_in_returns_to_signed_out() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            val gate = CompletableDeferred<Unit>()
            authorizationPort.gate = gate
            val holder = holder()

            try {
                openAddForm(holder)
                holder.awaitUiState("the signed out state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.SignedOut
                }
                holder.onEvent(GatewayUiEvent.DashboardAuth.SignInClicked)
                holder.awaitUiState("the waiting state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.WaitingForBrowser
                }
                holder.onEvent(GatewayUiEvent.DashboardAuth.CancelSignInClicked)
                holder.awaitUiState("the signed out state again") { state ->
                    state.dashboardAuth == DashboardAuthUiState.SignedOut
                }
                gate.complete(Unit)
                holder.awaitStateChangesApplied()

                assertEquals(DashboardAuthUiState.SignedOut, holder.uiState.value.dashboardAuth)
                assertNull(sessionStore.load(INSTANCE_KEY))
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_failed_sign_in_shows_failed_and_a_retry_succeeds() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            authorizationPort.result = DashboardAuthorizationResult.Failed
            val holder = holder()

            try {
                openAddForm(holder)
                holder.awaitUiState("the signed out state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.SignedOut
                }
                holder.onEvent(GatewayUiEvent.DashboardAuth.SignInClicked)
                holder.awaitUiState("the failed state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.Failed
                }

                authorizationPort.result = null
                client.exchangeResult = DashboardTokenExchangeResult.Authenticated(dashboardSession())
                client.profilesResult = DashboardProfilesResult.Loaded(fakeDashboardProfiles())
                holder.onEvent(GatewayUiEvent.DashboardAuth.SignInClicked)
                holder.awaitUiState("the retried signed in state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.SignedIn(fakeDashboardProfiles())
                }
            } finally {
                holder.close()
            }
        }

    @Test
    fun signing_out_clears_the_session_and_returns_to_signed_out() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            val session = dashboardSession()
            sessionStore.save(INSTANCE_KEY, session)
            client.profilesResult = DashboardProfilesResult.Loaded(fakeDashboardProfiles())
            val holder = holder()

            try {
                openAddForm(holder)
                holder.awaitUiState("the signed in state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.SignedIn(fakeDashboardProfiles())
                }
                holder.onEvent(GatewayUiEvent.DashboardAuth.SignOutClicked)
                holder.awaitUiState("the signed out state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.SignedOut
                }

                assertEquals(listOf(session), client.logoutCalls)
                assertNull(sessionStore.load(INSTANCE_KEY))
            } finally {
                holder.close()
            }
        }

    @Test
    fun the_signed_in_profiles_populate_the_selectable_profile_list() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            sessionStore.save(INSTANCE_KEY, dashboardSession())
            client.profilesResult =
                DashboardProfilesResult.Loaded(
                    listOf(DashboardProfile(name = "authenticated-profile", displayName = "Authenticated")),
                )
            val holder = holder()

            try {
                openAddForm(holder)
                holder.awaitUiState("the signed in state") { state ->
                    state.dashboardAuth is DashboardAuthUiState.SignedIn
                }
                holder.onEvent(GatewayUiEvent.Discovery.DiscoveredProfileSelected("authenticated-profile"))
                holder.awaitStateChangesApplied()

                assertEquals("authenticated-profile", holder.uiState.value.profileName)
            } finally {
                holder.close()
            }
        }

    @Test
    fun changing_the_address_resets_the_dashboard_auth_to_hidden() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            sessionStore.save(INSTANCE_KEY, dashboardSession())
            client.profilesResult = DashboardProfilesResult.Loaded(fakeDashboardProfiles())
            val holder = holder()

            try {
                openAddForm(holder)
                holder.awaitUiState("the signed in state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.SignedIn(fakeDashboardProfiles())
                }
                probe.resultsByOrigin["https://other.example"] = DashboardStatusProbeResult.Unavailable
                holder.onEvent(EntryUiEvent.EndpointChanged("https://other.example"))
                holder.awaitUiState("the unavailable discovery") { state ->
                    state.gatewayDiscovery == GatewayDiscoveryUiState.Unavailable
                }
                holder.awaitStateChangesApplied()

                assertEquals(DashboardAuthUiState.Hidden, holder.uiState.value.dashboardAuth)
            } finally {
                holder.close()
            }
        }

    @Test
    fun clearing_the_address_from_signed_in_hides_the_auth_and_returns_discovery_to_idle() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            sessionStore.save(INSTANCE_KEY, dashboardSession())
            client.profilesResult = DashboardProfilesResult.Loaded(fakeDashboardProfiles())
            val holder = holder()

            try {
                openAddForm(holder)
                holder.awaitUiState("the signed in state") { state ->
                    state.dashboardAuth == DashboardAuthUiState.SignedIn(fakeDashboardProfiles())
                }
                holder.onEvent(EntryUiEvent.EndpointChanged(""))
                holder.awaitStateChangesApplied()

                assertEquals(GatewayDiscoveryUiState.Idle, holder.uiState.value.gatewayDiscovery)
                assertEquals(DashboardAuthUiState.Hidden, holder.uiState.value.dashboardAuth)
            } finally {
                holder.close()
            }
        }

    @Test
    fun changing_to_another_address_while_loading_hides_the_signed_in_dashboard_auth() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            sessionStore.save(INSTANCE_KEY, dashboardSession())
            client.profilesResult = DashboardProfilesResult.Loaded(fakeDashboardProfiles())
            val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
            val holder = holder(scope = scope, stateChangeDispatcher = Dispatchers.Unconfined)

            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged(ORIGIN))
                advanceUntilIdle()
                assertEquals(
                    DashboardAuthUiState.SignedIn(fakeDashboardProfiles()),
                    holder.uiState.value.dashboardAuth,
                )

                probe.resultsByOrigin["https://other.example"] = DashboardStatusProbeResult.Unavailable
                holder.onEvent(EntryUiEvent.EndpointChanged("https://other.example"))

                assertEquals(GatewayDiscoveryUiState.Loading, holder.uiState.value.gatewayDiscovery)
                assertEquals(DashboardAuthUiState.Hidden, holder.uiState.value.dashboardAuth)
                advanceUntilIdle()
            } finally {
                holder.close()
            }
        }

    @Test
    fun opening_a_detail_with_native_pkce_and_a_session_shows_the_signed_in_profiles() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            sessionStore.save(INSTANCE_KEY, dashboardSession())
            client.profilesResult = DashboardProfilesResult.Loaded(fakeDashboardProfiles())
            val holder = holder(repository = repositoryWithConnection())

            try {
                openDetail(holder)
                holder.awaitUiState("the signed in detail auth") { state ->
                    state.gatewayDetail?.dashboardAuth == DashboardAuthUiState.SignedIn(fakeDashboardProfiles())
                }

                assertEquals(listOf(ORIGIN), probe.probedOrigins)
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_detail_without_native_pkce_keeps_the_dashboard_auth_hidden() =
        runTest {
            probe.result =
                DashboardStatusProbeResult.Available(
                    discoveryStatus(authFlows = setOf(DashboardAuthFlow.COOKIE)),
                    ORIGIN,
                )
            val holder = holder(repository = repositoryWithConnection())

            try {
                openDetail(holder)
                holder.awaitUiState("the detail state") { state -> state.gatewayDetail != null }
                holder.awaitStateChangesApplied()

                assertEquals(DashboardAuthUiState.Hidden, holder.uiState.value.gatewayDetail?.dashboardAuth)
            } finally {
                holder.close()
            }
        }

    @Test
    fun the_detail_sign_in_flow_sets_the_signed_in_profiles() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            client.exchangeResult = DashboardTokenExchangeResult.Authenticated(dashboardSession())
            client.profilesResult = DashboardProfilesResult.Loaded(fakeDashboardProfiles())
            val holder = holder(repository = repositoryWithConnection())

            try {
                openDetail(holder)
                holder.awaitUiState("the signed out detail auth") { state ->
                    state.gatewayDetail?.dashboardAuth == DashboardAuthUiState.SignedOut
                }
                holder.onEvent(GatewayUiEvent.DashboardAuth.DetailSignInClicked)
                holder.awaitUiState("the signed in detail auth") { state ->
                    state.gatewayDetail?.dashboardAuth == DashboardAuthUiState.SignedIn(fakeDashboardProfiles())
                }

                val request = authorizationPort.requests.single()
                assertEquals(ORIGIN, request.dashboardOrigin)
                assertEquals(dashboardSession(), sessionStore.load(INSTANCE_KEY))
            } finally {
                holder.close()
            }
        }

    @Test
    fun the_detail_sign_out_clears_the_session_and_returns_to_signed_out() =
        runTest {
            probe.result = DashboardStatusProbeResult.Available(discoveryStatus(), ORIGIN)
            val session = dashboardSession()
            sessionStore.save(INSTANCE_KEY, session)
            client.profilesResult = DashboardProfilesResult.Loaded(fakeDashboardProfiles())
            val holder = holder(repository = repositoryWithConnection())

            try {
                openDetail(holder)
                holder.awaitUiState("the signed in detail auth") { state ->
                    state.gatewayDetail?.dashboardAuth == DashboardAuthUiState.SignedIn(fakeDashboardProfiles())
                }
                holder.onEvent(GatewayUiEvent.DashboardAuth.DetailSignOutClicked)
                holder.awaitUiState("the signed out detail auth") { state ->
                    state.gatewayDetail?.dashboardAuth == DashboardAuthUiState.SignedOut
                }

                assertEquals(listOf(session), client.logoutCalls)
                assertNull(sessionStore.load(INSTANCE_KEY))
            } finally {
                holder.close()
            }
        }

    private suspend fun openAddForm(holder: EntryStateHolder) {
        holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
        holder.onEvent(EntryUiEvent.EndpointChanged(ORIGIN))
        holder.awaitUiState("the available discovery") { state ->
            state.gatewayDiscovery is GatewayDiscoveryUiState.Available
        }
    }

    private fun openDetail(holder: EntryStateHolder) {
        holder.onEvent(EntryUiEvent.OpenSettingsClicked)
        holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
        holder.onEvent(GatewayUiEvent.Navigation.OpenGatewayDetailClicked(CONNECTION_ID))
    }

    private fun repositoryWithConnection(): RecordingSavedConnectionRepository =
        RecordingSavedConnectionRepository(listOf(savedConnection()))

    private fun savedConnection(): SavedGatewayConnection =
        SavedGatewayConnection(
            id = CONNECTION_ID,
            machineLabel = "gateway.example",
            instance = InstanceIdentity(installId = INSTANCE_KEY, origin = ORIGIN),
            apiOrigin = ORIGIN,
            dashboardOrigin = ORIGIN,
            profileName = "default",
            credential = "synthetic-token",
            lastVerifiedAtMillis = VERIFIED_AT_MILLIS,
        )

    private fun dashboardSession(): DashboardSession =
        DashboardSession(
            accessToken = SESSION_ACCESS_TOKEN,
            refreshToken = "synthetic-dashboard-refresh",
            expiresAtEpochSeconds = 1_893_456_000L,
            provider = "synthetic",
            userId = "synthetic-user",
            dashboardOrigin = ORIGIN,
        )

    private fun holder(
        repository: SavedGatewayConnectionRepository = this.repository,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        stateChangeDispatcher: CoroutineDispatcher? = null,
    ): EntryStateHolder {
        val verifier =
            VerifySavedGatewayConnection(repository, clock = { VERIFIED_AT_MILLIS }) { _, _ ->
                clientManifestCapabilities()
            }
        return EntryStateHolder(
            initialState = EntryState(isGatewayConnectionConfigured = false),
            scope = scope,
            sessionGatewayFactory = { _, _ -> FakeSessionGateway() },
            dependencies =
                EntryStateHolderDependencies(
                    savedConnectionRepository = repository,
                    savedConnectionVerifier = verifier,
                    addSavedGatewayConnection = AddSavedGatewayConnection(repository, verifier),
                    probeDashboardStatus = ProbeDashboardStatus(repository, probe, sessionStore),
                    signInToDashboard = SignInToDashboard(authorizationPort, client, sessionStore),
                    loadDashboardProfiles = LoadDashboardProfiles(client, sessionStore),
                    signOutOfDashboard = SignOutOfDashboard(client, sessionStore),
                    stateChangeDispatcher = stateChangeDispatcher,
                ),
        )
    }

    private class RecordingSavedConnectionRepository(
        connections: List<SavedGatewayConnection> = emptyList(),
    ) : SavedGatewayConnectionRepository {
        private var current = GatewayConnectionSnapshot(connections, connections.firstOrNull()?.id)

        override fun snapshot(): GatewayConnectionSnapshot = current

        override fun save(connection: SavedGatewayConnection) {
            val replaced = current.connections.map { saved -> if (saved.id == connection.id) connection else saved }
            val connections =
                if (current.connections.any { saved -> saved.id == connection.id }) replaced else replaced + connection
            current = GatewayConnectionSnapshot(connections, current.activeConnectionId ?: connection.id)
        }

        override fun switchActive(connectionId: ConnectionId) {
            current = current.copy(activeConnectionId = connectionId)
        }

        override fun remove(connectionId: ConnectionId) {
            current = current.copy(connections = current.connections.filterNot { saved -> saved.id == connectionId })
        }
    }

    private companion object {
        const val ORIGIN = "https://gateway.example"
        const val INSTANCE_KEY = "synthetic-install-1"
        const val SESSION_ACCESS_TOKEN = "synthetic-dashboard-access"
        const val VERIFIED_AT_MILLIS = 9_000L
        val CONNECTION_ID = ConnectionId.forConnection(ORIGIN, "default")
    }
}
