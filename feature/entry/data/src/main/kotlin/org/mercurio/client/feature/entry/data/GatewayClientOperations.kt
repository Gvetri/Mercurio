package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.mercurio.client.feature.entry.domain.ApprovalAnswerOutcome
import org.mercurio.client.feature.entry.domain.ClarificationAnswerOutcome
import org.mercurio.client.feature.entry.domain.GatewayCapabilities
import org.mercurio.client.feature.entry.domain.GatewayCapabilityManifest
import org.mercurio.client.feature.entry.domain.GatewayCapabilityPort
import org.mercurio.client.feature.entry.domain.GatewayContractPort
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.ModelCatalog
import org.mercurio.client.feature.entry.domain.ModelCatalogSurface
import org.mercurio.client.feature.entry.domain.ModelGatewayPort
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunCreateRequest
import org.mercurio.client.feature.entry.domain.RunEventObservation
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunResolutionOutcome
import org.mercurio.client.feature.entry.domain.RunSteerOutcome
import org.mercurio.client.feature.entry.domain.RunStopOutcome
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionGatewayPort
import org.mercurio.client.feature.entry.domain.SessionHistory
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.SessionListRequest
import org.mercurio.client.feature.entry.domain.SessionPage
import org.mercurio.client.feature.entry.domain.SessionPinResult
import org.mercurio.client.feature.entry.domain.satisfies
import java.security.GeneralSecurityException
import java.util.Locale
import javax.net.ssl.SSLException
import kotlin.coroutines.cancellation.CancellationException

private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_FORBIDDEN = 403
private const val HTTP_OK = 200
private const val HTTP_NOT_FOUND = 404
private const val HTTP_CONFLICT = 409
private const val HTTP_BAD_REQUEST = 400

internal data class GatewayOperationRequest(
    val operation: String,
    val method: String,
    val path: String,
    val expectedStatus: Int,
    val acceptedStatuses: Set<Int> = emptySet(),
    val query: Map<String, String?> = emptyMap(),
    val body: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val statusFailure: ((Int, String) -> GatewayException?)? = null,
)

internal class GatewayClientCalls(
    endpoint: String,
    bearerToken: String,
    private val transport: GatewayTransport,
) {
    private val routes = GatewayRouteBuilder(endpoint)
    private val authorizationHeader: String

    init {
        if (bearerToken.isBlank()) {
            throw GatewayException(GatewayErrorCategory.AUTHENTICATION_FAILED)
        }
        authorizationHeader = "Bearer $bearerToken"
    }

    suspend fun execute(call: GatewayOperationRequest): GatewayHttpResponse = callTransport { executeBlocking(call) }

    fun executeBlocking(call: GatewayOperationRequest): GatewayHttpResponse {
        val gatewayRequest =
            request(
                method = call.method,
                path = call.path,
                query = call.query,
                body = call.body,
                headers = call.headers,
            )
        val response =
            transportCall {
                transport.execute(gatewayRequest)
            }
        if (response.statusCode == HTTP_UNAUTHORIZED || response.statusCode == HTTP_FORBIDDEN) {
            throw GatewayException(GatewayErrorCategory.AUTHENTICATION_FAILED)
        }
        if (response.statusCode != call.expectedStatus && response.statusCode !in call.acceptedStatuses) {
            throw call.statusFailure?.invoke(response.statusCode, response.body) ?: requestFailure(call.operation)
        }
        return response
    }

    fun request(
        method: String,
        path: String,
        query: Map<String, String?> = emptyMap(),
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): GatewayHttpRequest =
        GatewayHttpRequest(
            method = method,
            url = routes.route(path, query),
            headers =
                buildMap {
                    put("Accept", "application/json")
                    put("Authorization", authorizationHeader)
                    if (body != null) put("Content-Type", "application/json")
                    putAll(headers)
                },
            body = body,
        )

    suspend fun openEventStream(
        operation: String,
        request: GatewayHttpRequest,
    ): GatewayEventStream {
        val stream =
            callTransport {
                transport.openEventStream(request)
            }
        return when {
            stream.statusCode == HTTP_UNAUTHORIZED || stream.statusCode == HTTP_FORBIDDEN -> {
                stream.close()
                throw GatewayException(GatewayErrorCategory.AUTHENTICATION_FAILED)
            }

            stream.statusCode != HTTP_OK -> {
                stream.close()
                throw requestFailure(operation)
            }

            else -> stream
        }
    }

    fun mapTransportFailure(error: Exception): GatewayException =
        if (error is SSLException || error is GeneralSecurityException) {
            GatewayException(GatewayErrorCategory.SECURE_CONNECTION_FAILED)
        } else {
            GatewayException(GatewayErrorCategory.GATEWAY_REQUEST_FAILED)
        }

    private suspend fun <T> callTransport(block: () -> T): T =
        try {
            runInterruptible(block = block)
        } catch (error: GatewayException) {
            throw error
        } catch (error: CancellationException) {
            throw error
        } catch (expectedError: Exception) {
            throw mapTransportFailure(expectedError)
        }

    private inline fun <T> transportCall(block: () -> T): T =
        try {
            block()
        } catch (error: GatewayException) {
            throw error
        } catch (expectedError: Exception) {
            throw mapTransportFailure(expectedError)
        }
}

internal class GatewayCapabilityOperations(
    private val calls: GatewayClientCalls,
    private val manifest: GatewayCapabilityManifest,
) : GatewayCapabilityPort {
    override fun discoverCapabilities(): GatewayCapabilities {
        val response =
            calls.executeBlocking(
                GatewayOperationRequest(
                    operation = "capability discovery",
                    method = "GET",
                    path = manifest.discoveryPath,
                    expectedStatus = 200,
                    statusFailure = { statusCode, _ ->
                        if (statusCode == HTTP_NOT_FOUND) {
                            GatewayException(GatewayErrorCategory.PROFILE_NOT_SERVED)
                        } else {
                            null
                        }
                    },
                ),
            )
        val root = GatewayJsonParser.parseObject("capability discovery", response.body)
        val endpoints = GatewayJsonParser.parseCapabilities("capability discovery", root)
        val capabilities = GatewayCapabilities(endpoints, parseCapabilityFeatures(root))
        if (!capabilities.satisfies(manifest)) {
            throw GatewayException(GatewayErrorCategory.REQUIRED_FEATURE_UNAVAILABLE)
        }
        return capabilities
    }
}

internal class GatewaySessionOperations(
    private val calls: GatewayClientCalls,
) : SessionGatewayPort {
    override suspend fun listSessions(request: SessionListRequest): SessionPage {
        if (request.limit <= 0) {
            throw GatewayException(
                GatewayErrorCategory.GATEWAY_REQUEST_FAILED,
                "Gateway request failed. Session list limit must be positive.",
            )
        }
        if (request.offset < 0) {
            throw GatewayException(
                GatewayErrorCategory.GATEWAY_REQUEST_FAILED,
                "Gateway request failed. Session list offset must not be negative.",
            )
        }
        val query =
            linkedMapOf(
                "limit" to request.limit.toString(),
                "offset" to request.offset.toString(),
            )
        val response =
            calls.execute(
                GatewayOperationRequest(
                    operation = "session list",
                    method = "GET",
                    path = "/api/sessions",
                    query = query,
                    expectedStatus = 200,
                ),
            )
        return GatewayJsonParser.parseSessionPage(
            operation = "session list",
            root = GatewayJsonParser.parseObject("session list", response.body),
        )
    }

    override suspend fun createSession(title: String?): Session {
        val body = JsonObject(mapOf("title" to (title?.let(::JsonPrimitive) ?: JsonNull))).toString()
        val response =
            calls.execute(
                GatewayOperationRequest(
                    operation = "session create",
                    method = "POST",
                    path = "/api/sessions",
                    body = body,
                    expectedStatus = 201,
                ),
            )
        return GatewayJsonParser.parseSessionResponse(
            operation = "session create",
            root = GatewayJsonParser.parseObject("session create", response.body),
        )
    }

    override suspend fun openSession(sessionId: SessionId): Session {
        val response =
            calls.execute(
                GatewayOperationRequest(
                    operation = "session open",
                    method = "GET",
                    path = "/api/sessions/${sessionPathSegment(sessionId.value, "session open")}",
                    expectedStatus = 200,
                ),
            )
        val session =
            GatewayJsonParser.parseSessionResponse(
                operation = "session open",
                root = GatewayJsonParser.parseObject("session open", response.body),
            )
        requireIdentity("session open", "session.id", sessionId.value, session.id.value)
        return session
    }

    override suspend fun loadSessionHistory(sessionId: SessionId): SessionHistory {
        val response =
            calls.execute(
                GatewayOperationRequest(
                    operation = "session history",
                    method = "GET",
                    path = "/api/sessions/${sessionPathSegment(sessionId.value, "session history")}/messages",
                    expectedStatus = 200,
                ),
            )
        val history =
            GatewayJsonParser.parseHistory(
                operation = "session history",
                root = GatewayJsonParser.parseObject("session history", response.body),
            )
        requireIdentity("session history", "session_id", sessionId.value, history.sessionId.value)
        return history
    }

    override suspend fun renameSession(
        sessionId: SessionId,
        title: String,
    ): Session {
        val body = JsonObject(mapOf("title" to JsonPrimitive(title))).toString()
        val response =
            calls.execute(
                GatewayOperationRequest(
                    operation = "session rename",
                    method = "PATCH",
                    path = "/api/sessions/${sessionPathSegment(sessionId.value, "session rename")}",
                    body = body,
                    expectedStatus = 200,
                ),
            )
        val session =
            GatewayJsonParser.parseSessionResponse(
                operation = "session rename",
                root = GatewayJsonParser.parseObject("session rename", response.body),
            )
        requireIdentity("session rename", "session.id", sessionId.value, session.id.value)
        return session
    }

    override suspend fun deleteSession(sessionId: SessionId) {
        val response =
            calls.execute(
                GatewayOperationRequest(
                    operation = "session delete",
                    method = "DELETE",
                    path = "/api/sessions/${sessionPathSegment(sessionId.value, "session delete")}",
                    expectedStatus = 200,
                ),
            )
        GatewayJsonParser.parseDeletedSession(
            operation = "session delete",
            root = GatewayJsonParser.parseObject("session delete", response.body),
            expectedSessionId = sessionId,
        )
    }

    override suspend fun pinSession(sessionId: SessionId): SessionPinResult = setSessionPinned(sessionId, pinned = true)

    override suspend fun unpinSession(sessionId: SessionId): SessionPinResult =
        setSessionPinned(sessionId, pinned = false)

    private suspend fun setSessionPinned(
        sessionId: SessionId,
        pinned: Boolean,
    ): SessionPinResult {
        val body = JsonObject(mapOf("pinned" to JsonPrimitive(pinned))).toString()
        val auth = if (pinned) "session pin" else "session unpin"
        val response =
            calls.execute(
                GatewayOperationRequest(
                    operation = auth,
                    method = "PATCH",
                    path = "/api/sessions/${sessionPathSegment(sessionId.value, auth)}",
                    body = body,
                    expectedStatus = 200,
                ),
            )
        val session =
            GatewayJsonParser.parseSessionResponse(
                operation = auth,
                root = GatewayJsonParser.parseObject(auth, response.body),
            )
        requireIdentity(auth, "session.id", sessionId.value, session.id.value)
        return SessionPinResult(sessionId = session.id, pinned = session.pinned)
    }
}

internal class GatewayRunOperations(
    private val calls: GatewayClientCalls,
) : RunGatewayPort {
    override suspend fun createRun(
        sessionId: SessionId,
        input: String,
    ): Run = createRun(RunCreateRequest(sessionId = sessionId, input = input))

    override suspend fun createRun(request: RunCreateRequest): Run {
        val idempotencyKey = request.idempotencyKey
        if (idempotencyKey != null) {
            requireIdempotencyKeyWellFormed(idempotencyKey)
        }
        val body =
            JsonObject(
                buildMap {
                    put("input", JsonPrimitive(request.input))
                    put("session_id", JsonPrimitive(request.sessionId.value))
                    request.model?.let { put("model", JsonPrimitive(it)) }
                    request.effort?.let { put("effort", JsonPrimitive(it)) }
                },
            ).toString()
        val response =
            calls.execute(
                GatewayOperationRequest(
                    operation = "run create",
                    method = "POST",
                    path = "/v1/runs",
                    body = body,
                    expectedStatus = 202,
                    headers = idempotencyKey?.let { mapOf(IDEMPOTENCY_KEY_HEADER to it) }.orEmpty(),
                    statusFailure = runCreateStatusFailure(request),
                ),
            )
        val admitted =
            GatewayJsonParser.parseRunAdmission(
                operation = "run create",
                root = GatewayJsonParser.parseObject("run create", response.body),
            )
        return Run(
            id = admitted.runId,
            sessionId = request.sessionId,
            status = admitted.status,
            replayed = admitted.replayed || response.header(IDEMPOTENCY_REPLAYED_HEADER) == "true",
        )
    }

    override suspend fun getRunStatus(runId: RunId): Run {
        val response =
            calls.execute(
                GatewayOperationRequest(
                    operation = "run status",
                    method = "GET",
                    path = "/v1/runs/${sessionPathSegment(runId.value, "run status")}",
                    expectedStatus = 200,
                ),
            )
        val run =
            GatewayJsonParser.parseRunStatus(
                operation = "run status",
                root = GatewayJsonParser.parseObject("run status", response.body),
            )
        requireIdentity("run status", "run_id", runId.value, run.id.value)
        return run
    }

    override suspend fun observeRun(runId: RunId): RunEventObservation {
        val operation = "run observation"
        val gatewayRequest =
            calls.request(
                method = "GET",
                path = "/v1/runs/${sessionPathSegment(runId.value, operation)}/events",
                headers = mapOf("Accept" to "text/event-stream"),
            )
        return GatewayRunEventObservation(
            operation = operation,
            openStream = { calls.openEventStream(operation, gatewayRequest) },
            parseFrame = { frame ->
                GatewayJsonParser.parseRunEvent(operation, frame)?.also { event ->
                    requireIdentity(operation, "run_id", runId.value, event.runId.value)
                }
            },
            mapTransportFailure = calls::mapTransportFailure,
        )
    }

    override suspend fun stopRun(runId: RunId): RunStopOutcome {
        val operation = "run stop"
        val response =
            calls.execute(
                GatewayOperationRequest(
                    operation = operation,
                    method = "POST",
                    path = "/v1/runs/${sessionPathSegment(runId.value, operation)}/stop",
                    expectedStatus = 200,
                    acceptedStatuses = RUN_CONTROL_SETTLED_STATUSES,
                ),
            )
        return when (response.statusCode) {
            HTTP_OK -> {
                val (answeredRunId, status) =
                    GatewayRunControlParser.parseRunStop(
                        operation,
                        GatewayJsonParser.parseObject(operation, response.body),
                    )
                requireIdentity(operation, "run_id", runId.value, answeredRunId.value)
                RunStopOutcome.Accepted(runId = answeredRunId, status = status)
            }
            HTTP_NOT_FOUND -> RunStopOutcome.Unknown
            else -> RunStopOutcome.AlreadySettled
        }
    }

    override suspend fun steerRun(
        runId: RunId,
        note: String,
    ): RunSteerOutcome {
        val operation = "run steer"
        val body = JsonObject(mapOf("note" to JsonPrimitive(note))).toString()
        val response =
            calls.execute(
                GatewayOperationRequest(
                    operation = operation,
                    method = "POST",
                    path = "/v1/runs/${sessionPathSegment(runId.value, operation)}/steer",
                    body = body,
                    expectedStatus = HTTP_OK,
                    acceptedStatuses = RUN_CONTROL_SETTLED_STATUSES,
                ),
            )
        return when (response.statusCode) {
            HTTP_OK -> {
                val queuedRunId =
                    GatewayRunControlParser.parseRunSteer(
                        operation,
                        GatewayJsonParser.parseObject(operation, response.body),
                    )
                requireIdentity(operation, "run_id", runId.value, queuedRunId.value)
                RunSteerOutcome.Queued(queuedRunId)
            }
            HTTP_CONFLICT -> RunSteerOutcome.NotAccepting
            HTTP_NOT_FOUND -> RunSteerOutcome.Unknown
            else -> RunSteerOutcome.NotAccepting
        }
    }

    override suspend fun resolveUnknownRun(
        runId: RunId,
        admissionId: String,
        executionGeneration: Long,
    ): RunResolutionOutcome {
        val operation = "run unknown resolution"
        val body =
            JsonObject(
                mapOf(
                    "admission_id" to JsonPrimitive(admissionId),
                    "execution_generation" to JsonPrimitive(executionGeneration),
                ),
            ).toString()
        val response =
            calls.execute(
                GatewayOperationRequest(
                    operation = operation,
                    method = "POST",
                    path = "/v1/runs/${sessionPathSegment(runId.value, operation)}/resolve-unknown",
                    body = body,
                    expectedStatus = HTTP_OK,
                    acceptedStatuses = RUN_RESOLUTION_REFUSAL_STATUSES,
                ),
            )
        if (response.statusCode != HTTP_OK) return RunResolutionOutcome.Refused
        val (answeredRunId, status, outcome) =
            GatewayRunControlParser.parseRunResolutionReceipt(
                operation,
                GatewayJsonParser.parseObject(operation, response.body),
            )
        requireIdentity(operation, "run_id", runId.value, answeredRunId.value)
        return when {
            status != RUN_RESOLUTION_SETTLED_STATUS -> RunResolutionOutcome.Refused
            outcome == RUN_RESOLUTION_RECOVERED_OUTCOME -> RunResolutionOutcome.Recovered(answeredRunId, outcome)
            outcome == RUN_RESOLUTION_DISCARDED_OUTCOME || outcome == RUN_RESOLUTION_FAILED_OUTCOME ->
                RunResolutionOutcome.Closed(answeredRunId)
            else -> RunResolutionOutcome.Refused
        }
    }

    override suspend fun answerApproval(
        runId: RunId,
        promptId: String,
        executionGeneration: Long,
        choice: String,
    ): ApprovalAnswerOutcome {
        val kind = RunControlAnswer.APPROVAL
        val response = answerRunControl(runId, kind, promptId, executionGeneration, choice)
        if (response.statusCode != HTTP_OK) return ApprovalAnswerOutcome.Stale
        val (answeredRunId, resolved) =
            GatewayRunControlParser.parseAnswerResolved(
                kind.operation,
                GatewayJsonParser.parseObject(kind.operation, response.body),
            )
        requireIdentity(kind.operation, "run_id", runId.value, answeredRunId.value)
        return if (resolved) ApprovalAnswerOutcome.Resolved else ApprovalAnswerOutcome.Stale
    }

    override suspend fun answerClarification(
        runId: RunId,
        promptId: String,
        executionGeneration: Long,
        answer: String,
    ): ClarificationAnswerOutcome {
        val kind = RunControlAnswer.CLARIFY
        val response = answerRunControl(runId, kind, promptId, executionGeneration, answer)
        if (response.statusCode != HTTP_OK) return ClarificationAnswerOutcome.Stale
        val (answeredRunId, resolved) =
            GatewayRunControlParser.parseAnswerResolved(
                kind.operation,
                GatewayJsonParser.parseObject(kind.operation, response.body),
            )
        requireIdentity(kind.operation, "run_id", runId.value, answeredRunId.value)
        return if (resolved) ClarificationAnswerOutcome.Resolved else ClarificationAnswerOutcome.Stale
    }

    private suspend fun answerRunControl(
        runId: RunId,
        kind: RunControlAnswer,
        promptId: String,
        executionGeneration: Long,
        answer: String,
    ): GatewayHttpResponse {
        val body =
            JsonObject(
                mapOf(
                    "request_id" to JsonPrimitive(promptId),
                    "execution_generation" to JsonPrimitive(executionGeneration),
                    kind.field to JsonPrimitive(answer),
                ),
            ).toString()
        return calls.execute(
            GatewayOperationRequest(
                operation = kind.operation,
                method = "POST",
                path = "/v1/runs/${sessionPathSegment(runId.value, kind.operation)}/${kind.resource}",
                body = body,
                expectedStatus = HTTP_OK,
                acceptedStatuses = RUN_CONTROL_SETTLED_STATUSES,
            ),
        )
    }
}

private enum class RunControlAnswer(
    val operation: String,
    val field: String,
    val resource: String,
) {
    APPROVAL(operation = "run approval", field = "choice", resource = "approval"),
    CLARIFY(operation = "run clarify", field = "answer", resource = "clarify"),
}

private val RUN_CONTROL_SETTLED_STATUSES = setOf(404, 409)

private val RUN_RESOLUTION_REFUSAL_STATUSES = setOf(HTTP_BAD_REQUEST, HTTP_NOT_FOUND, HTTP_CONFLICT)

private const val RUN_RESOLUTION_SETTLED_STATUS = "terminal"
private const val RUN_RESOLUTION_RECOVERED_OUTCOME = "completed"
private const val RUN_RESOLUTION_DISCARDED_OUTCOME = "interrupted"
private const val RUN_RESOLUTION_FAILED_OUTCOME = "failed"

internal class GatewayModelCatalogOperations(
    private val calls: GatewayClientCalls,
) : ModelGatewayPort {
    override fun fetchModelCatalog(surface: ModelCatalogSurface): ModelCatalog {
        val response =
            calls.executeBlocking(
                GatewayOperationRequest(
                    operation = "model catalog",
                    method = surface.method,
                    path = surface.path,
                    expectedStatus = HTTP_OK,
                ),
            )
        val root = GatewayJsonParser.parseObject("model catalog", response.body)
        return when (surface) {
            ModelCatalogSurface.RUN_MODELS -> GatewayJsonParser.parseModelCatalog("model catalog", root)
            ModelCatalogSurface.MODEL_OPTIONS -> GatewayJsonParser.parseModelOptionsCatalog("model catalog", root)
        }
    }
}

internal class GatewayClientOperations(
    calls: GatewayClientCalls,
    manifest: GatewayCapabilityManifest,
) : GatewayContractPort,
    GatewayCapabilityPort by GatewayCapabilityOperations(calls, manifest),
    SessionGatewayPort by GatewaySessionOperations(calls),
    RunGatewayPort by GatewayRunOperations(calls),
    ModelGatewayPort by GatewayModelCatalogOperations(calls)

private fun sessionPathSegment(
    value: String,
    operation: String,
): String {
    val hasPathDelimiter = value.any { it == '/' || it == '?' || it == '#' }
    if (value.isBlank() || hasPathDelimiter) {
        throw GatewayException(
            GatewayErrorCategory.GATEWAY_REQUEST_FAILED,
            "Gateway request failed. The $operation identifier is invalid.",
        )
    }
    return value
}

private fun requireIdentity(
    operation: String,
    field: String,
    expected: String,
    actual: String,
) {
    if (actual != expected) {
        throw GatewayException(
            GatewayErrorCategory.INVALID_RESPONSE,
            "Invalid Gateway response for $operation: field '$field' does not match the requested resource.",
        )
    }
}

private fun requestFailure(operation: String): GatewayException =
    GatewayException(
        GatewayErrorCategory.GATEWAY_REQUEST_FAILED,
        "Gateway request failed during $operation. Try again.",
    )

private fun selectionRefusal(
    statusCode: Int,
    body: String,
): GatewayException? {
    val code = if (statusCode in HTTP_CLIENT_ERROR_RANGE) admissionErrorCode(body) else null
    val category =
        when {
            code == null -> null
            "model" in code -> GatewayErrorCategory.MODEL_REFUSED
            "effort" in code -> GatewayErrorCategory.EFFORT_REFUSED
            else -> null
        }
    return category?.let { GatewayException(it) }
}

private fun runCreateStatusFailure(request: RunCreateRequest): (Int, String) -> GatewayException? =
    { statusCode, body ->
        val code = if (statusCode in HTTP_CLIENT_ERROR_RANGE) admissionErrorCode(body) else null
        if (statusCode == HTTP_CONFLICT && code == IDEMPOTENCY_KEY_CONFLICT_CODE) {
            GatewayException(GatewayErrorCategory.IDEMPOTENCY_CONFLICT)
        } else if (request.model != null) {
            selectionRefusal(statusCode, body)
        } else {
            null
        }
    }

private fun requireIdempotencyKeyWellFormed(key: String) {
    val wellFormed =
        key.length in 1..IDEMPOTENCY_KEY_MAX_LENGTH &&
            key.all { it.code in IDEMPOTENCY_KEY_VISIBLE_FIRST..IDEMPOTENCY_KEY_VISIBLE_LAST }
    if (!wellFormed) {
        throw GatewayException(
            GatewayErrorCategory.GATEWAY_REQUEST_FAILED,
            "Gateway request failed. The idempotency key must be 1 to 255 visible ASCII characters.",
        )
    }
}

private const val IDEMPOTENCY_KEY_HEADER = "Idempotency-Key"
private const val IDEMPOTENCY_REPLAYED_HEADER = "Idempotency-Replayed"
private const val IDEMPOTENCY_KEY_CONFLICT_CODE = "idempotency_key_conflict"
private const val IDEMPOTENCY_KEY_MAX_LENGTH = 255
private const val IDEMPOTENCY_KEY_VISIBLE_FIRST = 33
private const val IDEMPOTENCY_KEY_VISIBLE_LAST = 126

private fun admissionErrorCode(body: String): String? =
    runCatching {
        Json
            .parseToJsonElement(body)
            .jsonObject["error"]
            ?.jsonObject
            ?.get("code")
            ?.jsonPrimitive
            ?.contentOrNull
            ?.lowercase(Locale.ROOT)
    }.getOrNull()

private const val HTTP_CLIENT_ERROR_FIRST = 400
private const val HTTP_CLIENT_ERROR_LAST = 499
private val HTTP_CLIENT_ERROR_RANGE = HTTP_CLIENT_ERROR_FIRST..HTTP_CLIENT_ERROR_LAST
