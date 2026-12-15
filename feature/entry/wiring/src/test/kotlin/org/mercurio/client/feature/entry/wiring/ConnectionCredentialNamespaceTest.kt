package org.mercurio.client.feature.entry.wiring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.mercurio.client.feature.entry.domain.ConnectionId

class ConnectionCredentialNamespaceTest {
    @Test
    fun derives_a_stable_sha256_namespace_per_connection_id() {
        assertEquals(
            "2b95429abcd6d07b0bbf9315237ec1fb761a86861620626c7966ad96bfd3c0dc",
            connectionCredentialNamespace(ConnectionId("connection-alpha")),
        )
        assertEquals(
            "85ec1c664f0246f30f9884d9d8d455f4a18bef7e94200732815491020833bc10",
            connectionCredentialNamespace(ConnectionId("connection-beta")),
        )
        assertNotEquals(
            connectionCredentialNamespace(ConnectionId("connection-alpha")),
            connectionCredentialNamespace(ConnectionId("connection-beta")),
        )
    }
}
