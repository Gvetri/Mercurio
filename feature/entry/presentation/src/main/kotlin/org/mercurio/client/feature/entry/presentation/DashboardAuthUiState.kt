package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.DashboardProfile

/**
 * The dashboard sign-in surface of one instance. [Hidden] renders nothing, which is what an
 * instance without the `native_pkce` flow keeps. [Expired] keeps the last-read profile list.
 */
sealed interface DashboardAuthUiState {
    data object Hidden : DashboardAuthUiState

    data object SignedOut : DashboardAuthUiState

    data object WaitingForBrowser : DashboardAuthUiState

    data object Failed : DashboardAuthUiState

    data class SignedIn(
        val profiles: List<DashboardProfile>,
    ) : DashboardAuthUiState

    data class Expired(
        val profiles: List<DashboardProfile>,
    ) : DashboardAuthUiState
}
