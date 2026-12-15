package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import org.mercurio.client.feature.entry.application.ProbeDashboardStatus
import org.mercurio.client.feature.entry.application.VerifySavedGatewayConnection
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.DashboardStatusProbeResult
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayConnectionSnapshot
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionHistory
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.SessionPage

class EntryStateHolderDiscoveryTest {
    @Test
    fun first_paint_with_an_empty_address_never_probes() =
        runTest {
            val probe = FakeDashboardStatusProbePort()
            val holder = holder(probe)

            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                assertEquals(GatewayDiscoveryUiState.Idle, holder.uiState.value.gatewayDiscovery)
                assertTrue(probe.probedOrigins.isEmpty())
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_valid_https_address_shows_the_available_status_with_the_instance_metadata() =
        runTest {
            val probe =
                FakeDashboardStatusProbePort(
                    DashboardStatusProbeResult.Available(
                        discoveryStatus(version = "2.4.0", gatewayMode = DashboardGatewayMode.SINGLE),
                        "https://gateway.example",
                    ),
                )
            val holder = holder(probe)

            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://Gateway.Example:443/"))
                holder.awaitUiState("the available status") { state ->
                    state.gatewayDiscovery is GatewayDiscoveryUiState.Available
                }

                assertEquals(listOf("https://gateway.example"), probe.probedOrigins)
                assertEquals(
                    GatewayDiscoveryUiState.Available(
                        dashboardOrigin = "https://gateway.example",
                        installId = "synthetic-install-1",
                        version = "2.4.0",
                        gatewayMode = DashboardGatewayMode.SINGLE,
                        profiles = listOf("default", "records-dev"),
                        authFlows = setOf(DashboardAuthFlow.COOKIE, DashboardAuthFlow.NATIVE_PKCE),
                    ),
                    holder.uiState.value.gatewayDiscovery,
                )
                assertNull(holder.uiState.value.errorCategory)
            } finally {
                holder.close()
            }
        }

    @Test
    fun an_incomplete_or_non_https_address_returns_the_discovery_to_idle_without_a_probe() =
        runTest {
            val probe = FakeDashboardStatusProbePort(DashboardStatusProbeResult.Unavailable)
            val holder = holder(probe)

            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.awaitUiState("the first discovery result") { state ->
                    state.gatewayDiscovery == GatewayDiscoveryUiState.Unavailable
                }
                holder.onEvent(EntryUiEvent.EndpointChanged("http://gateway.example"))
                holder.awaitStateChangesApplied()
                assertEquals(GatewayDiscoveryUiState.Idle, holder.uiState.value.gatewayDiscovery)
                holder.onEvent(EntryUiEvent.EndpointChanged(""))
                holder.awaitStateChangesApplied()
                assertEquals(GatewayDiscoveryUiState.Idle, holder.uiState.value.gatewayDiscovery)
                assertEquals(listOf("https://gateway.example"), probe.probedOrigins)
            } finally {
                holder.close()
            }
        }

    @Test
    fun changing_to_another_valid_address_supersedes_the_in_flight_probe() =
        runTest {
            val probe = FakeDashboardStatusProbePort()
            probe.resultsByOrigin["https://first.example"] =
                DashboardStatusProbeResult.Available(
                    discoveryStatus(profiles = listOf("first")),
                    "https://first.example",
                )
            probe.resultsByOrigin["https://second.example"] = DashboardStatusProbeResult.Unavailable
            val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
            val holder = holder(probe, scope = scope)
            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://first.example"))
                holder.onEvent(EntryUiEvent.EndpointChanged("https://second.example"))
                advanceUntilIdle()

                assertEquals("https://second.example", probe.probedOrigins.last())
                assertEquals(GatewayDiscoveryUiState.Unavailable, holder.uiState.value.gatewayDiscovery)
                assertEquals(listOf("https://second.example"), probe.probedOrigins)
            } finally {
                holder.close()
            }
        }

    @Test
    fun an_unavailable_probe_sets_the_calm_state_and_no_error() =
        runTest {
            val probe = FakeDashboardStatusProbePort(DashboardStatusProbeResult.Unavailable)
            val holder = holder(probe)

            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.awaitUiState("the unavailable discovery") { state ->
                    state.gatewayDiscovery == GatewayDiscoveryUiState.Unavailable
                }

                assertNull(holder.uiState.value.errorCategory)
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_retry_probes_the_same_origin_again_and_shows_the_available_status() =
        runTest {
            val probe = FakeDashboardStatusProbePort(DashboardStatusProbeResult.Unavailable)
            val holder = holder(probe)

            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.awaitUiState("the unavailable discovery") { state ->
                    state.gatewayDiscovery == GatewayDiscoveryUiState.Unavailable
                }
                probe.result =
                    DashboardStatusProbeResult.Available(discoveryStatus(), "https://gateway.example")
                holder.onEvent(GatewayUiEvent.Discovery.RetryProfileDiscoveryClicked)
                holder.awaitUiState("the available status") { state ->
                    state.gatewayDiscovery is GatewayDiscoveryUiState.Available
                }

                assertEquals(listOf("https://gateway.example", "https://gateway.example"), probe.probedOrigins)
            } finally {
                holder.close()
            }
        }

    @Test
    fun an_ungated_dashboard_sets_the_refused_state_and_no_error() =
        runTest {
            val probe =
                FakeDashboardStatusProbePort(DashboardStatusProbeResult.UngatedRefused("https://gateway.example"))
            val holder = holder(probe)

            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.awaitUiState("the refused discovery") { state ->
                    state.gatewayDiscovery == GatewayDiscoveryUiState.UngatedRefused
                }

                assertNull(holder.uiState.value.errorCategory)
            } finally {
                holder.close()
            }
        }

    @Test
    fun selecting_a_discovered_profile_sets_the_profile_name() =
        runTest {
            val probe =
                FakeDashboardStatusProbePort(
                    DashboardStatusProbeResult.Available(discoveryStatus(), "https://gateway.example"),
                )
            val holder = holder(probe)

            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.awaitUiState("the available status") { state ->
                    state.gatewayDiscovery is GatewayDiscoveryUiState.Available
                }
                holder.onEvent(GatewayUiEvent.Discovery.DiscoveredProfileSelected("records-dev"))
                holder.awaitStateChangesApplied()

                assertEquals("records-dev", holder.uiState.value.profileName)
            } finally {
                holder.close()
            }
        }

    @Test
    fun closing_the_add_form_clears_the_discovery() =
        runTest {
            val probe =
                FakeDashboardStatusProbePort(
                    DashboardStatusProbeResult.Available(discoveryStatus(), "https://gateway.example"),
                )
            val holder = holder(probe)

            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.awaitUiState("the available status") { state ->
                    state.gatewayDiscovery is GatewayDiscoveryUiState.Available
                }
                holder.onEvent(EntryUiEvent.CloseGatewayConnectionSetupClicked)
                holder.awaitStateChangesApplied()

                assertEquals(GatewayDiscoveryUiState.Idle, holder.uiState.value.gatewayDiscovery)
                assertEquals("", holder.uiState.value.endpoint)
            } finally {
                holder.close()
            }
        }

    @Test
    fun saving_after_a_gated_probe_stores_the_discovered_identity_profiles_and_dashboard_origin() =
        runTest {
            val probe =
                FakeDashboardStatusProbePort(
                    DashboardStatusProbeResult.Available(discoveryStatus(), "https://gateway.example"),
                )
            val repository = RecordingIdentityRepository()
            val holder = holder(probe, repository)
            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.awaitUiState("the available status") { state ->
                    state.gatewayDiscovery is GatewayDiscoveryUiState.Available
                }
                holder.onEvent(GatewayUiEvent.Discovery.DiscoveredProfileSelected("records-dev"))
                holder.onEvent(EntryUiEvent.BearerCredentialChanged("synthetic-token"))
                holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)
                holder.awaitUiState("the connected gateway") { state -> state.isConnected }

                val saved = repository.connections().single()
                assertEquals("records-dev", saved.profileName)
                assertEquals("synthetic-token", saved.credential)
                assertEquals("https://gateway.example", saved.apiOrigin)
                assertEquals("https://gateway.example", saved.dashboardOrigin)
                assertEquals(
                    InstanceIdentity(installId = "synthetic-install-1", origin = "https://gateway.example"),
                    saved.instance,
                )
            } finally {
                holder.close()
            }
        }

    @Test
    fun saving_after_an_unavailable_probe_keeps_the_origin_fallback_identity() =
        runTest {
            val probe = FakeDashboardStatusProbePort(DashboardStatusProbeResult.Unavailable)
            val repository = RecordingIdentityRepository()
            val holder = holder(probe, repository)
            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.awaitUiState("the unavailable discovery") { state ->
                    state.gatewayDiscovery == GatewayDiscoveryUiState.Unavailable
                }
                holder.onEvent(GatewayUiEvent.AddForm.GatewayProfileChanged("records-dev"))
                holder.onEvent(EntryUiEvent.BearerCredentialChanged("synthetic-token"))
                holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)
                holder.awaitUiState("the connected gateway") { state -> state.isConnected }

                val saved = repository.connections().single()
                assertEquals("records-dev", saved.profileName)
                assertEquals(InstanceIdentity(origin = "https://gateway.example"), saved.instance)
                assertNull(saved.dashboardOrigin)
            } finally {
                holder.close()
            }
        }

    @Test
    fun saving_after_an_ungated_refusal_keeps_the_origin_fallback_identity() =
        runTest {
            val probe =
                FakeDashboardStatusProbePort(DashboardStatusProbeResult.UngatedRefused("https://gateway.example"))
            val repository = RecordingIdentityRepository()
            val holder = holder(probe, repository)
            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.awaitUiState("the refused discovery") { state ->
                    state.gatewayDiscovery == GatewayDiscoveryUiState.UngatedRefused
                }
                holder.onEvent(EntryUiEvent.BearerCredentialChanged("synthetic-token"))
                holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)
                holder.awaitUiState("the connected gateway") { state -> state.isConnected }

                val saved = repository.connections().single()
                assertEquals(InstanceIdentity(origin = "https://gateway.example"), saved.instance)
                assertNull(saved.dashboardOrigin)
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_profile_not_served_failure_is_shown_and_choosing_another_clears_it() =
        runTest {
            val probe =
                FakeDashboardStatusProbePort(
                    DashboardStatusProbeResult.Available(discoveryStatus(), "https://gateway.example"),
                )
            val repository = RecordingIdentityRepository()
            val holder =
                holder(probe, repository) { endpoint, _ ->
                    if (endpoint.contains("/p/missing")) {
                        throw GatewayException(GatewayErrorCategory.PROFILE_NOT_SERVED)
                    }
                    clientManifestCapabilities()
                }
            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.awaitUiState("the available status") { state ->
                    state.gatewayDiscovery is GatewayDiscoveryUiState.Available
                }
                holder.onEvent(GatewayUiEvent.AddForm.GatewayProfileChanged("missing"))
                holder.onEvent(EntryUiEvent.BearerCredentialChanged("synthetic-token"))
                holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)
                holder.awaitUiState("the profile not served failure") { state ->
                    state.errorCategory == EntryErrorCategory.PROFILE_NOT_SERVED && !state.isVerifying
                }
                holder.onEvent(GatewayUiEvent.Discovery.ChooseAnotherProfileClicked)
                holder.awaitStateChangesApplied()

                assertNull(holder.uiState.value.errorCategory)
                assertEquals("", holder.uiState.value.profileName)
                assertTrue(repository.connections().isEmpty())
            } finally {
                holder.close()
            }
        }

    private fun holder(
        probe: FakeDashboardStatusProbePort,
        repository: RecordingIdentityRepository = RecordingIdentityRepository(),
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        discover: (String, String) -> GatewayCapabilities = { _, _ -> clientManifestCapabilities() },
    ): EntryStateHolder {
        val verifier =
            VerifySavedGatewayConnection(repository, clock = { VERIFIED_AT_MILLIS }) { endpoint, credential ->
                discover(endpoint, credential)
            }
        return EntryStateHolder(
            initialState = EntryState(isGatewayConnectionConfigured = false),
            scope = scope,
            sessionGatewayFactory = { _, _ -> discoveryGateway() },
            dependencies =
                EntryStateHolderDependencies(
                    savedConnectionRepository = repository,
                    savedConnectionVerifier = verifier,
                    addSavedGatewayConnection = AddSavedGatewayConnection(repository, verifier),
                    probeDashboardStatus = ProbeDashboardStatus(repository, probe),
                ),
        )
    }

    private fun discoveryGateway(): FakeSessionGateway =
        FakeSessionGateway().apply {
            enqueueList(
                SessionPage(
                    listOf(
                        Session(
                            id = SessionId("session-default-1"),
                            title = "Alpha Session",
                            preview = "Synthetic preview",
                            pinned = false,
                        ),
                    ),
                    null,
                ),
            )
            openedSession =
                Session(
                    id = SessionId("session-default-1"),
                    title = "Alpha Session",
                    preview = "Synthetic preview",
                    pinned = false,
                )
            openedHistory =
                SessionHistory(
                    SessionId("session-default-1"),
                    listOf(GatewayHistoryMessage("m1", "assistant", "Reply")),
                )
        }

    private class RecordingIdentityRepository : SavedGatewayConnectionRepository {
        private var current = GatewayConnectionSnapshot.EMPTY
        val saves = mutableListOf<SavedGatewayConnection>()

        override fun snapshot(): GatewayConnectionSnapshot = current

        override fun save(connection: SavedGatewayConnection) {
            saves += connection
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
        const val VERIFIED_AT_MILLIS = 9_000L
    }
}
