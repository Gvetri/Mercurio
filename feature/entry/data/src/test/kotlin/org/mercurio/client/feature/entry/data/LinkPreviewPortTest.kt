package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.LinkPreviewFetch
import org.mercurio.client.feature.entry.domain.LinkPreviewRefusal
import java.nio.charset.StandardCharsets

@OptIn(ExperimentalCoroutinesApi::class)
class LinkPreviewPortTest {
    @Test
    fun an_https_page_is_read_and_its_metadata_returned() =
        runTest {
            val transport = FakePreviewTransport { htmlResponse() }

            val result = port(transport).fetch("https://example.com/notes")

            assertEquals("Release notes", fetchedMetadata(result).title)
            assertEquals(listOf("https://example.com/notes"), transport.requestedUrls)
        }

    @Test
    fun non_https_and_relative_destinations_are_refused_without_a_request() =
        runTest {
            val transport = FakePreviewTransport { htmlResponse() }

            assertEquals(
                LinkPreviewFetch.Refused(LinkPreviewRefusal.UNSAFE_DESTINATION),
                port(transport).fetch("http://example.com/notes"),
            )
            assertEquals(
                LinkPreviewFetch.Refused(LinkPreviewRefusal.UNSAFE_DESTINATION),
                port(transport).fetch("/notes"),
            )
            assertTrue(transport.requestedUrls.isEmpty())
        }

    @Test
    fun a_private_literal_address_is_refused_without_a_request() =
        runTest {
            val transport = FakePreviewTransport { htmlResponse() }
            val resolver = MapPreviewHostResolver(mapOf("192.168.1.10" to listOf("192.168.1.10")))

            val result = port(transport, resolver).fetch("https://192.168.1.10/notes")

            assertEquals(LinkPreviewFetch.Refused(LinkPreviewRefusal.UNSAFE_ADDRESS), result)
            assertTrue(transport.requestedUrls.isEmpty())
        }

    @Test
    fun a_host_that_resolves_to_loopback_is_refused() =
        runTest {
            val transport = FakePreviewTransport { htmlResponse() }
            val resolver = MapPreviewHostResolver(mapOf("localhost" to listOf("127.0.0.1")))

            val result = port(transport, resolver).fetch("https://localhost/notes")

            assertEquals(LinkPreviewFetch.Refused(LinkPreviewRefusal.UNSAFE_ADDRESS), result)
        }

    @Test
    fun an_unresolvable_host_is_a_network_refusal() =
        runTest {
            val transport = FakePreviewTransport { htmlResponse() }
            val resolver = MessageImageHostResolver { throw java.net.UnknownHostException("missing") }

            val result = port(transport, resolver).fetch("https://missing.example/notes")

            assertEquals(LinkPreviewFetch.Refused(LinkPreviewRefusal.NETWORK), result)
        }

    @Test
    fun an_https_redirect_is_followed() =
        runTest {
            val transport =
                FakePreviewTransport { url ->
                    if (url == "https://example.com/notes") {
                        MessageImageHttpResponse(302, null, "https://example.com/notes/1", ByteArray(0))
                    } else {
                        htmlResponse()
                    }
                }

            val result = port(transport).fetch("https://example.com/notes")

            assertEquals("Release notes", fetchedMetadata(result).title)
            assertEquals(2, transport.requestedUrls.size)
        }

    @Test
    fun a_redirect_to_http_is_refused() =
        runTest {
            val transport =
                FakePreviewTransport {
                    MessageImageHttpResponse(301, null, "http://example.com/notes", ByteArray(0))
                }

            val result = port(transport).fetch("https://example.com/notes")

            assertEquals(LinkPreviewFetch.Refused(LinkPreviewRefusal.UNSAFE_DESTINATION), result)
        }

    @Test
    fun a_redirect_without_a_location_is_a_network_refusal() =
        runTest {
            val transport = FakePreviewTransport { MessageImageHttpResponse(302, null, null, ByteArray(0)) }

            val result = port(transport).fetch("https://example.com/notes")

            assertEquals(LinkPreviewFetch.Refused(LinkPreviewRefusal.NETWORK), result)
        }

    @Test
    fun a_non_html_response_is_refused() {
        runTest {
            val transport =
                FakePreviewTransport {
                    MessageImageHttpResponse(200, "image/png", null, byteArrayOf(1, 2, 3))
                }

            val result = port(transport).fetch("https://example.com/notes")

            assertEquals(LinkPreviewFetch.Refused(LinkPreviewRefusal.UNSUPPORTED_CONTENT_TYPE), result)
        }
    }

    @Test
    fun an_empty_response_is_refused() =
        runTest {
            val transport = FakePreviewTransport { MessageImageHttpResponse(200, "text/html", null, ByteArray(0)) }

            val result = port(transport).fetch("https://example.com/notes")

            assertEquals(LinkPreviewFetch.Refused(LinkPreviewRefusal.EMPTY_RESPONSE), result)
        }

    @Test
    fun an_oversized_response_is_refused() =
        runTest {
            val transport =
                FakePreviewTransport { throw transportFailure(MessageImageTransportException.Kind.TOO_LARGE) }

            val result = port(transport).fetch("https://example.com/notes")

            assertEquals(LinkPreviewFetch.Refused(LinkPreviewRefusal.TOO_LARGE), result)
        }

    @Test
    fun a_timed_out_transport_is_a_timeout_refusal() =
        runTest {
            val transport = FakePreviewTransport { throw transportFailure(MessageImageTransportException.Kind.TIMEOUT) }

            val result = port(transport).fetch("https://example.com/notes")

            assertEquals(LinkPreviewFetch.Refused(LinkPreviewRefusal.TIMEOUT), result)
        }

    @Test
    fun a_non_success_status_is_a_network_refusal() =
        runTest {
            val transport = FakePreviewTransport { MessageImageHttpResponse(404, "text/html", null, ByteArray(0)) }

            val result = port(transport).fetch("https://example.com/notes")

            assertEquals(LinkPreviewFetch.Refused(LinkPreviewRefusal.NETWORK), result)
        }

    @Test
    fun a_user_info_destination_is_refused() =
        runTest {
            val transport = FakePreviewTransport { htmlResponse() }

            val result = port(transport).fetch("https://user:secret@example.com/notes")

            assertEquals(LinkPreviewFetch.Refused(LinkPreviewRefusal.UNSAFE_DESTINATION), result)
        }

    @Test
    fun the_declared_charset_is_honoured() =
        runTest {
            val page = "<title>Caf\u00e9 notes</title>".toByteArray(StandardCharsets.ISO_8859_1)
            val transport =
                FakePreviewTransport { MessageImageHttpResponse(200, "text/html; charset=ISO-8859-1", null, page) }

            val result = port(transport).fetch("https://example.com/notes")

            assertEquals("Caf\u00e9 notes", fetchedMetadata(result).title)
        }

    @Test
    fun a_page_without_a_title_is_fetched_with_no_title() =
        runTest {
            val page = "<html><body>Nothing to preview</body></html>".toByteArray()
            val transport = FakePreviewTransport { MessageImageHttpResponse(200, "text/html", null, page) }

            val result = port(transport).fetch("https://example.com/notes")

            assertNull(fetchedMetadata(result).title)
        }

    private fun fetchedMetadata(result: LinkPreviewFetch) = (result as LinkPreviewFetch.Fetched).metadata

    private fun TestScope.port(
        transport: MessageImageHttpTransport,
        resolver: MessageImageHostResolver = MapPreviewHostResolver(),
    ): HttpLinkPreviewPort = HttpLinkPreviewPort(transport, resolver, StandardTestDispatcher(testScheduler))

    private fun htmlResponse(): MessageImageHttpResponse =
        MessageImageHttpResponse(
            200,
            "text/html",
            null,
            """<html><head><meta property="og:title" content="Release notes"></head></html>""".toByteArray(),
        )

    private fun transportFailure(kind: MessageImageTransportException.Kind): MessageImageTransportException =
        MessageImageTransportException(kind, "The transport refused the request.")
}

private class FakePreviewTransport(
    private val answer: suspend (String) -> MessageImageHttpResponse,
) : MessageImageHttpTransport {
    val requestedUrls = mutableListOf<String>()

    override suspend fun execute(request: MessageImageHttpRequest): MessageImageHttpResponse {
        requestedUrls += request.url
        return answer(request.url)
    }
}

private class MapPreviewHostResolver(
    private val byHost: Map<String, List<String>> = emptyMap(),
    private val fallback: List<String> = listOf("93.184.216.34"),
) : MessageImageHostResolver {
    override suspend fun resolve(host: String): List<String> = byHost[host] ?: fallback
}
