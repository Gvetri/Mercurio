package org.mercurio.client.feature.entry.wiring

import org.mercurio.client.feature.entry.domain.ConnectionId
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

internal fun connectionCredentialNamespace(connectionId: ConnectionId): String =
    MessageDigest
        .getInstance("SHA-256")
        .digest(connectionId.value.toByteArray(StandardCharsets.UTF_8))
        .joinToString(separator = "") { byte -> "%02x".format(Locale.ROOT, byte.toInt() and BYTE_MASK) }

private const val BYTE_MASK = 0xFF
