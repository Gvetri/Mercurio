package org.mercurio.client.feature.entry.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.mercurio.client.feature.entry.domain.ApprovalAnswerResult
import org.mercurio.client.feature.entry.domain.GatewayEndpoint
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.ModelCatalog
import org.mercurio.client.feature.entry.domain.ModelCatalogEntry
import org.mercurio.client.feature.entry.domain.ModelCatalogSurface
import org.mercurio.client.feature.entry.domain.ModelEffortOptions
import org.mercurio.client.feature.entry.domain.PendingControl
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunEvent
import org.mercurio.client.feature.entry.domain.RunEventType
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.Session
import org.mercurio.client.feature.entry.domain.SessionHistory
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.SessionPage
import org.mercurio.client.feature.entry.domain.StopRunResult
import java.math.BigDecimal
import java.time.Instant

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
        if (root.containsKey("replayed")) {
            GatewayJsonFields.requiredBoolean(root, "replayed", operation)
        }
        return RunAdmission(runId = runId, status = status)
    }

    fun parseRunStatus(
        operation: String,
        root: JsonObject,
    ): Run {
        GatewayJsonFields.requireObjectField(root, "object", RUN_OBJECT, operation)
        return Run(
            id = RunId(GatewayJsonFields.requiredNonBlankString(root, "run_id", operation)),
            sessionId = SessionId(GatewayJsonFields.requiredNonBlankString(root, "session_id", operation)),
            status = GatewayJsonFields.requiredNonBlankString(root, "status", operation),
            pendingControls = GatewayJsonElements.parsePendingControls(root, operation),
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
        )
    }
}

internal object GatewayRunControlParser {
    fun parseStopRunResponse(
        operation: String,
        root: JsonObject,
        expectedRunId: RunId,
    ): StopRunResult {
        requireRunIdentity(operation, root, expectedRunId)
        val status = GatewayJsonFields.requiredNonBlankString(root, "status", operation)
        return StopRunResult.Accepted(status)
    }

    fun parseApprovalAnswerResponse(
        operation: String,
        root: JsonObject,
        expectedRunId: RunId,
        expectedChoice: String,
    ): ApprovalAnswerResult {
        GatewayJsonFields.requiredNonBlankString(root, "object", operation)
        requireRunIdentity(operation, root, expectedRunId)
        if (!GatewayJsonFields.requiredBoolean(root, "resolved", operation)) {
            invalid(operation, "field 'resolved' must confirm the prompt resolved")
        }
        val choice = GatewayJsonFields.requiredNonBlankString(root, "choice", operation)
        if (choice != expectedChoice) {
            invalid(operation, "field 'choice' does not match the answered prompt")
        }
        return ApprovalAnswerResult.Resolved
    }

    private fun requireRunIdentity(
        operation: String,
        root: JsonObject,
        expectedRunId: RunId,
    ) {
        val runId = GatewayJsonFields.requiredNonBlankString(root, "run_id", operation)
        if (runId != expectedRunId.value) {
            invalid(operation, "field 'run_id' does not match the requested Run")
        }
    }
}

private object GatewayJsonElements {
    fun eventTypeFor(eventName: String): RunEventType? =
        when (eventName) {
            "message.delta" -> RunEventType.MESSAGE_DELTA
            "run.completed" -> RunEventType.COMPLETED
            "run.failed" -> RunEventType.FAILED
            "run.cancelled" -> RunEventType.CANCELLED
            "run.stopping" -> RunEventType.COMPLETING
            "tool.started", "tool.completed", "reasoning.available", "subagent.start",
            "subagent.complete", "run.steered",
            -> RunEventType.RUNNING
            "approval.request" -> RunEventType.APPROVAL_REQUEST
            "approval.responded" -> RunEventType.APPROVAL_RESPONDED
            else -> null
        }

    fun parsePendingControls(
        root: JsonObject,
        operation: String,
    ): List<PendingControl> {
        val value = root["pending_controls"]
        if (value == null || value == JsonNull) return emptyList()
        val entries = value as? JsonArray ?: invalid(operation, "field 'pending_controls' must be an array")
        val seen = mutableSetOf<String>()
        return entries.mapIndexedNotNull { index, entry ->
            val control = parsePendingControl(entry, "$operation.pending_controls[$index]")
            if (control != null && seen.add(control.promptId)) control else null
        }
    }

    private fun parsePendingControl(
        value: JsonElement,
        operation: String,
    ): PendingControl? {
        val entry = value as? JsonObject ?: invalid(operation, "entry must be a JSON object")
        val kind = GatewayJsonFields.requiredNonBlankString(entry, "kind", operation)
        val promptId = GatewayJsonFields.requiredNonBlankString(entry, "prompt_id", operation)
        val executionGeneration = GatewayJsonFields.requiredInt(entry, "execution_generation", operation)
        val choices =
            GatewayJsonFields.requiredArray(entry, "choices", operation).mapIndexed { index, choice ->
                GatewayJsonFields.stringValue(choice, "choices[$index]", operation).also { text ->
                    if (text.isBlank()) invalid(operation, "field 'choices[$index]' must not be blank")
                }
            }
        val timeout = GatewayJsonFields.optionalInt(entry, "timeout_s", operation)
        if (choices.isEmpty()) return null
        return when (kind) {
            "approval" ->
                PendingControl.Approval(
                    promptId = promptId,
                    executionGeneration = executionGeneration,
                    choices = choices,
                    timeoutSeconds = timeout,
                    command = GatewayJsonFields.requiredNonBlankString(entry, "command", operation),
                    description = GatewayJsonFields.optionalString(entry, "description", operation),
                )
            "clarification" ->
                PendingControl.Clarification(
                    promptId = promptId,
                    executionGeneration = executionGeneration,
                    choices = choices,
                    timeoutSeconds = timeout,
                    question = GatewayJsonFields.requiredNonBlankString(entry, "question", operation),
                    multiSelect = GatewayJsonFields.requiredBoolean(entry, "multi_select", operation),
                )
            else -> null
        }
    }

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
        )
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

    fun optionalInt(
        root: JsonObject,
        path: String,
        operation: String,
    ): Int? {
        val value = root[path]
        if (value == null || value == JsonNull) return null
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
    GatewayJsonFields.optionalString(root, "status", operation)
        ?: eventType.defaultStatus()

private fun RunEventType.defaultStatus(): String =
    when (this) {
        RunEventType.RUNNING, RunEventType.MESSAGE_DELTA -> "running"
        RunEventType.APPROVAL_REQUEST, RunEventType.APPROVAL_RESPONDED -> "waiting_for_approval"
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
