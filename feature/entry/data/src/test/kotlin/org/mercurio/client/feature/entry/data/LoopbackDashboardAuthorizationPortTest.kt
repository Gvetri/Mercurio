package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.DashboardAuthorizationResult
import org.mercurio.client.feature.entry.domain.DashboardAuthorizeRequest
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URI
import java.net.URL
import java.net.URLDecoder

class LoopbackDashboardAuthorizationPortTest {
    @Test
    fun the_authorize_url_carries_the_loopback_redirect_and_the_s256_challenge() =
        runTest {
            val launched = mutableListOf<String>()
            val port = LoopbackDashboardAuthorizationPort(browserLauncher = fakeDashboard(launched))

            val result = port.authorize(authorizeRequest())

            assertEquals(DashboardAuthorizationResult.Authorized("synthetic-code", "synthetic-state"), result)
            val url = launched.single()
            assertTrue(url.startsWith("https://gateway.example/auth/native/authorize?"))
            assertTrue(
                Regex(
                    """redirect_uri=http%3A%2F%2F127\.0\.0\.1%3A\d+%2Fcallback""" +
                        """&code_challenge=synthetic-challenge&code_challenge_method=S256&state=synthetic-state""",
                ).containsMatchIn(url),
            )
            assertFalse(url.contains("mercurio:"))
        }

    @Test
    fun a_launch_that_returns_false_fails_closed_and_releases_the_listener() =
        runTest {
            val ports = mutableListOf<Int>()
            val port =
                LoopbackDashboardAuthorizationPort(
                    browserLauncher = { url ->
                        ports += callbackPortOf(url)
                        false
                    },
                )

            val result = port.authorize(authorizeRequest())

            assertEquals(DashboardAuthorizationResult.Failed, result)
            assertTrue(ServerSocket(ports.single()).use { socket -> socket.isBound })
        }

    @Test
    fun a_launcher_that_throws_fails_closed_without_throwing() =
        runTest {
            val port =
                LoopbackDashboardAuthorizationPort(
                    browserLauncher = { throw IllegalStateException("synthetic launcher failure") },
                )

            val result = port.authorize(authorizeRequest())

            assertEquals(DashboardAuthorizationResult.Failed, result)
        }

    @Test
    fun cancelling_the_waiting_authorize_closes_the_listener_and_propagates_cancellation() =
        runTest {
            val launched = CompletableDeferred<Int>()
            val port =
                LoopbackDashboardAuthorizationPort(
                    browserLauncher = { url ->
                        launched.complete(callbackPortOf(url))
                        true
                    },
                )
            val authorization = async { port.authorize(authorizeRequest()) }
            val callbackPort = launched.await()

            authorization.cancel()
            val error = runCatching { authorization.await() }.exceptionOrNull()

            assertTrue(error is CancellationException)
            assertTrue(ServerSocket(callbackPort).use { socket -> socket.isBound })
        }

    @Test
    fun the_browser_launcher_receives_a_callback_with_the_echoed_state() =
        runTest {
            val echoedStates = mutableListOf<String>()
            val port =
                LoopbackDashboardAuthorizationPort(
                    browserLauncher = { url ->
                        val query = queryParameters(url)
                        val redirectUri = query.getValue("redirect_uri")
                        val state = query.getValue("state")
                        echoedStates += state
                        sendCallback(redirectUri, "code=synthetic-code&state=$state")
                        true
                    },
                )

            val result = port.authorize(authorizeRequest(state = "synthetic-state"))

            assertEquals("synthetic-state", echoedStates.single())
            assertEquals(DashboardAuthorizationResult.Authorized("synthetic-code", "synthetic-state"), result)
        }

    private fun authorizeRequest(state: String = "synthetic-state"): DashboardAuthorizeRequest =
        DashboardAuthorizeRequest(
            dashboardOrigin = "https://gateway.example",
            codeChallenge = "synthetic-challenge",
            state = state,
        )

    private fun fakeDashboard(launched: MutableList<String>): (String) -> Boolean =
        { url ->
            launched += url
            val query = queryParameters(url)
            val redirectUri = query.getValue("redirect_uri")
            val state = query.getValue("state")
            assertEquals("synthetic-challenge", query.getValue("code_challenge"))
            assertEquals("S256", query.getValue("code_challenge_method"))
            sendCallback(redirectUri, "code=synthetic-code&state=$state")
            true
        }

    private fun queryParameters(url: String): Map<String, String> =
        URI(url).rawQuery.split('&').associate { pair ->
            val key = URLDecoder.decode(pair.substringBefore('='), "UTF-8")
            val value = URLDecoder.decode(pair.substringAfter('='), "UTF-8")
            key to value
        }

    private fun callbackPortOf(url: String): Int = URI(queryParameters(url).getValue("redirect_uri")).port

    private fun sendCallback(
        redirectUri: String,
        query: String,
    ) {
        val connection = URL("$redirectUri?$query").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            check(connection.responseCode == 200) { "The loopback callback did not answer 200." }
        } finally {
            connection.disconnect()
        }
    }
}
