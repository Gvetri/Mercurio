package org.mercurio.client.feature.entry.presentation

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.mercurio.client.feature.entry.domain.DashboardProfileAvailability

@Composable
internal fun GatewayDetailProfileMetadata(detail: GatewayDetailUiState) {
    val profile = detail.matchingDashboardProfile() ?: return
    GatewayDetailFactRow(
        label = stringResource(R.string.gateway_detail_fact_display_name),
        value = profile.displayTitle,
    )
    val modelSummary = profile.modelProviderSummary
    if (modelSummary.isNotBlank()) {
        GatewayDetailFactRow(
            label = stringResource(R.string.gateway_detail_fact_model),
            value = modelSummary,
        )
    }
    if (profile.description.isNotBlank()) {
        GatewayDetailFactRow(
            label = stringResource(R.string.gateway_detail_fact_description),
            value = profile.description.trim(),
        )
    }
    GatewayDetailFactRow(
        label = stringResource(R.string.gateway_detail_fact_running),
        value = stringResource(detail.runningStateRes(profile)),
    )
}

private fun GatewayDetailUiState.matchingDashboardProfile(): DashboardProfile? =
    when (val auth = dashboardAuth) {
        is DashboardAuthUiState.SignedIn -> auth.profiles.firstOrNull { profile -> profile.name == profileName }
        is DashboardAuthUiState.Expired -> auth.profiles.firstOrNull { profile -> profile.name == profileName }
        DashboardAuthUiState.Hidden,
        DashboardAuthUiState.SignedOut,
        DashboardAuthUiState.WaitingForBrowser,
        DashboardAuthUiState.Failed,
        -> null
    }

private fun GatewayDetailUiState.runningStateRes(profile: DashboardProfile): Int =
    when (profile.availabilityFor(dashboardGatewayMode, dashboardGatewayRunning)) {
        DashboardProfileAvailability.RUNNING -> R.string.gateway_detail_running_yes
        DashboardProfileAvailability.NOT_RUNNING -> R.string.gateway_detail_running_no
        DashboardProfileAvailability.NO_API_ENDPOINT -> R.string.gateway_profile_state_no_endpoint
    }
