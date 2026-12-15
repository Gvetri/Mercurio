package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionScopeTest {
    private val host = "https://gateway.example"
    private val defaultConnection = ConnectionId.forConnection(host, "default")
    private val betaConnection = ConnectionId.forConnection(host, "beta")

    @Test
    fun the_connection_storage_namespace_is_the_sha256_hex_of_the_connection_id() {
        assertEquals(
            "db57b2a2e6a2ac96676af7da420e23c3b0f348a2459033bbaaa06324a95d9dac",
            connectionStorageNamespace(defaultConnection),
        )
        assertEquals(
            "4b4a651abe33729e96d2b2cbe5aa87a379bdd3792ed27a951e3d28c17d9d1de6",
            connectionStorageNamespace(betaConnection),
        )
    }

    @Test
    fun two_profiles_on_one_host_get_distinct_storage_namespaces() {
        assertNotEquals(
            connectionStorageNamespace(defaultConnection),
            connectionStorageNamespace(betaConnection),
        )
    }

    @Test
    fun the_legacy_endpoint_namespace_is_the_sha256_hex_of_the_normalized_endpoint() {
        assertEquals(
            "555412b86ee5040fec004883bab9f53e30faddb16f765e93f67c04a86933d806",
            legacyEndpointStorageNamespace("https://gateway.example/profile"),
        )
    }

    @Test
    fun the_migrated_default_connection_namespace_never_equals_the_legacy_endpoint_namespace() {
        assertNotEquals(
            legacyEndpointStorageNamespace(host),
            connectionStorageNamespace(defaultConnection),
        )
    }

    @Test
    fun every_namespace_is_a_fixed_length_lowercase_hex_segment() {
        val namespaces =
            listOf(
                connectionStorageNamespace(defaultConnection),
                connectionStorageNamespace(ConnectionId("connection-alpha")),
                legacyEndpointStorageNamespace(host),
            )

        namespaces.forEach { namespace ->
            assertEquals(64, namespace.length)
            assertTrue(namespace.all { character -> character in '0'..'9' || character in 'a'..'f' })
        }
    }
}
