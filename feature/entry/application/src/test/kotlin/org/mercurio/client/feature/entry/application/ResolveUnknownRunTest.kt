package org.mercurio.client.feature.entry.application

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mercurio.client.feature.entry.domain.GatewayErrorCategory
import org.mercurio.client.feature.entry.domain.GatewayException
import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunEventObservation
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.RunId
import org.mercurio.client.feature.entry.domain.RunResolutionOutcome
import org.mercurio.client.feature.entry.domain.SessionId
import org.mercurio.client.feature.entry.domain.UNKNOWN_RUN_STATUS

class ResolveUnknownRunTest {
    @Test
    fun settles_an_unknown_run_once_with_the_exact_identity() =
        runTest {
            val gateway = ResolutionFakeGateway(RunResolutionOutcome.Recovered(RunId("run-1"), "completed"))
            val run =
                Run(
                    RunId("run-1"),
                    SessionId("session-1"),
                    UNKNOWN_RUN_STATUS,
                    admissionId = "admission-1",
                    executionGeneration = 7L,
                )

            val outcome = ResolveUnknownRun(gateway).execute(run)

            assertEquals(RunResolutionOutcome.Recovered(RunId("run-1"), "completed"), outcome)
            assertEquals(listOf("resolve-unknown:run-1:admission-1:7"), gateway.operations)
        }

    @Test
    fun passes_a_closed_receipt_through_without_an_answer() =
        runTest {
            val gateway = ResolutionFakeGateway(RunResolutionOutcome.Closed(RunId("run-1")))
            val run = unknownRun()

            val outcome = ResolveUnknownRun(gateway).execute(run)

            assertEquals(RunResolutionOutcome.Closed(RunId("run-1")), outcome)
            assertEquals(1, gateway.operations.size)
        }

    @Test
    fun passes_a_refusal_through_without_claiming_a_close() =
        runTest {
            val gateway = ResolutionFakeGateway(RunResolutionOutcome.Refused)

            val outcome = ResolveUnknownRun(gateway).execute(unknownRun())

            assertEquals(RunResolutionOutcome.Refused, outcome)
            assertEquals(1, gateway.operations.size)
        }

    @Test
    fun leaves_a_run_without_the_admission_identity_unsupported_without_calling_the_gateway() =
        runTest {
            val gateway = ResolutionFakeGateway(RunResolutionOutcome.Refused)
            val run = Run(RunId("run-1"), SessionId("session-1"), UNKNOWN_RUN_STATUS)

            val outcome = ResolveUnknownRun(gateway).execute(run)

            assertEquals(RunResolutionOutcome.Unsupported, outcome)
            assertEquals(emptyList<String>(), gateway.operations)
        }

    @Test
    fun leaves_a_run_that_is_not_unknown_unsupported_without_calling_the_gateway() =
        runTest {
            val gateway = ResolutionFakeGateway(RunResolutionOutcome.Refused)
            val run =
                Run(
                    RunId("run-1"),
                    SessionId("session-1"),
                    "running",
                    admissionId = "admission-1",
                    executionGeneration = 7L,
                )

            val outcome = ResolveUnknownRun(gateway).execute(run)

            assertEquals(RunResolutionOutcome.Unsupported, outcome)
            assertEquals(emptyList<String>(), gateway.operations)
        }

    @Test
    fun treats_a_failed_check_as_a_refusal_after_exactly_one_call() =
        runTest {
            val gateway =
                ResolutionFakeGateway(RunResolutionOutcome.Recovered(RunId("run-1"), "completed"), failCalls = true)
            val outcome = ResolveUnknownRun(gateway).execute(unknownRun())

            assertEquals(RunResolutionOutcome.Refused, outcome)
            assertEquals(1, gateway.operations.size)
        }

    private fun unknownRun(): Run =
        Run(
            RunId("run-1"),
            SessionId("session-1"),
            UNKNOWN_RUN_STATUS,
            admissionId = "admission-1",
            executionGeneration = 7L,
        )

    private class ResolutionFakeGateway(
        private val outcome: RunResolutionOutcome,
        private val failCalls: Boolean = false,
    ) : RunGatewayPort {
        val operations = mutableListOf<String>()

        override suspend fun resolveUnknownRun(
            runId: RunId,
            admissionId: String,
            executionGeneration: Long,
        ): RunResolutionOutcome {
            operations += "resolve-unknown:${runId.value}:$admissionId:$executionGeneration"
            if (failCalls) throw GatewayException(GatewayErrorCategory.GATEWAY_REQUEST_FAILED)
            return outcome
        }

        override suspend fun createRun(
            sessionId: SessionId,
            input: String,
        ): Run = error("unused")

        override suspend fun getRunStatus(runId: RunId): Run = error("unused")

        override suspend fun observeRun(runId: RunId): RunEventObservation = error("unused")
    }
}
