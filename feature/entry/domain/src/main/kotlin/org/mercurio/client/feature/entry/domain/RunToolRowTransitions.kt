package org.mercurio.client.feature.entry.domain

/** The rows of one Run and the next per-Run sequence a row without a `tool_call_id` takes. */
internal data class RunToolRows(
    val rows: List<RunToolRow> = emptyList(),
    val nextSequence: Int = 0,
)

/**
 * Applies one Run event to the tool rows of that Run.
 *
 * `tool.started` opens a row, `tool.completed` settles the same row with its duration and error,
 * and a Run that reached its end settles every row still open as ended without a result. A
 * replayed event reconciles to the row its identity names: nothing is appended twice, and a row
 * that already settled is returned through the same list, so a later tick changes no field.
 *
 * A payload without a `tool_call_id` takes the next per-Run sequence. Such a row can recognize a
 * replay only while it is still open, because the sequence is the only identity the event carries.
 */
internal object RunToolRowTransitions {
    fun apply(
        current: RunToolRows,
        event: RunEvent,
        runEnded: Boolean,
    ): RunToolRows {
        val next =
            when (event.type) {
                RunEventType.TOOL_STARTED -> opened(current, event.tool)
                RunEventType.TOOL_COMPLETED -> settled(current, event.tool)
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
                RunEventType.SUBAGENT_STARTED,
                RunEventType.SUBAGENT_COMPLETED,
                -> current
            }
        return if (runEnded) settleOpen(next) else next
    }

    fun settleOpen(current: RunToolRows): RunToolRows {
        val rows =
            RunEventRowSettlement.settleOpen(
                current.rows,
                { row -> row.state == RunToolRowState.RUNNING },
                RunToolRow::endedWithoutResult,
            )
        return if (rows === current.rows) current else current.copy(rows = rows)
    }

    private fun opened(
        current: RunToolRows,
        payload: RunToolEvent?,
    ): RunToolRows {
        if (payload == null) return current
        val identity = payload.toolCallId
        return when {
            identity != null && current.rows.any { row -> row.key == identity } -> current
            identity != null -> current.appended(identity, payload)
            current.rows.any { row -> row.isReplayOf(payload) } -> current
            else -> current.appended("$SEQUENCE_PREFIX${current.nextSequence}", payload)
        }
    }

    private fun settled(
        current: RunToolRows,
        payload: RunToolEvent?,
    ): RunToolRows {
        if (payload == null) return current
        val key = payload.toolCallId ?: "$SEQUENCE_PREFIX${current.nextSequence}"
        val index = current.settledTarget(payload)
        val target = index?.let { position -> current.rows[position] }
        return when {
            index == null -> current.appended(key, payload, settled = true)
            target == null || target.state.isSettled() -> current
            else -> current.copy(rows = current.rows.replaced(index, target.settledBy(payload)))
        }
    }

    private fun RunToolRows.settledTarget(payload: RunToolEvent): Int? {
        val running = rows.indexOfLast { row -> row.tool == payload.tool && row.state == RunToolRowState.RUNNING }
        val resolved =
            rows.indexOfLast { row ->
                row.tool == payload.tool &&
                    row.preview == payload.preview &&
                    row.durationSeconds == payload.durationSeconds &&
                    row.state.isSettled()
            }
        return when {
            payload.toolCallId != null -> rows.indexOfLast { row -> row.key == payload.toolCallId }
            running >= 0 -> running
            else -> resolved.takeIf { position -> position >= 0 }
        }
    }

    private fun RunToolRows.appended(
        key: String,
        payload: RunToolEvent,
        settled: Boolean = false,
    ): RunToolRows =
        copy(
            rows = rows + payload.row(key, settled),
            nextSequence = if (key.startsWith(SEQUENCE_PREFIX)) nextSequence + 1 else nextSequence,
        )
}

private fun RunToolRowState.isSettled(): Boolean = this == RunToolRowState.SETTLED || this == RunToolRowState.FAILED

private fun RunToolRow.isReplayOf(payload: RunToolEvent): Boolean =
    key.startsWith(SEQUENCE_PREFIX) &&
        tool == payload.tool &&
        preview == payload.preview &&
        state == RunToolRowState.RUNNING

private fun RunToolRow.endedWithoutResult(): RunToolRow =
    if (state == RunToolRowState.RUNNING) copy(state = RunToolRowState.ENDED_WITHOUT_RESULT) else this

private fun RunToolRow.settledBy(payload: RunToolEvent): RunToolRow =
    copy(
        state = if (payload.error == null) RunToolRowState.SETTLED else RunToolRowState.FAILED,
        preview = payload.preview ?: preview,
        durationSeconds = payload.durationSeconds,
        error = payload.error,
    )

private fun RunToolEvent.row(
    key: String,
    settled: Boolean,
): RunToolRow =
    RunToolRow(
        key = key,
        tool = tool,
        state =
            when {
                !settled -> RunToolRowState.RUNNING
                error == null -> RunToolRowState.SETTLED
                else -> RunToolRowState.FAILED
            },
        preview = preview,
        durationSeconds = durationSeconds,
        error = error,
    )

private fun List<RunToolRow>.replaced(
    index: Int,
    row: RunToolRow,
): List<RunToolRow> = mapIndexed { position, existing -> if (position == index) row else existing }

private const val SEQUENCE_PREFIX = "tool-row:"
