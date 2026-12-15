package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GatewayConnectionSnapshotTest {
    @Test
    fun an_empty_snapshot_has_no_active_connection() {
        assertEquals(GatewayConnectionSnapshot.EMPTY, GatewayConnectionSnapshot(emptyList(), null))
        assertNull(GatewayConnectionSnapshot.EMPTY.activeConnection)
    }

    @Test
    fun the_active_connection_is_the_saved_connection_named_by_the_active_id() {
        val first = connection("connection-alpha", "https://alpha.example")
        val second = connection("connection-beta", "https://beta.example")
        val snapshot = GatewayConnectionSnapshot(listOf(first, second), second.id)

        assertEquals(second, snapshot.activeConnection)
        assertEquals(first, snapshot.copy(activeConnectionId = first.id).activeConnection)
    }

    @Test
    fun rejects_duplicate_saved_connections() {
        val duplicate = connection("connection-alpha", "https://alpha.example")
        assertInvalid { GatewayConnectionSnapshot(listOf(duplicate, duplicate), duplicate.id) }
    }

    @Test
    fun rejects_an_active_id_that_is_not_saved() {
        val saved = connection("connection-alpha", "https://alpha.example")
        assertInvalid { GatewayConnectionSnapshot(listOf(saved), ConnectionId("connection-missing")) }
        assertInvalid { GatewayConnectionSnapshot(emptyList(), ConnectionId("connection-missing")) }
    }

    @Test
    fun rejects_saved_connections_without_an_active_id() {
        val saved = connection("connection-alpha", "https://alpha.example")
        assertInvalid { GatewayConnectionSnapshot(listOf(saved), null) }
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

    private fun assertInvalid(block: () -> Unit) {
        try {
            block()
        } catch (_: IllegalArgumentException) {
            return
        }
        throw AssertionError("Expected IllegalArgumentException")
    }
}
