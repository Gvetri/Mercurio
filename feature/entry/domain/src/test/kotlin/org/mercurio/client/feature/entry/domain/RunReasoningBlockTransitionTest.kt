package org.mercurio.client.feature.entry.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class RunReasoningBlockTransitionTest {
    private val run = Run(RunId("run-1"), SessionId("session-1"), "running")

    @Test
    fun a_first_reasoning_event_opens_one_live_block_with_its_text() {
        val state = initial().transition(reasoning("Checking the transcript baseline."))

        val block = requireNotNull(state.reasoningBlock)
        assertEquals("Checking the transcript baseline.", block.text)
        assertEquals(RunReasoningBlockState.LIVE, block.state)
    }

    @Test
    fun a_repeated_reasoning_event_appends_to_the_same_block() {
        val state =
            initial()
                .transition(reasoning("Checking the transcript baseline.", eventId = "reason-1"))
                .transition(reasoning(" The manifest pins every PNG.", eventId = "reason-2"))

        val block = requireNotNull(state.reasoningBlock)
        assertEquals("Checking the transcript baseline. The manifest pins every PNG.", block.text)
        assertEquals(RunReasoningBlockState.LIVE, block.state)
    }

    @Test
    fun a_terminal_event_settles_the_block() {
        val state =
            initial()
                .transition(reasoning("Checking the transcript baseline."))
                .transition(RunEvent(RunEventType.COMPLETED, run.id, status = "succeeded", eventId = "done"))

        val block = requireNotNull(state.reasoningBlock)
        assertEquals(RunReasoningBlockState.SETTLED, block.state)
        assertEquals("Checking the transcript baseline.", block.text)
    }

    @Test
    fun a_settled_block_changes_no_field_on_later_ticks() {
        val settled =
            initial()
                .transition(reasoning("Checking the transcript baseline."))
                .transition(RunEvent(RunEventType.COMPLETED, run.id, status = "succeeded", eventId = "done"))
        val afterDelta =
            settled.transition(
                RunEvent(RunEventType.MESSAGE_DELTA, run.id, "running", "Answer.", "delta-1"),
            )
        val afterReplay = afterDelta.transition(reasoning(" A late preview.", eventId = "reason-late"))

        assertEquals(settled.reasoningBlock, afterReplay.reasoningBlock)
        assertSame(settled.reasoningBlock, afterReplay.reasoningBlock)
    }

    @Test
    fun an_interrupted_observation_settles_the_block() {
        val state = initial().transition(reasoning("Checking the transcript baseline.")).interrupted()

        assertEquals(RunReasoningBlockState.SETTLED, requireNotNull(state.reasoningBlock).state)
    }

    @Test
    fun a_reasoning_event_without_a_payload_opens_no_block() {
        val state =
            initial().transition(
                RunEvent(RunEventType.REASONING_AVAILABLE, run.id, "running", eventId = "bare"),
            )

        assertNull(state.reasoningBlock)
    }

    @Test
    fun a_reasoning_event_on_a_run_that_already_ended_settles_at_once() {
        val ended =
            initial()
                .transition(RunEvent(RunEventType.SUCCEEDED, run.id, status = "succeeded", eventId = "done"))
                .transition(reasoning(" Checking the transcript baseline.", eventId = "reason-late"))

        assertEquals(RunReasoningBlockState.SETTLED, requireNotNull(ended.reasoningBlock).state)
    }

    @Test
    fun a_terminal_event_without_a_block_keeps_none() {
        val state =
            initial().transition(RunEvent(RunEventType.COMPLETED, run.id, status = "succeeded", eventId = "done"))

        assertNull(state.reasoningBlock)
    }

    private fun initial(): RunObservationState = RunEventStateTransition.initial(run)

    private fun reasoning(
        text: String,
        eventId: String? = null,
    ): RunEvent =
        RunEvent(
            type = RunEventType.REASONING_AVAILABLE,
            runId = run.id,
            status = "running",
            eventId = eventId,
            reasoning = RunReasoningEvent(text = text),
        )
}
