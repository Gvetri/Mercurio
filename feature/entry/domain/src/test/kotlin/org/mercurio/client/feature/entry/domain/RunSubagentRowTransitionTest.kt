package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RunSubagentRowTransitionTest {
    private val run = Run(RunId("run-1"), SessionId("session-1"), "running")

    @Test
    fun a_subagent_start_opens_one_running_row_with_its_label_and_preview() {
        val state = initial().transition(started(label = "researcher", preview = "Scan the parser tree."))

        val row = state.subagentRows.single()
        assertEquals("researcher", row.label)
        assertEquals(RunToolRowState.RUNNING, row.state)
        assertEquals("Scan the parser tree.", row.preview)
        assertNull(row.durationSeconds)
    }

    @Test
    fun a_subagent_start_with_an_id_takes_it_as_its_key() {
        val state = initial().transition(started(label = "researcher", subagentId = "sub-1"))

        assertEquals("sub-1", state.subagentRows.single().key)
    }

    @Test
    fun a_payload_without_a_label_opens_one_row_with_no_label() {
        val state = initial().transition(started(preview = "Scan the parser tree."))

        val row = state.subagentRows.single()
        assertNull(row.label)
        assertEquals(RunToolRowState.RUNNING, row.state)
        assertEquals("Scan the parser tree.", row.preview)
    }

    @Test
    fun a_subagent_complete_settles_the_same_row_with_its_duration() {
        val state =
            initial()
                .transition(started(label = "researcher", subagentId = "sub-1"))
                .transition(completed(label = "researcher", subagentId = "sub-1", durationSeconds = 3.4))

        val row = state.subagentRows.single()
        assertEquals("sub-1", row.key)
        assertEquals(RunToolRowState.SETTLED, row.state)
        assertEquals(3.4, requireNotNull(row.durationSeconds), 0.0)
    }

    @Test
    fun a_replayed_subagent_start_adds_no_row() {
        val first = started(label = "researcher", preview = "Scan the parser tree.", eventId = "started-1")
        val state = initial().transition(first).transition(first.copy(eventId = "started-2"))

        assertEquals(1, state.subagentRows.size)
        assertEquals(RunToolRowState.RUNNING, state.subagentRows.single().state)
    }

    @Test
    fun a_replayed_subagent_complete_changes_no_field() {
        val complete = completed(label = "researcher", subagentId = "sub-1", durationSeconds = 3.4)
        val settled =
            initial()
                .transition(started(label = "researcher", subagentId = "sub-1"))
                .transition(complete)
        val state = settled.transition(complete.copy(eventId = "completed-2"))

        assertEquals(settled.subagentRows, state.subagentRows)
        assertSame(settled.subagentRows, state.subagentRows)
    }

    @Test
    fun delegations_keep_their_arrival_order_and_each_one_settles_once() {
        val state =
            initial()
                .transition(started(label = "researcher", subagentId = "sub-1", eventId = "one"))
                .transition(started(label = "shell", subagentId = "sub-2", eventId = "two"))
                .transition(
                    completed(
                        label = "researcher",
                        subagentId = "sub-1",
                        durationSeconds = 3.4,
                        eventId = "three",
                    ),
                )

        assertEquals(listOf("sub-1", "sub-2"), state.subagentRows.map(RunSubagentRow::key))
        assertEquals(
            listOf(RunToolRowState.SETTLED, RunToolRowState.RUNNING),
            state.subagentRows.map(RunSubagentRow::state),
        )
    }

    @Test
    fun a_completion_without_an_id_settles_the_last_open_row() {
        val state =
            initial()
                .transition(started(label = "researcher", eventId = "one"))
                .transition(started(label = "shell", eventId = "two"))
                .transition(completed(label = "shell", durationSeconds = 3.4, eventId = "three"))

        assertEquals(listOf("researcher", "shell"), state.subagentRows.map(RunSubagentRow::label))
        assertEquals(
            listOf(RunToolRowState.RUNNING, RunToolRowState.SETTLED),
            state.subagentRows.map(RunSubagentRow::state),
        )
    }

    @Test
    fun a_completion_without_a_start_opens_one_settled_row() {
        val state = initial().transition(completed(label = "researcher", durationSeconds = 3.4))

        assertEquals(RunToolRowState.SETTLED, state.subagentRows.single().state)
        assertEquals("researcher", state.subagentRows.single().label)
    }

    @Test
    fun a_terminal_run_settles_every_open_row_as_ended_without_a_result() {
        val state =
            initial()
                .transition(started(label = "researcher", subagentId = "sub-1"))
                .transition(started(label = "shell", subagentId = "sub-2"))
                .transition(completed(label = "shell", subagentId = "sub-2", durationSeconds = 1.2))
                .transition(RunEvent(RunEventType.COMPLETED, run.id, status = "succeeded", eventId = "done"))

        assertEquals(
            listOf(RunToolRowState.ENDED_WITHOUT_RESULT, RunToolRowState.SETTLED),
            state.subagentRows.map(RunSubagentRow::state),
        )
        assertNull(state.subagentRows.first().durationSeconds)
    }

    @Test
    fun an_interrupted_observation_settles_every_open_row() {
        val state =
            initial()
                .transition(started(label = "researcher", subagentId = "sub-1"))
                .interrupted()

        assertEquals(RunToolRowState.ENDED_WITHOUT_RESULT, state.subagentRows.single().state)
    }

    @Test
    fun the_tool_rows_and_the_subagent_rows_settle_on_the_same_terminal_event() {
        val state =
            initial()
                .transition(
                    RunEvent(
                        type = RunEventType.TOOL_STARTED,
                        runId = run.id,
                        status = "running",
                        tool = RunToolEvent(tool = "grep"),
                    ),
                )
                .transition(started(label = "researcher", subagentId = "sub-1"))
                .transition(RunEvent(RunEventType.COMPLETED, run.id, status = "succeeded", eventId = "done"))

        assertEquals(RunToolRowState.ENDED_WITHOUT_RESULT, state.toolRows.single().state)
        assertEquals(RunToolRowState.ENDED_WITHOUT_RESULT, state.subagentRows.single().state)
    }

    @Test
    fun a_late_subagent_event_after_the_terminal_state_opens_no_running_row() {
        val state =
            initial()
                .transition(RunEvent(RunEventType.COMPLETED, run.id, status = "succeeded", eventId = "done"))
                .transition(started(label = "researcher", subagentId = "sub-late", eventId = "late"))

        assertEquals(RunToolRowState.ENDED_WITHOUT_RESULT, state.subagentRows.single().state)
    }

    @Test
    fun an_event_without_a_subagent_payload_leaves_the_rows_untouched() {
        val state = initial().transition(RunEvent(RunEventType.SUBAGENT_STARTED, run.id, "running", eventId = "bare"))

        assertTrue(state.subagentRows.isEmpty())
        assertEquals(0, state.nextSubagentRowSequence)
    }

    @Test
    fun a_settled_row_is_the_same_list_on_a_later_tick() {
        val settled =
            initial()
                .transition(started(label = "researcher", subagentId = "sub-1"))
                .transition(completed(label = "researcher", subagentId = "sub-1", durationSeconds = 3.4))
        val later = settled.transition(RunEvent(RunEventType.MESSAGE_DELTA, run.id, "running", "text", "delta-1"))

        assertSame(settled.subagentRows, later.subagentRows)
    }

    private fun initial(): RunObservationState = RunEventStateTransition.initial(run)

    private fun started(
        label: String? = null,
        preview: String? = null,
        subagentId: String? = null,
        eventId: String? = null,
    ): RunEvent =
        RunEvent(
            type = RunEventType.SUBAGENT_STARTED,
            runId = run.id,
            status = "running",
            eventId = eventId,
            subagent = RunSubagentEvent(label = label, preview = preview, subagentId = subagentId),
        )

    private fun completed(
        label: String? = null,
        durationSeconds: Double? = null,
        subagentId: String? = null,
        eventId: String? = null,
    ): RunEvent =
        RunEvent(
            type = RunEventType.SUBAGENT_COMPLETED,
            runId = run.id,
            status = "running",
            eventId = eventId,
            subagent =
                RunSubagentEvent(
                    label = label,
                    durationSeconds = durationSeconds,
                    subagentId = subagentId,
                ),
        )
}
