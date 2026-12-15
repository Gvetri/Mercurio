package org.mercurio.client.feature.entry.application

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.DashboardStatusProbeResult
import org.mercurio.client.feature.entry.domain.GatewayConnectionSnapshot
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import org.mercurio.client.feature.entry.domain.SavedGatewayConnectionRepository

class ProbeDashboardStatusTest {
    @Test
    fun a_valid_endpoint_is_normalized_and_probed() {
        val probe = FakeDashboardStatusProbePort(DashboardStatusProbeResult.Available(availableStatus(), ORIGIN))
        val repository = RecordingIdentityRepository()

        val result = ProbeDashboardStatus(repository, probe).execute("https://Gateway.Example:443/")

        assertEquals(listOf(ORIGIN), probe.probedOrigins)
        assertTrue(result is DashboardStatusProbeResult.Available)
        assertEquals(ORIGIN, (result as DashboardStatusProbeResult.Available).dashboardOrigin)
        assertTrue(repository.saves.isEmpty())
    }

    @Test
    fun an_invalid_address_fails_before_any_probe() {
        val probe = FakeDashboardStatusProbePort()
        val useCase = ProbeDashboardStatus(RecordingIdentityRepository(), probe)

        val error = captureGatewayFailure { useCase.execute("http://gateway.example") }

        assertEquals(GatewayErrorCategory.INVALID_ADDRESS, error.category)
        assertTrue(probe.probedOrigins.isEmpty())
    }

    @Test
    fun an_available_status_with_install_id_replaces_the_origin_fallback_of_every_matching_connection() {
        val defaultConnection = savedConnection("default", "default-token", machineLabel = "mac-mini")
        val betaConnection = savedConnection("beta", "beta-token", machineLabel = "office-box")
        val otherOrigin = savedConnection("default", "other-token", apiOrigin = "https://other.example")
        val otherDashboard =
            savedConnection("gamma", "dashboard-token").copy(dashboardOrigin = "https://dashboard.example")
        val repository =
            RecordingIdentityRepository(
                connections = listOf(defaultConnection, betaConnection, otherOrigin, otherDashboard),
                activeConnectionId = defaultConnection.id,
            )
        val probe = FakeDashboardStatusProbePort(DashboardStatusProbeResult.Available(availableStatus(), ORIGIN))

        ProbeDashboardStatus(repository, probe).execute("$ORIGIN/")

        val updatedDefault = repository.connection(defaultConnection.id)
        assertEquals(InstanceIdentity(installId = "synthetic-install-1", origin = ORIGIN), updatedDefault.instance)
        assertEquals(ORIGIN, updatedDefault.dashboardOrigin)
        assertEquals(defaultConnection.id, updatedDefault.id)
        assertEquals("default", updatedDefault.profileName)
        assertEquals("default-token", updatedDefault.credential)
        assertEquals("mac-mini", updatedDefault.machineLabel)
        assertEquals(INITIAL_VERIFIED_AT_MILLIS, updatedDefault.lastVerifiedAtMillis)
        val updatedBeta = repository.connection(betaConnection.id)
        assertEquals(InstanceIdentity(installId = "synthetic-install-1", origin = ORIGIN), updatedBeta.instance)
        assertEquals(ORIGIN, updatedBeta.dashboardOrigin)
        assertEquals("beta", updatedBeta.profileName)
        assertEquals("beta-token", updatedBeta.credential)
        assertEquals("office-box", updatedBeta.machineLabel)
        assertEquals(otherOrigin, repository.connection(otherOrigin.id))
        assertEquals(otherDashboard, repository.connection(otherDashboard.id))
        assertEquals(listOf(defaultConnection.id, betaConnection.id), repository.saves.map { saved -> saved.id })
        assertEquals(defaultConnection.id, repository.activeConnection()?.id)
        assertTrue(repository.switches.isEmpty())
    }

    @Test
    fun an_available_status_with_install_id_replaces_a_stale_install_id() {
        val stale =
            savedConnection("default", "default-token").copy(
                instance = InstanceIdentity(installId = "stale-install", origin = ORIGIN),
                dashboardOrigin = ORIGIN,
            )
        val repository = RecordingIdentityRepository(listOf(stale), stale.id)
        val probe = FakeDashboardStatusProbePort(DashboardStatusProbeResult.Available(availableStatus(), ORIGIN))

        ProbeDashboardStatus(repository, probe).execute(ORIGIN)

        assertEquals(
            InstanceIdentity(installId = "synthetic-install-1", origin = ORIGIN),
            repository.connection(stale.id).instance,
        )
        assertEquals(stale.id, repository.connection(stale.id).id)
        assertEquals(listOf(stale.id), repository.saves.map { saved -> saved.id })
    }

    @Test
    fun an_available_status_without_install_id_leaves_every_saved_connection_untouched() {
        val connection = savedConnection("default", "default-token")
        val repository = RecordingIdentityRepository(listOf(connection), connection.id)
        val probe =
            FakeDashboardStatusProbePort(
                DashboardStatusProbeResult.Available(availableStatus(installId = null), ORIGIN),
            )

        val result = ProbeDashboardStatus(repository, probe).execute(ORIGIN)

        val available = result as DashboardStatusProbeResult.Available
        assertNull(available.status.installId)
        assertTrue(repository.saves.isEmpty())
        assertEquals(connection, repository.connection(connection.id))
        assertNull(repository.connection(connection.id).dashboardOrigin)
        assertEquals(InstanceIdentity(origin = ORIGIN), repository.connection(connection.id).instance)
    }

    @Test
    fun an_ungated_refusal_leaves_every_saved_connection_untouched() {
        val connection = savedConnection("default", "default-token")
        val repository = RecordingIdentityRepository(listOf(connection), connection.id)
        val probe = FakeDashboardStatusProbePort(DashboardStatusProbeResult.UngatedRefused(ORIGIN))

        val result = ProbeDashboardStatus(repository, probe).execute(ORIGIN)

        assertEquals(DashboardStatusProbeResult.UngatedRefused(ORIGIN), result)
        assertTrue(repository.saves.isEmpty())
        assertEquals(connection, repository.connection(connection.id))
    }

    @Test
    fun an_unavailable_probe_leaves_every_saved_connection_untouched() {
        val connection = savedConnection("default", "default-token")
        val repository = RecordingIdentityRepository(listOf(connection), connection.id)
        val probe = FakeDashboardStatusProbePort(DashboardStatusProbeResult.Unavailable)

        val result = ProbeDashboardStatus(repository, probe).execute(ORIGIN)

        assertEquals(DashboardStatusProbeResult.Unavailable, result)
        assertTrue(repository.saves.isEmpty())
        assertEquals(connection, repository.connection(connection.id))
    }

    @Test
    fun an_available_status_with_install_id_migrates_the_origin_keyed_dashboard_session_to_the_install_id_key() {
        val connection = savedConnection("default", "default-token")
        val repository = RecordingIdentityRepository(listOf(connection), connection.id)
        val sessionStore = FakeDashboardSessionStore()
        val session = dashboardSession()
        sessionStore.save(ORIGIN, session)
        val probe = FakeDashboardStatusProbePort(DashboardStatusProbeResult.Available(availableStatus(), ORIGIN))

        ProbeDashboardStatus(repository, probe, sessionStore).execute(ORIGIN)

        assertNull(sessionStore.load(ORIGIN))
        assertEquals(session, sessionStore.load("synthetic-install-1"))
    }

    @Test
    fun a_probe_without_an_install_id_leaves_the_dashboard_session_store_untouched() {
        val connection = savedConnection("default", "default-token")
        val repository = RecordingIdentityRepository(listOf(connection), connection.id)
        val sessionStore = FakeDashboardSessionStore()
        val session = dashboardSession()
        sessionStore.save(ORIGIN, session)
        val probe =
            FakeDashboardStatusProbePort(
                DashboardStatusProbeResult.Available(availableStatus(installId = null), ORIGIN),
            )

        ProbeDashboardStatus(repository, probe, sessionStore).execute(ORIGIN)

        assertEquals(session, sessionStore.load(ORIGIN))
        assertTrue(sessionStore.clearedKeys.isEmpty())
    }

    @Test
    fun an_already_reconciled_connection_is_not_saved_again() {
        val reconciled =
            savedConnection("default", "default-token").copy(
                instance = InstanceIdentity(installId = "synthetic-install-1", origin = ORIGIN),
                dashboardOrigin = ORIGIN,
            )
        val repository = RecordingIdentityRepository(listOf(reconciled), reconciled.id)
        val probe = FakeDashboardStatusProbePort(DashboardStatusProbeResult.Available(availableStatus(), ORIGIN))

        ProbeDashboardStatus(repository, probe).execute(ORIGIN)

        assertTrue(repository.saves.isEmpty())
        assertEquals(reconciled, repository.connection(reconciled.id))
    }

    private fun savedConnection(
        profileName: String,
        credential: String,
        apiOrigin: String = ORIGIN,
        machineLabel: String = SavedGatewayConnection.machineLabelFor(ORIGIN),
    ): SavedGatewayConnection =
        SavedGatewayConnection(
            id = ConnectionId.forConnection(apiOrigin, profileName),
            machineLabel = machineLabel,
            instance = InstanceIdentity(origin = apiOrigin),
            apiOrigin = apiOrigin,
            profileName = profileName,
            credential = credential,
            lastVerifiedAtMillis = INITIAL_VERIFIED_AT_MILLIS,
        )

    private fun captureGatewayFailure(block: () -> Unit): GatewayException {
        try {
            block()
        } catch (error: GatewayException) {
            return error
        }
        throw AssertionError("Expected GatewayException")
    }

    private class RecordingIdentityRepository(
        connections: List<SavedGatewayConnection> = emptyList(),
        activeConnectionId: ConnectionId? = null,
    ) : SavedGatewayConnectionRepository {
        private var current =
            GatewayConnectionSnapshot(
                connections = connections,
                activeConnectionId = activeConnectionId ?: connections.firstOrNull()?.id,
            )
        val saves = mutableListOf<SavedGatewayConnection>()
        val switches = mutableListOf<ConnectionId>()

        override fun snapshot(): GatewayConnectionSnapshot = current

        override fun save(connection: SavedGatewayConnection) {
            saves += connection
            current =
                current.copy(
                    connections =
                        current.connections.map { saved -> if (saved.id == connection.id) connection else saved },
                )
        }

        override fun switchActive(connectionId: ConnectionId) {
            switches += connectionId
            current = current.copy(activeConnectionId = connectionId)
        }

        override fun remove(connectionId: ConnectionId) {
            current =
                current.copy(
                    connections = current.connections.filterNot { saved -> saved.id == connectionId },
                )
        }

        fun connection(connectionId: ConnectionId): SavedGatewayConnection =
            requireNotNull(current.connections.firstOrNull { saved -> saved.id == connectionId })
    }

    private companion object {
        const val ORIGIN = "https://gateway.example"
        const val INITIAL_VERIFIED_AT_MILLIS = 1_000L
    }
}
