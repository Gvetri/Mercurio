package org.mercurio.client.feature.entry.domain

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

/**
 * The storage namespace of one connection: the lowercase hex SHA-256 of its connection id. It is
 * fixed length and injective, so two profiles on one host never share a namespace and prefix
 * purges stay collision-safe.
 */
fun connectionStorageNamespace(connectionId: ConnectionId): String = sha256Hex(connectionId.value)

/**
 * The pre-connection-id storage namespace of one normalized Gateway endpoint: the lowercase hex
 * SHA-256 of the endpoint. Legacy records live under this namespace until they attach to the
 * migrated default connection of the endpoint.
 */
fun legacyEndpointStorageNamespace(normalizedEndpoint: String): String = sha256Hex(normalizedEndpoint)

private const val BYTE_MASK = 0xFF

private fun sha256Hex(value: String): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest(value.toByteArray(StandardCharsets.UTF_8))
        .joinToString(separator = "") { byte -> "%02x".format(Locale.ROOT, byte.toInt() and BYTE_MASK) }
