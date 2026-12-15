package org.mercurio.client.feature.entry.presentation

import android.net.Uri
import org.mercurio.client.feature.entry.domain.ConnectionId

internal const val MERCURIO_SCHEME = "mercurio"
internal const val SESSION_LINK_HOST = "session"
internal const val COMPOSE_LINK_HOST = "compose"
internal const val CONNECTION_LINK_QUERY = "connection"

/**
 * An inbound `mercurio://` link. Only the two approved actions exist: opening a
 * Session and opening the composer. [Session] carries a null id when the link
 * names the action but no usable Session id, so the caller can report the
 * unknown-link message instead of guessing a Session. [connectionId] names the
 * connection the link belongs to; a link without it resolves against the active
 * connection, and a link that names one never opens on a different connection.
 */
internal sealed interface EntryLink {
    val connectionId: ConnectionId?

    data class Session(
        val id: String?,
        override val connectionId: ConnectionId? = null,
    ) : EntryLink

    data class Compose(
        override val connectionId: ConnectionId? = null,
    ) : EntryLink
}

/**
 * Parses a raw URI into one of the two canonical actions. A foreign scheme or
 * a foreign host is not a Mercurio link and returns null. A `session` link
 * with a missing, blank, or multi-segment id returns [EntryLink.Session] with a
 * null id, so the caller reports the unknown-link message. A `connection` query
 * value that is blank or fails to decode as a connection id is ignored.
 */
internal fun parseEntryLink(rawUri: String?): EntryLink? {
    val uri = rawUri?.let { runCatching { Uri.parse(it) }.getOrNull() }
    val scheme = uri?.scheme
    val host = uri?.host?.lowercase()
    val segments =
        uri?.let { parsed -> runCatching { parsed.pathSegments.orEmpty() }.getOrDefault(emptyList()) }
            .orEmpty()
            .filter(String::isNotBlank)
    val connectionId = uri?.let(::parseConnectionId)
    return when {
        scheme == null || !scheme.equals(MERCURIO_SCHEME, ignoreCase = true) || host == null -> null
        host == SESSION_LINK_HOST ->
            EntryLink.Session(
                segments.singleOrNull()?.takeIf(String::isNotBlank),
                connectionId,
            )
        host == COMPOSE_LINK_HOST -> EntryLink.Compose(connectionId).takeIf { segments.isEmpty() }
        else -> null
    }
}

private fun parseConnectionId(uri: Uri): ConnectionId? =
    uri.getQueryParameter(CONNECTION_LINK_QUERY)
        ?.takeIf(String::isNotBlank)
        ?.let { value -> runCatching { ConnectionId(value) }.getOrNull() }

internal fun EntryLink.connectionNotice(): InboundLinkNoticeCategory =
    when (this) {
        is EntryLink.Session -> InboundLinkNoticeCategory.SESSION_LINK_NEEDS_CONNECTION
        is EntryLink.Compose -> InboundLinkNoticeCategory.COMPOSE_LINK_NEEDS_CONNECTION
    }
