package org.mercurio.client.feature.entry.domain

/** The connection and Session a persisted composer draft belongs to. */
data class SessionDraftKey(
    val connectionId: ConnectionId,
    val sessionId: SessionId,
)
