package org.mercurio.client.feature.entry.application

import org.mercurio.client.feature.entry.domain.Run
import org.mercurio.client.feature.entry.domain.RunGatewayPort
import org.mercurio.client.feature.entry.domain.RunResolutionOutcome
import org.mercurio.client.feature.entry.domain.UNKNOWN_RUN_STATUS
import kotlin.coroutines.cancellation.CancellationException

/**
 * Closes one unknown Run with its exact admission identity.
 *
 * The call happens at most once per decision: a Run that is not `unknown`, or that carries no
 * exact identity, is [RunResolutionOutcome.Unsupported] without touching the Gateway, and a check
 * that cannot reach a verdict is [RunResolutionOutcome.Refused] rather than a silent retry — the
 * caller keeps the uncertainty notice and decides when to check again.
 */
class ResolveUnknownRun(
    private val runGateway: RunGatewayPort,
) {
    suspend fun execute(run: Run): RunResolutionOutcome {
        val admissionId = run.admissionId
        val executionGeneration = run.executionGeneration
        if (run.status != UNKNOWN_RUN_STATUS || admissionId == null || executionGeneration == null) {
            return RunResolutionOutcome.Unsupported
        }
        return try {
            runGateway.resolveUnknownRun(run.id, admissionId, executionGeneration)
        } catch (error: CancellationException) {
            throw error
        } catch (expectedError: Exception) {
            RunResolutionOutcome.Refused
        }
    }
}
