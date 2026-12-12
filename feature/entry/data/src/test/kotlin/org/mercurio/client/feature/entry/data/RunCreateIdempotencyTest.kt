package org.mercurio.client.feature.entry.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.RunCreateRequest
import org.mercurio.client.feature.entry.domain.SessionId
import java.util.ArrayDeque

class RunCreateIdempotencyTest {
    private val sessionId = SessionId("7c4d3b20-7c7a-4e2a-a593-3a11c2e93f70")
    private val key = "550e8400-e29b-41d4-a716-446655440000"
    private val runId = "9f54cb79-8b45-4c4d-a4e2-6e7b42d9b1c8"

    private fun admissionBody(replayed: Boolean) = """{"run_id":"$runId","status":"started","replayed":$replayed}"""

    private val admissionResponse = GatewayHttpResponse(202, admissionBody(replayed = false))

    @Test
    fun the_saved_identity_travels_as_the_run_create_idempotency_header() =
        runTest {
            val transport = RecordingTransport(responses = listOf(admissionResponse))

            client(transport).createRun(createRequest(idempotencyKey = key))

            val request = transport.requests.single()
            assertEquals(key, request.headers["Idempotency-Key"])
            assertFalse(request.body.orEmpty().contains("idempotency"))
        }

    @Test
    fun a_run_create_without_an_identity_carries_no_idempotency_header() =
        runTest {
            val transport = RecordingTransport(responses = listOf(admissionResponse))

            client(transport).createRun(createRequest(idempotencyKey = null))

            val request = transport.requests.single()
            assertNull(request.headers["Idempotency-Key"])
            assertEquals(
                setOf("Accept", "Authorization", "Content-Type"),
                request.headers.keys,
            )
        }

    @Test
    fun a_replayed_admission_flag_marks_the_admitted_run_as_a_replay() =
        runTest {
            val transport =
                RecordingTransport(
                    responses = listOf(GatewayHttpResponse(202, admissionBody(replayed = true))),
                )

            val run = client(transport).createRun(createRequest(idempotencyKey = key))

            assertEquals(runId, run.id.value)
            assertTrue(run.replayed)
        }

    @Test
    fun the_replay_header_marks_the_admitted_run_as_a_replay_even_without_the_body_flag() =
        runTest {
            val transport =
                RecordingTransport(
                    responses =
                        listOf(
                            GatewayHttpResponse(
                                statusCode = 202,
                                body = admissionBody(replayed = false),
                                headers = mapOf("Idempotency-Replayed" to "true"),
                            ),
                        ),
                )

            val run = client(transport).createRun(createRequest(idempotencyKey = key))

            assertTrue(run.replayed)
        }

    @Test
    fun a_first_admission_is_not_a_replay() =
        runTest {
            val transport = RecordingTransport(responses = listOf(admissionResponse))

            val run = client(transport).createRun(createRequest(idempotencyKey = key))

            assertFalse(run.replayed)
        }

    @Test
    fun a_key_conflict_is_a_conflict_error_and_never_a_retry_with_a_new_key() =
        runTest {
            val transport =
                RecordingTransport(
                    responses =
                        listOf(
                            GatewayHttpResponse(
                                409,
                                """{"error":{"code":"idempotency_key_conflict"}}""",
                            ),
                        ),
                )

            val failure =
                captureGatewayFailure {
                    client(transport).createRun(createRequest(idempotencyKey = key))
                }

            assertEquals(GatewayErrorCategory.IDEMPOTENCY_CONFLICT, failure.category)
            assertEquals(1, transport.requests.size)
            assertEquals(key, transport.requests.single().headers["Idempotency-Key"])
        }

    @Test
    fun a_conflict_status_without_the_conflict_code_stays_a_generic_request_failure() =
        runTest {
            val transport =
                RecordingTransport(
                    responses = listOf(GatewayHttpResponse(409, """{"error":{"code":"run_not_active"}}""")),
                )

            val failure =
                captureGatewayFailure {
                    client(transport).createRun(createRequest(idempotencyKey = key))
                }

            assertEquals(GatewayErrorCategory.GATEWAY_REQUEST_FAILED, failure.category)
        }

    @Test
    fun a_malformed_identity_never_reaches_the_wire() =
        runTest {
            val malformedKeys =
                listOf(
                    "",
                    "x".repeat(IDEMPOTENCY_KEY_MAX_LENGTH + 1),
                    "bad\u0000control",
                    "bad\nnewline",
                    "non-ascii-\u00e9",
                )
            malformedKeys.forEachIndexed { index, malformed ->
                val transport = RecordingTransport(responses = listOf(admissionResponse))

                val failure =
                    captureGatewayFailure {
                        client(transport).createRun(createRequest(idempotencyKey = malformed))
                    }

                assertEquals(GatewayErrorCategory.GATEWAY_REQUEST_FAILED, failure.category)
                val message = "Malformed identity at index $index must not reach the transport"
                assertEquals(message, 0, transport.requests.size)
            }
        }

    @Test
    fun an_identity_at_the_length_boundary_is_well_formed() =
        runTest {
            val transport = RecordingTransport(responses = listOf(admissionResponse))

            client(transport).createRun(createRequest(idempotencyKey = "x".repeat(IDEMPOTENCY_KEY_MAX_LENGTH)))

            assertEquals(
                "x".repeat(IDEMPOTENCY_KEY_MAX_LENGTH),
                transport.requests.single().headers["Idempotency-Key"],
            )
        }

    private fun createRequest(idempotencyKey: String?): RunCreateRequest =
        RunCreateRequest(
            sessionId = sessionId,
            input = "Run this",
            idempotencyKey = idempotencyKey,
        )

    private fun client(transport: GatewayTransport): DefaultGatewayClient =
        DefaultGatewayClient("https://gateway.example", "test-token", transport)

    private suspend fun captureGatewayFailure(block: suspend () -> Unit): GatewayException {
        try {
            block()
        } catch (failure: GatewayException) {
            return failure
        }
        throw AssertionError("Expected the Run creation to fail")
    }

    private companion object {
        const val IDEMPOTENCY_KEY_MAX_LENGTH = 255
    }

    private class RecordingTransport(
        responses: List<GatewayHttpResponse> = emptyList(),
    ) : GatewayTransport {
        private val queuedResponses = ArrayDeque(responses)
        val requests = mutableListOf<GatewayHttpRequest>()

        override fun execute(request: GatewayHttpRequest): GatewayHttpResponse {
            requests += request
            return queuedResponses.removeFirst()
        }

        override fun openEventStream(request: GatewayHttpRequest): GatewayEventStream {
            requests += request
            error("Run admission never opens an event stream.")
        }
    }
}
