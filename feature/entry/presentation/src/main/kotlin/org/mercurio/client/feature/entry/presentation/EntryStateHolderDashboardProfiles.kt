package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.DashboardProfile

internal fun EntryStateHolder.rememberDashboardProfiles(
    instanceKey: String,
    profiles: List<DashboardProfile>,
) {
    if (profiles.isEmpty()) return
    lastDashboardProfilesKey = instanceKey
    lastDashboardProfiles = profiles
}

internal fun EntryStateHolder.lastDashboardProfilesFor(instanceKey: String): List<DashboardProfile> =
    if (instanceKey == lastDashboardProfilesKey) lastDashboardProfiles else emptyList()

internal fun EntryStateHolder.clearLastDashboardProfiles() {
    lastDashboardProfilesKey = null
    lastDashboardProfiles = emptyList()
}
