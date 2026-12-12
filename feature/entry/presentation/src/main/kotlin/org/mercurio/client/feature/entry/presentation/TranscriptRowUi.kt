package org.mercurio.client.feature.entry.presentation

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

/**
 * One row of the run-event row family as the transcript draws it: a state glyph, a label, the
 * state or duration meta, and the bounded preview the Gateway sent. The preview is capped at
 * [TRANSCRIPT_ROW_PREVIEW_CAP] characters, and [capNote] states that cap, because the client never
 * has the rest of the text and offers no invented "more".
 */
data class TranscriptRowUi(
    val key: String,
    val label: String,
    val meta: UiText,
    val state: TranscriptRowState,
    val preview: String? = null,
    val capNote: UiText? = null,
)

/** The rendered characters one row preview keeps before it is capped. */
internal const val TRANSCRIPT_ROW_PREVIEW_CAP = 500

internal fun RunToolRow.toTranscriptRow(): TranscriptRowUi =
    TranscriptRowUi(
        key = key,
        label = tool,
        meta = metaText(),
        state = state.toTranscriptRowState(),
        preview = cappedPreview(),
        capNote =
            (preview ?: error)
                ?.takeIf { text -> text.length > TRANSCRIPT_ROW_PREVIEW_CAP }
                ?.let { UiText.Resource(R.string.chat_tool_row_cap, listOf(TRANSCRIPT_ROW_PREVIEW_CAP)) },
    )

private fun RunToolRow.metaText(): UiText =
    when (state) {
        RunToolRowState.RUNNING -> UiText.Resource(R.string.chat_tool_row_running)
        RunToolRowState.SETTLED -> durationMeta(UiText.Resource(R.string.chat_tool_row_settled))
        RunToolRowState.FAILED -> durationMeta(UiText.Resource(R.string.chat_tool_row_failed))
        RunToolRowState.ENDED_WITHOUT_RESULT -> UiText.Resource(R.string.chat_tool_row_ended)
    }

private fun RunToolRow.durationMeta(absent: UiText): UiText =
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

private const val ELLIPSIS = "…"
