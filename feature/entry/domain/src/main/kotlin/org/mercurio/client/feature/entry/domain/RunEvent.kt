package org.mercurio.client.feature.entry.domain

data class RunEvent(
    val type: RunEventType,
    val runId: RunId,
    val status: String = "",
    val text: String? = null,
    val eventId: String? = null,
    /** A note the Gateway never delivered, returned on the terminal record so the client replays it. */
    val pendingSteer: String? = null,
    /** The typed payload of a tool event; absent for every other kind and for a payload with no tool name. */
    val tool: RunToolEvent? = null,
    /**
     * The typed payload of a `reasoning.available` event; absent for every other kind and for a
     * payload with no text.
     */
    val reasoning: RunReasoningEvent? = null,
    /**
     * The typed payload of a `subagent.start` or `subagent.complete` event; absent for every other
     * kind and for an event built without one.
     */
    val subagent: RunSubagentEvent? = null,
) {
    val delta: String?
        get() = text

    val content: String?
        get() = text
}
