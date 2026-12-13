package org.mercurio.client.feature.entry.domain

/** The state one row of the run-event row family draws. */
enum class RunToolRowState {
    RUNNING,
    SETTLED,
    FAILED,
    ENDED_WITHOUT_RESULT,
}

/**
 * One tool row of a live Run, keyed for stable identity inside that Run.
 *
 * The key is the event's `tool_call_id` when it carries one, and the per-Run sequence otherwise,
 * so a replayed event reconciles to the same row instead of adding a second one. A row the Run
 * ended under settles as [RunToolRowState.ENDED_WITHOUT_RESULT] with no duration.
 */
data class RunToolRow(
    val key: String,
    val tool: String,
    val state: RunToolRowState = RunToolRowState.RUNNING,
    val preview: String? = null,
    val durationSeconds: Double? = null,
    val error: String? = null,
)
