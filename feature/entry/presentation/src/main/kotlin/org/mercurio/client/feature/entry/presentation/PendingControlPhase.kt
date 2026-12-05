package org.mercurio.client.feature.entry.presentation

enum class PendingControlPhase {
    Idle,
    Sending,
    Stale,
    Resolved,
}
