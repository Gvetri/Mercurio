package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.DashboardAuthClientPort
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardAuthorizationPort
import org.mercurio.client.feature.entry.domain.DashboardAuthorizationResult
import org.mercurio.client.feature.entry.domain.DashboardAuthorizeRequest
import org.mercurio.client.feature.entry.domain.DashboardProfile
import org.mercurio.client.feature.entry.domain.DashboardProfilesResult
import org.mercurio.client.feature.entry.domain.DashboardSession
import org.mercurio.client.feature.entry.domain.DashboardSessionStore
import org.mercurio.client.feature.entry.domain.DashboardTokenExchangeResult
import org.mercurio.client.feature.entry.domain.InstanceIdentity
import org.mercurio.client.feature.entry.domain.PkceChallengeGenerator

data class SignInToDashboardRequest(
    val instance: InstanceIdentity,
    val dashboardOrigin: String,
    val authFlows: Set<DashboardAuthFlow>,
)

sealed interface DashboardSignInResult {
    data class SignedIn(
        val profiles: List<DashboardProfile>,
    ) : DashboardSignInResult

    data object Cancelled : DashboardSignInResult

    data object Failed : DashboardSignInResult
}

/**
 * Runs the native PKCE sign-in of one dashboard instance: mints the verifier and state, opens
 * the browser authorization leg, checks the returned state against the sent state, exchanges the
 * code, stores the session under the instance key, and loads the authenticated profile list.
 *
 * The caller must advertise `native_pkce`; without it the sign-in fails before the browser opens.
 * A state mismatch fails closed and exchanges no code.
 */
class SignInToDashboard(
    private val authorizationPort: DashboardAuthorizationPort,
    private val authClient: DashboardAuthClientPort,
    private val sessionStore: DashboardSessionStore,
    private val pkceGenerator: PkceChallengeGenerator = PkceChallengeGenerator(),
) {
    suspend fun execute(request: SignInToDashboardRequest): DashboardSignInResult {
        if (DashboardAuthFlow.NATIVE_PKCE !in request.authFlows) return DashboardSignInResult.Failed
        val attempt = SignInAttempt(pkceGenerator.generateVerifier(), pkceGenerator.generateState())
        return when (val authorization = authorize(request, attempt)) {
            is DashboardAuthorizationResult.Authorized -> completeSignIn(request, attempt, authorization)
            DashboardAuthorizationResult.Cancelled -> DashboardSignInResult.Cancelled
            DashboardAuthorizationResult.Failed -> DashboardSignInResult.Failed
        }
    }

    private suspend fun authorize(
        request: SignInToDashboardRequest,
        attempt: SignInAttempt,
    ): DashboardAuthorizationResult =
        authorizationPort.authorize(
            DashboardAuthorizeRequest(
                dashboardOrigin = request.dashboardOrigin,
                codeChallenge = pkceGenerator.challengeFor(attempt.codeVerifier),
                state = attempt.state,
            ),
        )

    private fun completeSignIn(
        request: SignInToDashboardRequest,
        attempt: SignInAttempt,
        callback: DashboardAuthorizationResult.Authorized,
    ): DashboardSignInResult =
        if (callback.state == attempt.state && callback.code.isNotBlank()) {
            exchangeAndStore(request, attempt, callback.code)
        } else {
            DashboardSignInResult.Failed
        }

    private fun exchangeAndStore(
        request: SignInToDashboardRequest,
        attempt: SignInAttempt,
        code: String,
    ): DashboardSignInResult {
        val exchange = authClient.exchangeCode(request.dashboardOrigin, code, attempt.codeVerifier)
        val session = (exchange as? DashboardTokenExchangeResult.Authenticated)?.session
        return if (session == null) {
            DashboardSignInResult.Failed
        } else {
            sessionStore.save(request.instance.key, session)
            profilesAfterSignIn(request.instance.key, session)
        }
    }

    private fun profilesAfterSignIn(
        instanceKey: String,
        session: DashboardSession,
    ): DashboardSignInResult =
        when (val result = authClient.fetchProfiles(session.dashboardOrigin, session.accessToken)) {
            is DashboardProfilesResult.Loaded -> DashboardSignInResult.SignedIn(result.profiles)
            DashboardProfilesResult.SessionExpired -> {
                sessionStore.clear(instanceKey)
                DashboardSignInResult.Failed
            }
            DashboardProfilesResult.Unavailable -> DashboardSignInResult.SignedIn(emptyList())
        }

    private data class SignInAttempt(
        val codeVerifier: String,
        val state: String,
    )
}
