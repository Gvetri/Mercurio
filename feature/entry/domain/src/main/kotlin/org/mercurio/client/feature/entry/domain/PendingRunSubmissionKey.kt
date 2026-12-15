package org.mercurio.client.feature.entry.domain

data class PendingRunSubmissionKey(
    val connectionId: ConnectionId,
    val sessionId: SessionId,
)
