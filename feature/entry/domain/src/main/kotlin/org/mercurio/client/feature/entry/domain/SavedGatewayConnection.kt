package org.mercurio.client.feature.entry.domain

data class SavedGatewayConnection(
    val id: ConnectionId,
    val machineLabel: String,
    val instance: InstanceIdentity,
    val apiOrigin: String,
    val dashboardOrigin: String? = null,
    val profileName: String = DEFAULT_PROFILE_NAME,
    val credential: String? = null,
    val lastVerifiedAtMillis: Long? = null,
) {
    init {
        require(machineLabel.isNotBlank()) { "Machine label must not be blank." }
        require(apiOrigin.startsWith("https://")) { "API origin must be an HTTPS address." }
        require(!apiOrigin.endsWith("/")) { "API origin must not end with a slash." }
        require(machineLabelFor(apiOrigin).isNotBlank()) { "API origin must name a host." }
        require(dashboardOrigin == null || dashboardOrigin.isValidOrigin()) { "Dashboard origin is invalid." }
        require(profileName.isNotBlank()) { "Profile name must not be blank." }
        require(credential == null || credential.isNotBlank()) { "Credential must not be blank." }
    }

    companion object {
        const val DEFAULT_PROFILE_NAME = "default"
        private const val HTTPS_PREFIX = "https://"

        fun machineLabelFor(apiOrigin: String): String = apiOrigin.substringAfter(HTTPS_PREFIX).substringBefore('/')
    }
}

private fun String.isValidOrigin(): Boolean = startsWith("https://") && !endsWith("/")
