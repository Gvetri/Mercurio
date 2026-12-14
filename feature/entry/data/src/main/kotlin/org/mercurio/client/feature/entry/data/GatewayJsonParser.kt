package org.mercurio.client.feature.entry.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import org.mercurio.client.feature.entry.domain.GatewayEndpoint
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.GatewayHistoryToolCall
import org.mercurio.client.feature.entry.domain.ModelCatalog
import org.mercurio.client.feature.entry.domain.ModelCatalogEntry
import org.mercurio.client.feature.entry.domain.ModelCatalogSurface
import org.mercurio.client.feature.entry.domain.ModelEffortOptions
import org.mercurio.client.feature.entry.domain.PendingControl
import org.mercurio.client.feature.entry.domain.PendingControlKind
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunEvent
import org.mercurio.client.feature.entry.domain.RunEventType
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunReasoningEvent
import org.mercurio.client.feature.entry.domain.RunSubagentEvent
import org.mercurio.client.feature.entry.domain.RunToolEvent
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionHistory
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.SessionPage
import java.math.BigDecimal
import java.time.Instant

/**
 * Reads the additive `features` table of the pinned `/v1/capabilities` response: a feature is
 * advertised when its row is the boolean true or an object whose `supported` flag is true.
 * A missing table, a row that reports no support, and any other row shape read as not
 * advertised; parsing never changes the connection result.
 */
internal fun parseCapabilityFeatures(root: JsonObject): Map<String, Boolean> {
    val features = root["features"] as? JsonObject ?: return emptyMap()
    return features.mapValues { (_, value) ->
        when (value) {
            is JsonPrimitive -> value.booleanOrNull == true
            is JsonObject -> (value["supported"] as? JsonPrimitive)?.booleanOrNull == true
            is JsonArray -> false
        }
    }
}

internal object GatewayJsonParser {
    private val json = Json

    private const val SESSION_OBJECT = "hermes.session"
    private const val SESSION_DELETED_OBJECT = "hermes.session.deleted"
    private const val RUN_OBJECT = "hermes.run"
    private const val LIST_OBJECT = "list"
    private const val MODEL_CATALOG_OBJECT = "hermes.api_server.run_models"

    fun parseObject(
        operation: String,
        content: String,
    ): JsonObject {
        val element =
            try {
                json.parseToJsonElement(content)
            } catch (_: Exception) {
                invalid(operation, "the response is not valid JSON")
            }
        return element as? JsonObject ?: invalid(operation, "the response must be a JSON object")
    }

    fun parseCapabilities(
        operation: String,
        root: JsonObject,
    ): Map<String, GatewayEndpoint> {
        val endpoints = GatewayJsonFields.requiredObject(root, "endpoints", operation)
        return endpoints.mapValues { (name, value) ->
            val endpoint =
                value as? JsonObject ?: invalid(operation, "field 'endpoints.$name' must be an object")
            GatewayEndpoint(
                method = GatewayJsonFields.requiredNonBlankString(endpoint, "method", operation),
                path = GatewayJsonFields.requiredNonBlankString(endpoint, "path", operation),
            )
        }
    }

    fun parseSessionPage(
        operation: String,
        root: JsonObject,
    ): SessionPage {
        GatewayJsonFields.requireObjectField(root, "object", LIST_OBJECT, operation)
        val limit = GatewayJsonFields.requiredInt(root, "limit", operation)
        val offset = GatewayJsonFields.requiredInt(root, "offset", operation)
        if (limit <= 0) invalid(operation, "field 'limit' must be positive")
        if (offset < 0) invalid(operation, "field 'offset' must be non-negative")
        val sessions =
            GatewayJsonFields.requiredArray(root, "data", operation).mapIndexed { index, value ->
                GatewayJsonElements.parseSession(value, "$operation.data[$index]")
            }
        val hasMore = GatewayJsonFields.requiredBoolean(root, "has_more", operation)
        return SessionPage(
            sessions = sessions,
            nextOffset = if (hasMore) offset + limit else null,
        )
    }

    fun parseSessionResponse(
        operation: String,
        root: JsonObject,
    ): Session {
        GatewayJsonFields.requireObjectField(root, "object", SESSION_OBJECT, operation)
        val session = GatewayJsonFields.requiredObject(root, "session", operation)
        return GatewayJsonElements.parseSession(session, "$operation.session")
    }

    fun parseHistory(
        operation: String,
        root: JsonObject,
    ): SessionHistory {
        GatewayJsonFields.requireObjectField(root, "object", LIST_OBJECT, operation)
        GatewayJsonFields.requiredObject(root, "pagination", operation)
        val messageIds = mutableSetOf<String>()
        val messages =
            GatewayJsonFields.requiredArray(root, "data", operation).mapIndexed { index, value ->
                GatewayJsonElements.parseMessage(value, "$operation.data[$index]").also { message ->
                    if (!messageIds.add(message.id)) {
                        invalid(operation, "field 'data[$index].id' duplicates another message ID")
                    }
                }
            }
        return SessionHistory(
            sessionId = SessionId(GatewayJsonFields.requiredNonBlankString(root, "session_id", operation)),
            messages = messages,
        )
    }

    fun parseDeletedSession(
        operation: String,
        root: JsonObject,
        expectedSessionId: SessionId,
    ) {
        GatewayJsonFields.requireObjectField(root, "object", SESSION_DELETED_OBJECT, operation)
        val deletedId = GatewayJsonFields.requiredNonBlankString(root, "id", operation)
        if (deletedId != expectedSessionId.value) {
            invalid(operation, "field 'id' does not match the requested Session")
        }
        if (!GatewayJsonFields.requiredBoolean(root, "deleted", operation)) {
            invalid(operation, "field 'deleted' must confirm the Session deletion")
        }
    }

    /**
     * Parses the pinned `POST /v1/runs` admission response `{run_id, status, replayed}`.
     *
     * The pinned response carries no `session_id`; the caller correlates the acknowledged
     * Run with the Session it declared in the request body.
     */
    fun parseRunAdmission(
        operation: String,
        root: JsonObject,
    ): RunAdmission {
        val runId = RunId(GatewayJsonFields.requiredNonBlankString(root, "run_id", operation))
        val status = GatewayJsonFields.requiredNonBlankString(root, "status", operation)
        val replayed =
            if (root.containsKey("replayed")) {
                GatewayJsonFields.requiredBoolean(root, "replayed", operation)
            } else {
                false
            }
        return RunAdmission(runId = runId, status = status, replayed = replayed)
    }

    fun parseRunStatus(
        operation: String,
        root: JsonObject,
    ): Run {
        GatewayJsonFields.requireObjectField(root, "object", RUN_OBJECT, operation)
        val generation = root["execution_generation"]
        return Run(
            id = RunId(GatewayJsonFields.requiredNonBlankString(root, "run_id", operation)),
            sessionId = SessionId(GatewayJsonFields.requiredNonBlankString(root, "session_id", operation)),
            status = GatewayJsonFields.requiredNonBlankString(root, "status", operation),
            pendingControls = GatewayRunControlParser.parsePendingControls(operation, root),
            admissionId = GatewayJsonFields.optionalString(root, "admission_id", operation),
            executionGeneration =
                if (generation == null || generation == JsonNull) {
                    null
                } else {
                    GatewayJsonFields.requiredInt(root, "execution_generation", operation).toLong()
                },
        )
    }

    /**
     * Parses the pinned `GET /api/models` Run model catalog response.
     *
     * The documented fail-closed ladder: a foreign `object` discriminator, a missing or
     * empty `models` array, a blank required entry field, or an effort `default` outside
     * its model's `supported` vocabulary rejects the whole response as INVALID_RESPONSE,
     * which makes the catalog unavailable while leaving the connection healthy. Unknown
     * additive keys at any level are ignored.
     */
    fun parseModelCatalog(
        operation: String,
        root: JsonObject,
    ): ModelCatalog {
        GatewayJsonFields.requireObjectField(root, "object", MODEL_CATALOG_OBJECT, operation)
        val entries =
            GatewayJsonFields.requiredArray(root, "models", operation).mapIndexed { index, value ->
                GatewayJsonElements.parseModelEntry(value, "$operation.models[$index]")
            }
        if (entries.isEmpty()) invalid(operation, "field 'models' must not be empty")
        return ModelCatalog(
            surface = ModelCatalogSurface.RUN_MODELS,
            defaultModel = GatewayJsonFields.requiredNullableString(root, "default_model", operation),
            entries = entries,
        )
    }

    /**
     * Parses the deployed provider-grouped inventory served by `GET /api/model/options`.
     *
     * Only a provider the Gateway reports as authenticated contributes entries: an
     * unauthenticated provider cannot run a model, so offering one would be a
     * selectable-but-dead row. The first entry per model id wins, because a Run names only the
     * model. A malformed provider row, a blank model id, or a payload with no selectable entry
     * rejects the whole response as INVALID_RESPONSE; unknown additive keys are ignored.
     */
    fun parseModelOptionsCatalog(
        operation: String,
        root: JsonObject,
    ): ModelCatalog {
        val entries =
            GatewayJsonFields.requiredArray(root, "providers", operation)
                .flatMapIndexed { index, value ->
                    GatewayJsonElements.parseModelOptionsProvider(value, "$operation.providers[$index]")
                }.distinctBy(ModelCatalogEntry::id)
        if (entries.isEmpty()) invalid(operation, "field 'providers' must list at least one authenticated model")
        return ModelCatalog(
            surface = ModelCatalogSurface.MODEL_OPTIONS,
            defaultModel = GatewayJsonFields.requiredNullableString(root, "model", operation),
            entries = entries,
        )
    }

    fun parseRunEvent(
        operation: String,
        frame: GatewaySseFrame,
    ): RunEvent? {
        val root = parseObject(operation, frame.data)
        val eventName = GatewayJsonFields.requiredNonBlankString(root, "event", operation)
        val eventType = GatewayJsonElements.eventTypeFor(eventName) ?: return null
        val runId = RunId(GatewayJsonFields.requiredNonBlankString(root, "run_id", operation))
        return RunEvent(
            type = eventType,
            runId = runId,
            status = runEventStatus(operation, root, eventType),
            text = runEventText(operation, root, eventName, eventType),
            pendingSteer = GatewayJsonFields.optionalString(root, "pending_steer", operation),
            tool = GatewayToolPayloadParser.parse(root, eventType),
            reasoning = GatewayReasoningPayloadParser.parse(root, eventType),
            subagent = GatewaySubagentPayloadParser.parse(root, eventType),
        )
    }
}

private object GatewayJsonElements {
    fun eventTypeFor(eventName: String): RunEventType? =
        TYPED_RUN_EVENTS[eventName]
            ?: if (eventName in ACTIVE_RUN_ONLY_EVENTS) RunEventType.RUNNING else null

    private val TYPED_RUN_EVENTS: Map<String, RunEventType> =
        mapOf(
            "message.delta" to RunEventType.MESSAGE_DELTA,
            "run.completed" to RunEventType.COMPLETED,
            "run.failed" to RunEventType.FAILED,
            "run.cancelled" to RunEventType.CANCELLED,
            "run.stopping" to RunEventType.COMPLETING,
            "approval.request" to RunEventType.APPROVAL_REQUEST,
            "clarify.request" to RunEventType.CLARIFY_REQUEST,
            "run.steered" to RunEventType.STEERED,
            "tool.started" to RunEventType.TOOL_STARTED,
            "tool.completed" to RunEventType.TOOL_COMPLETED,
            "reasoning.available" to RunEventType.REASONING_AVAILABLE,
            "subagent.start" to RunEventType.SUBAGENT_STARTED,
            "subagent.complete" to RunEventType.SUBAGENT_COMPLETED,
        )

    private val ACTIVE_RUN_ONLY_EVENTS: Set<String> =
        setOf(
            "approval.responded",
        )

    fun parseSession(
        value: JsonElement,
        operation: String,
    ): Session {
        val session = value as? JsonObject ?: invalid(operation, "session must be a JSON object")
        return Session(
            id = SessionId(GatewayJsonFields.requiredNonBlankString(session, "id", operation)),
            title = GatewayJsonFields.requiredNullableString(session, "title", operation),
            preview = GatewayJsonFields.optionalString(session, "preview", operation),
            pinned = GatewayJsonFields.requiredBoolean(session, "pinned", operation),
            lastActive = optionalEpochSeconds(session, "last_active", operation),
        )
    }

    fun parseMessage(
        value: JsonElement,
        operation: String,
    ): GatewayHistoryMessage {
        val message = value as? JsonObject ?: invalid(operation, "message must be a JSON object")
        return GatewayHistoryMessage(
            id = messageIdentity(message, operation),
            role = GatewayJsonFields.optionalString(message, "role", operation),
            content = GatewayJsonFields.optionalString(message, "content", operation),
            runId =
                GatewayJsonFields.optionalString(message, "run_id", operation)
                    ?.takeIf(String::isNotBlank)
                    ?.let(::RunId),
            runStatus = GatewayJsonFields.optionalString(message, "run_status", operation),
            runResult = GatewayJsonFields.optionalString(message, "run_result", operation),
            timestamp = messageTimestamp(message, operation),
            toolName = GatewayJsonFields.optionalString(message, "tool_name", operation),
            toolCallId = GatewayJsonFields.optionalString(message, "tool_call_id", operation),
            toolCalls = namedHistoryToolCalls(message),
            reasoning = GatewayJsonFields.optionalString(message, "reasoning", operation),
            reasoningContent = GatewayJsonFields.optionalString(message, "reasoning_content", operation),
            displayKind = GatewayJsonFields.optionalString(message, "display_kind", operation),
        )
    }

    private fun namedHistoryToolCalls(message: JsonObject): List<GatewayHistoryToolCall> =
        (message["tool_calls"] as? JsonArray)
            ?.mapNotNull { element -> (element as? JsonObject)?.toHistoryToolCall() }
            .orEmpty()

    private fun JsonObject.toHistoryToolCall(): GatewayHistoryToolCall? =
        (this["function"] as? JsonObject)
            ?.let { function -> (function["name"] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content }
            ?.takeIf(String::isNotBlank)
            ?.let { name -> GatewayHistoryToolCall(id = historyToolCallIdentity(), name = name) }

    private fun JsonObject.historyToolCallIdentity(): String? =
        listOf("id", "call_id").firstNotNullOfOrNull { field ->
            (this[field] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.takeIf(String::isNotBlank)
        }

    fun parseModelEntry(
        value: JsonElement,
        operation: String,
    ): ModelCatalogEntry {
        val entry = value as? JsonObject ?: invalid(operation, "model entry must be a JSON object")
        return ModelCatalogEntry(
            id = GatewayJsonFields.requiredNonBlankString(entry, "id", operation),
            displayName = GatewayJsonFields.requiredNonBlankString(entry, "display_name", operation),
            provider = GatewayJsonFields.requiredNullableString(entry, "provider", operation),
            effort = parseModelEffort(entry, operation),
        )
    }

    fun parseModelOptionsProvider(
        value: JsonElement,
        operation: String,
    ): List<ModelCatalogEntry> {
        val provider = value as? JsonObject ?: invalid(operation, "provider must be a JSON object")
        val providerSlug = GatewayJsonFields.requiredNonBlankString(provider, "slug", operation)
        if (!GatewayJsonFields.requiredBoolean(provider, "authenticated", operation)) return emptyList()
        return GatewayJsonFields.requiredArray(provider, "models", operation).mapIndexed { index, entry ->
            val modelId = GatewayJsonFields.stringValue(entry, "models[$index]", operation)
            if (modelId.isBlank()) invalid(operation, "field 'models[$index]' must not be blank")
            ModelCatalogEntry(
                id = modelId,
                displayName = modelId,
                provider = providerSlug,
                effort = null,
            )
        }
    }

    private fun parseModelEffort(
        entry: JsonObject,
        operation: String,
    ): ModelEffortOptions? {
        val element = entry["effort"]
        if (element == null || element == JsonNull) return null
        val effort = element as? JsonObject ?: invalid(operation, "field 'effort' must be an object")
        val supported =
            GatewayJsonFields.requiredArray(effort, "supported", operation).mapIndexed { index, value ->
                val term = GatewayJsonFields.stringValue(value, "supported[$index]", operation)
                if (term.isBlank()) invalid(operation, "field 'supported[$index]' must not be blank")
                term
            }
        if (supported.isEmpty()) invalid(operation, "field 'supported' must not be empty")
        val default = GatewayJsonFields.requiredNullableString(effort, "default", operation)
        if (default != null && default !in supported) {
            invalid(operation, "field 'default' must be a member of 'supported'")
        }
        return ModelEffortOptions(supported = supported, default = default)
    }

    private fun messageIdentity(
        message: JsonObject,
        operation: String,
    ): String {
        val value = GatewayJsonFields.requiredValue(message, "id", operation)
        if (value !is JsonPrimitive || value == JsonNull) invalid(operation, "invalid message identity")
        if (value.isString) return GatewayJsonFields.requiredNonBlankString(message, "id", operation)
        if (value.content.toLongOrNull() == null) invalid(operation, "message identity must be an integer or string")
        return value.content
    }

    private fun messageTimestamp(
        message: JsonObject,
        operation: String,
    ): String? {
        val value = message["timestamp"]
        if (value == null || value == JsonNull) return null
        if (value !is JsonPrimitive) invalid(operation, "invalid message timestamp")
        if (!value.isString && value.content.toDoubleOrNull()?.isFinite() != true) {
            invalid(operation, "message timestamp must be finite seconds or a string")
        }
        return value.content
    }
}

private object GatewayRunEventFields {
    fun text(
        root: JsonObject,
        path: String,
    ): String? = (root[path] as? JsonPrimitive)?.takeIf { value -> value.isString }?.content

    fun scalar(
        root: JsonObject,
        path: String,
    ): String? = (root[path] as? JsonPrimitive)?.content?.takeIf(String::isNotBlank)

    fun nonBlankText(
        root: JsonObject,
        path: String,
    ): String? = text(root, path)?.takeIf(String::isNotBlank)

    fun isTrue(
        root: JsonObject,
        path: String,
    ): Boolean =
        (root[path] as? JsonPrimitive)
            ?.takeUnless(JsonPrimitive::isString)
            ?.booleanOrNull == true

    fun durationSeconds(
        root: JsonObject,
        path: String,
    ): Double? =
        (root[path] as? JsonPrimitive)
            ?.content
            ?.toDoubleOrNull()
            ?.takeIf { value -> value.isFinite() && value >= 0 }
}

private object GatewayToolPayloadParser {
    fun parse(
        root: JsonObject,
        eventType: RunEventType,
    ): RunToolEvent? {
        val isToolEvent = eventType == RunEventType.TOOL_STARTED || eventType == RunEventType.TOOL_COMPLETED
        val tool =
            if (isToolEvent) {
                GatewayRunEventFields.text(root, "tool")?.takeIf(String::isNotBlank)
            } else {
                null
            }
        return tool?.let { name ->
            RunToolEvent(
                tool = name,
                preview = GatewayRunEventFields.text(root, "preview"),
                toolCallId = GatewayRunEventFields.scalar(root, "tool_call_id"),
                durationSeconds = GatewayRunEventFields.durationSeconds(root, "duration"),
                error = GatewayRunEventFields.nonBlankText(root, "error"),
                isError = GatewayRunEventFields.isTrue(root, "error"),
            )
        }
    }
}

private object GatewaySubagentPayloadParser {
    fun parse(
        root: JsonObject,
        eventType: RunEventType,
    ): RunSubagentEvent? {
        if (eventType != RunEventType.SUBAGENT_STARTED && eventType != RunEventType.SUBAGENT_COMPLETED) return null
        return RunSubagentEvent(
            label = GatewayRunEventFields.scalar(root, "model"),
            preview =
                GatewayRunEventFields.nonBlankText(root, "preview")
                    ?: GatewayRunEventFields.nonBlankText(root, "text"),
            durationSeconds = GatewayRunEventFields.durationSeconds(root, "duration_seconds"),
            subagentId = GatewayRunEventFields.scalar(root, "subagent_id"),
        )
    }
}

private object GatewayReasoningPayloadParser {
    fun parse(
        root: JsonObject,
        eventType: RunEventType,
    ): RunReasoningEvent? {
        if (eventType != RunEventType.REASONING_AVAILABLE) return null
        return GatewayRunEventFields.text(root, "text")
            ?.takeIf(String::isNotBlank)
            ?.let(::RunReasoningEvent)
    }
}

private const val NANOSECOND_SCALE = 9

private fun optionalEpochSeconds(
    root: JsonObject,
    path: String,
    operation: String,
): Instant? {
    val value = root[path]
    if (value == null || value == JsonNull) return null
    if (value !is JsonPrimitive || value.isString) {
        invalid(operation, "field '$path' must be epoch seconds or null")
    }
    val seconds =
        value.content.toBigDecimalOrNull()
            ?: invalid(operation, "field '$path' must be epoch seconds or null")
    return runCatching {
        val wholeSeconds = seconds.toBigInteger().longValueExact()
        val nanos = seconds.remainder(BigDecimal.ONE).movePointRight(NANOSECOND_SCALE).toLong()
        Instant.ofEpochSecond(wholeSeconds, nanos)
    }.getOrElse {
        invalid(operation, "field '$path' must be finite epoch seconds")
    }
}

/** Parsers for the optional Run-control resources and the `pending_controls[]` array. */
internal object GatewayRunControlParser {
    fun parsePendingControls(
        operation: String,
        root: JsonObject,
    ): List<PendingControl> {
        val value = root["pending_controls"]
        return when {
            value == null || value == JsonNull -> emptyList()
            value !is JsonArray -> invalid(operation, "field 'pending_controls' must be an array")
            else -> value.mapIndexedNotNull { index, entry -> parseControl(operation, entry, index) }
        }
    }

    fun parseRunStop(
        operation: String,
        root: JsonObject,
    ): Pair<RunId, String> =
        RunId(GatewayJsonFields.requiredNonBlankString(root, "run_id", operation)) to
            GatewayJsonFields.requiredNonBlankString(root, "status", operation)

    /**
     * Parses the `POST /v1/runs/{run_id}/steer` answer.
     *
     * The pinned answer is `{run_id, status}` and `status` must be `running`: a `200` only
     * queues the note, so any other status is a contract break rather than an accepted steer.
     */
    fun parseRunSteer(
        operation: String,
        root: JsonObject,
    ): RunId {
        val runId = RunId(GatewayJsonFields.requiredNonBlankString(root, "run_id", operation))
        val status = GatewayJsonFields.requiredNonBlankString(root, "status", operation)
        require(status == "running") {
            "$operation: the Gateway answered status '$status' for a steer, but only 'running' accepts one."
        }
        return runId
    }

    /**
     * Parses the `POST /v1/runs/{run_id}/approval` answer.
     *
     * The authority deployment answers `{run_id, status, prompt_id}`; the pinned deployment
     * answers `{object, run_id, choice, request_id?, resolved}`. A `200` that names the Run is
     * resolved when `resolved` is truthy or `status` is `resolved`; any other status or
     * `resolved: 0` is a stale card.
     */
    fun parseAnswerResolved(
        operation: String,
        root: JsonObject,
    ): Pair<RunId, Boolean> {
        val runId = RunId(GatewayJsonFields.requiredNonBlankString(root, "run_id", operation))
        val status = GatewayJsonFields.optionalString(root, "status", operation)
        val resolved = root["resolved"]
        val isResolved =
            when {
                resolved is JsonPrimitive && !resolved.isString ->
                    resolved.content == "true" || (resolved.content.toIntOrNull() ?: 0) > 0
                status != null -> status == "resolved"
                else -> true
            }
        return runId to isResolved
    }

    /**
     * Reads one `POST /v1/runs/{run_id}/resolve-unknown` receipt: the settled admission row
     * `{run_id, status, outcome}`. A row that did not reach `terminal` keeps no named outcome.
     */
    fun parseRunResolutionReceipt(
        operation: String,
        root: JsonObject,
    ): Triple<RunId, String, String?> {
        val runId = RunId(GatewayJsonFields.requiredNonBlankString(root, "run_id", operation))
        val status = GatewayJsonFields.requiredNonBlankString(root, "status", operation)
        val outcome = GatewayJsonFields.optionalString(root, "outcome", operation)
        return Triple(runId, status, outcome)
    }

    private fun parseControl(
        operation: String,
        value: JsonElement,
        index: Int,
    ): PendingControl? {
        val path = "pending_controls[$index]"
        val entry = value as? JsonObject ?: invalid(operation, "field '$path' must be an object")
        val kind = GatewayJsonFields.requiredNonBlankString(entry, "kind", operation)
        val promptId = GatewayJsonFields.requiredNonBlankString(entry, "prompt_id", operation)
        val generation = GatewayJsonFields.requiredInt(entry, "execution_generation", operation).toLong()
        val timeoutSeconds = GatewayJsonFields.optionalPositiveInt(entry, "timeout_s", operation)
        return when (kind) {
            PendingControlKind.APPROVAL.wireName ->
                PendingControl(
                    kind = PendingControlKind.APPROVAL,
                    promptId = promptId,
                    executionGeneration = generation,
                    choices = parseChoices(operation, entry, "$path.choices"),
                    command = GatewayJsonFields.requiredNonBlankString(entry, "command", operation),
                    description = GatewayJsonFields.requiredNonBlankString(entry, "description", operation),
                    timeoutSeconds = timeoutSeconds,
                )
            PendingControlKind.CLARIFY.wireName ->
                PendingControl(
                    kind = PendingControlKind.CLARIFY,
                    promptId = promptId,
                    executionGeneration = generation,
                    choices = parseChoices(operation, entry, "$path.choices"),
                    question = GatewayJsonFields.requiredNonBlankString(entry, "question", operation),
                    multiSelect = GatewayJsonFields.requiredBoolean(entry, "multi_select", operation),
                    timeoutSeconds = timeoutSeconds,
                )
            else -> null
        }
    }

    private fun parseChoices(
        operation: String,
        entry: JsonObject,
        path: String,
    ): List<String> =
        GatewayJsonFields.requiredArray(entry, "choices", operation)
            .mapIndexed { index, value ->
                GatewayJsonFields.stringValue(value, "$path[$index]", operation)
                    .takeIf(String::isNotBlank)
                    ?: invalid(operation, "field '$path[$index]' must not be blank")
            }
}

private object GatewayJsonFields {
    fun requireObjectField(
        root: JsonObject,
        path: String,
        expected: String,
        operation: String,
    ) {
        val actual = requiredNonBlankString(root, path, operation)
        if (actual != expected) {
            invalid(operation, "field '$path' must be '$expected'")
        }
    }

    fun requiredInt(
        root: JsonObject,
        path: String,
        operation: String,
    ): Int {
        val value = requiredValue(root, path, operation)
        if (value !is JsonPrimitive || value.isString) {
            invalid(operation, "field '$path' must be an integer")
        }
        return value.content.toIntOrNull() ?: invalid(operation, "field '$path' must be an integer")
    }

    fun requiredArray(
        root: JsonObject,
        path: String,
        operation: String,
    ): JsonArray {
        val value = requiredValue(root, path, operation)
        return value as? JsonArray ?: invalid(operation, "field '$path' must be an array")
    }

    fun requiredObject(
        root: JsonObject,
        path: String,
        operation: String,
    ): JsonObject {
        val value = requiredValue(root, path, operation)
        return value as? JsonObject ?: invalid(operation, "field '$path' must be an object")
    }

    fun requiredNullableString(
        root: JsonObject,
        path: String,
        operation: String,
    ): String? {
        val value = requiredValue(root, path, operation)
        if (value == JsonNull) return null
        return stringValue(value, path, operation)
    }

    fun requiredNonBlankString(
        root: JsonObject,
        path: String,
        operation: String,
    ): String {
        val value = stringValue(requiredValue(root, path, operation), path, operation)
        if (value.isBlank()) invalid(operation, "field '$path' must not be blank")
        return value
    }

    fun requiredBoolean(
        root: JsonObject,
        path: String,
        operation: String,
    ): Boolean {
        val value = requiredValue(root, path, operation)
        if (value !is JsonPrimitive || value.isString || value.content !in setOf("true", "false")) {
            invalid(operation, "field '$path' must be a boolean")
        }
        return value.content == "true"
    }

    fun optionalString(
        root: JsonObject,
        path: String,
        operation: String,
    ): String? {
        val value = root[path]
        if (value == null || value == JsonNull) return null
        return stringValue(value, path, operation)
    }

    fun optionalPositiveInt(
        root: JsonObject,
        path: String,
        operation: String,
    ): Int? {
        val value = root[path]
        if (value == null || value == JsonNull) return null
        if (value !is JsonPrimitive || value.isString) {
            invalid(operation, "field '$path' must be an integer")
        }
        val int = value.content.toIntOrNull() ?: invalid(operation, "field '$path' must be an integer")
        if (int <= 0) invalid(operation, "field '$path' must be positive")
        return int
    }

    fun stringValue(
        value: JsonElement,
        path: String,
        operation: String,
    ): String {
        if (value !is JsonPrimitive || !value.isString) {
            invalid(operation, "field '$path' must be a string or null")
        }
        return value.content
    }

    fun requiredValue(
        root: JsonObject,
        path: String,
        operation: String,
    ): JsonElement {
        var current: JsonElement = root
        path.split('.').forEach { segment ->
            val currentObject =
                current as? JsonObject ?: invalid(operation, "field '$path' must be nested in an object")
            current = currentObject[segment] ?: invalid(operation, "missing required field '$path'")
        }
        return current
    }
}

private fun invalid(
    operation: String,
    detail: String,
): Nothing =
    throw GatewayException(
        category = GatewayErrorCategory.INVALID_RESPONSE,
        message = "Invalid Gateway response for $operation: $detail.",
    )

private fun runEventStatus(
    operation: String,
    root: JsonObject,
    eventType: RunEventType,
): String =
    if (eventType == RunEventType.SUBAGENT_STARTED || eventType == RunEventType.SUBAGENT_COMPLETED) {
        eventType.defaultStatus()
    } else {
        GatewayJsonFields.optionalString(root, "status", operation) ?: eventType.defaultStatus()
    }

private fun RunEventType.defaultStatus(): String =
    when (this) {
        RunEventType.RUNNING,
        RunEventType.MESSAGE_DELTA,
        RunEventType.APPROVAL_REQUEST,
        RunEventType.CLARIFY_REQUEST,
        RunEventType.STEERED,
        RunEventType.TOOL_STARTED,
        RunEventType.TOOL_COMPLETED,
        RunEventType.REASONING_AVAILABLE,
        -> "running"
        RunEventType.SUBAGENT_STARTED,
        RunEventType.SUBAGENT_COMPLETED,
        -> ""
        RunEventType.COMPLETING -> "completing"
        RunEventType.COMPLETED -> "succeeded"
        RunEventType.FAILED -> "failed"
        RunEventType.CANCELLED -> "cancelled"
        RunEventType.STARTED,
        RunEventType.TEXT_DELTA,
        RunEventType.SUCCEEDED,
        RunEventType.INTERRUPTED,
        -> ""
    }

private fun runEventText(
    operation: String,
    root: JsonObject,
    eventName: String,
    eventType: RunEventType,
): String? =
    if (eventType == RunEventType.MESSAGE_DELTA) {
        GatewayJsonFields.optionalString(root, "delta", operation)
            ?: invalid("$operation.$eventName", "missing required field 'delta'")
    } else {
        null
    }

internal data class RunAdmission(
    val runId: RunId,
    val status: String,
    val replayed: Boolean,
)

/**
 * One SSE record from the pinned Run observation stream.
 *
 * The pinned Gateway writes the event type inside the JSON `data:` payload
 * (`{"event": ..., "run_id": ..., ...}`) and never writes a named `event:` line;
 * comment lines and `id:` field lines are ignored by [GatewaySseParser].
 */
internal data class GatewaySseFrame(
    val data: String,
)

internal object GatewaySseParser {
    fun frames(
        lines: Sequence<String>,
        operation: String,
    ): Sequence<GatewaySseFrame> =
        sequence {
            val record = mutableListOf<String>()
            for (line in lines) {
                if (line.isEmpty()) {
                    if (record.isNotEmpty()) {
                        parseRecord(record, operation)?.let { frame -> yield(frame) }
                        record.clear()
                    }
                } else {
                    record += line
                }
            }
            if (record.isNotEmpty()) {
                parseRecord(record, operation)?.let { frame -> yield(frame) }
            }
        }

    private fun parseRecord(
        lines: List<String>,
        operation: String,
    ): GatewaySseFrame? {
        val contentLines = lines.filterNot { it.startsWith(":") || it.startsWith("id:") }
        if (contentLines.isEmpty()) return null
        val dataLines = contentLines.filter { it.startsWith("data:") }
        if (dataLines.isEmpty() || dataLines.size != contentLines.size) {
            throw invalidFraming(operation)
        }
        val data = dataLines.joinToString("\n") { it.removePrefix("data:").trimStart() }
        if (data.isBlank()) {
            throw invalidFraming(operation)
        }
        return GatewaySseFrame(data)
    }

    private fun invalidFraming(operation: String): GatewayException =
        GatewayException(
            GatewayErrorCategory.INVALID_RESPONSE,
            "Invalid Gateway response for $operation: invalid SSE event framing.",
        )
}
