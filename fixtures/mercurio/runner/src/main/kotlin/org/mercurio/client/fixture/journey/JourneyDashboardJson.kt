package org.mercurio.client.fixture.journey

import org.mercurio.client.fixture.GatewayHttpSupport

internal object JourneyDashboardJson {
    fun statusJson(config: JourneyDashboardConfig): String =
        buildString {
            append('{')
            config.installId?.let { installId ->
                append("\"install_id\":").append(GatewayHttpSupport.quote(installId)).append(',')
            }
            append("\"version\":").append(GatewayHttpSupport.quote(config.version))
            append(",\"release_date\":").append(GatewayHttpSupport.quote(config.releaseDate))
            append(",\"gateway_running\":").append(config.gatewayRunning)
            append(",\"gateway_state\":").append(GatewayHttpSupport.quote(config.gatewayState))
            append(",\"gateway_mode\":").append(GatewayHttpSupport.quote(config.gatewayMode.wireValue))
            append(",\"profiles\":").append(stringListJson(config.profiles.map(JourneyDashboardProfile::name)))
            append(",\"auth_required\":").append(config.authRequired)
            append(",\"auth_flows\":").append(stringListJson(authFlows(config)))
            append('}')
        }

    fun profilesJson(config: JourneyDashboardConfig): String =
        "{\"profiles\":[" + config.profiles.joinToString(",") { profile -> profileJson(profile) } + "]}"

    fun bearerPayloadJson(session: JourneyDashboardSession): String =
        buildString {
            append("{\"access_token\":").append(GatewayHttpSupport.quote(session.accessToken))
            append(",\"refresh_token\":").append(GatewayHttpSupport.quote(session.refreshToken))
            append(",\"token_type\":\"Bearer\",\"expires_at\":").append(session.expiresAt)
            append(",\"provider\":").append(GatewayHttpSupport.quote(session.provider))
            append(",\"user_id\":").append(GatewayHttpSupport.quote(session.userId))
            append('}')
        }

    fun errorJson(
        error: String,
        detail: String,
    ): String =
        "{\"error\":" + GatewayHttpSupport.quote(error) +
            ",\"detail\":" + GatewayHttpSupport.quote(detail) + "}"

    fun sessionExpiredJson(): String = errorJson("session_expired", "The dashboard session expired or is not valid.")

    const val LOGGED_OUT_JSON: String = "{\"status\":\"logged_out\"}"

    const val EXPIRED_JSON: String = "{\"expired\":true}"

    private fun profileJson(profile: JourneyDashboardProfile): String =
        buildString {
            append("{\"name\":").append(GatewayHttpSupport.quote(profile.name))
            append(",\"is_default\":").append(profile.isDefault)
            append(",\"model\":").append(GatewayHttpSupport.jsonValue(profile.model))
            append(",\"provider\":").append(GatewayHttpSupport.jsonValue(profile.provider))
            append(",\"has_env\":").append(profile.hasEnv)
            append(",\"skill_count\":").append(profile.skillCount)
            append(",\"gateway_running\":").append(profile.gatewayRunning)
            append(",\"description\":").append(GatewayHttpSupport.quote(profile.description))
            append(",\"description_auto\":").append(profile.descriptionAuto)
            append(",\"display_name\":").append(GatewayHttpSupport.quote(profile.displayName))
            append(",\"distribution_name\":").append(GatewayHttpSupport.jsonValue(profile.distributionName))
            append(",\"distribution_version\":").append(GatewayHttpSupport.jsonValue(profile.distributionVersion))
            append(",\"distribution_source\":").append(GatewayHttpSupport.jsonValue(profile.distributionSource))
            append(",\"has_alias\":").append(profile.hasAlias)
            append('}')
        }

    private fun stringListJson(values: List<String>): String =
        values.joinToString(",", "[", "]") { value -> GatewayHttpSupport.quote(value) }

    private fun authFlows(config: JourneyDashboardConfig): List<String> =
        when {
            !config.authRequired -> emptyList()
            config.nativePkce -> listOf("cookie", "native_pkce")
            else -> listOf("cookie")
        }
}
