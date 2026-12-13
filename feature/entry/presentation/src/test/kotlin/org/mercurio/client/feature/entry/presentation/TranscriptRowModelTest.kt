package org.mercurio.client.feature.entry.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunObservationState
import org.mercurio.client.feature.entry.domain.RunPresentationState
import org.mercurio.client.feature.entry.domain.RunReasoningBlock
import org.mercurio.client.feature.entry.domain.RunReasoningBlockState
import org.mercurio.client.feature.entry.domain.RunSubagentRow
import org.mercurio.client.feature.entry.domain.RunToolRow
import org.mercurio.client.feature.entry.domain.RunToolRowState
import org.mercurio.client.feature.entry.domain.SessionId

class TranscriptRowModelTest {
    @Test
    fun a_running_tool_row_keeps_its_name_key_and_preview() {
        val row = RunToolRow("call-1", "shell", preview = "make test").toTranscriptRow()

        assertEquals("call-1", row.key)
        assertEquals(UiText.Value("shell"), row.label)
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
    fun a_live_reasoning_block_renders_one_labelled_control_with_its_preview() {
        val row =
            RunReasoningBlock("Checking the transcript baseline.", RunReasoningBlockState.LIVE)
                .toTranscriptRow("reasoning:run-1")

        assertEquals("reasoning:run-1", row.key)
        assertEquals(TranscriptRowKind.REASONING, row.kind)
        assertEquals(UiText.Resource(R.string.chat_reasoning_label), row.label)
        assertEquals(UiText.Resource(R.string.chat_reasoning_live), row.meta)
        assertEquals(TranscriptRowState.RUNNING, row.state)
        assertEquals("Checking the transcript baseline.", row.preview)
        assertNull(row.capNote)
    }

    @Test
    fun a_settled_reasoning_block_states_that_it_settled() {
        val row =
            RunReasoningBlock("Checking the transcript baseline.", RunReasoningBlockState.SETTLED)
                .toTranscriptRow("reasoning:run-1")

        assertEquals(UiText.Resource(R.string.chat_reasoning_settled), row.meta)
        assertEquals(TranscriptRowState.SETTLED, row.state)
    }

    @Test
    fun a_reasoning_block_keeps_the_bounded_preview_whole_and_states_no_tool_cap() {
        val text = "a".repeat(TRANSCRIPT_ROW_PREVIEW_CAP + 120)
        val row = RunReasoningBlock(text).toTranscriptRow("reasoning:run-1")

        assertEquals(text, row.preview)
        assertNull(row.capNote)
    }

    @Test
    fun the_reasoning_gate_drops_the_block_before_any_row_is_built() {
        val message =
            SessionMessageUiState(
                id = "active-response:run-1",
                role = "assistant",
                content = "Answer",
                transcriptRows = listOf(RunReasoningBlock("Preview.").toTranscriptRow("reasoning:run-1")),
            )

        assertTrue(chatRow(message, showReasoning = false).transcriptRows.isEmpty())
        assertEquals(1, chatRow(message, showReasoning = true).transcriptRows.size)
        assertTrue(chatRow(message, showTranscriptRows = true).transcriptRows.isEmpty())
    }

    @Test
    fun the_reasoning_block_leads_the_row_list_above_the_tool_rows() {
        val run = Run(RunId("run-1"), SessionId("session-1"), "running")
        val message =
            RunObservationState(
                run = run,
                state = RunPresentationState.RUNNING,
                toolRows = listOf(RunToolRow("call-1", "shell", RunToolRowState.SETTLED, durationSeconds = 0.4)),
                reasoningBlock = RunReasoningBlock("Preview."),
            ).toSessionMessageUiState()

        assertEquals(
            listOf(TranscriptRowKind.REASONING, TranscriptRowKind.TOOL),
            message.transcriptRows.map(TranscriptRowUi::kind),
        )
        assertEquals("reasoning:run-1", message.transcriptRows.first().key)
        assertEquals("call-1", message.transcriptRows.last().key)
    }

    @Test
    fun a_turn_without_a_reasoning_block_carries_no_reasoning_row() {
        val run = Run(RunId("run-1"), SessionId("session-1"), "running")
        val message = RunObservationState(run = run, state = RunPresentationState.RUNNING).toSessionMessageUiState()

        assertTrue(message.transcriptRows.isEmpty())
    }

    @Test
    fun a_running_subagent_row_keeps_its_label_and_preview() {
        val row = RunSubagentRow("sub-1", "researcher", preview = "Scan the parser tree.").toTranscriptRow()

        assertEquals("sub-1", row.key)
        assertEquals(TranscriptRowKind.SUBAGENT, row.kind)
        assertEquals(UiText.Value("researcher"), row.label)
        assertEquals(UiText.Resource(R.string.chat_tool_row_running), row.meta)
        assertEquals(TranscriptRowState.RUNNING, row.state)
        assertEquals("Scan the parser tree.", row.preview)
        assertNull(row.capNote)
    }

    @Test
    fun a_subagent_row_without_a_label_renders_the_placeholder() {
        val row = RunSubagentRow("sub-1", label = null, preview = "Scan the parser tree.").toTranscriptRow()

        assertEquals(UiText.Resource(R.string.chat_subagent_row_label), row.label)
        assertEquals(TranscriptRowKind.SUBAGENT, row.kind)
    }

    @Test
    fun a_settled_subagent_row_states_its_duration() {
        val row =
            RunSubagentRow("sub-1", "researcher", RunToolRowState.SETTLED, durationSeconds = 3.4).toTranscriptRow()

        assertEquals(TranscriptRowState.SETTLED, row.state)
        assertEquals(UiText.Resource(R.string.chat_tool_row_duration_format, listOf("3.4")), row.meta)
    }

    @Test
    fun a_settled_subagent_row_without_a_duration_invents_none() {
        val row = RunSubagentRow("sub-1", "researcher", RunToolRowState.SETTLED).toTranscriptRow()

        assertEquals(UiText.Resource(R.string.chat_tool_row_settled), row.meta)
    }

    @Test
    fun a_subagent_row_the_run_ended_under_states_that_it_ended_without_a_result() {
        val row = RunSubagentRow("sub-1", "researcher", RunToolRowState.ENDED_WITHOUT_RESULT).toTranscriptRow()

        assertEquals(TranscriptRowState.ENDED_WITHOUT_RESULT, row.state)
        assertEquals(UiText.Resource(R.string.chat_tool_row_ended), row.meta)
    }

    @Test
    fun a_subagent_preview_is_kept_whole_and_states_no_tool_cap() {
        val text = "a".repeat(TRANSCRIPT_ROW_PREVIEW_CAP + 120)
        val row = RunSubagentRow("sub-1", "researcher", preview = text).toTranscriptRow()

        assertEquals(text, row.preview)
        assertNull(row.capNote)
    }

    @Test
    fun the_capability_gate_drops_the_subagent_rows_too() {
        val message =
            SessionMessageUiState(
                id = "active-response:run-1",
                role = "assistant",
                content = "Answer",
                transcriptRows = listOf(RunSubagentRow("sub-1", "researcher").toTranscriptRow()),
            )

        assertTrue(chatRow(message, showTranscriptRows = false).transcriptRows.isEmpty())
        assertEquals(1, chatRow(message, showTranscriptRows = true).transcriptRows.size)
        assertTrue(chatRow(message, showReasoning = true).transcriptRows.isEmpty())
    }

    @Test
    fun the_subagent_rows_follow_the_tool_rows_of_the_turn() {
        val run = Run(RunId("run-1"), SessionId("session-1"), "running")
        val message =
            RunObservationState(
                run = run,
                state = RunPresentationState.RUNNING,
                toolRows = listOf(RunToolRow("call-1", "shell")),
                subagentRows = listOf(RunSubagentRow("sub-1", "researcher"), RunSubagentRow("sub-2", "shell")),
            ).toSessionMessageUiState()

        assertEquals(
            listOf(TranscriptRowKind.TOOL, TranscriptRowKind.SUBAGENT, TranscriptRowKind.SUBAGENT),
            message.transcriptRows.map(TranscriptRowUi::kind),
        )
        assertEquals(listOf("call-1", "sub-1", "sub-2"), message.transcriptRows.map(TranscriptRowUi::key))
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
