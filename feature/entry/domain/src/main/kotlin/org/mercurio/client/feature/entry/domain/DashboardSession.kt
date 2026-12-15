package org.mercurio.client.feature.entry.domain

/**
 * The signed-in dashboard session of one instance. It is stored under the instance key in the
 * credential tier and never shares a store with a Gateway credential.
 */
data class DashboardSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSeconds: Long,
    val provider: String,
    val userId: String,
    val dashboardOrigin: String,
) {
    init {
        require(accessToken.isNotBlank()) { "Dashboard access token must not be blank." }
        require(refreshToken.isNotBlank()) { "Dashboard refresh token must not be blank." }
        require(expiresAtEpochSeconds > 0) { "Dashboard session expiry must be positive." }
        require(provider.isNotBlank()) { "Dashboard provider must not be blank." }
        require(userId.isNotBlank()) { "Dashboard user id must not be blank." }
        require(dashboardOrigin.isValidDashboardOrigin()) { "Dashboard origin is invalid." }
    }
}
