package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.DashboardAuthorizationPort
import org.mercurio.client.feature.entry.domain.DashboardAuthorizationResult
import org.mercurio.client.feature.entry.domain.DashboardAuthorizeRequest

internal class FakeDashboardAuthorizationPort(
    var result: DashboardAuthorizationResult = DashboardAuthorizationResult.Failed,
) : DashboardAuthorizationPort {
    val requests = mutableListOf<DashboardAuthorizeRequest>()

    override suspend fun authorize(request: DashboardAuthorizeRequest): DashboardAuthorizationResult {
        requests += request
        return result
    }
}
