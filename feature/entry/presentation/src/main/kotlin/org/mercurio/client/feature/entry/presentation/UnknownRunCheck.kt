package org.mercurio.client.feature.entry.presentation

/**
 * The chat's view of one unknown Run's check: [CHECKING] while the resolve request is in flight,
 * [CLOSED] after the Gateway settled the Run with no answer — the hand-off the failure notice
 * reads. A refused, unsupported, or recovered check clears the field.
 */
enum class UnknownRunCheck {
    CHECKING,
    CLOSED,
}
