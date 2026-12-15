package org.mercurio.client.feature.entry.domain

private const val FIRST_PORT = 1

private const val LAST_PORT = 65535

private val LOOPBACK_CALLBACK_URI = Regex("""http://127\.0\.0\.1:(\d{1,5})/callback""")

/**
 * The loopback redirect the dashboard login uses. No custom URL scheme is ever a valid redirect:
 * only the ephemeral `127.0.0.1` callback with a port in the TCP range.
 */
fun isLoopbackCallbackRedirectUri(value: String): Boolean {
    val port = LOOPBACK_CALLBACK_URI.matchEntire(value)?.groupValues?.get(1)?.toIntOrNull() ?: return false
    return port in FIRST_PORT..LAST_PORT
}
