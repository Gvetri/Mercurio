package org.mercurio.client.feature.entry.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

internal class InvalidDashboardPayload : RuntimeException()

internal object DashboardAuthJson {
    const val ACCESS_TOKEN = "access_token"
    const val REFRESH_TOKEN = "refresh_token"
    const val TOKEN_TYPE = "token_type"
    const val TOKEN_TYPE_BEARER = "Bearer"
    const val EXPIRES_AT = "expires_at"
    const val PROVIDER = "provider"
    const val USER_ID = "user_id"
    const val DASHBOARD_ORIGIN = "dashboard_origin"
    const val PROFILES = "profiles"
    const val NAME = "name"
    const val IS_DEFAULT = "is_default"
    const val MODEL = "model"
    const val HAS_ENV = "has_env"
    const val SKILL_COUNT = "skill_count"
    const val GATEWAY_RUNNING = "gateway_running"
    const val DESCRIPTION = "description"
    const val DESCRIPTION_AUTO = "description_auto"
    const val DISPLAY_NAME = "display_name"
    const val DISTRIBUTION_NAME = "distribution_name"
    const val DISTRIBUTION_VERSION = "distribution_version"
    const val DISTRIBUTION_SOURCE = "distribution_source"
    const val HAS_ALIAS = "has_alias"

    fun parseObject(body: String): JsonObject {
        val element = Json.parseToJsonElement(body)
        return element as? JsonObject ?: throw InvalidDashboardPayload()
    }

    fun requiredString(
        root: JsonObject,
        key: String,
    ): String = optionalString(root, key) ?: throw InvalidDashboardPayload()

    fun optionalString(
        root: JsonObject,
        key: String,
    ): String? =
        presentValue(root, key)?.let { value ->
            val primitive = value as? JsonPrimitive ?: throw InvalidDashboardPayload()
            if (!primitive.isString) throw InvalidDashboardPayload()
            primitive.content
        }

    fun requiredLong(
        root: JsonObject,
        key: String,
    ): Long =
        presentValue(root, key)?.let { value -> scalarPrimitive(value).longOrNull }
            ?: throw InvalidDashboardPayload()

    fun optionalBoolean(
        root: JsonObject,
        key: String,
    ): Boolean? =
        presentValue(root, key)?.let { value ->
            scalarPrimitive(value).booleanOrNull ?: throw InvalidDashboardPayload()
        }

    fun optionalInt(
        root: JsonObject,
        key: String,
    ): Int? =
        presentValue(root, key)?.let { value ->
            scalarPrimitive(value).intOrNull ?: throw InvalidDashboardPayload()
        }

    private fun presentValue(
        root: JsonObject,
        key: String,
    ): JsonElement? = root[key]?.takeUnless { value -> value is JsonNull }

    private fun scalarPrimitive(value: JsonElement): JsonPrimitive {
        val primitive = value as? JsonPrimitive ?: throw InvalidDashboardPayload()
        return if (primitive.isString) throw InvalidDashboardPayload() else primitive
    }
}
