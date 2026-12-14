package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RunToolRowTransitionTest {
    private val run = Run(RunId("run-1"), SessionId("session-1"), "running")

    @Test
    fun a_tool_started_event_opens_one_running_row_with_its_name_and_preview() {
        val state = initial().transition(started(tool = "grep", preview = "rg -n tool_call_id"))

        val row = state.toolRows.single()
        assertEquals("grep", row.tool)
        assertEquals(RunToolRowState.RUNNING, row.state)
        assertEquals("rg -n tool_call_id", row.preview)
        assertNull(row.durationSeconds)
        assertNull(row.error)
    }

    @Test
    fun a_tool_completed_event_settles_the_same_row_with_its_duration() {
        val state =
            initial()
                .transition(started(tool = "grep", toolCallId = "call-1"))
                .transition(completed(tool = "grep", toolCallId = "call-1", durationSeconds = 0.4))

        val row = state.toolRows.single()
        assertEquals("call-1", row.key)
        assertEquals(RunToolRowState.SETTLED, row.state)
        assertEquals(0.4, requireNotNull(row.durationSeconds), 0.0)
        assertNull(row.error)
    }

    @Test
    fun a_tool_completed_event_with_an_error_settles_the_row_as_failed() {
        val state =
            initial()
                .transition(started(tool = "web_fetch", toolCallId = "call-2"))
                .transition(
                    completed(
                        tool = "web_fetch",
                        toolCallId = "call-2",
                        durationSeconds = 0.9,
                        error = "Fetch failed: the host answered 502.",
                    ),
                )

        val row = state.toolRows.single()
        assertEquals(RunToolRowState.FAILED, row.state)
        assertEquals("Fetch failed: the host answered 502.", row.error)
    }

    @Test
    fun a_tool_completed_event_with_the_wire_failure_flag_settles_the_row_as_failed_without_a_message() {
        val state =
            initial()
                .transition(started(tool = "terminal", toolCallId = "toolu_1"))
                .transition(
                    RunEvent(
                        type = RunEventType.TOOL_COMPLETED,
                        runId = run.id,
                        status = "running",
                        tool =
                            RunToolEvent(
                                tool = "terminal",
                                toolCallId = "toolu_1",
                                durationSeconds = 0.0,
                                isError = true,
                            ),
                    ),
                )

        val row = state.toolRows.single()
        assertEquals(RunToolRowState.FAILED, row.state)
        assertNull(row.error)
    }

    @Test
    fun a_replayed_tool_started_event_adds_no_row() {
        val first = started(tool = "shell", toolCallId = "call-3", eventId = "started-1")
        val state = initial().transition(first).transition(first.copy(eventId = "started-2"))

        assertEquals(1, state.toolRows.size)
        assertEquals(RunToolRowState.RUNNING, state.toolRows.single().state)
    }

    @Test
    fun a_replayed_tool_completed_event_changes_no_field() {
        val completedEvent = completed(tool = "shell", toolCallId = "call-3", durationSeconds = 1.2)
        val settled =
            initial()
                .transition(started(tool = "shell", toolCallId = "call-3"))
                .transition(completedEvent)
        val state = settled.transition(completedEvent.copy(eventId = "completed-2"))

        assertEquals(settled.toolRows, state.toolRows)
        assertSame(settled.toolRows, state.toolRows)
    }

    @Test
    fun payloads_without_a_tool_call_id_take_the_per_run_sequence() {
        val state =
            initial()
                .transition(started(tool = "shell", preview = "make test", eventId = "one"))
                .transition(started(tool = "read_file", preview = "src/Main.kt", eventId = "two"))
                .transition(completed(tool = "shell", durationSeconds = 1.2, eventId = "three"))

        assertEquals(listOf("tool-row:0", "tool-row:1"), state.toolRows.map(RunToolRow::key))
        assertEquals(listOf(RunToolRowState.SETTLED, RunToolRowState.RUNNING), state.toolRows.map(RunToolRow::state))
        assertEquals("shell", state.toolRows.first().tool)
    }

    @Test
    fun an_unnamed_replay_while_the_row_is_open_adds_no_row() {
        val event = started(tool = "shell", preview = "make test", eventId = "one")
        val state = initial().transition(event).transition(event.copy(eventId = "two"))

        assertEquals(1, state.toolRows.size)
        assertEquals(1, state.nextToolRowSequence)
    }

    @Test
    fun a_completion_without_a_start_opens_one_settled_row() {
        val state = initial().transition(completed(tool = "shell", durationSeconds = 0.8))

        val row = state.toolRows.single()
        assertEquals(RunToolRowState.SETTLED, row.state)
        assertEquals("shell", row.tool)
    }

    @Test
    fun a_terminal_run_settles_every_open_row_as_ended_without_a_result() {
        val state =
            initial()
                .transition(started(tool = "shell", toolCallId = "call-1"))
                .transition(started(tool = "grep", toolCallId = "call-2"))
                .transition(completed(tool = "grep", toolCallId = "call-2", durationSeconds = 0.4))
                .transition(RunEvent(RunEventType.COMPLETED, run.id, status = "succeeded", eventId = "done"))

        assertEquals(
            listOf(RunToolRowState.ENDED_WITHOUT_RESULT, RunToolRowState.SETTLED),
            state.toolRows.map(RunToolRow::state),
        )
        assertNull(state.toolRows.first().durationSeconds)
    }

    @Test
    fun an_interrupted_observation_settles_every_open_row() {
        val state =
            initial()
                .transition(started(tool = "shell", toolCallId = "call-1"))
                .interrupted()

        assertEquals(RunToolRowState.ENDED_WITHOUT_RESULT, state.toolRows.single().state)
    }

    @Test
    fun a_settled_row_is_the_same_list_on_a_later_tick() {
        val settled =
            initial()
                .transition(started(tool = "shell", toolCallId = "call-1"))
                .transition(completed(tool = "shell", toolCallId = "call-1", durationSeconds = 1.2))
        val later = settled.transition(RunEvent(RunEventType.MESSAGE_DELTA, run.id, "running", "text", "delta-1"))

        assertSame(settled.toolRows, later.toolRows)
    }

    @Test
    fun a_terminal_event_never_reopens_a_settled_row() {
        val settled =
            initial()
                .transition(started(tool = "shell", toolCallId = "call-1"))
                .transition(completed(tool = "shell", toolCallId = "call-1", durationSeconds = 1.2))
        val afterTerminal =
            settled.transition(RunEvent(RunEventType.COMPLETED, run.id, status = "succeeded", eventId = "done"))

        assertEquals(settled.toolRows, afterTerminal.toolRows)
    }

    @Test
    fun a_late_tool_event_after_the_terminal_state_opens_no_running_row() {
        val state =
            initial()
                .transition(RunEvent(RunEventType.COMPLETED, run.id, status = "succeeded", eventId = "done"))
                .transition(started(tool = "shell", toolCallId = "call-late", eventId = "late"))

        assertEquals(RunToolRowState.ENDED_WITHOUT_RESULT, state.toolRows.single().state)
    }

    @Test
    fun an_event_without_a_tool_payload_leaves_the_rows_untouched() {
        val state = initial().transition(RunEvent(RunEventType.TOOL_STARTED, run.id, "running", eventId = "bare"))

        assertTrue(state.toolRows.isEmpty())
        assertEquals(0, state.nextToolRowSequence)
    }

    private fun initial(): RunObservationState = RunEventStateTransition.initial(run)

    private fun started(
        tool: String,
        preview: String? = null,
        toolCallId: String? = null,
        eventId: String? = null,
    ): RunEvent =
        RunEvent(
            type = RunEventType.TOOL_STARTED,
            runId = run.id,
            status = "running",
            eventId = eventId,
            tool = RunToolEvent(tool = tool, preview = preview, toolCallId = toolCallId),
        )

    private fun completed(
        tool: String,
        durationSeconds: Double? = null,
        toolCallId: String? = null,
        error: String? = null,
        eventId: String? = null,
    ): RunEvent =
        RunEvent(
            type = RunEventType.TOOL_COMPLETED,
            runId = run.id,
            status = "running",
            eventId = eventId,
            tool =
                RunToolEvent(
                    tool = tool,
                    toolCallId = toolCallId,
                    durationSeconds = durationSeconds,
                    error = error,
                ),
        )
}
