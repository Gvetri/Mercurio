package org.mercurio.client.feature.entry.domain

/**
 * The dashboard origin client: the native PKCE token routes and the authenticated profile list.
 * No call carries a Gateway API key.
 */
interface DashboardAuthClientPort {
    fun exchangeCode(
        dashboardOrigin: String,
        code: String,
        codeVerifier: String,
    ): DashboardTokenExchangeResult

    fun refresh(
        dashboardOrigin: String,
        refreshToken: String,
    ): DashboardTokenExchangeResult

    fun logout(
        dashboardOrigin: String,
        session: DashboardSession,
    )

    fun fetchProfiles(
        dashboardOrigin: String,
        accessToken: String,
    ): DashboardProfilesResult
}
