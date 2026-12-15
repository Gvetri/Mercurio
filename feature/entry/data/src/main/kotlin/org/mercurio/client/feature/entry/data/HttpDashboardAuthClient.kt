package org.mercurio.client.feature.entry.data

import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.mercurio.client.feature.entry.domain.DashboardAuthClientPort
import org.mercurio.client.feature.entry.domain.DashboardProfilesResult
import org.mercurio.client.feature.entry.domain.DashboardSession
import org.mercurio.client.feature.entry.domain.DashboardTokenExchangeResult

/**
 * The dashboard origin client: the native PKCE token routes and the authenticated profile list.
 *
 * No call carries a Gateway API key. The token exchange and the refresh post their body without an
 * `Authorization` header; the profile list and the logout carry the dashboard session bearer token.
 * A `401` on the profile list reads as [DashboardProfilesResult.SessionExpired], and every other
 * failure or malformed payload reads as [DashboardProfilesResult.Unavailable].
 */
class HttpDashboardAuthClient(
    private val transport: GatewayTransport,
) : DashboardAuthClientPort {
    override fun exchangeCode(
        dashboardOrigin: String,
        code: String,
        codeVerifier: String,
    ): DashboardTokenExchangeResult =
        exchange(
            dashboardOrigin = dashboardOrigin,
            path = TOKEN_PATH,
            body =
                jsonBody { builder ->
                    builder.put(CODE_FIELD, code)
                    builder.put(CODE_VERIFIER_FIELD, codeVerifier)
                },
        )

    override fun refresh(
        dashboardOrigin: String,
        refreshToken: String,
    ): DashboardTokenExchangeResult =
        exchange(
            dashboardOrigin = dashboardOrigin,
            path = REFRESH_PATH,
            body = jsonBody { builder -> builder.put(REFRESH_TOKEN_FIELD, refreshToken) },
        )

    override fun logout(
        dashboardOrigin: String,
        session: DashboardSession,
    ) {
        val origin = normalizedOrigin(dashboardOrigin) ?: return
        val request =
            GatewayHttpRequest(
                method = HTTP_POST,
                url = "$origin$LOGOUT_PATH",
                body =
                    jsonBody { builder ->
                        builder.put(ACCESS_TOKEN_FIELD, session.accessToken)
                        builder.put(REFRESH_TOKEN_FIELD, session.refreshToken)
                    },
                headers = bearerHeaders(session.accessToken),
            )
        runCatching { transport.execute(request) }
    }

    override fun fetchProfiles(
        dashboardOrigin: String,
        accessToken: String,
    ): DashboardProfilesResult {
        val request = profilesRequest(dashboardOrigin, accessToken)
        val response = request?.let(::execute)
        return if (response == null) DashboardProfilesResult.Unavailable else profilesResult(response)
    }

    private fun exchange(
        dashboardOrigin: String,
        path: String,
        body: String,
    ): DashboardTokenExchangeResult {
        val origin = normalizedOrigin(dashboardOrigin)
        if (origin == null) return DashboardTokenExchangeResult.Failed
        val response =
            execute(
                GatewayHttpRequest(
                    method = HTTP_POST,
                    url = "$origin$path",
                    body = body,
                    headers = emptyMap(),
                ),
            )
        val session =
            response
                ?.takeIf { value -> value.statusCode == HTTP_OK }
                ?.let { value -> DashboardSessionJsonParser.parse(value.body, origin) }
        return if (session == null) {
            DashboardTokenExchangeResult.Failed
        } else {
            DashboardTokenExchangeResult.Authenticated(session)
        }
    }

    private fun profilesRequest(
        dashboardOrigin: String,
        accessToken: String,
    ): GatewayHttpRequest? {
        val origin = normalizedOrigin(dashboardOrigin)
        return if (origin == null || accessToken.isBlank()) {
            null
        } else {
            GatewayHttpRequest(
                method = HTTP_GET,
                url = "$origin$PROFILES_PATH",
                headers = bearerHeaders(accessToken),
            )
        }
    }

    private fun profilesResult(response: GatewayHttpResponse): DashboardProfilesResult =
        when (response.statusCode) {
            HTTP_UNAUTHORIZED -> DashboardProfilesResult.SessionExpired
            HTTP_OK ->
                DashboardProfilesJsonParser.parse(response.body)
                    ?.let(DashboardProfilesResult::Loaded)
                    ?: DashboardProfilesResult.Unavailable
            else -> DashboardProfilesResult.Unavailable
        }

    private fun execute(request: GatewayHttpRequest): GatewayHttpResponse? =
        runCatching { transport.execute(request) }.getOrNull()

    private fun normalizedOrigin(dashboardOrigin: String): String? =
        dashboardOrigin.trim().trimEnd('/').takeIf(String::isNotEmpty)

    private companion object {
        const val HTTP_GET = "GET"
        const val HTTP_POST = "POST"
        const val HTTP_OK = 200
        const val HTTP_UNAUTHORIZED = 401
        const val TOKEN_PATH = "/auth/native/token"
        const val REFRESH_PATH = "/auth/native/refresh"
        const val LOGOUT_PATH = "/auth/logout"
        const val PROFILES_PATH = "/api/profiles"
        const val CODE_FIELD = "code"
        const val CODE_VERIFIER_FIELD = "code_verifier"
        const val ACCESS_TOKEN_FIELD = "access_token"
        const val REFRESH_TOKEN_FIELD = "refresh_token"
    }
}

private fun bearerHeaders(accessToken: String): Map<String, String> =
    mapOf(HEADER_AUTHORIZATION to "$BEARER_PREFIX$accessToken")

private fun jsonBody(configure: (JsonObjectBuilder) -> Unit): String = buildJsonObject { configure(this) }.toString()

private const val HEADER_AUTHORIZATION = "Authorization"

private const val BEARER_PREFIX = "Bearer "
