package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedGatewayConnectionRepositoryTest {
    @Test
    fun lists_saved_connections_and_reports_the_active_connection() {
        val first = connection("connection-alpha", "https://alpha.example")
        val second = connection("connection-beta", "https://beta.example")
        val repository =
            FakeSavedGatewayConnectionRepository(
                GatewayConnectionSnapshot(listOf(first, second), second.id),
            )

        assertEquals(listOf(first, second), repository.connections())
        assertEquals(second, repository.activeConnection())
    }

    @Test
    fun an_empty_repository_reports_no_connections_and_no_active_connection() {
        val repository = FakeSavedGatewayConnectionRepository(GatewayConnectionSnapshot.EMPTY)

        assertEquals(emptyList<SavedGatewayConnection>(), repository.connections())
        assertNull(repository.activeConnection())
    }

    private fun connection(
        id: String,
        origin: String,
    ): SavedGatewayConnection =
        SavedGatewayConnection(
            id = ConnectionId(id),
            machineLabel = "machine",
            instance = InstanceIdentity(origin = origin),
            apiOrigin = origin,
        )

    private class FakeSavedGatewayConnectionRepository(
        private val current: GatewayConnectionSnapshot,
    ) : SavedGatewayConnectionRepository {
        override fun snapshot(): GatewayConnectionSnapshot = current

        override fun save(connection: SavedGatewayConnection) = Unit

        override fun switchActive(connectionId: ConnectionId) = Unit

        override fun remove(connectionId: ConnectionId) = Unit
    }
}
