package org.mercurio.client.fixture.journey

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer

private const val PROFILE_CONTEXT = "/p/"
private const val PROFILE_PREFIX = "/p/"
private const val ROUTED_PATH_ATTRIBUTE = "mercurio.journey.routedPath"

private data class ProfileRoute(
    val profile: String,
    val path: String,
)

/**
 * Routes `/p/<profile>/...` requests to the served profile named in the scenario. An unknown,
 * unserved, or malformed profile route answers 404 before any bearer check. A served route strips
 * the profile prefix for the shared handlers while telemetry keeps the full request path.
 */
internal object JourneyProfileRouter {
    internal fun register(
        server: HttpServer,
        scenario: JourneyScenario,
        defaultBehavior: JourneyGatewayBehavior,
    ) {
        val behaviors =
            scenario.profiles
                .filter(JourneyProfile::served)
                .associate { profile ->
                    profile.name to JourneyGatewayBehavior(scenario.forProfile(profile), defaultBehavior)
                }
        server.createContext(PROFILE_CONTEXT) { exchange ->
            route(exchange, behaviors, defaultBehavior)
        }
    }

    internal fun routedPath(exchange: HttpExchange): String =
        exchange.getAttribute(ROUTED_PATH_ATTRIBUTE) as? String ?: exchange.requestURI.path

    private fun route(
        exchange: HttpExchange,
        behaviors: Map<String, JourneyGatewayBehavior>,
        defaultBehavior: JourneyGatewayBehavior,
    ) {
        val route = parseProfileRoute(exchange.requestURI.path)
        val behavior = route?.let { behaviors[it.profile] }
        if (route == null || behavior == null) {
            record(exchange, defaultBehavior)
            respond(exchange, HTTP_NOT_FOUND, """{"error":"profile-not-found"}""")
        } else {
            exchange.setAttribute(ROUTED_PATH_ATTRIBUTE, route.path)
            dispatch(exchange, behavior, route.path)
        }
    }

    private fun parseProfileRoute(path: String): ProfileRoute? {
        if (!path.startsWith(PROFILE_PREFIX)) {
            return null
        }
        val remainder = path.removePrefix(PROFILE_PREFIX)
        val separator = remainder.indexOf('/')
        return if (separator <= 0) {
            null
        } else {
            remainder.substring(separator).takeIf { it != "/" }?.let { routed ->
                ProfileRoute(remainder.substring(0, separator), routed)
            }
        }
    }

    private fun dispatch(
        exchange: HttpExchange,
        behavior: JourneyGatewayBehavior,
        path: String,
    ) {
        when {
            path == "/v1/capabilities" -> handleCapabilities(exchange, behavior)
            path == "/api/sessions" -> JourneyGatewayRoutes.handleSessionList(exchange, behavior)
            path.startsWith("/api/sessions/") -> JourneyGatewayRoutes.handleSessionResource(exchange, behavior)
            path == "/api/models" && behavior.scenario.modelCatalog != null ->
                JourneyGatewayRoutes.handleModelCatalog(exchange, behavior)

            path == "/v1/runs" || path.startsWith("/v1/runs/") ->
                JourneyGatewayRoutes.handleRuns(exchange, behavior)

            else -> {
                record(exchange, behavior)
                respond(exchange, HTTP_NOT_FOUND, """{"error":"not-found"}""")
            }
        }
    }
}

internal fun handleCapabilities(
    exchange: HttpExchange,
    behavior: JourneyGatewayBehavior,
) {
    record(exchange, behavior)
    if (unauthorized(exchange, behavior)) {
        respond(exchange, HTTP_UNAUTHORIZED, """{"error":"unauthorized"}""")
    } else {
        respond(exchange, HTTP_OK, JourneyGatewayJson.capabilitiesJson(behavior.scenario))
    }
}
