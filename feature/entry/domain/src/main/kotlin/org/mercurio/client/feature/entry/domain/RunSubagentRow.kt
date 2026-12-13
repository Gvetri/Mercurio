package org.mercurio.client.feature.entry.domain

/**
 * One subagent row of a live Run, keyed for stable identity inside that Run.
 *
 * The key is the event's `subagent_id` when it carries one, and the per-Run sequence otherwise, so
 * a replayed event reconciles to the same row instead of adding a second one. A delegation the Run
 * ended under settles as [RunToolRowState.ENDED_WITHOUT_RESULT] with no duration.
 */
data class RunSubagentRow(
    val key: String,
    val label: String? = null,
    val state: RunToolRowState = RunToolRowState.RUNNING,
    val preview: String? = null,
    val durationSeconds: Double? = null,
)
