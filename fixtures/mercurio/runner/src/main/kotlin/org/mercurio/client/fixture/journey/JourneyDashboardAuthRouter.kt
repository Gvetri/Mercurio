package org.mercurio.client.fixture.journey

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.mercurio.client.fixture.GatewayHttpSupport

internal object JourneyDashboardAuthRouter {
    internal fun register(
        server: HttpServer,
        state: JourneyDashboardState,
        readBody: (HttpExchange) -> String?,
    ) {
        server.createContext("/auth/native/authorize") { exchange ->
            handleAuthorize(exchange, state, readBody)
        }
        server.createContext("/auth/native/token") { exchange ->
            handleToken(exchange, state, readBody)
        }
        server.createContext("/auth/native/refresh") { exchange ->
            handleRefresh(exchange, state, readBody)
        }
        server.createContext("/auth/logout") { exchange ->
            handleLogout(exchange, state, readBody)
        }
    }

    private fun handleAuthorize(
        exchange: HttpExchange,
        state: JourneyDashboardState,
        readBody: (HttpExchange) -> String?,
    ) {
        readBody(exchange)
        if (exchange.requestMethod != "GET") {
            respond(
                exchange,
                HTTP_METHOD_NOT_ALLOWED,
                JourneyDashboardJson.errorJson("method-not-allowed", "Use GET."),
            )
            return
        }
        val query = GatewayHttpSupport.queryParameters(exchange.requestURI)
        val rejection = authorizeRejection(state.config, query)
        if (rejection != null) {
            respond(
                exchange,
                HTTP_BAD_REQUEST,
                JourneyDashboardJson.errorJson(rejection.error, rejection.detail),
            )
            return
        }
        val provider = query["provider"]?.takeIf(String::isNotBlank) ?: state.config.provider
        val code = state.mintCode(query.getValue("code_challenge"), provider)
        respondRedirect(exchange, redirectLocation(query.getValue("redirect_uri"), code, query.getValue("state")))
    }

    private fun handleToken(
        exchange: HttpExchange,
        state: JourneyDashboardState,
        readBody: (HttpExchange) -> String?,
    ) {
        val body = readBody(exchange)
        if (exchange.requestMethod != "POST") {
            respond(
                exchange,
                HTTP_METHOD_NOT_ALLOWED,
                JourneyDashboardJson.errorJson("method-not-allowed", "Use POST."),
            )
            return
        }
        val code = dashboardJsonField(body, "code")
        val verifier = dashboardJsonField(body, "code_verifier").orEmpty()
        val session = code?.let { value -> state.exchangeCode(value, verifier) }
        if (session == null) {
            respond(
                exchange,
                HTTP_BAD_REQUEST,
                JourneyDashboardJson.errorJson(
                    "invalid_grant",
                    "The authorization code or code verifier is not valid.",
                ),
            )
            return
        }
        respond(exchange, HTTP_OK, JourneyDashboardJson.bearerPayloadJson(session))
    }

    private fun handleRefresh(
        exchange: HttpExchange,
        state: JourneyDashboardState,
        readBody: (HttpExchange) -> String?,
    ) {
        val body = readBody(exchange)
        if (exchange.requestMethod != "POST") {
            respond(
                exchange,
                HTTP_METHOD_NOT_ALLOWED,
                JourneyDashboardJson.errorJson("method-not-allowed", "Use POST."),
            )
            return
        }
        val refreshToken = dashboardJsonField(body, "refresh_token").orEmpty()
        val session = state.refresh(refreshToken)
        if (session == null) {
            respond(exchange, HTTP_UNAUTHORIZED, JourneyDashboardJson.sessionExpiredJson())
            return
        }
        respond(exchange, HTTP_OK, JourneyDashboardJson.bearerPayloadJson(session))
    }

    private fun handleLogout(
        exchange: HttpExchange,
        state: JourneyDashboardState,
        readBody: (HttpExchange) -> String?,
    ) {
        val body = readBody(exchange)
        if (exchange.requestMethod != "POST") {
            respond(
                exchange,
                HTTP_METHOD_NOT_ALLOWED,
                JourneyDashboardJson.errorJson("method-not-allowed", "Use POST."),
            )
            return
        }
        val accessToken = bearerToken(exchange) ?: dashboardJsonField(body, "access_token")
        val refreshToken = dashboardJsonField(body, "refresh_token")
        state.logout(accessToken, refreshToken)
        respond(exchange, HTTP_OK, JourneyDashboardJson.LOGGED_OUT_JSON)
    }

    private fun authorizeRejection(
        config: JourneyDashboardConfig,
        query: Map<String, String>,
    ): AuthorizeRejection? =
        when {
            !config.authRequired ->
                AuthorizeRejection(
                    "native_pkce_unavailable",
                    "Native PKCE login is unavailable when auth_required is false.",
                )

            !config.nativePkce ->
                AuthorizeRejection(
                    "native_pkce_unavailable",
                    "Native PKCE login is not enabled for this scenario.",
                )

            query["code_challenge"].isNullOrBlank() ->
                AuthorizeRejection("invalid_request", "code_challenge is required.")

            query["code_challenge_method"] != "S256" ->
                AuthorizeRejection("invalid_request", "code_challenge_method must be S256.")

            query["state"].isNullOrBlank() ->
                AuthorizeRejection("invalid_request", "state is required.")

            !isLoopbackRedirect(query["redirect_uri"]) ->
                AuthorizeRejection("invalid_request", "redirect_uri must be an HTTP loopback address.")

            else -> null
        }
}

private data class AuthorizeRejection(
    val error: String,
    val detail: String,
)
