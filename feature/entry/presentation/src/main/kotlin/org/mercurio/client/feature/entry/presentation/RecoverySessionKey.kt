package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.SessionId

internal data class RecoverySessionKey(
    val connectionId: ConnectionId,
    val sessionId: SessionId,
)
