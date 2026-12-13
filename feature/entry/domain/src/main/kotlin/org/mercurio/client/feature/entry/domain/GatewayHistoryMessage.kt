package org.mercurio.client.feature.entry.domain

/** One tool call a history Message carries, as the Gateway recorded it in `tool_calls`. */
data class GatewayHistoryToolCall(
    val id: String? = null,
    val name: String,
)

data class GatewayHistoryMessage(
    val id: String,
    val role: String?,
    val content: String?,
    val runId: RunId? = null,
    val runStatus: String? = null,
    val runResult: String? = null,
    val timestamp: String? = null,
    val toolName: String? = null,
    val toolCallId: String? = null,
    val toolCalls: List<GatewayHistoryToolCall> = emptyList(),
    val reasoning: String? = null,
    val reasoningContent: String? = null,
    val displayKind: String? = null,
)
