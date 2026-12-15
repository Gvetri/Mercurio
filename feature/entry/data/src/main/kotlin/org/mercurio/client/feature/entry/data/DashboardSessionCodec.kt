package org.mercurio.client.feature.entry.data

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.mercurio.client.feature.entry.domain.DashboardSession

/**
 * The storage codec of one dashboard session. The wiring module encrypts the encoded text into the
 * credential tier record of its instance namespace.
 */
object DashboardSessionCodec {
    fun encode(session: DashboardSession): String =
        buildJsonObject {
            put(DashboardAuthJson.ACCESS_TOKEN, session.accessToken)
            put(DashboardAuthJson.REFRESH_TOKEN, session.refreshToken)
            put(DashboardAuthJson.EXPIRES_AT, session.expiresAtEpochSeconds)
            put(DashboardAuthJson.PROVIDER, session.provider)
            put(DashboardAuthJson.USER_ID, session.userId)
            put(DashboardAuthJson.DASHBOARD_ORIGIN, session.dashboardOrigin)
        }.toString()

    fun decode(encoded: String): DashboardSession? =
        runCatching {
            val root = DashboardAuthJson.parseObject(encoded)
            DashboardSession(
                accessToken = DashboardAuthJson.requiredString(root, DashboardAuthJson.ACCESS_TOKEN),
                refreshToken = DashboardAuthJson.requiredString(root, DashboardAuthJson.REFRESH_TOKEN),
                expiresAtEpochSeconds = DashboardAuthJson.requiredLong(root, DashboardAuthJson.EXPIRES_AT),
                provider = DashboardAuthJson.requiredString(root, DashboardAuthJson.PROVIDER),
                userId = DashboardAuthJson.requiredString(root, DashboardAuthJson.USER_ID),
                dashboardOrigin = DashboardAuthJson.requiredString(root, DashboardAuthJson.DASHBOARD_ORIGIN),
            )
        }.getOrNull()
}
