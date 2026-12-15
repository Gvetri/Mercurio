package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.mercurio.client.feature.entry.domain.DashboardAuthorizationPort
import org.mercurio.client.feature.entry.domain.DashboardAuthorizationResult
import org.mercurio.client.feature.entry.domain.DashboardAuthorizeRequest
import org.mercurio.client.feature.entry.domain.isLoopbackCallbackRedirectUri
import java.net.URLEncoder

/**
 * The native PKCE browser leg: opens the ephemeral loopback listener, opens the dashboard
 * authorize page in the system browser, and awaits the single loopback callback. The listener is
 * closed before the call returns and when the call is cancelled.
 */
class LoopbackDashboardAuthorizationPort(
    private val browserLauncher: (String) -> Boolean,
    private val timeoutMillis: Int = DEFAULT_CALLBACK_TIMEOUT_MILLIS,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DashboardAuthorizationPort {
    override suspend fun authorize(request: DashboardAuthorizeRequest): DashboardAuthorizationResult =
        coroutineScope {
            val server = LoopbackOAuthCallbackServer(timeoutMillis)
            try {
                val callback = async(ioDispatcher) { server.awaitCallback() }
                if (launchAuthorizePage(request, server.redirectUri)) {
                    awaitCallbackOrClose(callback, server)
                } else {
                    finishUnlaunched(callback, server)
                }
            } finally {
                server.close()
            }
        }

    private fun launchAuthorizePage(
        request: DashboardAuthorizeRequest,
        redirectUri: String,
    ): Boolean {
        if (!isLoopbackCallbackRedirectUri(redirectUri)) return false
        return runCatching { browserLauncher(authorizeUrl(request, redirectUri)) }.getOrDefault(false)
    }

    private fun finishUnlaunched(
        callback: Deferred<DashboardAuthorizationResult>,
        server: LoopbackOAuthCallbackServer,
    ): DashboardAuthorizationResult {
        server.close()
        callback.cancel()
        return DashboardAuthorizationResult.Failed
    }

    private suspend fun awaitCallbackOrClose(
        callback: Deferred<DashboardAuthorizationResult>,
        server: LoopbackOAuthCallbackServer,
    ): DashboardAuthorizationResult =
        try {
            callback.await()
        } catch (error: CancellationException) {
            server.close()
            throw error
        }

    private fun authorizeUrl(
        request: DashboardAuthorizeRequest,
        redirectUri: String,
    ): String =
        buildString {
            append(request.dashboardOrigin)
            append(AUTHORIZE_PATH)
            append('?')
            append(QUERY_REDIRECT_URI).append('=').append(encode(redirectUri))
            append('&')
            append(QUERY_CODE_CHALLENGE).append('=').append(encode(request.codeChallenge))
            append('&')
            append(QUERY_CODE_CHALLENGE_METHOD).append('=').append(request.codeChallengeMethod)
            append('&')
            append(QUERY_STATE).append('=').append(encode(request.state))
        }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    private companion object {
        const val AUTHORIZE_PATH = "/auth/native/authorize"
        const val QUERY_REDIRECT_URI = "redirect_uri"
        const val QUERY_CODE_CHALLENGE = "code_challenge"
        const val QUERY_CODE_CHALLENGE_METHOD = "code_challenge_method"
        const val QUERY_STATE = "state"
        const val DEFAULT_CALLBACK_TIMEOUT_MILLIS = 180_000
    }
}
