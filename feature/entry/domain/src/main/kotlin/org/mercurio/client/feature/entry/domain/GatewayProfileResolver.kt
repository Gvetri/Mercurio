package org.mercurio.client.feature.entry.domain

object GatewayProfileResolver {
    private val profileNamePattern = Regex("^[a-z0-9][a-z0-9_-]{0,63}$")

    fun validateProfileName(profileName: String): String {
        if (!profileNamePattern.matches(profileName)) {
            throw GatewayException(GatewayErrorCategory.INVALID_PROFILE_NAME)
        }
        return profileName
    }

    fun resolveProfileApiBaseUrl(
        normalizedOrigin: String,
        profileName: String,
    ): String {
        val validatedProfileName = validateProfileName(profileName)
        val origin = normalizedOrigin.trimEnd('/')
        return if (validatedProfileName == SavedGatewayConnection.DEFAULT_PROFILE_NAME) {
            origin
        } else {
            "$origin/p/$validatedProfileName"
        }
    }
}
