package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.SessionId

/**
 * Routes a Run status notification tap to the Session it announced. The notification carries
 * the connection id of the Run as routing metadata; a tap for another connection never opens a
 * Session on the active connection and reports the mismatch instead. A notification without a
 * connection id resolves against the active connection.
 */
internal fun EntryStateHolder.routeNotification(
    connectionIdValue: String?,
    sessionIdValue: String?,
) {
    val connectionId =
        connectionIdValue
            ?.takeIf(String::isNotBlank)
            ?.let { value -> runCatching { ConnectionId(value) }.getOrNull() }
    val sessionId = sessionIdValue?.takeIf(String::isNotBlank) ?: return
    when {
        connectionId != null && !connectionScopeMatches(connectionId) ->
            showInboundLinkNotice(InboundLinkNoticeCategory.CONNECTION_LINK_OTHER_CONNECTION)
        !mutableUiState.value.isConnected || mutableUiState.value.sessionList == null ->
            showInboundLinkNotice(InboundLinkNoticeCategory.SESSION_LINK_NEEDS_CONNECTION)
        startSessionOpen(SessionId(sessionId), linked = true) ->
            dismissInboundLinkSurfaces()
    }
}
