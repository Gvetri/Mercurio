package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GatewayCredentialStoreTest {
    @Test
    fun a_single_slot_store_serves_connection_scoped_defaults() {
        val store = SingleSlotCredentialStore()
        val connectionId = ConnectionId("connection-alpha")

        store.save(connectionId, "token")
        assertEquals("token", store.load(connectionId))
        assertEquals("token", store.load())

        store.clear(connectionId)
        assertNull(store.load(connectionId))
        assertNull(store.load())
    }

    private class SingleSlotCredentialStore : GatewayCredentialStore {
        private var credential: String? = null

        override fun load(): String? = credential

        override fun save(credential: String) {
            this.credential = credential
        }

        override fun clear() {
            credential = null
        }
    }
}
