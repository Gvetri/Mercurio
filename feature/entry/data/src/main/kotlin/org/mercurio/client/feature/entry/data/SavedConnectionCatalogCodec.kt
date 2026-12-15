package org.mercurio.client.feature.entry.data

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.GatewayConnectionSnapshot
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.SavedGatewayConnection
import java.nio.charset.StandardCharsets
import java.util.Base64

object SavedConnectionCatalogCodec {
    const val FORMAT_VERSION = 1

    private const val HEADER_TOKEN_COUNT = 4
    private const val CONNECTION_TOKEN_COUNT = 8
    private const val FIELD_ID = 0
    private const val FIELD_MACHINE_LABEL = 1
    private const val FIELD_INSTALL_ID = 2
    private const val FIELD_INSTANCE_ORIGIN = 3
    private const val FIELD_API_ORIGIN = 4
    private const val FIELD_DASHBOARD_ORIGIN = 5
    private const val FIELD_PROFILE_NAME = 6
    private const val FIELD_LAST_VERIFIED = 7
    internal const val MAX_CONNECTIONS = 1_000
    private const val FIELD_SEPARATOR = '|'
    private const val MIGRATED_FLAG = "1"
    private const val NOT_MIGRATED_FLAG = "0"

    fun encode(catalog: SavedConnectionCatalog): String {
        val snapshot = catalog.snapshot
        require(snapshot.connections.size <= MAX_CONNECTIONS) { "Too many saved connections." }
        val tokens =
            mutableListOf(
                FORMAT_VERSION.toString(),
                if (catalog.legacyMigrationComplete) MIGRATED_FLAG else NOT_MIGRATED_FLAG,
                encodeOptional(snapshot.activeConnectionId?.value),
                snapshot.connections.size.toString(),
            )
        snapshot.connections.forEach { connection -> tokens += encodeConnection(connection) }
        return tokens.joinToString(FIELD_SEPARATOR.toString())
    }

    fun decode(value: String): SavedConnectionCatalog? =
        runCatching {
            val tokens = value.split(FIELD_SEPARATOR)
            require(tokens.size >= HEADER_TOKEN_COUNT)
            require(tokens[0] == FORMAT_VERSION.toString())
            val legacyMigrationComplete = decodeFlag(tokens[1])
            val activeConnectionId = decodeValue(tokens[2])?.let(::ConnectionId)
            val count = tokens[3].toInt()
            require(count in 0..MAX_CONNECTIONS)
            require(tokens.size == HEADER_TOKEN_COUNT + count * CONNECTION_TOKEN_COUNT)
            val connections =
                List(count) { index ->
                    decodeConnection(tokens, HEADER_TOKEN_COUNT + index * CONNECTION_TOKEN_COUNT)
                }
            SavedConnectionCatalog(
                legacyMigrationComplete = legacyMigrationComplete,
                snapshot = GatewayConnectionSnapshot(connections, activeConnectionId),
            )
        }.getOrNull()

    private fun encodeConnection(connection: SavedGatewayConnection): List<String> =
        listOf(
            encodeValue(connection.id.value),
            encodeValue(connection.machineLabel),
            encodeOptional(connection.instance.installId),
            encodeValue(connection.instance.origin),
            encodeValue(connection.apiOrigin),
            encodeOptional(connection.dashboardOrigin),
            encodeValue(connection.profileName),
            connection.lastVerifiedAtMillis?.toString().orEmpty(),
        )

    private fun decodeConnection(
        tokens: List<String>,
        offset: Int,
    ): SavedGatewayConnection =
        SavedGatewayConnection(
            id = ConnectionId(decodeRequired(tokens[offset + FIELD_ID])),
            machineLabel = decodeRequired(tokens[offset + FIELD_MACHINE_LABEL]),
            instance =
                InstanceIdentity(
                    installId = decodeValue(tokens[offset + FIELD_INSTALL_ID]),
                    origin = decodeRequired(tokens[offset + FIELD_INSTANCE_ORIGIN]),
                ),
            apiOrigin = decodeRequired(tokens[offset + FIELD_API_ORIGIN]),
            dashboardOrigin = decodeValue(tokens[offset + FIELD_DASHBOARD_ORIGIN]),
            profileName = decodeRequired(tokens[offset + FIELD_PROFILE_NAME]),
            credential = null,
            lastVerifiedAtMillis = decodeOptionalLong(tokens[offset + FIELD_LAST_VERIFIED]),
        )

    private fun decodeFlag(token: String): Boolean =
        when (token) {
            MIGRATED_FLAG -> true
            NOT_MIGRATED_FLAG -> false
            else -> throw IllegalArgumentException("Invalid migration flag.")
        }

    private fun encodeValue(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(StandardCharsets.UTF_8))

    private fun encodeOptional(value: String?): String = value?.let(::encodeValue).orEmpty()

    private fun decodeRequired(token: String): String =
        decodeValue(token)?.takeIf { value -> value.isNotBlank() }
            ?: throw IllegalArgumentException("Missing required connection field.")

    private fun decodeValue(token: String): String? =
        if (token.isEmpty()) {
            null
        } else {
            String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8)
        }

    private fun decodeOptionalLong(token: String): Long? = token.takeUnless(String::isEmpty)?.toLong()
}
