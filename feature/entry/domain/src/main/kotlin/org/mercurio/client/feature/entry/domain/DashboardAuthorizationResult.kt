package org.mercurio.client.feature.entry.domain

/**
 * The single callback the loopback listener receives: the authorization code and the state the
 * dashboard echoed back. [Cancelled] means the listener closed before a callback arrived.
 */
sealed interface DashboardAuthorizationResult {
    data class Authorized(
        val code: String,
        val state: String,
    ) : DashboardAuthorizationResult

    data object Cancelled : DashboardAuthorizationResult

    data object Failed : DashboardAuthorizationResult
}
