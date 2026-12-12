package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.ApprovalAnswerOutcome
import org.mercurio.client.feature.entry.domain.ClarificationAnswerOutcome
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.PendingControlKind
import org.mercurio.client.feature.entry.domain.RunEventType
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunResolutionOutcome
import org.mercurio.client.feature.entry.domain.RunSteerOutcome
import org.mercurio.client.feature.entry.domain.RunStopOutcome
import java.io.File
import java.net.URI
import java.util.ArrayDeque

class GatewayRunControlOperationsTest {
    private val repositoryRoot =
        File(
            requireNotNull(System.getProperty("fixture.repositoryRoot")) {
                "fixture.repositoryRoot must identify the repository root"
            },
        )
    private val contractsRoot = repositoryRoot.resolve("fixtures/mercurio/contracts")

    @Test
    fun run_status_parses_a_pending_approval_with_its_advertised_choices() =
        runBlocking {
            val client = clientFor(response("runs/status-pending-approval.json"))

            val run = client.getRunStatus(RunId(RUN_ID))

            assertEquals("waiting_for_approval", run.status)
            assertEquals(1, run.pendingControls.size)
            val control = run.pendingControls.single()
            assertEquals(PendingControlKind.APPROVAL, control.kind)
            assertEquals("prompt-approval-1", control.promptId)
            assertEquals(7L, control.executionGeneration)
            assertEquals(listOf("once", "session", "always", "deny"), control.choices)
            assertEquals("bundle exec fastlane deploy --env staging", control.command)
            assertEquals("Deploy the latest nightly APK to the staging track.", control.description)
            assertNull(control.timeoutSeconds)
        }

    @Test
    fun run_status_parses_a_pending_clarification_and_its_timeout() =
        runBlocking {
            val client = clientFor(response("runs/status-pending-clarification.json"))

            val control = client.getRunStatus(RunId(RUN_ID)).pendingControls.single()

            assertEquals(PendingControlKind.CLARIFY, control.kind)
            assertEquals("Which checks should I run before the release?", control.question)
            assertEquals(listOf("unit-tests", "compose-jvm-tests", "maestro-journeys"), control.choices)
            assertTrue(control.multiSelect)
            assertEquals(272, control.timeoutSeconds)
        }

    @Test
    fun run_status_keeps_several_pending_controls_in_arrival_order() =
        runBlocking {
            val client = clientFor(response("runs/status-pending-multiple.json"))

            val controls = client.getRunStatus(RunId(RUN_ID)).pendingControls

            assertEquals(
                listOf(PendingControlKind.APPROVAL, PendingControlKind.CLARIFY),
                controls.map { control -> control.kind },
            )
            assertEquals(272, controls.first().timeoutSeconds)
            assertNull(controls.last().timeoutSeconds)
        }

    @Test
    fun run_status_keeps_the_admission_identity_of_an_unknown_projection() =
        runBlocking {
            val client = clientFor(response("runs/status-unknown-response.json"))

            val run = client.getRunStatus(RunId(RUN_ID))

            assertEquals("unknown", run.status)
            assertEquals("admission-4c1d0f9a2b6e4d8f", run.admissionId)
            assertEquals(7L, run.executionGeneration)
        }

    @Test
    fun run_status_keeps_the_admission_identity_of_a_running_projection() =
        runBlocking {
            val client = clientFor(response("runs/status-with-ids-response.json"))

            val run = client.getRunStatus(RunId(RUN_ID))

            assertEquals("running", run.status)
            assertEquals("admission-4c1d0f9a2b6e4d8f", run.admissionId)
            assertEquals(3L, run.executionGeneration)
        }

    @Test
    fun run_status_leaves_the_admission_identity_null_on_an_older_projection() =
        runBlocking {
            val client = clientFor(response("runs/status-response.json"))

            val run = client.getRunStatus(RunId(RUN_ID))

            assertEquals("completed", run.status)
            assertNull(run.admissionId)
            assertNull(run.executionGeneration)
        }

    @Test
    fun resolve_unknown_posts_the_exact_identity_body_and_reads_a_recovered_answer() =
        runBlocking {
            val transport = RecordingTransport(listOf(response("runs/resolve-unknown-recovered-response.json")))
            val client = client(transport)

            val outcome = client.resolveUnknownRun(RunId(RUN_ID), "admission-4c1d0f9a2b6e4d8f", 7L)

            assertEquals(RunResolutionOutcome.Recovered(RunId(RUN_ID), "completed"), outcome)
            assertFixtureRequest(transport.requests.single(), "runs/resolve-unknown-request.json")
        }

    @Test
    fun resolve_unknown_reads_a_closed_receipt_as_no_answer() =
        runBlocking {
            val client = clientFor(response("runs/resolve-unknown-closed-response.json"))

            assertEquals(
                RunResolutionOutcome.Closed(RunId(RUN_ID)),
                client.resolveUnknownRun(RunId(RUN_ID), "admission-4c1d0f9a2b6e4d8f", 7L),
            )
        }

    @Test
    fun resolve_unknown_treats_a_refusal_as_no_close() =
        runBlocking {
            val transport = RecordingTransport(listOf(response("runs/resolve-unknown-refusal-response.json")))
            val client = client(transport)

            assertEquals(
                RunResolutionOutcome.Refused,
                client.resolveUnknownRun(RunId(RUN_ID), "admission-4c1d0f9a2b6e4d8f", 8L),
            )
        }

    @Test
    fun resolve_unknown_treats_a_missing_run_as_no_close() =
        runBlocking {
            val client = client(RecordingTransport(listOf(GatewayHttpResponse(404, "{}"))))

            assertEquals(
                RunResolutionOutcome.Refused,
                client.resolveUnknownRun(RunId(RUN_ID), "admission-4c1d0f9a2b6e4d8f", 7L),
            )
        }

    @Test
    fun resolve_unknown_treats_a_receipt_that_did_not_settle_as_no_close() =
        runBlocking {
            val client =
                clientFor(
                    responseBody(
                        """
                        {"response":{"status":200,"body":{"run_id":"$RUN_ID","admission_id":"admission-4c1d0f9a2b6e4d8f","status":"unknown"}}}
                        """.trimIndent(),
                    ),
                )

            assertEquals(
                RunResolutionOutcome.Refused,
                client.resolveUnknownRun(RunId(RUN_ID), "admission-4c1d0f9a2b6e4d8f", 7L),
            )
        }

    @Test
    fun stop_posts_without_a_body_and_reads_the_accepted_status() =
        runBlocking {
            val transport = RecordingTransport(listOf(response("runs/stop-response.json")))
            val client = client(transport)

            val outcome = client.stopRun(RunId(RUN_ID))

            assertEquals(RunStopOutcome.Accepted(RunId(RUN_ID), "stopping"), outcome)
            assertFixtureRequest(transport.requests.single(), "runs/stop-request.json")
        }

    @Test
    fun steer_sends_the_pinned_body_and_reads_the_queued_run() =
        runBlocking {
            val transport = RecordingTransport(listOf(response("runs/steer-response.json")))
            val client = client(transport)

            val outcome = client.steerRun(RunId(RUN_ID), "No museums, only viewpoints")

            assertEquals(RunSteerOutcome.Queued(RunId(RUN_ID)), outcome)
            assertFixtureRequest(transport.requests.single(), "runs/steer-request.json")
        }

    @Test
    fun steer_treats_a_settled_run_as_not_accepting() =
        runBlocking {
            val transport = RecordingTransport(listOf(response("runs/steer-not-accepting-response.json")))
            val client = client(transport)

            assertEquals(RunSteerOutcome.NotAccepting, client.steerRun(RunId(RUN_ID), "late note"))
        }

    @Test
    fun steer_treats_a_missing_run_as_unknown() =
        runBlocking {
            val client = client(RecordingTransport(listOf(GatewayHttpResponse(404, "{}"))))

            assertEquals(RunSteerOutcome.Unknown, client.steerRun(RunId(RUN_ID), "late note"))
        }

    @Test
    fun steer_rejects_a_200_that_does_not_name_a_running_run() =
        runBlocking {
            val body = """{"run_id":"$RUN_ID","status":"completed"}"""
            val client = client(RecordingTransport(listOf(GatewayHttpResponse(200, body))))

            val failure = runCatching { client.steerRun(RunId(RUN_ID), "late note") }

            assertTrue(failure.isFailure)
        }

    @Test
    fun stop_treats_a_settled_run_as_already_settled() =
        runBlocking {
            val transport = RecordingTransport(listOf(response("runs/stop-settled-response.json")))
            val client = client(transport)

            assertEquals(RunStopOutcome.AlreadySettled, client.stopRun(RunId(RUN_ID)))
        }

    @Test
    fun stop_treats_a_missing_run_as_unknown() =
        runBlocking {
            val client = client(RecordingTransport(listOf(GatewayHttpResponse(404, "{}"))))

            assertEquals(RunStopOutcome.Unknown, client.stopRun(RunId(RUN_ID)))
        }

    @Test
    fun approval_sends_exactly_the_pinned_body_and_reads_the_resolved_answer() =
        runBlocking {
            val transport = RecordingTransport(listOf(response("runs/approval-response.json")))
            val client = client(transport)

            val outcome = client.answerApproval(RunId(RUN_ID), "prompt-approval-1", 7L, "once")

            assertEquals(ApprovalAnswerOutcome.Resolved, outcome)
            val request = transport.requests.single()
            assertEquals("POST", request.method)
            assertEquals("/v1/runs/$RUN_ID/approval", URI(request.url).path)
            assertEquals("application/json", request.headers["Content-Type"])
            assertFixtureRequest(request, "runs/approval-request.json")
        }

    @Test
    fun approval_treats_a_pending_prompt_conflict_as_stale() =
        runBlocking {
            val client = client(RecordingTransport(listOf(response("runs/approval-stale-response.json"))))

            val outcome = client.answerApproval(RunId(RUN_ID), "prompt-approval-1", 7L, "once")

            assertEquals(ApprovalAnswerOutcome.Stale, outcome)
        }

    @Test
    fun clarification_sends_exactly_the_pinned_answer_body() =
        runBlocking {
            val transport =
                RecordingTransport(
                    listOf(
                        response("runs/clarify-response.json"),
                    ),
                )
            val client = client(transport)

            val outcome =
                client.answerClarification(
                    RunId(RUN_ID),
                    "prompt-clarify-1",
                    8L,
                    "unit-tests, compose-jvm-tests",
                )

            assertEquals(ClarificationAnswerOutcome.Resolved, outcome)
            val request = transport.requests.single()
            assertEquals("/v1/runs/$RUN_ID/clarify", URI(request.url).path)
            assertFixtureRequest(request, "runs/clarify-request.json")
        }

    @Test
    fun an_approval_request_event_maps_to_its_own_type() =
        runBlocking {
            val body = """data: {"event":"approval.request","run_id":"$RUN_ID"}"""
            val transport =
                RecordingTransport(
                    eventStream = GatewayEventStream(200, sequenceOf(body, "")),
                )
            val client = client(transport)

            val events = client.observeRun(RunId(RUN_ID)).collectEvents()

            assertEquals(listOf(RunEventType.APPROVAL_REQUEST), events.map { it.type })
        }

    @Test
    fun a_malformed_pending_control_fails_closed() {
        val malformed =
            """
            {
              "hermes_revision": "d9833c5615b80e199a174cd67d90ab430695a972",
              "response": {
                "status": 200,
                "body": {
                  "object": "hermes.run",
                  "run_id": "$RUN_ID",
                  "session_id": "7c4d3b20-7c7a-4e2a-a593-3a11c2e93f70",
                  "status": "running",
                  "pending_controls": [
                    {"kind": "approval", "prompt_id": "prompt-approval-1", "execution_generation": 7}
                  ]
                }
              }
            }
            """.trimIndent()
        val client = clientFor(responseBody(malformed))

        val failure =
            runCatching {
                runBlocking { client.getRunStatus(RunId(RUN_ID)) }
            }.exceptionOrNull()

        assertTrue(failure is GatewayException)
    }

    private fun clientFor(response: GatewayHttpResponse): DefaultGatewayClient =
        client(RecordingTransport(listOf(response)))

    private fun client(transport: GatewayTransport): DefaultGatewayClient =
        DefaultGatewayClient("https://gateway.example", "test-token", transport)

    private fun response(path: String): GatewayHttpResponse = responseBody(contractsRoot.resolve(path).readText())

    private fun responseBody(content: String): GatewayHttpResponse {
        val root = Json.parseToJsonElement(content).jsonObject
        val response = root.getValue("response").jsonObject
        return GatewayHttpResponse(
            statusCode = response.getValue("status").jsonPrimitive.content.toInt(),
            body = response.getValue("body").toString(),
        )
    }

    private class RecordingTransport(
        responses: List<GatewayHttpResponse> = emptyList(),
        private val eventStream: GatewayEventStream? = null,
    ) : GatewayTransport {
        private val queuedResponses = ArrayDeque(responses)
        val requests = mutableListOf<GatewayHttpRequest>()

        override fun execute(request: GatewayHttpRequest): GatewayHttpResponse {
            requests += request
            return queuedResponses.removeFirst()
        }

        override fun openEventStream(request: GatewayHttpRequest): GatewayEventStream =
            requireNotNull(eventStream) { "Run control never opens an event stream." }
    }

    private fun assertFixtureRequest(
        request: GatewayHttpRequest,
        fixturePath: String,
    ) {
        val root = Json.parseToJsonElement(contractsRoot.resolve(fixturePath).readText()).jsonObject
        val expected = root.getValue("request").jsonObject
        assertEquals(expected.getValue("method").jsonPrimitive.content, request.method)
        assertEquals(expected.getValue("path").jsonPrimitive.content, URI(request.url).path)
        val expectedBody = expected["body"]?.jsonObject
        if (expectedBody == null) {
            assertNull(request.body)
            assertNull(request.headers["Content-Type"])
        } else {
            assertEquals(expectedBody, Json.parseToJsonElement(requireNotNull(request.body)).jsonObject)
        }
    }

    private companion object {
        const val RUN_ID = "9f54cb79-8b45-4c4d-a4e2-6e7b42d9b1c8"
    }
}
