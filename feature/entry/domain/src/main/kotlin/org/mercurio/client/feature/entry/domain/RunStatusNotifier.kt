package org.mercurio.client.feature.entry.domain

/** Intent extra carrying the connection id of the Run a status notification belongs to. */
const val RUN_STATUS_NOTIFICATION_EXTRA_CONNECTION_ID = "org.mercurio.client.notification.connection_id"

/** Intent extra carrying the Session id of the Run a status notification belongs to. */
const val RUN_STATUS_NOTIFICATION_EXTRA_SESSION_ID = "org.mercurio.client.notification.session_id"

/** Best-effort poster for terminal Run status notifications. */
interface RunStatusNotifier {
    /**
     * Posts at most one notification for [run] in [state], routed to [connectionId].
     *
     * Implementations must derive all content from [state]; conversation data,
     * credentials, headers, tool data, and endpoint data must never be included. The
     * connection id is routing metadata only.
     */
    fun postTerminal(
        run: Run,
        state: RunPresentationState,
        connectionId: ConnectionId,
    )
}
