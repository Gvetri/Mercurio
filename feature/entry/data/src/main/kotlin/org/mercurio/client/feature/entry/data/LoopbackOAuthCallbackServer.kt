package org.mercurio.client.feature.entry.data

import org.mercurio.client.feature.entry.domain.DashboardAuthorizationResult
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder

/**
 * The ephemeral loopback callback listener of one dashboard sign-in. It binds strictly to
 * `127.0.0.1` on an operating-system chosen port, reads one `GET /callback` request, answers with a
 * minimal HTML page, and closes the server socket after the callback, a timeout, or a close.
 */
internal class LoopbackOAuthCallbackServer(
    timeoutMillis: Int = DEFAULT_TIMEOUT_MILLIS,
) : AutoCloseable {
    private val serverSocket: ServerSocket
    private val readTimeoutMillis: Int

    init {
        require(timeoutMillis > 0) { "The loopback callback timeout must be positive." }
        readTimeoutMillis = timeoutMillis
        serverSocket = ServerSocket(0, BACKLOG, InetAddress.getByName(LOOPBACK_HOST))
        serverSocket.soTimeout = timeoutMillis
    }

    val port: Int
        get() = serverSocket.localPort

    val redirectUri: String
        get() = "http://$LOOPBACK_HOST:$port$CALLBACK_PATH"

    val isClosed: Boolean
        get() = serverSocket.isClosed

    fun awaitCallback(): DashboardAuthorizationResult =
        try {
            serverSocket.accept().use(::handleConnection)
        } catch (_: SocketTimeoutException) {
            DashboardAuthorizationResult.Failed
        } catch (_: IOException) {
            if (serverSocket.isClosed) DashboardAuthorizationResult.Cancelled else DashboardAuthorizationResult.Failed
        } finally {
            close()
        }

    override fun close() {
        runCatching { serverSocket.close() }
    }

    private fun handleConnection(socket: Socket): DashboardAuthorizationResult {
        socket.soTimeout = readTimeoutMillis
        val target = readRequestLine(socket)?.split(' ')?.getOrNull(1)
        val callback = target?.let(::parseCallback)
        return if (callback == null) {
            writeResponse(socket, badRequestResponse())
            DashboardAuthorizationResult.Failed
        } else {
            writeResponse(socket, successResponse())
            DashboardAuthorizationResult.Authorized(callback.code, callback.state)
        }
    }

    private fun readRequestLine(socket: Socket): String? {
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.US_ASCII))
        val requestLine = reader.readLine() ?: return null
        var line = reader.readLine()
        while (!line.isNullOrEmpty()) {
            line = reader.readLine()
        }
        return requestLine
    }

    private fun parseCallback(requestTarget: String): LoopbackCallback? {
        val path = requestTarget.substringBefore('?')
        val parameters = parseQuery(requestTarget.substringAfter('?', ""))
        val code = parameters[QUERY_CODE].orEmpty().takeIf(String::isNotBlank)
        val state = parameters[QUERY_STATE].orEmpty().takeIf(String::isNotBlank)
        return if (path == CALLBACK_PATH && code != null && state != null) LoopbackCallback(code, state) else null
    }

    private fun parseQuery(query: String): Map<String, String> =
        query.split('&')
            .filter { pair -> pair.contains('=') }
            .associate { pair ->
                val key = decode(pair.substringBefore('='))
                val value = decode(pair.substringAfter('='))
                key to value
            }

    private fun decode(value: String): String = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private fun writeResponse(
        socket: Socket,
        response: String,
    ) {
        val output = socket.getOutputStream()
        output.write(response.toByteArray(Charsets.UTF_8))
        output.flush()
    }

    private data class LoopbackCallback(
        val code: String,
        val state: String,
    )

    private companion object {
        const val LOOPBACK_HOST = "127.0.0.1"
        const val BACKLOG = 1
        const val CALLBACK_PATH = "/callback"
        const val QUERY_CODE = "code"
        const val QUERY_STATE = "state"
        const val DEFAULT_TIMEOUT_MILLIS = 180_000
        const val SUCCESS_BODY =
            "<!DOCTYPE html><html><head><title>Mercurio</title></head>" +
                "<body><h1>Sign-in complete</h1><p>You can return to Mercurio.</p></body></html>"
        const val BAD_REQUEST_BODY =
            "<!DOCTYPE html><html><head><title>Mercurio</title></head>" +
                "<body><h1>Sign-in failed</h1><p>Return to Mercurio and try again.</p></body></html>"

        fun successResponse(): String = httpResponse("200 OK", SUCCESS_BODY)

        fun badRequestResponse(): String = httpResponse("400 Bad Request", BAD_REQUEST_BODY)

        fun httpResponse(
            status: String,
            body: String,
        ): String =
            "HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: ${body.toByteArray(Charsets.UTF_8).size}\r\nConnection: close\r\n\r\n$body"
    }
}
