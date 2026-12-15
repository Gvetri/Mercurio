package org.mercurio.client.feature.entry.domain

/**
 * The outcome of reading the authenticated profile list. A `401` answer reads as
 * [SessionExpired] and every other failure or malformed payload reads as [Unavailable].
 */
sealed interface DashboardProfilesResult {
    data class Loaded(
        val profiles: List<DashboardProfile>,
    ) : DashboardProfilesResult

    data object SessionExpired : DashboardProfilesResult

    data object Unavailable : DashboardProfilesResult
}
