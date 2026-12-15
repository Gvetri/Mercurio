package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.DashboardAuthClientPort
import org.mercurio.client.feature.entry.domain.DashboardProfilesResult
import org.mercurio.client.feature.entry.domain.DashboardSession
import org.mercurio.client.feature.entry.domain.DashboardTokenExchangeResult

internal class FakeDashboardAuthClientPort : DashboardAuthClientPort {
    var exchangeResult: DashboardTokenExchangeResult = DashboardTokenExchangeResult.Failed
    var refreshResult: DashboardTokenExchangeResult = DashboardTokenExchangeResult.Failed
    var profilesResult: DashboardProfilesResult = DashboardProfilesResult.Unavailable
    val exchangeCalls = mutableListOf<String>()
    val profileCalls = mutableListOf<String>()
    val logoutCalls = mutableListOf<DashboardSession>()

    override fun exchangeCode(
        dashboardOrigin: String,
        code: String,
        codeVerifier: String,
    ): DashboardTokenExchangeResult {
        exchangeCalls += code
        return exchangeResult
    }

    override fun refresh(
        dashboardOrigin: String,
        refreshToken: String,
    ): DashboardTokenExchangeResult = refreshResult

    override fun logout(
        dashboardOrigin: String,
        session: DashboardSession,
    ) {
        logoutCalls += session
    }

    override fun fetchProfiles(
        dashboardOrigin: String,
        accessToken: String,
    ): DashboardProfilesResult {
        profileCalls += accessToken
        return profilesResult
    }
}
