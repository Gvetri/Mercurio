package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class InstanceIdentityTest {
    @Test
    fun uses_the_install_id_as_the_instance_key_when_known() {
        val identity = InstanceIdentity(installId = "install-1", origin = "https://gateway.example")

        assertEquals("install-1", identity.key)
    }

    @Test
    fun falls_back_to_the_normalized_origin_as_the_instance_key() {
        assertEquals("https://gateway.example", InstanceIdentity(origin = "https://gateway.example").key)
    }

    @Test
    fun rejects_blank_or_unnormalized_values() {
        assertInvalid { InstanceIdentity(origin = " ") }
        assertInvalid { InstanceIdentity(origin = "https://gateway.example/") }
        assertInvalid { InstanceIdentity(installId = " ", origin = "https://gateway.example") }
        assertInvalid { InstanceIdentity(installId = "", origin = "https://gateway.example") }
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
