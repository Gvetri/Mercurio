package org.mercurio.client.feature.entry.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayConnectionPersistenceException
import org.mercurio.client.feature.entry.domain.GatewayCredentialStore

class ConnectionCredentialSlotsTest {
    private val connectionId = ConnectionId("connection-alpha")

    @Test
    fun saves_loads_and_clears_a_connection_scoped_credential() {
        val store = RecordingCredentialStore()
        val slots = ConnectionCredentialSlots(store)

        slots.save(connectionId, "token")
        assertEquals("token", slots.load(connectionId))
        assertEquals("token", store.load(connectionId))

        slots.save(connectionId, null)
        assertNull(slots.load(connectionId))
        assertEquals(1, store.cleared)

        slots.save(connectionId, "token")
        slots.clear(connectionId)
        assertNull(slots.load(connectionId))
        assertEquals(2, store.cleared)
    }

    @Test
    fun treats_an_unreadable_or_blank_credential_as_missing() {
        val throwing =
            object : GatewayCredentialStore {
                override fun load(): String? = null

                override fun save(credential: String) = Unit

                override fun clear() = Unit

                override fun load(connectionId: ConnectionId): String? = error("unreadable credential")
            }
        val blank = RecordingCredentialStore().apply { save(connectionId, " ") }

        assertNull(ConnectionCredentialSlots(throwing).load(connectionId))
        assertNull(ConnectionCredentialSlots(blank).load(connectionId))
    }

    @Test
    fun wraps_a_non_persistence_failure_and_preserves_a_persistence_failure() {
        val failure = IllegalStateException("write failed")
        val thrown =
            runCatching { ConnectionCredentialSlots(FailingCredentialStore(failure)).save(connectionId, "token") }
                .exceptionOrNull()

        assertTrue(thrown is GatewayConnectionPersistenceException)
        assertEquals(failure, thrown?.cause)

        val persistenceFailure = GatewayConnectionPersistenceException(IllegalStateException("inner"))
        val persistenceThrown =
            runCatching { ConnectionCredentialSlots(FailingCredentialStore(persistenceFailure)).clear(connectionId) }
                .exceptionOrNull()

        assertSame(persistenceFailure, persistenceThrown)
    }

    @Test
    fun restores_a_previous_credential_or_clears_it_and_swallows_restore_failures() {
        val store = RecordingCredentialStore()
        val slots = ConnectionCredentialSlots(store)
        slots.save(connectionId, "token")

        slots.restore(connectionId, "previous")
        assertEquals("previous", store.load(connectionId))

        slots.restore(connectionId, null)
        assertNull(store.load(connectionId))

        val failing = ConnectionCredentialSlots(FailingCredentialStore(IllegalStateException("restore failed")))
        failing.restore(connectionId, "token")
        failing.restore(connectionId, null)
        assertNull(failing.load(connectionId))
    }

    private class RecordingCredentialStore : GatewayCredentialStore {
        private val credentials = mutableMapOf<ConnectionId, String>()
        var cleared: Int = 0
            private set

        override fun load(): String? = null

        override fun save(credential: String) = Unit

        override fun clear() = Unit

        override fun load(connectionId: ConnectionId): String? = credentials[connectionId]

        override fun save(
            connectionId: ConnectionId,
            credential: String,
        ) {
            credentials[connectionId] = credential
        }

        override fun clear(connectionId: ConnectionId) {
            cleared += 1
            credentials.remove(connectionId)
        }
    }

    private class FailingCredentialStore(
        private val failure: Exception,
    ) : GatewayCredentialStore {
        override fun load(): String? = null

        override fun save(credential: String) = Unit

        override fun clear() = Unit

        override fun load(connectionId: ConnectionId): String? = null

        override fun save(
            connectionId: ConnectionId,
            credential: String,
        ): Unit = throw failure

        override fun clear(connectionId: ConnectionId): Unit = throw failure
    }
}
