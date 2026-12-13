package org.mercurio.client.fixture.journey

/** One pinned Run SSE payload: `{"event": <type>, "run_id": ..., ...}`. */
data class JourneyRunEvent(
    val type: String,
    val delta: String? = null,
    val tool: String? = null,
    val preview: String? = null,
    val toolCallId: String? = null,
    val durationSeconds: Double? = null,
    val error: String? = null,
    val text: String? = null,
)
