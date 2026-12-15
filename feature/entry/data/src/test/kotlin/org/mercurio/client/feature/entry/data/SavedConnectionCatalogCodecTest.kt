package org.mercurio.client.feature.entry.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayConnectionSnapshot
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import java.util.Base64

class SavedConnectionCatalogCodecTest {
    @Test
    fun round_trips_metadata_with_a_stable_encoded_form() {
        val catalog =
            SavedConnectionCatalog(
                legacyMigrationComplete = true,
                snapshot =
                    GatewayConnectionSnapshot(
                        connections = listOf(alphaConnection(), betaConnection()),
                        activeConnectionId = betaConnection().id,
                    ),
            )

        val encoded = SavedConnectionCatalogCodec.encode(catalog)
        val decoded = SavedConnectionCatalogCodec.decode(encoded)

        assertEquals(EXPECTED_ENCODED_CATALOG, encoded)
        assertEquals(
            catalog.copy(
                snapshot =
                    catalog.snapshot.copy(
                        connections =
                            catalog.snapshot.connections.map { connection ->
                                connection.copy(credential = null)
                            },
                    ),
            ),
            decoded,
        )
    }

    @Test
    fun omits_credentials_from_the_encoded_catalog() {
        val catalog =
            SavedConnectionCatalog(
                legacyMigrationComplete = true,
                snapshot = GatewayConnectionSnapshot(listOf(alphaConnection()), alphaConnection().id),
            )

        val encoded = SavedConnectionCatalogCodec.encode(catalog)
        val decoded = SavedConnectionCatalogCodec.decode(encoded)

        assertFalse(encoded.contains("secret-token"))
        assertFalse(encoded.contains(encode("secret-token")))
        assertNull(decoded?.snapshot?.connections?.single()?.credential)
    }

    @Test
    fun round_trips_an_empty_unmigrated_catalog_and_default_optional_fields() {
        assertEquals(
            SavedConnectionCatalog(legacyMigrationComplete = false, snapshot = GatewayConnectionSnapshot.EMPTY),
            SavedConnectionCatalogCodec.decode(
                SavedConnectionCatalogCodec.encode(SavedConnectionCatalog(false, GatewayConnectionSnapshot.EMPTY)),
            ),
        )
        val defaults =
            SavedGatewayConnection(
                id = ConnectionId("connection-alpha"),
                machineLabel = "machine-a",
                instance = InstanceIdentity(origin = "https://alpha.example"),
                apiOrigin = "https://alpha.example",
            )
        val catalog =
            SavedConnectionCatalog(
                legacyMigrationComplete = true,
                snapshot = GatewayConnectionSnapshot(listOf(defaults), defaults.id),
            )

        assertEquals(catalog, SavedConnectionCatalogCodec.decode(SavedConnectionCatalogCodec.encode(catalog)))
    }

    @Test
    fun the_writer_rejects_a_catalog_over_the_connection_cap() {
        val connections =
            List(SavedConnectionCatalogCodec.MAX_CONNECTIONS + 1) { index ->
                alphaConnection().copy(
                    id = ConnectionId("connection-$index"),
                    apiOrigin = "https://gateway-$index.example",
                    instance = InstanceIdentity(origin = "https://gateway-$index.example"),
                )
            }
        val catalog =
            SavedConnectionCatalog(
                legacyMigrationComplete = true,
                snapshot = GatewayConnectionSnapshot(connections, connections.first().id),
            )

        val failure = runCatching { SavedConnectionCatalogCodec.encode(catalog) }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)

        val atCap =
            SavedConnectionCatalog(
                legacyMigrationComplete = true,
                snapshot = GatewayConnectionSnapshot(connections.dropLast(1), connections.first().id),
            )
        val decoded = SavedConnectionCatalogCodec.decode(SavedConnectionCatalogCodec.encode(atCap))
        assertEquals(SavedConnectionCatalogCodec.MAX_CONNECTIONS, decoded?.snapshot?.connections?.size)
    }

    @Test
    fun rejects_malformed_versions_flags_counts_and_trailing_tokens() {
        listOf(
            "",
            "2|1||0",
            "1|maybe||0",
            "1|0||x",
            "1|0||-1",
            "1|0||1001",
            "1|0||1",
            "1|0||0|trailing",
            "1|0||0||",
        ).forEach { value ->
            assertNull("value=$value", SavedConnectionCatalogCodec.decode(value))
        }
    }

    @Test
    fun rejects_corrupt_connection_fields_and_broken_snapshot_invariants() {
        val connectionTokens = connectionTokens(alphaConnection())
        listOf(
            "1|1||1|${connectionTokens.joinToString("|")}".replace("bWFjaGluZS1h", "IA"),
            "1|1||1|${connectionTokens.joinToString("|")}".replace("1700000000123", "not-a-number"),
            "1|1||1|${connectionTokens.joinToString("|")}".replace("Y29ubmVjdGlvbi1hbHBoYQ", "***"),
            "1|1|${encode("connection-missing")}|1|${connectionTokens.joinToString("|")}",
            "1|1|Y29ubmVjdGlvbi1hbHBoYQ|2|${connectionTokens.joinToString("|")}|${connectionTokens.joinToString("|")}",
            "1|1|${encode("connection-alpha")}|1|${connectionTokens.joinToString("|")}|",
        ).forEach { value ->
            assertNull("value=$value", SavedConnectionCatalogCodec.decode(value))
        }
    }

    @Test
    fun validates_each_invariant_of_the_decoded_snapshot() {
        val valid = SavedConnectionCatalogCodec.encode(emptyCatalog())
        assertTrue(SavedConnectionCatalogCodec.decode(valid)?.legacyMigrationComplete == false)

        val malformedDashboard =
            connectionTokens(alphaConnection()).toMutableList().apply { this[5] = encode("http://dashboard.example") }
        assertNull(SavedConnectionCatalogCodec.decode("1|1||1|${malformedDashboard.joinToString("|")}"))
    }

    private fun connectionTokens(connection: SavedGatewayConnection): List<String> =
        listOf(
            encode(connection.id.value),
            encode(connection.machineLabel),
            connection.instance.installId?.let(::encode).orEmpty(),
            encode(connection.instance.origin),
            encode(connection.apiOrigin),
            connection.dashboardOrigin?.let(::encode).orEmpty(),
            encode(connection.profileName),
            connection.lastVerifiedAtMillis?.toString().orEmpty(),
        )

    private fun alphaConnection(): SavedGatewayConnection =
        SavedGatewayConnection(
            id = ConnectionId("connection-alpha"),
            machineLabel = "machine-a",
            instance = InstanceIdentity(installId = "install-1", origin = "https://alpha.example"),
            apiOrigin = "https://alpha.example",
            dashboardOrigin = "https://dash.example",
            profileName = "records-dev",
            credential = "secret-token",
            lastVerifiedAtMillis = 1_700_000_000_123L,
        )

    private fun betaConnection(): SavedGatewayConnection =
        SavedGatewayConnection(
            id = ConnectionId("connection-beta"),
            machineLabel = "machine-b",
            instance = InstanceIdentity(origin = "https://beta.example"),
            apiOrigin = "https://beta.example",
            profileName = "default",
        )

    private fun emptyCatalog(): SavedConnectionCatalog =
        SavedConnectionCatalog(legacyMigrationComplete = false, snapshot = GatewayConnectionSnapshot.EMPTY)

    private fun encode(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))

    private companion object {
        const val EXPECTED_ENCODED_CATALOG =
            "1|1|Y29ubmVjdGlvbi1iZXRh|2|Y29ubmVjdGlvbi1hbHBoYQ|bWFjaGluZS1h|aW5zdGFsbC0x|" +
                "aHR0cHM6Ly9hbHBoYS5leGFtcGxl|aHR0cHM6Ly9hbHBoYS5leGFtcGxl|" +
                "aHR0cHM6Ly9kYXNoLmV4YW1wbGU|cmVjb3Jkcy1kZXY|1700000000123|" +
                "Y29ubmVjdGlvbi1iZXRh|bWFjaGluZS1i||aHR0cHM6Ly9iZXRhLmV4YW1wbGU|" +
                "aHR0cHM6Ly9iZXRhLmV4YW1wbGU||ZGVmYXVsdA|"
    }
}
