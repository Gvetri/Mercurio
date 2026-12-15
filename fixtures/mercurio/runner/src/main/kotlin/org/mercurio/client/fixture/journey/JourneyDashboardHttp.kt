package org.mercurio.client.fixture.journey

import com.sun.net.httpserver.HttpExchange
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI
import java.net.URLEncoder

private const val HTTP_FOUND = 302
private const val MIN_PORT = 1
private const val MAX_PORT = 65535

internal fun bearerToken(exchange: HttpExchange): String? =
    exchange.requestHeaders.getFirst("Authorization")
        ?.takeIf { header -> header.startsWith("Bearer ") }
        ?.removePrefix("Bearer ")
        ?.takeIf(String::isNotBlank)

internal fun defaultDashboardBodyReader(exchange: HttpExchange): String? =
    exchange.requestBody.bufferedReader().use { reader -> reader.readText() }.takeIf(String::isNotEmpty)

internal fun respondRedirect(
    exchange: HttpExchange,
    location: String,
) {
    exchange.responseHeaders.add("Location", location)
    exchange.sendResponseHeaders(HTTP_FOUND, -1)
    exchange.close()
}

internal fun redirectLocation(
    redirectUri: String,
    code: String,
    state: String,
): String {
    val separator = if (redirectUri.contains('?')) "&" else "?"
    val encodedCode = URLEncoder.encode(code, Charsets.UTF_8)
    val encodedState = URLEncoder.encode(state, Charsets.UTF_8)
    return "$redirectUri$separator" + "code=$encodedCode&state=$encodedState"
}

internal fun isLoopbackRedirect(value: String?): Boolean =
    value?.let { text -> runCatching { URI(text) }.getOrNull() }
        ?.let { uri ->
            uri.scheme?.equals("http", ignoreCase = true) == true &&
                uri.port in MIN_PORT..MAX_PORT &&
                isLoopbackHost(uri.host)
        }
        ?: false

private fun isLoopbackHost(host: String?): Boolean =
    host == "127.0.0.1" ||
        host.equals("localhost", ignoreCase = true) ||
        host == "[::1]" ||
        host == "::1"

internal fun dashboardJsonField(
    body: String?,
    key: String,
): String? =
    body?.let { text -> runCatching { Json.parseToJsonElement(text) }.getOrNull() }
        ?.let { element -> element as? JsonObject }
        ?.get(key)
        ?.let { value -> value as? JsonPrimitive }
        ?.takeIf { primitive -> primitive !is JsonNull }
        ?.content
