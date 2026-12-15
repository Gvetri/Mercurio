package org.mercurio.client.feature.entry.data

import org.mercurio.client.feature.entry.domain.DashboardSession

internal object DashboardSessionJsonParser {
    fun parse(
        body: String,
        dashboardOrigin: String,
    ): DashboardSession? =
        runCatching {
            val root = DashboardAuthJson.parseObject(body)
            require(
                DashboardAuthJson.requiredString(root, DashboardAuthJson.TOKEN_TYPE) ==
                    DashboardAuthJson.TOKEN_TYPE_BEARER,
            ) {
                "Unsupported dashboard token type."
            }
            DashboardSession(
                accessToken = DashboardAuthJson.requiredString(root, DashboardAuthJson.ACCESS_TOKEN),
                refreshToken = DashboardAuthJson.requiredString(root, DashboardAuthJson.REFRESH_TOKEN),
                expiresAtEpochSeconds = DashboardAuthJson.requiredLong(root, DashboardAuthJson.EXPIRES_AT),
                provider = DashboardAuthJson.requiredString(root, DashboardAuthJson.PROVIDER),
                userId = DashboardAuthJson.requiredString(root, DashboardAuthJson.USER_ID),
                dashboardOrigin = dashboardOrigin,
            )
        }.getOrNull()
}
