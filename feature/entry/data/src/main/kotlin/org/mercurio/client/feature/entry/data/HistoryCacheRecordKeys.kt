package org.mercurio.client.feature.entry.data

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.HistoryCacheKey
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * The storage-key derivation of the bounded history cache: transcript records address a
 * hex-encoded Session id inside the connection namespace; the per-connection Session list lives
 * under a reserved slot that hex encoding can never produce, so the two key forms never collide.
 * The legacy endpoint namespace and its prefix address the pre-connection-id records.
 */
internal class HistoryCacheRecordKeys(
    private val connectionNamespace: (ConnectionId) -> String,
    private val legacyEndpointNamespace: (String) -> String,
) {
    fun transcript(key: HistoryCacheKey): String {
        val namespace = connectionNamespace(key.connectionId)
        return "$namespace.${encodeSessionId(key.sessionId.value)}"
    }

    fun sessionList(connectionId: ConnectionId): String = "${connectionNamespace(connectionId)}.$SESSION_LIST_SLOT"

    fun connectionPrefix(connectionId: ConnectionId): String = "${connectionNamespace(connectionId)}."

    fun legacyEndpointPrefix(endpoint: String): String = "${legacyEndpointNamespace(endpoint)}."

    private fun encodeSessionId(value: String): String =
        value.toByteArray(StandardCharsets.UTF_8)
            .joinToString(separator = "") { byte -> "%02x".format(Locale.ROOT, byte.toInt() and BYTE_MASK) }

    private companion object {
        const val BYTE_MASK = 0xFF
        const val SESSION_LIST_SLOT = "session-list"
    }
}
