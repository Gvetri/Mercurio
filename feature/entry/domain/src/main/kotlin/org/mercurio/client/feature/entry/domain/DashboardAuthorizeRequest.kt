package org.mercurio.client.feature.entry.domain

/**
 * The interactive authorization request: the dashboard origin, the S256 code challenge, and the
 * opaque state the caller mints for one sign-in attempt.
 */
data class DashboardAuthorizeRequest(
    val dashboardOrigin: String,
    val codeChallenge: String,
    val codeChallengeMethod: String = CODE_CHALLENGE_METHOD_S256,
    val state: String,
) {
    init {
        require(dashboardOrigin.isValidDashboardOrigin()) { "Dashboard origin is invalid." }
        require(codeChallenge.isNotBlank()) { "A PKCE code challenge must not be blank." }
        require(codeChallengeMethod == CODE_CHALLENGE_METHOD_S256) {
            "Only the S256 code challenge method is supported."
        }
        require(state.isNotBlank()) { "An authorization state must not be blank." }
    }

    companion object {
        const val CODE_CHALLENGE_METHOD_S256 = "S256"
    }
}
