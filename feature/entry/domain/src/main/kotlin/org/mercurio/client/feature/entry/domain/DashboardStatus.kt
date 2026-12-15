package org.mercurio.client.feature.entry.domain

/**
 * The public dashboard status probe answer that carries the instance metadata, gateway mode, and
 * profile names the add flow shows before any login.
 */
data class DashboardStatus(
    val installId: String? = null,
    val version: String,
    val releaseDate: String? = null,
    val gatewayRunning: Boolean,
    val gatewayState: String,
    val gatewayMode: DashboardGatewayMode,
    val profiles: List<String>,
    val authRequired: Boolean,
    val authFlows: Set<DashboardAuthFlow>,
) {
    init {
        require(installId == null || installId.isNotBlank()) { "Install id must not be blank." }
        require(version.isNotBlank()) { "Dashboard version must not be blank." }
        require(releaseDate == null || releaseDate.isNotBlank()) { "Release date must not be blank." }
        require(gatewayState.isNotBlank()) { "Gateway state must not be blank." }
        require(profiles.none(String::isBlank)) { "Profile names must not be blank." }
    }
}

/**
 * The gateway mode a dashboard advertises. A mode this client does not know reads as [UNKNOWN]
 * so a newer dashboard never breaks the probe.
 */
enum class DashboardGatewayMode(
    val wireValue: String?,
) {
    MULTIPLEX("multiplex"),
    SINGLE("single"),
    MULTIPLE("multiple"),
    NONE("none"),
    UNKNOWN(null),
    ;

    companion object {
        fun fromWire(value: String): DashboardGatewayMode =
            entries.firstOrNull { mode -> mode.wireValue == value } ?: UNKNOWN
    }
}

/**
 * One interactive sign-in flow a dashboard advertises. An unknown flow name is dropped so a
 * newer dashboard never breaks the probe.
 */
enum class DashboardAuthFlow(
    val wireValue: String,
) {
    COOKIE("cookie"),
    NATIVE_PKCE("native_pkce"),
    ;

    companion object {
        fun fromWireOrNull(value: String): DashboardAuthFlow? = entries.firstOrNull { flow -> flow.wireValue == value }
    }
}
