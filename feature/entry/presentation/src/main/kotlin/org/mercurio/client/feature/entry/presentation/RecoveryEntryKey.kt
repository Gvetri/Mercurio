package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.ConnectionId
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.SessionId

internal data class RecoveryEntryKey(
    val connectionId: ConnectionId,
    val sessionId: SessionId,
    val runId: RunId,
)
