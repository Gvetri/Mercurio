package org.mercurio.client.feature.entry.domain

/**
 * The interactive browser authorization leg. An implementation opens an ephemeral loopback
 * listener, opens the dashboard authorize page in the system browser, and returns the single
 * callback it receives. The listener is closed before the call returns or is cancelled.
 */
interface DashboardAuthorizationPort {
    suspend fun authorize(request: DashboardAuthorizeRequest): DashboardAuthorizationResult
}
