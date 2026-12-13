package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.RunEventType
import org.mercurio.client.feature.entry.domain.RunId

private const val CLOSE_TIMEOUT_MILLIS = 5_000L

class GatewaySseParserTest {
    private val runId = RunId("run-1")

    private val capturedLiveGatewayStream =
        """
        : open

        id: 0
        data: {"event":"message.delta","run_id":"run-1","delta":"Receipt confirmed","seq":0}

        id: 1
        data: {"event":"message.delta","run_id":"run-1","delta":" \u2014","seq":1}

        id: 7
        data: {"event":"reasoning.available","run_id":"run-1","text":"Receipt confirmed \u2014","seq":7}

        id: 8
        data: {"event":"run.completed","run_id":"run-1","completed":true,"partial":false,"interrupted":false,"seq":8}

        : stream closed
        """.trimIndent().lines()

    @Test
    fun parses_data_only_events_with_the_event_type_inside_the_json_payload() =
        runBlocking {
            val frames =
                GatewaySseParser.frames(
                    sequenceOf(
                        "data: {\"event\":\"tool.started\",\"run_id\":\"run-1" +
                            "\",\"tool\":\"terminal\",\"preview\":\"ls\"}",
                        "",
                        "data: {\"event\":\"message.delta\",\"run_id\":\"run-1\",\"delta\":\"Hello\"}",
                        "",
                        "data: {\"event\":\"run.completed\",\"run_id\":\"run-1\"}",
                    ),
                    "run observation",
                ).toList()

            val events = frames.mapNotNull { GatewayJsonParser.parseRunEvent("run observation", it) }

            assertEquals(
                listOf(RunEventType.TOOL_STARTED, RunEventType.MESSAGE_DELTA, RunEventType.COMPLETED),
                events.map { it.type },
            )
            assertEquals("Hello", events[1].text)
            assertEquals(runId, events[1].runId)
            assertEquals("succeeded", events[2].status)
        }

    @Test
    fun ignores_comments_and_unknown_event_payloads_without_rendering_or_failing() =
        runBlocking {
            val frames =
                GatewaySseParser.frames(
                    sequenceOf(
                        ": keepalive",
                        "",
                        "data: {\"event\":\"fixture.metadata\",\"hermes_revision\":\"pinned\"}",
                        "",
                        "data: {\"event\":\"run.stopping\",\"run_id\":\"run-1\"}",
                    ),
                    "run observation",
                ).toList()

            assertEquals(2, frames.size)
            assertNull(GatewayJsonParser.parseRunEvent("run observation", frames[0]))
            val stopping = requireNotNull(GatewayJsonParser.parseRunEvent("run observation", frames[1]))
            assertEquals(RunEventType.COMPLETING, stopping.type)
        }

    @Test
    fun exact_duplicate_payloads_are_emitted_once_but_distinct_payloads_are_preserved() =
        runBlocking {
            val observation =
                GatewayRunEventObservation(
                    operation = "run observation",
                    openStream = {
                        GatewayEventStream(
                            statusCode = 200,
                            lines =
                                sequenceOf(
                                    "data: {\"event\":\"message.delta\",\"run_id\":\"run-1\",\"delta\":\"a\"}",
                                    "",
                                    "data: {\"event\":\"message.delta\",\"run_id\":\"run-1\",\"delta\":\"a\"}",
                                    "",
                                    "data: {\"event\":\"message.delta\",\"run_id\":\"run-1" +
                                        "\",\"delta\":\"a\",\"seq\":2}",
                                ),
                        )
                    },
                    parseFrame = { frame -> GatewayJsonParser.parseRunEvent("run observation", frame) },
                    mapTransportFailure = { GatewayException(GatewayErrorCategory.GATEWAY_REQUEST_FAILED) },
                )

            val events = observation.collectEvents()

            assertEquals(2, events.size)
            assertEquals(listOf("a", "a"), events.map { it.text })
            assertNull(events[0].eventId)
            assertNull(events[1].eventId)
        }

    @Test
    fun a_stream_opened_after_the_open_call_suspended_yields_its_events() =
        runBlocking {
            val openGate = CompletableDeferred<Unit>()
            val observation =
                GatewayRunEventObservation(
                    operation = "run observation",
                    openStream = {
                        openGate.await()
                        GatewayEventStream(
                            statusCode = 200,
                            lines =
                                sequenceOf(
                                    "data: {\"event\":\"message.delta\",\"run_id\":\"run-1\",\"delta\":\"Late\"}",
                                    "",
                                ),
                        )
                    },
                    parseFrame = { frame -> GatewayJsonParser.parseRunEvent("run observation", frame) },
                    mapTransportFailure = { GatewayException(GatewayErrorCategory.GATEWAY_REQUEST_FAILED) },
                )

            val events = async { observation.collectEvents() }
            openGate.complete(Unit)

            assertEquals(listOf(RunEventType.MESSAGE_DELTA), events.await().map { it.type })
        }

    @Test
    fun an_open_failure_after_the_open_call_suspended_keeps_its_gateway_category() =
        runBlocking {
            val openGate = CompletableDeferred<Unit>()
            val observation =
                GatewayRunEventObservation(
                    operation = "run observation",
                    openStream = {
                        openGate.await()
                        throw GatewayException(GatewayErrorCategory.GATEWAY_REQUEST_FAILED)
                    },
                    parseFrame = { frame -> GatewayJsonParser.parseRunEvent("run observation", frame) },
                    mapTransportFailure = { GatewayException(GatewayErrorCategory.INVALID_RESPONSE) },
                )

            val events = async { runCatching { observation.collectEvents() } }
            openGate.complete(Unit)

            val failure = events.await().exceptionOrNull() as GatewayException
            assertEquals(GatewayErrorCategory.GATEWAY_REQUEST_FAILED, failure.category)
        }

    @Test
    fun a_transport_failure_after_the_open_call_suspended_is_mapped() =
        runBlocking {
            val openGate = CompletableDeferred<Unit>()
            val observation =
                GatewayRunEventObservation(
                    operation = "run observation",
                    openStream = {
                        openGate.await()
                        error("stream unavailable")
                    },
                    parseFrame = { frame -> GatewayJsonParser.parseRunEvent("run observation", frame) },
                    mapTransportFailure = { GatewayException(GatewayErrorCategory.INVALID_RESPONSE) },
                )

            val events = async { runCatching { observation.collectEvents() } }
            openGate.complete(Unit)

            val failure = events.await().exceptionOrNull() as GatewayException
            assertEquals(GatewayErrorCategory.INVALID_RESPONSE, failure.category)
        }

    @Test
    fun every_mapped_gateway_event_name_parses_to_its_run_event_type() {
        val expected =
            mapOf(
                "message.delta" to RunEventType.MESSAGE_DELTA,
                "run.completed" to RunEventType.COMPLETED,
                "run.failed" to RunEventType.FAILED,
                "run.cancelled" to RunEventType.CANCELLED,
                "run.stopping" to RunEventType.COMPLETING,
                "tool.started" to RunEventType.TOOL_STARTED,
                "tool.completed" to RunEventType.TOOL_COMPLETED,
                "reasoning.available" to RunEventType.REASONING_AVAILABLE,
                "subagent.start" to RunEventType.SUBAGENT_STARTED,
                "subagent.complete" to RunEventType.SUBAGENT_COMPLETED,
                "approval.request" to RunEventType.APPROVAL_REQUEST,
                "clarify.request" to RunEventType.CLARIFY_REQUEST,
                "approval.responded" to RunEventType.RUNNING,
                "run.steered" to RunEventType.STEERED,
            )
        expected.forEach { (wireName, type) ->
            val delta = ",\"delta\":\"x\"".takeIf { type == RunEventType.MESSAGE_DELTA }.orEmpty()
            val frame = GatewaySseFrame("{\"event\":\"$wireName\",\"run_id\":\"run-1\"$delta}")
            assertEquals(wireName, type, GatewayJsonParser.parseRunEvent("run observation", frame)?.type)
        }
        assertNull(
            GatewayJsonParser.parseRunEvent(
                "run observation",
                GatewaySseFrame("{\"event\":\"unknown.event\",\"run_id\":\"run-1\"}"),
            ),
        )
    }

    @Test
    fun a_steered_record_is_its_own_type_and_a_terminal_one_carries_the_undelivered_note() {
        val queued =
            GatewayJsonParser.parseRunEvent(
                "run observation",
                GatewaySseFrame(
                    """{"event":"run.steered","run_id":"run-1","note":"No museums"}""",
                ),
            )
        val terminal =
            GatewayJsonParser.parseRunEvent(
                "run observation",
                GatewaySseFrame(
                    """{"event":"run.completed","run_id":"run-1","status":"succeeded",""" +
                        """"pending_steer":"Check the harbour"}""",
                ),
            )

        assertEquals(RunEventType.STEERED, queued?.type)
        assertEquals(RunEventType.COMPLETED, terminal?.type)
        assertEquals("Check the harbour", terminal?.pendingSteer)
    }

    @Test
    fun parses_the_captured_live_gateway_framing_with_comment_and_id_lines() =
        runBlocking {
            val frames =
                GatewaySseParser.frames(
                    capturedLiveGatewayStream.asSequence(),
                    "run observation",
                ).toList()

            val events = frames.mapNotNull { GatewayJsonParser.parseRunEvent("run observation", it) }

            assertEquals(
                listOf(
                    RunEventType.MESSAGE_DELTA,
                    RunEventType.MESSAGE_DELTA,
                    RunEventType.REASONING_AVAILABLE,
                    RunEventType.COMPLETED,
                ),
                events.map { it.type },
            )
            assertEquals("Receipt confirmed", events[0].text)
            assertEquals(" \u2014", events[1].text)
            assertEquals("Receipt confirmed \u2014", requireNotNull(events[2].reasoning).text)
            assertEquals("succeeded", events[3].status)
        }

    @Test
    fun the_captured_live_gateway_stream_yields_deltas_and_a_terminal_completed_event() =
        runBlocking {
            val observation =
                GatewayRunEventObservation(
                    operation = "run observation",
                    openStream = {
                        GatewayEventStream(
                            statusCode = 200,
                            lines = capturedLiveGatewayStream.asSequence(),
                        )
                    },
                    parseFrame = { frame -> GatewayJsonParser.parseRunEvent("run observation", frame) },
                    mapTransportFailure = { GatewayException(GatewayErrorCategory.GATEWAY_REQUEST_FAILED) },
                )

            val events = observation.collectEvents()

            assertEquals(
                listOf(
                    RunEventType.MESSAGE_DELTA,
                    RunEventType.MESSAGE_DELTA,
                    RunEventType.REASONING_AVAILABLE,
                    RunEventType.COMPLETED,
                ),
                events.map { it.type },
            )
            assertEquals("Receipt confirmed", events[0].text)
            assertEquals(" \u2014", events[1].text)
            assertEquals("Receipt confirmed \u2014", requireNotNull(events[2].reasoning).text)
            assertEquals("succeeded", events.last().status)
        }

    @Test
    fun malformed_framing_is_rejected_as_a_safe_invalid_response() =
        runBlocking {
            val error =
                runCatching {
                    GatewaySseParser.frames(
                        sequenceOf(
                            "data: {\"event\":\"message.delta\",\"run_id\":\"run-1\",\"delta\":\"Hello\"}",
                            "",
                            "event: run.stopped",
                            "data: {\"event\":\"run.stopped\",\"run_id\":\"run-1\"}",
                        ),
                        "run observation",
                    ).toList()
                }.exceptionOrNull()

            assertEquals(GatewayErrorCategory.INVALID_RESPONSE, (error as? GatewayException)?.category)
        }

    @Test
    fun an_interrupted_line_sequence_is_mapped_to_a_safe_gateway_failure_and_closes_the_stream() =
        runBlocking {
            var closed = false
            val observation =
                GatewayRunEventObservation(
                    operation = "run observation",
                    openStream = {
                        GatewayEventStream(
                            statusCode = 200,
                            lines =
                                sequence {
                                    yield(
                                        "data: {\"event\":\"message.delta\",\"run_id\":\"run-1" +
                                            "\",\"delta\":\"Partial\"}",
                                    )
                                    yield("")
                                    error("connection dropped")
                                },
                            closeAction = { closed = true },
                        )
                    },
                    parseFrame = { frame -> GatewayJsonParser.parseRunEvent("run observation", frame) },
                    mapTransportFailure = { GatewayException(GatewayErrorCategory.GATEWAY_REQUEST_FAILED) },
                )

            val error = runCatching { observation.collectEvents() }.exceptionOrNull()

            assertEquals(GatewayErrorCategory.GATEWAY_REQUEST_FAILED, (error as? GatewayException)?.category)
            assertTrue(closed)
        }

    @Test(timeout = CLOSE_TIMEOUT_MILLIS)
    fun closing_during_stream_open_does_not_block_and_closes_the_late_stream() =
        runBlocking {
            val openStarted = CompletableDeferred<Unit>()
            val releaseOpen = CompletableDeferred<Unit>()
            val streamClosed = CompletableDeferred<Unit>()
            val observation =
                GatewayRunEventObservation(
                    operation = "run observation",
                    openStream = {
                        openStarted.complete(Unit)
                        releaseOpen.await()
                        GatewayEventStream(
                            statusCode = 200,
                            lines = emptySequence(),
                            closeAction = { streamClosed.complete(Unit) },
                        )
                    },
                    parseFrame = { frame -> GatewayJsonParser.parseRunEvent("run observation", frame) },
                    mapTransportFailure = { GatewayException(GatewayErrorCategory.GATEWAY_REQUEST_FAILED) },
                )
            val next = async { runCatching { observation.next() } }
            openStarted.await()

            observation.close()

            assertFalse("close must return while the stream open is still blocked", next.isCompleted)
            assertFalse("no stream exists to close before the open returns", streamClosed.isCompleted)

            releaseOpen.complete(Unit)
            val failure = next.await().exceptionOrNull()

            assertTrue(
                "the late stream must be closed after the open returns",
                streamClosed.isCompleted,
            )
            assertTrue(failure is IllegalStateException)
        }
}
