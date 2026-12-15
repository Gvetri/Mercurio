package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.application.AddSavedGatewayConnection
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.RemoveSavedGatewayConnection
import org.mercurio.client.feature.entry.application.SwitchGatewayConnection
import org.mercurio.client.feature.entry.application.UpdateSavedGatewayConnection
import org.mercurio.client.feature.entry.application.VerifySavedGatewayConnection
import org.mercurio.client.feature.entry.domain.ConnectionId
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

class EntryStateHolderGatewaysTest {
    @Test
    fun opening_the_gateways_list_shows_every_saved_connection_with_the_active_one_marked() =
        runTest {
            val defaultConnection = savedConnection("default", "default-token")
            val betaConnection = savedConnection("beta", "beta-token")
            val repository = RecordingSavedConnectionRepository(defaultConnection, betaConnection)
            val env = TestEnvironment(repository)
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.awaitStateChangesApplied()

                val state = holder.uiState.value
                assertEquals(GatewayRoute.List, state.gatewayRoute)
                assertEquals(listOf("default", "beta"), state.savedGateways.map { gateway -> gateway.profileName })
                assertTrue(state.savedGateways.first { gateway -> gateway.profileName == "default" }.isActive)
                assertFalse(state.savedGateways.first { gateway -> gateway.profileName == "beta" }.isActive)
                assertEquals("gateway.example", state.savedGateways.first().machineLabel)
            } finally {
                holder.close()
            }
        }

    @Test
    fun using_an_inactive_connection_switches_active_reloads_its_sessions_and_clears_the_previous_open_session() =
        runTest {
            val defaultConnection = savedConnection("default", "default-token")
            val betaConnection = savedConnection("beta", "beta-token")
            val repository = RecordingSavedConnectionRepository(defaultConnection, betaConnection)
            val env = TestEnvironment(repository)
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.onEvent(GatewayUiEvent.Navigation.UseGatewayClicked(betaConnection.id))

                holder.awaitUiState("the switched beta session list") { state ->
                    state.sessionList?.sessions?.any { session -> session.id.value == "session-beta-1" } == true
                }

                val state = holder.uiState.value
                assertEquals(betaConnection.id, repository.activeConnection()?.id)
                assertEquals("https://gateway.example", state.endpoint)
                assertEquals("beta-token", state.bearerCredential)
                assertTrue(state.isConnected)
                assertFalse(state.isSettingsOpen)
                assertNull(state.gatewayRoute)
                assertNull(state.sessionList?.openedSession)
                assertEquals(listOf("session-beta-1"), state.sessionList?.sessions?.map { session -> session.id.value })
                assertEquals(betaConnection.id, holder.connectionScopeId())
                assertEquals("https://gateway.example/p/beta" to "beta-token", env.discovered.last())
                assertTrue(state.savedGateways.first { gateway -> gateway.profileName == "beta" }.isActive)
            } finally {
                holder.close()
            }
        }

    @Test
    fun switching_to_an_unreachable_connection_keeps_it_active_and_marks_the_record_unreachable() =
        runTest {
            val defaultConnection = savedConnection("default", "default-token")
            val betaConnection = savedConnection("beta", "beta-token")
            val repository = RecordingSavedConnectionRepository(defaultConnection, betaConnection)
            val env =
                TestEnvironment(
                    repository,
                    discover = { endpoint, _ ->
                        if (endpoint.contains("/p/beta")) {
                            throw GatewayException(GatewayErrorCategory.GATEWAY_REQUEST_FAILED)
                        }
                        clientManifestCapabilities()
                    },
                )
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.onEvent(GatewayUiEvent.Navigation.UseGatewayClicked(betaConnection.id))

                holder.awaitUiState("the unreachable switch state") { state ->
                    state.gatewayRoute == GatewayRoute.List &&
                        state.errorCategory == EntryErrorCategory.GATEWAY_REQUEST_FAILED
                }

                val state = holder.uiState.value
                assertEquals(betaConnection.id, repository.activeConnection()?.id)
                assertFalse(state.isConnected)
                assertTrue(state.isSettingsOpen)
                assertEquals(GatewayRoute.List, state.gatewayRoute)
                assertNull(state.sessionList)
                assertEquals(listOf(defaultConnection, betaConnection), repository.connections())
                assertTrue(state.savedGateways.first { gateway -> gateway.id == betaConnection.id }.isActive)
            } finally {
                holder.close()
            }
        }

    @Test
    fun adding_a_named_profile_from_the_gateways_list_saves_switches_and_opens_its_session_list() =
        runTest {
            val defaultConnection = savedConnection("default", "default-token")
            val repository = RecordingSavedConnectionRepository(defaultConnection)
            val env = TestEnvironment(repository)
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.onEvent(GatewayUiEvent.Navigation.AddGatewayClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.onEvent(GatewayUiEvent.AddForm.GatewayProfileChanged("beta"))
                holder.onEvent(GatewayUiEvent.AddForm.GatewayMachineLabelChanged("office-box"))
                holder.onEvent(EntryUiEvent.BearerCredentialChanged("beta-token"))
                holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)

                holder.awaitUiState("the added beta session list") { state ->
                    state.sessionList?.sessions?.any { session -> session.id.value == "session-beta-1" } == true
                }

                val state = holder.uiState.value
                assertEquals("https://gateway.example/p/beta" to "beta-token", env.discovered.last())
                val added = repository.connections().single { connection -> connection.profileName == "beta" }
                assertEquals("beta", added.profileName)
                assertEquals("office-box", added.machineLabel)
                assertEquals("beta-token", added.credential)
                assertEquals(VERIFIED_AT_MILLIS, added.lastVerifiedAtMillis)
                assertEquals(added.id, repository.activeConnection()?.id)
                assertEquals(
                    listOf("default", "beta"),
                    repository.connections().map { connection ->
                        connection.profileName
                    },
                )
                assertTrue(state.isConnected)
                assertFalse(state.isSettingsOpen)
                assertNull(state.gatewayRoute)
                assertEquals("https://gateway.example", state.endpoint)
                assertEquals("", state.profileName)
                assertEquals("", state.machineLabel)
            } finally {
                holder.close()
            }
        }

    @Test
    fun adding_with_a_wrong_key_shows_the_authentication_failure_and_keeps_existing_connections() =
        runTest {
            val defaultConnection = savedConnection("default", "default-token")
            val repository = RecordingSavedConnectionRepository(defaultConnection)
            val env =
                TestEnvironment(
                    repository,
                    discover = { endpoint, credential ->
                        if (endpoint.contains("/p/beta") && credential != "beta-token") {
                            throw GatewayException(GatewayErrorCategory.AUTHENTICATION_FAILED)
                        }
                        clientManifestCapabilities()
                    },
                )
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.onEvent(GatewayUiEvent.Navigation.AddGatewayClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.onEvent(GatewayUiEvent.AddForm.GatewayProfileChanged("beta"))
                holder.onEvent(EntryUiEvent.BearerCredentialChanged("wrong-token"))
                holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)

                holder.awaitUiState("the authentication failure") { state ->
                    state.errorCategory == EntryErrorCategory.AUTHENTICATION_FAILED && !state.isVerifying
                }

                val state = holder.uiState.value
                assertEquals(GatewayRoute.Add, state.gatewayRoute)
                assertEquals(listOf(defaultConnection), repository.connections())
                assertEquals(defaultConnection.id, repository.activeConnection()?.id)
            } finally {
                holder.close()
            }
        }

    @Test
    fun adding_an_unserved_profile_shows_the_profile_not_served_failure_and_keeps_existing_connections() =
        runTest {
            val defaultConnection = savedConnection("default", "default-token")
            val repository = RecordingSavedConnectionRepository(defaultConnection)
            val env =
                TestEnvironment(
                    repository,
                    discover = { endpoint, _ ->
                        if (endpoint.contains("/p/missing")) {
                            throw GatewayException(GatewayErrorCategory.PROFILE_NOT_SERVED)
                        }
                        clientManifestCapabilities()
                    },
                )
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.onEvent(GatewayUiEvent.Navigation.AddGatewayClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.onEvent(GatewayUiEvent.AddForm.GatewayProfileChanged("missing"))
                holder.onEvent(EntryUiEvent.BearerCredentialChanged("default-token"))
                holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)

                holder.awaitUiState("the profile not served failure") { state ->
                    state.errorCategory == EntryErrorCategory.PROFILE_NOT_SERVED && !state.isVerifying
                }

                assertEquals(listOf(defaultConnection), repository.connections())
                assertEquals(defaultConnection.id, repository.activeConnection()?.id)
            } finally {
                holder.close()
            }
        }

    @Test
    fun adding_with_an_invalid_profile_name_fails_before_any_network_call() =
        runTest {
            val defaultConnection = savedConnection("default", "default-token")
            val repository = RecordingSavedConnectionRepository(defaultConnection)
            val env = TestEnvironment(repository)
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                val discoveriesBefore = env.discovered.size
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.onEvent(GatewayUiEvent.Navigation.AddGatewayClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.onEvent(GatewayUiEvent.AddForm.GatewayProfileChanged("Bad/Name"))
                holder.onEvent(EntryUiEvent.BearerCredentialChanged("beta-token"))
                holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)

                holder.awaitUiState("the invalid profile name failure") { state ->
                    state.errorCategory == EntryErrorCategory.INVALID_PROFILE_NAME && !state.isVerifying
                }

                assertEquals(discoveriesBefore, env.discovered.size)
                assertEquals(listOf(defaultConnection), repository.connections())
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_fresh_install_adds_the_default_profile_against_the_bare_route() =
        runTest {
            val repository = RecordingSavedConnectionRepository()
            val env = TestEnvironment(repository)
            val holder = env.holder(initialState = EntryState(isGatewayConnectionConfigured = false))

            try {
                holder.onEvent(EntryUiEvent.AddGatewayConnectionClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://gateway.example"))
                holder.onEvent(EntryUiEvent.BearerCredentialChanged("default-token"))
                holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)

                holder.awaitUiState("the default session list") { state ->
                    state.sessionList?.sessions?.any { session -> session.id.value == "session-default-1" } == true
                }

                assertEquals("https://gateway.example" to "default-token", env.discovered.single())
                val added = repository.connections().single()
                assertEquals("default", added.profileName)
                assertEquals("gateway.example", added.machineLabel)
                assertEquals(added.id, repository.activeConnection()?.id)
                assertTrue(holder.uiState.value.isConnected)
            } finally {
                holder.close()
            }
        }

    @Test
    fun opening_add_from_the_gateways_list_and_cancelling_returns_to_the_list_and_restores_the_active_fields() =
        runTest {
            val defaultConnection = savedConnection("default", "default-token")
            val repository = RecordingSavedConnectionRepository(defaultConnection)
            val env = TestEnvironment(repository)
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.onEvent(GatewayUiEvent.Navigation.AddGatewayClicked)
                holder.onEvent(EntryUiEvent.EndpointChanged("https://other.example"))
                holder.onEvent(EntryUiEvent.BearerCredentialChanged("other-token"))
                holder.awaitStateChangesApplied()
                assertEquals(GatewayRoute.Add, holder.uiState.value.gatewayRoute)
                assertTrue(holder.uiState.value.connectionSetupRequested)

                holder.onEvent(GatewayUiEvent.Navigation.CloseGatewayAddClicked)
                holder.awaitStateChangesApplied()

                val state = holder.uiState.value
                assertEquals(GatewayRoute.List, state.gatewayRoute)
                assertFalse(state.connectionSetupRequested)
                assertEquals("https://gateway.example", state.endpoint)
                assertEquals("default-token", state.bearerCredential)
                assertTrue(state.isConnected)
            } finally {
                holder.close()
            }
        }

    @Test
    fun opening_detail_and_editing_values_verifies_and_saves_the_label_and_credential() =
        runTest {
            val defaultConnection = savedConnection("default", "default-token")
            val betaConnection = savedConnection("beta", "beta-token")
            val repository = RecordingSavedConnectionRepository(defaultConnection, betaConnection)
            val env = TestEnvironment(repository)
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewayDetailClicked(betaConnection.id))
                holder.awaitStateChangesApplied()

                val opened = requireNotNull(holder.uiState.value.gatewayDetail)
                assertEquals("beta", opened.profileName)
                assertEquals("https://gateway.example", opened.apiOrigin)
                assertEquals("beta-token", opened.credential)
                assertFalse(opened.isActive)
                assertTrue(opened.lastVerifiedLabel != null)

                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailChangeValuesClicked)
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailMachineLabelChanged("mac-mini"))
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailCredentialChanged("new-token"))
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailSaveClicked)

                holder.awaitUiState("the saved detail values") { state ->
                    val detail = state.gatewayDetail
                    detail != null && !detail.isEditing && detail.machineLabel == "mac-mini"
                }

                val detail = requireNotNull(holder.uiState.value.gatewayDetail)
                assertEquals("new-token", detail.credential)
                assertNull(detail.errorCategory)
                assertEquals("https://gateway.example/p/beta" to "new-token", env.discovered.last())
                val updated = repository.connections().single { connection -> connection.id == betaConnection.id }
                assertEquals("mac-mini", updated.machineLabel)
                assertEquals("new-token", updated.credential)
                assertEquals(defaultConnection.id, repository.activeConnection()?.id)
                assertTrue(holder.uiState.value.isConnected)
                assertTrue(holder.uiState.value.isSettingsOpen)
                assertEquals(betaConnection.id, (holder.uiState.value.gatewayRoute as GatewayRoute.Detail).connectionId)
            } finally {
                holder.close()
            }
        }

    @Test
    fun cancelling_an_edit_restores_the_saved_label_and_credential() =
        runTest {
            val betaConnection = savedConnection("beta", "beta-token")
            val repository = RecordingSavedConnectionRepository(betaConnection)
            val env = TestEnvironment(repository)
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewayDetailClicked(betaConnection.id))
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailChangeValuesClicked)
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailMachineLabelChanged("other-label"))
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailCredentialChanged("other-token"))
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailCancelEditClicked)
                holder.awaitStateChangesApplied()

                val detail = requireNotNull(holder.uiState.value.gatewayDetail)
                assertFalse(detail.isEditing)
                assertEquals("gateway.example", detail.machineLabel)
                assertEquals("beta-token", detail.credential)
                assertEquals(listOf(betaConnection), repository.connections())
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_rejected_credential_while_saving_shows_the_field_error_and_keeps_the_record() =
        runTest {
            val betaConnection = savedConnection("beta", "beta-token")
            val repository = RecordingSavedConnectionRepository(betaConnection)
            val env =
                TestEnvironment(
                    repository,
                    discover = { _, credential ->
                        if (credential == "wrong-token") {
                            throw GatewayException(GatewayErrorCategory.AUTHENTICATION_FAILED)
                        }
                        clientManifestCapabilities()
                    },
                )
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewayDetailClicked(betaConnection.id))
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailChangeValuesClicked)
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailMachineLabelChanged("mac-mini"))
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailCredentialChanged("wrong-token"))
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailSaveClicked)

                holder.awaitUiState("the detail failure") { state ->
                    val detail = state.gatewayDetail
                    detail != null && detail.errorCategory != null && !detail.isVerifying
                }

                val detail = requireNotNull(holder.uiState.value.gatewayDetail)
                assertEquals(EntryErrorCategory.AUTHENTICATION_FAILED, detail.errorCategory)
                assertTrue(detail.isEditing)
                assertEquals(listOf(betaConnection), repository.connections())
            } finally {
                holder.close()
            }
        }

    @Test
    fun a_storage_failure_while_saving_shows_the_save_failure_and_keeps_the_record() =
        runTest {
            val betaConnection = savedConnection("beta", "beta-token")
            val repository = RecordingSavedConnectionRepository(betaConnection)
            val env = TestEnvironment(repository)
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                repository.saveFailure = IllegalStateException("storage failure")
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewayDetailClicked(betaConnection.id))
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailChangeValuesClicked)
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailMachineLabelChanged("mac-mini"))
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailSaveClicked)

                holder.awaitUiState("the save failure") { state ->
                    state.gatewayDetail?.errorCategory == EntryErrorCategory.CREDENTIAL_STORAGE_FAILED
                }

                assertEquals(listOf(betaConnection), repository.connections())
            } finally {
                holder.close()
            }
        }

    @Test
    fun removing_a_non_active_connection_clears_only_its_data_and_leaves_the_active_session_list_untouched() =
        runTest {
            val defaultConnection = savedConnection("default", "default-token")
            val betaConnection = savedConnection("beta", "beta-token")
            val repository = RecordingSavedConnectionRepository(defaultConnection, betaConnection)
            val env = TestEnvironment(repository)
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                val sessionListBefore = requireNotNull(holder.uiState.value.sessionList)
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewayDetailClicked(betaConnection.id))
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailRemoveClicked)
                holder.awaitStateChangesApplied()
                assertTrue(holder.uiState.value.gatewayDetail?.isRemoveConfirmationOpen == true)

                holder.onEvent(GatewayUiEvent.Detail.ConfirmRemoveGatewayClicked)
                holder.awaitUiState("the remaining gateway list") { state ->
                    state.gatewayRoute == GatewayRoute.List && state.savedGateways.size == 1
                }

                val state = holder.uiState.value
                assertEquals(listOf(defaultConnection), repository.connections())
                assertEquals(defaultConnection.id, repository.activeConnection()?.id)
                assertEquals(listOf(betaConnection.id), env.clearedConnections)
                assertTrue(state.isConnected)
                assertEquals("https://gateway.example", state.endpoint)
                assertEquals(defaultConnection.id, holder.connectionScopeId())
                assertEquals(sessionListBefore.sessions, state.sessionList?.sessions)
                assertEquals(sessionListBefore.openedSession, state.sessionList?.openedSession)
                assertNull(state.gatewayDetail)
                assertNull(state.errorCategory)
            } finally {
                holder.close()
            }
        }

    @Test
    fun removing_the_active_connection_switches_to_the_next_one_and_reloads_its_sessions() =
        runTest {
            val defaultConnection = savedConnection("default", "default-token")
            val betaConnection = savedConnection("beta", "beta-token")
            val repository = RecordingSavedConnectionRepository(defaultConnection, betaConnection)
            val env = TestEnvironment(repository)
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewayDetailClicked(defaultConnection.id))
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailRemoveClicked)
                holder.onEvent(GatewayUiEvent.Detail.ConfirmRemoveGatewayClicked)

                holder.awaitUiState("the next active beta session list") { state ->
                    state.sessionList?.sessions?.any { session -> session.id.value == "session-beta-1" } == true
                }

                val state = holder.uiState.value
                assertEquals(listOf(betaConnection), repository.connections())
                assertEquals(betaConnection.id, repository.activeConnection()?.id)
                assertEquals(listOf(defaultConnection.id), env.clearedConnections)
                assertEquals("beta-token", state.bearerCredential)
                assertTrue(state.isConnected)
                assertFalse(state.isSettingsOpen)
                assertNull(state.gatewayRoute)
                assertEquals(betaConnection.id, holder.connectionScopeId())
                assertEquals("https://gateway.example/p/beta" to "beta-token", env.discovered.last())
            } finally {
                holder.close()
            }
        }

    @Test
    fun removing_the_last_connection_reaches_the_defined_empty_state() =
        runTest {
            val defaultConnection = savedConnection("default", "default-token")
            val repository = RecordingSavedConnectionRepository(defaultConnection)
            val env = TestEnvironment(repository)
            val holder = env.holder()

            try {
                env.connectDefault(holder)
                holder.onEvent(EntryUiEvent.OpenSettingsClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewaysClicked)
                holder.onEvent(GatewayUiEvent.Navigation.OpenGatewayDetailClicked(defaultConnection.id))
                holder.onEvent(GatewayUiEvent.Detail.GatewayDetailRemoveClicked)
                holder.onEvent(GatewayUiEvent.Detail.ConfirmRemoveGatewayClicked)

                holder.awaitUiState("the empty gateways state") { state ->
                    state.gatewayRoute == GatewayRoute.List && state.savedGateways.isEmpty()
                }

                val state = holder.uiState.value
                assertTrue(repository.connections().isEmpty())
                assertNull(repository.activeConnection())
                assertEquals(listOf(defaultConnection.id), env.clearedConnections)
                assertFalse(state.isConnected)
                assertFalse(state.isGatewayConnectionConfigured)
                assertNull(state.sessionList)
                assertTrue(state.isSettingsOpen)
                assertEquals(GatewayRoute.List, state.gatewayRoute)
                assertNull(state.gatewayDetail)
                assertNull(state.errorCategory)
                assertNull(env.recoveryConnections.last())
            } finally {
                holder.close()
            }
        }

    @Test
    fun startup_populates_the_saved_gateways_for_the_settings_summary() =
        runTest {
            val defaultConnection = savedConnection("default", "default-token")
            val betaConnection = savedConnection("beta", "beta-token")
            val repository = RecordingSavedConnectionRepository(defaultConnection, betaConnection)
            val env = TestEnvironment(repository)
            val holder =
                env.holder(
                    initialState = EntryState(isGatewayConnectionConfigured = true),
                    loadEntryState = {
                        EntryState(
                            isGatewayConnectionConfigured = true,
                            configuredEndpoint = defaultConnection.apiOrigin,
                            configuredCredential = "default-token",
                        )
                    },
                )

            try {
                holder.awaitStartupApplied()

                val state = holder.uiState.value
                assertEquals(listOf("default", "beta"), state.savedGateways.map { gateway -> gateway.profileName })
                assertTrue(state.savedGateways.first().isActive)
            } finally {
                holder.close()
            }
        }

    private class TestEnvironment(
        val repository: RecordingSavedConnectionRepository,
        val discover: (String, String) -> GatewayCapabilities = { _, _ -> clientManifestCapabilities() },
    ) {
        val discovered = mutableListOf<Pair<String, String>>()
        val clearedConnections = mutableListOf<ConnectionId>()
        val recoveryConnections = mutableListOf<ConnectionId?>()
        private val gateways =
            mapOf(
                "default-token" to
                    FakeSessionGateway().apply {
                        enqueueList(
                            SessionPage(
                                listOf(
                                    Session(
                                        id = SessionId("session-default-1"),
                                        title = "Alpha Default Session",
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
                                title = "Alpha Default Session",
                                preview = "Synthetic preview",
                                pinned = false,
                            )
                        openedHistory =
                            SessionHistory(
                                SessionId("session-default-1"),
                                listOf(
                                    GatewayHistoryMessage("message-default-1", "assistant", "Default profile reply"),
                                ),
                            )
                    },
                "beta-token" to
                    FakeSessionGateway().apply {
                        enqueueList(
                            SessionPage(
                                listOf(
                                    Session(
                                        id = SessionId("session-beta-1"),
                                        title = "Beta Profile Session",
                                        preview = "Synthetic preview",
                                        pinned = false,
                                    ),
                                ),
                                null,
                            ),
                        )
                        openedSession =
                            Session(
                                id = SessionId("session-beta-1"),
                                title = "Beta Profile Session",
                                preview = "Synthetic preview",
                                pinned = false,
                            )
                        openedHistory =
                            SessionHistory(
                                SessionId("session-beta-1"),
                                listOf(GatewayHistoryMessage("message-beta-1", "assistant", "Beta profile reply")),
                            )
                    },
            )

        fun holder(
            initialState: EntryState = defaultInitialState(),
            loadEntryState: (suspend () -> EntryState)? = null,
        ): EntryStateHolder {
            val verifier =
                VerifySavedGatewayConnection(repository, clock = { VERIFIED_AT_MILLIS }) { endpoint, credential ->
                    discovered += endpoint to credential
                    discover(endpoint, credential)
                }
            return EntryStateHolder(
                initialState = initialState,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                sessionGatewayFactory = { _, credential -> gateways.getValue(credential) },
                dependencies =
                    EntryStateHolderDependencies(
                        loadEntryState = loadEntryState,
                        savedConnectionRepository = repository,
                        savedConnectionVerifier = verifier,
                        addSavedGatewayConnection = AddSavedGatewayConnection(repository, verifier),
                        updateSavedGatewayConnection = UpdateSavedGatewayConnection(repository, verifier),
                        switchGatewayConnection = SwitchGatewayConnection(repository),
                        removeSavedGatewayConnection =
                            RemoveSavedGatewayConnection(repository) { connectionId ->
                                clearedConnections += connectionId
                            },
                        activeConnectionId = { repository.activeConnection()?.id },
                        updateRunRecoveryConnection = { connectionId -> recoveryConnections += connectionId },
                    ),
            )
        }

        private fun defaultInitialState(): EntryState {
            val active = repository.activeConnection()
            return if (active == null) {
                EntryState(isGatewayConnectionConfigured = false)
            } else {
                EntryState(
                    isGatewayConnectionConfigured = true,
                    configuredEndpoint = active.apiOrigin,
                    configuredCredential = active.credential.orEmpty(),
                )
            }
        }

        suspend fun connectDefault(holder: EntryStateHolder) {
            holder.onEvent(EntryUiEvent.VerifyGatewayConnectionClicked)
            val sessionId =
                if (repository.activeConnection()?.credential == "beta-token") {
                    "session-beta-1"
                } else {
                    "session-default-1"
                }
            awaitSessions(holder, sessionId)
            holder.awaitStateChangesApplied()
        }
    }

    private fun savedConnection(
        profileName: String,
        credential: String?,
    ): SavedGatewayConnection =
        SavedGatewayConnection(
            id = ConnectionId.forConnection("https://gateway.example", profileName),
            machineLabel = SavedGatewayConnection.machineLabelFor("https://gateway.example"),
            instance = InstanceIdentity(origin = "https://gateway.example"),
            apiOrigin = "https://gateway.example",
            profileName = profileName,
            credential = credential,
            lastVerifiedAtMillis = INITIAL_VERIFIED_AT_MILLIS,
        )

    private class RecordingSavedConnectionRepository(
        vararg initial: SavedGatewayConnection,
    ) : SavedGatewayConnectionRepository {
        private var connections = initial.toList()
        private var activeId: ConnectionId? = initial.firstOrNull()?.id
        val saved = mutableListOf<SavedGatewayConnection>()
        var saveFailure: RuntimeException? = null

        override fun snapshot(): GatewayConnectionSnapshot = GatewayConnectionSnapshot(connections, activeId)

        override fun save(connection: SavedGatewayConnection) {
            saveFailure?.let { failure -> throw failure }
            saved += connection
            connections =
                if (connections.any { existing -> existing.id == connection.id }) {
                    connections.map { existing -> if (existing.id == connection.id) connection else existing }
                } else {
                    connections + connection
                }
            if (activeId == null) activeId = connection.id
        }

        override fun switchActive(connectionId: ConnectionId) {
            require(connections.any { connection -> connection.id == connectionId }) {
                "Unknown saved connection."
            }
            activeId = connectionId
        }

        override fun remove(connectionId: ConnectionId) {
            val remaining = connections.filterNot { connection -> connection.id == connectionId }
            if (remaining.size == connections.size) return
            connections = remaining
            if (activeId == connectionId) activeId = remaining.firstOrNull()?.id
        }
    }

    private companion object {
        const val INITIAL_VERIFIED_AT_MILLIS = 1_000L
        const val VERIFIED_AT_MILLIS = 1_000L
    }
}
