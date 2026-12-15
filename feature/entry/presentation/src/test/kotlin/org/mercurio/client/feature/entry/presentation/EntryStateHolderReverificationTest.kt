package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.application.EntryState
import org.mercurio.client.feature.entry.application.SingleFlightConnectionReverifier
import org.mercurio.client.feature.entry.application.VerifySavedGatewayConnection
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayConnectionSnapshot
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository

class EntryStateHolderReverificationTest {
    @Test
    fun the_first_foreground_entry_does_not_reverify_a_saved_connection() =
        runTest {
            val connection = savedConnection()
            val repository = FakeSavedConnectionRepository(connection)
            var discoveryCalls = 0
            val holder =
                reverificationHolder(repository) { _, _ ->
                    discoveryCalls += 1
                    manifestCapabilities()
                }

            holder.onEvent(EntryUiEvent.AppEnteredForeground)
            holder.awaitStateChangesApplied()

            assertEquals(0, discoveryCalls)
            assertEquals(listOf(connection), repository.connections())
            assertEquals(connection, repository.activeConnection())
            assertNull(holder.uiState.value.errorCategory)
            holder.close()
        }

    @Test
    fun returning_to_foreground_verifies_the_saved_profile_once_and_clears_the_warning() =
        runTest {
            val connection = savedConnection(profileName = "records-dev", credential = "profile-token")
            val repository = FakeSavedConnectionRepository(connection)
            var failure: GatewayException? = GatewayException(GatewayErrorCategory.PROFILE_NOT_SERVED)
            var discoveryCalls = 0
            val received = mutableListOf<Pair<String, String>>()
            val holder =
                reverificationHolder(repository) { endpoint, credential ->
                    discoveryCalls += 1
                    received += endpoint to credential
                    failure?.let { error -> throw error }
                    manifestCapabilities()
                }
            holder.onEvent(EntryUiEvent.AppEnteredForeground)
            holder.awaitStateChangesApplied()

            holder.onEvent(EntryUiEvent.AppEnteredBackground)
            holder.onEvent(EntryUiEvent.AppEnteredForeground)
            holder.awaitStateChangesApplied()

            assertEquals(1, discoveryCalls)
            assertEquals("https://gateway.example/p/records-dev" to "profile-token", received.single())
            assertEquals(EntryErrorCategory.PROFILE_NOT_SERVED, holder.uiState.value.errorCategory)
            assertEquals(connection, repository.activeConnection())

            failure = null
            holder.onEvent(EntryUiEvent.AppEnteredBackground)
            holder.onEvent(EntryUiEvent.AppEnteredForeground)
            holder.awaitStateChangesApplied()

            assertEquals(2, discoveryCalls)
            assertNull(holder.uiState.value.errorCategory)
            val verified = requireNotNull(repository.activeConnection())
            assertEquals(connection.id, verified.id)
            assertEquals("records-dev", verified.profileName)
            assertEquals("profile-token", verified.credential)
            assertEquals(VERIFIED_AT, verified.lastVerifiedAtMillis)
            holder.close()
        }

    @Test
    fun a_failed_reverification_keeps_the_saved_record_and_surfaces_the_category() =
        runTest {
            listOf(
                GatewayErrorCategory.AUTHENTICATION_FAILED to EntryErrorCategory.AUTHENTICATION_FAILED,
                GatewayErrorCategory.PROFILE_NOT_SERVED to EntryErrorCategory.PROFILE_NOT_SERVED,
                GatewayErrorCategory.GATEWAY_REQUEST_FAILED to EntryErrorCategory.GATEWAY_REQUEST_FAILED,
            ).forEach { (category, expected) ->
                val connection = savedConnection(profileName = "beta", credential = "beta-token")
                val repository = FakeSavedConnectionRepository(connection)
                var discoveryCalls = 0
                val holder =
                    reverificationHolder(repository) { _, _ ->
                        discoveryCalls += 1
                        throw GatewayException(category)
                    }
                holder.onEvent(EntryUiEvent.AppEnteredForeground)
                holder.awaitStateChangesApplied()
                holder.onEvent(EntryUiEvent.AppEnteredBackground)
                holder.onEvent(EntryUiEvent.AppEnteredForeground)
                holder.awaitStateChangesApplied()

                assertEquals("category=$category", 1, discoveryCalls)
                assertEquals(expected, holder.uiState.value.errorCategory)
                assertEquals(listOf(connection), repository.connections())
                assertEquals(connection, repository.activeConnection())
                assertTrue(holder.uiState.value.isGatewayConnectionConfigured)
                holder.close()
            }
        }

    @Test
    fun repeated_foreground_entries_and_result_application_do_not_loop() =
        runTest {
            val connection = savedConnection()
            val repository = FakeSavedConnectionRepository(connection)
            var discoveryCalls = 0
            val holder =
                reverificationHolder(repository) { _, _ ->
                    discoveryCalls += 1
                    manifestCapabilities()
                }
            holder.onEvent(EntryUiEvent.AppEnteredForeground)
            holder.awaitStateChangesApplied()
            holder.onEvent(EntryUiEvent.AppEnteredBackground)
            holder.onEvent(EntryUiEvent.AppEnteredForeground)
            holder.awaitStateChangesApplied()
            holder.awaitStateChangesApplied()
            holder.onEvent(EntryUiEvent.AppEnteredForeground)
            holder.awaitStateChangesApplied()

            assertEquals(1, discoveryCalls)
            holder.close()
        }

    @Test
    fun storage_failures_during_reverification_surface_without_losing_the_connection() =
        runTest {
            val connection = savedConnection()
            val repository =
                FakeSavedConnectionRepository(connection).apply {
                    saveFailure = IllegalStateException("storage failure")
                }
            var discoveryCalls = 0
            val holder =
                reverificationHolder(repository) { _, _ ->
                    discoveryCalls += 1
                    manifestCapabilities()
                }
            holder.onEvent(EntryUiEvent.AppEnteredForeground)
            holder.awaitStateChangesApplied()
            holder.onEvent(EntryUiEvent.AppEnteredBackground)
            holder.onEvent(EntryUiEvent.AppEnteredForeground)
            holder.awaitStateChangesApplied()

            assertEquals(1, discoveryCalls)
            assertEquals(EntryErrorCategory.CREDENTIAL_STORAGE_FAILED, holder.uiState.value.errorCategory)
            assertEquals(connection, repository.activeConnection())
            assertEquals(listOf(connection), repository.connections())
            holder.close()
        }

    @Test
    fun returning_to_foreground_without_a_saved_connection_starts_no_request() =
        runTest {
            val repository = FakeSavedConnectionRepository()
            var discoveryCalls = 0
            val holder =
                reverificationHolder(repository) { _, _ ->
                    discoveryCalls += 1
                    manifestCapabilities()
                }
            holder.onEvent(EntryUiEvent.AppEnteredForeground)
            holder.awaitStateChangesApplied()
            holder.onEvent(EntryUiEvent.AppEnteredBackground)
            holder.onEvent(EntryUiEvent.AppEnteredForeground)
            holder.awaitStateChangesApplied()

            assertEquals(0, discoveryCalls)
            assertNull(holder.uiState.value.errorCategory)
            assertTrue(repository.connections().isEmpty())
            holder.close()
        }

    private fun reverificationHolder(
        repository: FakeSavedConnectionRepository,
        discoverCapabilities: (String, String) -> GatewayCapabilities,
    ): EntryStateHolder =
        EntryStateHolder(
            initialState =
                EntryState(
                    isGatewayConnectionConfigured = true,
                    configuredEndpoint = "https://gateway.example",
                    configuredCredential = "existing-token",
                ),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            dependencies =
                EntryStateHolderDependencies(
                    savedConnectionReverifier =
                        SingleFlightConnectionReverifier(
                            repository,
                            VerifySavedGatewayConnection(
                                repository = repository,
                                clock = { VERIFIED_AT },
                                discoverCapabilities = discoverCapabilities,
                            ),
                        ),
                ),
        )

    private fun manifestCapabilities(): GatewayCapabilities =
        GatewayCapabilities(PublicBetaGatewayCapabilityManifest.current.requiredEndpoints)

    private fun savedConnection(
        profileName: String = "default",
        credential: String = "existing-token",
    ): SavedGatewayConnection =
        SavedGatewayConnection(
            id = ConnectionId.forConnection("https://gateway.example", profileName),
            machineLabel = "gateway.example",
            instance = InstanceIdentity(origin = "https://gateway.example"),
            apiOrigin = "https://gateway.example",
            profileName = profileName,
            credential = credential,
            lastVerifiedAtMillis = INITIAL_VERIFIED_AT,
        )

    private class FakeSavedConnectionRepository(
        initial: SavedGatewayConnection? = null,
    ) : SavedGatewayConnectionRepository {
        private var current = GatewayConnectionSnapshot(initial?.let(::listOf).orEmpty(), initial?.id)
        var saveFailure: RuntimeException? = null
        private val saved = mutableListOf<SavedGatewayConnection>()

        override fun snapshot(): GatewayConnectionSnapshot = current

        override fun save(connection: SavedGatewayConnection) {
            saveFailure?.let { failure -> throw failure }
            saved += connection
            current = GatewayConnectionSnapshot(listOf(connection), connection.id)
        }

        override fun switchActive(connectionId: ConnectionId) = Unit

        override fun remove(connectionId: ConnectionId) = Unit
    }

    private companion object {
        const val INITIAL_VERIFIED_AT = 1_000L
        const val VERIFIED_AT = 9_000L
    }
}
