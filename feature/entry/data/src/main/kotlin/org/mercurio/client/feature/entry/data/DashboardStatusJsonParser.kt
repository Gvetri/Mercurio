package org.mercurio.client.feature.entry.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import org.mercurio.client.feature.entry.domain.DashboardAuthFlow
import org.mercurio.client.feature.entry.domain.DashboardGatewayMode
import org.mercurio.client.feature.entry.domain.DashboardStatus

internal object DashboardStatusJsonParser {
    fun parse(body: String): DashboardStatus? = runCatching { statusFrom(parseObject(body)) }.getOrNull()

    private fun parseObject(body: String): JsonObject {
        val element = Json.parseToJsonElement(body)
        return element as? JsonObject ?: throw InvalidDashboardStatus()
    }

    private fun statusFrom(root: JsonObject): DashboardStatus =
        DashboardStatus(
            installId = optionalString(root, "install_id")?.takeIf(String::isNotBlank),
            version = requiredString(root, "version"),
            releaseDate = optionalString(root, "release_date")?.takeIf(String::isNotBlank),
            gatewayRunning = requiredBoolean(root, "gateway_running"),
            gatewayState = requiredString(root, "gateway_state"),
            gatewayMode = DashboardGatewayMode.fromWire(requiredString(root, "gateway_mode")),
            profiles = jsonArray(root, "profiles").map(::stringValue),
            authRequired = requiredBoolean(root, "auth_required"),
            authFlows =
                jsonArray(root, "auth_flows")
                    .mapNotNull { element -> DashboardAuthFlow.fromWireOrNull(stringValue(element)) }
                    .toSet(),
        )

    private fun requiredString(
        root: JsonObject,
        key: String,
    ): String = optionalString(root, key) ?: throw InvalidDashboardStatus()

    private fun optionalString(
        root: JsonObject,
        key: String,
    ): String? = root[key]?.takeUnless { value -> value is JsonNull }?.let(::stringValue)

    private fun requiredBoolean(
        root: JsonObject,
        key: String,
    ): Boolean = optionalBoolean(root, key) ?: throw InvalidDashboardStatus()

    private fun optionalBoolean(
        root: JsonObject,
        key: String,
    ): Boolean? =
        root[key]?.takeUnless { value -> value is JsonNull }?.let { value ->
            val primitive = value as? JsonPrimitive
            if (primitive == null || primitive.isString) {
                throw InvalidDashboardStatus()
            }
            primitive.booleanOrNull ?: throw InvalidDashboardStatus()
        }

    private fun jsonArray(
        root: JsonObject,
        key: String,
    ): JsonArray {
        val value = root[key] ?: throw InvalidDashboardStatus()
        return value as? JsonArray ?: throw InvalidDashboardStatus()
    }

    private fun stringValue(element: JsonElement): String {
        val primitive = element as? JsonPrimitive ?: throw InvalidDashboardStatus()
        return if (primitive.isString) primitive.content else throw InvalidDashboardStatus()
    }
}

private class InvalidDashboardStatus : RuntimeException()
