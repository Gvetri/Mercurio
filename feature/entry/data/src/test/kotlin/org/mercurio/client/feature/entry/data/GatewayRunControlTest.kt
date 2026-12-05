package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.ApprovalAnswerResult
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.PendingControl
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.StopRunResult
import java.io.File
import java.util.ArrayDeque

class GatewayRunControlTest {
    private val contractsRoot =
        File(
            requireNotNull(System.getProperty("fixture.repositoryRoot")) {
                "fixture.repositoryRoot must identify the repository root"
            },
        ).resolve("fixtures/mercurio/contracts")

    private val transport = QueueTransport()

    private val client =
        DefaultGatewayClient("https://gateway.example", "test-token", transport)

    @Test
    fun run_status_parses_the_advertised_pending_controls() =
        runBlocking {
            transport.responses += fixture("runs/status-response-pending-controls.json")

            val run = client.getRunStatus(RunId(RUN_ID))

            assertEquals("waiting_for_approval", run.status)
            assertEquals(2, run.pendingControls.size)
            val approval = run.pendingControls[0] as PendingControl.Approval
            assertEquals("prompt-1", approval.promptId)
            assertEquals(3, approval.executionGeneration)
            assertEquals(listOf("once", "session", "always", "deny"), approval.choices)
            assertEquals(120, approval.timeoutSeconds)
            assertEquals("rm build/tmp", approval.command)
            assertEquals("Remove the temporary build output.", approval.description)
            val clarification = run.pendingControls[1] as PendingControl.Clarification
            assertEquals("prompt-2", clarification.promptId)
            assertEquals("Keep the cache?", clarification.question)
            assertEquals(false, clarification.multiSelect)
            assertNull(clarification.timeoutSeconds)
        }

    @Test
    fun stop_posts_the_pinned_route_and_reads_the_stopping_status() =
        runBlocking {
            transport.responses += fixture("runs/stop-response.json")

            assertEquals(StopRunResult.Accepted("stopping"), client.stopRun(RunId(RUN_ID)))

            val request = transport.requests.single()
            assertEquals("POST", request.method)
            assertTrue(request.url.endsWith("/v1/runs/$RUN_ID/stop"))
            assertNull(request.body)
        }

    @Test
    fun a_run_not_active_stop_settles_without_an_error() =
        runBlocking {
            transport.responses +=
                GatewayHttpResponse(
                    statusCode = 409,
                    body = """{"error":{"code":"run_not_active"}}""",
                )

            assertEquals(StopRunResult.AlreadySettled, client.stopRun(RunId(RUN_ID)))
        }

    @Test
    fun a_missing_run_stop_settles_without_an_error() =
        runBlocking {
            transport.responses += GatewayHttpResponse(statusCode = 404, body = "{}")

            assertEquals(StopRunResult.AlreadySettled, client.stopRun(RunId(RUN_ID)))
        }

    @Test
    fun approval_posts_the_exact_three_key_body() =
        runBlocking {
            transport.responses += fixture("runs/approval-response.json")

            assertEquals(
                ApprovalAnswerResult.Resolved,
                client.answerApproval(
                    runId = RunId(RUN_ID),
                    requestId = "prompt-1",
                    executionGeneration = 3,
                    choice = "once",
                ),
            )

            val body = Json.parseToJsonElement(requireNotNull(transport.requests.single().body)).jsonObject
            assertEquals(setOf("request_id", "execution_generation", "choice"), body.keys)
            assertEquals("prompt-1", body.getValue("request_id").jsonPrimitive.content)
            assertEquals("3", body.getValue("execution_generation").jsonPrimitive.content)
            assertEquals("once", body.getValue("choice").jsonPrimitive.content)
        }

    @Test
    fun a_stale_approval_settles_without_an_error() =
        runBlocking {
            transport.responses +=
                GatewayHttpResponse(
                    statusCode = 409,
                    body = """{"error":{"code":"approval_not_pending"}}""",
                )

            assertEquals(
                ApprovalAnswerResult.Stale,
                client.answerApproval(
                    runId = RunId(RUN_ID),
                    requestId = "prompt-1",
                    executionGeneration = 3,
                    choice = "once",
                ),
            )
        }

    @Test
    fun pending_controls_drop_an_unknown_kind_a_duplicate_and_an_empty_choice_list() =
        runBlocking {
            transport.responses +=
                GatewayHttpResponse(
                    statusCode = 200,
                    body =
                        """
                        {"object":"hermes.run","run_id":"$RUN_ID","session_id":"session-1","status":"running",
                         "pending_controls":[
                           {"kind":"future_prompt","prompt_id":"p0","execution_generation":1,"choices":["a"]},
                           {"kind":"approval","prompt_id":"p1","execution_generation":1,"choices":["once"],"command":"ls"},
                           {"kind":"approval","prompt_id":"p1","execution_generation":2,"choices":["deny"],"command":"ls"},
                           {"kind":"approval","prompt_id":"p2","execution_generation":1,"choices":[],"command":"ls"}
                         ]}
                        """.trimIndent(),
                )

            val run = client.getRunStatus(RunId(RUN_ID))

            assertEquals(listOf("p1"), run.pendingControls.map { it.promptId })
            assertEquals(1, (run.pendingControls.single() as PendingControl.Approval).executionGeneration)
        }

    @Test
    fun a_status_without_the_optional_array_reports_no_pending_control() =
        runBlocking {
            transport.responses += fixture("runs/status-response.json")

            assertTrue(client.getRunStatus(RunId(RUN_ID)).pendingControls.isEmpty())
        }

    @Test
    fun a_mismatched_stop_response_fails_closed() =
        runBlocking {
            transport.responses +=
                GatewayHttpResponse(
                    statusCode = 200,
                    body = """{"run_id":"another-run","status":"stopping"}""",
                )

            val failure =
                try {
                    client.stopRun(RunId(RUN_ID))
                    null
                } catch (error: GatewayException) {
                    error
                }

            assertEquals(GatewayErrorCategory.INVALID_RESPONSE, failure?.category)
        }

    @Test
    fun a_mismatched_approval_response_fails_closed() =
        runBlocking {
            transport.responses +=
                GatewayHttpResponse(
                    statusCode = 200,
                    body =
                        """{"object":"x","run_id":"another-run","choice":"once","resolved":true}""",
                )

            val failure =
                try {
                    client.answerApproval(
                        runId = RunId(RUN_ID),
                        requestId = "prompt-1",
                        executionGeneration = 3,
                        choice = "once",
                    )
                    null
                } catch (error: GatewayException) {
                    error
                }

            assertEquals(GatewayErrorCategory.INVALID_RESPONSE, failure?.category)
        }

    @Test
    fun an_unrecognized_conflict_is_a_request_failure_not_a_settled_run() =
        runBlocking {
            transport.responses +=
                GatewayHttpResponse(
                    statusCode = 409,
                    body = """{"error":{"code":"something_else"}}""",
                )

            val failure =
                try {
                    client.stopRun(RunId(RUN_ID))
                    null
                } catch (error: GatewayException) {
                    error
                }

            assertEquals(GatewayErrorCategory.GATEWAY_REQUEST_FAILED, failure?.category)
        }

    private fun fixture(path: String): GatewayHttpResponse {
        val root = Json.parseToJsonElement(contractsRoot.resolve(path).readText()).jsonObject
        val response = root.getValue("response").jsonObject
        return GatewayHttpResponse(
            statusCode = response.getValue("status").jsonPrimitive.content.toInt(),
            body = response.getValue("body").toString(),
        )
    }

    private class QueueTransport : GatewayTransport {
        val responses = ArrayDeque<GatewayHttpResponse>()
        val requests = mutableListOf<GatewayHttpRequest>()

        override fun execute(request: GatewayHttpRequest): GatewayHttpResponse {
            requests += request
            return responses.removeFirst()
        }

        override fun openEventStream(request: GatewayHttpRequest): GatewayEventStream =
            throw UnsupportedOperationException("no event stream in this test")
    }

    private companion object {
        const val RUN_ID = "9f54cb79-8b45-4c4d-a4e2-6e7b42d9b1c8"
    }
}
