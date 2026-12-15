package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.DashboardAuthClientPort
import org.mercurio.client.feature.entry.domain.DashboardSessionStore

/**
 * Signs out of one instance dashboard: revokes the session on the dashboard best-effort, then
 * always clears the stored session. The saved connection and the active Gateway choice are never
 * touched.
 */
class SignOutOfDashboard(
    private val authClient: DashboardAuthClientPort,
    private val sessionStore: DashboardSessionStore,
) {
    fun execute(instanceKey: String) {
        val session = sessionStore.load(instanceKey)
        if (session != null) {
            runCatching { authClient.logout(session.dashboardOrigin, session) }
        }
        sessionStore.clear(instanceKey)
    }
}
