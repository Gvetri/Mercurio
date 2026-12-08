package org.mercurio.client.fixture.journey

import com.sun.net.httpserver.HttpExchange
import org.mercurio.client.fixture.GatewayHttpSupport

private const val RUNNING_STATUS = "running"

private const val HTTP_CONFLICT = 409

/** The Run-control routes: the status projection, Stop, the approval answer, and steer. */
internal object JourneyRunControlRoutes {
    internal fun handleResource(
        exchange: HttpExchange,
        behavior: JourneyGatewayBehavior,
        body: String?,
    ) {
        val resource = exchange.requestURI.path.removePrefix("/v1/runs/")
        val segments = resource.split('/')
        val runId = segments.firstOrNull().orEmpty()
        val subresource = segments.getOrNull(1)
        when {
            !isKnownRunResource(runId, segments, subresource) ->
                respond(exchange, HTTP_NOT_FOUND, """{"error":"run-not-found"}""")
            RUN_RESOURCES[subresource] != exchange.requestMethod -> methodNotAllowed(exchange)
            else -> dispatch(exchange, behavior, body, subresource, runId)
        }
    }

    private fun isKnownRunResource(
        runId: String,
        segments: List<String>,
        subresource: String?,
    ): Boolean {
        if (runId.isEmpty() || segments.size !in 1..2) return false
        return subresource == null || subresource in RUN_SUBRESOURCES
    }

    private fun dispatch(
        exchange: HttpExchange,
        behavior: JourneyGatewayBehavior,
        body: String?,
        subresource: String?,
        runId: String,
    ) {
        when (subresource) {
            null -> handleStatusRead(exchange, behavior, runId)
            "events" -> JourneyGatewaySse.streamRunEvents(exchange, behavior, runId)
            "approval" -> handleApproval(exchange, behavior, runId, body)
            "steer" -> handleSteer(exchange, behavior, runId, body)
            else -> handleStop(exchange, behavior, runId)
        }
    }

    internal fun handleStatusRead(
        exchange: HttpExchange,
        behavior: JourneyGatewayBehavior,
        runId: String,
    ) {
        val status = behavior.runStatus(runId)
        if (status == null) {
            respond(exchange, HTTP_NOT_FOUND, """{"error":"run-not-found"}""")
            return
        }
        behavior.runStatusRequests.incrementAndGet()
        val controls = behavior.pendingControls(runId)
        val controlsField =
            if (controls.isEmpty()) {
                ""
            } else {
                ""","pending_controls":${JourneyGatewayJson.pendingControlsJson(controls)}"""
            }
        val quotedRunId = GatewayHttpSupport.quote(runId)
        val quotedSessionId = GatewayHttpSupport.quote(requireNotNull(behavior.sessionIdOf(runId)))
        respond(
            exchange,
            HTTP_OK,
            """{"object":"hermes.run","run_id":$quotedRunId,"session_id":$quotedSessionId,""" +
                """"status":${GatewayHttpSupport.quote(status)}$controlsField,"updated_at":1757325600.0}""",
        )
    }

    internal fun handleStop(
        exchange: HttpExchange,
        behavior: JourneyGatewayBehavior,
        runId: String,
    ) {
        if (behavior.runStatus(runId) == null) {
            respond(exchange, HTTP_NOT_FOUND, """{"error":"run-not-found"}""")
            return
        }
        behavior.stopRequests.incrementAndGet()
        if (runId !in behavior.stoppedRunIds) {
            behavior.stoppedRunIds += runId
        }
        respond(
            exchange,
            HTTP_OK,
            """{"run_id":${GatewayHttpSupport.quote(runId)},"status":"stopping"}""",
        )
    }

    internal fun handleSteer(
        exchange: HttpExchange,
        behavior: JourneyGatewayBehavior,
        runId: String,
        body: String?,
    ) {
        val status = behavior.runStatus(runId)
        val note = JourneyGatewayBodyJson.parseStringField(body, "note")
        when {
            status == null -> respond(exchange, HTTP_NOT_FOUND, """{"error":"run-not-found"}""")
            note.isNullOrBlank() ->
                respond(exchange, HTTP_BAD_REQUEST, """{"error":"invalid-steer-request"}""")
            status != RUNNING_STATUS ->
                respond(exchange, HTTP_CONFLICT, """{"error":"run_not_accepting_steer"}""")
            else -> acceptSteer(exchange, behavior, runId, note)
        }
    }

    private fun acceptSteer(
        exchange: HttpExchange,
        behavior: JourneyGatewayBehavior,
        runId: String,
        note: String,
    ) {
        behavior.steerRequests.incrementAndGet()
        behavior.steerNotes += note
        respond(
            exchange,
            HTTP_OK,
            """{"run_id":${GatewayHttpSupport.quote(runId)},"status":"running"}""",
        )
    }

    internal fun handleApproval(
        exchange: HttpExchange,
        behavior: JourneyGatewayBehavior,
        runId: String,
        body: String?,
    ) {
        val promptId = JourneyGatewayBodyJson.parseStringField(body, "request_id")
        val choice = JourneyGatewayBodyJson.parseStringField(body, "choice")
        val generation = JourneyGatewayBodyJson.parseIntField(body, "execution_generation")
        if (promptId == null || choice == null || generation == null) {
            respond(exchange, HTTP_BAD_REQUEST, """{"error":"invalid-approval-request"}""")
            return
        }
        behavior.approvalRequests.incrementAndGet()
        behavior.approvalChoices += runId to choice
        behavior.approvalResolvedRunId = runId
        val quotedRunId = GatewayHttpSupport.quote(runId)
        val quotedChoice = GatewayHttpSupport.quote(choice)
        val quotedPrompt = GatewayHttpSupport.quote(promptId)
        respond(
            exchange,
            HTTP_OK,
            """{"object":"hermes.run.approval_response","run_id":$quotedRunId,""" +
                """"choice":$quotedChoice,"request_id":$quotedPrompt,"resolved":1}""",
        )
    }
}

private fun methodNotAllowed(exchange: HttpExchange) {
    respond(exchange, HTTP_METHOD_NOT_ALLOWED, """{"error":"method-not-allowed"}""")
}

private val RUN_RESOURCES =
    mapOf<String?, String>(
        null to "GET",
        "events" to "GET",
        "approval" to "POST",
        "stop" to "POST",
        "steer" to "POST",
    )

private val RUN_SUBRESOURCES = RUN_RESOURCES.keys.filterNotNull().toSet()
