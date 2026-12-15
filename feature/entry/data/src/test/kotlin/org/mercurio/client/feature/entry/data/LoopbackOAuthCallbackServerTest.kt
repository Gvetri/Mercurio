package org.mercurio.client.feature.entry.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.DashboardAuthorizationResult
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference

class LoopbackOAuthCallbackServerTest {
    @Test
    fun the_server_binds_a_loopback_redirect_uri_on_an_ephemeral_port() {
        val server = LoopbackOAuthCallbackServer()
        try {
            assertTrue(server.port in 1..65535)
            assertEquals("http://127.0.0.1:${server.port}/callback", server.redirectUri)
        } finally {
            server.close()
        }
    }

    @Test
    fun a_callback_with_code_and_state_answers_authorized_with_an_html_body_and_closes_the_socket() {
        val server = LoopbackOAuthCallbackServer()
        val response = AtomicReference<String>()
        val client =
            Thread {
                response.set(
                    sendRequest(server.port, "GET /callback?code=synthetic-code&state=synthetic-state HTTP/1.1"),
                )
            }
        client.start()

        val result = server.awaitCallback()
        client.join()

        assertEquals(DashboardAuthorizationResult.Authorized("synthetic-code", "synthetic-state"), result)
        assertTrue(server.isClosed)
        val http = response.get()
        assertTrue(http.startsWith("HTTP/1.1 200 OK"))
        assertTrue(http.contains("Content-Type: text/html; charset=utf-8"))
        assertTrue(http.contains("<!DOCTYPE html>"))
    }

    @Test
    fun a_percent_encoded_code_and_state_are_decoded() {
        val server = LoopbackOAuthCallbackServer()
        val client =
            Thread {
                sendRequest(server.port, "GET /callback?code=synthetic%2Dcode&state=state%2D1 HTTP/1.1")
            }
        client.start()

        val result = server.awaitCallback()
        client.join()

        assertEquals(DashboardAuthorizationResult.Authorized("synthetic-code", "state-1"), result)
    }

    @Test
    fun a_callback_without_a_code_or_state_answers_bad_request_and_then_fails() {
        val responseWithoutCode = captureResponse("/callback?state=synthetic-state")

        assertEquals(DashboardAuthorizationResult.Failed, responseWithoutCode.first)
        assertTrue(responseWithoutCode.second.startsWith("HTTP/1.1 400 Bad Request"))
    }

    @Test
    fun a_callback_without_a_state_answers_bad_request_and_then_fails() {
        val responseWithoutState = captureResponse("/callback?code=synthetic-code")

        assertEquals(DashboardAuthorizationResult.Failed, responseWithoutState.first)
        assertTrue(responseWithoutState.second.startsWith("HTTP/1.1 400 Bad Request"))
    }

    @Test
    fun a_request_for_another_path_answers_bad_request_and_then_fails() {
        val response = captureResponse("/other?code=synthetic-code&state=synthetic-state")

        assertEquals(DashboardAuthorizationResult.Failed, response.first)
        assertTrue(response.second.startsWith("HTTP/1.1 400 Bad Request"))
    }

    @Test
    fun a_silent_listener_times_out_with_failed() {
        val server = LoopbackOAuthCallbackServer(timeoutMillis = TIMEOUT_MILLIS)

        val result = server.awaitCallback()

        assertEquals(DashboardAuthorizationResult.Failed, result)
        assertTrue(server.isClosed)
    }

    @Test
    fun closing_the_listener_while_it_waits_returns_cancelled() {
        val server = LoopbackOAuthCallbackServer()
        val result = AtomicReference<DashboardAuthorizationResult>()
        val waiter = Thread { result.set(server.awaitCallback()) }
        waiter.start()
        server.close()

        waiter.join()

        assertEquals(DashboardAuthorizationResult.Cancelled, result.get())
        assertTrue(server.isClosed)
    }

    @Test
    fun a_non_positive_timeout_is_rejected() {
        assertTrue(runCatching { LoopbackOAuthCallbackServer(timeoutMillis = 0) }.isFailure)
    }

    private fun captureResponse(target: String): Pair<DashboardAuthorizationResult, String> {
        val server = LoopbackOAuthCallbackServer()
        val response = AtomicReference<String>()
        val client =
            Thread {
                response.set(sendRequest(server.port, "GET $target HTTP/1.1"))
            }
        client.start()
        val result = server.awaitCallback()
        client.join()
        return result to response.get()
    }

    private fun sendRequest(
        port: Int,
        requestLine: String,
    ): String =
        Socket(LOOPBACK_HOST, port).use { socket ->
            val request = "$requestLine\r\nHost: $LOOPBACK_HOST:$port\r\nConnection: close\r\n\r\n"
            socket.getOutputStream().write(request.toByteArray(Charsets.US_ASCII))
            socket.getOutputStream().flush()
            socket.getInputStream().bufferedReader(Charsets.US_ASCII).readText()
        }

    private companion object {
        const val LOOPBACK_HOST = "127.0.0.1"
        const val TIMEOUT_MILLIS = 20
    }
}
