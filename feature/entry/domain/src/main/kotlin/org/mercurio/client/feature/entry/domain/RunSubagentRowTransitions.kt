package org.mercurio.client.feature.entry.domain

/** The subagent rows of one Run and the next per-Run sequence a row without a `subagent_id` takes. */
internal data class RunSubagentRows(
    val rows: List<RunSubagentRow> = emptyList(),
    val nextSequence: Int = 0,
)

/**
 * Applies one Run event to the subagent rows of that Run.
 *
 * `subagent.start` opens one row for the delegation, `subagent.complete` settles the same row with
 * its duration, and a Run that reached its end settles every row still open through the family's
 * one settlement path. A replayed event reconciles to the row its identity names: nothing is
 * appended twice, and a row that already settled is returned through the same list, so a later
 * tick changes no field.
 *
 * A payload without a `subagent_id` takes the next per-Run sequence. Such a row can recognize a
 * replay only while it is still open, because the sequence is the only identity the event carries.
 */
internal object RunSubagentRowTransitions {
    fun apply(
        current: RunSubagentRows,
        event: RunEvent,
        runEnded: Boolean,
    ): RunSubagentRows {
        val next =
            when (event.type) {
                RunEventType.SUBAGENT_STARTED -> opened(current, event.subagent)
                RunEventType.SUBAGENT_COMPLETED -> settled(current, event.subagent)
                RunEventType.STARTED,
                RunEventType.RUNNING,
                RunEventType.COMPLETING,
                RunEventType.MESSAGE_DELTA,
                RunEventType.TEXT_DELTA,
                RunEventType.COMPLETED,
                RunEventType.SUCCEEDED,
                RunEventType.FAILED,
                RunEventType.INTERRUPTED,
                RunEventType.CANCELLED,
                RunEventType.APPROVAL_REQUEST,
                RunEventType.CLARIFY_REQUEST,
                RunEventType.STEERED,
                RunEventType.TOOL_STARTED,
                RunEventType.TOOL_COMPLETED,
                RunEventType.REASONING_AVAILABLE,
                -> current
            }
        return if (runEnded) settleOpen(next) else next
    }

    fun settleOpen(current: RunSubagentRows): RunSubagentRows {
        val rows =
            RunEventRowSettlement.settleOpen(
                current.rows,
                { row -> row.state == RunToolRowState.RUNNING },
                RunSubagentRow::asEndedWithoutResult,
            )
        return if (rows === current.rows) current else current.copy(rows = rows)
    }

    private fun opened(
        current: RunSubagentRows,
        payload: RunSubagentEvent?,
    ): RunSubagentRows {
        if (payload == null) return current
        val identity = payload.subagentId
        return when {
            identity != null && current.rows.any { row -> row.key == identity } -> current
            identity != null -> current.appended(identity, payload)
            current.rows.any { row -> row.isReplayOf(payload) } -> current
            else -> current.appended("$SEQUENCE_PREFIX${current.nextSequence}", payload)
        }
    }

    private fun settled(
        current: RunSubagentRows,
        payload: RunSubagentEvent?,
    ): RunSubagentRows {
        if (payload == null) return current
        val index = current.settledTarget(payload)
        val target = index?.let { position -> current.rows[position] }
        return when {
            index == null ->
                current.appended(
                    payload.subagentId ?: "$SEQUENCE_PREFIX${current.nextSequence}",
                    payload,
                    settled = true,
                )
            target == null || target.state.isSettled() -> current
            else -> current.copy(rows = current.rows.replaced(index, target.settledBy(payload)))
        }
    }

    private fun RunSubagentRows.settledTarget(payload: RunSubagentEvent): Int? {
        val running = rows.indexOfLast { row -> row.state == RunToolRowState.RUNNING && row.label == payload.label }
        val resolved =
            rows.indexOfLast { row ->
                row.label == payload.label &&
                    row.preview == payload.preview &&
                    row.durationSeconds == payload.durationSeconds &&
                    row.state.isSettled()
            }
        return when {
            payload.subagentId != null -> rows.indexOfLast { row -> row.key == payload.subagentId }
            running >= 0 -> running
            else -> resolved.takeIf { position -> position >= 0 }
        }
    }

    private fun RunSubagentRows.appended(
        key: String,
        payload: RunSubagentEvent,
        settled: Boolean = false,
    ): RunSubagentRows =
        copy(
            rows = rows + payload.row(key, settled),
            nextSequence = if (key.startsWith(SEQUENCE_PREFIX)) nextSequence + 1 else nextSequence,
        )
}

private fun RunToolRowState.isSettled(): Boolean = this == RunToolRowState.SETTLED || this == RunToolRowState.FAILED

private fun RunSubagentRow.isReplayOf(payload: RunSubagentEvent): Boolean =
    key.startsWith(SEQUENCE_PREFIX) &&
        label == payload.label &&
        preview == payload.preview &&
        state == RunToolRowState.RUNNING

private fun RunSubagentRow.asEndedWithoutResult(): RunSubagentRow =
    if (state == RunToolRowState.RUNNING) copy(state = RunToolRowState.ENDED_WITHOUT_RESULT) else this

private fun RunSubagentRow.settledBy(payload: RunSubagentEvent): RunSubagentRow =
    copy(
        state = RunToolRowState.SETTLED,
        label = payload.label ?: label,
        preview = payload.preview ?: preview,
        durationSeconds = payload.durationSeconds,
    )

private fun RunSubagentEvent.row(
    key: String,
    settled: Boolean,
): RunSubagentRow =
    RunSubagentRow(
        key = key,
        label = label,
        state = if (settled) RunToolRowState.SETTLED else RunToolRowState.RUNNING,
        preview = preview,
        durationSeconds = durationSeconds,
    )

private fun List<RunSubagentRow>.replaced(
    index: Int,
    row: RunSubagentRow,
): List<RunSubagentRow> = mapIndexed { position, existing -> if (position == index) row else existing }

private const val SEQUENCE_PREFIX = "subagent-row:"
