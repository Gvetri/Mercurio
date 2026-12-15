package org.mercurio.client.feature.entry.domain

/**
 * One entry of the authenticated dashboard profile list. It carries the display metadata and
 * never an API key.
 */
data class DashboardProfile(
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
        require(name.isNotBlank()) { "Dashboard profile name must not be blank." }
        require(skillCount >= 0) { "Dashboard profile skill count must not be negative." }
    }

    val displayTitle: String
        get() = displayName.trim().ifEmpty { name }

    val modelProviderSummary: String
        get() =
            listOfNotNull(
                model?.trim()?.takeIf(String::isNotBlank),
                provider?.trim()?.takeIf(String::isNotBlank),
            ).joinToString(" · ")

    /**
     * Classifies what the dashboard metadata says about a profile's connectability.
     *
     * A profile the dashboard reports as running is [DashboardProfileAvailability.RUNNING],
     * including a profile a running multiplexer serves. A profile of an instance with no gateway
     * mode, or of a running instance that does not report the profile as running, has no API
     * endpoint to call. Every other profile is [DashboardProfileAvailability.NOT_RUNNING]. The
     * answer is display data only; the verification request remains the ground truth.
     */
    fun availabilityFor(
        gatewayMode: DashboardGatewayMode,
        instanceGatewayRunning: Boolean,
    ): DashboardProfileAvailability =
        when {
            gatewayRunning -> DashboardProfileAvailability.RUNNING
            gatewayMode == DashboardGatewayMode.NONE -> DashboardProfileAvailability.NO_API_ENDPOINT
            instanceGatewayRunning -> DashboardProfileAvailability.NO_API_ENDPOINT
            else -> DashboardProfileAvailability.NOT_RUNNING
        }
}
