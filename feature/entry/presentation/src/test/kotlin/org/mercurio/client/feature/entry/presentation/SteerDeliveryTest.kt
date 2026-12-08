package org.mercurio.client.feature.entry.presentation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mercurio.client.feature.entry.domain.RunEvent
import org.mercurio.client.feature.entry.domain.RunEventType
import org.mercurio.client.feature.entry.domain.RunId

class SteerDeliveryTest {
    @Test
    fun a_queued_note_becomes_delivered_at_the_first_tool_boundary() {
        val next = steerAfterEvent(listOf(note(delivery = SteerDelivery.QUEUED)), event(RunEventType.TOOL_STARTED))

        assertEquals(SteerDelivery.DELIVERED, next.single().delivery)
    }

    @Test
    fun a_second_tool_boundary_leaves_a_delivered_note_alone() {
        val delivered = listOf(note(delivery = SteerDelivery.DELIVERED))

        assertEquals(delivered, steerAfterEvent(delivered, event(RunEventType.TOOL_STARTED)))
    }

    @Test
    fun a_terminal_record_without_a_pending_note_settles_the_queue_as_delivered() {
        val next = steerAfterEvent(listOf(note(delivery = SteerDelivery.QUEUED)), event(RunEventType.COMPLETED))

        assertEquals(SteerDelivery.DELIVERED, next.single().delivery)
    }

    @Test
    fun a_terminal_record_that_returns_the_note_marks_it_not_accepted() {
        val next =
            steerAfterEvent(
                listOf(note(delivery = SteerDelivery.QUEUED)),
                event(RunEventType.COMPLETED, pendingSteer = NOTE),
            )

        assertEquals(SteerDelivery.NOT_ACCEPTED, next.single().delivery)
    }

    @Test
    fun a_terminal_record_that_names_another_note_still_settles_this_one() {
        val next =
            steerAfterEvent(
                listOf(note(delivery = SteerDelivery.QUEUED)),
                event(RunEventType.FAILED, pendingSteer = "A different note"),
            )

        assertEquals(SteerDelivery.DELIVERED, next.single().delivery)
    }

    @Test
    fun a_streaming_event_changes_nothing() {
        val queued = listOf(note(delivery = SteerDelivery.QUEUED))

        assertEquals(queued, steerAfterEvent(queued, event(RunEventType.MESSAGE_DELTA)))
        assertNull(queued.single().text.takeIf { it.isBlank() })
    }

    private fun note(delivery: SteerDelivery): SteerNoteUiState =
        SteerNoteUiState(id = "steer-1", text = NOTE, delivery = delivery)

    private fun event(
        type: RunEventType,
        pendingSteer: String? = null,
    ): RunEvent = RunEvent(type = type, runId = RunId("run-1"), pendingSteer = pendingSteer)

    private companion object {
        const val NOTE = "No museums, only viewpoints"
    }
}
