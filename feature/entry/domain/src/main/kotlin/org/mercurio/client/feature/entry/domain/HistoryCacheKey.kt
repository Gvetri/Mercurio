package org.mercurio.client.feature.entry.domain

/** The connection and Session whose cached transcript is addressed. */
data class HistoryCacheKey(
    val connectionId: ConnectionId,
    val sessionId: SessionId,
)
