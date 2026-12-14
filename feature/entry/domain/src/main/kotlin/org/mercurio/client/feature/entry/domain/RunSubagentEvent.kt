package org.mercurio.client.feature.entry.domain

/**
 * The typed payload of a `subagent.start` or `subagent.complete` event.
 *
 * [preview] is the bounded summary the Gateway sends, never the child's full output. [label] is the
 * agent label the event carries, and [subagentId] is the child's stable identity when the Gateway
 * names one, so a replayed event reconciles to the same row. [durationSeconds] is the wire duration
 * `subagent.complete` states; an absent field reads as absent and the row invents no value for it.
 *
 * On the wire the Gateway sends the preview under `preview` (the in-process relay spells it
 * `text`), the label under `model`, the child's identity under `subagent_id`, and the duration
 * under `duration_seconds`.
 */
data class RunSubagentEvent(
    val label: String? = null,
    val preview: String? = null,
    val durationSeconds: Double? = null,
    val subagentId: String? = null,
)
