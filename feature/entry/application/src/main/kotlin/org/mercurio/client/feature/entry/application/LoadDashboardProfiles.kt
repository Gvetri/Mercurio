package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.DashboardAuthClientPort
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.mercurio.client.feature.entry.domain.DashboardProfilesResult
import org.mercurio.client.feature.entry.domain.DashboardSessionStore

sealed interface LoadDashboardProfilesResult {
    data class Loaded(
        val profiles: List<DashboardProfile>,
    ) : LoadDashboardProfilesResult

    data object NotSignedIn : LoadDashboardProfilesResult

    data object Expired : LoadDashboardProfilesResult

    data object Unavailable : LoadDashboardProfilesResult
}

/**
 * Reads the authenticated profile list of one instance with its stored session.
 *
 * A `401` answer clears the stored session of that instance and reports [LoadDashboardProfilesResult.Expired];
 * the saved connection and the active Gateway choice are never touched.
 */
class LoadDashboardProfiles(
    private val authClient: DashboardAuthClientPort,
    private val sessionStore: DashboardSessionStore,
) {
    fun execute(instanceKey: String): LoadDashboardProfilesResult {
        val session = sessionStore.load(instanceKey) ?: return LoadDashboardProfilesResult.NotSignedIn
        return when (val result = authClient.fetchProfiles(session.dashboardOrigin, session.accessToken)) {
            is DashboardProfilesResult.Loaded -> LoadDashboardProfilesResult.Loaded(result.profiles)
            DashboardProfilesResult.SessionExpired -> {
                sessionStore.clear(instanceKey)
                LoadDashboardProfilesResult.Expired
            }
            DashboardProfilesResult.Unavailable -> LoadDashboardProfilesResult.Unavailable
        }
    }
}
