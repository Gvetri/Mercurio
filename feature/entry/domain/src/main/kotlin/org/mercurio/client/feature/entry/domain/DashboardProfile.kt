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
}
