package org.mercurio.client.feature.entry.data

class GatewayHttpResponse(
    val statusCode: Int,
    val body: String,
    val headers: Map<String, String> = emptyMap(),
) {
    fun header(name: String): String? =
        headers.entries.firstOrNull { (key, _) -> key.equals(name, ignoreCase = true) }?.value

    override fun toString(): String = "GatewayHttpResponse(statusCode=$statusCode)"
}
