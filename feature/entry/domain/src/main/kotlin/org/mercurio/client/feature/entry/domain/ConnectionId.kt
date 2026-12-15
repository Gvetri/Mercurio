package org.mercurio.client.feature.entry.domain

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

@JvmInline
value class ConnectionId(
    val value: String,
) {
    init {
        require(value.isNotBlank()) { "Connection id must not be blank." }
    }

    companion object {
        private const val DETERMINISTIC_PREFIX = "connection-"
        private const val BYTE_MASK = 0xFF

        fun forConnection(
            apiOrigin: String,
            profileName: String,
        ): ConnectionId {
            require(apiOrigin.isNotBlank()) { "API origin must not be blank." }
            require(profileName.isNotBlank()) { "Profile name must not be blank." }
            val digest =
                MessageDigest
                    .getInstance("SHA-256")
                    .digest("$apiOrigin|$profileName".toByteArray(StandardCharsets.UTF_8))
                    .joinToString(separator = "") { byte -> "%02x".format(Locale.ROOT, byte.toInt() and BYTE_MASK) }
            return ConnectionId(DETERMINISTIC_PREFIX + digest)
        }
    }
}
