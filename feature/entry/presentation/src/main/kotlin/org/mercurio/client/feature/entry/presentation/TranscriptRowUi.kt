package org.mercurio.client.feature.entry.presentation

import org.mercurio.client.feature.entry.domain.RunReasoningBlock
import org.mercurio.client.feature.entry.domain.RunReasoningBlockState
import org.mercurio.client.feature.entry.domain.RunSubagentRow
import org.mercurio.client.feature.entry.domain.RunToolRow
import org.mercurio.client.feature.entry.domain.RunToolRowState
import java.util.Locale

/** The state one transcript row draws. */
enum class TranscriptRowState {
    RUNNING,
    SETTLED,
    FAILED,
    ENDED_WITHOUT_RESULT,
}

/** The row-family variant one transcript row draws. */
enum class TranscriptRowKind {
    TOOL,
    REASONING,
    SUBAGENT,
}

/**
 * One row of the run-event row family as the transcript draws it: a state glyph, a label, the
 * state or duration meta, and the bounded preview the Gateway sent. The preview is capped at
 * [TRANSCRIPT_ROW_PREVIEW_CAP] characters, and [capNote] states that cap, because the client never
 * has the rest of the text and offers no invented "more".
 */
data class TranscriptRowUi(
    val key: String,
    val label: UiText,
    val meta: UiText,
    val state: TranscriptRowState,
    val kind: TranscriptRowKind = TranscriptRowKind.TOOL,
    val preview: String? = null,
    val capNote: UiText? = null,
)

/** The rendered characters one row preview keeps before it is capped. */
internal const val TRANSCRIPT_ROW_PREVIEW_CAP = 500

/** The stable key prefix the one reasoning block of a turn takes, so a repeated preview keeps it. */
internal const val CHAT_REASONING_ROW_KEY_PREFIX = "reasoning:"

internal fun RunToolRow.toTranscriptRow(): TranscriptRowUi =
    TranscriptRowUi(
        key = key,
        label = UiText.Value(tool),
        meta = metaText(),
        state = state.toTranscriptRowState(),
        preview = cappedPreview(),
        capNote =
            (preview ?: error)
                ?.takeIf { text -> text.length > TRANSCRIPT_ROW_PREVIEW_CAP }
                ?.let { UiText.Resource(R.string.chat_tool_row_cap, listOf(TRANSCRIPT_ROW_PREVIEW_CAP)) },
    )

internal fun RunReasoningBlock.toTranscriptRow(key: String): TranscriptRowUi =
    TranscriptRowUi(
        key = key,
        label = UiText.Resource(R.string.chat_reasoning_label),
        meta = state.metaText(),
        state = state.toTranscriptRowState(),
        kind = TranscriptRowKind.REASONING,
        preview = text.takeIf(String::isNotBlank),
    )

/**
 * One delegation as the transcript draws it: the agent label the event carried, or the design's
 * placeholder when it carried none. The preview is the bounded text the Gateway sent, so the row
 * states no cap it cannot honour.
 */
internal fun RunSubagentRow.toTranscriptRow(): TranscriptRowUi =
    TranscriptRowUi(
        key = key,
        label = label?.let(UiText::Value) ?: UiText.Resource(R.string.chat_subagent_row_label),
        meta = rowMetaText(state, durationSeconds),
        state = state.toTranscriptRowState(),
        kind = TranscriptRowKind.SUBAGENT,
        preview = preview,
    )

private fun RunToolRow.metaText(): UiText = rowMetaText(state, durationSeconds)

private fun rowMetaText(
    state: RunToolRowState,
    durationSeconds: Double?,
): UiText =
    when (state) {
        RunToolRowState.RUNNING -> UiText.Resource(R.string.chat_tool_row_running)
        RunToolRowState.SETTLED ->
            durationMeta(state, durationSeconds, UiText.Resource(R.string.chat_tool_row_settled))
        RunToolRowState.FAILED -> durationMeta(state, durationSeconds, UiText.Resource(R.string.chat_tool_row_failed))
        RunToolRowState.ENDED_WITHOUT_RESULT -> UiText.Resource(R.string.chat_tool_row_ended)
    }

private fun durationMeta(
    state: RunToolRowState,
    durationSeconds: Double?,
    absent: UiText,
): UiText =
    durationSeconds
        ?.takeIf { seconds -> seconds.isFinite() && seconds >= 0 }
        ?.let { seconds -> UiText.Resource(R.string.chat_tool_row_duration_format, listOf(durationText(seconds))) }
        ?.let { duration ->
            if (state == RunToolRowState.FAILED) {
                UiText.Resource(R.string.chat_tool_row_failed_with_duration, listOf(duration))
            } else {
                duration
            }
        }
        ?: absent

private fun durationText(seconds: Double): String = String.format(Locale.ROOT, "%.1f", seconds)

private fun RunToolRow.cappedPreview(): String? =
    (preview ?: error)?.let { text ->
        if (text.length > TRANSCRIPT_ROW_PREVIEW_CAP) {
            text.take(TRANSCRIPT_ROW_PREVIEW_CAP) + ELLIPSIS
        } else {
            text
        }
    }

private fun RunToolRowState.toTranscriptRowState(): TranscriptRowState =
    when (this) {
        RunToolRowState.RUNNING -> TranscriptRowState.RUNNING
        RunToolRowState.SETTLED -> TranscriptRowState.SETTLED
        RunToolRowState.FAILED -> TranscriptRowState.FAILED
        RunToolRowState.ENDED_WITHOUT_RESULT -> TranscriptRowState.ENDED_WITHOUT_RESULT
    }

private fun RunReasoningBlockState.metaText(): UiText =
    when (this) {
        RunReasoningBlockState.LIVE -> UiText.Resource(R.string.chat_reasoning_live)
        RunReasoningBlockState.SETTLED -> UiText.Resource(R.string.chat_reasoning_settled)
    }

private fun RunReasoningBlockState.toTranscriptRowState(): TranscriptRowState =
    when (this) {
        RunReasoningBlockState.LIVE -> TranscriptRowState.RUNNING
        RunReasoningBlockState.SETTLED -> TranscriptRowState.SETTLED
    }

private const val ELLIPSIS = "…"
