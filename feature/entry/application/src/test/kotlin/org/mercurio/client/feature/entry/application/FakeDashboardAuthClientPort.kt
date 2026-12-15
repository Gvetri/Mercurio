package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.DashboardAuthClientPort
import org.mercurio.client.feature.entry.domain.DashboardProfilesResult
import org.mercurio.client.feature.entry.domain.DashboardSession
import org.mercurio.client.feature.entry.domain.DashboardTokenExchangeResult

internal data class DashboardExchangeCall(
    val dashboardOrigin: String,
    val code: String,
    val codeVerifier: String,
)

internal data class DashboardProfileCall(
    val dashboardOrigin: String,
    val accessToken: String,
)

internal data class DashboardLogoutCall(
    val dashboardOrigin: String,
    val session: DashboardSession,
)

internal class FakeDashboardAuthClientPort(
    var exchangeResult: DashboardTokenExchangeResult = DashboardTokenExchangeResult.Failed,
    var refreshResult: DashboardTokenExchangeResult = DashboardTokenExchangeResult.Failed,
    var profilesResult: DashboardProfilesResult = DashboardProfilesResult.Unavailable,
) : DashboardAuthClientPort {
    val exchangeCalls = mutableListOf<DashboardExchangeCall>()
    val refreshCalls = mutableListOf<String>()
    val profileCalls = mutableListOf<DashboardProfileCall>()
    val logoutCalls = mutableListOf<DashboardLogoutCall>()
    var logoutFailure: Throwable? = null

    override fun exchangeCode(
        dashboardOrigin: String,
        code: String,
        codeVerifier: String,
    ): DashboardTokenExchangeResult {
        exchangeCalls += DashboardExchangeCall(dashboardOrigin, code, codeVerifier)
        return exchangeResult
    }

    override fun refresh(
        dashboardOrigin: String,
        refreshToken: String,
    ): DashboardTokenExchangeResult {
        refreshCalls += refreshToken
        return refreshResult
    }

    override fun logout(
        dashboardOrigin: String,
        session: DashboardSession,
    ) {
        logoutCalls += DashboardLogoutCall(dashboardOrigin, session)
        logoutFailure?.let { failure -> throw failure }
    }

    override fun fetchProfiles(
        dashboardOrigin: String,
        accessToken: String,
    ): DashboardProfilesResult {
        profileCalls += DashboardProfileCall(dashboardOrigin, accessToken)
        return profilesResult
    }
}
