package org.mercurio.client.feature.entry.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunEvent
import org.mercurio.client.feature.entry.domain.RunEventType
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunObservationState
import org.mercurio.client.feature.entry.domain.RunPresentationState
import org.mercurio.client.feature.entry.domain.RunReasoningBlockState
import org.mercurio.client.feature.entry.domain.RunToolRowState
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.fixture.PinnedFixtureDescriptor
import org.mercurio.client.fixture.contract.ContractFixtureParser
import org.mercurio.client.fixture.contract.ContractSseFixture
import java.io.File

class GatewayTranscriptContractFixtureTest {
    private val repositoryRoot =
        File(
            requireNotNull(System.getProperty("fixture.repositoryRoot")) {
                "fixture.repositoryRoot must identify the repository root"
            },
        )
    private val contractsRoot = repositoryRoot.resolve("fixtures/mercurio/contracts")
    private val descriptor: PinnedFixtureDescriptor
        get() = PinnedFixtureDescriptor.load(repositoryRoot.resolve("fixtures/mercurio/pinned-fixture.properties"))

    @Test
    fun every_recorded_transcript_fixture_opens_with_the_pinned_provenance_frame() {
        listOf(TRANSCRIPT, TERMINAL_OPEN_ROW, SUBAGENT_CHILD_STATUS).forEach { path ->
            val fixture = parseSse(path)

            assertEquals(descriptor.provenanceValue, fixture.provenanceValue)
            assertEquals("fixture.metadata", fixture.events.first().eventType)
            assertEquals(
                listOf(descriptor.provenanceField),
                fixture.events.first().data.keys.filter { key -> key == "hermes_revision" },
            )
            assertTrue(fixture.events.drop(1).all { it.data.getValue("run_id").toString() == "\"$RUN_ID\"" })
        }
    }

    @Test
    fun the_recorded_transcript_fixture_writes_the_four_event_shapes_once() {
        val fixture = parseSse(TRANSCRIPT)

        assertEquals(
            listOf(
                "fixture.metadata",
                "tool.started",
                "tool.completed",
                "tool.started",
                "tool.completed",
                "reasoning.available",
                "reasoning.available",
                "tool.started",
                "tool.completed",
                "subagent.start",
                "subagent.complete",
                "tool.started",
                "tool.completed",
                "run.completed",
            ),
            fixture.events.map { it.eventType },
        )
        assertEquals(
            setOf("event", "run_id", "tool", "preview", "tool_call_id"),
            fixture.events[1].data.keys,
        )
        assertEquals(
            setOf("event", "run_id", "tool", "duration", "error", "tool_call_id", "preview"),
            fixture.events[2].data.keys,
        )
        assertEquals(setOf("event", "run_id", "tool", "preview"), fixture.events[3].data.keys)
        assertEquals(
            setOf("event", "run_id", "tool", "duration", "error", "preview"),
            fixture.events[4].data.keys,
        )
        assertEquals(setOf("event", "run_id", "text"), fixture.events[5].data.keys)
        assertEquals(setOf("event", "run_id", "text"), fixture.events[6].data.keys)
        assertEquals(setOf("event", "run_id", "preview", "model", "subagent_id"), fixture.events[9].data.keys)
        assertEquals(
            setOf("event", "run_id", "preview", "model", "subagent_id", "duration_seconds"),
            fixture.events[10].data.keys,
        )
        assertEquals(setOf("event", "run_id", "tool", "preview"), fixture.events[11].data.keys)
        assertEquals(
            setOf("event", "run_id", "tool", "duration", "error"),
            fixture.events[12].data.keys,
        )
    }

    @Test
    fun the_recorded_transcript_fixture_drives_the_production_parser_and_reducers() {
        val state = observe(TRANSCRIPT)

        assertEquals(RunPresentationState.SUCCEEDED, state.state)
        assertFalse(state.isStreaming)
        assertEquals(
            listOf("call-1", "tool-row:0", "call-3", "tool-row:1"),
            state.toolRows.map { it.key },
        )
        assertEquals(
            listOf("read_file", "terminal", "web_fetch", "web_fetch"),
            state.toolRows.map { it.tool },
        )
        assertEquals(
            listOf(
                RunToolRowState.SETTLED,
                RunToolRowState.FAILED,
                RunToolRowState.SETTLED,
                RunToolRowState.FAILED,
            ),
            state.toolRows.map { it.state },
        )
        assertEquals(0.25, requireNotNull(state.toolRows[0].durationSeconds), 0.0)
        assertEquals("interface ready", state.toolRows[0].preview)
        assertEquals(1.4, requireNotNull(state.toolRows[1].durationSeconds), 0.0)
        assertEquals("exit code 2: no match for tool_call_id", state.toolRows[1].preview)
        assertEquals(3.0, requireNotNull(state.toolRows[2].durationSeconds), 0.0)
        assertEquals(1.1, requireNotNull(state.toolRows[3].durationSeconds), 0.0)
        assertEquals("https://example.invalid/pinned", state.toolRows[3].preview)
        assertEquals(
            listOf(null, null, null, "the host closed the connection"),
            state.toolRows.map { it.error },
        )

        val reasoning = requireNotNull(state.reasoningBlock)
        assertEquals(
            "The contract names four event kinds. The tool rows settle on the terminal record.",
            reasoning.text,
        )
        assertEquals(RunReasoningBlockState.SETTLED, reasoning.state)

        assertEquals(1, state.subagentRows.size)
        val subagent = state.subagentRows.single()
        assertEquals("subagent-1", subagent.key)
        assertEquals("hermes-agent", subagent.label)
        assertEquals(RunToolRowState.SETTLED, subagent.state)
        assertEquals("READY", subagent.preview)
        assertEquals(2.5, requireNotNull(subagent.durationSeconds), 0.0)
    }

    @Test
    fun the_recorded_boolean_error_flag_fails_the_row_without_a_server_message() {
        val fixture = parseSse(TRANSCRIPT)
        assertEquals("true", fixture.events[4].data.getValue("error").toString())

        val failed = observe(TRANSCRIPT).toolRows[1]

        assertEquals(RunToolRowState.FAILED, failed.state)
        assertNull(failed.error)
    }

    @Test
    fun the_recorded_error_message_keeps_its_meaning_on_the_failed_row() {
        val fixture = parseSse(TRANSCRIPT)
        assertEquals(
            "\"the host closed the connection\"",
            fixture.events[12].data.getValue("error").toString(),
        )

        val failed = observe(TRANSCRIPT).toolRows[3]

        assertEquals(RunToolRowState.FAILED, failed.state)
        assertEquals("the host closed the connection", failed.error)
    }

    @Test
    fun a_recorded_preview_at_the_five_hundred_character_cap_reads_whole() {
        val capped = requireNotNull(observe(TRANSCRIPT).toolRows[2].preview)

        assertEquals(500, capped.length)
        assertTrue(capped.endsWith("..."))
    }

    @Test
    fun the_recorded_terminal_fixture_settles_an_open_row_without_a_result() {
        val state = observe(TERMINAL_OPEN_ROW)

        assertEquals(RunPresentationState.SUCCEEDED, state.state)
        val tool = state.toolRows.single()
        assertEquals("call-open", tool.key)
        assertEquals(RunToolRowState.ENDED_WITHOUT_RESULT, tool.state)
        assertNull(tool.durationSeconds)
        val subagent = state.subagentRows.single()
        assertEquals("subagent-open", subagent.key)
        assertEquals(RunToolRowState.ENDED_WITHOUT_RESULT, subagent.state)
        assertNull(subagent.durationSeconds)
    }

    @Test
    fun a_recorded_subagent_completion_keeps_the_child_status_off_the_run_status() {
        val fixture = parseSse(SUBAGENT_CHILD_STATUS)

        assertEquals(setOf("event", "run_id", "preview", "model", "subagent_id"), fixture.events[1].data.keys)
        assertEquals(
            setOf("event", "run_id", "preview", "model", "subagent_id", "duration_seconds", "status"),
            fixture.events[2].data.keys,
        )
        assertEquals("\"completed\"", fixture.events[2].data.getValue("status").toString())

        val event = requireNotNull(events(SUBAGENT_CHILD_STATUS).last())
        assertEquals(RunEventType.SUBAGENT_COMPLETED, event.type)
        assertEquals("", event.status)
        val subagent = requireNotNull(event.subagent)
        assertEquals("hermes-agent", subagent.label)
        assertEquals("subagent-1", subagent.subagentId)
        assertEquals(2.5, requireNotNull(subagent.durationSeconds), 0.0)

        val state = observe(SUBAGENT_CHILD_STATUS)
        assertEquals("started", state.run.status)
        assertEquals(RunPresentationState.RUNNING, state.state)
        assertEquals(RunToolRowState.SETTLED, state.subagentRows.single().state)
    }

    @Test
    fun a_recorded_subagent_preview_reads_from_the_key_the_run_stream_writes() {
        val fixture = parseSse(TRANSCRIPT)
        assertEquals("\"Report the single word READY.\"", fixture.events[9].data.getValue("preview").toString())

        val subagent = observe(TRANSCRIPT).subagentRows.single()

        assertEquals("READY", subagent.preview)
        assertEquals("hermes-agent", subagent.label)
    }

    private fun observe(path: String): RunObservationState {
        val start =
            RunObservationState(
                run = Run(id = RunId(RUN_ID), sessionId = SessionId(SESSION_ID), status = "started"),
            )
        return events(path).fold(start) { state, event -> state.transition(event) }
    }

    private fun events(path: String): List<RunEvent> =
        GatewaySseParser.frames(contractsRoot.resolve(path).readText().lineSequence(), OPERATION)
            .mapNotNull { frame -> GatewayJsonParser.parseRunEvent(OPERATION, frame) }
            .toList()

    private fun parseSse(path: String): ContractSseFixture =
        ContractFixtureParser.parseSse(path, contractsRoot.resolve(path).readText(), descriptor)

    private companion object {
        const val OPERATION = "run observation"
        const val TRANSCRIPT = "runs/observation-transcript.sse"
        const val TERMINAL_OPEN_ROW = "runs/observation-terminal-open-row.sse"
        const val SUBAGENT_CHILD_STATUS = "runs/observation-subagent-child-status.sse"
        const val RUN_ID = "9f54cb79-8b45-4c4d-a4e2-6e7b42d9b1c8"
        const val SESSION_ID = "7c4d3b20-7c7a-4e2a-a593-3a11c2e93f70"
    }
}
