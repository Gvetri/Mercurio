package org.mercurio.client.feature.entry.domain

data class InstanceIdentity(
    val installId: String? = null,
    val origin: String,
) {
    init {
        require(origin.isNotBlank()) { "Instance origin must not be blank." }
        require(!origin.endsWith("/")) { "Instance origin must not end with a slash." }
        require(installId == null || installId.isNotBlank()) { "Install id must not be blank." }
    }

    val key: String
        get() = installId ?: origin
}
