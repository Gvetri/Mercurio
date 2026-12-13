package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.GatewayHistoryToolCall
import org.mercurio.client.feature.entry.domain.RunReasoningBlock
import org.mercurio.client.feature.entry.domain.RunReasoningBlockState
import org.mercurio.client.feature.entry.domain.RunSubagentRow
import org.mercurio.client.feature.entry.domain.RunToolRow
import org.mercurio.client.feature.entry.domain.RunToolRowState

/**
 * The tool call name a delegation is recorded under in the Gateway history.
 *
 * History names no subagent identity, so a delegation reaches the transcript only through the tool
 * call the Gateway recorded; the live capture shows that call as `delegate_task`. A history that
 * spells the name differently draws a tool row instead, so no step is lost and no label is invented.
 */
internal const val HISTORY_DELEGATION_TOOL_NAME = "delegate_task"

/** The prefix of a row key a history Message without a tool call id falls back to. */
internal const val HISTORY_ROW_KEY_PREFIX = "history"

/**
 * The transcript rows one history Message restores, in the order the Gateway recorded them: the
 * reasoning block of the turn first, then one row per tool call, with a delegation drawn as a
 * subagent row.
 *
 * History carries no duration, error, or result summary, so every restored row is settled and states
 * neither a duration nor a preview. A Message without the structured fields restores no row, which is
 * exactly the transcript the client drew before it read them.
 */
internal fun GatewayHistoryMessage.toTranscriptRowsUi(): List<TranscriptRowUi> {
    val reasoningRow =
        restoredReasoning()?.let { text ->
            RunReasoningBlock(text, RunReasoningBlockState.SETTLED)
                .toTranscriptRow(CHAT_REASONING_ROW_KEY_PREFIX + id)
        }
    return listOfNotNull(reasoningRow) +
        toolCalls.mapIndexed { index, call -> call.toTranscriptRowUi(restoredKey(call, index)) }
}

private fun GatewayHistoryMessage.restoredReasoning(): String? =
    reasoning?.takeIf(String::isNotBlank) ?: reasoningContent?.takeIf(String::isNotBlank)

private fun GatewayHistoryMessage.restoredKey(
    call: GatewayHistoryToolCall,
    index: Int,
): String = call.id?.takeIf(String::isNotBlank) ?: "$HISTORY_ROW_KEY_PREFIX:$id:$index"

private fun GatewayHistoryToolCall.toTranscriptRowUi(key: String): TranscriptRowUi =
    if (name.equals(HISTORY_DELEGATION_TOOL_NAME, ignoreCase = true)) {
        RunSubagentRow(key = key, state = RunToolRowState.SETTLED).toTranscriptRow()
    } else {
        RunToolRow(key = key, tool = name, state = RunToolRowState.SETTLED).toTranscriptRow()
    }
