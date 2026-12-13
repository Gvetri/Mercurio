package org.mercurio.client.feature.entry.domain

/**
 * The typed payload of a `tool.started` or `tool.completed` event.
 *
 * A payload the Gateway cannot express as a tool name is not built at all (the event still marks
 * the Run alive), and an absent optional field reads as absent: the row draws no duration, no
 * error, and no preview rather than inventing one. [durationSeconds] is the wire duration in
 * seconds; [preview] is the redacted summary the Gateway sends, never the tool's full output.
 */
data class RunToolEvent(
    val tool: String,
    val preview: String? = null,
    val toolCallId: String? = null,
    val durationSeconds: Double? = null,
    val error: String? = null,
)
