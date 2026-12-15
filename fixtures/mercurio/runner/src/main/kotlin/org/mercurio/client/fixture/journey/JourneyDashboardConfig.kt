package org.mercurio.client.fixture.journey

/**
 * Deterministic dashboard configuration for one journey scenario. Every value is fixed data, so a
 * scenario declares the public status payload, the native PKCE switches, and the profile metadata
 * without reading a clock or a live Hermes dashboard.
 */
data class JourneyDashboardConfig(
    val installId: String? = null,
    val version: String = DEFAULT_DASHBOARD_VERSION,
    val releaseDate: String = DEFAULT_DASHBOARD_RELEASE_DATE,
    val gatewayRunning: Boolean = true,
    val gatewayState: String = DEFAULT_DASHBOARD_GATEWAY_STATE,
    val gatewayMode: JourneyDashboardGatewayMode = JourneyDashboardGatewayMode.MULTIPLEX,
    val profiles: List<JourneyDashboardProfile> = emptyList(),
    val authRequired: Boolean = true,
    val nativePkce: Boolean = true,
    val provider: String = DEFAULT_DASHBOARD_PROVIDER,
    val userId: String = DEFAULT_DASHBOARD_USER_ID,
    val expiresAt: Int = DEFAULT_DASHBOARD_EXPIRES_AT,
    val expireAfterProfileReads: Int? = null,
) {
    init {
        require(installId == null || installId.isNotBlank()) { "A dashboard install id must not be blank." }
        require(version.isNotBlank()) { "A dashboard version must not be blank." }
        require(releaseDate.isNotBlank()) { "A dashboard release date must not be blank." }
        require(gatewayState.isNotBlank()) { "A dashboard gateway state must not be blank." }
        require(provider.isNotBlank()) { "A dashboard provider must not be blank." }
        require(userId.isNotBlank()) { "A dashboard user id must not be blank." }
        require(expiresAt > 0) { "A dashboard expires_at must be positive." }
        require(expireAfterProfileReads == null || expireAfterProfileReads >= 1) {
            "expire_after_profile_reads must be a positive count."
        }
        require(profiles.map(JourneyDashboardProfile::name).distinct().size == profiles.size) {
            "Dashboard profile names must be unique."
        }
    }
}

/**
 * One profile entry served by the dashboard profile list. The entry carries metadata only and
 * never an API key.
 */
data class JourneyDashboardProfile(
    val name: String,
    val isDefault: Boolean = false,
    val model: String? = null,
    val provider: String? = null,
    val hasEnv: Boolean = false,
    val skillCount: Int = 0,
    val gatewayRunning: Boolean = false,
    val description: String = "",
    val descriptionAuto: Boolean = false,
    val displayName: String = name,
    val distributionName: String? = null,
    val distributionVersion: String? = null,
    val distributionSource: String? = null,
    val hasAlias: Boolean = false,
) {
    init {
        require(name.matches(DASHBOARD_PROFILE_NAME_PATTERN)) {
            "Dashboard profile names must use lowercase kebab-case."
        }
        require(skillCount >= 0) { "A dashboard skill_count must not be negative." }
    }
}

/**
 * The gateway mode a dashboard status probe advertises.
 */
enum class JourneyDashboardGatewayMode(
    val wireValue: String,
) {
    MULTIPLEX("multiplex"),
    SINGLE("single"),
    MULTIPLE("multiple"),
    NONE("none"),
}

private val DASHBOARD_PROFILE_NAME_PATTERN = Regex("[a-z][a-z0-9-]*")

internal const val DEFAULT_DASHBOARD_VERSION = "0.1.0"

internal const val DEFAULT_DASHBOARD_RELEASE_DATE = "2026-12-15"

internal const val DEFAULT_DASHBOARD_GATEWAY_STATE = "running"

internal const val DEFAULT_DASHBOARD_PROVIDER = "synthetic"

internal const val DEFAULT_DASHBOARD_USER_ID = "synthetic-user"

internal const val DEFAULT_DASHBOARD_EXPIRES_AT = 1893456000
