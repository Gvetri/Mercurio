package org.mercurio.client.feature.entry.presentation

/**
 * The truthful state of one link preview. [Unavailable] draws nothing, so a refused or failed fetch
 * leaves the plain link as the only thing to tap, and no state invents a heading the page does not
 * declare.
 */
internal sealed interface LinkPreviewState {
    data object Loading : LinkPreviewState

    /** The page loaded but declares no title, so the card names its domain alone. */
    data object Absent : LinkPreviewState

    data class Loaded(
        val title: String,
        val description: String?,
        val thumbnail: String?,
    ) : LinkPreviewState

    /** The page could not be read, so no card exists for it. */
    data object Unavailable : LinkPreviewState
}

/** The site domain a preview card names for one destination. */
internal fun linkPreviewDomain(destination: String): String {
    val authority = destination.substringAfter(AUTHORITY_MARKER, destination).takeWhile { it !in AUTHORITY_ENDINGS }
    val host = authority.substringAfterLast(USER_INFO_MARKER)
    return host.hostWithoutPort().lowercase()
}

private fun String.hostWithoutPort(): String =
    if (startsWith(IPV6_OPEN)) substringBefore(IPV6_CLOSE) + IPV6_CLOSE else substringBefore(PORT_MARKER)

private const val AUTHORITY_MARKER = "://"

private val AUTHORITY_ENDINGS = charArrayOf('/', '?', '#')

private const val USER_INFO_MARKER = '@'

private const val PORT_MARKER = ':'

private const val IPV6_OPEN = '['

private const val IPV6_CLOSE = ']'
