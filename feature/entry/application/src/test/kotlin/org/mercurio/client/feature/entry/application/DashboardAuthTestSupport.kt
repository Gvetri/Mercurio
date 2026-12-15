package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.mercurio.client.feature.entry.domain.DashboardSession
import org.mercurio.client.feature.entry.domain.PkceChallengeGenerator

internal const val DETERMINISTIC_VERIFIER = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8"

internal const val DETERMINISTIC_STATE = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYX"

internal const val DETERMINISTIC_CHALLENGE = "6oZqdX5MOLq_qBJ8vppAnT4fk6AP8UiP9zX8-Rev_9A"

internal fun deterministicPkceGenerator(): PkceChallengeGenerator =
    PkceChallengeGenerator { count -> ByteArray(count) { index -> index.toByte() } }

internal fun dashboardSession(
    dashboardOrigin: String = "https://gateway.example",
    accessToken: String = "synthetic-dashboard-access",
    refreshToken: String = "synthetic-dashboard-refresh",
): DashboardSession =
    DashboardSession(
        accessToken = accessToken,
        refreshToken = refreshToken,
        expiresAtEpochSeconds = 1_893_456_000L,
        provider = "synthetic",
        userId = "synthetic-user",
        dashboardOrigin = dashboardOrigin,
    )

internal fun dashboardProfiles(): List<DashboardProfile> =
    listOf(
        DashboardProfile(name = "default", isDefault = true, gatewayRunning = true, displayName = "Default"),
        DashboardProfile(name = "records-dev", gatewayRunning = true, displayName = "Records Dev"),
    )
