package org.mercurio.client.feature.entry.domain

/**
 * The outcome of a dashboard token exchange or refresh call. Every rejection, transport failure,
 * or malformed bearer payload reads as [Failed].
 */
sealed interface DashboardTokenExchangeResult {
    data class Authenticated(
        val session: DashboardSession,
    ) : DashboardTokenExchangeResult

    data object Failed : DashboardTokenExchangeResult
}
