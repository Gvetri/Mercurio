package org.mercurio.client.feature.entry.data

import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class GatewayTransportTest {
    @Test
    fun redirects_are_not_followed_to_a_second_request() {
        val targetRequests = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/redirect") { exchange ->
            exchange.responseHeaders.add("Location", "/target")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/target") { exchange ->
            targetRequests.incrementAndGet()
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.start()
        try {
            val response =
                OkHttpGatewayTransport().execute(
                    GatewayHttpRequest(
                        method = "GET",
                        url = "http://127.0.0.1:${server.address.port}/redirect",
                        headers = emptyMap(),
                    ),
                )

            assertEquals(302, response.statusCode)
            assertEquals(0, targetRequests.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun post_without_json_body_is_sent_with_an_empty_request_body() {
        val requestBodyBytes = AtomicInteger(-1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/post") { exchange ->
            requestBodyBytes.set(exchange.requestBody.use { it.readBytes().size })
            exchange.sendResponseHeaders(204, -1)
            exchange.close()
        }
        server.start()
        try {
            val response =
                OkHttpGatewayTransport().execute(
                    GatewayHttpRequest(
                        method = "POST",
                        url = "http://127.0.0.1:${server.address.port}/post",
                        headers = emptyMap(),
                    ),
                )

            assertEquals(204, response.statusCode)
            assertEquals(0, requestBodyBytes.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun closing_an_open_event_stream_cancels_without_draining_the_body() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val releaseBody = CountDownLatch(1)
        server.createContext("/events") { exchange ->
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            val body = exchange.responseBody
            body.write("data: first\n\n".toByteArray())
            body.flush()
            releaseBody.await(10, TimeUnit.SECONDS)
            exchange.close()
        }
        server.start()
        try {
            val transport = OkHttpGatewayTransport()
            val stream =
                transport.openEventStream(
                    GatewayHttpRequest(
                        method = "GET",
                        url = "http://127.0.0.1:${server.address.port}/events",
                        headers = emptyMap(),
                    ),
                )
            val firstLinesRead = CountDownLatch(1)
            val readerResult = AtomicReference<Result<Unit>>()
            val reader = startLineReader(stream, firstLinesRead, readerResult)
            assertTrue(
                "reader must consume the buffered event lines",
                firstLinesRead.await(5, TimeUnit.SECONDS),
            )
            reader.join(200)
            assertTrue(
                "the reader must be blocked waiting for more bytes before close()",
                reader.isAlive,
            )

            val closeStartedAt = System.nanoTime()
            stream.close()
            val closeMillis = (System.nanoTime() - closeStartedAt) / 1_000_000
            reader.join(5_000)

            assertTrue(
                "close() must return without draining the open body (took ${closeMillis}ms)",
                closeMillis < 2_000,
            )
            assertFalse("the blocked reader must unblock after close()", reader.isAlive)
            val failure = readerResult.get().exceptionOrNull()
            assertTrue(
                "the blocked read must end with the transport cancellation error, not EOF or a stray failure: $failure",
                failure is IOException,
            )
        } finally {
            releaseBody.countDown()
            server.stop(0)
        }
    }

    @Test
    fun a_get_succeeds_after_the_server_closes_an_idle_keep_alive_connection() {
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val firstConnectionClosed = CountDownLatch(1)
        val serverFailures = AtomicReference<Throwable?>()
        val serverThread =
            Thread {
                try {
                    val first = server.accept()
                    first.use { connection ->
                        readRequestHeaders(connection)
                        connection.getOutputStream().apply {
                            write(
                                (
                                    "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n" +
                                        "Connection: keep-alive\r\n\r\nok"
                                ).toByteArray(),
                            )
                            flush()
                        }
                    }
                    firstConnectionClosed.countDown()
                    val second = server.accept()
                    second.use { connection ->
                        readRequestHeaders(connection)
                        connection.getOutputStream().apply {
                            write(
                                (
                                    "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n" +
                                        "Connection: close\r\n\r\nok"
                                ).toByteArray(),
                            )
                            flush()
                        }
                    }
                } catch (error: Throwable) {
                    if (!server.isClosed) serverFailures.set(error)
                    firstConnectionClosed.countDown()
                }
            }
        serverThread.isDaemon = true
        serverThread.start()
        try {
            val transport = OkHttpGatewayTransport()
            val url = "http://127.0.0.1:${server.localPort}/sessions"
            assertEquals(200, transport.execute(GatewayHttpRequest("GET", url, emptyMap())).statusCode)
            assertTrue(firstConnectionClosed.await(5, TimeUnit.SECONDS))
            val response = transport.execute(GatewayHttpRequest("GET", url, emptyMap()))
            assertEquals(200, response.statusCode)
            assertEquals("ok", response.body)
        } finally {
            server.close()
            serverThread.join(5_000)
        }
        assertNull(serverFailures.get())
    }

    @Test
    fun a_failed_post_is_not_retried_on_a_new_connection() {
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val connections = AtomicInteger()
        val serverThread =
            Thread {
                try {
                    val first = server.accept()
                    connections.incrementAndGet()
                    first.use { connection -> readRequestHeaders(connection) }
                    server.soTimeout = 400
                    val retried = server.accept()
                    connections.incrementAndGet()
                    retried.close()
                } catch (_: SocketTimeoutException) {
                } catch (_: IOException) {
                }
            }
        serverThread.isDaemon = true
        serverThread.start()
        try {
            val transport = OkHttpGatewayTransport()
            val url = "http://127.0.0.1:${server.localPort}/v1/runs"
            val failure =
                runCatching {
                    transport.execute(GatewayHttpRequest("POST", url, emptyMap(), "{}"))
                }.exceptionOrNull()
            assertTrue(failure is IOException)
        } finally {
            server.close()
            serverThread.join(5_000)
        }
        assertEquals(1, connections.get())
    }

    private fun readRequestHeaders(connection: java.net.Socket) {
        val reader = connection.getInputStream().bufferedReader()
        while (true) {
            val line = reader.readLine() ?: return
            if (line.isEmpty()) return
        }
    }

    private fun startLineReader(
        stream: GatewayEventStream,
        firstLinesRead: CountDownLatch,
        result: AtomicReference<Result<Unit>>,
    ): Thread {
        val reader =
            Thread {
                result.set(
                    runCatching {
                        val lines = stream.lines.iterator()
                        lines.next()
                        lines.next()
                        firstLinesRead.countDown()
                        lines.next()
                        Unit
                    },
                )
            }
        reader.isDaemon = true
        reader.start()
        return reader
    }
}
