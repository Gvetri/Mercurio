package org.mercurio.client.feature.entry.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.GatewayHistoryMessage
import org.mercurio.client.feature.entry.domain.GatewayHistoryToolCall

class HistoryTranscriptRowsTest {
    @Test
    fun an_assistant_history_message_restores_its_reasoning_above_its_tool_rows() {
        val message =
            assistantMessage(
                reasoning = "Checked the parser.",
                calls = listOf(call("call-1", "read_file"), call("call-2", "terminal")),
            ).toSessionMessageUiState()

        assertEquals(
            listOf(TranscriptRowKind.REASONING, TranscriptRowKind.TOOL, TranscriptRowKind.TOOL),
            message.transcriptRows.map(TranscriptRowUi::kind),
        )
        assertEquals(
            listOf("reasoning:message-7", "call-1", "call-2"),
            message.transcriptRows.map(TranscriptRowUi::key),
        )
        assertEquals(
            listOf(UiText.Value("read_file"), UiText.Value("terminal")),
            message.transcriptRows.drop(1).map(TranscriptRowUi::label),
        )
        assertEquals("Checked the parser.", message.transcriptRows.first().preview)
    }

    @Test
    fun a_restored_row_states_that_it_settled_and_invents_no_duration_or_preview() {
        val row =
            assistantMessage(calls = listOf(call("call-1", "read_file")))
                .toSessionMessageUiState()
                .transcriptRows
                .single()

        assertEquals(TranscriptRowState.SETTLED, row.state)
        assertEquals(UiText.Resource(R.string.chat_tool_row_settled), row.meta)
        assertEquals(UiText.Value("read_file"), row.label)
        assertNull(row.preview)
        assertNull(row.capNote)
    }

    @Test
    fun the_reasoning_content_field_restores_the_block_when_reasoning_is_absent() {
        val row =
            assistantMessage(reasoningContent = "Checked the second field.")
                .toSessionMessageUiState()
                .transcriptRows
                .single()

        assertEquals(TranscriptRowKind.REASONING, row.kind)
        assertEquals("Checked the second field.", row.preview)
        assertEquals(TranscriptRowState.SETTLED, row.state)
    }

    @Test
    fun a_blank_reasoning_pair_restores_no_reasoning_row() {
        val message = assistantMessage(reasoning = "   ", reasoningContent = "").toSessionMessageUiState()

        assertTrue(message.transcriptRows.isEmpty())
    }

    @Test
    fun a_tool_call_without_an_id_takes_a_per_message_key_that_two_messages_do_not_share() {
        val first =
            assistantMessage(id = "message-7", calls = listOf(call(null, "read_file")))
                .toSessionMessageUiState()
                .transcriptRows
                .single()
        val second =
            assistantMessage(id = "message-8", calls = listOf(call(null, "read_file")))
                .toSessionMessageUiState()
                .transcriptRows
                .single()

        assertEquals("history:message-7:0", first.key)
        assertEquals("history:message-8:0", second.key)
    }

    @Test
    fun a_delegation_call_restores_a_subagent_row_with_the_placeholder_label() {
        val row =
            assistantMessage(calls = listOf(call("call-9", "delegate_task")))
                .toSessionMessageUiState()
                .transcriptRows
                .single()

        assertEquals(TranscriptRowKind.SUBAGENT, row.kind)
        assertEquals("call-9", row.key)
        assertEquals(UiText.Resource(R.string.chat_subagent_row_label), row.label)
        assertEquals(TranscriptRowState.SETTLED, row.state)
    }

    @Test
    fun a_history_message_without_the_structured_fields_restores_no_row() {
        val message = GatewayHistoryMessage(id = "message-1", role = "assistant", content = "Answer")

        assertTrue(message.toSessionMessageUiState().transcriptRows.isEmpty())
    }

    @Test
    fun a_hidden_tool_message_restores_no_row_and_composes_no_transcript_card() {
        val hidden =
            GatewayHistoryMessage(
                id = "message-8",
                role = "tool",
                content = "exit code 0",
                toolName = "terminal",
                toolCallId = "call-1",
            )
        val message = hidden.toSessionMessageUiState()

        assertTrue(message.transcriptRows.isEmpty())
        assertTrue(chatRow(message, showTranscriptRows = true).transcriptRows.isEmpty())
        assertTrue(chatTranscriptItems(listOf(message)).isEmpty())
        assertEquals("exit code 0", message.content)
    }

    @Test
    fun the_capability_gate_hides_every_restored_row_the_gateway_did_not_advertise() {
        val message =
            assistantMessage(reasoning = "Checked the parser.", calls = listOf(call("call-1", "read_file")))
                .toSessionMessageUiState()

        assertTrue(chatRow(message).transcriptRows.isEmpty())
        assertEquals(
            listOf(TranscriptRowKind.TOOL),
            chatRow(message, showTranscriptRows = true).transcriptRows.map(TranscriptRowUi::kind),
        )
        assertEquals(
            listOf(TranscriptRowKind.REASONING),
            chatRow(message, showReasoning = true).transcriptRows.map(TranscriptRowUi::kind),
        )
        assertEquals(2, chatRow(message, showTranscriptRows = true, showReasoning = true).transcriptRows.size)
    }

    private fun assistantMessage(
        id: String = "message-7",
        reasoning: String? = null,
        reasoningContent: String? = null,
        calls: List<GatewayHistoryToolCall> = emptyList(),
    ): GatewayHistoryMessage =
        GatewayHistoryMessage(
            id = id,
            role = "assistant",
            content = "Answer",
            timestamp = "1788897600.0",
            reasoning = reasoning,
            reasoningContent = reasoningContent,
            toolCalls = calls,
        )

    private fun call(
        id: String?,
        name: String,
    ): GatewayHistoryToolCall = GatewayHistoryToolCall(id = id, name = name)
}
