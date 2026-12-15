package org.mercurio.client.feature.entry.presentation

internal data class DashboardAuthSectionEvents(
    val signIn: GatewayUiEvent.DashboardAuth,
    val cancel: GatewayUiEvent.DashboardAuth,
    val signOut: GatewayUiEvent.DashboardAuth,
) {
    companion object {
        fun forSurface(detail: Boolean): DashboardAuthSectionEvents =
            if (detail) {
                DashboardAuthSectionEvents(
                    signIn = GatewayUiEvent.DashboardAuth.DetailSignInClicked,
                    cancel = GatewayUiEvent.DashboardAuth.CancelSignInClicked,
                    signOut = GatewayUiEvent.DashboardAuth.DetailSignOutClicked,
                )
            } else {
                DashboardAuthSectionEvents(
                    signIn = GatewayUiEvent.DashboardAuth.SignInClicked,
                    cancel = GatewayUiEvent.DashboardAuth.CancelSignInClicked,
                    signOut = GatewayUiEvent.DashboardAuth.SignOutClicked,
                )
            }
    }
}
