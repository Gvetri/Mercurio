package org.mercurio.client.feature.entry.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.RunToolRow
import org.mercurio.client.feature.entry.domain.RunToolRowState

class TranscriptRowModelTest {
    @Test
    fun a_running_tool_row_keeps_its_name_key_and_preview() {
        val row = RunToolRow("call-1", "shell", preview = "make test").toTranscriptRow()

        assertEquals("call-1", row.key)
        assertEquals("shell", row.label)
        assertEquals(TranscriptRowState.RUNNING, row.state)
        assertEquals("make test", row.preview)
        assertEquals(UiText.Resource(R.string.chat_tool_row_running), row.meta)
        assertNull(row.capNote)
    }

    @Test
    fun a_settled_row_states_its_duration_to_one_decimal() {
        val row = RunToolRow("call-1", "grep", RunToolRowState.SETTLED, durationSeconds = 0.4).toTranscriptRow()

        assertEquals(TranscriptRowState.SETTLED, row.state)
        assertEquals(
            UiText.Resource(R.string.chat_tool_row_duration_format, listOf("0.4")),
            row.meta,
        )
    }

    @Test
    fun a_failed_row_states_the_failure_and_then_its_duration() {
        val row =
            RunToolRow("call-1", "web_fetch", RunToolRowState.FAILED, durationSeconds = 0.9, error = "502")
                .toTranscriptRow()

        assertEquals(TranscriptRowState.FAILED, row.state)
        assertEquals(
            UiText.Resource(
                R.string.chat_tool_row_failed_with_duration,
                listOf(UiText.Resource(R.string.chat_tool_row_duration_format, listOf("0.9"))),
            ),
            row.meta,
        )
    }

    @Test
    fun a_failure_without_a_duration_states_the_failure_alone() {
        val row = RunToolRow("call-1", "web_fetch", RunToolRowState.FAILED, error = "502").toTranscriptRow()

        assertEquals(UiText.Resource(R.string.chat_tool_row_failed), row.meta)
    }

    @Test
    fun a_settled_row_without_a_duration_invents_none() {
        val row = RunToolRow("call-1", "grep", RunToolRowState.SETTLED).toTranscriptRow()

        assertEquals(UiText.Resource(R.string.chat_tool_row_settled), row.meta)
    }

    @Test
    fun an_ended_row_states_that_it_ended_without_a_result() {
        val row = RunToolRow("call-1", "shell", RunToolRowState.ENDED_WITHOUT_RESULT).toTranscriptRow()

        assertEquals(TranscriptRowState.ENDED_WITHOUT_RESULT, row.state)
        assertEquals(UiText.Resource(R.string.chat_tool_row_ended), row.meta)
        assertNull(row.preview)
    }

    @Test
    fun a_preview_past_the_cap_is_cut_at_five_hundred_characters_and_states_the_cap() {
        val row = RunToolRow("call-1", "grep", RunToolRowState.SETTLED, preview = "a".repeat(600)).toTranscriptRow()

        val preview = requireNotNull(row.preview)
        assertEquals(TRANSCRIPT_ROW_PREVIEW_CAP + 1, preview.length)
        assertTrue(preview.endsWith("…"))
        assertEquals(
            UiText.Resource(R.string.chat_tool_row_cap, listOf(TRANSCRIPT_ROW_PREVIEW_CAP)),
            row.capNote,
        )
    }

    @Test
    fun a_preview_exactly_at_the_cap_is_kept_whole_without_a_cap_note() {
        val row =
            RunToolRow("call-1", "grep", RunToolRowState.SETTLED, preview = "a".repeat(TRANSCRIPT_ROW_PREVIEW_CAP))
                .toTranscriptRow()

        assertEquals(TRANSCRIPT_ROW_PREVIEW_CAP, requireNotNull(row.preview).length)
        assertNull(row.capNote)
    }

    @Test
    fun the_capability_gate_drops_the_rows_before_any_row_is_built() {
        val message =
            SessionMessageUiState(
                id = "active-response:run-1",
                role = "assistant",
                content = "Answer",
                transcriptRows = listOf(RunToolRow("call-1", "shell").toTranscriptRow()),
            )

        assertTrue(chatRow(message, showTranscriptRows = false).transcriptRows.isEmpty())
        assertEquals(1, chatRow(message, showTranscriptRows = true).transcriptRows.size)
        assertTrue(chatTranscriptItems(listOf(message), showTranscriptRows = false).isNotEmpty())
        val gated =
            chatTranscriptItems(
                listOf(message),
                showTranscriptRows = false,
            ).filterIsInstance<ChatTranscriptItem.Message>()
        assertTrue(gated.single().row.transcriptRows.isEmpty())
    }
}
