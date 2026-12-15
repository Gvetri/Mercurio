package org.mercurio.client.feature.entry.application

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayConnectionPersistenceException
import org.mercurio.client.feature.entry.domain.GatewayConnectionSnapshot
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository

class GatewayProfileConnectionUseCasesTest {
    @Test
    fun adding_a_named_profile_verifies_the_profile_route_and_switches_active_to_it() {
        val existing = savedConnection(profileName = "default", credential = "default-token")
        val repository = RecordingSavedConnectionRepository(existing)
        var receivedEndpoint: String? = null
        var receivedCredential: String? = null
        val useCase =
            addUseCase(repository) { endpoint, credential ->
                receivedEndpoint = endpoint
                receivedCredential = credential
                manifestCapabilities()
            }

        val result =
            useCase.execute(
                AddSavedGatewayConnectionRequest(
                    endpoint = "https://Gateway.Example:443/",
                    profileName = "beta",
                    machineLabel = "",
                    bearerCredential = "beta-token",
                ),
            )

        assertEquals("https://gateway.example/p/beta", receivedEndpoint)
        assertEquals("beta-token", receivedCredential)
        val added = result.connection
        assertEquals(ConnectionId.forConnection("https://gateway.example", "beta"), added.id)
        assertEquals("gateway.example", added.machineLabel)
        assertEquals(InstanceIdentity(origin = "https://gateway.example"), added.instance)
        assertEquals("https://gateway.example", added.apiOrigin)
        assertEquals("beta", added.profileName)
        assertEquals("beta-token", added.credential)
        assertEquals(added.id, repository.activeConnection()?.id)
        assertEquals(listOf("default", "beta"), repository.connections().map { it.profileName })
        val persisted = repository.connections().single { it.id == added.id }
        assertEquals(ADDED_VERIFIED_AT_MILLIS, persisted.lastVerifiedAtMillis)
        assertEquals("beta-token", persisted.credential)
    }

    @Test
    fun a_blank_profile_name_adds_the_default_profile_on_the_bare_route() {
        val repository = RecordingSavedConnectionRepository()
        var receivedEndpoint: String? = null
        val useCase =
            addUseCase(repository) { endpoint, _ ->
                receivedEndpoint = endpoint
                manifestCapabilities()
            }

        val result =
            useCase.execute(
                AddSavedGatewayConnectionRequest(
                    endpoint = "https://gateway.example",
                    profileName = "   ",
                    machineLabel = "  ",
                    bearerCredential = "default-token",
                ),
            )

        assertEquals("https://gateway.example", receivedEndpoint)
        assertEquals("default", result.connection.profileName)
        assertEquals(ConnectionId.forConnection("https://gateway.example", "default"), result.connection.id)
        assertEquals("gateway.example", result.connection.machineLabel)
        assertEquals(result.connection.id, repository.activeConnection()?.id)
    }

    @Test
    fun an_explicit_machine_label_is_saved_as_typed() {
        val repository = RecordingSavedConnectionRepository()
        val useCase = addUseCase(repository) { _, _ -> manifestCapabilities() }

        val result =
            useCase.execute(
                AddSavedGatewayConnectionRequest(
                    endpoint = "https://gateway.example",
                    profileName = "beta",
                    machineLabel = "  mac-mini  ",
                    bearerCredential = "beta-token",
                ),
            )

        assertEquals("mac-mini", result.connection.machineLabel)
        assertEquals("mac-mini", repository.connections().single().machineLabel)
    }

    @Test
    fun adding_with_a_discovered_install_id_and_dashboard_origin_stores_the_instance_identity() {
        val repository = RecordingSavedConnectionRepository()
        val useCase = addUseCase(repository) { _, _ -> manifestCapabilities() }

        val result =
            useCase.execute(
                AddSavedGatewayConnectionRequest(
                    endpoint = "https://gateway.example",
                    profileName = "beta",
                    machineLabel = "",
                    bearerCredential = "beta-token",
                    installId = "  synthetic-install-1  ",
                    dashboardOrigin = "https://Gateway.Example/",
                ),
            )

        val added = result.connection
        assertEquals(
            InstanceIdentity(installId = "synthetic-install-1", origin = "https://gateway.example"),
            added.instance,
        )
        assertEquals("https://gateway.example", added.dashboardOrigin)
        assertEquals(ConnectionId.forConnection("https://gateway.example", "beta"), added.id)
        val saved = repository.connections().single()
        assertEquals(added.instance, saved.instance)
        assertEquals("https://gateway.example", saved.dashboardOrigin)
    }

    @Test
    fun adding_treats_a_blank_install_id_and_blank_dashboard_origin_as_absent() {
        val repository = RecordingSavedConnectionRepository()
        val useCase = addUseCase(repository) { _, _ -> manifestCapabilities() }

        val result =
            useCase.execute(
                AddSavedGatewayConnectionRequest(
                    endpoint = "https://gateway.example",
                    profileName = "beta",
                    machineLabel = "",
                    bearerCredential = "beta-token",
                    installId = "   ",
                    dashboardOrigin = "   ",
                ),
            )

        assertEquals(InstanceIdentity(origin = "https://gateway.example"), result.connection.instance)
        assertNull(result.connection.dashboardOrigin)
    }

    @Test
    fun adding_without_a_discovered_identity_keeps_the_origin_fallback() {
        val repository = RecordingSavedConnectionRepository()
        val useCase = addUseCase(repository) { _, _ -> manifestCapabilities() }

        val result =
            useCase.execute(
                AddSavedGatewayConnectionRequest(
                    endpoint = "https://gateway.example",
                    profileName = "beta",
                    machineLabel = "",
                    bearerCredential = "beta-token",
                ),
            )

        assertEquals(InstanceIdentity(origin = "https://gateway.example"), result.connection.instance)
        assertNull(result.connection.dashboardOrigin)
    }

    @Test
    fun a_wrong_key_leaves_the_existing_saved_connections_and_active_choice_untouched() {
        val existing = savedConnection(profileName = "default", credential = "default-token")
        val repository = RecordingSavedConnectionRepository(existing)
        val useCase =
            addUseCase(repository) { _, _ ->
                throw GatewayException(GatewayErrorCategory.AUTHENTICATION_FAILED)
            }

        val error =
            captureGatewayFailure {
                useCase.execute(
                    AddSavedGatewayConnectionRequest(
                        endpoint = "https://gateway.example",
                        profileName = "beta",
                        machineLabel = "",
                        bearerCredential = "wrong-token",
                    ),
                )
            }

        assertEquals(GatewayErrorCategory.AUTHENTICATION_FAILED, error.category)
        assertEquals(listOf(existing), repository.connections())
        assertEquals(existing.id, repository.activeConnection()?.id)
        assertTrue(repository.saves.isEmpty())
        assertTrue(repository.switches.isEmpty())
    }

    @Test
    fun an_unserved_profile_failure_leaves_the_existing_saved_connections_untouched() {
        val existing = savedConnection(profileName = "default", credential = "default-token")
        val repository = RecordingSavedConnectionRepository(existing)
        val useCase =
            addUseCase(repository) { _, _ ->
                throw GatewayException(GatewayErrorCategory.PROFILE_NOT_SERVED)
            }

        val error =
            captureGatewayFailure {
                useCase.execute(
                    AddSavedGatewayConnectionRequest(
                        endpoint = "https://gateway.example",
                        profileName = "missing",
                        machineLabel = "",
                        bearerCredential = "beta-token",
                    ),
                )
            }

        assertEquals(GatewayErrorCategory.PROFILE_NOT_SERVED, error.category)
        assertEquals(listOf(existing), repository.connections())
        assertTrue(repository.saves.isEmpty())
        assertTrue(repository.switches.isEmpty())
    }

    @Test
    fun an_invalid_profile_name_fails_before_any_network_call() {
        val repository = RecordingSavedConnectionRepository()
        var discoveryCalls = 0
        val useCase =
            addUseCase(repository) { _, _ ->
                discoveryCalls += 1
                manifestCapabilities()
            }

        val error =
            captureGatewayFailure {
                useCase.execute(
                    AddSavedGatewayConnectionRequest(
                        endpoint = "https://gateway.example",
                        profileName = "Bad/Name",
                        machineLabel = "",
                        bearerCredential = "beta-token",
                    ),
                )
            }

        assertEquals(GatewayErrorCategory.INVALID_PROFILE_NAME, error.category)
        assertEquals(0, discoveryCalls)
        assertTrue(repository.connections().isEmpty())
    }

    @Test
    fun an_invalid_address_fails_before_any_network_call_and_before_validation_of_the_profile() {
        val repository = RecordingSavedConnectionRepository()
        var discoveryCalls = 0
        val useCase =
            addUseCase(repository) { _, _ ->
                discoveryCalls += 1
                manifestCapabilities()
            }

        val error =
            captureGatewayFailure {
                useCase.execute(
                    AddSavedGatewayConnectionRequest(
                        endpoint = "http://gateway.example",
                        profileName = "Bad/Name",
                        machineLabel = "",
                        bearerCredential = "beta-token",
                    ),
                )
            }

        assertEquals(GatewayErrorCategory.INVALID_ADDRESS, error.category)
        assertEquals(0, discoveryCalls)
    }

    @Test
    fun a_blank_credential_fails_before_any_network_call() {
        val repository = RecordingSavedConnectionRepository()
        var discoveryCalls = 0
        val useCase =
            addUseCase(repository) { _, _ ->
                discoveryCalls += 1
                manifestCapabilities()
            }

        val error =
            captureGatewayFailure {
                useCase.execute(
                    AddSavedGatewayConnectionRequest(
                        endpoint = "https://gateway.example",
                        profileName = "beta",
                        machineLabel = "",
                        bearerCredential = "   ",
                    ),
                )
            }

        assertEquals(GatewayErrorCategory.AUTHENTICATION_FAILED, error.category)
        assertEquals(0, discoveryCalls)
        assertTrue(repository.connections().isEmpty())
    }

    @Test
    fun adding_persists_the_verified_time_through_the_verification_use_case() {
        val repository = RecordingSavedConnectionRepository()
        val useCase = addUseCase(repository) { _, _ -> manifestCapabilities() }

        useCase.execute(
            AddSavedGatewayConnectionRequest(
                endpoint = "https://gateway.example",
                profileName = "beta",
                machineLabel = "",
                bearerCredential = "beta-token",
            ),
        )

        val saved = repository.connections().single()
        assertEquals(ADDED_VERIFIED_AT_MILLIS, saved.lastVerifiedAtMillis)
        assertEquals(1, repository.saves.size)
    }

    @Test
    fun a_persistence_failure_propagates_and_keeps_the_active_connection() {
        val existing = savedConnection(profileName = "default", credential = "default-token")
        val repository = RecordingSavedConnectionRepository(existing)
        repository.saveFailure = IllegalStateException("storage failure")
        val useCase = addUseCase(repository) { _, _ -> manifestCapabilities() }

        val failure =
            runCatching {
                useCase.execute(
                    AddSavedGatewayConnectionRequest(
                        endpoint = "https://gateway.example",
                        profileName = "beta",
                        machineLabel = "",
                        bearerCredential = "beta-token",
                    ),
                )
            }.exceptionOrNull()

        assertTrue(failure is GatewayConnectionPersistenceException)
        assertEquals(existing.id, repository.activeConnection()?.id)
        assertTrue(repository.switches.isEmpty())
    }

    @Test
    fun updating_a_connection_verifies_the_new_credential_and_keeps_the_active_choice() {
        val existing = savedConnection(profileName = "beta", credential = "old-token")
        val repository = RecordingSavedConnectionRepository(existing)
        var receivedEndpoint: String? = null
        var receivedCredential: String? = null
        val verifier =
            VerifySavedGatewayConnection(repository, clock = { REVERIFIED_AT_MILLIS }) { endpoint, credential ->
                receivedEndpoint = endpoint
                receivedCredential = credential
                manifestCapabilities()
            }
        val useCase = UpdateSavedGatewayConnection(repository, verifier)

        val result =
            useCase.execute(
                UpdateSavedGatewayConnectionRequest(
                    connectionId = existing.id,
                    machineLabel = "  office-box ",
                    bearerCredential = "new-token",
                ),
            )

        assertEquals("https://gateway.example/p/beta", receivedEndpoint)
        assertEquals("new-token", receivedCredential)
        assertEquals("office-box", result.connection.machineLabel)
        assertEquals("new-token", result.connection.credential)
        val saved = repository.connections().single()
        assertEquals(existing.id, saved.id)
        assertEquals("office-box", saved.machineLabel)
        assertEquals("new-token", saved.credential)
        assertEquals(REVERIFIED_AT_MILLIS, saved.lastVerifiedAtMillis)
        assertEquals(existing.id, repository.activeConnection()?.id)
        assertTrue(repository.switches.isEmpty())
    }

    @Test
    fun updating_with_a_blank_credential_keeps_the_saved_credential() {
        val existing = savedConnection(profileName = "beta", credential = "working-token")
        val repository = RecordingSavedConnectionRepository(existing)
        var receivedCredential: String? = null
        val verifier =
            VerifySavedGatewayConnection(repository, clock = { REVERIFIED_AT_MILLIS }) { _, credential ->
                receivedCredential = credential
                manifestCapabilities()
            }
        val useCase = UpdateSavedGatewayConnection(repository, verifier)

        useCase.execute(
            UpdateSavedGatewayConnectionRequest(
                connectionId = existing.id,
                machineLabel = "",
                bearerCredential = "  ",
            ),
        )

        assertEquals("working-token", receivedCredential)
        val saved = repository.connections().single()
        assertEquals("gateway.example", saved.machineLabel)
        assertEquals("working-token", saved.credential)
    }

    @Test
    fun updating_an_unknown_connection_is_rejected() {
        val repository = RecordingSavedConnectionRepository()
        val verifier = VerifySavedGatewayConnection(repository) { _, _ -> manifestCapabilities() }
        val useCase = UpdateSavedGatewayConnection(repository, verifier)

        val failure =
            runCatching {
                useCase.execute(
                    UpdateSavedGatewayConnectionRequest(
                        connectionId = ConnectionId("missing"),
                        machineLabel = "label",
                        bearerCredential = "token",
                    ),
                )
            }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun a_rejected_credential_on_update_keeps_the_stored_label_and_credential() {
        val existing =
            SavedGatewayConnection(
                id = ConnectionId.forConnection("https://gateway.example", "beta"),
                machineLabel = "mac-mini",
                instance = InstanceIdentity(origin = "https://gateway.example"),
                apiOrigin = "https://gateway.example",
                profileName = "beta",
                credential = "working-token",
                lastVerifiedAtMillis = INITIAL_VERIFIED_AT_MILLIS,
            )
        val repository = RecordingSavedConnectionRepository(existing)
        val verifier =
            VerifySavedGatewayConnection(repository, clock = { REVERIFIED_AT_MILLIS }) { _, _ ->
                throw GatewayException(GatewayErrorCategory.AUTHENTICATION_FAILED)
            }
        val useCase = UpdateSavedGatewayConnection(repository, verifier)

        val error =
            captureGatewayFailure {
                useCase.execute(
                    UpdateSavedGatewayConnectionRequest(
                        connectionId = existing.id,
                        machineLabel = "new-label",
                        bearerCredential = "wrong-token",
                    ),
                )
            }

        assertEquals(GatewayErrorCategory.AUTHENTICATION_FAILED, error.category)
        assertEquals(listOf(existing), repository.connections())
        assertTrue(repository.saves.isEmpty())
    }

    @Test
    fun switching_active_selects_an_existing_saved_connection() {
        val first = savedConnection(profileName = "default", credential = "default-token")
        val second = savedConnection(profileName = "beta", credential = "beta-token")
        val repository = RecordingSavedConnectionRepository(first, second)

        val switched = SwitchGatewayConnection(repository).execute(second.id)

        assertEquals(second, switched)
        assertEquals(second.id, repository.activeConnection()?.id)
        assertEquals(listOf(second.id), repository.switches)
        assertEquals(listOf(first, second), repository.connections())
    }

    @Test
    fun switching_to_an_unknown_connection_is_rejected_without_changing_the_active_connection() {
        val first = savedConnection(profileName = "default", credential = "default-token")
        val repository = RecordingSavedConnectionRepository(first)

        val failure =
            runCatching {
                SwitchGatewayConnection(repository).execute(ConnectionId("missing"))
            }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(first.id, repository.activeConnection()?.id)
        assertTrue(repository.switches.isEmpty())
    }

    @Test
    fun removing_a_non_active_connection_clears_only_its_data_and_keeps_the_active_connection() =
        runTest {
            val first = savedConnection(profileName = "default", credential = "default-token")
            val second = savedConnection(profileName = "beta", credential = "beta-token")
            val repository = RecordingSavedConnectionRepository(first, second)
            val cleared = mutableListOf<ConnectionId>()

            RemoveSavedGatewayConnection(repository) { connectionId -> cleared += connectionId }.execute(second.id)

            assertEquals(listOf(first), repository.connections())
            assertEquals(first.id, repository.activeConnection()?.id)
            assertEquals(listOf(second.id), cleared)
        }

    @Test
    fun removing_the_active_connection_activates_the_next_one_and_clears_only_its_data() =
        runTest {
            val first = savedConnection(profileName = "default", credential = "default-token")
            val second = savedConnection(profileName = "beta", credential = "beta-token")
            val repository = RecordingSavedConnectionRepository(first, second)
            val cleared = mutableListOf<ConnectionId>()

            RemoveSavedGatewayConnection(repository) { connectionId -> cleared += connectionId }.execute(first.id)

            assertEquals(listOf(second), repository.connections())
            assertEquals(second.id, repository.activeConnection()?.id)
            assertEquals(listOf(first.id), cleared)
        }

    @Test
    fun removing_the_last_connection_leaves_no_active_connection() =
        runTest {
            val only = savedConnection(profileName = "default", credential = "default-token")
            val repository = RecordingSavedConnectionRepository(only)
            val cleared = mutableListOf<ConnectionId>()

            RemoveSavedGatewayConnection(repository) { connectionId -> cleared += connectionId }.execute(only.id)

            assertTrue(repository.connections().isEmpty())
            assertNull(repository.activeConnection())
            assertEquals(listOf(only.id), cleared)
        }

    @Test
    fun the_removal_still_clears_scoped_data_when_the_repository_removal_fails() =
        runTest {
            val only = savedConnection(profileName = "default", credential = "default-token")
            val repository = RecordingSavedConnectionRepository(only)
            repository.removeFailure = IllegalStateException("remove failed")
            var cleared: ConnectionId? = null

            val failure =
                runCatching {
                    RemoveSavedGatewayConnection(repository) { connectionId -> cleared = connectionId }.execute(only.id)
                }.exceptionOrNull()

            assertTrue(failure is IllegalStateException)
            assertEquals(only.id, cleared)
        }

    @Test
    fun a_cleanup_failure_propagates_and_a_failed_removal_keeps_the_earlier_failure() =
        runTest {
            val only = savedConnection(profileName = "default", credential = "default-token")
            val repository = RecordingSavedConnectionRepository(only)

            val cleanupFailure =
                runCatching {
                    RemoveSavedGatewayConnection(repository) { error("cleanup failed") }.execute(only.id)
                }.exceptionOrNull()
            assertTrue(cleanupFailure is IllegalStateException)
            assertTrue(repository.connections().isEmpty())

            val second = savedConnection(profileName = "default", credential = "default-token")
            val failingRepository = RecordingSavedConnectionRepository(second)
            failingRepository.removeFailure = IllegalArgumentException("remove failed")
            val bothFailed =
                runCatching {
                    RemoveSavedGatewayConnection(failingRepository) { error("cleanup failed") }.execute(second.id)
                }.exceptionOrNull()
            assertTrue(bothFailed is IllegalArgumentException)
            assertEquals(listOf(second), failingRepository.connections())
        }

    @Test
    fun a_cancelled_cleanup_hook_reports_cancellation() =
        runTest {
            val only = savedConnection(profileName = "default", credential = "default-token")
            val repository = RecordingSavedConnectionRepository(only)

            val failure =
                runCatching {
                    RemoveSavedGatewayConnection(repository) { throw CancellationException("stopped") }.execute(only.id)
                }.exceptionOrNull()

            assertTrue(failure is CancellationException)
            assertTrue(repository.connections().isEmpty())
        }

    @Test
    fun the_default_removal_hook_still_removes_the_connection() =
        runTest {
            val only = savedConnection(profileName = "default", credential = "default-token")
            val repository = RecordingSavedConnectionRepository(only)

            RemoveSavedGatewayConnection(repository).execute(only.id)

            assertTrue(repository.connections().isEmpty())
        }

    private fun addUseCase(
        repository: SavedGatewayConnectionRepository,
        discover: (String, String) -> GatewayCapabilities,
    ): AddSavedGatewayConnection {
        val verifier =
            VerifySavedGatewayConnection(repository, clock = {
                ADDED_VERIFIED_AT_MILLIS
            }, discoverCapabilities = discover)
        return AddSavedGatewayConnection(repository, verifier)
    }

    private fun captureGatewayFailure(block: () -> Unit): GatewayException {
        try {
            block()
        } catch (error: GatewayException) {
            return error
        }
        throw AssertionError("Expected GatewayException")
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
        private var snapshot =
            GatewayConnectionSnapshot(
                connections = initial.toList(),
                activeConnectionId = initial.firstOrNull()?.id,
            )
        val saves = mutableListOf<SavedGatewayConnection>()
        val switches = mutableListOf<ConnectionId>()
        var saveFailure: RuntimeException? = null
        var removeFailure: RuntimeException? = null

        override fun snapshot(): GatewayConnectionSnapshot = snapshot

        override fun save(connection: SavedGatewayConnection) {
            saveFailure?.let { failure -> throw failure }
            saves += connection
            val replaced =
                snapshot.connections.map { saved -> if (saved.id == connection.id) connection else saved }
            val connections =
                if (snapshot.connections.any { saved -> saved.id == connection.id }) replaced else replaced + connection
            snapshot =
                snapshot.copy(
                    connections = connections,
                    activeConnectionId = snapshot.activeConnectionId ?: connection.id,
                )
        }

        override fun switchActive(connectionId: ConnectionId) {
            require(snapshot.connections.any { connection -> connection.id == connectionId }) {
                "Unknown saved connection."
            }
            switches += connectionId
            snapshot = snapshot.copy(activeConnectionId = connectionId)
        }

        override fun remove(connectionId: ConnectionId) {
            removeFailure?.let { failure -> throw failure }
            val remaining = snapshot.connections.filterNot { connection -> connection.id == connectionId }
            val nextActive =
                if (snapshot.activeConnectionId == connectionId) {
                    remaining.firstOrNull()?.id
                } else {
                    snapshot.activeConnectionId
                }
            snapshot = GatewayConnectionSnapshot(remaining, nextActive)
        }
    }

    private companion object {
        const val ADDED_VERIFIED_AT_MILLIS = 5_000L
    }
}
