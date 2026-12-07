package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.mercurio.client.feature.entry.domain.LinkPreviewFetch
import org.mercurio.client.feature.entry.domain.LinkPreviewPort
import org.mercurio.client.feature.entry.domain.LinkPreviewRefusal
import org.mercurio.client.feature.entry.domain.MAX_EXTERNAL_DESTINATION_LENGTH
import java.io.IOException
import java.nio.charset.Charset

/**
 * Fetches page previews behind the closed guardrail set: an absolute HTTPS destination, an HTTPS
 * redirect chain of bounded length, a public unicast address on every hop, an HTML media type, a
 * bounded body, and a typed refusal for every failure. The bytes are read once by the bounded
 * metadata scanner and nothing is written to disk.
 *
 * The byte transport is the one the Message image port drives, so both fetches share one
 * guardrail implementation rather than keeping two.
 */
class HttpLinkPreviewPort(
    private val transport: MessageImageHttpTransport,
    private val hostResolver: MessageImageHostResolver = SystemMessageImageHostResolver(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : LinkPreviewPort {
    private val scanner = LinkPreviewMetadataScanner()

    override suspend fun fetch(destination: String): LinkPreviewFetch =
        withContext(dispatcher) {
            val url = parseHttpsDestination(destination)
            if (url == null) {
                LinkPreviewFetch.Refused(LinkPreviewRefusal.UNSAFE_DESTINATION)
            } else {
                fetchFollowingRedirects(url)
            }
        }

    private suspend fun fetchFollowingRedirects(start: HttpUrl): LinkPreviewFetch {
        var current = start
        var redirects = 0
        while (true) {
            when (val hop = fetchHop(current)) {
                is PreviewHop.Final -> return hop.fetch
                is PreviewHop.Redirect ->
                    if (redirects >= MAX_PREVIEW_REDIRECTS) {
                        return LinkPreviewFetch.Refused(LinkPreviewRefusal.NETWORK)
                    } else {
                        current = hop.target
                        redirects++
                    }
            }
        }
    }

    private suspend fun fetchHop(url: HttpUrl): PreviewHop =
        when (val refusal = addressRefusal(url.host)) {
            null ->
                try {
                    transport.execute(MessageImageHttpRequest(url.toString())).toHop(url)
                } catch (error: MessageImageTransportException) {
                    PreviewHop.Final(LinkPreviewFetch.Refused(error.kind.toPreviewRefusal()))
                }
            else -> PreviewHop.Final(LinkPreviewFetch.Refused(refusal))
        }

    @Suppress("SwallowedException")
    private suspend fun addressRefusal(host: String): LinkPreviewRefusal? {
        val addresses =
            try {
                hostResolver.resolve(host)
            } catch (error: IOException) {
                return LinkPreviewRefusal.NETWORK
            }
        return if (addresses.isEmpty() || addresses.any { !isPublicMessageImageAddress(it) }) {
            LinkPreviewRefusal.UNSAFE_ADDRESS
        } else {
            null
        }
    }

    private fun MessageImageHttpResponse.toHop(current: HttpUrl): PreviewHop =
        when {
            statusCode in PREVIEW_REDIRECT_STATUSES ->
                location?.let(current::resolve)
                    ?.let(::resolveHttpsRedirect)
                    ?.let(PreviewHop::Redirect)
                    ?: PreviewHop.Final(LinkPreviewFetch.Refused(redirectRefusal(location)))
            statusCode != HTTP_OK -> PreviewHop.Final(LinkPreviewFetch.Refused(LinkPreviewRefusal.NETWORK))
            body.isEmpty() -> PreviewHop.Final(LinkPreviewFetch.Refused(LinkPreviewRefusal.EMPTY_RESPONSE))
            !contentType.isHtmlMediaType() ->
                PreviewHop.Final(LinkPreviewFetch.Refused(LinkPreviewRefusal.UNSUPPORTED_CONTENT_TYPE))
            else ->
                PreviewHop.Final(
                    LinkPreviewFetch.Fetched(scanner.scan(String(body, contentType.charsetOrDefault()))),
                )
        }
}

/** The transport the application uses outside tests, bounded to the preview body cap. */
fun defaultLinkPreviewHttpTransport(): MessageImageHttpTransport =
    OkHttpMessageImageHttpTransport(maxBodyBytes = PREVIEW_MAX_BODY_BYTES)

private sealed interface PreviewHop {
    data class Final(
        val fetch: LinkPreviewFetch,
    ) : PreviewHop

    data class Redirect(
        val target: HttpUrl,
    ) : PreviewHop
}

private fun parseHttpsDestination(destination: String): HttpUrl? {
    val trimmed = destination.trim()
    val hasUnsafeCharacters = trimmed.any { it.isWhitespace() || it.isISOControl() || it == '\\' }
    val url =
        trimmed
            .takeIf { !hasUnsafeCharacters && it.length <= MAX_EXTERNAL_DESTINATION_LENGTH }
            ?.toHttpUrlOrNull()
    return url?.let(::resolveHttpsRedirect)
}

private fun resolveHttpsRedirect(target: HttpUrl): HttpUrl? =
    target.takeIf { it.scheme == HTTPS_SCHEME && it.username.isEmpty() && it.password.isEmpty() }

private fun redirectRefusal(location: String?): LinkPreviewRefusal =
    if (location == null) LinkPreviewRefusal.NETWORK else LinkPreviewRefusal.UNSAFE_DESTINATION

private fun String?.isHtmlMediaType(): Boolean {
    val mediaType = this?.substringBefore(';')?.trim()?.lowercase() ?: return false
    return mediaType in HTML_MEDIA_TYPES
}

private fun String?.charsetOrDefault(): Charset {
    val name = this?.substringAfter(CHARSET_PARAMETER, "")?.substringBefore(';')?.trim()?.trim('"')
    if (name.isNullOrEmpty()) return Charsets.UTF_8
    return runCatching { Charset.forName(name) }.getOrNull() ?: Charsets.UTF_8
}

private fun MessageImageTransportException.Kind.toPreviewRefusal(): LinkPreviewRefusal =
    when (this) {
        MessageImageTransportException.Kind.NETWORK -> LinkPreviewRefusal.NETWORK
        MessageImageTransportException.Kind.TIMEOUT -> LinkPreviewRefusal.TIMEOUT
        MessageImageTransportException.Kind.TOO_LARGE -> LinkPreviewRefusal.TOO_LARGE
        MessageImageTransportException.Kind.UNSAFE_ADDRESS -> LinkPreviewRefusal.UNSAFE_ADDRESS
    }

private const val HTTPS_SCHEME = "https"

private const val MAX_PREVIEW_REDIRECTS = 3

private const val HTTP_OK = 200

private const val PREVIEW_MAX_BODY_BYTES = 1024 * 1024

private const val CHARSET_PARAMETER = "charset="

@Suppress("MagicNumber")
private val PREVIEW_REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)

private val HTML_MEDIA_TYPES = setOf("text/html", "application/xhtml+xml")
