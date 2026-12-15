package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DashboardSessionStoreTest {
    private val store = FakeDashboardSessionStore()

    @Test
    fun a_saved_session_is_loaded_under_its_own_instance_key() {
        val session = session("https://first.example")
        store.save("install-1", session)

        assertEquals(session, store.load("install-1"))
        assertNull(store.load("install-2"))
    }

    @Test
    fun clearing_removes_only_the_named_instance_session() {
        store.save("install-1", session("https://first.example"))
        store.save("install-2", session("https://second.example"))

        store.clear("install-1")

        assertNull(store.load("install-1"))
        assertEquals("https://second.example", store.load("install-2")?.dashboardOrigin)
    }

    @Test
    fun migrating_moves_the_origin_keyed_session_to_the_install_id_key() {
        val session = session("https://gateway.example")
        store.save("https://gateway.example", session)

        store.migrate("https://gateway.example", "install-1")

        assertNull(store.load("https://gateway.example"))
        assertEquals(session, store.load("install-1"))
    }

    @Test
    fun migrating_without_a_source_session_leaves_the_target_untouched() {
        val existing = session("https://gateway.example")
        store.save("install-1", existing)

        store.migrate("https://gateway.example", "install-1")

        assertEquals(existing, store.load("install-1"))
    }

    @Test
    fun migrating_an_identical_key_is_a_no_op() {
        val session = session("https://gateway.example")
        store.save("install-1", session)

        store.migrate("install-1", "install-1")

        assertEquals(session, store.load("install-1"))
    }

    private fun session(origin: String): DashboardSession =
        DashboardSession(
            accessToken = "access-token-1",
            refreshToken = "refresh-token-1",
            expiresAtEpochSeconds = 1_893_456_000L,
            provider = "synthetic",
            userId = "synthetic-user",
            dashboardOrigin = origin,
        )
}
