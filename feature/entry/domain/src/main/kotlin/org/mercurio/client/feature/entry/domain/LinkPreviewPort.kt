package org.mercurio.client.feature.entry.domain

/**
 * Fetches the preview metadata of one page addressed by untrusted Message content.
 *
 * The port is the only path from rendering to a page's markup. An implementation enforces the
 * HTTPS, address, redirect, content-type, size, timeout, and cancellation rules, so no renderer
 * reaches an HTTP stack and every refusal is a typed outcome instead of an exception.
 */
interface LinkPreviewPort {
    suspend fun fetch(destination: String): LinkPreviewFetch
}

/**
 * The preview fields one page declares. A page that declares no title reports that absence as a
 * null title, so the card names its domain alone instead of inventing a heading.
 */
data class LinkPreviewMetadata(
    val title: String?,
    val description: String?,
    val thumbnail: String?,
)

/** One preview outcome: the metadata the page declares, or the refusal reason. */
sealed interface LinkPreviewFetch {
    data class Fetched(
        val metadata: LinkPreviewMetadata,
    ) : LinkPreviewFetch

    data class Refused(
        val reason: LinkPreviewRefusal,
    ) : LinkPreviewFetch
}

/** Why a link preview was not fetched. */
enum class LinkPreviewRefusal {
    /** The destination is not an absolute HTTPS URL, or a redirect left HTTPS. */
    UNSAFE_DESTINATION,

    /** The host, or one address it resolves to, is private, loopback, link-local, or reserved. */
    UNSAFE_ADDRESS,

    /** The response body was empty. */
    EMPTY_RESPONSE,

    /** The response media type was not an HTML type. */
    UNSUPPORTED_CONTENT_TYPE,

    /** The response body exceeded the bounded size. */
    TOO_LARGE,

    /** The transport failed, or the server returned a non-success status. */
    NETWORK,

    /** The transport timed out. */
    TIMEOUT,
}
