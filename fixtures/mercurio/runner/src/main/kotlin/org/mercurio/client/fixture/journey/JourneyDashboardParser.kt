package org.mercurio.client.fixture.journey

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray

internal object JourneyDashboardParser {
    internal fun parse(root: JsonObject): JourneyDashboardConfig? {
        val element = root["dashboard"]?.takeUnless { value -> value is JsonNull }
        return element?.let { value -> parseDashboard(value) }
    }

    private fun parseDashboard(element: JsonElement): JourneyDashboardConfig {
        val dashboard =
            element as? JsonObject
                ?: throw JourneyScenarioFormatException("Field 'dashboard' must be an object.")
        rejectUnknownKeys(dashboard, allowedDashboardKeys, "dashboard")
        return JourneyDashboardConfig(
            installId = JourneyScenarioJson.optionalString(dashboard, "install_id"),
            version = JourneyScenarioJson.optionalString(dashboard, "version") ?: DEFAULT_DASHBOARD_VERSION,
            releaseDate =
                JourneyScenarioJson.optionalString(dashboard, "release_date") ?: DEFAULT_DASHBOARD_RELEASE_DATE,
            gatewayRunning = JourneyScenarioJson.optionalBoolean(dashboard, "gateway_running", default = true),
            gatewayState =
                JourneyScenarioJson.optionalString(dashboard, "gateway_state") ?: DEFAULT_DASHBOARD_GATEWAY_STATE,
            gatewayMode = parseGatewayMode(JourneyScenarioJson.optionalString(dashboard, "gateway_mode")),
            profiles = parseProfiles(dashboard),
            authRequired = JourneyScenarioJson.optionalBoolean(dashboard, "auth_required", default = true),
            nativePkce = JourneyScenarioJson.optionalBoolean(dashboard, "native_pkce", default = true),
            provider = JourneyScenarioJson.optionalString(dashboard, "provider") ?: DEFAULT_DASHBOARD_PROVIDER,
            userId = JourneyScenarioJson.optionalString(dashboard, "user_id") ?: DEFAULT_DASHBOARD_USER_ID,
            expiresAt = JourneyScenarioJson.optionalInt(dashboard, "expires_at") ?: DEFAULT_DASHBOARD_EXPIRES_AT,
            expireAfterProfileReads = JourneyScenarioJson.optionalInt(dashboard, "expire_after_profile_reads"),
        )
    }

    private fun parseGatewayMode(value: String?): JourneyDashboardGatewayMode =
        if (value == null) {
            JourneyDashboardGatewayMode.MULTIPLEX
        } else {
            JourneyDashboardGatewayMode.entries.firstOrNull { mode -> mode.wireValue == value }
                ?: throw JourneyScenarioFormatException("Unsupported dashboard gateway_mode '$value'.")
        }

    private fun parseProfiles(dashboard: JsonObject): List<JourneyDashboardProfile> =
        dashboard["profiles"]?.jsonArray.orEmpty().mapIndexed { index, element -> parseProfile(element, index) }

    private fun parseProfile(
        element: JsonElement,
        index: Int,
    ): JourneyDashboardProfile {
        val profile =
            element as? JsonObject
                ?: throw JourneyScenarioFormatException("Field 'dashboard.profiles[$index]' must be an object.")
        rejectUnknownKeys(profile, allowedDashboardProfileKeys, "dashboard.profiles[$index]")
        val name = JourneyScenarioJson.requiredString(profile, "name")
        return JourneyDashboardProfile(
            name = name,
            isDefault = JourneyScenarioJson.optionalBoolean(profile, "is_default", default = false),
            model = JourneyScenarioJson.optionalString(profile, "model"),
            provider = JourneyScenarioJson.optionalString(profile, "provider"),
            hasEnv = JourneyScenarioJson.optionalBoolean(profile, "has_env", default = false),
            skillCount = JourneyScenarioJson.optionalInt(profile, "skill_count") ?: 0,
            gatewayRunning = JourneyScenarioJson.optionalBoolean(profile, "gateway_running", default = false),
            description = JourneyScenarioJson.optionalString(profile, "description").orEmpty(),
            descriptionAuto = JourneyScenarioJson.optionalBoolean(profile, "description_auto", default = false),
            displayName = JourneyScenarioJson.optionalString(profile, "display_name") ?: name,
            distributionName = JourneyScenarioJson.optionalString(profile, "distribution_name"),
            distributionVersion = JourneyScenarioJson.optionalString(profile, "distribution_version"),
            distributionSource = JourneyScenarioJson.optionalString(profile, "distribution_source"),
            hasAlias = JourneyScenarioJson.optionalBoolean(profile, "has_alias", default = false),
        )
    }
}

private val allowedDashboardKeys =
    setOf(
        "install_id",
        "version",
        "release_date",
        "gateway_running",
        "gateway_state",
        "gateway_mode",
        "profiles",
        "auth_required",
        "native_pkce",
        "provider",
        "user_id",
        "expires_at",
        "expire_after_profile_reads",
    )

private val allowedDashboardProfileKeys =
    setOf(
        "name",
        "is_default",
        "model",
        "provider",
        "has_env",
        "skill_count",
        "gateway_running",
        "description",
        "description_auto",
        "display_name",
        "distribution_name",
        "distribution_version",
        "distribution_source",
        "has_alias",
    )
