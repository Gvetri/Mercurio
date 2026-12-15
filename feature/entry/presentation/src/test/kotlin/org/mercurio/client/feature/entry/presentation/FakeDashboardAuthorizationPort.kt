package org.mercurio.client.feature.entry.presentation

import kotlinx.coroutines.CompletableDeferred
import org.mercurio.client.feature.entry.domain.DashboardAuthorizationPort
import org.mercurio.client.feature.entry.domain.DashboardAuthorizationResult
import org.mercurio.client.feature.entry.domain.DashboardAuthorizeRequest
import org.mercurio.client.feature.entry.domain.DashboardProfile

internal class FakeDashboardAuthorizationPort : DashboardAuthorizationPort {
    val requests = mutableListOf<DashboardAuthorizeRequest>()
    var gate: CompletableDeferred<Unit>? = null
    var result: DashboardAuthorizationResult? = null

    override suspend fun authorize(request: DashboardAuthorizeRequest): DashboardAuthorizationResult {
        requests += request
        gate?.await()
        return result ?: DashboardAuthorizationResult.Authorized(code = SYNTHETIC_AUTH_CODE, state = request.state)
    }

    companion object {
        const val SYNTHETIC_AUTH_CODE = "synthetic-code"
    }
}

internal fun fakeDashboardProfiles(): List<DashboardProfile> =
    listOf(
        DashboardProfile(name = "default", isDefault = true, gatewayRunning = true, displayName = "Default"),
        DashboardProfile(name = "records-dev", gatewayRunning = true, displayName = "Records Dev"),
    )
