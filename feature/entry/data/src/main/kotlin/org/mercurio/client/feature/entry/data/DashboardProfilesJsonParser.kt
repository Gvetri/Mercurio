package org.mercurio.client.feature.entry.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.mercurio.client.feature.entry.domain.DashboardProfile

internal object DashboardProfilesJsonParser {
    fun parse(body: String): List<DashboardProfile>? =
        runCatching {
            val root = DashboardAuthJson.parseObject(body)
            val profiles = root[DashboardAuthJson.PROFILES] as? JsonArray ?: throw InvalidDashboardPayload()
            profiles.map(::profileFrom)
        }.getOrNull()

    private fun profileFrom(element: JsonElement): DashboardProfile {
        val root = element as? JsonObject ?: throw InvalidDashboardPayload()
        val name = DashboardAuthJson.requiredString(root, DashboardAuthJson.NAME)
        return DashboardProfile(
            name = name,
            isDefault = DashboardAuthJson.optionalBoolean(root, DashboardAuthJson.IS_DEFAULT) ?: false,
            model = DashboardAuthJson.optionalString(root, DashboardAuthJson.MODEL),
            provider = DashboardAuthJson.optionalString(root, DashboardAuthJson.PROVIDER),
            hasEnv = DashboardAuthJson.optionalBoolean(root, DashboardAuthJson.HAS_ENV) ?: false,
            skillCount = DashboardAuthJson.optionalInt(root, DashboardAuthJson.SKILL_COUNT) ?: 0,
            gatewayRunning = DashboardAuthJson.optionalBoolean(root, DashboardAuthJson.GATEWAY_RUNNING) ?: false,
            description = DashboardAuthJson.optionalString(root, DashboardAuthJson.DESCRIPTION).orEmpty(),
            descriptionAuto = DashboardAuthJson.optionalBoolean(root, DashboardAuthJson.DESCRIPTION_AUTO) ?: false,
            displayName =
                DashboardAuthJson.optionalString(root, DashboardAuthJson.DISPLAY_NAME)?.takeIf(String::isNotBlank)
                    ?: name,
            distributionName = DashboardAuthJson.optionalString(root, DashboardAuthJson.DISTRIBUTION_NAME),
            distributionVersion = DashboardAuthJson.optionalString(root, DashboardAuthJson.DISTRIBUTION_VERSION),
            distributionSource = DashboardAuthJson.optionalString(root, DashboardAuthJson.DISTRIBUTION_SOURCE),
            hasAlias = DashboardAuthJson.optionalBoolean(root, DashboardAuthJson.HAS_ALIAS) ?: false,
        )
    }
}
