package org.mercurio.client.fixture.journey

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer

private const val STATUS_CONTEXT = "/api/status"
private const val PROFILES_CONTEXT = "/api/profiles"
private const val EXPIRE_CONTEXT = "/__fixture/dashboard/expire-sessions"

internal object JourneyDashboardRouter {
    internal fun register(
        server: HttpServer,
        state: JourneyDashboardState,
        readBody: (HttpExchange) -> String?,
    ) {
        server.createContext(STATUS_CONTEXT) { exchange ->
            handleStatus(exchange, state, readBody)
        }
        server.createContext(PROFILES_CONTEXT) { exchange ->
            handleProfiles(exchange, state, readBody)
        }
        server.createContext(EXPIRE_CONTEXT) { exchange ->
            handleExpireSessions(exchange, state, readBody)
        }
        JourneyDashboardAuthRouter.register(server, state, readBody)
    }

    private fun handleStatus(
        exchange: HttpExchange,
        state: JourneyDashboardState,
        readBody: (HttpExchange) -> String?,
    ) {
        readBody(exchange)
        if (exchange.requestURI.path != STATUS_CONTEXT) {
            respond(exchange, HTTP_NOT_FOUND, JourneyDashboardJson.errorJson("not-found", "Unknown dashboard route."))
        } else {
            respond(exchange, HTTP_OK, JourneyDashboardJson.statusJson(state.config))
        }
    }

    private fun handleProfiles(
        exchange: HttpExchange,
        state: JourneyDashboardState,
        readBody: (HttpExchange) -> String?,
    ) {
        readBody(exchange)
        when {
            exchange.requestURI.path != PROFILES_CONTEXT ->
                respond(
                    exchange,
                    HTTP_NOT_FOUND,
                    JourneyDashboardJson.errorJson("not-found", "Unknown dashboard route."),
                )

            state.sessionFor(bearerToken(exchange)) == null ->
                respond(
                    exchange,
                    HTTP_UNAUTHORIZED,
                    JourneyDashboardJson.errorJson("unauthorized", "A dashboard session is required."),
                )

            else -> {
                respond(exchange, HTTP_OK, JourneyDashboardJson.profilesJson(state.config))
                state.noteProfileRead()
            }
        }
    }

    private fun handleExpireSessions(
        exchange: HttpExchange,
        state: JourneyDashboardState,
        readBody: (HttpExchange) -> String?,
    ) {
        readBody(exchange)
        when {
            exchange.requestURI.path != EXPIRE_CONTEXT ->
                respond(exchange, HTTP_NOT_FOUND, JourneyDashboardJson.errorJson("not-found", "Unknown fixture route."))

            exchange.requestMethod != "POST" ->
                respond(
                    exchange,
                    HTTP_METHOD_NOT_ALLOWED,
                    JourneyDashboardJson.errorJson("method-not-allowed", "Use POST."),
                )

            else -> {
                state.expireAllSessions()
                respond(exchange, HTTP_OK, JourneyDashboardJson.EXPIRED_JSON)
            }
        }
    }
}
