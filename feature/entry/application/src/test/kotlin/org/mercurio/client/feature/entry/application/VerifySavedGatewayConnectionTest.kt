package org.mercurio.client.feature.entry.application

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayConnectionPersistenceException
import org.mercurio.client.feature.entry.domain.GatewayEndpoint
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest

class VerifySavedGatewayConnectionTest {
    @Test
    fun default_profile_verifies_the_bare_origin_and_persists_the_last_verified_time() {
        val existing = savedConnection()
        val repository = FakeSavedConnectionRepository(existing)
        var receivedEndpoint: String? = null
        var receivedCredential: String? = null
        val verifier =
            VerifySavedGatewayConnection(repository, clock = { REVERIFIED_AT_MILLIS }) { endpoint, credential ->
                receivedEndpoint = endpoint
                receivedCredential = credential
                GatewayCapabilities(
                    PublicBetaGatewayCapabilityManifest.current.requiredEndpoints +
                        ("gateway_future_endpoint" to GatewayEndpoint("GET", "/v1/future")),
                )
            }

        val capabilities = verifier.execute(existing)

        assertTrue(capabilities.supports("gateway_future_endpoint"))
        assertEquals("https://gateway.example", receivedEndpoint)
        assertEquals("existing-token", receivedCredential)
        val expected = existing.copy(lastVerifiedAtMillis = REVERIFIED_AT_MILLIS)
        assertEquals(expected, repository.activeConnection())
        assertEquals(listOf(expected), repository.saved)
    }

    @Test
    fun named_profile_verifies_the_profile_route_with_the_profile_credential() {
        val existing = savedConnection(profileName = "records-dev", credential = "profile-token")
        val repository = FakeSavedConnectionRepository(existing)
        var receivedEndpoint: String? = null
        var receivedCredential: String? = null
        val verifier =
            VerifySavedGatewayConnection(repository, clock = { REVERIFIED_AT_MILLIS }) { endpoint, credential ->
                receivedEndpoint = endpoint
                receivedCredential = credential
                manifestCapabilities()
            }

        verifier.execute(existing)

        assertEquals("https://gateway.example/p/records-dev", receivedEndpoint)
        assertEquals("profile-token", receivedCredential)
        val saved = repository.saved.single()
        assertEquals(existing.id, saved.id)
        assertEquals("records-dev", saved.profileName)
        assertEquals("profile-token", saved.credential)
        assertEquals(REVERIFIED_AT_MILLIS, saved.lastVerifiedAtMillis)
    }

    @Test
    fun invalid_profile_names_fail_before_the_network_and_keep_the_saved_record() {
        listOf("../admin", "bad/name", "Bad Name", "bad%name", "-leading", "a".repeat(65)).forEach { name ->
            val existing = savedConnection(profileName = name)
            val repository = FakeSavedConnectionRepository(existing)
            var discoveryCalls = 0
            val verifier =
                VerifySavedGatewayConnection(repository) { _, _ ->
                    discoveryCalls += 1
                    error("must not discover")
                }

            val error = captureFailure { verifier.execute(existing) }

            assertEquals("name=$name", GatewayErrorCategory.INVALID_PROFILE_NAME, error.category)
            assertEquals(0, discoveryCalls)
            assertTrue(repository.saved.isEmpty())
            assertEquals(existing, repository.activeConnection())
        }
    }

    @Test
    fun invalid_endpoints_fail_before_the_network() {
        val existing = savedConnection(apiOrigin = "https://gateway.example:99999")
        val repository = FakeSavedConnectionRepository(existing)
        var discoveryCalls = 0
        val verifier =
            VerifySavedGatewayConnection(repository) { _, _ ->
                discoveryCalls += 1
                manifestCapabilities()
            }

        val error = captureFailure { verifier.execute(existing) }

        assertEquals(GatewayErrorCategory.INVALID_ADDRESS, error.category)
        assertEquals(0, discoveryCalls)
        assertTrue(repository.saved.isEmpty())
        assertEquals(existing, repository.activeConnection())
    }

    @Test
    fun a_missing_credential_fails_without_reaching_the_network() {
        val existing = savedConnection(credential = null)
        val repository = FakeSavedConnectionRepository(existing)
        var discoveryCalls = 0
        val verifier =
            VerifySavedGatewayConnection(repository) { _, _ ->
                discoveryCalls += 1
                manifestCapabilities()
            }

        val error = captureFailure { verifier.execute(existing) }

        assertEquals(GatewayErrorCategory.AUTHENTICATION_FAILED, error.category)
        assertEquals(0, discoveryCalls)
        assertTrue(repository.saved.isEmpty())
        assertEquals(existing, repository.activeConnection())
    }

    @Test
    fun wrong_key_failure_keeps_the_saved_record_and_credential() {
        val existing = savedConnection(profileName = "records-dev", credential = "working-token")
        val repository = FakeSavedConnectionRepository(existing)
        val verifier =
            VerifySavedGatewayConnection(repository) { _, _ ->
                throw GatewayException(GatewayErrorCategory.AUTHENTICATION_FAILED)
            }

        val error = captureFailure { verifier.execute(existing) }

        assertEquals(GatewayErrorCategory.AUTHENTICATION_FAILED, error.category)
        assertTrue(repository.saved.isEmpty())
        assertEquals(existing, repository.activeConnection())
    }

    @Test
    fun unserved_profile_failure_keeps_the_saved_record_and_credential() {
        val existing = savedConnection(profileName = "records-dev", credential = "working-token")
        val repository = FakeSavedConnectionRepository(existing)
        val verifier =
            VerifySavedGatewayConnection(repository) { _, _ ->
                throw GatewayException(GatewayErrorCategory.PROFILE_NOT_SERVED)
            }

        val error = captureFailure { verifier.execute(existing) }

        assertEquals(GatewayErrorCategory.PROFILE_NOT_SERVED, error.category)
        assertTrue(repository.saved.isEmpty())
        assertEquals(existing, repository.activeConnection())
    }

    @Test
    fun missing_required_capabilities_fail_without_persisting() {
        val existing = savedConnection(profileName = "records-dev")
        val repository = FakeSavedConnectionRepository(existing)
        val verifier =
            VerifySavedGatewayConnection(repository) { _, _ ->
                GatewayCapabilities(
                    PublicBetaGatewayCapabilityManifest.current.requiredEndpoints
                        .toMutableMap()
                        .apply { remove("run_events") },
                )
            }

        val error = captureFailure { verifier.execute(existing) }

        assertEquals(GatewayErrorCategory.REQUIRED_FEATURE_UNAVAILABLE, error.category)
        assertTrue(repository.saved.isEmpty())
        assertEquals(existing, repository.activeConnection())
    }

    @Test
    fun persistence_failures_surface_as_the_persistence_exception_and_keep_the_record() {
        val existing = savedConnection()
        val repository = FakeSavedConnectionRepository(existing)
        repository.saveFailure = IllegalStateException("storage failure")
        val verifier = VerifySavedGatewayConnection(repository) { _, _ -> manifestCapabilities() }

        val wrapped = capturePersistenceFailure { verifier.execute(existing) }

        assertEquals(IllegalStateException::class.java, wrapped.cause?.javaClass)
        assertTrue(repository.saved.isEmpty())
        assertEquals(existing, repository.activeConnection())

        val typedFailure = GatewayConnectionPersistenceException(IllegalStateException("typed failure"))
        repository.saveFailure = typedFailure

        val propagated = capturePersistenceFailure { verifier.execute(existing) }

        assertEquals(typedFailure, propagated)
    }

    private fun capturePersistenceFailure(block: () -> Unit): GatewayConnectionPersistenceException {
        try {
            block()
        } catch (error: GatewayConnectionPersistenceException) {
            return error
        }
        throw AssertionError("Expected GatewayConnectionPersistenceException")
    }

    private fun captureFailure(block: () -> Unit): GatewayException {
        try {
            block()
        } catch (error: GatewayException) {
            return error
        }
        throw AssertionError("Expected GatewayException")
    }
}
