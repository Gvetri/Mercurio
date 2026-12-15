package org.mercurio.client.feature.entry.domain

private const val HTTPS_PREFIX = "https://"

private val LOOPBACK_HTTP_ORIGIN = Regex("""http://127\.0\.0\.1:\d{1,5}""")

/**
 * A dashboard origin is a hosted https address without a trailing slash, or the loopback address
 * the deterministic dashboard fixture answers on.
 */
fun String.isValidDashboardOrigin(): Boolean =
    !endsWith("/") && !any(Char::isWhitespace) && (isHostedHttpsOrigin() || LOOPBACK_HTTP_ORIGIN.matches(this))

private fun String.isHostedHttpsOrigin(): Boolean {
    if (!startsWith(HTTPS_PREFIX)) return false
    val host = substringAfter(HTTPS_PREFIX).substringBefore('/')
    return host.isNotBlank() && host.none { character -> character in "?#" }
}
