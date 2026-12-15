package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ConnectionIdTest {
    @Test
    fun derives_a_stable_id_from_normalized_origin_and_profile() {
        assertEquals(
            "connection-dedab452aeb22f4eb87976beffd3e315c002c95d755a33d33d0e26a451999b14",
            ConnectionId.forConnection("https://gateway.example/profile", "default").value,
        )
    }

    @Test
    fun changes_the_id_when_the_origin_or_profile_changes() {
        val base = ConnectionId.forConnection("https://gateway.example/profile", "default")

        assertNotEquals(base, ConnectionId.forConnection("https://gateway.example/other", "default"))
        assertNotEquals(base, ConnectionId.forConnection("https://gateway.example/profile", "records-dev"))
        assertEquals(
            "connection-7582a80d31952e95bc56601a3f55bd1c0f56ae70427b8e1a9f08c0b6801022bd",
            ConnectionId.forConnection("https://gateway.example/profile", "records-dev").value,
        )
    }

    @Test
    fun rejects_blank_ids_and_blank_id_inputs() {
        assertInvalid { ConnectionId(" ") }
        assertInvalid { ConnectionId.forConnection(" ", "default") }
        assertInvalid { ConnectionId.forConnection("https://gateway.example", " ") }
    }

    @Test
    fun accepts_an_opaque_non_blank_identifier() {
        assertEquals("connection-alpha", ConnectionId("connection-alpha").value)
    }

    private fun assertInvalid(block: () -> Unit) {
        try {
            block()
        } catch (_: IllegalArgumentException) {
            return
        }
        throw AssertionError("Expected IllegalArgumentException")
    }
}
