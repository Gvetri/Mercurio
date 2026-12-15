package org.mercurio.client.feature.entry.wiring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.application.ConnectionReverificationOutcome
import org.mercurio.client.feature.entry.data.GatewayEventStream
import org.mercurio.client.feature.entry.data.GatewayHttpRequest
import org.mercurio.client.feature.entry.data.GatewayHttpResponse
import org.mercurio.client.feature.entry.data.GatewayTransport
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayConnectionSnapshot
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.PublicBetaGatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository

class EntryWiringProfileRoutingTest {
    @Test
    fun a_named_active_profile_routes_runtime_clients_under_its_prefix_with_its_credential() {
        val repository = FakeSavedConnectionRepository(savedConnection("records-dev"))
        val transport = RecordingTransport()
        val factory = profileAwareGatewayClientFactory(repository, transport)

        val client = factory("https://gateway.example", "profile-token")

        assertFailure(GatewayErrorCategory.AUTHENTICATION_FAILED) { client.discoverCapabilities() }
        val request = transport.requests.single()
        assertEquals("https://gateway.example/p/records-dev/v1/capabilities", request.url)
        assertEquals("Bearer profile-token", request.headers["Authorization"])
    }

    @Test
    fun the_default_profile_and_a_mismatched_active_connection_keep_the_bare_route() {
        val defaultRepository = FakeSavedConnectionRepository(savedConnection("default"))
        val defaultTransport = RecordingTransport()
        val defaultClient =
            profileAwareGatewayClientFactory(defaultRepository, defaultTransport)(
                "https://gateway.example",
                "default-token",
            )

        assertFailure(GatewayErrorCategory.AUTHENTICATION_FAILED) { defaultClient.discoverCapabilities() }

        assertEquals("https://gateway.example/v1/capabilities", defaultTransport.requests.single().url)

        val otherRepository = FakeSavedConnectionRepository(savedConnection("records-dev"))
        val otherTransport = RecordingTransport()
        val otherClient =
            profileAwareGatewayClientFactory(otherRepository, otherTransport)(
                "https://other.example",
                "other-token",
            )

        assertFailure(GatewayErrorCategory.AUTHENTICATION_FAILED) { otherClient.discoverCapabilities() }

        assertEquals("https://other.example/v1/capabilities", otherTransport.requests.single().url)
    }

    @Test
    fun two_connections_on_one_origin_route_default_bare_and_a_named_profile_under_its_prefix() {
        val defaultConnection = savedConnection("default")
        val betaConnection = savedConnection("beta")
        val repository = FakeSavedConnectionRepository(listOf(defaultConnection, betaConnection), defaultConnection.id)
        val transport = RecordingTransport()
        val factory = profileAwareGatewayClientFactory(repository, transport)

        val defaultClient = factory("https://gateway.example", "default-token")
        assertFailure(GatewayErrorCategory.AUTHENTICATION_FAILED) { defaultClient.discoverCapabilities() }

        repository.switchActive(betaConnection.id)
        val betaClient = factory("https://Gateway.Example:443/", "profile-token")
        assertFailure(GatewayErrorCategory.AUTHENTICATION_FAILED) { betaClient.discoverCapabilities() }

        assertEquals(
            listOf(
                "https://gateway.example/v1/capabilities",
                "https://gateway.example/p/beta/v1/capabilities",
            ),
            transport.requests.map { request -> request.url },
        )
        assertEquals("Bearer default-token", transport.requests.first().headers["Authorization"])
        assertEquals("Bearer profile-token", transport.requests.last().headers["Authorization"])
    }

    @Test
    fun the_wiring_reverifier_verifies_the_named_profile_with_the_profile_credential() {
        val connection = savedConnection("records-dev", apiOrigin = "https://gateway.example")
        val repository = FakeSavedConnectionRepository(connection)
        var receivedEndpoint: String? = null
        var receivedCredential: String? = null
        val reverifier =
            buildSavedConnectionReverifier(
                repository = repository,
                overrides =
                    EntryWiringOverrides(
                        capabilityDiscovery = { endpoint, credential ->
                            receivedEndpoint = endpoint
                            receivedCredential = credential
                            GatewayCapabilities(PublicBetaGatewayCapabilityManifest.current.requiredEndpoints)
                        },
                    ),
            )

        val outcome = reverifier.reverifyActiveConnection()

        assertEquals(ConnectionReverificationOutcome.Verified, outcome)
        assertEquals("https://gateway.example/p/records-dev", receivedEndpoint)
        assertEquals("profile-token", receivedCredential)
        val saved = repository.saved.single()
        assertEquals(connection.id, saved.id)
        assertEquals("records-dev", saved.profileName)
        assertEquals("profile-token", saved.credential)
        assertTrue((saved.lastVerifiedAtMillis ?: 0L) > INITIAL_VERIFIED_AT)
    }

    private fun assertFailure(
        category: GatewayErrorCategory,
        block: () -> Unit,
    ) {
        try {
            block()
        } catch (error: GatewayException) {
            assertEquals(category, error.category)
            return
        }
        throw AssertionError("Expected GatewayException")
    }

    private fun savedConnection(
        profileName: String,
        apiOrigin: String = "https://gateway.example",
    ): SavedGatewayConnection =
        SavedGatewayConnection(
            id = ConnectionId.forConnection(apiOrigin, profileName),
            machineLabel = SavedGatewayConnection.machineLabelFor(apiOrigin),
            instance = InstanceIdentity(origin = apiOrigin),
            apiOrigin = apiOrigin,
            profileName = profileName,
            credential = if (profileName == "default") "default-token" else "profile-token",
            lastVerifiedAtMillis = INITIAL_VERIFIED_AT,
        )

    private class FakeSavedConnectionRepository(
        initial: List<SavedGatewayConnection>,
        activeId: ConnectionId,
    ) : SavedGatewayConnectionRepository {
        constructor(initial: SavedGatewayConnection) : this(listOf(initial), initial.id)

        private var current = GatewayConnectionSnapshot(initial, activeId)
        val saved = mutableListOf<SavedGatewayConnection>()

        override fun snapshot(): GatewayConnectionSnapshot = current

        override fun save(connection: SavedGatewayConnection) {
            saved += connection
            val replaced =
                current.connections.map { existing ->
                    if (existing.id ==
                        connection.id
                    ) {
                        connection
                    } else {
                        existing
                    }
                }
            val connections =
                if (current.connections.any { existing -> existing.id == connection.id }) {
                    replaced
                } else {
                    replaced + connection
                }
            current = GatewayConnectionSnapshot(connections, connection.id)
        }

        override fun switchActive(connectionId: ConnectionId) {
            current = current.copy(activeConnectionId = connectionId)
        }

        override fun remove(connectionId: ConnectionId) {
            current =
                current.copy(
                    connections =
                        current.connections.filterNot { connection ->
                            connection.id == connectionId
                        },
                )
        }
    }

    private class RecordingTransport : GatewayTransport {
        val requests = mutableListOf<GatewayHttpRequest>()

        override fun execute(request: GatewayHttpRequest): GatewayHttpResponse {
            requests += request
            return GatewayHttpResponse(statusCode = 401, body = "{}")
        }

        override fun openEventStream(request: GatewayHttpRequest): GatewayEventStream =
            error("The capability verification does not open an event stream.")
    }

    private companion object {
        const val INITIAL_VERIFIED_AT = 1_000L
    }
}
