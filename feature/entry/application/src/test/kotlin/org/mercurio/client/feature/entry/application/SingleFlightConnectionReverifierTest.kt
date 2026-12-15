package org.mercurio.client.feature.entry.application

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayConnectionPersistenceException
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException

class SingleFlightConnectionReverifierTest {
    @Test
    fun reports_no_active_connection_without_reading_the_network() {
        val repository = FakeSavedConnectionRepository()
        var discoveryCalls = 0
        val reverifier =
            reverifier(repository) { _, _ ->
                discoveryCalls += 1
                manifestCapabilities()
            }

        val outcome = reverifier.reverifyActiveConnection()

        assertEquals(ConnectionReverificationOutcome.NoActiveConnection, outcome)
        assertEquals(0, discoveryCalls)
        val connection = savedConnection()
        repository.save(connection)

        val verified = reverifier.reverifyActiveConnection()

        assertEquals(ConnectionReverificationOutcome.Verified, verified)
        assertEquals(1, discoveryCalls)
    }

    @Test
    fun verifies_the_active_connection_once_and_allows_a_later_verification() {
        val existing = savedConnection(profileName = "records-dev", credential = "profile-token")
        val repository = FakeSavedConnectionRepository(existing)
        var now = REVERIFIED_AT_MILLIS
        var discoveryCalls = 0
        var receivedEndpoint: String? = null
        val reverifier =
            SingleFlightConnectionReverifier(
                repository,
                VerifySavedGatewayConnection(repository, clock = { now }) { endpoint, _ ->
                    discoveryCalls += 1
                    receivedEndpoint = endpoint
                    manifestCapabilities()
                },
            )

        val first = reverifier.reverifyActiveConnection()

        assertEquals(ConnectionReverificationOutcome.Verified, first)
        assertEquals(1, discoveryCalls)
        assertEquals("https://gateway.example/p/records-dev", receivedEndpoint)
        assertEquals(REVERIFIED_AT_MILLIS, repository.activeConnection()?.lastVerifiedAtMillis)

        now = REVERIFIED_AT_MILLIS + 500L
        val second = reverifier.reverifyActiveConnection()

        assertEquals(ConnectionReverificationOutcome.Verified, second)
        assertEquals(2, discoveryCalls)
        assertEquals(REVERIFIED_AT_MILLIS + 500L, repository.activeConnection()?.lastVerifiedAtMillis)
    }

    @Test
    fun a_call_during_an_in_flight_verification_is_skipped_without_a_second_request() {
        val existing = savedConnection(profileName = "records-dev", credential = "profile-token")
        val repository = FakeSavedConnectionRepository(existing)
        var reverifier: SingleFlightConnectionReverifier? = null
        var nestedOutcome: ConnectionReverificationOutcome? = null
        var discoveryCalls = 0
        reverifier =
            reverifier(repository) { _, _ ->
                discoveryCalls += 1
                nestedOutcome = reverifier?.reverifyActiveConnection()
                manifestCapabilities()
            }

        val outer = reverifier.reverifyActiveConnection()

        assertEquals(ConnectionReverificationOutcome.Verified, outer)
        assertEquals(ConnectionReverificationOutcome.Skipped, nestedOutcome)
        assertEquals(1, discoveryCalls)
        assertEquals(1, repository.activeReads)

        val afterCompletion = reverifier.reverifyActiveConnection()

        assertEquals(ConnectionReverificationOutcome.Verified, afterCompletion)
        assertEquals(2, discoveryCalls)
    }

    @Test
    fun failures_are_reported_with_their_category_and_keep_the_saved_record() {
        listOf(
            GatewayErrorCategory.AUTHENTICATION_FAILED,
            GatewayErrorCategory.PROFILE_NOT_SERVED,
            GatewayErrorCategory.GATEWAY_REQUEST_FAILED,
        ).forEach { category ->
            val existing = savedConnection(profileName = "records-dev", credential = "profile-token")
            val repository = FakeSavedConnectionRepository(existing)
            var failure: GatewayException? = GatewayException(category)
            var discoveryCalls = 0
            val reverifier =
                reverifier(repository) { _, _ ->
                    discoveryCalls += 1
                    failure?.let { error -> throw error }
                    manifestCapabilities()
                }

            val failed = reverifier.reverifyActiveConnection()

            assertEquals("category=$category", ConnectionReverificationOutcome.Failed(category), failed)
            assertTrue(repository.saved.isEmpty())
            assertEquals(existing, repository.activeConnection())
            assertEquals(1, discoveryCalls)

            failure = null
            val recovered = reverifier.reverifyActiveConnection()

            assertEquals(ConnectionReverificationOutcome.Verified, recovered)
            assertEquals(2, discoveryCalls)
        }
    }

    @Test
    fun unmatched_failures_are_reported_as_a_request_failure() {
        val existing = savedConnection()
        val repository = FakeSavedConnectionRepository(existing)
        val reverifier =
            reverifier(repository) { _, _ ->
                error("unexpected failure")
            }

        val outcome = reverifier.reverifyActiveConnection()

        assertEquals(ConnectionReverificationOutcome.Failed(GatewayErrorCategory.GATEWAY_REQUEST_FAILED), outcome)
        assertTrue(repository.saved.isEmpty())
        assertEquals(existing, repository.activeConnection())
    }

    @Test
    fun storage_failures_are_reported_and_keep_the_saved_record() {
        val existing = savedConnection()
        val readingFailure =
            FakeSavedConnectionRepository(existing).apply {
                activeReadFailure = GatewayConnectionPersistenceException(IllegalStateException("read failure"))
            }
        val readReverifier = reverifier(readingFailure) { _, _ -> manifestCapabilities() }

        val readOutcome = readReverifier.reverifyActiveConnection()

        assertEquals(ConnectionReverificationOutcome.StorageFailed, readOutcome)
        assertEquals(existing, readingFailure.current.activeConnection)

        val writingFailure =
            FakeSavedConnectionRepository(existing).apply {
                saveFailure = IllegalStateException("write failure")
            }
        val writeReverifier = reverifier(writingFailure) { _, _ -> manifestCapabilities() }

        val writeOutcome = writeReverifier.reverifyActiveConnection()

        assertEquals(ConnectionReverificationOutcome.StorageFailed, writeOutcome)
        assertTrue(writingFailure.saved.isEmpty())
        assertEquals(existing, writingFailure.activeConnection())
    }

    private fun reverifier(
        repository: FakeSavedConnectionRepository,
        discoverCapabilities: (String, String) -> GatewayCapabilities,
    ): SingleFlightConnectionReverifier =
        SingleFlightConnectionReverifier(
            repository,
            VerifySavedGatewayConnection(
                repository = repository,
                clock = { REVERIFIED_AT_MILLIS },
                discoverCapabilities = discoverCapabilities,
            ),
        )
}
